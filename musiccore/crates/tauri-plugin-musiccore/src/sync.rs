//! Nextcloud sync for the plugin: the account, a small scheduler thread, and the optional
//! music-file transfers. The merging itself is in `musiccore_core::sync`.
//!
//! * The account is FocusForest's own Nextcloud account: the host passes server, user and
//!   app password with `sync_set_account` (the standalone app asks for them). The app
//!   password goes to the system's protected storage (see `secrets.rs`), never the database.
//! * When: about 10 s after start, 30 s after a change (play counts alone wait for the next
//!   round), and every 15 minutes if the shared file changed (one HEAD request).
//! * Music files are uploaded only if the user turned "uploadFiles" on; downloading is
//!   always a click ("Download missing songs" of a playlist).
//!
//! Events: `musiccore://sync` (status after each step), `musiccore://sync-transfer` (progress).

use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};

use musiccore_core::dav::{normalize_server, Dav};
use musiccore_core::db::Library;
use musiccore_core::now_ms;
use musiccore_core::sync::{self as cs, file_path, Me, Stamped, FILES_DIR, STATE_FILE};
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, Runtime};

use crate::secrets::SecretStore;
use crate::{Error, MusicCore, Result};

pub const SYNC_EVENT: &str = "musiccore://sync";
pub const TRANSFER_EVENT: &str = "musiccore://sync-transfer";
/// Credential name of the Nextcloud app password.
pub const SECRET_KEY: &str = "nextcloud";
const SETTINGS_KEY: &str = "sync";
const SHARED_SETTINGS_KEY: &str = "syncSettings";

const FIRST_RUN: Duration = Duration::from_secs(10);
const AFTER_CHANGE: Duration = Duration::from_secs(30);
const CHECK_EVERY: Duration = Duration::from_secs(15 * 60);

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// What is kept in the database (no password).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
struct Saved {
    server: String,
    user: String,
    device_name: String,
    upload_files: bool,
    /// Copy every song between the devices: upload all, download what the others have.
    copy_all: bool,
    last_sync: i64,
    last_error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncStatus {
    /// Server, user and app password are known.
    pub configured: bool,
    pub server: String,
    pub user: String,
    pub device_id: String,
    pub device_name: String,
    pub upload_files: bool,
    /// Every song is copied between the devices (upload all, download all).
    pub copy_all: bool,
    /// Songs the other devices have and this one does not (yet).
    pub from_other_devices: u32,
    /// The app password is kept by the system (Credential Manager / Android Keystore).
    pub secure_storage: bool,
    pub running: bool,
    pub last_sync: i64,
    /// Short code of the last failure (e.g. `nextcloudLogin`), cleared by the next success.
    pub last_error: Option<String>,
    pub transfer: Option<Transfer>,
}

/// A running upload or download of music files.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Transfer {
    /// upload | download
    pub kind: &'static str,
    pub done: u32,
    pub total: u32,
    pub bytes: u64,
    pub total_bytes: u64,
    pub title: String,
}

/// A song of a playlist that is not on this device.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Missing {
    #[serde(flatten)]
    pub song: cs::MissingSong,
    /// Device that has it, if known.
    pub device: Option<String>,
    /// Its file is in the Nextcloud (another device uploaded it).
    pub available: bool,
}

pub enum Wake {
    /// Sync now (button, account just set).
    Now,
    /// Something shared changed here: sync soon.
    Changed,
}

pub struct SyncSession {
    store: Box<dyn SecretStore>,
    wake: Mutex<Option<Sender<Wake>>>,
    run: Mutex<()>,
    running: AtomicBool,
    transfer: Mutex<Option<Transfer>>,
    cancel: Mutex<Option<Arc<AtomicBool>>>,
    /// ETag of state.json after the last sync (to skip rounds when nothing changed).
    seen_etag: Mutex<Option<String>>,
    dirty: AtomicBool,
}

fn code(e: &Error) -> String {
    match e {
        Error::Core(musiccore_core::Error::Auth(c)) | Error::Core(musiccore_core::Error::Other(c)) => c.clone(),
        Error::Core(musiccore_core::Error::Net(c)) if c == "syncBusy" => c.clone(),
        Error::Core(musiccore_core::Error::Net(_)) => "network".into(),
        e => e.to_string(),
    }
}

