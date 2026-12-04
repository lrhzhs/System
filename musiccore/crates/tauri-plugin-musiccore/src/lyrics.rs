//! Lyrics, recognition and transcription, on top of `musiccore_core`.
//!
//! The library lock is never held during file reads, network calls or decoding:
//! each function reads what it needs, lets go, does the slow work, then stores.

use std::path::{Path, PathBuf};
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex, MutexGuard};

use musiccore_core::db::Library;
use musiccore_core::lyrics::{self, Found, Lyrics, LyricsSource};
use musiccore_core::model::Track;
use musiccore_core::net::{AcoustId, Candidate, Lrclib, LrclibResult, SongQuery};
use musiccore_core::{fingerprint, now_ms};
use serde::{Deserialize, Serialize};

use crate::{Error, Result};

/// "LRCLIB has nothing" is asked again after a week (lyrics get added all the time).
const MISS_RETRY_MS: i64 = 7 * 24 * 3600 * 1000;
/// Marks LRCLIB lyrics the user removed: never fetched again on its own.
const REMOVED: &str = "\u{0}removed";

fn lock(m: &Mutex<Library>) -> MutexGuard<'_, Library> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct LyricsSettings {
    /// Look lyrics up on LRCLIB (sends title, artist, album and length).
    pub online: bool,
    /// The user's own AcoustID application key (optional if the app was built with one).
    pub acoustid_key: String,
    /// faster-whisper transcription (desktop only, needs a separate install).
    pub whisper_enabled: bool,
    pub whisper_command: String,
    pub whisper_model: String,
    /// Empty = detect.
    pub whisper_language: String,
}

impl Default for LyricsSettings {
    fn default() -> Self {
        Self {
            online: true,
            acoustid_key: String::new(),
            whisper_enabled: false,
            whisper_command: "whisper-ctranslate2".into(),
            whisper_model: "small".into(),
            whisper_language: String::new(),
        }
    }
}

const SETTINGS_KEY: &str = "lyrics";

pub fn settings(lib: &Mutex<Library>) -> LyricsSettings {
    lock(lib).get_setting(SETTINGS_KEY).unwrap_or_default()
}

pub fn save_settings(lib: &Mutex<Library>, s: &LyricsSettings) -> Result<()> {
    lock(lib).set_setting(SETTINGS_KEY, s)?;
    Ok(())
}

/// Key built into this copy of the app (environment variable at build time), if any.
pub fn builtin_acoustid_key() -> Option<String> {
    std::env::var("MUSICCORE_ACOUSTID_KEY")
        .ok()
        .or_else(|| option_env!("MUSICCORE_ACOUSTID_KEY").map(str::to_string))
        .filter(|k| !k.trim().is_empty())
}

fn acoustid_key(s: &LyricsSettings) -> Option<String> {
    Some(s.acoustid_key.trim().to_string()).filter(|k| !k.is_empty()).or_else(builtin_acoustid_key)
}

struct Snapshot {
    track: Track,
    uid: String,
    rows: Vec<musiccore_core::model::StoredLyrics>,
    offset_ms: i64,
    prefer: Option<LyricsSource>,
    settings: LyricsSettings,
}

