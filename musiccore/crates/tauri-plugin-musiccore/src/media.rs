//! System media controls on desktop: Windows media keys and the volume/lock-screen overlay
//! (SMTC), MPRIS on Linux. Created lazily on first playback, always on the main thread.
//! On Android the Media3 session in the Kotlin service does this job.

use tauri::{AppHandle, Runtime};

use crate::player::Snapshot;

#[cfg(desktop)]
mod imp {
    use std::cell::RefCell;
    use std::time::Duration;

    use souvlaki::{MediaControlEvent, MediaControls, MediaMetadata, MediaPlayback, MediaPosition, PlatformConfig, SeekDirection};
    use tauri::{AppHandle, Manager, Runtime};

    use crate::player::{Snapshot, Status};
    use crate::{Control, MusicCore, Pump};

    thread_local! {
        static CONTROLS: RefCell<Option<MediaControls>> = const { RefCell::new(None) };
        static FAILED: RefCell<bool> = const { RefCell::new(false) };
    }

    static LAST_TRACK: std::sync::Mutex<Option<i64>> = std::sync::Mutex::new(None);

    fn ensure<R: Runtime>(app: &AppHandle<R>) -> bool {
        if CONTROLS.with(|c| c.borrow().is_some()) {
            return true;
        }
        if FAILED.with(|f| *f.borrow()) {
            return false;
        }
        let Some(mc) = app.try_state::<MusicCore<R>>() else { return false };
        #[allow(unused_mut)]
        let mut hwnd = None;
        #[cfg(windows)]
        {
            let Some(w) = app.get_webview_window(&mc.window_label) else { return false };
            match w.hwnd() {
                Ok(h) => hwnd = Some(h.0 as *mut std::ffi::c_void),
                Err(_) => return false,
            }
        }
        let config = PlatformConfig { display_name: &mc.display_name, dbus_name: &mc.dbus_name, hwnd };
        let created = MediaControls::new(config).ok().and_then(|mut c| {
            let tx = mc.pump.clone();
            c.attach(move |e| {
                let control = match e {
                    MediaControlEvent::Play => Control::Play,
                    MediaControlEvent::Pause => Control::Pause,
                    MediaControlEvent::Toggle => Control::Toggle,
                    MediaControlEvent::Next => Control::Next,
                    MediaControlEvent::Previous => Control::Previous,
                    MediaControlEvent::Stop => Control::Stop,
                    MediaControlEvent::SetPosition(MediaPosition(p)) => Control::SeekTo(p.as_millis() as u64),
                    MediaControlEvent::Seek(SeekDirection::Forward) => Control::SeekBy(10_000),
                    MediaControlEvent::Seek(SeekDirection::Backward) => Control::SeekBy(-10_000),
                    MediaControlEvent::SeekBy(SeekDirection::Forward, d) => Control::SeekBy(d.as_millis() as i64),
                    MediaControlEvent::SeekBy(SeekDirection::Backward, d) => Control::SeekBy(-(d.as_millis() as i64)),
                    _ => return,
                };
                let _ = tx.send(Pump::Control(control));
            })
            .ok()
            .map(|_| c)
        });
        match created {
            Some(c) => {
                CONTROLS.with(|slot| *slot.borrow_mut() = Some(c));
                true
            }
            None => {
                FAILED.with(|f| *f.borrow_mut() = true);
                false
            }
        }
    }

    pub fn update<R: Runtime>(app: &AppHandle<R>, snap: &Snapshot) {
        if snap.track.is_none() && snap.status == Status::Stopped && !CONTROLS.with(|c| c.borrow().is_some()) {
            return;
        }
        let progress = Some(MediaPosition(Duration::from_millis(snap.position_ms)));
        let playback = match snap.status {
            Status::Playing => MediaPlayback::Playing { progress },
            Status::Paused => MediaPlayback::Paused { progress },
            Status::Stopped => MediaPlayback::Stopped,
        };
        let handle = app.clone();
        let _ = app.run_on_main_thread(move || {
            if ensure(&handle) {
                CONTROLS.with(|c| {
                    if let Some(c) = c.borrow_mut().as_mut() {
                        let _ = c.set_playback(playback);
                    }
                });
            }
        });

        // Metadata (and cover) only when the song changes; the cover may need decoding, so
        // it is prepared off the main thread.
        let id = snap.track.as_ref().map(|t| t.id);
        {
            let mut last = LAST_TRACK.lock().unwrap_or_else(|e| e.into_inner());
            if *last == id {
                return;
            }
            *last = id;
        }
        let Some(track) = snap.track.clone() else { return };
        let handle = app.clone();
        std::thread::spawn(move || {
            let cover = handle
                .try_state::<MusicCore<R>>()
                .and_then(|mc| mc.cover_file(track.id))
                .map(|p| format!("file://{}", p.to_string_lossy().replace('\\', "/")));
            let h2 = handle.clone();
            let _ = handle.run_on_main_thread(move || {
                if ensure(&h2) {
                    CONTROLS.with(|c| {
                        if let Some(c) = c.borrow_mut().as_mut() {
                            let _ = c.set_metadata(MediaMetadata {
                                title: Some(&track.title),
                                artist: Some(&track.artist),
                                album: Some(&track.album),
                                cover_url: cover.as_deref(),
                                duration: Some(Duration::from_millis(track.duration_ms)),
                            });
                        }
                    });
                }
            });
        });
    }
}

#[cfg(desktop)]
pub fn update<R: Runtime>(app: &AppHandle<R>, snap: &Snapshot) {
    imp::update(app, snap)
}

#[cfg(mobile)]
pub fn update<R: Runtime>(_app: &AppHandle<R>, _snap: &Snapshot) {}