impl SyncSession {
    pub fn new(store: Box<dyn SecretStore>) -> Self {
        Self {
            store,
            wake: Mutex::new(None),
            run: Mutex::new(()),
            running: AtomicBool::new(false),
            transfer: Mutex::new(None),
            cancel: Mutex::new(None),
            seen_etag: Mutex::new(None),
            dirty: AtomicBool::new(false),
        }
    }

    fn saved(lib: &Mutex<Library>) -> Saved {
        let mut s: Saved = lock(lib).get_setting(SETTINGS_KEY).unwrap_or_default();
        if s.device_name.trim().is_empty() {
            s.device_name = default_device_name();
        }
        s
    }

    fn save(lib: &Mutex<Library>, s: &Saved) -> Result<()> {
        lock(lib).set_setting(SETTINGS_KEY, s)?;
        Ok(())
    }

    fn configured(&self, s: &Saved) -> bool {
        !s.server.is_empty() && !s.user.is_empty() && self.store.get().is_some()
    }

    pub fn status(&self, lib: &Mutex<Library>) -> SyncStatus {
        let s = Self::saved(lib);
        let device_id = lock(lib).device_id().unwrap_or_default();
        SyncStatus {
            configured: self.configured(&s),
            device_id,
            server: s.server,
            user: s.user,
            device_name: s.device_name,
            upload_files: s.upload_files,
            copy_all: s.copy_all,
            from_other_devices: lock(lib).missing_from_devices().map(|v| v.len() as u32).unwrap_or(0),
            secure_storage: self.store.secure(),
            running: self.running.load(Ordering::Relaxed),
            last_sync: s.last_sync,
            last_error: s.last_error,
            transfer: lock(&self.transfer).clone(),
        }
    }

    /// This device's name for the other devices.
    pub(crate) fn device_name(lib: &Mutex<Library>) -> String {
        Self::saved(lib).device_name
    }

    /// Server and user, if sync is set up (no password lookup: cheap to call often).
    pub(crate) fn account(lib: &Mutex<Library>) -> Option<(String, String)> {
        let s = Self::saved(lib);
        (!s.server.is_empty() && !s.user.is_empty()).then_some((s.server, s.user))
    }

    pub(crate) fn dav(&self, lib: &Mutex<Library>) -> Result<Option<Dav>> {
        let s = Self::saved(lib);
        match self.store.get() {
            Some(pw) if !s.server.is_empty() && !s.user.is_empty() => Ok(Some(Dav::new(&s.server, &s.user, &pw)?)),
            _ => Ok(None),
        }
    }

    /// Checks the account with the server, then keeps it. A different account starts afresh.
    pub fn set_account(&self, lib: &Mutex<Library>, server: &str, user: &str, password: &str) -> Result<()> {
        let dav = Dav::new(server, user, password)?;
        dav.check()?;
        let server = normalize_server(server)?;
        let user = user.trim().to_string();
        let mut s = Self::saved(lib);
        if s.server != server || s.user != user {
            forget_cloud_state(lib)?;
            *lock(&self.seen_etag) = None;
            s.last_sync = 0;
        }
        self.store.set(password)?;
        s.server = server;
        s.user = user;
        s.last_error = None;
        Self::save(lib, &s)?;
        self.wake(Wake::Now);
        Ok(())
    }

    /// Signs out of sync on this device. Nothing is deleted, here or in the Nextcloud.
    pub fn forget(&self, lib: &Mutex<Library>) -> Result<()> {
        self.cancel_transfer();
        self.store.delete();
        let mut s = Self::saved(lib);
        s.server.clear();
        s.user.clear();
        s.last_error = None;
        s.last_sync = 0;
        Self::save(lib, &s)?;
        forget_cloud_state(lib)?;
        *lock(&self.seen_etag) = None;
        Ok(())
    }

    pub fn set_options(
        &self,
        lib: &Mutex<Library>,
        device_name: Option<String>,
        upload_files: Option<bool>,
        copy_all: Option<bool>,
    ) -> Result<()> {
        let mut s = Self::saved(lib);
        let mut changed = false;
        if let Some(n) = device_name {
            let n: String = n.trim().chars().take(40).collect();
            changed |= n != s.device_name;
            s.device_name = if n.is_empty() { default_device_name() } else { n };
        }
        if let Some(u) = upload_files {
            changed |= u != s.upload_files;
            s.upload_files = u;
            if !u {
                self.cancel_transfer();
            }
        }
        if let Some(c) = copy_all {
            changed |= c != s.copy_all;
            s.copy_all = c;
            if !c {
                self.cancel_transfer();
            }
        }
        Self::save(lib, &s)?;
        if changed {
            // The device name travels with the index and the shared file.
            lock(lib).set_setting("syncIndexHash", "")?;
            self.wake(Wake::Now);
        }
        Ok(())
    }

