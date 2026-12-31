//! Tauri commands (`plugin:musiccore|<name>`). Thin: each one forwards to the library or the
//! player. All are async so database work never runs on the UI thread.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};

use musiccore_core::db::Library;
use musiccore_core::eq::EqSettings;
use musiccore_core::model::*;
use musiccore_core::queue::Repeat;
use musiccore_core::scan;
use serde::Serialize;
use tauri::{AppHandle, Emitter, Manager, Runtime};

use crate::player::{QueueEntry, Snapshot};
use crate::{Error, MusicCore, Result, API_VERSION};

pub(crate) fn lib<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ApiInfo {
    api_version: &'static str,
    platform: &'static str,
    capabilities: Vec<&'static str>,
}

#[tauri::command]
pub(crate) async fn api_info() -> ApiInfo {
    let platform = if cfg!(target_os = "android") {
        "android"
    } else if cfg!(windows) {
        "windows"
    } else {
        std::env::consts::OS
    };
    let mut capabilities = vec![
        "library",
        "playlists",
        "queue",
        "shuffle",
        "repeat",
        "eq",
        "sleepTimer",
        "gapless",
        "events",
        "lyrics",
        "identify",
        "youtube",
        "sync",
        "focus",
    ];
    if cfg!(desktop) {
        capabilities.push("transcribe");
    }
    if cfg!(desktop) || cfg!(target_os = "android") {
        capabilities.push("mediaControls");
    }
    ApiInfo { api_version: API_VERSION, platform, capabilities }
}

// ------------------------------------------------------------------- folders

#[tauri::command]
pub(crate) async fn list_folders<R: Runtime>(app: AppHandle<R>) -> Result<Vec<Folder>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).folders()?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn add_folder<R: Runtime>(app: AppHandle<R>, path: String) -> Result<Folder> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).add_folder(&path)?;
    Ok(r)
}

/// Native folder dialog: the system one on desktop, Android's document picker on Android.
#[tauri::command]
pub(crate) async fn pick_folder<R: Runtime>(app: AppHandle<R>) -> Result<Option<String>> {
    let _ = &app;
    #[cfg(desktop)]
    {
        let picked = rfd::AsyncFileDialog::new().pick_folder().await;
        Ok(picked.map(|h| h.path().to_string_lossy().to_string()))
    }
    #[cfg(target_os = "android")]
    {
        #[derive(serde::Deserialize)]
        struct Picked {
            path: Option<String>,
        }
        // Waits for the user, so not on an async worker.
        let p: Picked = tauri::async_runtime::spawn_blocking(move || {
            app.state::<MusicCore<R>>().mobile.run_mobile_plugin("pickFolder", serde_json::json!({}))
        })
        .await
        .map_err(|e| Error::Other(e.to_string()))??;
        Ok(p.path)
    }
    #[cfg(all(mobile, not(target_os = "android")))]
    {
        Ok(None)
    }
}

/// Space the Android system bars and keyboard take, in CSS px. Zero elsewhere.
#[tauri::command]
pub(crate) async fn system_insets<R: Runtime>(app: AppHandle<R>) -> Result<serde_json::Value> {
    let _mc = app.state::<MusicCore<R>>();
    #[cfg(target_os = "android")]
    {
        Ok(_mc.mobile.run_mobile_plugin("systemInsets", serde_json::json!({}))?)
    }
    #[cfg(not(target_os = "android"))]
    {
        Ok(serde_json::json!({ "top": 0, "right": 0, "bottom": 0, "left": 0 }))
    }
}

#[tauri::command]
pub(crate) async fn remove_folder<R: Runtime>(app: AppHandle<R>, id: i64) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).remove_folder(id)?;
    Ok(())
}

/// Folders on the phone that contain music, from Android's media index.
#[tauri::command]
pub(crate) async fn android_audio_dirs<R: Runtime>(app: AppHandle<R>) -> Result<Vec<String>> {
    let _mc = app.state::<MusicCore<R>>();
    #[cfg(target_os = "android")]
    {
        #[derive(serde::Deserialize)]
        struct Dirs {
            dirs: Vec<String>,
        }
        let d: Dirs = _mc.mobile.run_mobile_plugin("audioDirs", serde_json::json!({}))?;
        Ok(d.dirs)
    }
    #[cfg(not(target_os = "android"))]
    {
        Ok(Vec::new())
    }
}

