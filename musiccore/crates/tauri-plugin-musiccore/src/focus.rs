//! Focus mode: FocusForest tells MusicCore when a focus session, a review or a break starts,
//! pauses and ends. MusicCore then plays, continues, lowers or pauses the music, as the user
//! chose for each session type, with a short fade, and remembers the last playlist used in
//! each session type.
//!
//! MusicCore never fights the user: it acts only when a session changes. If the user pauses or
//! changes the volume by hand, that stays until the next change of session.
//!
//! Event: `musiccore://focus` (a [`FocusStatus`]) after every change.

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, MutexGuard};
use std::time::Duration;

use musiccore_core::now_ms;
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, Runtime};

use crate::player::Status;
use crate::{Error, MusicCore, Result};

pub const FOCUS_EVENT: &str = "musiccore://focus";
const SETTINGS_KEY: &str = "focus";
const LAST_KEY: &str = "focusLast";
const STEP: Duration = Duration::from_millis(50);

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// FocusForest's session types (its timer modes; a long break is a break of the long length).
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SessionType {
    Focus,
    Review,
    Break,
    LongBreak,
}

/// What happens to the music when a session of a type starts.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Action {
    /// Play the session's playlist (or continue it where it stopped).
    Play,
    /// Keep the music as it is; resume it if focus mode paused it.
    Continue,
    /// Keep playing, quieter.
    Lower,
    /// Fade out and pause.
    Pause,
    /// Leave the music alone.
    Nothing,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PlaylistKind {
    Local,
    Youtube,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaylistRef {
    pub kind: PlaylistKind,
    pub id: String,
    /// For display; the id is what counts.
    #[serde(default)]
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Rule {
    pub action: Action,
    /// Playlist for `Play`; none = the last playlist used in this session type.
    pub playlist: Option<PlaylistRef>,
    pub shuffle: bool,
}

impl Rule {
    fn new(action: Action) -> Self {
        Self { action, playlist: None, shuffle: false }
    }
}

impl Default for Rule {
    fn default() -> Self {
        Self::new(Action::Nothing)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct FocusSettings {
    pub enabled: bool,
    pub focus: Rule,
    pub review: Rule,
    #[serde(rename = "break")]
    pub short_break: Rule,
    pub long_break: Rule,
    /// "Lower": volume during the session, as a share of the normal volume (0.05–0.9).
    pub lower_to: f32,
    /// Length of fades in ms (0–10000).
    pub fade_ms: u32,
    /// Coming back to the same playlist continues where it stopped (otherwise it starts over).
    pub resume: bool,
}

impl Default for FocusSettings {
    fn default() -> Self {
        Self {
            enabled: true,
            focus: Rule::new(Action::Play),
            review: Rule::new(Action::Continue),
            short_break: Rule::new(Action::Pause),
            long_break: Rule::new(Action::Pause),
            lower_to: 0.3,
            fade_ms: 1500,
            resume: true,
        }
    }
}

impl FocusSettings {
    pub fn rule(&self, t: SessionType) -> &Rule {
        match t {
            SessionType::Focus => &self.focus,
            SessionType::Review => &self.review,
            SessionType::Break => &self.short_break,
            SessionType::LongBreak => &self.long_break,
        }
    }

    fn clamped(mut self) -> Self {
        self.lower_to = if self.lower_to.is_finite() { self.lower_to.clamp(0.05, 0.9) } else { 0.3 };
        self.fade_ms = self.fade_ms.min(10_000);
        self
    }
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct FocusStatus {
    pub enabled: bool,
    /// The running session, if FocusForest reported one.
    pub session: Option<SessionType>,
    /// FocusForest's timer is paused.
    pub paused: bool,
    pub since: i64,
    pub label: Option<String>,
    /// The music is lowered by focus mode.
    pub lowered: bool,
    /// Playlist focus mode started or continued in this session.
    pub playlist: Option<PlaylistRef>,
    /// Last playlist used in each session type.
    pub last: BTreeMap<SessionType, PlaylistRef>,
}

#[derive(Default)]
struct Live {
    session: Option<SessionType>,
    paused: bool,
    since: i64,
    label: Option<String>,
    /// The user's volume while focus mode has it changed (lowered, or faded out).
    base: Option<f32>,
    /// Volume focus mode set last (to notice when the user changed it).
    expected: Option<f32>,
    /// A fade is running (the volume is between values on purpose).
    fading: bool,
    lowered: bool,
    /// Focus mode paused the music (so it may resume it).
    we_paused: bool,
    /// Focus mode is in charge of the music in this run of sessions.
    managing: bool,
    /// Playlist in the queue, and the queue version it was started with.
    loaded: Option<(PlaylistRef, u64)>,
    playlist: Option<PlaylistRef>,
}

pub struct Focus {
    live: Mutex<Live>,
    /// Bumped by each new fade; a running fade stops when it changes.
    fade_gen: AtomicU64,
}

impl Default for Focus {
    fn default() -> Self {
        Self { live: Mutex::new(Live::default()), fade_gen: AtomicU64::new(0) }
    }
}

/// Plays a playlist from the start. Shared with the play commands.
pub(crate) fn start_playlist<R: Runtime>(mc: &MusicCore<R>, p: &PlaylistRef, start: usize, shuffle: Option<bool>) -> Result<()> {
    let ids = match p.kind {
        PlaylistKind::Local => lock(&mc.lib).playlist_track_ids(&p.id)?,
        PlaylistKind::Youtube => lock(&mc.lib).yt_queue_ids(&p.id)?,
    };
    if ids.is_empty() {
        return Err(Error::Other("playlist has no playable tracks".into()));
    }
    mc.player.play_ids(&ids, start.min(ids.len() - 1), shuffle);
    Ok(())
}

fn playlist_name<R: Runtime>(mc: &MusicCore<R>, kind: PlaylistKind, id: &str) -> String {
    let l = lock(&mc.lib);
    match kind {
        PlaylistKind::Local => l.playlists().ok().and_then(|v| v.into_iter().find(|p| p.id == id)).map(|p| p.name),
        PlaylistKind::Youtube => l.yt_playlists().ok().and_then(|v| v.into_iter().find(|p| p.id == id)).map(|p| p.title),
    }
    .unwrap_or_default()
}

impl Focus {
    pub fn settings<R: Runtime>(mc: &MusicCore<R>) -> FocusSettings {
        lock(&mc.lib).get_setting::<FocusSettings>(SETTINGS_KEY).unwrap_or_default().clamped()
    }

    pub fn save_settings<R: Runtime>(&self, app: &AppHandle<R>, s: FocusSettings) -> Result<FocusStatus> {
        let mc = app.state::<MusicCore<R>>();
        Self::store_settings(&mc, &s)?;
        mc.sync.changed();
        Ok(self.emit(app))
    }

    /// Saves the settings without telling sync (used when they come from another device).
    pub(crate) fn store_settings<R: Runtime>(mc: &MusicCore<R>, s: &FocusSettings) -> Result<()> {
        let s = s.clone().clamped();
        if Self::settings(mc) != s {
            lock(&mc.lib).set_setting(SETTINGS_KEY, &s)?;
        }
        Ok(())
    }

    fn last<R: Runtime>(mc: &MusicCore<R>) -> BTreeMap<SessionType, PlaylistRef> {
        lock(&mc.lib).get_setting(LAST_KEY).unwrap_or_default()
    }

    pub fn status<R: Runtime>(&self, mc: &MusicCore<R>) -> FocusStatus {
        let enabled = Self::settings(mc).enabled;
        let last = Self::last(mc);
        let l = lock(&self.live);
        FocusStatus {
            enabled,
            session: l.session,
            paused: l.paused,
            since: l.since,
            label: l.label.clone(),
            lowered: l.lowered,
            playlist: l.playlist.clone(),
            last,
        }
    }

    fn emit<R: Runtime>(&self, app: &AppHandle<R>) -> FocusStatus {
        let s = self.status(&app.state::<MusicCore<R>>());
        let _ = app.emit(FOCUS_EVENT, &s);
        s
    }

    /// A playlist was started (by the user or by focus mode): remember it for the running session type.
    pub fn note_played<R: Runtime>(&self, mc: &MusicCore<R>, kind: PlaylistKind, id: &str) {
        let p = PlaylistRef { kind, id: id.to_string(), name: playlist_name(mc, kind, id) };
        let version = mc.player.snapshot().queue_version;
        let session = {
            let mut l = lock(&self.live);
            l.loaded = Some((p.clone(), version));
            if l.session.is_some() {
                l.playlist = Some(p.clone());
            }
            l.session
        };
        if let Some(t) = session {
            let mut last = Self::last(mc);
            if last.get(&t) != Some(&p) {
                last.insert(t, p);
                let _ = lock(&mc.lib).set_setting(LAST_KEY, &last);
            }
        }
    }

    // ------------------------------------------------------------- sessions

    pub fn session_start<R: Runtime>(&self, app: &AppHandle<R>, t: SessionType, label: Option<String>) -> Result<FocusStatus> {
        {
            let mut l = lock(&self.live);
            if l.session != Some(t) {
                l.playlist = None;
                l.since = now_ms();
            }
            l.session = Some(t);
            l.paused = false;
            l.label = label.filter(|s| !s.trim().is_empty()).map(|s| s.chars().take(80).collect());
        }
        let mc = app.state::<MusicCore<R>>();
        let s = Self::settings(&mc);
        if s.enabled {
            self.apply(app, &mc, &s, t, false)?;
        }
        Ok(self.emit(app))
    }

    /// FocusForest's timer was paused: the music pauses too (if focus mode is in charge).
    pub fn session_pause<R: Runtime>(&self, app: &AppHandle<R>) -> Result<FocusStatus> {
        let mc = app.state::<MusicCore<R>>();
        let s = Self::settings(&mc);
        let managing = {
            let mut l = lock(&self.live);
            l.paused = true;
            l.managing
        };
        if s.enabled && managing && mc.player.snapshot().status == Status::Playing {
            self.fade_out_pause(app, &mc, s.fade_ms);
        }
        Ok(self.emit(app))
    }

    pub fn session_resume<R: Runtime>(&self, app: &AppHandle<R>) -> Result<FocusStatus> {
        let mc = app.state::<MusicCore<R>>();
        let s = Self::settings(&mc);
        let t = {
            let mut l = lock(&self.live);
            l.paused = false;
            l.session
        };
        if let (true, Some(t)) = (s.enabled, t) {
            self.apply(app, &mc, &s, t, true)?;
        }
        Ok(self.emit(app))
    }

    /// The run of sessions is over (FocusForest's timer stopped): the music fades out.
    pub fn session_end<R: Runtime>(&self, app: &AppHandle<R>) -> Result<FocusStatus> {
        let mc = app.state::<MusicCore<R>>();
        let s = Self::settings(&mc);
        let managing = {
            let mut l = lock(&self.live);
            let m = l.managing;
            l.session = None;
            l.paused = false;
            l.label = None;
            l.playlist = None;
            l.managing = false;
            m
        };
        if s.enabled && managing {
            if mc.player.snapshot().status == Status::Playing {
                self.fade_out_pause(app, &mc, s.fade_ms);
            } else {
                self.restore(app, &mc, s.fade_ms);
            }
        }
        lock(&self.live).we_paused = false;
        Ok(self.emit(app))
    }

    /// Does what the rule of session type `t` says. `resuming`: after a timer pause (never restarts a playlist).
    fn apply<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, s: &FocusSettings, t: SessionType, resuming: bool) -> Result<()> {
        let rule = s.rule(t).clone();
        let snap = mc.player.snapshot();
        let playing = snap.status == Status::Playing;
        if playing {
            // Playing now (perhaps the user pressed play): nothing of ours to resume.
            lock(&self.live).we_paused = false;
        }
        match rule.action {
            Action::Nothing => {}
            Action::Pause => {
                lock(&self.live).managing = true;
                if playing {
                    self.fade_out_pause(app, mc, s.fade_ms);
                } else {
                    self.restore(app, mc, 0);
                }
            }
            Action::Lower => {
                let we_paused = {
                    let mut l = lock(&self.live);
                    l.managing = true;
                    l.we_paused
                };
                if playing || we_paused {
                    self.lower(app, mc, s, !playing);
                }
            }
            Action::Continue => {
                let we_paused = {
                    let mut l = lock(&self.live);
                    l.managing = true;
                    l.we_paused
                };
                if !playing && we_paused {
                    self.fade_in_play(app, mc, s.fade_ms);
                } else {
                    self.restore(app, mc, s.fade_ms);
                }
            }
            Action::Play => {
                lock(&self.live).managing = true;
                let target = rule.playlist.clone().or_else(|| Self::last(mc).get(&t).cloned());
                let loaded = lock(&self.live).loaded.clone();
                let same = match (&target, &loaded) {
                    (Some(tg), Some((p, v))) => p.kind == tg.kind && p.id == tg.id && *v == snap.queue_version,
                    _ => false,
                };
                match target {
                    Some(tg) if !same && !resuming || (same && !s.resume && !resuming && !playing) => {
                        self.prepare_fade_in(mc, s.fade_ms);
                        match start_playlist(mc, &tg, 0, Some(rule.shuffle)) {
                            Ok(()) => {
                                self.note_played(mc, tg.kind, &tg.id);
                                self.fade_to_base(app, mc, s.fade_ms);
                            }
                            Err(_) => {
                                // Playlist gone or empty: play what is queued.
                                self.restore(app, mc, 0);
                                if !playing && snap.queue_length > 0 {
                                    self.fade_in_play(app, mc, s.fade_ms);
                                }
                            }
                        }
                    }
                    other => {
                        if let Some(tg) = other {
                            lock(&self.live).playlist = Some(tg);
                        }
                        if !playing && snap.queue_length > 0 {
                            self.fade_in_play(app, mc, s.fade_ms);
                        } else {
                            self.restore(app, mc, s.fade_ms);
                        }
                    }
                }
            }
        }
        Ok(())
    }

    // ---------------------------------------------------------------- volume

    /// The volume focus mode returns to: the user's, unless they changed it meanwhile.
    fn base_volume<R: Runtime>(&self, mc: &MusicCore<R>) -> f32 {
        let cur = mc.player.snapshot().volume;
        let mut l = lock(&self.live);
        if l.fading {
            return l.base.unwrap_or(cur);
        }
        match (l.base, l.expected) {
            (Some(b), Some(e)) if (cur - e).abs() < 0.02 => b,
            (Some(b), None) => b,
            _ => {
                // The user set the volume by hand: that is the volume now.
                l.base = None;
                cur
            }
        }
    }

    fn remember_base<R: Runtime>(&self, mc: &MusicCore<R>) -> f32 {
        let b = self.base_volume(mc);
        lock(&self.live).base = Some(b);
        b
    }

    /// Fades from the current volume to `to`; `then` runs at the end unless another fade took over.
    fn fade<R: Runtime>(&self, app: &AppHandle<R>, to: f32, ms: u32, then: impl FnOnce(&MusicCore<R>) + Send + 'static) {
        let my = self.fade_gen.fetch_add(1, Ordering::SeqCst) + 1;
        let mc = app.state::<MusicCore<R>>();
        let from = mc.player.snapshot().volume;
        let steps = (ms as u64 / STEP.as_millis() as u64).max(1);
        let instant = ms == 0 || (from - to).abs() < 0.005;
        {
            let mut l = lock(&self.live);
            l.expected = Some(to);
            l.fading = !instant;
        }
        if instant {
            mc.player.fade_step(to, true);
            then(&mc);
            return;
        }
        let app = app.clone();
        let spawned = std::thread::Builder::new().name("musiccore-fade".into()).spawn(move || {
            let mc = app.state::<MusicCore<R>>();
            for i in 1..=steps {
                std::thread::sleep(STEP);
                if mc.focus.fade_gen.load(Ordering::SeqCst) != my {
                    return;
                }
                let v = from + (to - from) * (i as f32 / steps as f32);
                mc.player.fade_step(v, i == steps);
            }
            lock(&mc.focus.live).fading = false;
            then(&mc);
        });
        if spawned.is_err() {
            lock(&self.live).fading = false;
            mc.player.fade_step(to, true);
        }
    }

    fn fade_out_pause<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, ms: u32) {
        let base = self.remember_base(mc);
        {
            let mut l = lock(&self.live);
            l.we_paused = true;
            l.lowered = false;
        }
        self.fade(app, 0.0, ms, move |mc| {
            mc.player.pause();
            // Back to the user's volume while silent, ready for the next play.
            mc.player.fade_step(base, true);
            let mut l = lock(&mc.focus.live);
            l.base = None;
            l.expected = None;
        });
    }

    fn prepare_fade_in<R: Runtime>(&self, mc: &MusicCore<R>, ms: u32) {
        self.remember_base(mc);
        // Another fade must not finish after this (e.g. pause the new music).
        self.fade_gen.fetch_add(1, Ordering::SeqCst);
        if ms > 0 {
            mc.player.fade_step(0.0, false);
            lock(&self.live).expected = Some(0.0);
        }
    }

    fn fade_in_play<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, ms: u32) {
        self.prepare_fade_in(mc, ms);
        mc.player.play();
        lock(&self.live).we_paused = false;
        self.fade_to_base(app, mc, ms);
    }

    fn fade_to_base<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, ms: u32) {
        let base = self.base_volume(mc);
        {
            let mut l = lock(&self.live);
            l.lowered = false;
            l.we_paused = false;
        }
        self.fade(app, base, ms, |mc| {
            let mut l = lock(&mc.focus.live);
            l.base = None;
            l.expected = None;
        });
    }

    /// Undo a lowering (if any) without starting anything.
    fn restore<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, ms: u32) {
        let lowered = lock(&self.live).lowered;
        if lowered || lock(&self.live).base.is_some() {
            let base = self.base_volume(mc);
            lock(&self.live).lowered = false;
            self.fade(app, base, ms, |mc| {
                let mut l = lock(&mc.focus.live);
                l.base = None;
                l.expected = None;
            });
        }
    }

    fn lower<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, s: &FocusSettings, start: bool) {
        let base = self.remember_base(mc);
        let to = (base * s.lower_to).max(0.0);
        if start {
            self.fade_gen.fetch_add(1, Ordering::SeqCst);
            mc.player.fade_step(0.0, false);
            mc.player.play();
        }
        {
            let mut l = lock(&self.live);
            l.lowered = true;
            l.we_paused = false;
        }
        // Stays lowered (base kept) until the next session type restores it.
        self.fade(app, to, s.fade_ms, |_| {});
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn settings_shape() {
        let s = FocusSettings::default();
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["break"]["action"], "pause");
        assert_eq!(v["longBreak"]["action"], "pause");
        assert_eq!(v["focus"]["action"], "play");
        let back: FocusSettings =
            serde_json::from_value(serde_json::json!({"enabled": true, "lowerTo": 5, "fadeMs": 99999, "break": {"action": "lower"}}))
                .unwrap();
        let back = back.clamped();
        assert_eq!((back.lower_to, back.fade_ms, back.short_break.action, back.focus.action), (0.9, 10_000, Action::Lower, Action::Play));
        let t: SessionType = serde_json::from_str("\"longBreak\"").unwrap();
        assert_eq!(t, SessionType::LongBreak);
    }
}