    pub fn attach(&self, tx: Sender<Wake>) {
        *lock(&self.wake) = Some(tx);
    }

    pub fn wake(&self, w: Wake) {
        if let Some(tx) = lock(&self.wake).as_ref() {
            let _ = tx.send(w);
        }
    }

    /// A shared thing changed on this device (playlist, favorite, lyrics fix, settings…).
    pub fn changed(&self) {
        self.dirty.store(true, Ordering::Relaxed);
        self.wake(Wake::Changed);
    }

    pub fn cancel_transfer(&self) {
        if let Some(c) = lock(&self.cancel).as_ref() {
            c.store(true, Ordering::Relaxed);
        }
    }

    fn me<R: Runtime>(&self, mc: &MusicCore<R>) -> Result<Me> {
        let s = Self::saved(&mc.lib);
        // Separate statements: a lock taken inside the struct expression would be held to its end.
        let id = lock(&mc.lib).device_id()?;
        let settings = Some(shared_settings(mc)?);
        Ok(Me { id, name: s.device_name, platform: platform().into(), settings })
    }

    /// Is there anything to do? (A change here, or the shared file changed.)
    fn worth_it(&self, lib: &Mutex<Library>, dav: &Dav) -> bool {
        // Copying all songs: the other devices' libraries may have grown; always look.
        if self.dirty.load(Ordering::Relaxed) || Self::saved(lib).copy_all {
            return true;
        }
        let seen = lock(&self.seen_etag).clone();
        match (seen, dav.etag(STATE_FILE)) {
            (Some(old), Ok(Some(now))) => old != now,
            _ => true,
        }
    }

    /// One full round. `only_if_needed`: skip when nothing changed anywhere.
    pub fn run<R: Runtime>(&self, app: &AppHandle<R>, only_if_needed: bool) -> Result<Option<cs::Outcome>> {
        let mc = app.state::<MusicCore<R>>();
        let Some(dav) = self.dav(&mc.lib)? else { return Ok(None) };
        let _one = lock(&self.run);
        if only_if_needed && !self.worth_it(&mc.lib, &dav) {
            return Ok(None);
        }
        self.running.store(true, Ordering::Relaxed);
        let _ = app.emit(SYNC_EVENT, self.status(&mc.lib));
        let r = self.round(app, &mc, &dav);
        self.running.store(false, Ordering::Relaxed);
        let mut s = Self::saved(&mc.lib);
        match &r {
            Ok(_) => {
                s.last_sync = now_ms();
                s.last_error = None;
            }
            Err(e) => {
                let c = code(e);
                if s.last_error.as_deref() != Some(c.as_str()) {
                    let _ = lock(&mc.lib).sync_log_add("error", "", &c);
                }
                s.last_error = Some(c);
            }
        }
        let _ = Self::save(&mc.lib, &s);
        let _ = app.emit(SYNC_EVENT, self.status(&mc.lib));
        r.map(Some)
    }

