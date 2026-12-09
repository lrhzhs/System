//! Album-art thumbnails, created lazily on first request and cached on disk.
//!
//! Nothing is decoded during scanning. The first time the UI asks for a cover we read it,
//! shrink it to a small JPEG and store it under `<cache>/<key>.jpg`; misses are remembered
//! as `<key>.none` so files without art are not re-read on every scroll.

use std::path::{Path, PathBuf};

use image::ImageReader;
use xxhash_rust::xxh3::xxh3_64;

use crate::{Error, Result};

pub const THUMB_SIZE: u32 = 256;
/// The big picture on the "now playing" screen and in the system media controls.
pub const LARGE_SIZE: u32 = 1000;

/// One cache key per album folder, so all tracks of an album share a thumbnail.
pub fn cover_key(track_path: &Path, album_artist: &str, album: &str, uid: &str) -> String {
    if album.trim().is_empty() {
        return format!("t{uid}");
    }
    let dir = track_path.parent().map(|p| p.to_string_lossy().to_string()).unwrap_or_default();
    format!("a{:016x}", xxh3_64(format!("{dir}\u{1}{album_artist}\u{1}{album}").as_bytes()))
}

/// Shrinks any supported image (jpeg/png/webp) to fit `max`×`max`, encoded as JPEG.
pub fn make_thumbnail(bytes: &[u8], max: u32) -> Result<Vec<u8>> {
    let img = ImageReader::new(std::io::Cursor::new(bytes))
        .with_guessed_format()
        .map_err(|e| Error::Image(e.to_string()))?
        .decode()
        .map_err(|e| Error::Image(e.to_string()))?;
    let thumb = if img.width() > max || img.height() > max { img.thumbnail(max, max) } else { img };
    let mut out = Vec::new();
    let enc = image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, 82);
    thumb.to_rgb8().write_with_encoder(enc).map_err(|e| Error::Image(e.to_string()))?;
    Ok(out)
}

pub struct CoverCache {
    dir: PathBuf,
}

impl CoverCache {
    pub fn new(dir: impl Into<PathBuf>) -> Result<Self> {
        let dir = dir.into();
        std::fs::create_dir_all(&dir)?;
        Ok(Self { dir })
    }

    /// Returns the cached thumbnail path, creating it with `load` on a miss. `None` = no art.
    pub fn get_or_create(&self, key: &str, load: impl FnOnce() -> Option<Vec<u8>>) -> Option<PathBuf> {
        self.sized(key, "", THUMB_SIZE, load)
    }

    /// Like [`get_or_create`](Self::get_or_create), but up to `LARGE_SIZE` pixels.
    pub fn get_or_create_large(&self, key: &str, load: impl FnOnce() -> Option<Vec<u8>>) -> Option<PathBuf> {
        self.sized(key, "-l", LARGE_SIZE, load)
    }

    fn sized(&self, key: &str, suffix: &str, max: u32, load: impl FnOnce() -> Option<Vec<u8>>) -> Option<PathBuf> {
        let jpg = self.dir.join(format!("{key}{suffix}.jpg"));
        if jpg.exists() {
            return Some(jpg);
        }
        let none = self.dir.join(format!("{key}.none"));
        if none.exists() {
            return None;
        }
        match load().and_then(|b| make_thumbnail(&b, max).ok()) {
            Some(thumb) => {
                let tmp = self.dir.join(format!("{key}{suffix}.tmp"));
                if std::fs::write(&tmp, &thumb).and_then(|_| std::fs::rename(&tmp, &jpg)).is_ok() {
                    Some(jpg)
                } else {
                    None
                }
            }
            None => {
                let _ = std::fs::write(none, b"");
                None
            }
        }
    }

    /// Forget negative entries, e.g. after a rescan found new cover files.
    pub fn clear_misses(&self) {
        if let Ok(rd) = std::fs::read_dir(&self.dir) {
            for e in rd.flatten() {
                if e.path().extension().is_some_and(|x| x == "none") {
                    let _ = std::fs::remove_file(e.path());
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn png(w: u32, h: u32) -> Vec<u8> {
        let img = image::RgbImage::from_pixel(w, h, image::Rgb([200, 30, 90]));
        let mut out = Vec::new();
        image::DynamicImage::ImageRgb8(img).write_to(&mut std::io::Cursor::new(&mut out), image::ImageFormat::Png).unwrap();
        out
    }

    #[test]
    fn thumbnail_is_small_jpeg() {
        let t = make_thumbnail(&png(1000, 800), 256).unwrap();
        assert_eq!(&t[..2], &[0xFF, 0xD8]);
        let img = image::load_from_memory(&t).unwrap();
        assert!(img.width() <= 256 && img.height() <= 256);
    }

    #[test]
    fn cache_hits_and_remembers_misses() {
        let d = tempfile::tempdir().unwrap();
        let c = CoverCache::new(d.path()).unwrap();
        assert!(c.get_or_create("k1", || Some(png(300, 300))).is_some());
        assert!(c.get_or_create("k1", || panic!("must come from cache")).is_some());
        assert!(c.get_or_create("k2", || None).is_none());
        assert!(c.get_or_create("k2", || panic!("miss must be cached")).is_none());
        c.clear_misses();
        assert!(c.get_or_create("k2", || Some(png(10, 10))).is_some());
    }

    #[test]
    fn large_cover_is_cached_separately() {
        let d = tempfile::tempdir().unwrap();
        let c = CoverCache::new(d.path()).unwrap();
        let small = c.get_or_create("k", || Some(png(1600, 1600))).unwrap();
        let large = c.get_or_create_large("k", || Some(png(1600, 1600))).unwrap();
        assert_ne!(small, large);
        assert_eq!(image::open(&small).unwrap().width(), THUMB_SIZE);
        assert_eq!(image::open(&large).unwrap().width(), LARGE_SIZE);
        assert!(c.get_or_create_large("k", || panic!("must come from cache")).is_some());
        // a file without art is remembered for both sizes
        assert!(c.get_or_create("none", || None).is_none());
        assert!(c.get_or_create_large("none", || panic!("miss must be shared")).is_none());
    }

    #[test]
    fn album_key_shared_by_album_tracks() {
        let a = cover_key(Path::new("/m/A/1.mp3"), "X", "Alb", "u1");
        let b = cover_key(Path::new("/m/A/2.mp3"), "X", "Alb", "u2");
        assert_eq!(a, b);
        assert_ne!(a, cover_key(Path::new("/m/B/1.mp3"), "X", "Alb", "u1"));
        assert_eq!(cover_key(Path::new("/m/A/1.mp3"), "", "", "u1"), "tu1");
    }
}