fn snapshot(lib: &Mutex<Library>, track_id: i64) -> Result<Snapshot> {
    let l = lock(lib);
    let track = l.track(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    let uid = track.uid.clone();
    let rows = l.lyrics_rows(&uid)?;
    let (offset_ms, prefer) = l.lyrics_prefs(&uid)?;
    let settings = l.get_setting(SETTINGS_KEY).unwrap_or_default();
    Ok(Snapshot { track, uid, rows, offset_ms, prefer: prefer.as_deref().and_then(LyricsSource::parse), settings })
}

/// The lyrics to show for a song. `online` allows an LRCLIB lookup (if switched on in the
/// settings); `force` asks LRCLIB again even if it answered before.
pub fn get(lib: &Mutex<Library>, lrclib: &Lrclib, track_id: i64, online: bool, force: bool) -> Result<Option<Lyrics>> {
    let s = snapshot(lib, track_id)?;
    let path = PathBuf::from(&s.track.path);
    let mut found = Found::default();
    let mut lrclib_row = None;
    for r in &s.rows {
        let Some(src) = LyricsSource::parse(&r.source) else { continue };
        if src == LyricsSource::Lrclib {
            lrclib_row = Some(r.clone());
            found.instrumental |= r.instrumental;
        }
        if !r.missing && !r.instrumental {
            found.add(src, Some(lyrics::parse(&r.text)));
        }
    }
    if s.track.youtube.is_none() {
        found.add(LyricsSource::Embedded, lyrics::read_embedded(&path));
        found.add(LyricsSource::Sidecar, lyrics::read_sidecar(&path));
    }

    let have_synced = found.items.iter().any(|(src, p)| p.synced || *src == LyricsSource::Imported);
    let ask = match &lrclib_row {
        _ if force => true,
        None => true,
        Some(r) if r.missing && r.text != REMOVED => now_ms() - r.fetched_at > MISS_RETRY_MS,
        Some(_) => false,
    };
    if online && s.settings.online && ask && (force || !have_synced) {
        let q = match &s.track.youtube {
            // Video titles carry extras ("Artist - Song (Official Video)"): search for the song.
            Some(y) => {
                let (artist, title) = musiccore_core::youtube::song_of(&s.track.title, &y.channel);
                SongQuery { title, artist, album: String::new(), duration_ms: s.track.duration_ms }
            }
            None => SongQuery {
                title: s.track.title.clone(),
                artist: s.track.artist.clone(),
                album: s.track.album.clone(),
                duration_ms: s.track.duration_ms,
            },
        };
        match lrclib.find(&q) {
            Ok(LrclibResult::Found { lyrics: p, text }) => {
                lock(lib).put_lyrics(&s.uid, "lrclib", &text, false, false)?;
                found.instrumental = false;
                found.items.retain(|(src, _)| *src != LyricsSource::Lrclib);
                found.add(LyricsSource::Lrclib, Some(p));
            }
            Ok(LrclibResult::Instrumental) => {
                lock(lib).put_lyrics(&s.uid, "lrclib", "", true, false)?;
                found.instrumental = true;
            }
            Ok(LrclibResult::NotFound) => lock(lib).put_lyrics(&s.uid, "lrclib", "", false, true)?,
            // Offline or LRCLIB down: show what we have, try again next time.
            Err(e) if !found.items.is_empty() => eprintln!("musiccore: LRCLIB: {e}"),
            Err(e) => return Err(e.into()),
        }
    }
    let instrumental = found.instrumental;
    Ok(found.into_lyrics(track_id, s.offset_ms, s.prefer).or_else(|| instrumental.then(|| Found::instrumental_only(track_id))))
}

/// Lyrics the user picked (file or pasted text). They win over every other source.
pub fn import(lib: &Mutex<Library>, track_id: i64, text: &str) -> Result<()> {
    let p = lyrics::parse(text);
    if p.is_empty() {
        return Err(Error::Other("no lyrics in this text".into()));
    }
    let l = lock(lib);
    let uid = l.uid_of(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    l.put_lyrics(&uid, "imported", &lyrics::to_text(&p), false, false)?;
    l.set_lyrics_source(&uid, None)?;
    Ok(())
}

/// Removes stored lyrics of one source. Files (tags, .lrc) are never changed.
pub fn remove(lib: &Mutex<Library>, track_id: i64, source: LyricsSource) -> Result<()> {
    let l = lock(lib);
    let uid = l.uid_of(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    match source {
        LyricsSource::Imported | LyricsSource::Transcribed => l.delete_lyrics(&uid, source.as_str())?,
        // Remembered as removed, so it does not come back by itself.
        LyricsSource::Lrclib => l.put_lyrics(&uid, "lrclib", REMOVED, false, true)?,
        LyricsSource::Embedded | LyricsSource::Sidecar => {
            return Err(Error::Other("lyrics in the music file are not changed; choose another source instead".into()))
        }
    }
    l.set_lyrics_source(&uid, None)?;
    Ok(())
}

pub fn set_offset(lib: &Mutex<Library>, track_id: i64, offset_ms: i64) -> Result<()> {
    let l = lock(lib);
    let uid = l.uid_of(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    l.set_lyrics_offset(&uid, offset_ms.clamp(-60_000, 60_000))?;
    Ok(())
}

pub fn set_source(lib: &Mutex<Library>, track_id: i64, source: Option<LyricsSource>) -> Result<()> {
    let l = lock(lib);
    let uid = l.uid_of(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    l.set_lyrics_source(&uid, source.map(|s| s.as_str()))?;
    Ok(())
}

// ----------------------------------------------------------- recognition

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Identification {
    pub candidates: Vec<Candidate>,
}

/// Fingerprints the song (first 2 minutes) and asks AcoustID who it is.
/// Recognition and transcription read the audio file: local songs only. Nothing is taken
/// from YouTube's audio.
fn local_only(s: &Snapshot) -> Result<()> {
    match s.track.youtube {
        Some(_) => Err(Error::Other("only for local files".into())),
        None => Ok(()),
    }
}

pub fn identify(lib: &Mutex<Library>, track_id: i64, acoustid_base: Option<&str>) -> Result<Identification> {
    let s = snapshot(lib, track_id)?;
    local_only(&s)?;
    let key = acoustid_key(&s.settings).ok_or_else(|| Error::Other("acoustidKeyMissing".into()))?;
    let fp = fingerprint::fingerprint_file(Path::new(&s.track.path), s.track.duration_ms)?;
    let client = match acoustid_base {
        Some(b) => AcoustId::with_base(b, &key),
        None => AcoustId::new(&key),
    };
    Ok(Identification { candidates: client.lookup(&fp.encoded, fp.duration_s)? })
}

pub fn apply_identity(lib: &Mutex<Library>, track_id: i64, c: &Candidate) -> Result<()> {
    if track_id < 0 {
        return Err(Error::Other("only for local files".into()));
    }
    let mut l = lock(lib);
    let uid = l.uid_of(track_id)?.ok_or_else(|| Error::Other("song not found".into()))?;
    l.set_override(&uid, c.title.trim(), c.artist.trim(), c.album.trim(), Some(&c.recording_id))?;
    // New name, new chance: ask LRCLIB again instead of remembering an old miss.
    if l.lyrics_rows(&uid)?.iter().any(|r| r.source == "lrclib" && r.missing && r.text != REMOVED) {
        l.delete_lyrics(&uid, "lrclib")?;
    }
    Ok(())
}

// ---------------------------------------------------------- transcription

/// Runs faster-whisper on the song and stores the result as "transcribed".
#[cfg(desktop)]
pub fn transcribe(lib: &Mutex<Library>, track_id: i64, cancel: &AtomicBool) -> Result<()> {
    let s = snapshot(lib, track_id)?;
    local_only(&s)?;
    if !s.settings.whisper_enabled {
        return Err(Error::Other("transcription is switched off in the settings".into()));
    }
    let p = crate::transcribe::run(&s.settings, Path::new(&s.track.path), cancel)?;
    lock(lib).put_lyrics(&s.uid, "transcribed", &lyrics::to_text(&p), false, false)?;
    Ok(())
}

#[cfg(mobile)]
pub fn transcribe(_lib: &Mutex<Library>, _track_id: i64, _cancel: &AtomicBool) -> Result<()> {
    Err(Error::Other("transcription is only available on the desktop".into()))
}

/// Keeps the cancel flag of the running transcription.
#[derive(Default)]
pub struct Jobs {
    pub transcribe: Mutex<Option<Arc<AtomicBool>>>,
}
