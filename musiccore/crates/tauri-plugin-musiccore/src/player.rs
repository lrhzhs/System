//! Player: queue, play state, play counting, sleep timer and persistence.
//! The engine only plays a list; every decision lives here, identical on desktop and Android.
//!
//! YouTube videos in the queue (negative ids) are not played by the engine: the official
//! embedded player in the UI plays them and reports back ([`Player::youtube_report`]).
//! The engine then holds only the run of local songs up to the next video ("segment"),
//! so it stops there instead of playing past it. A queue without videos is handed over
//! whole, as before (gapless, repeat).

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::Duration;

use musiccore_core::db::Library;
use musiccore_core::eq::EqSettings;
use musiccore_core::model::{Page, Track};
use musiccore_core::now_ms;
use musiccore_core::queue::{Queue, Repeat};
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Runtime};

use crate::engine::{Engine, EngineEvent, EngineItem};
use crate::API_VERSION;

pub const STATE_EVENT: &str = "musiccore://state";
pub const PLAYER_EVENT: &str = "musiccore://event";
/// Commands for the YouTube player in the UI that the state cannot express (seek).
pub const YOUTUBE_EVENT: &str = "musiccore://youtube";
/// The position the UI reports may drift this far before everyone is told.
const DRIFT_MS: i64 = 1_500;

/// A play counts once it ran for half the song or four minutes (whichever is first).
const COUNT_MAX_MS: u64 = 240_000;
/// "Previous" restarts the song instead when it is further in than this.
const RESTART_THRESHOLD_MS: u64 = 3_000;
const FADE_STEPS: u32 = 20;
const FADE_STEP: Duration = Duration::from_millis(500);

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Status {
    Playing,
    Paused,
    Stopped,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SleepState {
    /// Epoch ms when playback fades out, or None for "after this song".
    pub ends_at: Option<i64>,
    pub end_of_track: bool,
}

/// Everything the UI needs to draw the player. Sent with every change; the UI advances the
/// position itself between updates (`positionMs` was measured at `positionAt`).
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Snapshot {
    pub api_version: &'static str,
    pub status: Status,
    pub track: Option<Track>,
    pub index: Option<usize>,
    pub queue_length: usize,
    pub queue_version: u64,
    pub position_ms: u64,
    pub position_at: i64,
    pub volume: f32,
    pub shuffle: bool,
    pub repeat: Repeat,
    pub eq: EqSettings,
    pub sleep: Option<SleepState>,
    /// When the queue runs out, similar songs are added and play on.
    pub autoplay: bool,
}

/// Discrete events for integrations (FocusForest): see docs/API.md.
#[derive(Debug, Clone, Serialize)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum PlayerEvent {
    TrackChanged { track: Option<Track>, index: Option<usize> },
    Paused { track: Option<Track> },
    Resumed { track: Option<Track> },
    Stopped,
    Ended,
    Error { message: String, track: Option<Track> },
}