    fn round<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, dav: &Dav) -> Result<cs::Outcome> {
        self.dirty.store(false, Ordering::Relaxed);
        let me = self.me(mc)?;
        let out = match cs::sync_state(&mc.lib, dav, &me) {
            Ok(o) => o,
            Err(e) => {
                self.dirty.store(true, Ordering::Relaxed);
                return Err(e.into());
            }
        };
        if let Some(st) = &out.received.settings {
            apply_shared_settings(mc, st)?;
        }
        if out.received.playlists + out.received.songs > 0 {
            mc.player.refresh_tracks();
            let _ = lock(&mc.lib).sync_log_add("sync", "", &format!("{}|{}", out.received.playlists, out.received.songs));
        }
        if out.repaired {
            let _ = lock(&mc.lib).sync_log_add("error", "", "syncRepaired");
        }
        cs::sync_index(&mc.lib, dav, &me)?;
        *lock(&self.seen_etag) = dav.etag(STATE_FILE).ok().flatten();
        let saved = Self::saved(&mc.lib);
        if saved.upload_files || saved.copy_all {
            self.upload(app, mc, dav)?;
        }
        if saved.copy_all {
            let todo = self.available(mc, dav, None)?;
            if !todo.is_empty() {
                let cancel = self.begin_download(&todo);
                self.fetch(app, dav, todo, cancel);
            }
        }
        Ok(out)
    }

    // -------------------------------------------------------------- transfers

    fn begin(&self, t: Transfer) -> Arc<AtomicBool> {
        let c = Arc::new(AtomicBool::new(false));
        *lock(&self.cancel) = Some(c.clone());
        *lock(&self.transfer) = Some(t);
        c
    }

    fn end(&self) {
        *lock(&self.cancel) = None;
        *lock(&self.transfer) = None;
    }

    fn progress<R: Runtime>(&self, app: &AppHandle<R>, last: &mut Instant, f: impl FnOnce(&mut Transfer)) {
        let snap = {
            let mut g = lock(&self.transfer);
            let Some(t) = g.as_mut() else { return };
            f(t);
            t.clone()
        };
        if last.elapsed() >= Duration::from_millis(400) {
            *last = Instant::now();
            let _ = app.emit(TRANSFER_EVENT, &snap);
        }
    }

    /// Uploads the songs the Nextcloud does not have yet: those of playlists and favorites,
    /// or all of them when every song is copied between the devices.
    fn upload<R: Runtime>(&self, app: &AppHandle<R>, mc: &MusicCore<R>, dav: &Dav) -> Result<()> {
        let there: HashSet<String> = dav.list(FILES_DIR)?.into_iter().filter(|e| !e.dir).map(|e| e.name).collect();
        let all = Self::saved(&mc.lib).copy_all;
        let candidates = {
            let l = lock(&mc.lib);
            if all {
                l.upload_candidates_all()?
            } else {
                l.upload_candidates()?
            }
        };
        let todo: Vec<_> = candidates
            .into_iter()
            .filter(|u| !there.contains(file_path(&u.uid, &u.ext).trim_start_matches(&format!("{FILES_DIR}/"))))
            .filter(|u| Path::new(&u.path).is_file())
            .collect();
        if todo.is_empty() {
            return Ok(());
        }
        dav.ensure_dir(FILES_DIR)?;
        let total_bytes = todo.iter().map(|u| u.size).sum();
        let cancel =
            self.begin(Transfer { kind: "upload", done: 0, total: todo.len() as u32, bytes: 0, total_bytes, title: String::new() });
        let mut last = Instant::now() - Duration::from_secs(1);
        let mut done = 0;
        let mut base = 0u64;
        let mut result = Ok(());
        for u in &todo {
            if cancel.load(Ordering::Relaxed)
                || !{
                    let s = Self::saved(&mc.lib);
                    s.upload_files || s.copy_all
                }
            {
                break;
            }
            self.progress(app, &mut last, |t| t.title = u.title.clone());
            let r = dav.upload(&file_path(&u.uid, &u.ext), Path::new(&u.path), &cancel, &mut |b| {
                self.progress(app, &mut last, |t| t.bytes = base + b);
            });
            match r {
                Ok(()) => {
                    done += 1;
                    base += u.size;
                    self.progress(app, &mut last, |t| t.done = done);
                }
                Err(musiccore_core::Error::Other(c)) if c == "cancelled" => break,
                Err(e) => {
                    result = Err(e.into());
                    break;
                }
            }
        }
        self.end();
        if done > 0 {
            lock(&mc.lib).sync_log_add("upload", "", &done.to_string())?;
        }
        let _ = app.emit(SYNC_EVENT, self.status(&mc.lib));
        result
    }

    /// Songs of a playlist that are not on this device.
    pub fn missing<R: Runtime>(&self, mc: &MusicCore<R>, playlist: &str) -> Result<Vec<Missing>> {
        let songs = lock(&mc.lib).missing_songs(Some(playlist))?;
        if songs.is_empty() {
            return Ok(vec![]);
        }
        let files: HashSet<String> = match self.dav(&mc.lib)? {
            Some(d) => d.list(FILES_DIR).unwrap_or_default().into_iter().map(|e| e.name).collect(),
            None => HashSet::new(),
        };
        let l = lock(&mc.lib);
        songs
            .into_iter()
            .map(|s| {
                let device = l.remote_copy(&s.uid)?.map(|r| r.0);
                let available = files.iter().any(|f| f.split('.').next() == Some(s.uid.as_str()));
                Ok(Missing { song: s, device, available })
            })
            .collect()
    }

    /// Missing songs whose file another device uploaded: of a playlist, or (None) every song the
    /// other devices have. With the file's name in the Nextcloud and its size.
    fn available<R: Runtime>(&self, mc: &MusicCore<R>, dav: &Dav, playlist: Option<&str>) -> Result<Vec<(cs::MissingSong, String, u64)>> {
        let files: Vec<(String, u64)> = dav.list(FILES_DIR)?.into_iter().filter(|e| !e.dir).map(|e| (e.name, e.size)).collect();
        let songs = {
            let l = lock(&mc.lib);
            match playlist {
                Some(p) => l.missing_songs(Some(p))?,
                None => l.missing_from_devices()?,
            }
        };
        Ok(songs
            .into_iter()
            .filter_map(|s| {
                let f = files.iter().find(|(n, _)| n.split('.').next() == Some(s.uid.as_str()))?;
                Some((s, f.0.clone(), f.1))
            })
            .collect())
    }

    fn begin_download(&self, todo: &[(cs::MissingSong, String, u64)]) -> Arc<AtomicBool> {
        let total_bytes = todo.iter().map(|t| t.2).sum();
        self.begin(Transfer { kind: "download", done: 0, total: todo.len() as u32, bytes: 0, total_bytes, title: String::new() })
    }

    /// Downloads the playlist's missing songs that another device uploaded, into the
    /// MusicCore download folder, then scans it. Returns how many will be downloaded.
    pub fn download_missing<R: Runtime>(&self, app: &AppHandle<R>, playlist: &str) -> Result<u32> {
        let mc = app.state::<MusicCore<R>>();
        let dav = self.dav(&mc.lib)?.ok_or_else(|| Error::Other("nextcloudMissing".into()))?;
        if lock(&self.transfer).is_some() {
            return Err(Error::Other("syncTransferRunning".into()));
        }
        let todo = self.available(&mc, &dav, Some(playlist))?;
        if todo.is_empty() {
            return Ok(0);
        }
        let n = todo.len() as u32;
        let cancel = self.begin_download(&todo);
        let app = app.clone();
        std::thread::Builder::new()
            .name("musiccore-download".into())
            .spawn(move || app.state::<MusicCore<R>>().sync.fetch(&app, &dav, todo, cancel))
            .map_err(|e| Error::Other(e.to_string()))?;
        Ok(n)
    }

    /// Downloads songs into the MusicCore download folder (adds it to the library), then
    /// scans. Runs on the calling thread; `begin_download` must have been called.
    fn fetch<R: Runtime>(&self, app: &AppHandle<R>, dav: &Dav, todo: Vec<(cs::MissingSong, String, u64)>, cancel: Arc<AtomicBool>) {
        let mc = app.state::<MusicCore<R>>();
        let dir = match download_dir(app)
            .and_then(|d| std::fs::create_dir_all(&d).map(|_| d).map_err(|e| musiccore_core::Error::from(e).into()))
        {
            Ok(d) => d,
            Err(e) => {
                self.end();
                let _ = lock(&mc.lib).sync_log_add("error", "", &code(&e));
                return;
            }
        };
        let mut last = Instant::now() - Duration::from_secs(1);
        let (mut done, mut base) = (0u32, 0u64);
        let mut failed = None;
        for (song, name, size) in &todo {
            if cancel.load(Ordering::Relaxed) {
                break;
            }
            let title = if song.title.is_empty() { name.clone() } else { song.title.clone() };
            self.progress(app, &mut last, |t| t.title = title.clone());
            let ext = name.rsplit('.').next().unwrap_or("bin");
            let dest = unique_path(&dir, &song.artist, &song.title, &song.uid, ext);
            let r = dav.download(&format!("{FILES_DIR}/{name}"), &dest, &cancel, &mut |b| {
                self.progress(app, &mut last, |t| t.bytes = base + b);
            });
            match r {
                Ok(()) => {
                    done += 1;
                    base += size;
                    self.progress(app, &mut last, |t| t.done = done);
                }
                Err(musiccore_core::Error::Other(c)) if c == "cancelled" => break,
                Err(e) => {
                    failed = Some(code(&Error::Core(e)));
                    break;
                }
            }
        }
        self.end();
        {
            let l = lock(&mc.lib);
            if done > 0 {
                let _ = l.sync_log_add("download", "", &done.to_string());
            }
            if let Some(c) = &failed {
                let _ = l.sync_log_add("error", "", c);
            }
        }
        if done > 0 {
            let folder = dir.to_string_lossy().to_string();
            // Already in the library (also as part of a library folder, e.g. Music\MusicCore inside Music)?
            let known = lock(&mc.lib).folders().map(|f| f.iter().any(|x| dir.starts_with(Path::new(&x.path)))).unwrap_or(false);
            if known || lock(&mc.lib).add_folder(&folder).is_ok() {
                // Scan (the new files keep their uids); if a scan is running, start one after it.
                for _ in 0..600 {
                    if crate::commands::start_scan(app.clone()).is_ok() {
                        break;
                    }
                    std::thread::sleep(Duration::from_millis(500));
                }
            }
        }
        let _ = app.emit(SYNC_EVENT, self.status(&mc.lib));
    }

    /// Deletes the music files this account uploaded (the folder `musiccore/files`).
    pub fn remove_uploads<R: Runtime>(&self, mc: &MusicCore<R>) -> Result<()> {
        let dav = self.dav(&mc.lib)?.ok_or_else(|| Error::Other("nextcloudMissing".into()))?;
        self.cancel_transfer();
        let mut s = Self::saved(&mc.lib);
        s.upload_files = false;
        Self::save(&mc.lib, &s)?;
        let _one = lock(&self.run);
        dav.delete(&format!("{FILES_DIR}/"))?;
        Ok(())
    }
}

