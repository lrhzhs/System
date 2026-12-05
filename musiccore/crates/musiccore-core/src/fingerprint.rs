//! Chromaprint audio fingerprints (for AcoustID), computed in pure Rust.
//!
//! The first two minutes are decoded with symphonia and fed to `rusty-chromaprint`
//! (same algorithm and default preset as `fpcalc`). Runs only when the user asks to
//! identify a song.

use std::fs::File;
use std::path::Path;

use rusty_chromaprint::{Configuration, FingerprintCompressor, Fingerprinter};
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

use crate::{Error, Result};

/// Same length `fpcalc` uses by default.
pub const MAX_SECONDS: u32 = 120;

#[derive(Debug, Clone)]
pub struct Fingerprint {
    /// Compressed, base64 (URL alphabet): the form AcoustID expects.
    pub encoded: String,
    pub raw: Vec<u32>,
    /// Length of the whole song in seconds.
    pub duration_s: u32,
}

fn sym(e: SymError) -> Error {
    Error::Other(format!("decode: {e}"))
}

/// Fingerprints a file. `known_duration_ms` (from the tags) is used when the
/// container does not say how long the song is.
pub fn fingerprint_file(path: &Path, known_duration_ms: u64) -> Result<Fingerprint> {
    let file = File::open(path)?;
    let mss = MediaSourceStream::new(Box::new(file), Default::default());
    let mut hint = Hint::new();
    if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
        hint.with_extension(ext);
    }
    let probed = symphonia::default::get_probe().format(&hint, mss, &FormatOptions::default(), &MetadataOptions::default()).map_err(sym)?;
    let mut format = probed.format;
    let track =
        format.tracks().iter().find(|t| t.codec_params.codec != CODEC_TYPE_NULL).ok_or_else(|| Error::Other("no audio track".into()))?;
    let track_id = track.id;
    let params = track.codec_params.clone();
    let rate = params.sample_rate.ok_or_else(|| Error::Other("unknown sample rate".into()))?;
    let channels = params.channels.map(|c| c.count() as u32).unwrap_or(2);
    let container_s = params.n_frames.map(|n| (n / rate as u64) as u32);

    let mut decoder = symphonia::default::get_codecs().make(&params, &DecoderOptions::default()).map_err(sym)?;
    let config = Configuration::preset_test2();
    let mut fp = Fingerprinter::new(&config);
    fp.start(rate, channels).map_err(|e| Error::Other(format!("fingerprint: {e:?}")))?;

    let limit = MAX_SECONDS as u64 * rate as u64 * channels as u64;
    let mut fed: u64 = 0;
    let mut decoded_frames: u64 = 0;
    let mut buf: Option<SampleBuffer<i16>> = None;
    while fed < limit {
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(SymError::ResetRequired) => break,
            Err(e) => return Err(sym(e)),
        };
        if packet.track_id() != track_id {
            continue;
        }
        let audio = match decoder.decode(&packet) {
            Ok(a) => a,
            Err(SymError::DecodeError(_)) => continue, // skip a damaged frame, like players do
            Err(e) => return Err(sym(e)),
        };
        let spec = *audio.spec();
        let b = buf.get_or_insert_with(|| SampleBuffer::new(audio.capacity() as u64, spec));
        if b.capacity() < audio.capacity() * spec.channels.count() {
            *b = SampleBuffer::new(audio.capacity() as u64, spec);
        }
        b.copy_interleaved_ref(audio);
        decoded_frames += (b.samples().len() / channels.max(1) as usize) as u64;
        let take = (limit - fed).min(b.samples().len() as u64) as usize;
        fp.consume(&b.samples()[..take]);
        fed += take as u64;
    }
    fp.finish();
    let raw = fp.fingerprint().to_vec();
    if raw.is_empty() {
        return Err(Error::Other("song too short to identify".into()));
    }
    let duration_s = container_s
        .filter(|s| *s > 0)
        .or_else(|| (known_duration_ms > 0).then_some((known_duration_ms / 1000) as u32))
        .unwrap_or((decoded_frames / rate as u64) as u32);
    let encoded = encode(&FingerprintCompressor::from(&config).compress(&raw));
    Ok(Fingerprint { encoded, raw, duration_s })
}

