//! End-to-end through the IPC layer: the frontend's exact command names and
//! argument shapes, against a real database, scanner and (null-device) engine.

use serde_json::{json, Value};
use std::time::{Duration, Instant};
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;
use tauri::{ipc::CallbackFn, WebviewWindowBuilder};

fn wav(ms: u32) -> Vec<u8> {
    let rate = 8000u32;
    let data_len = rate * ms / 1000 * 2;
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
    v.resize(v.len() + data_len as usize, 0);
    v
}

#[test]
fn library_queue_and_playlists_over_ipc() {
    let tmp = tempfile::tempdir().unwrap();
    // Keep app data/cache out of the real home directory.
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    // No sound device here: the plugin falls back to its silent engine, so songs do not
    // advance on their own while the test checks the queue. The real engine has its own test.
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));

    let music = tmp.path().join("Music");
    std::fs::create_dir_all(music.join("Album A")).unwrap();
    std::fs::create_dir_all(music.join(".hidden")).unwrap();
    for (i, name) in ["01 First.wav", "02 Second.wav", "03 Third.wav"].iter().enumerate() {
        std::fs::write(music.join("Album A").join(name), wav(300 + i as u32 * 100)).unwrap();
    }
    std::fs::write(music.join("loose.wav"), wav(200)).unwrap();
    std::fs::write(music.join("notes.txt"), b"not audio").unwrap();
    std::fs::write(music.join(".hidden/skip.wav"), wav(100)).unwrap();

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

    let info = ok("api_info", json!({}));
    assert_eq!(info["apiVersion"], tauri_plugin_musiccore::API_VERSION);

    // Folders: add, reject nested, scan.
    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    assert!(call("add_folder", json!({ "path": music.join("Album A").to_string_lossy() })).is_err());
    ok("scan", json!({}));
    let t0 = Instant::now();
    loop {
        let n = ok("query_tracks", json!({ "query": { "limit": 50 } }))["total"].as_u64().unwrap();
        if n == 4 {
            break;
        }
        assert!(t0.elapsed() < Duration::from_secs(10), "scan did not finish, total={n}");
        std::thread::sleep(Duration::from_millis(50));
    }
    let folders = ok("list_folders", json!({}));
    assert_eq!(folders[0]["tracks"], 4);

    // Query: search + sort + paging, camelCase fields.
    let page = ok("query_tracks", json!({ "query": { "search": "second", "limit": 10 } }));
    assert_eq!(page["total"], 1);
    let second = &page["items"][0];
    assert_eq!(second["source"], "local");
    assert_eq!(second["durationMs"], 400);
    let ids = ok("query_track_ids", json!({ "query": { "sort": "title" } }));
    let ids: Vec<i64> = ids.as_array().unwrap().iter().map(|v| v.as_i64().unwrap()).collect();
    assert_eq!(ids.len(), 4);
    let paged = ok("query_tracks", json!({ "query": { "sort": "title", "offset": 2, "limit": 2 } }));
    assert_eq!(paged["items"].as_array().unwrap().len(), 2);
    assert_eq!(paged["items"][0]["id"].as_i64().unwrap(), ids[2]);

    // Favorites.
    ok("set_favorite", json!({ "trackId": ids[0], "favorite": true }));
    let favs = ok("query_tracks", json!({ "query": { "favoritesOnly": true } }));
    assert_eq!(favs["total"], 1);

    // Playlists.
    let pl = ok("create_playlist", json!({ "name": "Focus" }));
    let pid = pl["id"].as_str().unwrap().to_string();
    ok("add_to_playlist", json!({ "id": pid, "trackIds": [ids[0], ids[1], ids[2]] }));
    ok("move_in_playlist", json!({ "id": pid, "from": 2, "to": 0 }));
    ok("remove_from_playlist", json!({ "id": pid, "positions": [1] }));
    let items = ok("playlist_items", json!({ "id": pid }));
    let order: Vec<i64> = items.as_array().unwrap().iter().map(|i| i["track"]["id"].as_i64().unwrap()).collect();
    assert_eq!(order, vec![ids[2], ids[1]]);
    ok("rename_playlist", json!({ "id": pid, "name": "Deep work" }));
    assert_eq!(ok("list_playlists", json!({}))[0]["name"], "Deep work");

    // Queue.
    ok("play_tracks", json!({ "trackIds": ids, "startIndex": 1, "shuffle": false }));
    let s = ok("get_state", json!({}));
    assert_eq!(s["queueLength"], 4);
    assert_eq!(s["index"], 1);
    assert_eq!(s["track"]["id"].as_i64().unwrap(), ids[1]);
    ok("enqueue", json!({ "trackIds": [ids[3]], "next": true }));
    let q = ok("queue_page", json!({ "offset": 0, "limit": 10 }));
    assert_eq!(q["total"], 5);
    assert_eq!(q["items"][2]["track"]["id"].as_i64().unwrap(), ids[3]);
    ok("set_shuffle", json!({ "on": true }));
    let s = ok("get_state", json!({}));
    assert_eq!(s["shuffle"], true);
    assert_eq!(s["track"]["id"].as_i64().unwrap(), ids[1], "shuffle keeps the current song");
    ok("set_repeat", json!({ "repeat": "all" }));
    ok("set_volume", json!({ "volume": 0.5 }));
    ok("set_eq", json!({ "eq": { "enabled": true, "gains": [3,0,0,0,0,0,0,0,0,-3], "preamp": -2 } }));
    ok("pause", json!({}));
    ok("next", json!({}));
    ok("queue_jump", json!({ "index": 0 }));
    ok("set_sleep_timer", json!({ "minutes": 30 }));
    let s = ok("get_state", json!({}));
    assert!(s["sleep"]["endsAt"].as_i64().unwrap() > 0);
    assert_eq!(s["repeat"], "all");
    assert_eq!(s["eq"]["enabled"], true);
    ok("set_sleep_timer", json!({ "minutes": null }));
    assert!(ok("get_state", json!({}))["sleep"].is_null());
    ok("queue_clear", json!({}));
    assert_eq!(ok("get_state", json!({}))["queueLength"], 0);

    // Autoplay (on by default): "next" on the last song adds similar ones and goes on.
    ok("set_repeat", json!({ "repeat": "off" }));
    ok("set_shuffle", json!({ "on": false }));
    ok("play_tracks", json!({ "trackIds": [ids[0]], "startIndex": 0, "shuffle": false }));
    assert_eq!(ok("get_state", json!({}))["autoplay"], true);
    ok("next", json!({}));
    let s = ok("get_state", json!({}));
    assert_eq!((s["queueLength"].clone(), s["index"].clone()), (json!(4), json!(1)), "the other three songs follow");
    assert_ne!(s["track"]["id"].as_i64().unwrap(), ids[0]);
    ok("set_autoplay", json!({ "on": false }));
    ok("play_tracks", json!({ "trackIds": [ids[0]], "startIndex": 0, "shuffle": false }));
    ok("next", json!({}));
    let s = ok("get_state", json!({}));
    assert_eq!((s["queueLength"].clone(), s["index"].clone(), s["autoplay"].clone()), (json!(1), json!(0), json!(false)));
    ok("queue_clear", json!({}));

    // Errors come back as strings, not panics.
    let e = call("playlist_items", json!({ "id": "nope" }));
    assert!(e.is_ok() || e.unwrap_err().is_string());
    assert!(call("query_tracks", json!({})).is_err(), "missing argument is rejected");

    // Removing the folder removes its songs.
    let fid = folders[0]["id"].as_i64().unwrap();
    ok("remove_folder", json!({ "id": fid }));
    assert_eq!(ok("query_tracks", json!({ "query": {} }))["total"], 0);
}
