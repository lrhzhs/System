//! Tag and cover reading with `lofty`.

use std::path::Path;

use lofty::config::ParseOptions;
use lofty::file::FileType;
use lofty::picture::PictureType;
use lofty::prelude::*;
use lofty::probe::Probe;
use lofty::tag::Tag;

use crate::model::TagInfo;
use crate::{Error, Result};

fn open(path: &Path, cover: bool) -> Result<lofty::file::TaggedFile> {
    let mut opts = ParseOptions::new();
    opts.read_cover_art(cover);
    Probe::open(path)
        .and_then(|p| p.options(opts).read())
        .map_err(|e| Error::Tags(e.to_string()))
}

fn best_tag(f: &lofty::file::TaggedFile) -> Option<&Tag> {
    f.primary_tag().or_else(|| f.first_tag())
}

fn codec_name(t: FileType) -> &'static str {
    match t {
        FileType::Mpeg => "mp3",
        FileType::Flac => "flac",
        FileType::Mp4 => "m4a",
        FileType::Vorbis => "vorbis",
        FileType::Opus => "opus",
        FileType::Wav => "wav",
        FileType::Aac => "aac",
        _ => "other",
    }
}

fn clean(s: Option<std::borrow::Cow<'_, str>>) -> String {
    s.map(|v| v.trim().trim_matches('\0').to_string()).unwrap_or_default()
}

fn year_of(tag: &Tag) -> Option<u32> {
    if let Some(ts) = tag.date() {
        if ts.year > 0 {
            return Some(ts.year as u32);
        }
    }
    let raw = tag.get_string(ItemKey::Year).or_else(|| tag.get_string(ItemKey::RecordingDate))?;
    raw.get(..4)?.parse().ok().filter(|y| *y > 0)
}

/// Reads tags and audio properties. Cover art is skipped (it is read lazily, see [`read_cover`]),
/// which keeps scanning fast and memory flat.
pub fn read_tags(path: &Path) -> Result<TagInfo> {
    let f = open(path, false)?;
    let props = f.properties();
    let mut info = TagInfo {
        duration_ms: props.duration().as_millis() as u64,
        codec: codec_name(f.file_type()).to_string(),
        ..Default::default()
    };
    if let Some(tag) = best_tag(&f) {
        info.title = clean(tag.title());
        info.artist = clean(tag.artist());
        info.album = clean(tag.album());
        info.album_artist = tag.get_string(ItemKey::AlbumArtist).map(|s| s.trim().to_string()).unwrap_or_default();
        info.genre = clean(tag.genre());
        info.track_no = tag.track();
        info.disc_no = tag.disk();
        info.year = year_of(tag);
        info.has_lyrics = tag.get_string(ItemKey::Lyrics).is_some() || tag.get_string(ItemKey::UnsyncLyrics).is_some();
    }
    if info.title.is_empty() {
        info.title = path.file_stem().and_then(|s| s.to_str()).unwrap_or("").to_string();
    }
    Ok(info)
}

/// Embedded lyrics (plain or LRC text), used by the lyrics module.
pub fn read_embedded_lyrics(path: &Path) -> Option<String> {
    let f = open(path, false).ok()?;
    let tag = best_tag(&f)?;
    tag.get_string(ItemKey::Lyrics)
        .or_else(|| tag.get_string(ItemKey::UnsyncLyrics))
        .map(str::to_string)
}

const FOLDER_COVERS: &[&str] = &["cover", "folder", "front", "album", "albumart"];
const IMAGE_EXT: &[&str] = &["jpg", "jpeg", "png", "webp"];

/// Embedded front cover (or any embedded picture), else cover.jpg / folder.jpg … next to the file.
pub fn read_cover(path: &Path) -> Option<Vec<u8>> {
    if let Ok(f) = open(path, true) {
        for tag in f.tags() {
            let pics = tag.pictures();
            if let Some(p) = pics.iter().find(|p| p.pic_type() == PictureType::CoverFront).or_else(|| pics.first()) {
                if !p.data().is_empty() {
                    return Some(p.data().to_vec());
                }
            }
        }
    }
    let dir = path.parent()?;
    let entries = std::fs::read_dir(dir).ok()?;
    let mut best: Option<(usize, std::path::PathBuf)> = None;
    for e in entries.flatten() {
        let p = e.path();
        let (Some(stem), Some(ext)) = (p.file_stem().and_then(|s| s.to_str()), p.extension().and_then(|s| s.to_str())) else {
            continue;
        };
        if !IMAGE_EXT.contains(&ext.to_ascii_lowercase().as_str()) {
            continue;
        }
        if let Some(rank) = FOLDER_COVERS.iter().position(|n| stem.eq_ignore_ascii_case(n)) {
            if best.as_ref().is_none_or(|(r, _)| rank < *r) {
                best = Some((rank, p));
            }
        }
    }
    best.and_then(|(_, p)| std::fs::read(p).ok())
}
