//! Optional speech-to-text lyrics with faster-whisper (desktop only).
//!
//! MusicCore does not ship faster-whisper or its models. The user installs a
//! command-line front end themselves (default: `whisper-ctranslate2`, which uses
//! faster-whisper), switches the option on, and starts it per song. It runs as a
//! separate low-priority process and can be cancelled; nothing runs in the background.

use std::path::Path;
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use musiccore_core::lyrics::{self, Parsed};

use crate::lyrics::LyricsSettings;
use crate::{Error, Result};

pub fn run(s: &LyricsSettings, audio: &Path, cancel: &AtomicBool) -> Result<Parsed> {
    // Unique per run: pid + time alone can repeat within one millisecond.
    static RUNS: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let n = RUNS.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    let dir = std::env::temp_dir().join(format!("musiccore-whisper-{}-{}-{n}", std::process::id(), musiccore_core::now_ms()));
    std::fs::create_dir_all(&dir).map_err(musiccore_core::Error::from)?;
    let result = run_in(s, audio, cancel, &dir);
    let _ = std::fs::remove_dir_all(&dir);
    result
}

fn run_in(s: &LyricsSettings, audio: &Path, cancel: &AtomicBool, dir: &Path) -> Result<Parsed> {
    let cmd = s.whisper_command.trim();
    if cmd.is_empty() {
        return Err(Error::Other("no transcription command set".into()));
    }
    let log = std::fs::File::create(dir.join("log.txt")).map_err(musiccore_core::Error::from)?;
    let mut c = Command::new(cmd);
    c.arg(audio)
        .args(["--model", if s.whisper_model.trim().is_empty() { "small" } else { s.whisper_model.trim() }])
        .args(["--output_format", "srt", "--output_dir"])
        .arg(dir)
        .args(["--vad_filter", "True", "--verbose", "False"])
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(log);
    if !s.whisper_language.trim().is_empty() {
        c.args(["--language", s.whisper_language.trim()]);
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        // No console window; below-normal priority so the music keeps playing smoothly.
        c.creation_flags(0x0800_0000 | 0x0000_4000);
    }
    let mut child = c.spawn().map_err(|e| Error::Other(format!("could not start \"{cmd}\": {e}")))?;
    let status = loop {
        if cancel.load(Ordering::Relaxed) {
            let _ = child.kill();
            let _ = child.wait();
            return Err(Error::Other("cancelled".into()));
        }
        match child.try_wait() {
            Ok(Some(st)) => break st,
            Ok(None) => std::thread::sleep(Duration::from_millis(200)),
            Err(e) => return Err(Error::Other(e.to_string())),
        }
    };
    if !status.success() {
        let log = std::fs::read_to_string(dir.join("log.txt")).unwrap_or_default();
        let tail: Vec<&str> = log.lines().rev().take(3).collect();
        return Err(Error::Other(format!("transcription failed ({status}): {}", tail.into_iter().rev().collect::<Vec<_>>().join(" / "))));
    }
    let srt = std::fs::read_dir(dir)
        .map_err(musiccore_core::Error::from)?
        .flatten()
        .map(|e| e.path())
        .find(|p| p.extension().is_some_and(|e| e.eq_ignore_ascii_case("srt")))
        .ok_or_else(|| Error::Other("the transcription wrote no .srt file".into()))?;
    let text = std::fs::read(srt).map_err(musiccore_core::Error::from)?;
    let p = lyrics::parse_srt(&lyrics::decode_text(&text));
    if p.is_empty() {
        return Err(Error::Other("no words recognised".into()));
    }
    Ok(p)
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;
    use std::os::unix::fs::PermissionsExt;

    /// A stand-in for whisper-ctranslate2 that writes an .srt the way it does.
    fn fake_whisper(dir: &Path, body: &str) -> String {
        let p = dir.join("fake-whisper");
        std::fs::write(&p, format!("#!/bin/sh\n{body}\n")).unwrap();
        std::fs::set_permissions(&p, std::fs::Permissions::from_mode(0o755)).unwrap();
        p.to_string_lossy().into_owned()
    }

    fn settings(cmd: String) -> LyricsSettings {
        LyricsSettings { whisper_enabled: true, whisper_command: cmd, whisper_language: "de".into(), ..Default::default() }
    }

    #[test]
    fn runs_command_and_reads_srt() {
        let d = tempfile::tempdir().unwrap();
        // Arguments: <audio> --model small --output_format srt --output_dir <dir> ... --language de
        let cmd = fake_whisper(
            d.path(),
            r#"out=""; prev=""; for a in "$@"; do [ "$prev" = "--output_dir" ] && out="$a"; prev="$a"; done
case "$*" in *"--language de"*) ;; *) echo "no language" >&2; exit 3;; esac
printf '1\n00:00:01,000 --> 00:00:02,000\nHallo Welt\n\n2\n00:00:03,500 --> 00:00:04,000\nzweite Zeile\n' > "$out/song.srt""#,
        );
        let p = run(&settings(cmd), Path::new("/music/song.mp3"), &AtomicBool::new(false)).unwrap();
        assert!(p.synced);
        assert_eq!(p.lines[1].time_ms, Some(3_500));
        assert_eq!(p.lines[0].text, "Hallo Welt");
    }

    #[test]
    fn failure_cancel_and_missing_command() {
        let d = tempfile::tempdir().unwrap();
        let bad = fake_whisper(d.path(), "echo 'model not found' >&2; exit 2");
        let e = run(&settings(bad), Path::new("/x.mp3"), &AtomicBool::new(false)).unwrap_err();
        assert!(e.to_string().contains("model not found"), "{e}");

        let slow = fake_whisper(d.path(), "sleep 30");
        let cancel = AtomicBool::new(true);
        let t = std::time::Instant::now();
        assert!(run(&settings(slow), Path::new("/x.mp3"), &cancel).is_err());
        assert!(t.elapsed() < Duration::from_secs(5));

        let e = run(&settings("/nonexistent/whisper".into()), Path::new("/x.mp3"), &AtomicBool::new(false)).unwrap_err();
        assert!(e.to_string().contains("could not start"), "{e}");
    }
}
