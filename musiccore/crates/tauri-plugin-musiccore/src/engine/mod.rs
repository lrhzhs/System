//! Audio engines. The player (queue, stats, sleep timer) is shared; only the part that turns
//! files into sound differs: rodio on desktop, Media3/ExoPlayer in a media service on Android.

use musiccore_core::eq::EqSettings;
use musiccore_core::queue::Repeat;
use serde::Serialize;

#[cfg(target_os = "android")]
pub mod android;
#[cfg(desktop)]
pub mod desktop;

/// One entry of the play-order list handed to the engine.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EngineItem {
    pub path: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
}

#[derive(Debug, Clone, PartialEq)]
pub enum EngineEvent {
    /// The engine started playing list entry `index` (also after a gapless hand-over).
    Started { index: usize },
    /// The last entry finished and nothing follows.
    Ended,
    /// Entry `index` could not be played.
    Error { index: usize, message: String },
    /// Play/pause changed outside the app (Android notification, headset button).
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    External { playing: bool },
    /// Sound really started (after loading, buffering or a seek): measure the position again.
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    Resync,
}

pub type EventSink = Box<dyn Fn(EngineEvent) + Send + Sync>;

pub trait Engine: Send + Sync {
    /// Replace the list and start at `index` / `start_ms`.
    fn set_list(&self, items: Vec<EngineItem>, index: usize, start_ms: u64, play: bool, repeat: Repeat);
    /// The list changed around the current entry, which keeps playing undisturbed.
    fn update_list(&self, items: Vec<EngineItem>, index: usize, repeat: Repeat);
    fn jump(&self, index: usize, play: bool);
    fn play(&self);
    fn pause(&self);
    fn stop(&self);
    fn seek(&self, ms: u64);
    /// 0.0 ..= 1.0
    fn set_volume(&self, volume: f32);
    fn set_eq(&self, eq: &EqSettings);
    fn position_ms(&self) -> u64;
}

/// Engine used when no audio output could be opened: keeps the app usable, plays nothing.
#[cfg_attr(target_os = "android", allow(dead_code))]
pub struct NullEngine;

impl Engine for NullEngine {
    fn set_list(&self, _: Vec<EngineItem>, _: usize, _: u64, _: bool, _: Repeat) {}
    fn update_list(&self, _: Vec<EngineItem>, _: usize, _: Repeat) {}
    fn jump(&self, _: usize, _: bool) {}
    fn play(&self) {}
    fn pause(&self) {}
    fn stop(&self) {}
    fn seek(&self, _: u64) {}
    fn set_volume(&self, _: f32) {}
    fn set_eq(&self, _: &EqSettings) {}
    fn position_ms(&self) -> u64 {
        0
    }
}