/// Asks for READ_MEDIA_AUDIO (Android 13+) / READ_EXTERNAL_STORAGE. Always true on desktop.
#[tauri::command]
pub(crate) async fn request_audio_permission<R: Runtime>(app: AppHandle<R>) -> Result<bool> {
    let _mc = app.state::<MusicCore<R>>();
    #[cfg(target_os = "android")]
    {
        let r: serde_json::Value = _mc.mobile.run_mobile_plugin("requestAudioPermission", serde_json::json!({}))?;
        Ok(r.get("granted").and_then(|v| v.as_bool()) == Some(true))
    }
    #[cfg(not(target_os = "android"))]
    {
        Ok(true)
    }
}

// ---------------------------------------------------------------------- scan

/// Starts a background scan of all folders. Progress: `musiccore://scan`, result: `musiccore://scan-done`.
#[tauri::command]
pub(crate) async fn scan<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    start_scan(app)
}

pub(crate) fn start_scan<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    let cancel = {
        let mut slot = lib(&mc.scan_cancel);
        if slot.is_some() {
            return Err(Error::Other("scan already running".into()));
        }
        let c = Arc::new(AtomicBool::new(false));
        *slot = Some(c.clone());
        c
    };
    let db_path = mc.db_path.clone();
    std::thread::Builder::new()
        .name("musiccore-scan".into())
        .spawn(move || {
            // Own connection: WAL lets the UI keep browsing while we write.
            let result = Library::open(&db_path).and_then(|mut l| {
                let app2 = app.clone();
                scan::scan_all(&mut l, &cancel, &mut |p| {
                    let _ = app2.emit("musiccore://scan", &p);
                })
            });
            let state = app.state::<MusicCore<R>>();
            state.covers.clear_misses();
            *lib(&state.scan_cancel) = None;
            let report = result.unwrap_or_else(|e| ScanReport { errors: vec![e.to_string()], ..Default::default() });
            if report.added + report.updated + report.removed > 0 {
                // Other devices learn what this one has (library index).
                state.sync.changed();
            }
            let _ = app.emit("musiccore://scan-done", &report);
        })
        .map_err(|e| Error::Other(e.to_string()))?;
    Ok(())
}

#[tauri::command]
pub(crate) async fn cancel_scan<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    if let Some(c) = lib(&mc.scan_cancel).as_ref() {
        c.store(true, Ordering::Relaxed);
    }
    Ok(())
}

// ------------------------------------------------------------------- library

#[tauri::command]
pub(crate) async fn query_tracks<R: Runtime>(app: AppHandle<R>, query: TrackQuery) -> Result<Page<Track>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).query(&query)?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn query_track_ids<R: Runtime>(app: AppHandle<R>, query: TrackQuery) -> Result<Vec<i64>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).query_ids(&query)?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn get_tracks<R: Runtime>(app: AppHandle<R>, ids: Vec<i64>) -> Result<Vec<Track>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).tracks_by_ids(&ids)?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn list_albums<R: Runtime>(app: AppHandle<R>, search: Option<String>) -> Result<Vec<AlbumRow>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).albums(search.as_deref().unwrap_or(""))?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn list_artists<R: Runtime>(app: AppHandle<R>, search: Option<String>) -> Result<Vec<ArtistRow>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).artists(search.as_deref().unwrap_or(""))?;
    Ok(r)
}

/// The Start tab: recent, added, most played, mixes and listening stats.
#[tauri::command]
pub(crate) async fn home<R: Runtime>(app: AppHandle<R>, tz_offset_min: Option<i32>) -> Result<musiccore_core::home::Home> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).home(musiccore_core::now_ms(), tz_offset_min.unwrap_or(0))?;
    Ok(r)
}

/// The songs of a mix from `home`, in play order.
#[tauri::command]
pub(crate) async fn mix_tracks<R: Runtime>(app: AppHandle<R>, id: String, tz_offset_min: Option<i32>) -> Result<Vec<i64>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).mix_ids(&id, musiccore_core::now_ms(), tz_offset_min.unwrap_or(0))?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn set_favorite<R: Runtime>(app: AppHandle<R>, track_id: i64, favorite: bool) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    let l = lib(&mc.lib);
    let t = l.track(track_id)?.ok_or_else(|| Error::Other("track not found".into()))?;
    l.set_favorite(&t.uid, favorite)?;
    mc.sync.changed();
    Ok(())
}

// ----------------------------------------------------------------- playlists

#[tauri::command]
pub(crate) async fn list_playlists<R: Runtime>(app: AppHandle<R>) -> Result<Vec<Playlist>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).playlists()?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn create_playlist<R: Runtime>(app: AppHandle<R>, name: String) -> Result<Playlist> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).create_playlist(&name)?;
    mc.sync.changed();
    Ok(r)
}

#[tauri::command]
pub(crate) async fn rename_playlist<R: Runtime>(app: AppHandle<R>, id: String, name: String) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).rename_playlist(&id, &name)?;
    mc.sync.changed();
    Ok(())
}

