//! "What plays on my other devices", through the same Nextcloud as sync.
//!
//! Every device keeps one small file `musiccore/now/<device>.json` with its current song,
//! position and state, written when something changes (and once a minute while playing).
//! Other devices read the folder and show it. Remote control: a device writes
//! `musiccore/now/<target>.cmd.json`; the target reads it and acts (play, pause, next, …).
//!
//! A Nextcloud has no push, so this polls: every 20 s normally, every 4 s while someone
//! has the devices view open (each device says so in its file). Nothing runs without sync.

use std::collections::HashMap;
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender};
use std::sync::{Mutex, MutexGuard};
use std::time::{Duration, Instant};

use musiccore_core::dav::Dav;
use musiccore_core::now_ms;
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, Runtime};

use crate::player::Status;
use crate::sync::SyncSession;
use crate::{Control, Error, MusicCore, Result};

pub const NOW_DIR: &str = "musiccore/now";
pub const REMOTE_EVENT: &str = "musiccore://remote";

const TICK: Duration = Duration::from_secs(1);
const POLL_SLOW: Duration = Duration::from_secs(20);
const POLL_FAST: Duration = Duration::from_secs(4);
const HEARTBEAT_MS: i64 = 60_000;
/// Someone looked at the devices view this recently: answer commands quickly.
const WATCH_FRESH_MS: i64 = 120_000;

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// One device's player, as written to the Nextcloud.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct NowState {
    pub id: String,
    pub name: String,
    pub platform: String,
    /// playing | paused | stopped
    pub status: String,
    pub uid: Option<String>,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub position_ms: u64,
    /// When `position_ms` was taken (ms since 1970, the writer's clock).
    pub at: i64,
    /// This device shows the devices view right now.
    pub watching: bool,
    /// Sequence number of the last remote command this device carried out.
    pub done_cmd: u64,
}

impl Default for NowState {
    fn default() -> Self {
        Self {
            id: String::new(),
            name: String::new(),
            platform: String::new(),
            status: "stopped".into(),
            uid: None,
            title: String::new(),
            artist: String::new(),
            album: String::new(),
            duration_ms: 0,
            position_ms: 0,
            at: 0,
            watching: false,
            done_cmd: 0,
        }
    }
}

/// A remote command, written into the target's `.cmd.json`.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Cmd {
    pub seq: u64,
    /// play | pause | toggle | next | previous
    pub cmd: String,
    pub from: String,
    pub at: i64,
}

/// Another device's player, for the UI.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct RemoteNow {
    #[serde(flatten)]
    pub state: NowState,
    /// The same song on this device (to continue it here), if it is here.
    pub local_track_id: Option<i64>,
}

#[derive(Default)]
struct Inner {
    /// Other devices: id → (etag, state).
    others: HashMap<String, (String, NowState)>,
    cmd_etag: String,
    last_cmd: u64,
    watching: bool,
    /// Fast polling until then (a command was sent, or the view opened).
    fast_until: Option<Instant>,
    /// What was last written for this device, and when.
    published: Option<NowState>,
    published_at: i64,
    dir_ready: bool,
}

pub struct Remote {
    inner: Mutex<Inner>,
    wake: Mutex<Option<Sender<()>>>,
}

impl Default for Remote {
    fn default() -> Self {
        Self { inner: Mutex::new(Inner::default()), wake: Mutex::new(None) }
    }
}

fn status_str(s: &Status) -> &'static str {
    match s {
        Status::Playing => "playing",
        Status::Paused => "paused",
        Status::Stopped => "stopped",
    }
}

fn control_of(cmd: &str) -> Option<Control> {
    Some(match cmd {
        "play" => Control::Play,
        "pause" => Control::Pause,
        "toggle" => Control::Toggle,
        "next" => Control::Next,
        "previous" => Control::Previous,
        _ => return None,
    })
}

/// Where a state's position is now, by its own clock and ours.
fn position_now(s: &NowState, now: i64) -> u64 {
    if s.status == "playing" {
        let p = s.position_ms + (now - s.at).max(0) as u64;
        if s.duration_ms > 0 {
            p.min(s.duration_ms)
        } else {
            p
        }
    } else {
        s.position_ms
    }
}

impl Remote {
    fn poke(&self) {
        if let Some(tx) = lock(&self.wake).as_ref() {
            let _ = tx.send(());
        }
    }

    /// The UI shows (or stops showing) the devices view.
    pub fn watch(&self, on: bool) {
        {
            let mut i = lock(&self.inner);
            i.watching = on;
            if on {
                i.fast_until = Some(Instant::now() + Duration::from_secs(30));
            }
        }
        self.poke();
    }

    /// The other devices, newest first.
    pub fn list<R: Runtime>(&self, mc: &MusicCore<R>) -> Vec<RemoteNow> {
        let mut v: Vec<NowState> = lock(&self.inner).others.values().map(|(_, s)| s.clone()).collect();
        v.sort_by_key(|s| std::cmp::Reverse(s.at));
        let uids: Vec<&str> = v.iter().filter_map(|s| s.uid.as_deref()).collect();
        let here = crate::commands::lib(&mc.lib).tracks_by_uid(&uids).unwrap_or_default();
        v.into_iter()
            .map(|state| {
                let local_track_id = state.uid.as_ref().and_then(|u| here.get(u)).map(|t| t.id);
                RemoteNow { state, local_track_id }
            })
            .collect()
    }

