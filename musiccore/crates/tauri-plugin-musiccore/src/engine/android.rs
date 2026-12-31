//! Android engine: forwards to the Kotlin `MusicCorePlugin`, which runs Media3 ExoPlayer
//! inside a `MediaSessionService` (notification, lock screen, headset buttons, background
//! playback). The whole play-order list goes to ExoPlayer, so it advances gaplessly on its
//! own even while the app is in the background; it reports back through a Rust channel.

use musiccore_core::eq::EqSettings;
use musiccore_core::queue::Repeat;
use serde::{Deserialize, Serialize};
use tauri::ipc::{Channel, InvokeResponseBody};
use tauri::plugin::PluginHandle;
use tauri::Runtime;

use super::{Engine, EngineEvent, EngineItem, EventSink};

fn repeat_name(r: Repeat) -> &'static str {
    match r {
        Repeat::Off => "off",
        Repeat::All => "all",
        Repeat::One => "one",
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct SetList<'a> {
    items: &'a [EngineItem],
    index: usize,
    start_ms: u64,
    play: bool,
    repeat: &'static str,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Position {
    position_ms: u64,
}

#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "camelCase")]
enum KotlinEvent {
    Started { index: usize },
    Ended,
    Error { index: usize, message: String },
    External { playing: bool },
    Resync,
}

pub struct AndroidEngine<R: Runtime> {
    handle: PluginHandle<R>,
}

impl<R: Runtime> AndroidEngine<R> {
    pub fn start(handle: PluginHandle<R>, events: EventSink) -> Self {
        let channel: Channel<serde_json::Value> = Channel::new(move |body| {
            if let InvokeResponseBody::Json(json) = body {
                if let Ok(ev) = serde_json::from_str::<KotlinEvent>(&json) {
                    events(match ev {
                        KotlinEvent::Started { index } => EngineEvent::Started { index },
                        KotlinEvent::Ended => EngineEvent::Ended,
                        KotlinEvent::Error { index, message } => EngineEvent::Error { index, message },
                        KotlinEvent::External { playing } => EngineEvent::External { playing },
                        KotlinEvent::Resync => EngineEvent::Resync,
                    });
                }
            }
            Ok(())
        });
        let _ = handle.run_mobile_plugin::<serde_json::Value>("setEventHandler", serde_json::json!({ "handler": channel }));
        Self { handle }
    }

    fn call(&self, cmd: &str, args: serde_json::Value) {
        let _ = self.handle.run_mobile_plugin::<serde_json::Value>(cmd, args);
    }
}

impl<R: Runtime> Engine for AndroidEngine<R> {
    fn set_list(&self, items: Vec<EngineItem>, index: usize, start_ms: u64, play: bool, repeat: Repeat) {
        let args = SetList { items: &items, index, start_ms, play, repeat: repeat_name(repeat) };
        self.call("setList", serde_json::to_value(args).unwrap_or_default());
    }
    fn update_list(&self, items: Vec<EngineItem>, index: usize, repeat: Repeat) {
        let args = SetList { items: &items, index, start_ms: 0, play: false, repeat: repeat_name(repeat) };
        self.call("updateList", serde_json::to_value(args).unwrap_or_default());
    }
    fn jump(&self, index: usize, play: bool) {
        self.call("jump", serde_json::json!({ "index": index, "play": play }));
    }
    fn play(&self) {
        self.call("play", serde_json::json!({}));
    }
    fn pause(&self) {
        self.call("pause", serde_json::json!({}));
    }
    fn stop(&self) {
        self.call("stop", serde_json::json!({}));
    }
    fn seek(&self, ms: u64) {
        self.call("seek", serde_json::json!({ "positionMs": ms }));
    }
    fn set_volume(&self, volume: f32) {
        self.call("setVolume", serde_json::json!({ "volume": volume }));
    }
    fn set_eq(&self, eq: &EqSettings) {
        self.call("setEq", serde_json::to_value(eq).unwrap_or_default());
    }
    fn position_ms(&self) -> u64 {
        self.handle.run_mobile_plugin::<Position>("position", serde_json::json!({})).map(|p| p.position_ms).unwrap_or(0)
    }
}