#[tauri::command]
pub(crate) async fn delete_playlist<R: Runtime>(app: AppHandle<R>, id: String) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).delete_playlist(&id)?;
    mc.sync.changed();
    Ok(())
}

#[tauri::command]
pub(crate) async fn playlist_items<R: Runtime>(app: AppHandle<R>, id: String) -> Result<Vec<PlaylistItem>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).playlist_items(&id)?;
    Ok(r)
}

#[tauri::command]
pub(crate) async fn add_to_playlist<R: Runtime>(app: AppHandle<R>, id: String, track_ids: Vec<i64>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).add_tracks_to_playlist(&id, &track_ids)?;
    mc.sync.changed();
    Ok(())
}

#[tauri::command]
pub(crate) async fn remove_from_playlist<R: Runtime>(app: AppHandle<R>, id: String, positions: Vec<u32>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).remove_from_playlist(&id, &positions)?;
    mc.sync.changed();
    Ok(())
}

#[tauri::command]
pub(crate) async fn move_in_playlist<R: Runtime>(app: AppHandle<R>, id: String, from: u32, to: u32) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    lib(&mc.lib).move_in_playlist(&id, from, to)?;
    mc.sync.changed();
    Ok(())
}

// -------------------------------------------------------------------- queue

#[tauri::command]
pub(crate) async fn play_tracks<R: Runtime>(
    app: AppHandle<R>,
    track_ids: Vec<i64>,
    start_index: Option<usize>,
    shuffle: Option<bool>,
) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.play_ids(&track_ids, start_index.unwrap_or(0), shuffle);
    Ok(())
}

#[tauri::command]
pub(crate) async fn play_playlist<R: Runtime>(
    app: AppHandle<R>,
    id: String,
    start_index: Option<usize>,
    shuffle: Option<bool>,
) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    let ids = lib(&mc.lib).playlist_track_ids(&id)?;
    if ids.is_empty() {
        return Err(Error::Other("playlist has no playable tracks".into()));
    }
    mc.player.play_ids(&ids, start_index.unwrap_or(0), shuffle);
    mc.focus.note_played(&mc, crate::focus::PlaylistKind::Local, &id);
    Ok(())
}

#[tauri::command]
pub(crate) async fn play_query<R: Runtime>(
    app: AppHandle<R>,
    query: TrackQuery,
    start_index: Option<usize>,
    shuffle: Option<bool>,
) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    let ids = lib(&mc.lib).query_ids(&query)?;
    mc.player.play_ids(&ids, start_index.unwrap_or(0), shuffle);
    Ok(())
}

#[tauri::command]
pub(crate) async fn enqueue<R: Runtime>(app: AppHandle<R>, track_ids: Vec<i64>, next: Option<bool>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.enqueue(&track_ids, next.unwrap_or(false));
    Ok(())
}

#[tauri::command]
pub(crate) async fn queue_page<R: Runtime>(app: AppHandle<R>, offset: usize, limit: usize) -> Result<Page<QueueEntry>> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.player.queue_page(offset, limit))
}

#[tauri::command]
pub(crate) async fn queue_remove<R: Runtime>(app: AppHandle<R>, index: usize) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.queue_remove(index);
    Ok(())
}

#[tauri::command]
pub(crate) async fn queue_move<R: Runtime>(app: AppHandle<R>, from: usize, to: usize) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.queue_move(from, to);
    Ok(())
}

#[tauri::command]
pub(crate) async fn queue_clear<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.queue_clear();
    Ok(())
}

#[tauri::command]
pub(crate) async fn queue_jump<R: Runtime>(app: AppHandle<R>, index: usize) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.jump(index);
    Ok(())
}

// ----------------------------------------------------------------- transport

#[tauri::command]
pub(crate) async fn play<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.play();
    Ok(())
}

#[tauri::command]
pub(crate) async fn pause<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.pause();
    Ok(())
}

#[tauri::command]
pub(crate) async fn toggle<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.toggle();
    Ok(())
}

#[tauri::command]
pub(crate) async fn stop<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.stop();
    Ok(())
}

#[tauri::command]
pub(crate) async fn next<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.next();
    Ok(())
}

#[tauri::command]
pub(crate) async fn previous<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.previous();
    Ok(())
}

#[tauri::command]
pub(crate) async fn seek<R: Runtime>(app: AppHandle<R>, position_ms: u64) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.seek(position_ms);
    Ok(())
}

#[tauri::command]
pub(crate) async fn set_volume<R: Runtime>(app: AppHandle<R>, volume: f32) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.set_volume(volume);
    Ok(())
}

