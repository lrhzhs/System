//! Incremental folder scanner.
//!
//! Only new or changed files (size or mtime differ) are opened; unchanged files cost one
//! `stat`. Files that disappeared are dropped from the index, except when the whole folder
//! is unreachable (unplugged drive, SD card), in which case the index is left untouched.

use std::collections::HashSet;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::UNIX_EPOCH;

use walkdir::WalkDir;

use crate::db::Library;
use crate::model::{is_audio_path, Folder, ScanProgress, ScanReport, TagInfo};
use crate::{tags, uid, Result};

const BATCH: usize = 100;
const PROGRESS_EVERY: u32 = 50;
const MAX_ERRORS: usize = 50;

struct Pending {
    path: std::path::PathBuf,
    size: u64,
    mtime: i64,
    uid: String,
    info: TagInfo,
}

fn flush(lib: &mut Library, folder_id: i64, pending: &mut Vec<Pending>, report: &mut ScanReport) -> Result<()> {
    if pending.is_empty() {
        return Ok(());
    }
    let tx = lib.transaction()?;
    for p in pending.drain(..) {
        if Library::upsert_track(&tx, folder_id, &p.path, p.size, p.mtime, &p.uid, &p.info)? {
            report.added += 1;
        } else {
            report.updated += 1;
        }
    }
    tx.commit()?;
    Ok(())
}

fn hidden(name: &std::ffi::OsStr) -> bool {
    name.to_str().is_some_and(|s| s.starts_with('.'))
}

pub fn scan_folder(
    lib: &mut Library,
    folder: &Folder,
    cancel: &AtomicBool,
    progress: &mut dyn FnMut(ScanProgress),
    report: &mut ScanReport,
) -> Result<()> {
    let root = Path::new(&folder.path);
    if !root.is_dir() {
        report.errors.push(format!("folder not reachable, index kept: {}", folder.path));
        return Ok(());
    }
    let index = lib.folder_index(folder.id)?;
    let mut seen: HashSet<String> = HashSet::with_capacity(index.len());
    let mut pending: Vec<Pending> = Vec::with_capacity(BATCH);
    let mut prog = ScanProgress { folder: folder.path.clone(), ..Default::default() };

    let walker = WalkDir::new(root).follow_links(false).into_iter().filter_entry(|e| e.depth() == 0 || !hidden(e.file_name()));
    for entry in walker {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        let entry = match entry {
            Ok(e) => e,
            Err(e) => {
                if report.errors.len() < MAX_ERRORS {
                    report.errors.push(e.to_string());
                }
                continue;
            }
        };
        if !entry.file_type().is_file() || !is_audio_path(entry.path()) {
            continue;
        }
        let path = entry.path();
        let key = path.to_string_lossy().to_string();
        let Ok(meta) = entry.metadata() else { continue };
        let size = meta.len();
        let mtime = meta.modified().ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map(|d| d.as_secs() as i64).unwrap_or(0);
        seen.insert(key.clone());
        report.scanned += 1;
        prog.seen += 1;

        let unchanged = index.get(&key).is_some_and(|i| i.size == size && i.mtime == mtime);
        if !unchanged {
            match (tags::read_tags(path), uid::track_uid(path)) {
                (Ok(mut info), Ok(uid)) => {
                    info.has_lyrics = info.has_lyrics || crate::lyrics::sidecar_path(path).is_some();
                    pending.push(Pending { path: path.to_path_buf(), size, mtime, uid, info });
                    prog.changed += 1;
                }
                (Err(e), _) => {
                    if report.errors.len() < MAX_ERRORS {
                        report.errors.push(format!("{key}: {e}"));
                    }
                }
                (_, Err(e)) => {
                    if report.errors.len() < MAX_ERRORS {
                        report.errors.push(format!("{key}: {e}"));
                    }
                }
            }
            if pending.len() >= BATCH {
                flush(lib, folder.id, &mut pending, report)?;
            }
        }
        if prog.seen.is_multiple_of(PROGRESS_EVERY) {
            progress(prog.clone());
        }
    }
    flush(lib, folder.id, &mut pending, report)?;

    // A cancelled walk has not seen everything: do not delete anything then.
    if !cancel.load(Ordering::Relaxed) {
        let gone: Vec<i64> = index.iter().filter(|(p, _)| !seen.contains(*p)).map(|(_, i)| i.id).collect();
        report.removed += gone.len() as u32;
        lib.delete_tracks(&gone)?;
    }
    prog.done = true;
    progress(prog);
    Ok(())
}

