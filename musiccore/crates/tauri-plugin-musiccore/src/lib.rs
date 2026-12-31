//! # tauri-plugin-musiccore
//!
//! The MusicCore player as a Tauri 2 plugin, so a host app (FocusForest, or the standalone
//! MusicCore app) only adds one line: `.plugin(tauri_plugin_musiccore::init())`.
//!
//! * Commands: `plugin:musiccore|<name>` (see `commands.rs`; wrapped by the TS client).
//! * Events:   `musiccore://state` (full snapshot), `musiccore://event` (trackChanged, paused,
//!   resumed, stopped, ended, error), `musiccore://scan`, `musiccore://scan-done`,
//!   `musiccore://youtube` (seek requests for the YouTube player), `musiccore://youtube-sync`,
//!   `musiccore://sync` (Nextcloud sync status), `musiccore://sync-transfer` (file progress),
//!   `musiccore://focus` (focus mode status).
//! * Covers:   `musiccore://localhost/cover/<trackId>` (Windows/Android:
//!   `http://musiccore.localhost/cover/<trackId>`), small cached JPEGs;
//!   add `/large` for a big one (now-playing screen).

use std::path::PathBuf;
use std::sync::atomic::AtomicBool;
use std::sync::mpsc::{self, Sender};
use std::sync::{Arc, Mutex};

use musiccore_core::art::{cover_key, CoverCache};
use musiccore_core::db::Library;
use musiccore_core::tags;
use tauri::http::{Response, StatusCode};
use tauri::plugin::{Builder as PluginBuilder, TauriPlugin};
use tauri::{AppHandle, Manager, RunEvent, Runtime};

mod commands;
mod engine;
mod error;
mod focus;
mod lyrics;
mod media;
mod player;
mod remote;
mod secrets;
mod sync;
#[cfg(desktop)]
mod transcribe;
mod youtube;

pub use error::{Error, Result};
pub use player::{PlayerEvent, Snapshot, Status, PLAYER_EVENT, STATE_EVENT};

/// Version of the public interface (commands, events, TS client). Semantic versioning:
/// additions bump the minor, anything that could break a caller bumps the major.
pub const API_VERSION: &str = "1.8.0";

/// Requests from system media controls, handled on the pump thread.
#[derive(Debug, Clone, Copy)]
#[cfg_attr(mobile, allow(dead_code))]
pub(crate) enum Control {
    Play,
    Pause,
    Toggle,
    Next,
    Previous,
    Stop,
    SeekTo(u64),
    SeekBy(i64),
}

pub(crate) enum Pump {
    Engine(engine::EngineEvent),
    #[cfg_attr(mobile, allow(dead_code))]
    Control(Control),
}

/// Debug builds only: lets tests point the online lookups at a local server.
fn test_url(var: &str) -> Option<String> {
    if cfg!(debug_assertions) {
        std::env::var(var).ok().filter(|v| !v.is_empty())
    } else {
        None
    }
}

pub struct MusicCore<R: Runtime> {
    pub(crate) lib: Arc<Mutex<Library>>,
    pub(crate) db_path: PathBuf,
    pub(crate) covers: CoverCache,
    pub(crate) player: player::Player<R>,
    #[cfg_attr(mobile, allow(dead_code))]
    pub(crate) pump: Sender<Pump>,
    pub(crate) scan_cancel: Mutex<Option<Arc<AtomicBool>>>,
    #[cfg_attr(not(windows), allow(dead_code))]
    pub(crate) window_label: String,
    #[cfg_attr(mobile, allow(dead_code))]
    pub(crate) display_name: String,
    #[cfg_attr(mobile, allow(dead_code))]
    pub(crate) dbus_name: String,
    #[cfg(target_os = "android")]
    pub(crate) mobile: tauri::plugin::PluginHandle<R>,
    pub(crate) lrclib: musiccore_core::net::Lrclib,
    /// Test builds only: another AcoustID server.
    pub(crate) acoustid_base: Option<String>,
    pub(crate) jobs: lyrics::Jobs,
    pub(crate) yt: youtube::YouTubeSession,
    pub(crate) sync: sync::SyncSession,
    pub(crate) focus: focus::Focus,
    pub(crate) remote: remote::Remote,
}

impl<R: Runtime> MusicCore<R> {
    /// Path of the cached cover thumbnail for a track (created on first use).
    pub fn cover_file(&self, track_id: i64) -> Option<PathBuf> {
        self.cover(track_id, false)
    }

    /// Path of the big cached cover (up to 1000 px) for a track.
    pub fn large_cover_file(&self, track_id: i64) -> Option<PathBuf> {
        self.cover(track_id, true)
    }

