//! Player: queue, play state, play counting, sleep timer and persistence.
//! The engine only plays a list; every decision lives here, identical on desktop and Android.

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
    queue_version: u64,
    current: Option<Track>,
    restore_ms: u64,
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
                sleep: None,
                queue_version: 1,
                current,
                restore_ms: p.position_ms,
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
        let p = Persisted { queue: st.queue.clone(), position_ms: self.position(st), volume: Some(st.volume), eq: st.eq.clone() };
        let _ = lock(&self.lib).set_setting("player", &p);
    }

    /// Song details changed in the library (e.g. recognition): show them in the player too.
    pub fn refresh_tracks(&self) {
        let mut st = lock(&self.st);
        self.refresh_current(&mut st);
        self.publish(&st, None);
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
        if dur > 0 && st.loaded && self.engine.position_ms() >= COUNT_MAX_MS.min(dur / 2) {
            self.record_play(st);
        }
    }

    /// Hands the whole queue to the engine and starts the current entry.
    fn load(&self, st: &mut State, start_ms: u64, play: bool) {
        let Some(pos) = st.queue.pos() else {
            self.engine.stop();
            st.loaded = false;
            st.status = Status::Stopped;
            return;
        };
        let items = self.items(&st.queue.ids());
        self.engine.set_list(items, pos, start_ms, play, st.queue.repeat());
        st.loaded = true;
        st.awaiting_start = play;
        st.counted = false;
        st.restore_ms = 0;
        st.status = if play { Status::Playing } else { Status::Paused };
        self.refresh_current(st);
    }

    /// The queue changed around a song that keeps playing.
    fn sync_list(&self, st: &mut State) {
        st.queue_version += 1;
        if st.loaded {
            if let Some(pos) = st.queue.pos() {
                self.engine.update_list(self.items(&st.queue.ids()), pos, st.queue.repeat());
            }
        }
    }

    fn jump_engine(&self, st: &mut State, play: bool) {
        if !st.loaded {
            self.load(st, 0, play);
            return;
        }
        if let Some(pos) = st.queue.pos() {
            self.engine.jump(pos, play);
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
        if st.loaded {
            self.engine.play();
            st.status = Status::Playing;
        } else {
            let start = st.restore_ms;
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
        st.restore_ms = 0;
        st.status = Status::Stopped;
        self.persist(&st);
        self.publish(&st, Some(PlayerEvent::Stopped));
    }

    pub fn next(&self) {
        let mut st = lock(&self.st);
        self.maybe_count(&mut st);
        let play = st.status == Status::Playing;
        if st.queue.next_track().is_some() {
            self.jump_engine(&mut st, play);
            self.persist(&st);
            let ev = Self::changed_track(&st);
            self.publish(&st, Some(ev));
        }
    }

    pub fn previous(&self) {
        let mut st = lock(&self.st);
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

    pub fn seek(&self, ms: u64) {
        let mut st = lock(&self.st);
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
        if st.loaded {
            if let Some(pos) = st.queue.pos() {
                self.engine.update_list(self.items(&st.queue.ids()), pos, r);
            }
        }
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

    // ---------------------------------------------------------- engine events

    pub fn on_engine_event(&self, ev: EngineEvent) {
        let mut st = lock(&self.st);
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