/// What the YouTube player in the UI reports.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum YtReport {
    #[serde(rename_all = "camelCase")]
    Playing {
        position_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    Paused {
        position_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    Progress {
        position_ms: u64,
    },
    Ended,
    /// The player's error code (101/150: the owner does not allow embedding; 100: removed).
    Error {
        code: i64,
    },
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
struct YtCommand {
    seek_ms: u64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct QueueEntry {
    pub index: usize,
    pub track: Option<Track>,
}

#[derive(Debug, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
struct Persisted {
    queue: Queue,
    position_ms: u64,
    volume: Option<f32>,
    eq: EqSettings,
    /// None (older saves): on.
    autoplay: Option<bool>,
}

struct State {
    queue: Queue,
    status: Status,
    /// The engine holds the current list.
    loaded: bool,
    /// We told the engine to start something; its next `Started` is not an auto-advance.
    awaiting_start: bool,
    counted: bool,
    errors_in_row: usize,
    volume: f32,
    eq: EqSettings,
    sleep: Option<SleepState>,
    /// When the queue runs out, go on with similar songs.
    autoplay: bool,
    /// When the engine last got a new list (autoplay waits for real playing before adding more).
    loaded_at: i64,
    queue_version: u64,
    current: Option<Track>,
    restore_ms: u64,
    /// Queue index of the engine's entry 0, and how many entries the engine holds.
    seg_start: usize,
    seg_len: usize,
    /// The current entry is a YouTube video, played by the UI.
    external: bool,
    ext_pos_ms: u64,
    ext_pos_at: i64,
    /// A visible window shows the YouTube player. YouTube may not play in the background,
    /// so without it videos are paused or skipped.
    yt_ready: bool,
}

/// Songs added at a time when the queue runs out.
const AUTOPLAY_BATCH: usize = 25;
/// The list must have played this long before autoplay adds more on its own.
const AUTOPLAY_MIN_PLAY_MS: i64 = 5_000;

fn is_video(id: i64) -> bool {
    id < 0
}

/// The engine's part of the queue: all of it when there is no YouTube video in it,
/// otherwise the local songs from the current one up to the next video.
/// Songs before / after the current one that the engine gets at once. A long queue (a whole library)
/// is not handed over in one piece: when the engine reaches the end of its window, the next window
/// is loaded (like at a YouTube video), which costs a tiny gap once every few hundred songs.
/// The window is never moved while the engine plays: its events count from the window's start.
const WINDOW_BEFORE: usize = 20;
const WINDOW_AFTER: usize = 250;

/// The part of the queue the engine plays: local songs around the current one, up to the next
/// YouTube video (videos play in the YouTube player), at most the window.
fn segment(q: &Queue) -> (usize, usize, Repeat) {
    let ids = q.ids();
    let Some(pos) = q.pos() else { return (0, 0, q.repeat()) };
    let n = ids.len();
    let partial = |r: Repeat| if r == Repeat::One { Repeat::One } else { Repeat::Off };
    if !ids.iter().copied().any(is_video) {
        if n <= WINDOW_BEFORE + WINDOW_AFTER + 1 {
            return (0, n, q.repeat());
        }
        let start = pos.saturating_sub(WINDOW_BEFORE);
        let end = (pos + WINDOW_AFTER + 1).min(n);
        return (start, end - start, partial(q.repeat()));
    }
    let mut end = pos;
    while end + 1 < n && end < pos + WINDOW_AFTER && !is_video(ids[end + 1]) {
        end += 1;
    }
    (pos, end - pos + 1, partial(q.repeat()))
}

pub struct Player<R: Runtime> {
    app: AppHandle<R>,
    engine: Box<dyn Engine>,
    lib: Arc<Mutex<Library>>,
    st: Mutex<State>,
    sleep_token: AtomicU64,
}

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

impl<R: Runtime> Player<R> {
    pub fn new(app: AppHandle<R>, engine: Box<dyn Engine>, lib: Arc<Mutex<Library>>) -> Self {
        let p: Persisted = lock(&lib).get_setting("player").unwrap_or_default();
        let volume = p.volume.unwrap_or(0.8).clamp(0.0, 1.0);
        engine.set_volume(volume);
        engine.set_eq(&p.eq);
        let current = p.queue.current().and_then(|id| lock(&lib).track(id).ok().flatten());
        Self {
            app,
            engine,
            lib,
            st: Mutex::new(State {
                queue: p.queue,
                status: Status::Stopped,
                loaded: false,
                awaiting_start: false,
                counted: false,
                errors_in_row: 0,
                volume,
                eq: p.eq,
                autoplay: p.autoplay.unwrap_or(true),
                loaded_at: 0,
                sleep: None,
                queue_version: 1,
                current,
                restore_ms: p.position_ms,
                seg_start: 0,
                seg_len: 0,
                external: false,
                ext_pos_ms: 0,
                ext_pos_at: 0,
                yt_ready: false,
            }),
            sleep_token: AtomicU64::new(0),
        }
    }

    // ------------------------------------------------------------------ helpers

    fn items(&self, ids: &[i64]) -> Vec<EngineItem> {
        let tracks = lock(&self.lib).tracks_by_ids(ids).unwrap_or_default();
        let map: std::collections::HashMap<i64, Track> = tracks.into_iter().map(|t| (t.id, t)).collect();
        // Keep indices aligned with the queue: a vanished track becomes an unplayable entry.
        ids.iter()
            .map(|id| match map.get(id) {
                Some(t) => EngineItem {
                    path: t.path.clone(),
                    title: t.title.clone(),
                    artist: t.artist.clone(),
                    album: t.album.clone(),
                    duration_ms: t.duration_ms,
                },
                None => {
                    EngineItem { path: String::new(), title: String::new(), artist: String::new(), album: String::new(), duration_ms: 0 }
                }
            })
            .collect()
    }

    fn refresh_current(&self, st: &mut State) {
        st.current = st.queue.current().and_then(|id| lock(&self.lib).track(id).ok().flatten());
    }

    fn position(&self, st: &State) -> u64 {
        if st.external {
            let mut p = st.ext_pos_ms;
            if st.status == Status::Playing {
                p += (now_ms() - st.ext_pos_at).max(0) as u64;
            }
            let dur = st.current.as_ref().map(|t| t.duration_ms).unwrap_or(0);
            return if dur > 0 { p.min(dur) } else { p };
        }
        if st.loaded {
            self.engine.position_ms()
        } else {
            st.restore_ms
        }
    }

    fn snapshot_of(&self, st: &State) -> Snapshot {
        Snapshot {
            api_version: API_VERSION,
            status: st.status,
            track: st.current.clone(),
            index: st.queue.pos(),
            queue_length: st.queue.len(),
            queue_version: st.queue_version,
            position_ms: self.position(st),
            position_at: now_ms(),
            volume: st.volume,
            shuffle: st.queue.shuffle(),
            repeat: st.queue.repeat(),
            eq: st.eq.clone(),
            sleep: st.sleep.clone(),
            autoplay: st.autoplay,
        }
    }

    pub fn snapshot(&self) -> Snapshot {
        self.snapshot_of(&lock(&self.st))
    }

    fn publish(&self, st: &State, event: Option<PlayerEvent>) {
        let snap = self.snapshot_of(st);
        crate::media::update(&self.app, &snap);
        let _ = self.app.emit(STATE_EVENT, &snap);
        if let Some(e) = event {
            let _ = self.app.emit(PLAYER_EVENT, &e);
        }
    }

    fn persist(&self, st: &State) {
        let p = Persisted {
            queue: st.queue.clone(),
            position_ms: self.position(st),
            volume: Some(st.volume),
            eq: st.eq.clone(),
            autoplay: Some(st.autoplay),
        };
        let _ = lock(&self.lib).set_setting("player", &p);
    }

    /// Song details changed in the library (e.g. recognition): show them in the player too.
    pub fn refresh_tracks(&self) {
        let mut st = lock(&self.st);
        self.refresh_current(&mut st);
        self.publish(&st, None);
    }

    /// YouTube videos deleted from the library (disconnect, 30-day rule) leave the queue.
    pub fn drop_missing(&self) {
        let mut st = lock(&self.st);
        let ids = st.queue.ids();
        let videos: Vec<i64> = ids.iter().copied().filter(|i| is_video(*i)).collect();
        let known: std::collections::HashSet<i64> =
            lock(&self.lib).tracks_by_ids(&videos).unwrap_or_default().into_iter().map(|t| t.id).collect();
        let gone: Vec<usize> = ids.iter().enumerate().filter(|(_, id)| is_video(**id) && !known.contains(id)).map(|(i, _)| i).collect();
        if gone.is_empty() {
            self.refresh_current(&mut st);
            self.publish(&st, None);
            return;
        }
        let mut was_current = false;
        for i in gone.into_iter().rev() {
            was_current |= st.queue.remove(i);
        }
        st.queue_version += 1;
        if st.queue.is_empty() {
            self.engine.stop();
            st.loaded = false;
            st.external = false;
            st.status = Status::Stopped;
            st.current = None;
        } else if was_current {
            st.external = false;
            self.load(&mut st, 0, false);
        } else {
            self.resegment(&mut st);
        }
        self.persist(&st);
        let ev = was_current.then(|| Self::changed_track(&st));
        self.publish(&st, ev);
    }

    /// Save on exit.
    pub fn save(&self) {
        let st = lock(&self.st);
        self.persist(&st);
    }

    fn record_play(&self, st: &mut State) {
        if st.counted {
            return;
        }
        if let Some(t) = &st.current {
            let _ = lock(&self.lib).record_play(&t.uid);
        }
        st.counted = true;
    }

    /// Before leaving a song early: count it if it ran long enough.
    fn maybe_count(&self, st: &mut State) {
        let Some(dur) = st.current.as_ref().map(|t| t.duration_ms) else { return };
        if dur > 0 && (st.loaded || st.external) && self.position(st) >= COUNT_MAX_MS.min(dur / 2) {
            self.record_play(st);
        }
    }

    /// Starts the current entry: hands the engine its segment, or the UI a YouTube video.
    fn load(&self, st: &mut State, start_ms: u64, play: bool) {
        st.loaded_at = now_ms();
        let Some(pos) = st.queue.pos() else {
            self.engine.stop();
            st.loaded = false;
            st.external = false;
            st.status = Status::Stopped;
            return;
        };
        let ids = st.queue.ids();
        if is_video(ids[pos]) {
            if play && !st.yt_ready {
                // No visible YouTube player (window hidden or minimised): play the next local
                // song instead, or wait here paused.
                let _ = self.app.emit(PLAYER_EVENT, &PlayerEvent::Error { message: "youtubeHidden".into(), track: None });
                let n = ids.len();
                let wrap = st.queue.repeat() == Repeat::All;
                let next_local = (1..n).map(|k| pos + k).filter(|i| wrap || *i < n).map(|i| i % n).find(|i| !is_video(ids[*i]));
                if let Some(i) = next_local {
                    st.queue.jump(i);
                    self.load(st, 0, true);
                    return;
                }
                return self.load(st, start_ms, false);
            }
            self.engine.stop();
            st.loaded = false;
            st.external = true;
            st.ext_pos_ms = start_ms;
            st.ext_pos_at = now_ms();
            st.awaiting_start = false;
            st.counted = false;
            st.restore_ms = 0;
            st.status = if play { Status::Playing } else { Status::Paused };
            self.refresh_current(st);
            return;
        }
        st.external = false;
        let (start, len, repeat) = segment(&st.queue);
        let items = self.items(&ids[start..start + len]);
        self.engine.set_list(items, pos - start, start_ms, play, repeat);
        st.seg_start = start;
        st.seg_len = len;
        st.loaded = true;
        st.awaiting_start = play;
        st.counted = false;
        st.restore_ms = 0;
        st.status = if play { Status::Playing } else { Status::Paused };
        self.refresh_current(st);
    }

    /// The queue or repeat mode changed around a song that keeps playing.
    fn resegment(&self, st: &mut State) {
        if st.loaded && !st.external {
            if let Some(pos) = st.queue.pos() {
                let (start, len, repeat) = segment(&st.queue);
                let ids = st.queue.ids();
                self.engine.update_list(self.items(&ids[start..start + len]), pos - start, repeat);
                st.seg_start = start;
                st.seg_len = len;
            }
        }
    }

    fn sync_list(&self, st: &mut State) {
        st.queue_version += 1;
        self.resegment(st);
    }

    fn jump_engine(&self, st: &mut State, play: bool) {
        let Some(pos) = st.queue.pos() else { return };
        let in_segment = st.loaded && !st.external && pos >= st.seg_start && pos < st.seg_start + st.seg_len;
        if !in_segment {
            self.load(st, 0, play);
            return;
        }
        {
            self.engine.jump(pos - st.seg_start, play);
            st.awaiting_start = play;
            st.counted = false;
            st.status = if play { Status::Playing } else { Status::Paused };
            self.refresh_current(st);
        }
    }

    fn changed_track(st: &State) -> PlayerEvent {
        PlayerEvent::TrackChanged { track: st.current.clone(), index: st.queue.pos() }
    }

    // ----------------------------------------------------------------- commands

    pub fn play_ids(&self, ids: &[i64], start: usize, shuffle: Option<bool>) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        let sh = shuffle.unwrap_or(st.queue.shuffle());
        st.queue.set(ids, start, sh);
        st.queue_version += 1;
        st.errors_in_row = 0;
        self.load(&mut st, 0, true);
        self.persist(&st);
        let ev = Self::changed_track(&st);
        self.publish(&st, Some(ev));
    }

    pub fn enqueue(&self, ids: &[i64], next: bool) {
        let mut st = lock(&self.st);
        let was_empty = st.queue.is_empty();
        if next {
            st.queue.insert_next(ids);
        } else {
            st.queue.append(ids);
        }
        if was_empty {
            st.queue_version += 1;
            self.refresh_current(&mut st);
        } else {
            self.sync_list(&mut st);
        }
        self.persist(&st);
        self.publish(&st, None);
    }

    pub fn play(&self) {
        let mut st = lock(&self.st);
        if st.queue.is_empty() || st.status == Status::Playing {
            return;
        }
        if st.external && st.yt_ready {
            st.status = Status::Playing;
            st.ext_pos_at = now_ms();
        } else if st.loaded {
            self.engine.play();
            st.status = Status::Playing;
        } else {
            let start = if st.external { st.ext_pos_ms } else { st.restore_ms };
            self.load(&mut st, start, true);
        }
        let ev = PlayerEvent::Resumed { track: st.current.clone() };
        self.publish(&st, Some(ev));
    }

    pub fn pause(&self) {
        let mut st = lock(&self.st);
        if st.status != Status::Playing {
            return;
        }
        if st.external {
            st.ext_pos_ms = self.position(&st);
            st.ext_pos_at = now_ms();
        }
        self.engine.pause();
        st.status = Status::Paused;
        self.persist(&st);
        let ev = PlayerEvent::Paused { track: st.current.clone() };
        self.publish(&st, Some(ev));
    }

    pub fn toggle(&self) {
        let playing = lock(&self.st).status == Status::Playing;
        if playing {
            self.pause()
        } else {
            self.play()
        }
    }

    pub fn stop(&self) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        self.engine.stop();
        st.loaded = false;
        st.external = false;
        st.restore_ms = 0;
        st.status = Status::Stopped;
        self.persist(&st);
        self.publish(&st, Some(PlayerEvent::Stopped));
    }

    pub fn next(&self) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        let play = st.status == Status::Playing;
        let mut moved = st.queue.next_track().is_some();
        if !moved && st.queue.repeat() == Repeat::Off {
            // Last song: autoplay goes on with similar ones.
            if let Some(i) = self.autoplay_more(&mut st, true) {
                st.queue.jump(i);
                moved = true;
            }
        }
        if moved {
            self.jump_engine(&mut st, play);
            self.persist(&st);
            let ev = Self::changed_track(&st);
            self.publish(&st, Some(ev));
        }
    }

    pub fn previous(&self) {
        let mut st = lock(&self.st);
        if st.external && self.position(&st) > RESTART_THRESHOLD_MS {
            self.seek_external(&mut st, 0);
            return;
        }
        if st.loaded && self.engine.position_ms() > RESTART_THRESHOLD_MS {
            self.engine.seek(0);
            self.publish(&st, None);
            return;
        }
        let play = st.status == Status::Playing;
        let before = st.queue.pos();
        st.queue.prev_track();
        if st.queue.pos() != before || !st.loaded {
            self.jump_engine(&mut st, play);
            self.persist(&st);
            let ev = Self::changed_track(&st);
            self.publish(&st, Some(ev));
        } else {
            self.engine.seek(0);
            self.publish(&st, None);
        }
    }

    pub fn jump(&self, index: usize) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        if index < st.queue.len() {
            st.queue.jump(index);
            st.errors_in_row = 0;
            self.jump_engine(&mut st, true);
            self.persist(&st);
            let ev = Self::changed_track(&st);
            self.publish(&st, Some(ev));
        }
    }

    fn seek_external(&self, st: &mut State, ms: u64) {
        st.ext_pos_ms = ms;
        st.ext_pos_at = now_ms();
        let _ = self.app.emit(YOUTUBE_EVENT, &YtCommand { seek_ms: ms });
        self.publish(st, None);
    }

    pub fn seek(&self, ms: u64) {
        let mut st = lock(&self.st);
        if st.external {
            return self.seek_external(&mut st, ms);
        }
        if st.loaded {
            self.engine.seek(ms);
        } else {
            st.restore_ms = ms;
        }
        self.publish(&st, None);
    }

    pub fn set_volume(&self, v: f32) {
        let mut st = lock(&self.st);
        st.volume = v.clamp(0.0, 1.0);
        self.engine.set_volume(st.volume);
        self.persist(&st);
        self.publish(&st, None);
    }

    /// One step of a volume fade: changes the sound and the snapshot, saved only on the last step.
    pub fn fade_step(&self, v: f32, last: bool) {
        let mut st = lock(&self.st);
        st.volume = v.clamp(0.0, 1.0);
        self.engine.set_volume(st.volume);
        if last {
            self.persist(&st);
        }
        self.publish(&st, None);
    }

    pub fn set_autoplay(&self, on: bool) {
        let mut st = lock(&self.st);
        st.autoplay = on;
        self.persist(&st);
        self.publish(&st, None);
    }

    /// Autoplay: the queue ran out. Adds songs like the last one and returns the index of the
    /// first, or None when autoplay is off or nothing new is left.
    /// `asked`: the user pressed "next". On its own (the list ended), only when the list really
    /// played: without a working audio output every song "ends" at once, and autoplay would
    /// otherwise pull the whole library into the queue.
    fn autoplay_more(&self, st: &mut State, asked: bool) -> Option<usize> {
        if !st.autoplay || st.queue.is_empty() || st.sleep.as_ref().is_some_and(|s| s.end_of_track) {
            return None;
        }
        if !asked && now_ms() - st.loaded_at < AUTOPLAY_MIN_PLAY_MS {
            return None;
        }
        let seed = st.current.as_ref().map(|t| t.id).filter(|id| !is_video(*id));
        let ids = lock(&self.lib).autoplay_ids(seed, &st.queue.ids(), now_ms(), AUTOPLAY_BATCH).ok()?;
        if ids.is_empty() {
            return None;
        }
        let first = st.queue.len();
        st.queue.append(&ids);
        st.queue_version += 1;
        Some(first)
    }

    pub fn set_shuffle(&self, on: bool) {
        let mut st = lock(&self.st);
        st.queue.set_shuffle(on);
        self.sync_list(&mut st);
        self.persist(&st);
        self.publish(&st, None);
    }

    pub fn set_repeat(&self, r: Repeat) {
        let mut st = lock(&self.st);
        st.queue.set_repeat(r);
        self.resegment(&mut st);
        self.persist(&st);
        self.publish(&st, None);
    }

    pub fn set_eq(&self, eq: EqSettings) {
        let mut st = lock(&self.st);
        st.eq = eq.clamped();
        self.engine.set_eq(&st.eq);
        self.persist(&st);
        self.publish(&st, None);
    }

    pub fn queue_page(&self, offset: usize, limit: usize) -> Page<QueueEntry> {
        let ids = lock(&self.st).queue.ids();
        let total = ids.len();
        let end = (offset + limit.clamp(1, 500)).min(total);
        let slice = if offset < end { &ids[offset..end] } else { &[] };
        let tracks = lock(&self.lib).tracks_by_ids(slice).unwrap_or_default();
        let map: std::collections::HashMap<i64, Track> = tracks.into_iter().map(|t| (t.id, t)).collect();
        let items = slice.iter().enumerate().map(|(i, id)| QueueEntry { index: offset + i, track: map.get(id).cloned() }).collect();
        Page { total: total as u32, offset: offset as u32, items }
    }

    pub fn queue_remove(&self, index: usize) {
        let mut st = lock(&self.st);
        let was_current = st.queue.remove(index);
        if st.queue.is_empty() {
            self.engine.stop();
            st.loaded = false;
            st.external = false;
            st.status = Status::Stopped;
            st.queue_version += 1;
            st.current = None;
        } else if was_current {
            st.queue_version += 1;
            let play = st.status == Status::Playing;
            self.load(&mut st, 0, play);
        } else {
            self.sync_list(&mut st);
        }
        self.persist(&st);
        let ev = was_current.then(|| Self::changed_track(&st));
        self.publish(&st, ev);
    }

    pub fn queue_move(&self, from: usize, to: usize) {
        let mut st = lock(&self.st);
        st.queue.move_item(from, to);
        self.sync_list(&mut st);
        self.persist(&st);
        self.publish(&st, None);
    }

    pub fn queue_clear(&self) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        self.engine.stop();
        st.queue.clear();
        st.loaded = false;
        st.external = false;
        st.status = Status::Stopped;
        st.current = None;
        st.queue_version += 1;
        self.persist(&st);
        self.publish(&st, Some(PlayerEvent::Stopped));
    }

    // -------------------------------------------------------------- sleep timer

    /// `minutes = Some(n)`: fade out and pause in n minutes. `end_of_track`: pause when the
    /// current song ends. Both None/false cancels.
    pub fn set_sleep(&self, minutes: Option<u32>, end_of_track: bool) {
        let token = self.sleep_token.fetch_add(1, Ordering::SeqCst) + 1;
        let mut st = lock(&self.st);
        st.sleep = match (minutes, end_of_track) {
            (_, true) => Some(SleepState { ends_at: None, end_of_track: true }),
            (Some(m), false) if m > 0 => Some(SleepState { ends_at: Some(now_ms() + m as i64 * 60_000), end_of_track: false }),
            _ => None,
        };
        if let Some(SleepState { ends_at: Some(at), .. }) = st.sleep {
            let app = self.app.clone();
            std::thread::Builder::new().name("musiccore-sleep".into()).spawn(move || sleep_worker::<R>(app, token, at)).ok();
        }
        self.publish(&st, None);
    }

    fn sleep_valid(&self, token: u64) -> bool {
        self.sleep_token.load(Ordering::SeqCst) == token
    }

    fn sleep_fire(&self, token: u64) {
        let volume = lock(&self.st).volume;
        for step in 1..=FADE_STEPS {
            if !self.sleep_valid(token) {
                self.engine.set_volume(volume);
                return;
            }
            self.engine.set_volume(volume * (1.0 - step as f32 / FADE_STEPS as f32));
            std::thread::sleep(FADE_STEP);
        }
        self.pause();
        self.engine.set_volume(lock(&self.st).volume);
        lock(&self.st).sleep = None;
        let st = lock(&self.st);
        self.publish(&st, None);
    }

    // ---------------------------------------------------------------- YouTube

    /// The UI shows (true) or no longer shows (false) the YouTube player in a visible window.
    /// Hidden: a playing video pauses, as YouTube does not allow background playback.
    pub fn set_youtube_ready(&self, ready: bool) {
        let mut st = lock(&self.st);
        if st.yt_ready == ready {
            return;
        }
        st.yt_ready = ready;
        if !ready && st.external && st.status == Status::Playing {
            st.ext_pos_ms = self.position(&st);
            st.ext_pos_at = now_ms();
            st.status = Status::Paused;
            self.persist(&st);
            let ev = PlayerEvent::Paused { track: st.current.clone() };
            self.publish(&st, Some(ev));
        }
    }

    /// What the YouTube player reports about `video_id`. Reports about another video
    /// (late, after a skip) are ignored.
    pub fn youtube_report(&self, video_id: &str, r: YtReport) {
        let mut st = lock(&self.st);
        let current = st.current.as_ref().and_then(|t| t.youtube.as_ref()).map(|y| y.video_id.as_str());
        if !st.external || current != Some(video_id) {
            return;
        }
        let drift = |st: &State, p: u64| (self.position(st) as i64 - p as i64).abs() > DRIFT_MS;
        match r {
            YtReport::Playing { position_ms } => {
                let moved = drift(&st, position_ms);
                st.ext_pos_ms = position_ms;
                st.ext_pos_at = now_ms();
                if st.status != Status::Playing {
                    // Started from the player's own controls.
                    st.status = Status::Playing;
                    let ev = PlayerEvent::Resumed { track: st.current.clone() };
                    self.publish(&st, Some(ev));
                } else if moved {
                    self.publish(&st, None);
                }
            }
            YtReport::Paused { position_ms } => {
                st.ext_pos_ms = position_ms;
                st.ext_pos_at = now_ms();
                if st.status == Status::Playing {
                    st.status = Status::Paused;
                    self.persist(&st);
                    let ev = PlayerEvent::Paused { track: st.current.clone() };
                    self.publish(&st, Some(ev));
                }
            }
            YtReport::Progress { position_ms } => {
                let moved = drift(&st, position_ms);
                st.ext_pos_ms = position_ms;
                st.ext_pos_at = now_ms();
                if moved {
                    self.publish(&st, None);
                }
            }
            YtReport::Ended => {
                self.record_play(&mut st);
                st.errors_in_row = 0;
                let stop_here = st.sleep.as_ref().is_some_and(|s| s.end_of_track);
                if stop_here {
                    st.sleep = None;
                    self.sleep_token.fetch_add(1, Ordering::SeqCst);
                }
                if st.queue.repeat() == Repeat::One {
                    self.load(&mut st, 0, !stop_here);
                    self.seek_external(&mut st, 0);
                } else if st.queue.next_track().is_some() {
                    self.load(&mut st, 0, !stop_here);
                    self.persist(&st);
                    let ev = Self::changed_track(&st);
                    self.publish(&st, Some(ev));
                } else {
                    st.external = false;
                    st.status = Status::Stopped;
                    st.restore_ms = 0;
                    st.queue.jump(0);
                    self.refresh_current(&mut st);
                    self.persist(&st);
                    self.publish(&st, Some(PlayerEvent::Ended));
                }
            }
            YtReport::Error { code } => {
                let track = st.current.clone();
                let _ = self.app.emit(PLAYER_EVENT, &PlayerEvent::Error { message: format!("youtube:{code}"), track });
                st.errors_in_row += 1;
                let give_up = st.errors_in_row >= st.queue.len().max(1);
                if !give_up && st.queue.next_track().is_some() {
                    self.load(&mut st, 0, true);
                    let ev = Self::changed_track(&st);
                    self.publish(&st, Some(ev));
                } else {
                    st.external = false;
                    st.status = Status::Stopped;
                    self.publish(&st, Some(PlayerEvent::Stopped));
                }
            }
        }
    }

    // ---------------------------------------------------------- engine events

    pub fn on_engine_event(&self, ev: EngineEvent) {
        let mut st = lock(&self.st);
        if st.external || (!st.loaded && !matches!(ev, EngineEvent::External { .. })) {
            // A late event from before a YouTube video took over, or after a stop.
            return;
        }
        // Engine indices count from the start of its segment.
        let ev = match ev {
            EngineEvent::Started { index } => EngineEvent::Started { index: st.seg_start + index },
            EngineEvent::Error { index, message } => EngineEvent::Error { index: st.seg_start + index, message },
            e => e,
        };
        match ev {
            EngineEvent::Started { index } => {
                st.errors_in_row = 0;
                let auto = !st.awaiting_start;
                st.awaiting_start = false;
                if auto {
                    // Gapless hand-over or repeat-one restart: the previous song played out.
                    self.record_play(&mut st);
                    st.counted = false;
                    if st.sleep.as_ref().is_some_and(|s| s.end_of_track) {
                        st.queue.jump(index);
                        self.refresh_current(&mut st);
                        self.engine.pause();
                        self.engine.seek(0);
                        st.status = Status::Paused;
                        st.sleep = None;
                        self.sleep_token.fetch_add(1, Ordering::SeqCst);
                        self.persist(&st);
                        let ev = PlayerEvent::Paused { track: st.current.clone() };
                        self.publish(&st, Some(Self::changed_track(&st)));
                        self.publish(&st, Some(ev));
                        return;
                    }
                }
                let changed = st.queue.pos() != Some(index) || auto;
                st.queue.jump(index);
                st.status = Status::Playing;
                self.refresh_current(&mut st);
                if changed {
                    self.persist(&st);
                    let ev = Self::changed_track(&st);
                    self.publish(&st, Some(ev));
                } else {
                    self.publish(&st, None);
                }
            }
            EngineEvent::Ended => {
                self.record_play(&mut st);
                // The segment ended at a YouTube video (or wraps around to one): go on there.
                let seg_end = st.seg_start + st.seg_len;
                let n = st.queue.len();
                let next = if seg_end < n {
                    Some(seg_end)
                } else if st.queue.repeat() == Repeat::All && st.seg_len < n {
                    Some(0)
                } else if st.queue.repeat() == Repeat::Off {
                    self.autoplay_more(&mut st, false)
                } else {
                    None
                };
                if let Some(i) = next {
                    st.queue.jump(i);
                    let stop_here = st.sleep.as_ref().is_some_and(|s| s.end_of_track);
                    if stop_here {
                        st.sleep = None;
                        self.sleep_token.fetch_add(1, Ordering::SeqCst);
                    }
                    self.load(&mut st, 0, !stop_here);
                    self.persist(&st);
                    let ev = Self::changed_track(&st);
                    self.publish(&st, Some(ev));
                    return;
                }
                st.loaded = false;
                st.status = Status::Stopped;
                st.restore_ms = 0;
                if st.sleep.as_ref().is_some_and(|s| s.end_of_track) {
                    st.sleep = None;
                }
                st.queue.jump(0);
                self.refresh_current(&mut st);
                self.persist(&st);
                self.publish(&st, Some(PlayerEvent::Ended));
            }
            EngineEvent::Error { index, message } => {
                let track = st.queue.ids().get(index).and_then(|id| lock(&self.lib).track(*id).ok().flatten());
                let _ = self.app.emit(PLAYER_EVENT, &PlayerEvent::Error { message, track });
                if st.queue.pos() != Some(index) {
                    // A pre-loaded upcoming file failed; the engine already skips it.
                    return;
                }
                st.errors_in_row += 1;
                if st.errors_in_row >= st.queue.len().max(1) {
                    self.engine.stop();
                    st.loaded = false;
                    st.status = Status::Stopped;
                    self.publish(&st, Some(PlayerEvent::Stopped));
                    return;
                }
                // Skip the broken entry.
                st.queue.jump(index);
                if st.queue.next_track().is_some() || st.queue.repeat() == Repeat::All {
                    self.jump_engine(&mut st, true);
                    let ev = Self::changed_track(&st);
                    self.publish(&st, Some(ev));
                } else {
                    self.engine.stop();
                    st.loaded = false;
                    st.status = Status::Stopped;
                    self.publish(&st, Some(PlayerEvent::Ended));
                }
            }
            EngineEvent::Resync => {
                // The position sent earlier was measured while the engine was still loading.
                self.publish(&st, None);
            }
            EngineEvent::External { playing } => {
                let new = if playing { Status::Playing } else { Status::Paused };
                if st.status != new {
                    st.status = new;
                    let ev = if playing {
                        PlayerEvent::Resumed { track: st.current.clone() }
                    } else {
                        self.persist(&st);
                        PlayerEvent::Paused { track: st.current.clone() }
                    };
                    self.publish(&st, Some(ev));
                }
            }
        }
    }
}

