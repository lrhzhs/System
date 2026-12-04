use serde::{Deserialize, Serialize};

/// File extensions the scanner picks up (lower case).
pub const AUDIO_EXTENSIONS: &[&str] = &["mp3", "flac", "m4a", "ogg", "oga", "wav"];

pub fn is_audio_path(p: &std::path::Path) -> bool {
    p.extension().and_then(|e| e.to_str()).map(|e| AUDIO_EXTENSIONS.contains(&e.to_ascii_lowercase().as_str())).unwrap_or(false)
}

/// One local track as the UI and the API see it.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Track {
    pub id: i64,
    /// Stable identity across devices (see [`crate::uid`]).
    pub uid: String,
    pub path: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: String,
    pub track_no: Option<u32>,
    pub disc_no: Option<u32>,
    pub year: Option<u32>,
    pub genre: String,
    pub duration_ms: u64,
    pub codec: String,
    pub has_lyrics: bool,
    pub favorite: bool,
    pub play_count: u32,
    /// Always "local" here; YouTube items arrive in phase 4.
    pub source: String,
}

/// Tag data read from a file (no database ids yet).
#[derive(Debug, Clone, Default, PartialEq)]
pub struct TagInfo {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: String,
    pub track_no: Option<u32>,
    pub disc_no: Option<u32>,
    pub year: Option<u32>,
    pub genre: String,
    pub duration_ms: u64,
    pub codec: String,
    pub has_lyrics: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum SortKey {
    #[default]
    Artist,
    Title,
    Album,
    Added,
    Duration,
    PlayCount,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct TrackQuery {
    pub search: String,
    pub sort: SortKey,
    pub descending: bool,
    pub favorites_only: bool,
    pub artist: Option<String>,
    pub album: Option<String>,
    /// With `album`: the album artist (or artist when the file has none).
    pub album_artist: Option<String>,
    pub offset: u32,
    pub limit: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Page<T> {
    pub total: u32,
    pub offset: u32,
    pub items: Vec<T>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct AlbumRow {
    pub album: String,
    pub album_artist: String,
    pub tracks: u32,
    pub year: Option<u32>,
    /// A track of this album, used to fetch the cover.
    pub cover_track_id: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ArtistRow {
    pub artist: String,
    pub tracks: u32,
    pub albums: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Folder {
    pub id: i64,
    pub path: String,
    pub tracks: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Playlist {
    pub id: String,
    pub name: String,
    pub items: u32,
    pub duration_ms: u64,
    pub updated_at: i64,
}

/// One entry of a playlist. `kind` is "local" (ref = track uid) or, from phase 4, "youtube".
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlaylistItem {
    pub pos: u32,
    pub kind: String,
    pub r#ref: String,
    /// Resolved local track, if the uid exists in this device's library.
    pub track: Option<Track>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ScanReport {
    pub scanned: u32,
    pub added: u32,
    pub updated: u32,
    pub removed: u32,
    pub errors: Vec<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ScanProgress {
    pub folder: String,
    pub seen: u32,
    pub changed: u32,
    pub done: bool,
}

/// A lyrics row from the database cache.
#[derive(Debug, Clone, PartialEq)]
pub struct StoredLyrics {
    pub source: String,
    pub text: String,
    pub instrumental: bool,
    /// The source was asked and had nothing.
    pub missing: bool,
    pub fetched_at: i64,
}