/// Forgets what was learned from a Nextcloud account (other devices, last sync).
fn forget_cloud_state(lib: &Mutex<Library>) -> Result<()> {
    let l = lock(lib);
    l.set_setting("syncLastAt", &0i64)?;
    l.set_setting("syncIndexHash", "")?;
    for d in l.remote_devices()? {
        l.forget_remote_device(&d.id)?;
    }
    Ok(())
}

pub(crate) fn platform() -> &'static str {
    if cfg!(target_os = "android") {
        "android"
    } else if cfg!(windows) {
        "windows"
    } else {
        std::env::consts::OS
    }
}

fn default_device_name() -> String {
    let host = std::env::var("COMPUTERNAME").or_else(|_| std::env::var("HOSTNAME")).unwrap_or_default();
    let host = host.trim();
    match platform() {
        "android" => "Android".into(),
        "windows" if !host.is_empty() => host.into(),
        "windows" => "Windows PC".into(),
        _ if !host.is_empty() => host.into(),
        p => p.into(),
    }
}

/// Where downloaded songs go: Music/MusicCore on desktop, the app's own folder on Android.
fn download_dir<R: Runtime>(app: &AppHandle<R>) -> Result<PathBuf> {
    #[cfg(desktop)]
    if let Ok(d) = app.path().audio_dir() {
        return Ok(d.join("MusicCore"));
    }
    Ok(app.path().app_data_dir()?.join("musiccore").join("music"))
}