fn sleep_worker<R: Runtime>(app: AppHandle<R>, token: u64, at: i64) {
    use tauri::Manager;
    loop {
        let Some(mc) = app.try_state::<crate::MusicCore<R>>() else { return };
        if !mc.player.sleep_valid(token) {
            return;
        }
        let left = at - now_ms();
        if left <= 0 {
            mc.player.sleep_fire(token);
            return;
        }
        std::thread::sleep(Duration::from_millis(left.clamp(100, 1000) as u64));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn q(ids: &[i64], at: usize, r: Repeat) -> Queue {
        let mut q = Queue::new();
        q.set(ids, at, false);
        q.set_repeat(r);
        q
    }

    #[test]
    fn short_queue_is_one_segment() {
        let ids: Vec<i64> = (1..=50).collect();
        assert_eq!(segment(&q(&ids, 30, Repeat::All)), (0, 50, Repeat::All));
    }

    #[test]
    fn long_queue_gets_a_window() {
        let ids: Vec<i64> = (1..=20_000).collect();
        assert_eq!(segment(&q(&ids, 0, Repeat::Off)), (0, WINDOW_AFTER + 1, Repeat::Off));
        assert_eq!(segment(&q(&ids, 5000, Repeat::All)), (5000 - WINDOW_BEFORE, WINDOW_BEFORE + WINDOW_AFTER + 1, Repeat::Off));
        assert_eq!(segment(&q(&ids, 19_999, Repeat::One)), (19_999 - WINDOW_BEFORE, WINDOW_BEFORE + 1, Repeat::One));
    }

    #[test]
    fn videos_end_the_segment() {
        let mut ids: Vec<i64> = (1..=10).collect();
        ids[6] = -7;
        assert_eq!(segment(&q(&ids, 2, Repeat::All)), (2, 4, Repeat::Off));
        let long: Vec<i64> = (1..=500).chain([-1]).collect();
        assert_eq!(segment(&q(&long, 0, Repeat::Off)).1, WINDOW_AFTER + 1);
    }
}
