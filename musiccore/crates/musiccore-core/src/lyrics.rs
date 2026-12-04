//! Lyrics: LRC / SRT parsing, local sources and the choice between sources.
//!
//! Sources, in the order they are looked at:
//! 1. lyrics the user imported (always win: the user chose them),
//! 2. embedded in the file's tags,
//! 3. a `.lrc` file next to the song,
//! 4. LRCLIB (online, cached in the database),
//! 5. a faster-whisper transcription (optional, desktop, user-triggered).
//!
//! Synced lyrics are preferred: if the file only has plain text but LRCLIB has
//! timed lines, the timed lines are shown. The user can switch to any other
//! source that exists.

use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum LyricsSource {
    Imported,
    Embedded,
    Sidecar,
    Lrclib,
    Transcribed,
}

impl LyricsSource {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Imported => "imported",
            Self::Embedded => "embedded",
            Self::Sidecar => "sidecar",
            Self::Lrclib => "lrclib",
            Self::Transcribed => "transcribed",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        Some(match s {
            "imported" => Self::Imported,
            "embedded" => Self::Embedded,
            "sidecar" => Self::Sidecar,
            "lrclib" => Self::Lrclib,
            "transcribed" => Self::Transcribed,
            _ => return None,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LyricLine {
    /// Start time; `None` for plain (unsynced) lyrics.
    pub time_ms: Option<u64>,
    pub text: String,
}

/// Parsed lyrics text.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Parsed {
    pub synced: bool,
    pub lines: Vec<LyricLine>,
}

impl Parsed {
    pub fn is_empty(&self) -> bool {
        self.lines.iter().all(|l| l.text.trim().is_empty())
    }
}

/// What the UI gets.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Lyrics {
    pub track_id: i64,
    pub source: LyricsSource,
    pub synced: bool,
    pub lines: Vec<LyricLine>,
    /// LRCLIB says the song has no vocals.
    pub instrumental: bool,
    /// User timing correction in ms; positive = lines appear later.
    pub offset_ms: i64,
    /// Every source that has lyrics for this song (to switch between them).
    pub available: Vec<LyricsSource>,
}

// ------------------------------------------------------------------- text

/// Decodes a lyrics file: UTF-8 (with or without BOM), UTF-16 with BOM, else Windows-1252.
pub fn decode_text(bytes: &[u8]) -> String {
    if let Some(rest) = bytes.strip_prefix(&[0xEF, 0xBB, 0xBF]) {
        return String::from_utf8_lossy(rest).into_owned();
    }
    let utf16 = |rest: &[u8], le: bool| {
        let units: Vec<u16> =
            rest.chunks_exact(2).map(|c| if le { u16::from_le_bytes([c[0], c[1]]) } else { u16::from_be_bytes([c[0], c[1]]) }).collect();
        String::from_utf16_lossy(&units)
    };
    if let Some(rest) = bytes.strip_prefix(&[0xFF, 0xFE]) {
        return utf16(rest, true);
    }
    if let Some(rest) = bytes.strip_prefix(&[0xFE, 0xFF]) {
        return utf16(rest, false);
    }
    match std::str::from_utf8(bytes) {
        Ok(s) => s.to_string(),
        Err(_) => bytes.iter().map(|&b| cp1252(b)).collect(),
    }
}

fn cp1252(b: u8) -> char {
    const HIGH: [char; 32] = [
        '€', '\u{81}', '‚', 'ƒ', '„', '…', '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', '\u{8d}', 'Ž', '\u{8f}', '\u{90}', '‘', '’', '“', '”', '•',
        '–', '—', '˜', '™', 'š', '›', 'œ', '\u{9d}', 'ž', 'Ÿ',
    ];
    match b {
        0x80..=0x9F => HIGH[(b - 0x80) as usize],
        _ => b as char,
    }
}

// -------------------------------------------------------------------- LRC

/// `mm:ss`, `mm:ss.x`, `mm:ss.xx`, `mm:ss.xxx`, `mm:ss:xx`, `h:mm:ss.xx` → ms.
fn parse_time(s: &str) -> Option<u64> {
    let s = s.trim();
    let (main, frac) = match s.rfind(['.', ',']) {
        Some(i) => (&s[..i], Some(&s[i + 1..])),
        None => (s, None),
    };
    let parts: Vec<&str> = main.split(':').collect();
    if !(2..=3).contains(&parts.len()) || parts.iter().any(|p| p.is_empty() || !p.bytes().all(|b| b.is_ascii_digit())) {
        return None;
    }
    let nums: Vec<u64> = parts.iter().map(|p| p.parse().ok()).collect::<Option<_>>()?;
    // "mm:ss:xx" (hundredths after a colon) is a common variant of "mm:ss.xx".
    let (h, m, sec, frac) = match (nums.len(), frac) {
        (2, f) => (0, nums[0], nums[1], f),
        (3, None) if nums[2] < 100 && parts[2].len() == 2 && nums[1] < 60 => (0, nums[0], nums[1], Some(parts[2])),
        (3, f) => (nums[0], nums[1], nums[2], f),
        _ => return None,
    };
    if sec >= 60 {
        return None;
    }
    let frac_ms = match frac {
        None => 0,
        Some(f) if f.is_empty() || !f.bytes().all(|b| b.is_ascii_digit()) => return None,
        Some(f) => {
            let digits: String = f.chars().take(3).collect();
            let v: u64 = digits.parse().ok()?;
            match digits.len() {
                1 => v * 100,
                2 => v * 10,
                _ => v,
            }
        }
    };
    Some(((h * 60 + m) * 60 + sec) * 1000 + frac_ms)
}

/// Removes word timings of "enhanced LRC" (`<00:12.34>word`).
fn strip_word_times(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(i) = rest.find('<') {
        out.push_str(&rest[..i]);
        match rest[i + 1..].find('>') {
            Some(j) if parse_time(&rest[i + 1..i + 1 + j]).is_some() => rest = &rest[i + 2 + j..],
            _ => {
                out.push('<');
                rest = &rest[i + 1..];
            }
        }
    }
    out.push_str(rest);
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Parses LRC (timed) or plain text. Plain text keeps empty lines as verse breaks.
pub fn parse(text: &str) -> Parsed {
    let text = text.trim_start_matches('\u{feff}');
    let mut timed: Vec<(u64, usize, String)> = Vec::new();
    let mut plain: Vec<String> = Vec::new();
    let mut offset: i64 = 0;
    for (n, raw) in text.lines().enumerate() {
        let mut rest = raw.trim();
        let mut times = Vec::new();
        let mut meta = false;
        while let Some(inner) = rest.strip_prefix('[') {
            let Some(end) = inner.find(']') else { break };
            let tag = &inner[..end];
            if let Some(t) = parse_time(tag) {
                times.push(t);
            } else if let Some((key, val)) = tag.split_once(':') {
                let key = key.trim().to_ascii_lowercase();
                if key.chars().all(|c| c.is_ascii_alphabetic()) && !key.is_empty() {
                    meta = true;
                    if key == "offset" {
                        offset = val.trim().trim_start_matches('+').parse().unwrap_or(0);
                    }
                } else {
                    break;
                }
            } else {
                break;
            }
            rest = inner[end + 1..].trim_start();
        }
        if !times.is_empty() {
            let line = strip_word_times(rest);
            for t in times {
                timed.push((t, n, line.clone()));
            }
        } else if !meta {
            plain.push(raw.trim().to_string());
        }
    }
    if !timed.is_empty() {
        // [offset:+500] means "show 500 ms earlier".
        timed.sort_by_key(|(t, n, _)| (*t, *n));
        let lines =
            timed.into_iter().map(|(t, _, text)| LyricLine { time_ms: Some((t as i64 - offset).max(0) as u64), text }).collect::<Vec<_>>();
        return Parsed { synced: true, lines: trim_lines(lines) };
    }
    let mut lines: Vec<LyricLine> = Vec::new();
    for l in plain {
        let blank = l.is_empty();
        if blank && lines.last().is_none_or(|p: &LyricLine| p.text.is_empty()) {
            continue; // no leading or double blank lines
        }
        lines.push(LyricLine { time_ms: None, text: l });
    }
    Parsed { synced: false, lines: trim_lines(lines) }
}

fn trim_lines(mut lines: Vec<LyricLine>) -> Vec<LyricLine> {
    while lines.last().is_some_and(|l| l.text.trim().is_empty() && l.time_ms.is_none()) {
        lines.pop();
    }
    lines
}

fn fmt_time(ms: u64) -> String {
    format!("{:02}:{:02}.{:02}", ms / 60_000, ms / 1000 % 60, ms % 1000 / 10)
}

/// Writes lines back as LRC (timed) or plain text.
pub fn to_text(p: &Parsed) -> String {
    let mut out = String::new();
    for l in &p.lines {
        match l.time_ms {
            Some(t) if p.synced => out.push_str(&format!("[{}]{}\n", fmt_time(t), l.text)),
            _ => {
                out.push_str(&l.text);
                out.push('\n');
            }
        }
    }
    out
}

// -------------------------------------------------------------------- SRT

/// SRT / WebVTT subtitles (what speech recognition writes) → timed lines.
pub fn parse_srt(text: &str) -> Parsed {
    let mut lines = Vec::new();
    let text = text.replace("\r\n", "\n");
    for block in text.split("\n\n") {
        let mut start = None;
        let mut words = Vec::new();
        for l in block.lines() {
            let l = l.trim();
            if let Some((a, _)) = l.split_once("-->") {
                start = parse_time(a.trim());
            } else if start.is_some() && !l.is_empty() {
                words.push(l.to_string());
            }
        }
        if let (Some(t), false) = (start, words.is_empty()) {
            lines.push(LyricLine { time_ms: Some(t), text: words.join(" ") });
        }
    }
    lines.sort_by_key(|l| l.time_ms);
    Parsed { synced: !lines.is_empty(), lines }
}

// ---------------------------------------------------------- local sources

/// `song.lrc` next to `song.mp3` (extension in any case).
pub fn sidecar_path(audio: &Path) -> Option<PathBuf> {
    let stem = audio.file_stem()?;
    let dir = audio.parent()?;
    for ext in ["lrc", "LRC", "Lrc"] {
        let p = dir.join(stem).with_extension(ext);
        if p.is_file() {
            return Some(p);
        }
    }
    // Case-insensitive file systems are covered above; this finds "Song.LrC" on others.
    std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .map(|e| e.path())
        .find(|p| p.file_stem() == Some(stem) && p.extension().and_then(|e| e.to_str()).is_some_and(|e| e.eq_ignore_ascii_case("lrc")))
}

pub fn read_sidecar(audio: &Path) -> Option<Parsed> {
    let p = sidecar_path(audio)?;
    let bytes = std::fs::read(p).ok()?;
    Some(parse(&decode_text(&bytes))).filter(|p| !p.is_empty())
}

pub fn read_embedded(audio: &Path) -> Option<Parsed> {
    crate::tags::read_embedded_lyrics(audio).map(|t| parse(&t)).filter(|p| !p.is_empty())
}

// ------------------------------------------------------------------ choice

/// All lyrics found for one song, by source.
#[derive(Debug, Clone, Default)]
pub struct Found {
    pub items: Vec<(LyricsSource, Parsed)>,
    pub instrumental: bool,
}

impl Found {
    pub fn add(&mut self, source: LyricsSource, p: Option<Parsed>) {
        if let Some(p) = p.filter(|p| !p.is_empty()) {
            self.items.push((source, p));
        }
    }

    fn get(&self, s: LyricsSource) -> Option<&Parsed> {
        self.items.iter().find(|(x, _)| *x == s).map(|(_, p)| p)
    }

    /// Picks what to show: `prefer` if it exists, else imported, then synced lyrics
    /// (embedded, .lrc, LRCLIB, transcription), then plain lyrics in the same order.
    pub fn choose(&self, prefer: Option<LyricsSource>) -> Option<(LyricsSource, &Parsed)> {
        use LyricsSource::*;
        if let Some(p) = prefer.and_then(|s| self.get(s).map(|p| (s, p))) {
            return Some(p);
        }
        if let Some(p) = self.get(Imported) {
            return Some((Imported, p));
        }
        let order = [Embedded, Sidecar, Lrclib, Transcribed];
        order
            .iter()
            .find_map(|s| self.get(*s).filter(|p| p.synced).map(|p| (*s, p)))
            .or_else(|| order.iter().find_map(|s| self.get(*s).map(|p| (*s, p))))
    }

    pub fn into_lyrics(self, track_id: i64, offset_ms: i64, prefer: Option<LyricsSource>) -> Option<Lyrics> {
        let available = self.items.iter().map(|(s, _)| *s).collect();
        let (source, p) = self.choose(prefer)?;
        Some(Lyrics { track_id, source, synced: p.synced, lines: p.lines.clone(), instrumental: self.instrumental, offset_ms, available })
    }

    /// Only "the song is instrumental" is known.
    pub fn instrumental_only(track_id: i64) -> Lyrics {
        Lyrics { track_id, source: LyricsSource::Lrclib, synced: false, lines: vec![], instrumental: true, offset_ms: 0, available: vec![] }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn times(p: &Parsed) -> Vec<Option<u64>> {
        p.lines.iter().map(|l| l.time_ms).collect()
    }

    #[test]
    fn time_formats() {
        assert_eq!(parse_time("01:02"), Some(62_000));
        assert_eq!(parse_time("01:02.5"), Some(62_500));
        assert_eq!(parse_time("01:02.34"), Some(62_340));
        assert_eq!(parse_time("01:02.345"), Some(62_345));
        assert_eq!(parse_time("01:02:34"), Some(62_340));
        assert_eq!(parse_time("1:01:02.00"), Some(3_662_000));
        assert_eq!(parse_time("00:00:01,500"), Some(1_500)); // SRT
        assert_eq!(parse_time("ar:Someone"), None);
        assert_eq!(parse_time("01:75"), None);
        assert_eq!(parse_time("1:2.x"), None);
    }

    #[test]
    fn lrc_with_meta_offset_repeats_and_word_times() {
        let lrc = "\u{feff}[ar:Band]\n[ti:Song]\n[offset:+500]\n\n[00:12.00][00:40.00]Chorus line\n[00:05.50]<00:05.50>First <00:06.00>line\n[00:20.00]\nCredits without time\n";
        let p = parse(lrc);
        assert!(p.synced);
        assert_eq!(times(&p), vec![Some(5_000), Some(11_500), Some(19_500), Some(39_500)]);
        assert_eq!(p.lines[0].text, "First line");
        assert_eq!(p.lines[1].text, "Chorus line");
        assert_eq!(p.lines[2].text, "", "empty timed line = instrumental gap, kept");
        assert_eq!(p.lines[3].text, "Chorus line");
    }

    #[test]
    fn plain_text_keeps_verses() {
        let p = parse("\n\nLine one\nLine two\n\n\n\nVerse two\n\n");
        assert!(!p.synced);
        let t: Vec<&str> = p.lines.iter().map(|l| l.text.as_str()).collect();
        assert_eq!(t, vec!["Line one", "Line two", "", "Verse two"]);
    }

    #[test]
    fn brackets_in_plain_text_are_text() {
        let p = parse("[Chorus]\nla la la");
        assert!(!p.synced);
        assert_eq!(p.lines[0].text, "[Chorus]");
    }

    #[test]
    fn round_trip() {
        let p = parse("[00:01.00]a\n[01:02.30]b");
        assert_eq!(to_text(&p), "[00:01.00]a\n[01:02.30]b\n");
        assert_eq!(parse(&to_text(&p)), p);
    }

    #[test]
    fn srt() {
        let s = "1\r\n00:00:01,000 --> 00:00:03,000\r\nHello there\r\n\r\n2\r\n00:00:04,250 --> 00:00:06,000\r\nsecond\r\nline\r\n";
        let p = parse_srt(s);
        assert!(p.synced);
        assert_eq!(times(&p), vec![Some(1_000), Some(4_250)]);
        assert_eq!(p.lines[1].text, "second line");
    }

    #[test]
    fn decoding() {
        assert_eq!(decode_text(b"\xEF\xBB\xBFgr\xC3\xBC\xC3\x9F"), "grüß");
        assert_eq!(decode_text(b"gr\xFC\xDF \x93x\x94"), "grüß “x”");
        assert_eq!(decode_text(&[0xFF, 0xFE, b'h', 0, b'i', 0]), "hi");
    }

    #[test]
    fn sidecar_any_case() {
        let d = tempfile::tempdir().unwrap();
        let song = d.path().join("Song.mp3");
        std::fs::write(&song, b"").unwrap();
        assert!(read_sidecar(&song).is_none());
        std::fs::write(d.path().join("Song.LrC"), "[00:01.00]hi").unwrap();
        let p = read_sidecar(&song).unwrap();
        assert!(p.synced);
        assert_eq!(p.lines[0].text, "hi");
    }

    #[test]
    fn choice_prefers_imported_then_synced() {
        use LyricsSource::*;
        let plain = parse("plain");
        let synced = parse("[00:01.00]timed");
        let mut f = Found::default();
        f.add(Embedded, Some(plain.clone()));
        f.add(Lrclib, Some(synced.clone()));
        f.add(Sidecar, Some(Parsed::default())); // empty → ignored
        assert_eq!(f.choose(None).unwrap().0, Lrclib);
        assert_eq!(f.choose(Some(Embedded)).unwrap().0, Embedded);
        assert_eq!(f.choose(Some(Transcribed)).unwrap().0, Lrclib, "missing preference falls back");
        f.add(Imported, Some(plain));
        assert_eq!(f.choose(None).unwrap().0, Imported);
        let l = f.into_lyrics(7, 250, None).unwrap();
        assert_eq!(l.available, vec![Embedded, Lrclib, Imported]);
        assert_eq!(l.offset_ms, 250);
    }
}
