//! Desktop engine (Windows; also builds on Linux/macOS): rodio + symphonia.
//!
//! One audio thread owns the output device and a rodio `Player`. Gapless playback: about
//! eight seconds before a track ends, the next file is opened and appended to the player,
//! which then flows from one source into the next without a gap. Each appended source is
//! wrapped in [`Tracked`], which applies the equalizer, counts samples for the position
//! and reports when it starts and finishes.

use std::fs::File;
use std::io::BufReader;
use std::sync::atomic::{AtomicU32, AtomicU64, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use musiccore_core::eq::{EqSettings, Equalizer};
use musiccore_core::queue::Repeat;
use rodio::source::SeekError;
use rodio::{ChannelCount, Decoder, DeviceSinkBuilder, Player, SampleRate, Source};

use super::{Engine, EngineEvent, EngineItem, EventSink};

const LOOKAHEAD_MS: u64 = 8_000;
const TICK: Duration = Duration::from_millis(250);

#[derive(Default)]
struct Shared {
    /// Interleaved samples of the current source played so far.
    samples: AtomicU64,
    rate: AtomicU32,
    channels: AtomicU32,
    /// Position to report before the current source has produced audio (paused restore).
    pending_ms: AtomicU64,
    eq_version: AtomicU64,
    eq: Mutex<EqSettings>,
}

impl Shared {
    fn position_ms(&self) -> u64 {
        let rate = self.rate.load(Ordering::Relaxed) as u64;
        let ch = self.channels.load(Ordering::Relaxed).max(1) as u64;
        if rate == 0 {
            return self.pending_ms.load(Ordering::Relaxed);
        }
        self.samples.load(Ordering::Relaxed) * 1000 / (rate * ch)
    }
}

enum AudioMsg {
    Started(u64),
    Finished(u64),
}

enum Cmd {
    SetList { items: Vec<EngineItem>, index: usize, start_ms: u64, play: bool, repeat: Repeat },
    UpdateList { items: Vec<EngineItem>, index: usize, repeat: Repeat },
    Jump { index: usize, play: bool },
    Play,
    Pause,
    Stop,
    Seek(u64),
    Volume(f32),
}

enum Msg {
    Cmd(Cmd),
    Audio(AudioMsg),
}

/// Source wrapper: equalizer, position counter, start/finish notifications.
struct Tracked<S: Source> {
    inner: S,
    token: u64,
    start_ms: u64,
    shared: Arc<Shared>,
    tx: Sender<Msg>,
    started: bool,
    finished: bool,
    eq: Equalizer,
    eq_version: u64,
    channels: usize,
    ch: usize,
    local: u64,
}

impl<S: Source> Tracked<S> {
    fn new(inner: S, token: u64, start_ms: u64, shared: Arc<Shared>, tx: Sender<Msg>) -> Self {
        let rate = inner.sample_rate().get();
        let channels = inner.channels().get();
        let (eq, eq_version) = {
            let s = shared.eq.lock().map(|g| g.clone()).unwrap_or_default();
            (Equalizer::new(rate, channels, &s), shared.eq_version.load(Ordering::Relaxed))
        };
        Self {
            inner,
            token,
            start_ms,
            shared,
            tx,
            started: false,
            finished: false,
            eq,
            eq_version,
            channels: channels as usize,
            ch: 0,
            local: 0,
        }
    }

    fn samples_for(&self, ms: u64) -> u64 {
        ms * self.inner.sample_rate().get() as u64 * self.channels as u64 / 1000
    }
}

impl<S: Source> Iterator for Tracked<S> {
    type Item = f32;

    #[inline]
    fn next(&mut self) -> Option<f32> {
        if !self.started {
            self.started = true;
            self.local = self.samples_for(self.start_ms);
            self.shared.rate.store(self.inner.sample_rate().get(), Ordering::Relaxed);
            self.shared.channels.store(self.channels as u32, Ordering::Relaxed);
            self.shared.samples.store(self.local, Ordering::Relaxed);
            let _ = self.tx.send(Msg::Audio(AudioMsg::Started(self.token)));
        }
        match self.inner.next() {
            Some(s) => {
                self.local += 1;
                if self.local & 1023 == 0 {
                    self.shared.samples.store(self.local, Ordering::Relaxed);
                    let v = self.shared.eq_version.load(Ordering::Relaxed);
                    if v != self.eq_version {
                        if let Ok(g) = self.shared.eq.try_lock() {
                            self.eq.update(&g);
                            self.eq_version = v;
                        }
                    }
                }
                let out = self.eq.process(self.ch, s);
                self.ch += 1;
                if self.ch >= self.channels {
                    self.ch = 0;
                }
                Some(out)
            }
            None => {
                if !self.finished {
                    self.finished = true;
                    let _ = self.tx.send(Msg::Audio(AudioMsg::Finished(self.token)));
                }
                None
            }
        }
    }
}

impl<S: Source> Source for Tracked<S> {
    fn current_span_len(&self) -> Option<usize> {
        self.inner.current_span_len()
    }
    fn channels(&self) -> ChannelCount {
        self.inner.channels()
    }
    fn sample_rate(&self) -> SampleRate {
        self.inner.sample_rate()
    }
    fn total_duration(&self) -> Option<Duration> {
        self.inner.total_duration()
    }
    fn try_seek(&mut self, pos: Duration) -> Result<(), SeekError> {
        self.inner.try_seek(pos)?;
        self.local = self.samples_for(pos.as_millis() as u64);
        self.ch = 0;
        self.shared.samples.store(self.local, Ordering::Relaxed);
        Ok(())
    }
}

/// State owned by the audio thread.
struct Worker {
    player: Player,
    shared: Arc<Shared>,
    tx: Sender<Msg>,
    events: EventSink,
    items: Vec<EngineItem>,
    index: usize,
    repeat: Repeat,
    playing: bool,
    next_token: u64,
    current_token: u64,
    current_total_ms: u64,
    /// (token, index, path) of the source appended after the current one.
    lookahead: Option<(u64, usize, String)>,
    /// Pre-loading was attempted for the current source (do not retry broken files every tick).
    preload_tried: bool,
}

impl Worker {
    fn next_of(&self, i: usize) -> Option<usize> {
        let n = self.items.len();
        if n == 0 {
            return None;
        }
        match self.repeat {
            Repeat::One => Some(i),
            _ if i + 1 < n => Some(i + 1),
            Repeat::All => Some(0),
            Repeat::Off => None,
        }
    }

    /// Appends the first playable entry after `from` (broken files are reported and skipped).
    /// Returns (token, index, path).
    fn append_following(&mut self, from: usize) -> Option<(u64, usize, String)> {
        let mut cur = from;
        for _ in 0..self.items.len() {
            let n = self.next_of(cur)?;
            if let Some(token) = self.append(n, 0) {
                return Some((token, n, self.items[n].path.clone()));
            }
            if self.repeat == Repeat::One {
                return None;
            }
            cur = n;
        }
        None
    }

    /// Opens and appends entry `i`; returns its token, or None (error already reported).
    fn append(&mut self, i: usize, start_ms: u64) -> Option<u64> {
        let item = self.items.get(i)?.clone();
        let opened = File::open(&item.path).map_err(|e| e.to_string()).and_then(|f| {
            let len = f.metadata().map(|m| m.len()).unwrap_or(0);
            let hint = std::path::Path::new(&item.path)
                .extension()
                .and_then(|e| e.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            Decoder::builder()
                .with_data(BufReader::new(f))
                .with_byte_len(len)
                .with_seekable(true)
                .with_gapless(true)
                .with_hint(&hint)
                .build()
                .map_err(|e| e.to_string())
        });
        match opened {
            Ok(mut dec) => {
                if start_ms > 0 {
                    let _ = dec.try_seek(Duration::from_millis(start_ms));
                }
                self.next_token += 1;
                let token = self.next_token;
                self.player.append(Tracked::new(dec, token, start_ms, self.shared.clone(), self.tx.clone()));
                Some(token)
            }
            Err(message) => {
                (self.events)(EngineEvent::Error { index: i, message });
                None
            }
        }
    }

    /// Drops everything queued in rodio and starts entry `index` at `start_ms`.
    fn restart(&mut self, index: usize, start_ms: u64, play: bool) {
        self.player.clear();
        self.lookahead = None;
        self.preload_tried = false;
        self.index = index;
        self.shared.rate.store(0, Ordering::Relaxed);
        self.shared.pending_ms.store(start_ms, Ordering::Relaxed);
        self.current_total_ms = self.items.get(index).map(|i| i.duration_ms).unwrap_or(0);
        match self.append(index, start_ms) {
            Some(token) => {
                self.current_token = token;
                self.playing = play;
                if play {
                    self.player.play();
                } else {
                    self.player.pause();
                }
            }
            None => self.playing = false,
        }
    }

    fn handle_cmd(&mut self, c: Cmd) {
        match c {
            Cmd::SetList { items, index, start_ms, play, repeat } => {
                self.items = items;
                self.repeat = repeat;
                if index < self.items.len() {
                    self.restart(index, start_ms, play);
                } else {
                    self.player.clear();
                    self.playing = false;
                }
            }
            Cmd::UpdateList { items, index, repeat } => {
                self.items = items;
                self.index = index;
                self.repeat = repeat;
                if self.lookahead.is_none() {
                    self.preload_tried = false;
                }
                if let Some((token, _, path)) = self.lookahead.clone() {
                    let expected = self.next_of(index);
                    let same = expected.and_then(|e| self.items.get(e)).is_some_and(|it| it.path == path);
                    if same {
                        self.lookahead = Some((token, expected.unwrap_or(0), path));
                    } else {
                        // The pre-loaded next song is no longer next: rebuild around the current one.
                        let pos = self.shared.position_ms();
                        let play = self.playing;
                        self.restart(index, pos, play);
                    }
                }
            }
            Cmd::Jump { index, play } => {
                if index < self.items.len() {
                    self.restart(index, 0, play);
                }
            }
            Cmd::Play => {
                if !self.player.empty() {
                    self.player.play();
                    self.playing = true;
                } else if self.index < self.items.len() {
                    self.restart(self.index, 0, true);
                }
            }
            Cmd::Pause => {
                self.player.pause();
                self.playing = false;
            }
            Cmd::Stop => {
                self.player.clear();
                self.lookahead = None;
                self.playing = false;
                self.shared.rate.store(0, Ordering::Relaxed);
                self.shared.pending_ms.store(0, Ordering::Relaxed);
            }
            Cmd::Seek(ms) => {
                if self.player.try_seek(Duration::from_millis(ms)).is_err() {
                    // Format cannot seek in place: reopen at the position.
                    let play = self.playing;
                    self.restart(self.index, ms, play);
                }
            }
            Cmd::Volume(v) => self.player.set_volume(v.clamp(0.0, 1.0)),
        }
    }

    fn handle_audio(&mut self, a: AudioMsg) {
        match a {
            AudioMsg::Started(token) => {
                if let Some((t, idx, _)) = &self.lookahead {
                    if *t == token {
                        self.index = *idx;
                        self.current_token = token;
                        self.current_total_ms = self.items.get(*idx).map(|i| i.duration_ms).unwrap_or(0);
                        self.lookahead = None;
                        self.preload_tried = false;
                        (self.events)(EngineEvent::Started { index: self.index });
                        return;
                    }
                }
                if token == self.current_token {
                    (self.events)(EngineEvent::Started { index: self.index });
                }
            }
            AudioMsg::Finished(token) => {
                if token != self.current_token || self.lookahead.is_some() {
                    return;
                }
                // Nothing pre-loaded (very short song, or the list changed at the last moment).
                self.player.clear();
                let following = if self.preload_tried { None } else { self.append_following(self.index) };
                match following {
                    Some((token, n, _)) => {
                        self.index = n;
                        self.current_token = token;
                        self.current_total_ms = self.items[n].duration_ms;
                        self.preload_tried = false;
                        self.shared.rate.store(0, Ordering::Relaxed);
                        self.player.play();
                        (self.events)(EngineEvent::Started { index: n });
                    }
                    None => {
                        self.playing = false;
                        self.shared.pending_ms.store(0, Ordering::Relaxed);
                        self.shared.rate.store(0, Ordering::Relaxed);
                        (self.events)(EngineEvent::Ended);
                    }
                }
            }
        }
    }

    fn tick(&mut self) {
        if !self.playing || self.preload_tried || self.player.empty() {
            return;
        }
        let pos = self.shared.position_ms();
        if self.current_total_ms == 0 || self.current_total_ms.saturating_sub(pos) <= LOOKAHEAD_MS {
            self.preload_tried = true;
            self.lookahead = self.append_following(self.index);
        }
    }

    fn run(mut self, rx: Receiver<Msg>) {
        loop {
            match rx.recv_timeout(TICK) {
                Ok(Msg::Cmd(c)) => self.handle_cmd(c),
                Ok(Msg::Audio(a)) => self.handle_audio(a),
                Err(RecvTimeoutError::Timeout) => {}
                Err(RecvTimeoutError::Disconnected) => break,
            }
            self.tick();
        }
    }
}

pub struct DesktopEngine {
    tx: Mutex<Sender<Msg>>,
    shared: Arc<Shared>,
}

impl DesktopEngine {
    /// Opens the default output device on a dedicated thread.
    pub fn start(events: EventSink) -> Result<Self, String> {
        let (tx, rx) = mpsc::channel::<Msg>();
        let shared = Arc::new(Shared::default());
        let (ready_tx, ready_rx) = mpsc::channel::<Result<(), String>>();
        let worker_tx = tx.clone();
        let worker_shared = shared.clone();
        std::thread::Builder::new()
            .name("musiccore-audio".into())
            .spawn(move || {
                let mut sink = match DeviceSinkBuilder::open_default_sink() {
                    Ok(s) => s,
                    Err(e) => {
                        let _ = ready_tx.send(Err(e.to_string()));
                        return;
                    }
                };
                sink.log_on_drop(false);
                let player = Player::connect_new(sink.mixer());
                let _ = ready_tx.send(Ok(()));
                Worker {
                    player,
                    shared: worker_shared,
                    tx: worker_tx,
                    events,
                    items: Vec::new(),
                    index: 0,
                    repeat: Repeat::Off,
                    playing: false,
                    next_token: 0,
                    current_token: 0,
                    current_total_ms: 0,
                    lookahead: None,
                    preload_tried: false,
                }
                .run(rx);
                drop(sink);
            })
            .map_err(|e| e.to_string())?;
        ready_rx.recv().map_err(|e| e.to_string())??;
        Ok(Self { tx: Mutex::new(tx), shared })
    }

    fn send(&self, c: Cmd) {
        if let Ok(tx) = self.tx.lock() {
            let _ = tx.send(Msg::Cmd(c));
        }
    }
}

impl Engine for DesktopEngine {
    fn set_list(&self, items: Vec<EngineItem>, index: usize, start_ms: u64, play: bool, repeat: Repeat) {
        self.send(Cmd::SetList { items, index, start_ms, play, repeat });
    }
    fn update_list(&self, items: Vec<EngineItem>, index: usize, repeat: Repeat) {
        self.send(Cmd::UpdateList { items, index, repeat });
    }
    fn jump(&self, index: usize, play: bool) {
        self.send(Cmd::Jump { index, play });
    }
    fn play(&self) {
        self.send(Cmd::Play);
    }
    fn pause(&self) {
        self.send(Cmd::Pause);
    }
    fn stop(&self) {
        self.send(Cmd::Stop);
    }
    fn seek(&self, ms: u64) {
        self.send(Cmd::Seek(ms));
    }
    fn set_volume(&self, volume: f32) {
        self.send(Cmd::Volume(volume));
    }
    fn set_eq(&self, eq: &EqSettings) {
        if let Ok(mut g) = self.shared.eq.lock() {
            *g = eq.clone();
        }
        self.shared.eq_version.fetch_add(1, Ordering::Relaxed);
    }
    fn position_ms(&self) -> u64 {
        self.shared.position_ms()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::mpsc::Receiver;

    fn wav(ms: u32, rate: u32) -> Vec<u8> {
        let samples = rate * ms / 1000;
        let data_len = samples * 2;
        let mut v = Vec::new();
        v.extend_from_slice(b"RIFF");
        v.extend_from_slice(&(36 + data_len).to_le_bytes());
        v.extend_from_slice(b"WAVEfmt ");
        v.extend_from_slice(&16u32.to_le_bytes());
        v.extend_from_slice(&1u16.to_le_bytes());
        v.extend_from_slice(&1u16.to_le_bytes());
        v.extend_from_slice(&rate.to_le_bytes());
        v.extend_from_slice(&(rate * 2).to_le_bytes());
        v.extend_from_slice(&2u16.to_le_bytes());
        v.extend_from_slice(&16u16.to_le_bytes());
        v.extend_from_slice(b"data");
        v.extend_from_slice(&data_len.to_le_bytes());
        for i in 0..samples {
            let s = ((i as f32 * 0.05).sin() * 8000.0) as i16;
            v.extend_from_slice(&s.to_le_bytes());
        }
        v
    }

    fn item(path: &std::path::Path, ms: u64) -> EngineItem {
        EngineItem { path: path.to_string_lossy().into(), title: "t".into(), artist: "a".into(), album: "b".into(), duration_ms: ms }
    }

    fn wait(rx: &Receiver<EngineEvent>, secs: u64) -> Option<EngineEvent> {
        rx.recv_timeout(Duration::from_secs(secs)).ok()
    }

    /// Needs an audio device; CI/containers can use ALSA's null device (`pcm.!default { type null }`).
    #[test]
    fn plays_list_gaplessly_then_ends_and_reports_errors() {
        let d = std::env::temp_dir().join(format!("mc-engine-{}", std::process::id()));
        std::fs::create_dir_all(&d).unwrap();
        let a = d.join("a.wav");
        let b = d.join("b.wav");
        std::fs::write(&a, wav(600, 22050)).unwrap();
        std::fs::write(&b, wav(400, 44100)).unwrap();
        let (tx, rx) = std::sync::mpsc::channel();
        let engine = match DesktopEngine::start(Box::new(move |e| {
            let _ = tx.send(e);
        })) {
            Ok(e) => e,
            Err(e) => {
                eprintln!("skipping: no audio device ({e})");
                return;
            }
        };
        let missing = d.join("missing.mp3");
        engine.set_list(vec![item(&a, 600), item(&b, 400), item(&missing, 1)], 0, 0, true, Repeat::Off);
        assert_eq!(wait(&rx, 5), Some(EngineEvent::Started { index: 0 }));
        // b is pre-loaded (whole list is under the look-ahead window) and starts by itself.
        assert_eq!(wait(&rx, 5), Some(EngineEvent::Started { index: 1 }));
        // missing file: error for index 2 when it is pre-loaded, then the list ends.
        match wait(&rx, 5) {
            Some(EngineEvent::Error { index: 2, .. }) => {}
            other => panic!("expected error for index 2, got {other:?}"),
        }
        assert_eq!(wait(&rx, 5), Some(EngineEvent::Ended));

        // Repeat one: the same entry starts again.
        engine.set_list(vec![item(&b, 400)], 0, 0, true, Repeat::One);
        assert_eq!(wait(&rx, 5), Some(EngineEvent::Started { index: 0 }));
        assert_eq!(wait(&rx, 5), Some(EngineEvent::Started { index: 0 }));
        engine.stop();

        // Paused start at a position reports that position.
        engine.set_list(vec![item(&a, 600)], 0, 300, false, Repeat::Off);
        std::thread::sleep(Duration::from_millis(200));
        assert_eq!(engine.position_ms(), 300);
        let _ = std::fs::remove_dir_all(&d);
    }
}