#[tauri::command]
pub(crate) async fn set_shuffle<R: Runtime>(app: AppHandle<R>, on: bool) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.set_shuffle(on);
    Ok(())
}

#[tauri::command]
pub(crate) async fn set_repeat<R: Runtime>(app: AppHandle<R>, repeat: Repeat) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.set_repeat(repeat);
    Ok(())
}

#[tauri::command]
pub(crate) async fn get_state<R: Runtime>(app: AppHandle<R>) -> Result<Snapshot> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.player.snapshot())
}

/// When the queue runs out, go on with similar songs (on by default).
#[tauri::command]
pub(crate) async fn set_autoplay<R: Runtime>(app: AppHandle<R>, on: bool) -> Result<()> {
    app.state::<MusicCore<R>>().player.set_autoplay(on);
    Ok(())
}

#[tauri::command]
pub(crate) async fn set_eq<R: Runtime>(app: AppHandle<R>, eq: EqSettings) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.set_eq(eq);
    mc.sync.changed();
    Ok(())
}

#[tauri::command]
pub(crate) async fn set_sleep_timer<R: Runtime>(app: AppHandle<R>, minutes: Option<u32>, end_of_track: Option<bool>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    mc.player.set_sleep(minutes, end_of_track.unwrap_or(false));
    Ok(())
}

// -------------------------------------------------------------------- lyrics

use musiccore_core::lyrics::{Lyrics, LyricsSource};
use musiccore_core::net::Candidate;

use crate::lyrics::{self as ly, Identification, LyricsSettings};

/// Runs slow work (files, network, decoding) off the async runtime.
async fn blocking<R: Runtime, T: Send + 'static>(
    app: AppHandle<R>,
    f: impl FnOnce(&MusicCore<R>) -> Result<T> + Send + 'static,
) -> Result<T> {
    tauri::async_runtime::spawn_blocking(move || f(&app.state::<MusicCore<R>>())).await.map_err(|e| Error::Other(e.to_string()))?
}

/// `online`: allow an LRCLIB lookup (default true; it only happens if switched on in the settings).
#[tauri::command]
pub(crate) async fn get_lyrics<R: Runtime>(app: AppHandle<R>, track_id: i64, online: Option<bool>) -> Result<Option<Lyrics>> {
    blocking(app, move |mc| ly::get(&mc.lib, &mc.lrclib, track_id, online.unwrap_or(true), false)).await
}

/// Asks LRCLIB again, even if it had nothing before.
#[tauri::command]
pub(crate) async fn refresh_lyrics<R: Runtime>(app: AppHandle<R>, track_id: i64) -> Result<Option<Lyrics>> {
    blocking(app, move |mc| ly::get(&mc.lib, &mc.lrclib, track_id, true, true)).await
}

#[tauri::command]
pub(crate) async fn import_lyrics<R: Runtime>(app: AppHandle<R>, track_id: i64, text: String) -> Result<Option<Lyrics>> {
    blocking(app, move |mc| {
        ly::import(&mc.lib, track_id, &text)?;
        mc.sync.changed();
        ly::get(&mc.lib, &mc.lrclib, track_id, false, false)
    })
    .await
}

#[tauri::command]
pub(crate) async fn remove_lyrics<R: Runtime>(app: AppHandle<R>, track_id: i64, source: LyricsSource) -> Result<Option<Lyrics>> {
    blocking(app, move |mc| {
        ly::remove(&mc.lib, track_id, source)?;
        mc.sync.changed();
        ly::get(&mc.lib, &mc.lrclib, track_id, false, false)
    })
    .await
}

#[tauri::command]
pub(crate) async fn set_lyrics_offset<R: Runtime>(app: AppHandle<R>, track_id: i64, offset_ms: i64) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    ly::set_offset(&mc.lib, track_id, offset_ms)?;
    mc.sync.changed();
    Ok(())
}

/// Shows lyrics from this source when it exists (`null`: automatic choice).
#[tauri::command]
pub(crate) async fn set_lyrics_source<R: Runtime>(
    app: AppHandle<R>,
    track_id: i64,
    source: Option<LyricsSource>,
) -> Result<Option<Lyrics>> {
    blocking(app, move |mc| {
        ly::set_source(&mc.lib, track_id, source)?;
        mc.sync.changed();
        ly::get(&mc.lib, &mc.lrclib, track_id, false, false)
    })
    .await
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LyricsSettingsView {
    #[serde(flatten)]
    settings: LyricsSettings,
    /// This build already carries an AcoustID key; the user needs none.
    builtin_acoustid_key: bool,
    transcription_supported: bool,
}

#[tauri::command]
pub(crate) async fn get_lyrics_settings<R: Runtime>(app: AppHandle<R>) -> Result<LyricsSettingsView> {
    let mc = app.state::<MusicCore<R>>();
    Ok(LyricsSettingsView {
        settings: ly::settings(&mc.lib),
        builtin_acoustid_key: ly::builtin_acoustid_key().is_some(),
        transcription_supported: cfg!(desktop),
    })
}

#[tauri::command]
pub(crate) async fn set_lyrics_settings<R: Runtime>(app: AppHandle<R>, settings: LyricsSettings) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    ly::save_settings(&mc.lib, &settings)?;
    mc.sync.changed();
    Ok(())
}

