//! A long queue is played through a moving window of the engine (see `segment` in player.rs):
//! every song plays, in order, across the window edges and the wrap-around of "repeat all".
//! Needs an audio output; uses ALSA's null device on Linux.

use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde_json::{json, Value};
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;
use tauri::{ipc::CallbackFn, Listener, WebviewWindowBuilder};

/// Silent mono 16-bit WAV at 8 kHz.
fn wav(ms: u32) -> Vec<u8> {
    let rate = 8000u32;
    let n = rate * ms / 1000;
    let mut v = Vec::new();
    v.extend_from_slice(b"RIFF");
    v.extend_from_slice(&(36 + n * 2).to_le_bytes());
    v.extend_from_slice(b"WAVEfmt ");
    v.extend_from_slice(&16u32.to_le_bytes());
    v.extend_from_slice(&1u16.to_le_bytes());
    v.extend_from_slice(&1u16.to_le_bytes());
    v.extend_from_slice(&rate.to_le_bytes());
    v.extend_from_slice(&(rate * 2).to_le_bytes());
    v.extend_from_slice(&2u16.to_le_bytes());
    v.extend_from_slice(&16u16.to_le_bytes());
    v.extend_from_slice(b"data");
    v.extend_from_slice(&(n * 2).to_le_bytes());
    v.resize(v.len() + (n * 2) as usize, 0);
    v
}

#[test]
fn long_queue_plays_through_window_edges() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    let alsa = tmp.path().join("null.asoundrc");
    std::fs::write(&alsa, "pcm.!default { type null }\n").unwrap();
    std::env::set_var("ALSA_CONFIG_PATH", &alsa);

    const N: usize = 600; // more than two engine windows (WINDOW_BEFORE + WINDOW_AFTER + 1 = 271)
    let music = tmp.path().join("Music");
    std::fs::create_dir_all(&music).unwrap();
    for i in 0..N {
        std::fs::write(music.join(format!("{i:03}.wav")), wav(30 + (i % 7) as u32)).unwrap();
    }

    let app = mock_builder().plugin(tauri_plugin_musiccore::init()).build(tauri::generate_context!(test = true)).unwrap();
    let w = WebviewWindowBuilder::new(&app, "main", Default::default()).build().unwrap();
    let ok = |cmd: &str, body: Value| -> Value {
        get_ipc_response(
            &w,
            InvokeRequest {
                cmd: format!("plugin:musiccore|{cmd}"),
                callback: CallbackFn(0),
                error: CallbackFn(1),
                url: "tauri://localhost".parse().unwrap(),
                body: body.into(),
                headers: Default::default(),
                invoke_key: INVOKE_KEY.to_string(),
            },
        )
        .unwrap_or_else(|e| panic!("{cmd}: {e}"))
        .deserialize::<Value>()
        .unwrap()
    };
    let wait = |what: &str, secs: u64, f: &dyn Fn() -> bool| {
        let t = Instant::now();
        while !f() {
            assert!(t.elapsed() < Duration::from_secs(secs), "timed out waiting for {what}");
            std::thread::sleep(Duration::from_millis(20));
        }
    };

    let started = Arc::new(Mutex::new(Vec::<i64>::new()));
    let s2 = started.clone();
    app.listen_any("musiccore://event", move |e| {
        let v: Value = serde_json::from_str(e.payload()).unwrap();
        if v["type"] == json!("trackChanged") {
            if let Some(i) = v["index"].as_i64() {
                s2.lock().unwrap().push(i);
            }
        }
    });

    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    ok("scan", json!({}));
    wait("scan", 30, &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(N));
    ok("set_repeat", json!({ "repeat": "all" }));
    ok("play_query", json!({ "query": { "sort": "title" }, "startIndex": 0, "shuffle": false }));
    // Without an audio device the engine is a stand-in that never plays: nothing to check then.
    std::thread::sleep(Duration::from_millis(500));
    if started.lock().unwrap().len() < 2 {
        eprintln!("skipping: no audio output");
        return;
    }
    wait("wrap-around", 120, &|| {
        let s = started.lock().unwrap();
        s.iter().position(|&i| i == (N - 1) as i64).is_some_and(|p| s[p + 1..].contains(&0))
    });
    ok("pause", json!({}));
    let s = started.lock().unwrap().clone();
    let last = s.iter().position(|&i| i == (N - 1) as i64).unwrap();
    let first_round: Vec<i64> = s[..=last].to_vec();
    eprintln!("sequence: {s:?}");
    let mut dedup = first_round.clone();
    dedup.dedup();
    assert_eq!(dedup, (0..N as i64).collect::<Vec<_>>(), "every song once, in order, across the window edges");
    assert_eq!(s[last + 1], 0, "repeat all starts over");
}