/// "Artist - Title.ext", made safe for file systems; another name if that one is taken.
fn unique_path(dir: &Path, artist: &str, title: &str, uid: &str, ext: &str) -> PathBuf {
    let clean = |s: &str| -> String {
        s.chars()
            .map(|c| if "<>:\"/\\|?*".contains(c) || c.is_control() { '_' } else { c })
            .collect::<String>()
            .trim()
            .trim_matches('.')
            .to_string()
    };
    let ext: String = ext.chars().filter(|c| c.is_ascii_alphanumeric()).take(5).collect();
    let mut stem = match (clean(artist), clean(title)) {
        (a, t) if !a.is_empty() && !t.is_empty() => format!("{a} - {t}"),
        (_, t) if !t.is_empty() => t,
        _ => uid.chars().take(16).collect(),
    };
    stem = stem.chars().take(120).collect();
    let p = dir.join(format!("{stem}.{ext}"));
    if !p.exists() {
        return p;
    }
    dir.join(format!("{stem} ({}).{ext}", uid.chars().take(8).collect::<String>()))
}

// ------------------------------------------------------- shared settings

#[derive(Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Shared {
    eq: musiccore_core::eq::EqSettings,
    lyrics_online: bool,
    /// Focus mode settings (API 1.4.0). Missing in data from older versions.
    #[serde(default)]
    focus: Option<crate::focus::FocusSettings>,
}
fn current_shared<R: Runtime>(mc: &MusicCore<R>) -> Shared {
    Shared {
        eq: mc.player.snapshot().eq,
        lyrics_online: crate::lyrics::settings(&mc.lib).online,
        focus: Some(crate::focus::Focus::settings(mc)),
    }
}

