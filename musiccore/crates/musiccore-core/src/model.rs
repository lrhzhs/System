use serde::{Deserialize, Serialize};

/// File extensions the scanner picks up (lower case).
pub const AUDIO_EXTENSIONS: &[&str] = &["mp3", "flac", "m4a", "ogg", "oga", "wav"];

pub fn is_audio_path(p: &std::path::Path) -> bool {
    p.extension().and_then(|e| e.to_str()).map(|e| AUDIO_EXTENSIONS.contains(&e.to_ascii_lowercase().as_str())).unwrap_or(false)
}

/// One track as the UI and the API see it: a local file, or a YouTube video (`source` "youtube",
/// negative `id`, details in `youtube`).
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
    /// "local" or "youtube".
    pub source: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub youtube: Option<YtInfo>,
}

/// YouTube details of a track. Played only in the official embedded player.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtInfo {
    pub video_id: String,
    pub channel: String,
    pub thumb: String,
    /// The owner allows playback outside youtube.com.
    pub embeddable: bool,
    /// Library id of the local file the user matched to this video.
    pub matched_id: Option<i64>,
}

/// One of the user's YouTube playlists (or "Liked videos": `special` = "likes").
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtPlaylistRow {
    pub id: String,
    pub title: String,
    pub item_count: u32,
    pub thumb: String,
    pub special: Option<String>,
    /// Private or deleted videos left out of the list.
    pub hidden: u32,
    /// When the list of videos was last loaded (0 = never).
    pub items_at: i64,
}

/// A local song that may be the same as a YouTube video.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MatchCandidate {
    pub track: Track,
    pub score: f32,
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

/// One entry of a playlist. `kind` is "local" (ref = track uid) or "youtube" (ref = video ID).
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlaylistItem {
    pub pos: u32,
    pub kind: String,
    pub r#ref: String,
    /// Resolved track: the local file, or the YouTube video if its details are stored.
    pub track: Option<Track>,
    /// What the song is, for entries whose file is not on this device (from sync). v1.3
    pub hint: Option<Hint>,
}

/// Title, artist and length of a song: names entries whose file is missing, and finds the
/// same song when two devices have different files of it.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
pub struct Hint {
    pub t: String,
    pub a: String,
    /// Length in ms.
    pub d: u64,
}

impl Hint {
    pub fn of(t: &Track) -> Self {
        Self { t: t.title.clone(), a: t.artist.clone(), d: t.duration_ms }
    }
}

/// A playlist entry as stored.
#[derive(Debug, Clone, PartialEq)]
pub struct RawItem {
    pub kind: String,
    pub r#ref: String,
    pub hint: Option<Hint>,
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
