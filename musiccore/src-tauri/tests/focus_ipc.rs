//! Focus mode through the IPC layer: what FocusForest's timer calls, and what the music does.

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
fn focus_mode_follows_the_timer() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));

    let music = tmp.path().join("Music");
    std::fs::create_dir_all(&music).unwrap();
    for (i, t) in ["Blue Hour", "Slow Rise", "Calm Water"].iter().enumerate() {
        std::fs::write(music.join(format!("{t}.wav")), wav(60_000 + i as u32 * 100)).unwrap();
    }

    let app = mock_builder().plugin(tauri_plugin_musiccore::init()).build(tauri::generate_context!(test = true)).unwrap();
    let w = WebviewWindowBuilder::new(&app, "main", Default::default()).build().unwrap();
    let call = |cmd: &str, body: Value| -> Result<Value, Value> {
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
        .map(|b| b.deserialize::<Value>().unwrap())
    };
    let ok = |cmd: &str, body: Value| call(cmd, body).unwrap_or_else(|e| panic!("{cmd}: {e}"));
    let wait = |what: &str, f: &dyn Fn() -> bool| {
        let t = Instant::now();
        while !f() {
            assert!(t.elapsed() < Duration::from_secs(15), "timed out waiting for {what}");
            std::thread::sleep(Duration::from_millis(30));
        }
    };
    let state = || ok("get_state", json!({}));
    let vol = || state()["volume"].as_f64().unwrap();
    let near = |a: f64, b: f64| (a - b).abs() < 0.02;
    let events = Arc::new(Mutex::new(Vec::<Value>::new()));
    let ev2 = events.clone();
    app.listen_any("musiccore://focus", move |e| ev2.lock().unwrap().push(serde_json::from_str(e.payload()).unwrap()));

    let info = ok("api_info", json!({}));
    assert_eq!(info["apiVersion"], json!("1.7.0"));
    assert!(info["capabilities"].as_array().unwrap().contains(&json!("focus")));

    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    ok("scan", json!({}));
    wait("scan", &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(3));
    let tracks = ok("query_tracks", json!({ "query": { "sort": "title" } }))["items"].clone();

    // Start tab and the new YouTube calls are allowed through the app's permissions.
    let home = ok("home", json!({ "tzOffsetMin": 60 }));
    assert_eq!(home["totalTracks"], json!(3));
    assert_eq!(home["stats"]["days"].as_array().unwrap().len(), 7);
    let discover = ok("mix_tracks", json!({ "id": "discover", "tzOffsetMin": 60 }));
    assert_eq!(discover.as_array().unwrap().len(), 3);
    assert!(ok("youtube_app_identity", json!({}))["package"].is_null());
    let yt = ok("youtube_status", json!({}));
    assert_eq!(yt["canSetClient"], json!(true));
    assert!(call("youtube_set_client", json!({ "clientId": "nope" })).unwrap_err().to_string().contains("badClientId"));
    assert!(call("youtube_search", json!({ "query": "x" })).is_err(), "search needs the sign-in");
    let id_of = |title: &str| tracks.as_array().unwrap().iter().find(|t| t["title"] == json!(title)).unwrap()["id"].clone();
    let deep = ok("create_playlist", json!({ "name": "Deep Work" }))["id"].clone();
    ok("add_to_playlist", json!({ "id": deep, "trackIds": [id_of("Blue Hour"), id_of("Slow Rise")] }));
    let calm = ok("create_playlist", json!({ "name": "Calm" }))["id"].clone();
    ok("add_to_playlist", json!({ "id": calm, "trackIds": [id_of("Calm Water")] }));

    // Defaults: play in focus, pause in breaks.
    let s = ok("focus_settings", json!({}));
    assert_eq!(
        (s["enabled"].clone(), s["focus"]["action"].clone(), s["break"]["action"].clone()),
        (json!(true), json!("play"), json!("pause"))
    );
    assert!(s["focus"]["playlist"].is_null());

    let mut s = s;
    s["focus"] = json!({ "action": "play", "playlist": { "kind": "local", "id": deep, "name": "" }, "shuffle": false });
    s["review"] = json!({ "action": "play", "playlist": null, "shuffle": false });
    s["break"] = json!({ "action": "lower" });
    s["longBreak"] = json!({ "action": "pause" });
    s["lowerTo"] = json!(0.5);
    s["fadeMs"] = json!(200);
    let st = ok("set_focus_settings", json!({ "settings": s }));
    assert_eq!(st["session"], Value::Null);
    assert_eq!(ok("focus_settings", json!({}))["break"]["action"], json!("lower"));
    ok("set_volume", json!({ "volume": 0.8 }));

    // Focus starts: the focus playlist plays, faded in to the user's volume.
    let st = ok("focus_session_start", json!({ "session": "focus", "label": "Write report" }));
    assert_eq!((st["session"].clone(), st["label"].clone()), (json!("focus"), json!("Write report")));
    assert_eq!(st["playlist"]["name"], json!("Deep Work"));
    wait("focus music", &|| state()["status"] == json!("playing") && near(vol(), 0.8));
    assert_eq!(state()["queueLength"], json!(2));
    let first = state()["track"]["id"].clone();
    assert_eq!(first, id_of("Blue Hour"));
    assert!(events.lock().unwrap().iter().any(|e| e["session"] == json!("focus")));

    // Short break: lowered, still playing.
    let st = ok("focus_session_start", json!({ "session": "break" }));
    assert_eq!(st["lowered"], json!(true));
    wait("lowered", &|| near(vol(), 0.4));
    assert_eq!(state()["status"], json!("playing"));

    // Next focus: back to full volume, same song (resume, not restart).
    let st = ok("focus_session_start", json!({ "session": "focus" }));
    assert_eq!(st["lowered"], json!(false));
    wait("restored", &|| near(vol(), 0.8));
    assert_eq!(state()["track"]["id"], first);

    // FocusForest's timer paused and resumed.
    let st = ok("focus_session_pause", json!({}));
    assert_eq!(st["paused"], json!(true));
    wait("paused", &|| state()["status"] == json!("paused"));
    assert!(near(vol(), 0.8), "volume is back to the user's after the fade-out");
    ok("focus_session_resume", json!({}));
    wait("resumed", &|| state()["status"] == json!("playing") && near(vol(), 0.8));
    assert_eq!(state()["track"]["id"], first);

    // Long break: paused.
    ok("focus_session_start", json!({ "session": "longBreak" }));
    wait("long break pause", &|| state()["status"] == json!("paused"));

    // The user changes the volume during the break: that is the new volume.
    ok("set_volume", json!({ "volume": 0.6 }));

    // Review with "last used": nothing remembered yet, so the queue goes on.
    ok("focus_session_start", json!({ "session": "review" }));
    wait("review plays", &|| state()["status"] == json!("playing") && near(vol(), 0.6));
    assert_eq!(state()["queueLength"], json!(2));
    // The user picks Calm during review: remembered for review.
    ok("play_playlist", json!({ "id": calm }));
    let st = ok("focus_status", json!({}));
    assert_eq!(st["last"]["review"]["name"], json!("Calm"));
    assert_eq!(st["last"]["focus"]["name"], json!("Deep Work"));
    assert_eq!(st["playlist"]["name"], json!("Calm"));

    // End of the run: fades out.
    let st = ok("focus_session_end", json!({}));
    assert_eq!(st["session"], Value::Null);
    wait("ended", &|| state()["status"] == json!("paused"));
    assert!(near(vol(), 0.6));

    // A new run: focus loads Deep Work again, review brings back Calm.
    ok("focus_session_start", json!({ "session": "focus" }));
    wait("deep work", &|| state()["status"] == json!("playing") && state()["queueLength"] == json!(2));
    ok("focus_session_start", json!({ "session": "review" }));
    wait("calm", &|| state()["track"]["id"] == id_of("Calm Water") && state()["status"] == json!("playing"));
    ok("focus_session_end", json!({}));
    wait("ended again", &|| state()["status"] == json!("paused"));

    // Turned off: the timer no longer touches the music.
    let mut s = ok("focus_settings", json!({}));
    s["enabled"] = json!(false);
    ok("set_focus_settings", json!({ "settings": s }));
    let st = ok("focus_session_start", json!({ "session": "focus" }));
    assert_eq!(st["enabled"], json!(false));
    std::thread::sleep(Duration::from_millis(300));
    assert_eq!(state()["status"], json!("paused"));
    ok("focus_session_end", json!({}));

    // Bad input is an error string, not a panic.
    assert!(call("focus_session_start", json!({ "session": "nap" })).is_err());
}
