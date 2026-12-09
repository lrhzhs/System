//! PC and phone through one Nextcloud: every song copied both ways, what plays on the other
//! device, remote control and "continue here". The PC is the app (commands); the phone is
//! the core library plus hand-written files, as the phone app would write them.

use std::path::Path;
use std::sync::atomic::AtomicBool;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use musiccore_core::dav::Dav;
use musiccore_core::db::Library;
use musiccore_core::fakedav::FakeDav;
use musiccore_core::sync::{self as cs, Me};
use serde_json::{json, Value};
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;
use tauri::{ipc::CallbackFn, WebviewWindowBuilder};

/// Silent mono 16-bit WAV at 8 kHz (the length makes each file unique).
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

fn now_ms() -> i64 {
    musiccore_core::now_ms()
}

#[test]
fn copy_all_songs_now_playing_and_remote_control() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    let alsa = tmp.path().join("null-alsa.conf");
    std::fs::write(&alsa, "pcm.!default { type null }\n").unwrap();
    std::env::set_var("ALSA_CONFIG_PATH", &alsa);

    let srv = FakeDav::start("anna", "app-pass");
    let dav = Dav::new(&srv.url, "anna", "app-pass").unwrap();

    let pc_music = tmp.path().join("PcMusic");
    let phone_music = tmp.path().join("PhoneMusic");
    std::fs::create_dir_all(&pc_music).unwrap();
    std::fs::create_dir_all(&phone_music).unwrap();
    std::fs::write(pc_music.join("Blue Hour.wav"), wav(30_000)).unwrap();
    std::fs::write(pc_music.join("Slow Rise.wav"), wav(30_100)).unwrap();
    std::fs::write(phone_music.join("Blue Hour.wav"), wav(30_000)).unwrap();
    std::fs::write(phone_music.join("Only On Phone.wav"), wav(30_200)).unwrap();

    // The phone: its library, its index, and its songs uploaded ("copy all songs" on there too).
    let mut plib = Library::open(&tmp.path().join("phone.db")).unwrap();
    plib.add_folder(&phone_music.to_string_lossy()).unwrap();
    musiccore_core::scan::scan_all(&mut plib, &AtomicBool::new(false), &mut |_| {}).unwrap();
    let phone_id = plib.device_id().unwrap();
    let phone = Me { id: phone_id.clone(), name: "Pixel".into(), platform: "android".into(), settings: None };
    let plib = Mutex::new(plib);
    cs::sync_index(&plib, &dav, &phone).unwrap();
    dav.ensure_dir(cs::FILES_DIR).unwrap();
    for u in plib.lock().unwrap().upload_candidates_all().unwrap() {
        dav.upload(&cs::file_path(&u.uid, &u.ext), Path::new(&u.path), &AtomicBool::new(false), &mut |_| {}).unwrap();
    }
    let only_on_phone_uid =
        plib.lock().unwrap().upload_candidates_all().unwrap().into_iter().find(|u| u.title == "Only On Phone").unwrap().uid;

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
    let wait = |what: &str, secs: u64, f: &dyn Fn() -> bool| {
        let t = Instant::now();
        while !f() {
            assert!(t.elapsed() < Duration::from_secs(secs), "timed out waiting for {what}");
            std::thread::sleep(Duration::from_millis(50));
        }
    };
    let json_file = |path: &str| srv.file(path).map(|b| serde_json::from_slice::<Value>(&b).unwrap());

    ok("add_folder", json!({ "path": pc_music.to_string_lossy() }));
    ok("scan", json!({}));
    wait("scan", 60, &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(2));
    ok("sync_set_account", json!({ "server": srv.url, "user": "anna", "appPassword": "app-pass" }));

    // ------------------------------------------------ every song, both ways
    let st = ok("sync_set_options", json!({ "copyAll": true }));
    assert_eq!(st["copyAll"], json!(true));
    let st = ok("sync_now", json!({}));
    assert!(st["lastError"].is_null(), "{st}");
    let pc_id = st["deviceId"].as_str().unwrap().to_string();
    // The PC's songs are in the Nextcloud now (Blue Hour once: same file as the phone's).
    let files = srv.store.lock().unwrap().files.keys().filter(|k| k.starts_with("musiccore/files/")).count();
    assert_eq!(files, 3);
    // The phone's song came to the PC and is in its library.
    wait("download + scan", 60, &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(3));
    let titles = ok("query_tracks", json!({ "query": { "sort": "title" } }))["items"]
        .as_array()
        .unwrap()
        .iter()
        .map(|t| t["title"].as_str().unwrap().to_string())
        .collect::<Vec<_>>();
    assert_eq!(titles, ["Blue Hour", "Only On Phone", "Slow Rise"]);
    assert_eq!(ok("sync_status", json!({}))["fromOtherDevices"], json!(0));
    // …and the phone, once it reads the PC's new index, sees what it lacks: Slow Rise.
    ok("sync_now", json!({}));
    cs::sync_index(&plib, &dav, &phone).unwrap();
    let lacking = plib.lock().unwrap().missing_from_devices().unwrap();
    assert_eq!(lacking.iter().map(|m| m.title.as_str()).collect::<Vec<_>>(), ["Slow Rise"]);

    // ------------------------------------------------ what plays where
    let phone_now = |status: &str| {
        let body = json!({
            "id": phone_id, "name": "Pixel", "platform": "android", "status": status,
            "uid": only_on_phone_uid, "title": "Only On Phone", "artist": "", "album": "",
            "durationMs": 30200, "positionMs": 12_000, "at": now_ms(), "watching": true, "doneCmd": 0
        });
        srv.put_file(&format!("musiccore/now/{phone_id}.json"), body.to_string().as_bytes());
    };
    phone_now("playing");
    ok("remote_watch", json!({ "on": true }));
    wait("the phone in the list", 30, &|| {
        let v = ok("remote_devices", json!({}));
        v.as_array().is_some_and(|a| a.len() == 1 && a[0]["status"] == json!("playing") && a[0]["localTrackId"].is_number())
    });
    assert_eq!(ok("remote_devices", json!({}))[0]["name"], json!("Pixel"));

    // The PC plays: its file in the Nextcloud says so.
    let blue = ok("query_tracks", json!({ "query": { "search": "Blue Hour" } }))["items"][0]["id"].clone();
    ok("play_tracks", json!({ "trackIds": [blue], "startIndex": 0 }));
    std::thread::sleep(Duration::from_millis(500));
    // Without an audio device (CI, containers) the engine is a stand-in that never plays.
    let audio = ok("get_state", json!({}))["status"] == json!("playing");
    let expect = if audio { "playing" } else { "stopped" };
    wait("the PC's now file", 30, &|| {
        json_file(&format!("musiccore/now/{pc_id}.json"))
            .is_some_and(|v| v["status"] == json!(expect) && v["title"] == json!("Blue Hour") && v["watching"] == json!(true))
    });

    // Remote control, PC → phone: a command file for the phone.
    ok("remote_command", json!({ "device": phone_id, "cmd": "next" }));
    let c = json_file(&format!("musiccore/now/{phone_id}.cmd.json")).unwrap();
    assert_eq!((c["cmd"].clone(), c["from"].clone()), (json!("next"), json!(pc_id)));
    assert!(call("remote_command", json!({ "device": phone_id, "cmd": "format" })).is_err());
    assert!(call("remote_command", json!({ "device": "../state", "cmd": "pause" })).is_err());

    // Phone → PC: the PC pauses and says so (doneCmd) in its file.
    let seq = now_ms();
    let cmd = json!({ "seq": seq, "cmd": "pause", "from": phone_id, "at": now_ms() });
    srv.put_file(&format!("musiccore/now/{pc_id}.cmd.json"), cmd.to_string().as_bytes());
    wait("the PC to take the command", 30, &|| {
        json_file(&format!("musiccore/now/{pc_id}.json")).is_some_and(|v| v["doneCmd"] == json!(seq))
    });
    if audio {
        assert_eq!(ok("get_state", json!({}))["status"], json!("paused"));
        wait("the PC's file to say paused", 30, &|| {
            json_file(&format!("musiccore/now/{pc_id}.json")).is_some_and(|v| v["status"] == json!("paused"))
        });
        // The same command is not carried out twice.
        ok("play", json!({}));
        std::thread::sleep(Duration::from_secs(5));
        assert_eq!(ok("get_state", json!({}))["status"], json!("playing"));
    }
    // An old command (from before a restart, say) is ignored.
    let stale = json!({ "seq": seq + 1, "cmd": "next", "from": phone_id, "at": now_ms() - 10 * 60_000 });
    srv.put_file(&format!("musiccore/now/{pc_id}.cmd.json"), stale.to_string().as_bytes());
    wait("the PC to see it", 30, &|| json_file(&format!("musiccore/now/{pc_id}.json")).is_some_and(|v| v["doneCmd"] == json!(seq + 1)));
    assert_eq!(ok("get_state", json!({}))["track"]["title"], json!("Blue Hour"));

    // Continue the phone's song here, at its position; the phone is asked to pause.
    phone_now("playing");
    wait("fresh phone state", 30, &|| ok("remote_devices", json!({}))[0]["positionMs"] == json!(12_000));
    ok("remote_play_here", json!({ "device": phone_id }));
    let s = ok("get_state", json!({}));
    assert_eq!(s["track"]["title"], json!("Only On Phone"), "{s}");
    if audio {
        assert!(s["positionMs"].as_u64().unwrap() >= 12_000, "{s}");
    }
    assert_eq!(json_file(&format!("musiccore/now/{phone_id}.cmd.json")).unwrap()["cmd"], json!("pause"));

    // A device whose file disappears leaves the list.
    srv.store.lock().unwrap().files.retain(|k, _| !k.ends_with(&format!("now/{phone_id}.json")));
    wait("the phone to leave", 30, &|| ok("remote_devices", json!({})).as_array().is_some_and(|a| a.is_empty()));
    ok("remote_watch", json!({ "on": false }));
}
