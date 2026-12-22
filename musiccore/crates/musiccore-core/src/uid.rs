//! Stable track identity.
//!
//! Paths differ between PC and phone, so playlists, favorites and play counts refer to a
//! content id: xxh3-128 over the file size plus the first and last 64 KiB. Identical copies
//! on two devices get the same uid; reading 128 KiB per new file keeps scans cheap.
//! Re-tagging a file changes its bytes and therefore its uid; sync falls back to matching
//! by artist/title/duration for that case (phase 5).

use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;

use xxhash_rust::xxh3::Xxh3;

const CHUNK: u64 = 64 * 1024;

pub fn track_uid(path: &Path) -> std::io::Result<String> {
    let mut f = File::open(path)?;
    let size = f.metadata()?.len();
    let mut h = Xxh3::new();
    h.update(&size.to_le_bytes());
    let mut buf = vec![0u8; CHUNK as usize];
    let n = read_full(&mut f, &mut buf)?;
    h.update(&buf[..n]);
    if size > 2 * CHUNK {
        f.seek(SeekFrom::Start(size - CHUNK))?;
        let n = read_full(&mut f, &mut buf)?;
        h.update(&buf[..n]);
    }
    Ok(format!("{:032x}", h.digest128()))
}

fn read_full(f: &mut File, buf: &mut [u8]) -> std::io::Result<usize> {
    let mut n = 0;
    while n < buf.len() {
        match f.read(&mut buf[n..])? {
            0 => break,
            k => n += k,
        }
    }
    Ok(n)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn same_bytes_same_uid_different_bytes_differ() {
        let d = tempfile::tempdir().unwrap();
        let a = d.path().join("a.mp3");
        let b = d.path().join("sub_b.mp3");
        let c = d.path().join("c.mp3");
        let data: Vec<u8> = (0..300_000u32).map(|i| (i % 251) as u8).collect();
        std::fs::write(&a, &data).unwrap();
        std::fs::write(&b, &data).unwrap();
        let mut other = data.clone();
        other[299_000] ^= 1; // differs only in the tail chunk
        std::fs::write(&c, &other).unwrap();
        let ua = track_uid(&a).unwrap();
        assert_eq!(ua.len(), 32);
        assert_eq!(ua, track_uid(&b).unwrap());
        assert_ne!(ua, track_uid(&c).unwrap());
    }
}