    /// Sends a command to another device.
    pub fn command<R: Runtime>(&self, mc: &MusicCore<R>, device: &str, cmd: &str) -> Result<()> {
        if control_of(cmd).is_none() || device.is_empty() || !device.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
            return Err(Error::Other("remoteBadCommand".into()));
        }
        let dav = mc.sync.dav(&mc.lib)?.ok_or_else(|| Error::Other("nextcloudMissing".into()))?;
        let me = crate::commands::lib(&mc.lib).device_id()?;
        let c = Cmd { seq: now_ms() as u64, cmd: cmd.into(), from: me, at: now_ms() };
        let body = serde_json::to_vec(&c).map_err(musiccore_core::Error::from)?;
        dav.ensure_dir(NOW_DIR)?;
        dav.put_own(&format!("{NOW_DIR}/{device}.cmd.json"), &body, "application/json")?;
        lock(&self.inner).fast_until = Some(Instant::now() + Duration::from_secs(60));
        self.poke();
        Ok(())
    }

    /// Continues another device's song here, at its position, and pauses it there.
    pub fn play_here<R: Runtime>(&self, mc: &MusicCore<R>, device: &str) -> Result<()> {
        let st = lock(&self.inner).others.get(device).map(|(_, s)| s.clone()).ok_or_else(|| Error::Other("remoteGone".into()))?;
        let uid = st.uid.clone().ok_or_else(|| Error::Other("remoteNothing".into()))?;
        let track = crate::commands::lib(&mc.lib)
            .tracks_by_uid(&[uid.as_str()])?
            .remove(&uid)
            .ok_or_else(|| Error::Other("remoteNotHere".into()))?;
        let pos = position_now(&st, now_ms());
        if st.status == "playing" {
            // Best effort: the song starts here either way.
            let _ = self.command(mc, device, "pause");
        }
        mc.player.play_ids(&[track.id], 0, None);
        if pos > 2000 {
            mc.player.seek(pos);
        }
        Ok(())
    }

    /// This device's state from the player.
    fn local<R: Runtime>(&self, mc: &MusicCore<R>, id: &str, name: &str) -> NowState {
        let snap = mc.player.snapshot();
        let i = lock(&self.inner);
        let t = snap.track.as_ref();
        NowState {
            id: id.into(),
            name: name.into(),
            platform: crate::sync::platform().into(),
            status: if t.is_some() { status_str(&snap.status).into() } else { "stopped".into() },
            uid: t.map(|t| t.uid.clone()),
            title: t.map(|t| t.title.clone()).unwrap_or_default(),
            artist: t.map(|t| t.artist.clone()).unwrap_or_default(),
            album: t.map(|t| t.album.clone()).unwrap_or_default(),
            duration_ms: t.map(|t| t.duration_ms).unwrap_or(0),
            position_ms: snap.position_ms,
            at: if snap.position_at > 0 { snap.position_at } else { now_ms() },
            watching: i.watching,
            done_cmd: i.last_cmd,
        }
    }

    /// Writes this device's file when something others would see has changed.
    fn publish(&self, dav: &Dav, me: &NowState) -> Result<()> {
        let now = now_ms();
        let due = {
            let i = lock(&self.inner);
            match &i.published {
                None => true,
                Some(p) => {
                    let moved = position_now(p, now).abs_diff(position_now(me, now)) > 3000;
                    p.status != me.status
                        || p.uid != me.uid
                        || p.title != me.title
                        || p.name != me.name
                        || p.watching != me.watching
                        || p.done_cmd != me.done_cmd
                        || moved
                        || (me.status == "playing" && now - i.published_at > HEARTBEAT_MS)
                }
            }
        };
        if !due {
            return Ok(());
        }
        if !lock(&self.inner).dir_ready {
            dav.ensure_dir(NOW_DIR)?;
            lock(&self.inner).dir_ready = true;
        }
        let body = serde_json::to_vec(me).map_err(musiccore_core::Error::from)?;
        dav.put_own(&format!("{NOW_DIR}/{}.json", me.id), &body, "application/json")?;
        let mut i = lock(&self.inner);
        i.published = Some(me.clone());
        i.published_at = now;
        Ok(())
    }

    /// Reads the folder: the other devices' states and a command for this one.
    /// Returns true when the list for the UI changed.
    fn poll<R: Runtime>(&self, mc: &MusicCore<R>, dav: &Dav, me: &str) -> Result<bool> {
        let listed = dav.list(NOW_DIR)?;
        let mut changed = false;
        let mut present = Vec::new();
        for e in listed.iter().filter(|e| !e.dir) {
            if let Some(id) = e.name.strip_suffix(".cmd.json") {
                if id != me {
                    continue;
                }
                if lock(&self.inner).cmd_etag == e.etag && !e.etag.is_empty() {
                    continue;
                }
                if let Some((bytes, _)) = dav.get(&format!("{NOW_DIR}/{}", e.name))? {
                    lock(&self.inner).cmd_etag = e.etag.clone();
                    if let Ok(c) = serde_json::from_slice::<Cmd>(&bytes) {
                        let fresh = now_ms() - c.at < 5 * 60_000;
                        let new = c.seq > lock(&self.inner).last_cmd;
                        if new {
                            lock(&self.inner).last_cmd = c.seq;
                            if fresh {
                                if let Some(ctl) = control_of(&c.cmd) {
                                    mc.handle_control(ctl);
                                }
                            }
                        }
                    }
                }
                continue;
            }
            let Some(id) = e.name.strip_suffix(".json") else { continue };
            if id == me {
                continue;
            }
            present.push(id.to_string());
            let known = lock(&self.inner).others.get(id).map(|(t, _)| t.clone());
            if known.as_deref() == Some(e.etag.as_str()) && !e.etag.is_empty() {
                continue;
            }
            if let Some((bytes, etag)) = dav.get(&format!("{NOW_DIR}/{}", e.name))? {
                if let Ok(st) = serde_json::from_slice::<NowState>(&bytes) {
                    if st.id == id {
                        lock(&self.inner).others.insert(id.to_string(), (etag.unwrap_or_else(|| e.etag.clone()), st));
                        changed = true;
                    }
                }
            }
        }
        let mut i = lock(&self.inner);
        let before = i.others.len();
        i.others.retain(|id, _| present.contains(id));
        Ok(changed || before != i.others.len())
    }

    fn fast(&self) -> bool {
        let i = lock(&self.inner);
        let now = now_ms();
        i.watching
            || i.fast_until.is_some_and(|t| t > Instant::now())
            || i.others.values().any(|(_, s)| s.watching && now - s.at.max(0) < WATCH_FRESH_MS)
    }

    fn forget(&self) {
        let mut i = lock(&self.inner);
        let watching = i.watching;
        *i = Inner { watching, ..Default::default() };
    }
}