    fn cover(&self, track_id: i64, large: bool) -> Option<PathBuf> {
        let t = self.lib.lock().ok()?.track(track_id).ok().flatten()?;
        let path = PathBuf::from(&t.path);
        let key = cover_key(&path, &t.album_artist, &t.album, &t.uid);
        let load = || tags::read_cover(&path);
        if large {
            self.covers.get_or_create_large(&key, load)
        } else {
            self.covers.get_or_create(&key, load)
        }
    }

    pub(crate) fn handle_control(&self, c: Control) {
        let p = &self.player;
        match c {
            Control::Play => p.play(),
            Control::Pause => p.pause(),
            Control::Toggle => p.toggle(),
            Control::Next => p.next(),
            Control::Previous => p.previous(),
            Control::Stop => p.stop(),
            Control::SeekTo(ms) => p.seek(ms),
            Control::SeekBy(d) => p.seek((p.snapshot().position_ms as i64 + d).max(0) as u64),
        }
    }
}

/// `/cover/<id>` → (id, false), `/cover/<id>/large` → (id, true).
fn parse_cover_path(path: &str) -> Option<(i64, bool)> {
    let rest = path.strip_prefix("/cover/")?.trim_end_matches('/');
    let (id, large) = match rest.strip_suffix("/large") {
        Some(id) => (id, true),
        None => (rest, false),
    };
    Some((id.parse().ok()?, large))
}

fn cover_response<R: Runtime>(app: &AppHandle<R>, path: &str) -> Response<Vec<u8>> {
    let not_found = || Response::builder().status(StatusCode::NOT_FOUND).body(Vec::new()).unwrap_or_default();
    let Some((id, large)) = parse_cover_path(path) else { return not_found() };
    let Some(mc) = app.try_state::<MusicCore<R>>() else { return not_found() };
    let file = if large { mc.large_cover_file(id) } else { mc.cover_file(id) };
    match file.and_then(|p| std::fs::read(p).ok()) {
        Some(bytes) => Response::builder()
            .status(StatusCode::OK)
            .header("Content-Type", "image/jpeg")
            .header("Cache-Control", "max-age=604800")
            .header("Access-Control-Allow-Origin", "*")
            .body(bytes)
            .unwrap_or_else(|_| not_found()),
        None => not_found(),
    }
}

pub struct Builder {
    window_label: String,
    display_name: String,
}

impl Default for Builder {
    fn default() -> Self {
        Self { window_label: "main".into(), display_name: "MusicCore".into() }
    }
}

impl Builder {
    pub fn new() -> Self {
        Self::default()
    }

    /// Window whose handle the Windows media controls attach to (default "main").
    pub fn window_label(mut self, label: impl Into<String>) -> Self {
        self.window_label = label.into();
        self
    }

    /// Name shown in system media controls (default "MusicCore"; FocusForest passes its own).
    pub fn display_name(mut self, name: impl Into<String>) -> Self {
        self.display_name = name.into();
        self
    }