/// Song recognition: Chromaprint fingerprint → AcoustID → MusicBrainz recordings.
#[tauri::command]
pub(crate) async fn identify_track<R: Runtime>(app: AppHandle<R>, track_id: i64) -> Result<Identification> {
    blocking(app, move |mc| ly::identify(&mc.lib, track_id, mc.acoustid_base.as_deref())).await
}

/// Takes over title, artist and album of a recognised song (the file is not changed).
#[tauri::command]
pub(crate) async fn apply_identity<R: Runtime>(app: AppHandle<R>, track_id: i64, candidate: Candidate) -> Result<Option<Track>> {
    let mc = app.state::<MusicCore<R>>();
    ly::apply_identity(&mc.lib, track_id, &candidate)?;
    mc.sync.changed();
    let t = lib(&mc.lib).track(track_id)?;
    mc.player.refresh_tracks();
    Ok(t)
}

#[tauri::command]
pub(crate) async fn transcribe_lyrics<R: Runtime>(app: AppHandle<R>, track_id: i64) -> Result<Option<Lyrics>> {
    let cancel = Arc::new(AtomicBool::new(false));
    {
        let mc = app.state::<MusicCore<R>>();
        let mut job = mc.jobs.transcribe.lock().unwrap_or_else(|e| e.into_inner());
        if job.is_some() {
            return Err(Error::Other("a transcription is already running".into()));
        }
        *job = Some(cancel.clone());
    }
    let r = blocking(app.clone(), move |mc| {
        ly::transcribe(&mc.lib, track_id, &cancel)?;
        ly::get(&mc.lib, &mc.lrclib, track_id, false, false)
    })
    .await;
    *app.state::<MusicCore<R>>().jobs.transcribe.lock().unwrap_or_else(|e| e.into_inner()) = None;
    r
}

#[tauri::command]
pub(crate) async fn cancel_transcription<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    if let Some(c) = mc.jobs.transcribe.lock().unwrap_or_else(|e| e.into_inner()).as_ref() {
        c.store(true, Ordering::Relaxed);
    }
    Ok(())
}

// ------------------------------------------------------------------- YouTube

pub const YOUTUBE_SYNC_EVENT: &str = "musiccore://youtube-sync";

#[tauri::command]
pub(crate) async fn youtube_status<R: Runtime>(app: AppHandle<R>) -> Result<crate::youtube::YtStatus> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.yt.status(&mc.lib))
}

/// Desktop: use the user's own Google client (from their Google Cloud project), or go back
/// to the built-in one with `clientId: null`. Ends the sign-in if the client changes.
#[tauri::command]
pub(crate) async fn youtube_set_client<R: Runtime>(
    app: AppHandle<R>,
    client_id: Option<String>,
    client_secret: Option<String>,
) -> Result<crate::youtube::YtStatus> {
    blocking(app, move |mc| {
        mc.yt.set_client(&mc.lib, client_id.map(|id| (id, client_secret)))?;
        Ok(mc.yt.status(&mc.lib))
    })
    .await
}

/// Search YouTube (signed in). Results play in YouTube's embedded player.
#[tauri::command]
pub(crate) async fn youtube_search<R: Runtime>(app: AppHandle<R>, query: String) -> Result<Vec<musiccore_core::youtube::YtVideo>> {
    blocking(app, move |mc| mc.yt.search(&mc.lib, &query)).await
}

/// What Google asks for when registering the app for YouTube sign-in: on Android the
/// package name and the signing certificate's SHA-1; on desktop nothing (`null` fields).
#[derive(Debug, Clone, Default, Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct AppIdentity {
    pub package: Option<String>,
    pub sha1: Option<String>,
}

#[tauri::command]
pub(crate) async fn youtube_app_identity<R: Runtime>(app: AppHandle<R>) -> Result<AppIdentity> {
    #[cfg(target_os = "android")]
    {
        let mc = app.state::<MusicCore<R>>();
        let r: AppIdentity = mc.mobile.run_mobile_plugin("appIdentity", serde_json::json!({}))?;
        Ok(r)
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = app;
        Ok(AppIdentity::default())
    }
}