/// The remote thread: publishes this device's state and reads the others'.
pub fn start<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let (tx, rx): (Sender<()>, Receiver<()>) = std::sync::mpsc::channel();
    *lock(&app.state::<MusicCore<R>>().remote.wake) = Some(tx);
    std::thread::Builder::new()
        .name("musiccore-remote".into())
        .spawn(move || {
            let mut dav: Option<(Dav, (String, String))> = None;
            let mut next_poll = Instant::now() + Duration::from_secs(5);
            let mut backoff = Duration::ZERO;
            loop {
                let woken = match rx.recv_timeout(TICK) {
                    Ok(()) => true,
                    Err(RecvTimeoutError::Timeout) => false,
                    Err(RecvTimeoutError::Disconnected) => return,
                };
                let Some(mc) = app.try_state::<MusicCore<R>>() else { continue };
                let r = &mc.remote;
                // Sync set up? (Cheap check; the password is only read when the account changes.)
                let Some(account) = SyncSession::account(&mc.lib) else {
                    if dav.take().is_some() {
                        r.forget();
                        let _ = app.emit(REMOTE_EVENT, r.list(&mc));
                    }
                    continue;
                };
                if dav.as_ref().map(|d| &d.1) != Some(&account) {
                    r.forget();
                    dav = match mc.sync.dav(&mc.lib) {
                        Ok(Some(d)) => Some((d, account)),
                        _ => None,
                    };
                }
                let Some((d, _)) = dav.as_ref() else { continue };
                let Ok(me_id) = crate::commands::lib(&mc.lib).device_id() else { continue };
                let me = r.local(&mc, &me_id, &SyncSession::device_name(&mc.lib));
                let mut failed = r.publish(d, &me).is_err();
                if woken || Instant::now() >= next_poll {
                    match r.poll(&mc, d, &me_id) {
                        Ok(changed) => {
                            if changed || woken {
                                let _ = app.emit(REMOTE_EVENT, r.list(&mc));
                            }
                        }
                        Err(_) => failed = true,
                    }
                    backoff = if failed { (backoff * 2).clamp(Duration::from_secs(30), Duration::from_secs(300)) } else { Duration::ZERO };
                    next_poll = Instant::now() + if r.fast() { POLL_FAST } else { POLL_SLOW } + backoff;
                }
            }
        })
        .map_err(|e| Error::Other(e.to_string()))?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn position_runs_while_playing() {
        let s = NowState { status: "playing".into(), position_ms: 10_000, at: 1_000, duration_ms: 20_000, ..Default::default() };
        assert_eq!(position_now(&s, 6_000), 15_000);
        assert_eq!(position_now(&s, 60_000), 20_000);
        let p = NowState { status: "paused".into(), ..s };
        assert_eq!(position_now(&p, 60_000), 10_000);
    }

    #[test]
    fn commands() {
        assert!(control_of("next").is_some());
        assert!(control_of("rm -rf").is_none());
    }
}