/// The settings that travel (equalizer, online lyrics search), with when they last changed.
/// A change is noticed here by comparing with the last value seen.
fn shared_settings<R: Runtime>(mc: &MusicCore<R>) -> Result<Stamped<serde_json::Value>> {
    let v = serde_json::to_value(current_shared(mc)).map_err(musiccore_core::Error::from)?;
    let l = lock(&mc.lib);
    let old: Option<Stamped<serde_json::Value>> = l.get_setting(SHARED_SETTINGS_KEY);
    match old {
        Some(o) if o.v == v => Ok(o),
        _ => {
            let s = Stamped { v, at: now_ms(), dev: l.device_id()? };
            l.set_setting(SHARED_SETTINGS_KEY, &s)?;
            Ok(s)
        }
    }
}

fn apply_shared_settings<R: Runtime>(mc: &MusicCore<R>, st: &Stamped<serde_json::Value>) -> Result<()> {
    if let Ok(s) = serde_json::from_value::<Shared>(st.v.clone()) {
        mc.player.set_eq(s.eq);
        let mut ly = crate::lyrics::settings(&mc.lib);
        if ly.online != s.lyrics_online {
            ly.online = s.lyrics_online;
            crate::lyrics::save_settings(&mc.lib, &ly)?;
        }
        if let Some(f) = s.focus {
            crate::focus::Focus::store_settings(mc, &f)?;
        }
    }
    // Keep the stamp of the device that made the change.
    let v = serde_json::to_value(current_shared(mc)).map_err(musiccore_core::Error::from)?;
    lock(&mc.lib).set_setting(SHARED_SETTINGS_KEY, &Stamped { v, at: st.at, dev: st.dev.clone() })?;
    Ok(())
}

// --------------------------------------------------------------- scheduler

/// The sync thread: first round shortly after start, then after changes and every 15 min.
pub fn start<R: Runtime>(app: AppHandle<R>, rx: Receiver<Wake>) -> Result<()> {
    std::thread::Builder::new()
        .name("musiccore-sync".into())
        .spawn(move || {
            let mut next_check = Instant::now() + FIRST_RUN;
            let mut due: Option<Instant> = None;
            let mut first = true;
            loop {
                let until = due.map_or(next_check, |d| d.min(next_check));
                let wait = until.saturating_duration_since(Instant::now());
                let now_wanted = match rx.recv_timeout(wait) {
                    Ok(Wake::Now) => true,
                    Ok(Wake::Changed) => {
                        due.get_or_insert(Instant::now() + AFTER_CHANGE);
                        false
                    }
                    Err(RecvTimeoutError::Timeout) => due.is_some_and(|d| d <= Instant::now()) || next_check <= Instant::now(),
                    Err(RecvTimeoutError::Disconnected) => return,
                };
                if !now_wanted {
                    continue;
                }
                let Some(mc) = app.try_state::<MusicCore<R>>() else { continue };
                let forced = first || due.is_some_and(|d| d <= Instant::now()) || next_check > Instant::now();
                due = None;
                first = false;
                next_check = Instant::now() + CHECK_EVERY;
                if let Err(e) = mc.sync.run(&app, !forced) {
                    eprintln!("musiccore: sync: {}", code(&e));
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
    fn download_names() {
        let d = std::env::temp_dir().join(format!("mc-names-{}", now_ms()));
        std::fs::create_dir_all(&d).unwrap();
        let p = unique_path(&d, "AC/DC", "T.N.T.?", "abcdef0123456789", "mp3");
        assert_eq!(p.file_name().unwrap(), "AC_DC - T.N.T._.mp3");
        std::fs::write(&p, b"x").unwrap();
        let q = unique_path(&d, "AC/DC", "T.N.T.?", "abcdef0123456789", "mp3");
        assert_eq!(q.file_name().unwrap(), "AC_DC - T.N.T._ (abcdef01).mp3");
        assert_eq!(unique_path(&d, "", "", "abcdef0123456789xyz", "../flac").file_name().unwrap(), "abcdef0123456789.flac");
        let _ = std::fs::remove_dir_all(d);
    }
}