/// Opens Google's sign-in (system browser on desktop, Google Play services on Android) and
/// waits for it. Then call `youtube_sync`.
#[tauri::command]
pub(crate) async fn youtube_sign_in<R: Runtime>(app: AppHandle<R>) -> Result<crate::youtube::YtStatus> {
    blocking(app, |mc| {
        mc.yt.sign_in(&mc.lib)?;
        Ok(mc.yt.status(&mc.lib))
    })
    .await
}

#[tauri::command]
pub(crate) async fn youtube_cancel_sign_in<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    app.state::<MusicCore<R>>().yt.cancel_sign_in();
    Ok(())
}

/// Revokes access at Google and deletes all YouTube data. YouTube songs leave the queue.
#[tauri::command]
pub(crate) async fn youtube_sign_out<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    blocking(app.clone(), |mc| {
        mc.yt.sign_out(&mc.lib)?;
        mc.player.drop_missing();
        Ok(())
    })
    .await?;
    let _ = app.emit(YOUTUBE_SYNC_EVENT, crate::youtube::SyncReport::default());
    Ok(())
}

#[tauri::command]
pub(crate) async fn youtube_sync<R: Runtime>(app: AppHandle<R>, force: Option<bool>) -> Result<crate::youtube::SyncReport> {
    let r = blocking(app.clone(), move |mc| {
        let r = mc.yt.sync(&mc.lib, force.unwrap_or(false))?;
        mc.player.drop_missing();
        Ok(r)
    })
    .await?;
    let _ = app.emit(YOUTUBE_SYNC_EVENT, &r);
    Ok(r)
}

#[tauri::command]
pub(crate) async fn youtube_playlists<R: Runtime>(app: AppHandle<R>) -> Result<Vec<YtPlaylistRow>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).yt_playlists()?;
    Ok(r)
}

/// The videos of a YouTube playlist. Loaded from YouTube the first time.
#[tauri::command]
pub(crate) async fn youtube_playlist_tracks<R: Runtime>(app: AppHandle<R>, id: String) -> Result<Vec<Track>> {
    blocking(app, move |mc| {
        let never = lib(&mc.lib).yt_playlist(&id)?.is_some_and(|p| p.items_at == 0);
        if never {
            mc.yt.load_playlist(&mc.lib, &id)?;
        }
        let r = lib(&mc.lib).yt_playlist_tracks(&id)?;
        Ok(r)
    })
    .await
}

/// Plays a YouTube playlist. Videos matched to a local file play that file; videos whose
/// owner forbids embedding are left out. `start_track_id`: the song clicked.
#[tauri::command]
pub(crate) async fn play_youtube_playlist<R: Runtime>(
    app: AppHandle<R>,
    id: String,
    start_track_id: Option<i64>,
    shuffle: Option<bool>,
) -> Result<()> {
    let mc = app.state::<MusicCore<R>>();
    let (ids, start) = {
        let l = lib(&mc.lib);
        let ids = l.yt_queue_ids(&id)?;
        let start = start_track_id
            .and_then(|s| l.track(s).ok().flatten())
            .and_then(|t| musiccore_core::ytdb::queue_id(&t))
            .and_then(|q| ids.iter().position(|i| *i == q))
            .unwrap_or(0);
        (ids, start)
    };
    if ids.is_empty() {
        return Err(Error::Other("playlist has no playable tracks".into()));
    }
    mc.player.play_ids(&ids, start, shuffle);
    mc.focus.note_played(&mc, crate::focus::PlaylistKind::Youtube, &id);
    Ok(())
}

#[tauri::command]
pub(crate) async fn youtube_match_candidates<R: Runtime>(app: AppHandle<R>, track_id: i64) -> Result<Vec<MatchCandidate>> {
    blocking(app, move |mc| Ok(lib(&mc.lib).yt_match_candidates(track_id, 8)?)).await
}

/// `local_track_id`: the local file that is this video, or None to undo the match.
#[tauri::command]
pub(crate) async fn youtube_set_match<R: Runtime>(app: AppHandle<R>, track_id: i64, local_track_id: Option<i64>) -> Result<Option<Track>> {
    let mc = app.state::<MusicCore<R>>();
    let t = {
        let l = lib(&mc.lib);
        let v = l.track(track_id)?.and_then(|t| t.youtube).ok_or_else(|| Error::Other("not a YouTube video".into()))?;
        match local_track_id {
            Some(id) => {
                let local = l.track(id)?.filter(|t| t.youtube.is_none()).ok_or_else(|| Error::Other("not a local song".into()))?;
                l.yt_set_match(&v.video_id, &local.uid)?;
            }
            None => l.yt_clear_match(&v.video_id)?,
        }
        l.track(track_id)?
    };
    mc.player.refresh_tracks();
    Ok(t)
}