/// Base64 with the URL-safe alphabet and no padding, as Chromaprint writes it.
pub fn encode(bytes: &[u8]) -> String {
    const A: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for c in bytes.chunks(3) {
        let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
        for i in 0..=c.len() {
            out.push(A[(n >> (18 - 6 * i) & 63) as usize] as char);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base64_url_no_padding() {
        assert_eq!(encode(b""), "");
        assert_eq!(encode(b"f"), "Zg");
        assert_eq!(encode(b"fo"), "Zm8");
        assert_eq!(encode(b"foo"), "Zm9v");
        assert_eq!(encode(&[0xfb, 0xff]), "-_8");
    }

    #[test]
    fn too_short_or_not_audio() {
        let d = tempfile::tempdir().unwrap();
        let p = d.path().join("x.wav");
        std::fs::write(&p, crate::scan::tests::wav(200)).unwrap();
        assert!(fingerprint_file(&p, 0).is_err());
        let p = d.path().join("y.mp3");
        std::fs::write(&p, b"not audio at all").unwrap();
        assert!(fingerprint_file(&p, 0).is_err());
    }

    /// Checks against the reference tool when it is installed (`fpcalc`, `ffmpeg`):
    /// the compressed form must match byte for byte, the raw fingerprint nearly so.
    #[test]
    fn matches_fpcalc_when_available() {
        let have = |c: &str| std::process::Command::new(c).arg("-version").output().is_ok();
        if !have("fpcalc") || !have("ffmpeg") {
            eprintln!("fpcalc/ffmpeg not installed: skipped");
            return;
        }
        let d = tempfile::tempdir().unwrap();
        let p = d.path().join("chords.flac");
        // 40 s of changing chords with some noise: enough structure for a real fingerprint.
        let expr = "0.3*sin(2*PI*(220+110*floor(t/2))*t)+0.2*sin(2*PI*(330+55*floor(t/3))*t)+0.1*sin(2*PI*(550+40*floor(t/5))*t)";
        let ok = std::process::Command::new("ffmpeg")
            .args(["-loglevel", "error", "-f", "lavfi", "-i", &format!("aevalsrc={expr}:s=44100:d=40"), "-ac", "2"])
            .arg(&p)
            .status()
            .unwrap()
            .success();
        assert!(ok);
        let out = |args: &[&str]| {
            let o = std::process::Command::new("fpcalc").args(args).arg(&p).output().unwrap();
            String::from_utf8(o.stdout).unwrap()
        };
        let field = |s: &str, k: &str| s.lines().find_map(|l| l.strip_prefix(k)).unwrap().to_string();
        let reference_raw: Vec<u32> = field(&out(&["-raw"]), "FINGERPRINT=").split(',').map(|v| v.parse::<i64>().unwrap() as u32).collect();
        let reference_enc = field(&out(&[]), "FINGERPRINT=");

        // 1. Our encoding of the reference fingerprint is exactly fpcalc's.
        let config = Configuration::preset_test2();
        assert_eq!(encode(&FingerprintCompressor::from(&config).compress(&reference_raw)), reference_enc);

        // 2. Our own fingerprint of the file is (nearly) the same.
        let fp = fingerprint_file(&p, 0).unwrap();
        assert_eq!(fp.duration_s, 40);
        let n = fp.raw.len().min(reference_raw.len());
        assert!(n > 100, "fingerprint too short: {n}");
        let diff_bits: u32 = fp.raw.iter().zip(&reference_raw).map(|(a, b)| (a ^ b).count_ones()).sum();
        let ratio = diff_bits as f64 / (n as f64 * 32.0);
        eprintln!("ours {} items, fpcalc {} items, differing bits {:.2}%", fp.raw.len(), reference_raw.len(), ratio * 100.0);
        assert!(ratio < 0.05, "fingerprints differ in {:.1}% of bits", ratio * 100.0);
    }
}
