//! MusicCore core: everything that does not need Tauri or an audio device.
//!
//! * [`db::Library`]   SQLite library (tracks, folders, playlists, stats, settings)
//! * [`scan`]          incremental folder scanner (mp3/flac/m4a/ogg/wav)
//! * [`tags`]          tag + cover reading via `lofty`
//! * [`art`]           lazy, cached album-art thumbnails
//! * [`home`]          Start tab: recently played, mixes, listening stats
//! * [`queue::Queue`]  play queue with shuffle / repeat
//! * [`eq`]            10-band peaking equalizer (RBJ biquads)
//! * [`lyrics`]        LRC / SRT parsing, lyrics sources and choice
//! * [`net`]           LRCLIB and AcoustID clients
//! * [`fingerprint`]   Chromaprint fingerprints for song recognition
//! * [`dav`]           minimal WebDAV client for the user's Nextcloud
//! * [`sync`]          sync between devices through Nextcloud (merge, conflict log)
//! * [`youtube`]       Google OAuth token calls, YouTube Data API (read-only), song matching
//!
//! Kept free of platform code so it builds and tests on any host, and so the
//! Android and Windows engines share exactly the same library and queue logic.

pub mod art;
pub mod dav;
pub mod db;
pub mod eq;
pub mod error;
#[cfg(any(test, feature = "fake-dav"))]
pub mod fakedav;
pub mod fingerprint;
pub mod home;
pub mod lyrics;
pub mod model;
pub mod net;
pub mod queue;
pub mod scan;
pub mod sync;
pub mod tags;
pub mod uid;
pub mod youtube;
pub mod ytdb;

pub use error::{Error, Result};

/// Milliseconds since the Unix epoch.
pub fn now_ms() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}