/// Matches the videos of a playlist that clearly are one of the local songs.
#[tauri::command]
pub(crate) async fn youtube_auto_match<R: Runtime>(app: AppHandle<R>, playlist_id: String) -> Result<u32> {
    let n = blocking(app.clone(), move |mc| Ok(lib(&mc.lib).yt_auto_match(&playlist_id)?)).await?;
    app.state::<MusicCore<R>>().player.refresh_tracks();
    Ok(n)
}

/// From the YouTube player in the UI: playing, paused, progress, ended, error.
#[tauri::command]
pub(crate) async fn youtube_report<R: Runtime>(app: AppHandle<R>, video_id: String, report: crate::player::YtReport) -> Result<()> {
    app.state::<MusicCore<R>>().player.youtube_report(&video_id, report);
    Ok(())
}

/// The UI shows (or stops showing) the YouTube player in a visible window.
#[tauri::command]
pub(crate) async fn youtube_set_ready<R: Runtime>(app: AppHandle<R>, ready: bool) -> Result<()> {
    app.state::<MusicCore<R>>().player.set_youtube_ready(ready);
    Ok(())
}

/// Opens a YouTube or Google page (a video, the terms, the privacy policy, the page to remove
/// access) in the system browser. Other links are refused.
#[tauri::command]
pub(crate) async fn open_external<R: Runtime>(app: AppHandle<R>, url: String) -> Result<()> {
    if !crate::youtube::external_link_allowed(&url) {
        return Err(Error::Other("link not allowed".into()));
    }
    #[cfg(desktop)]
    {
        let _ = app;
        crate::youtube::loopback::open_browser(&url)
    }
    #[cfg(target_os = "android")]
    {
        app.state::<MusicCore<R>>().mobile.run_mobile_plugin::<serde_json::Value>("openUrl", serde_json::json!({ "url": url }))?;
        Ok(())
    }
    #[cfg(target_os = "ios")]
    {
        let _ = app;
        Err(Error::Other("not supported".into()))
    }
}

// ---------------------------------------------------------------------- sync

use crate::sync::{Missing, SyncStatus};
use musiccore_core::sync::{LogEntry, RemoteDevice};

#[tauri::command]
pub(crate) async fn sync_status<R: Runtime>(app: AppHandle<R>) -> Result<SyncStatus> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.sync.status(&mc.lib))
}

/// The Nextcloud account (FocusForest passes its own). Checked with the server first.
#[tauri::command]
pub(crate) async fn sync_set_account<R: Runtime>(
    app: AppHandle<R>,
    server: String,
    user: String,
    app_password: String,
) -> Result<SyncStatus> {
    blocking(app, move |mc| {
        mc.sync.set_account(&mc.lib, &server, &user, &app_password)?;
        Ok(mc.sync.status(&mc.lib))
    })
    .await
}

/// Stops syncing on this device and forgets the app password. Deletes nothing.
#[tauri::command]
pub(crate) async fn sync_forget_account<R: Runtime>(app: AppHandle<R>) -> Result<SyncStatus> {
    blocking(app, move |mc| {
        mc.sync.forget(&mc.lib)?;
        Ok(mc.sync.status(&mc.lib))
    })
    .await
}

/// Syncs now and waits for the result.
#[tauri::command]
pub(crate) async fn sync_now<R: Runtime>(app: AppHandle<R>) -> Result<SyncStatus> {
    let app2 = app.clone();
    blocking(app, move |mc| {
        mc.sync.run(&app2, false)?;
        Ok(mc.sync.status(&mc.lib))
    })
    .await
}

#[tauri::command]
pub(crate) async fn sync_set_options<R: Runtime>(
    app: AppHandle<R>,
    device_name: Option<String>,
    upload_files: Option<bool>,
    copy_all: Option<bool>,
) -> Result<SyncStatus> {
    let mc = app.state::<MusicCore<R>>();
    mc.sync.set_options(&mc.lib, device_name, upload_files, copy_all)?;
    Ok(mc.sync.status(&mc.lib))
}

/// The newest entries of the sync log (conflicts, errors, transfers).
#[tauri::command]
pub(crate) async fn sync_log<R: Runtime>(app: AppHandle<R>, limit: Option<u32>) -> Result<Vec<LogEntry>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).sync_log(limit.unwrap_or(100).min(300))?;
    Ok(r)
}

/// The other devices of this account.
#[tauri::command]
pub(crate) async fn sync_devices<R: Runtime>(app: AppHandle<R>) -> Result<Vec<RemoteDevice>> {
    let mc = app.state::<MusicCore<R>>();
    let r = lib(&mc.lib).remote_devices()?;
    Ok(r)
}