    pub fn build<R: Runtime>(self) -> TauriPlugin<R> {
        let Builder { window_label, display_name } = self;
        PluginBuilder::new("musiccore")
            .invoke_handler(tauri::generate_handler![
                commands::api_info,
                commands::list_folders,
                commands::add_folder,
                commands::pick_folder,
                commands::remove_folder,
                commands::android_audio_dirs,
                commands::system_insets,
                commands::remote_devices,
                commands::remote_watch,
                commands::remote_command,
                commands::remote_play_here,
                commands::request_audio_permission,
                commands::scan,
                commands::cancel_scan,
                commands::query_tracks,
                commands::query_track_ids,
                commands::get_tracks,
                commands::list_albums,
                commands::list_artists,
                commands::home,
                commands::mix_tracks,
                commands::set_favorite,
                commands::list_playlists,
                commands::create_playlist,
                commands::rename_playlist,
                commands::delete_playlist,
                commands::playlist_items,
                commands::add_to_playlist,
                commands::remove_from_playlist,
                commands::move_in_playlist,
                commands::play_tracks,
                commands::play_playlist,
                commands::play_query,
                commands::enqueue,
                commands::queue_page,
                commands::queue_remove,
                commands::queue_move,
                commands::queue_clear,
                commands::queue_jump,
                commands::play,
                commands::pause,
                commands::toggle,
                commands::stop,
                commands::next,
                commands::previous,
                commands::seek,
                commands::set_volume,
                commands::set_shuffle,
                commands::set_repeat,
                commands::get_state,
                commands::set_eq,
                commands::set_autoplay,
                commands::set_sleep_timer,
                commands::get_lyrics,
                commands::refresh_lyrics,
                commands::import_lyrics,
                commands::remove_lyrics,
                commands::set_lyrics_offset,
                commands::set_lyrics_source,
                commands::get_lyrics_settings,
                commands::set_lyrics_settings,
                commands::identify_track,
                commands::apply_identity,
                commands::transcribe_lyrics,
                commands::cancel_transcription,
                commands::youtube_status,
                commands::youtube_set_client,
                commands::youtube_search,
                commands::youtube_app_identity,
                commands::youtube_sign_in,
                commands::youtube_cancel_sign_in,
                commands::youtube_sign_out,
                commands::youtube_sync,
                commands::youtube_playlists,
                commands::youtube_playlist_tracks,
                commands::play_youtube_playlist,
                commands::youtube_match_candidates,
                commands::youtube_set_match,
                commands::youtube_auto_match,
                commands::youtube_report,
                commands::youtube_set_ready,
                commands::open_external,
                commands::sync_status,
                commands::sync_set_account,
                commands::sync_forget_account,
                commands::sync_now,
                commands::sync_set_options,
                commands::sync_log,
                commands::sync_devices,
                commands::sync_missing,
                commands::sync_download_missing,
                commands::sync_cancel_transfer,
                commands::sync_remove_uploads,
                commands::focus_status,
                commands::focus_settings,
                commands::set_focus_settings,
                commands::focus_session_start,
                commands::focus_session_pause,
                commands::focus_session_resume,
                commands::focus_session_end,
            ])
            .setup(move |app, _api| {
                let data = app.path().app_data_dir()?.join("musiccore");
                let cache = app.path().app_cache_dir()?.join("musiccore");
                let db_path = data.join("library.db");
                let lib = Arc::new(Mutex::new(Library::open(&db_path)?));
                let covers = CoverCache::new(cache.join("covers"))?;

                let (tx, rx) = mpsc::channel::<Pump>();
                let sink_tx = tx.clone();
                let sink: engine::EventSink = Box::new(move |e| {
                    let _ = sink_tx.send(Pump::Engine(e));
                });

                #[cfg(target_os = "android")]
                let mobile = _api.register_android_plugin("app.musiccore.plugin", "MusicCorePlugin")?;

                #[cfg(desktop)]
                let engine: Box<dyn engine::Engine> = match engine::desktop::DesktopEngine::start(sink) {
                    Ok(e) => Box::new(e),
                    Err(err) => {
                        eprintln!("musiccore: no audio output ({err}); playback disabled");
                        Box::new(engine::NullEngine)
                    }
                };
                #[cfg(target_os = "android")]
                let engine: Box<dyn engine::Engine> = Box::new(engine::android::AndroidEngine::start(mobile.clone(), sink));
                #[cfg(target_os = "ios")]
                let engine: Box<dyn engine::Engine> = {
                    drop(sink);
                    Box::new(engine::NullEngine)
                };

                let yt_ep = match test_url("MUSICCORE_GOOGLE_URL") {
                    Some(base) => musiccore_core::youtube::Endpoints::local(&base),
                    None => Default::default(),
                };
                #[cfg(desktop)]
                let yt_auth: Box<dyn youtube::Authorizer> = {
                    let id = youtube::env_setting("MUSICCORE_GOOGLE_CLIENT_ID", option_env!("MUSICCORE_GOOGLE_CLIENT_ID"));
                    let secret = youtube::env_setting("MUSICCORE_GOOGLE_CLIENT_SECRET", option_env!("MUSICCORE_GOOGLE_CLIENT_SECRET"));
                    Box::new(youtube::loopback::LoopbackAuth {
                        oauth: id.map(|id| musiccore_core::youtube::OAuth::new(yt_ep.clone(), &id, secret.as_deref())),
                        user: Default::default(),
                        opener: if test_url("MUSICCORE_GOOGLE_URL").is_some() {
                            // Debug builds against a test server: its sign-in page answers at once.
                            Box::new(|url: &str| {
                                let url = url.to_string();
                                std::thread::spawn(move || {
                                    let _ = ureq::get(&url).call();
                                });
                                Ok(())
                            })
                        } else {
                            Box::new(youtube::loopback::open_browser)
                        },
                        timeout: std::time::Duration::from_secs(300),
                    })
                };
                #[cfg(target_os = "android")]
                let yt_auth: Box<dyn youtube::Authorizer> = Box::new(youtube::PlayServicesAuth { handle: mobile.clone() });
                #[cfg(target_os = "ios")]
                let yt_auth: Box<dyn youtube::Authorizer> = Box::new(youtube::Unsupported);
                let yt = youtube::YouTubeSession::new(yt_ep, yt_auth, secrets::desktop_store(youtube::SECRET_KEY));
                youtube::YouTubeSession::maintain(&lib);
                yt.load_client(&lib);

                #[cfg(target_os = "android")]
                let sync_store: Box<dyn secrets::SecretStore> =
                    Box::new(secrets::AndroidStore { handle: mobile.clone(), key: sync::SECRET_KEY.into() });
                #[cfg(not(target_os = "android"))]
                let sync_store = secrets::desktop_store(sync::SECRET_KEY);
                let sync = sync::SyncSession::new(sync_store);
                let (sync_tx, sync_rx) = mpsc::channel::<sync::Wake>();
                sync.attach(sync_tx);

                let player = player::Player::new(app.clone(), engine, lib.clone());
                let dbus_name = format!("musiccore.{}", app.config().identifier.replace(['-', ' '], "_"));
                app.manage(MusicCore {
                    lib,
                    db_path,
                    covers,
                    player,
                    pump: tx,
                    scan_cancel: Mutex::new(None),
                    window_label: window_label.clone(),
                    display_name: display_name.clone(),
                    dbus_name,
                    #[cfg(target_os = "android")]
                    mobile,
                    lrclib: musiccore_core::net::Lrclib::new(
                        &test_url("MUSICCORE_LRCLIB_URL").unwrap_or_else(|| "https://lrclib.net".into()),
                    ),
                    acoustid_base: test_url("MUSICCORE_ACOUSTID_URL"),
                    jobs: Default::default(),
                    yt,
                    sync,
                    focus: Default::default(),
                    remote: Default::default(),
                });
                sync::start(app.clone(), sync_rx)?;
                remote::start(app.clone())?;

                // Keep YouTube data fresh (30-day rule) without the user opening the tab.
                let handle = app.clone();
                std::thread::Builder::new().name("musiccore-youtube".into()).spawn(move || {
                    std::thread::sleep(std::time::Duration::from_secs(15));
                    let Some(mc) = handle.try_state::<MusicCore<R>>() else { return };
                    if mc.yt.wants_background_sync(&mc.lib) {
                        use tauri::Emitter;
                        if let Ok(r) = mc.yt.sync(&mc.lib, false) {
                            mc.player.drop_missing();
                            let _ = handle.emit(commands::YOUTUBE_SYNC_EVENT, &r);
                        }
                    }
                })?;

                // Engine and media-key events are handled here, never on the audio thread.
                let handle = app.clone();
                std::thread::Builder::new().name("musiccore-events".into()).spawn(move || {
                    for msg in rx {
                        let Some(mc) = handle.try_state::<MusicCore<R>>() else { continue };
                        match msg {
                            Pump::Engine(e) => mc.player.on_engine_event(e),
                            Pump::Control(c) => mc.handle_control(c),
                        }
                    }
                })?;
                Ok(())
            })
            .register_asynchronous_uri_scheme_protocol("musiccore", |ctx, request, responder| {
                let app = ctx.app_handle().clone();
                let path = request.uri().path().to_string();
                tauri::async_runtime::spawn_blocking(move || responder.respond(cover_response(&app, &path)));
            })
            .on_event(|app, event| {
                if let RunEvent::Exit = event {
                    if let Some(mc) = app.try_state::<MusicCore<R>>() {
                        mc.player.save();
                    }
                }
            })
            .build()
    }
}

/// Plugin with default settings.
pub fn init<R: Runtime>() -> TauriPlugin<R> {
    Builder::new().build()
}

/// Access from Rust host code: `app.musiccore().player()`.
pub trait MusicCoreExt<R: Runtime> {
    fn musiccore(&self) -> tauri::State<'_, MusicCore<R>>;
}

impl<R: Runtime, T: Manager<R>> MusicCoreExt<R> for T {
    fn musiccore(&self) -> tauri::State<'_, MusicCore<R>> {
        self.state::<MusicCore<R>>()
    }
}

#[cfg(test)]
mod cover_path_tests {
    use super::parse_cover_path;

    #[test]
    fn small_and_large_cover_paths() {
        assert_eq!(parse_cover_path("/cover/12"), Some((12, false)));
        assert_eq!(parse_cover_path("/cover/12/"), Some((12, false)));
        assert_eq!(parse_cover_path("/cover/12/large"), Some((12, true)));
        assert_eq!(parse_cover_path("/cover/x/large"), None);
        assert_eq!(parse_cover_path("/other/12"), None);
    }
}