/// Scans every library folder.
pub fn scan_all(lib: &mut Library, cancel: &AtomicBool, progress: &mut dyn FnMut(ScanProgress)) -> Result<ScanReport> {
    let mut report = ScanReport::default();
    for f in lib.folders()? {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        scan_folder(lib, &f, cancel, progress, &mut report)?;
    }
    Ok(report)
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use crate::model::TrackQuery;

    /// Minimal valid PCM WAV (silence) so lofty can read real properties.
    pub(crate) fn wav(ms: u32) -> Vec<u8> {
        let rate = 8000u32;
        let samples = rate * ms / 1000;
        let data_len = samples * 2;
        let mut v = Vec::new();
        v.extend_from_slice(b"RIFF");
        v.extend_from_slice(&(36 + data_len).to_le_bytes());
        v.extend_from_slice(b"WAVEfmt ");
        v.extend_from_slice(&16u32.to_le_bytes());
        v.extend_from_slice(&1u16.to_le_bytes()); // PCM
        v.extend_from_slice(&1u16.to_le_bytes()); // mono
        v.extend_from_slice(&rate.to_le_bytes());
        v.extend_from_slice(&(rate * 2).to_le_bytes());
        v.extend_from_slice(&2u16.to_le_bytes());
        v.extend_from_slice(&16u16.to_le_bytes());
        v.extend_from_slice(b"data");
        v.extend_from_slice(&data_len.to_le_bytes());
        v.resize(v.len() + data_len as usize, 0);
        v
    }

    #[test]
    fn scan_add_change_remove_and_unreachable() {
        let d = tempfile::tempdir().unwrap();
        let root = d.path().join("Music");
        std::fs::create_dir_all(root.join("Album")).unwrap();
        std::fs::create_dir_all(root.join(".hidden")).unwrap();
        std::fs::write(root.join("Album/one.wav"), wav(1500)).unwrap();
        std::fs::write(root.join("Album/two.wav"), wav(500)).unwrap();
        std::fs::write(root.join(".hidden/skip.wav"), wav(500)).unwrap();
        std::fs::write(root.join("notes.txt"), b"x").unwrap();
        std::fs::write(root.join("broken.mp3"), b"not audio").unwrap();

        let mut lib = Library::open_in_memory().unwrap();
        let folder = lib.add_folder(&root.to_string_lossy()).unwrap();
        let cancel = AtomicBool::new(false);
        let mut events = 0;
        let r = scan_all(&mut lib, &cancel, &mut |_| events += 1).unwrap();
        assert_eq!(r.added, 2, "{r:?}");
        assert_eq!(r.errors.len(), 1, "broken.mp3 reported: {r:?}");
        assert!(events >= 1);
        let page = lib.query(&TrackQuery { sort: crate::model::SortKey::Title, ..Default::default() }).unwrap();
        assert_eq!(page.items[0].title, "one");
        assert!((1400..=1600).contains(&page.items[0].duration_ms), "{}", page.items[0].duration_ms);
        assert_eq!(page.items[0].codec, "wav");

        // Second scan: nothing changed, nothing re-read.
        let r = scan_all(&mut lib, &cancel, &mut |_| {}).unwrap();
        assert_eq!((r.added, r.updated, r.removed), (0, 0, 0));

        // Change one (size differs), delete the other.
        std::fs::write(root.join("Album/one.wav"), wav(2500)).unwrap();
        std::fs::remove_file(root.join("Album/two.wav")).unwrap();
        let r = scan_all(&mut lib, &cancel, &mut |_| {}).unwrap();
        assert_eq!((r.added, r.updated, r.removed), (0, 1, 1));

        // Unreachable folder keeps its index.
        std::fs::rename(&root, d.path().join("gone")).unwrap();
        let r = scan_all(&mut lib, &cancel, &mut |_| {}).unwrap();
        assert_eq!(r.removed, 0);
        assert_eq!(lib.track_count().unwrap(), 1);
        assert_eq!(lib.folders().unwrap()[0].id, folder.id);
    }
}