/// Songs of a playlist that are not on this device, and whether they can be downloaded.
#[tauri::command]
pub(crate) async fn sync_missing<R: Runtime>(app: AppHandle<R>, playlist_id: String) -> Result<Vec<Missing>> {
    blocking(app, move |mc| mc.sync.missing(mc, &playlist_id)).await
}

/// Starts downloading a playlist's missing songs; returns how many. Progress: `musiccore://sync-transfer`.
#[tauri::command]
pub(crate) async fn sync_download_missing<R: Runtime>(app: AppHandle<R>, playlist_id: String) -> Result<u32> {
    let app2 = app.clone();
    blocking(app, move |mc| mc.sync.download_missing(&app2, &playlist_id)).await
}

#[tauri::command]
pub(crate) async fn sync_cancel_transfer<R: Runtime>(app: AppHandle<R>) -> Result<()> {
    app.state::<MusicCore<R>>().sync.cancel_transfer();
    Ok(())
}

/// Deletes the uploaded music files from the Nextcloud and turns uploading off.
#[tauri::command]
pub(crate) async fn sync_remove_uploads<R: Runtime>(app: AppHandle<R>) -> Result<SyncStatus> {
    blocking(app, move |mc| {
        mc.sync.remove_uploads(mc)?;
        Ok(mc.sync.status(&mc.lib))
    })
    .await
}

// --------------------------------------------------------------- focus mode

use crate::focus::{FocusSettings, FocusStatus, SessionType};

#[tauri::command]
pub(crate) async fn focus_status<R: Runtime>(app: AppHandle<R>) -> Result<FocusStatus> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.focus.status(&mc))
}

#[tauri::command]
pub(crate) async fn focus_settings<R: Runtime>(app: AppHandle<R>) -> Result<FocusSettings> {
    Ok(crate::focus::Focus::settings(&app.state::<MusicCore<R>>()))
}

#[tauri::command]
pub(crate) async fn set_focus_settings<R: Runtime>(app: AppHandle<R>, settings: FocusSettings) -> Result<FocusStatus> {
    app.state::<MusicCore<R>>().focus.save_settings(&app, settings)
}

/// FocusForest: a session of this type started (also when one type follows another).
#[tauri::command]
pub(crate) async fn focus_session_start<R: Runtime>(app: AppHandle<R>, session: SessionType, label: Option<String>) -> Result<FocusStatus> {
    app.state::<MusicCore<R>>().focus.session_start(&app, session, label)
}

/// FocusForest: the timer was paused.
#[tauri::command]
pub(crate) async fn focus_session_pause<R: Runtime>(app: AppHandle<R>) -> Result<FocusStatus> {
    app.state::<MusicCore<R>>().focus.session_pause(&app)
}

/// FocusForest: the paused timer runs again.
#[tauri::command]
pub(crate) async fn focus_session_resume<R: Runtime>(app: AppHandle<R>) -> Result<FocusStatus> {
    app.state::<MusicCore<R>>().focus.session_resume(&app)
}

/// FocusForest: no session any more (timer stopped, or the last break is over).
#[tauri::command]
pub(crate) async fn focus_session_end<R: Runtime>(app: AppHandle<R>) -> Result<FocusStatus> {
    app.state::<MusicCore<R>>().focus.session_end(&app)
}

// ------------------------------------------------------------ other devices

/// What the other devices (same Nextcloud) play right now. Updates: `musiccore://remote`.
#[tauri::command]
pub(crate) async fn remote_devices<R: Runtime>(app: AppHandle<R>) -> Result<Vec<crate::remote::RemoteNow>> {
    let mc = app.state::<MusicCore<R>>();
    Ok(mc.remote.list(&mc))
}

/// The devices view is open (faster updates, also on the other devices) or closed.
#[tauri::command]
pub(crate) async fn remote_watch<R: Runtime>(app: AppHandle<R>, on: bool) -> Result<()> {
    app.state::<MusicCore<R>>().remote.watch(on);
    Ok(())
}

/// Remote control: play | pause | toggle | next | previous on another device.
#[tauri::command]
pub(crate) async fn remote_command<R: Runtime>(app: AppHandle<R>, device: String, cmd: String) -> Result<()> {
    blocking(app, move |mc| mc.remote.command(mc, &device, &cmd)).await
}

/// Continues another device's song on this one (at its position) and pauses it there.
#[tauri::command]
pub(crate) async fn remote_play_here<R: Runtime>(app: AppHandle<R>, device: String) -> Result<()> {
    blocking(app, move |mc| mc.remote.play_here(mc, &device)).await
}
