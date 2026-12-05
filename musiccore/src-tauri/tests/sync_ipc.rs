//! Nextcloud sync through the IPC layer, against the fake Nextcloud of musiccore-core.
//! Device A is the app (commands); device B (a phone) is the core library used directly.

use std::path::Path;
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use musiccore_core::dav::Dav;
use musiccore_core::db::Library;
use musiccore_core::fakedav::FakeDav;
use musiccore_core::sync::{self as cs, Me};
use serde_json::{json, Value};
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;
use tauri::{ipc::CallbackFn, Listener, WebviewWindowBuilder};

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

struct Phone {
    lib: Mutex<Library>,
    me: Me,
}

impl Phone {
    fn new(dir: &Path) -> Phone {
        let mut lib = Library::open(&dir.join("phone.db")).unwrap();
        lib.add_folder(&dir.join("PhoneMusic").to_string_lossy()).unwrap();
        musiccore_core::scan::scan_all(&mut lib, &AtomicBool::new(false), &mut |_| {}).unwrap();
        let id = lib.device_id().unwrap();
        Phone { lib: Mutex::new(lib), me: Me { id, name: "Phone".into(), platform: "android".into(), settings: None } }
    }
    fn sync(&self, dav: &Dav) -> cs::Outcome {
        cs::sync_index(&self.lib, dav, &self.me).unwrap();
        cs::sync_state(&self.lib, dav, &self.me).unwrap()
    }
}

#[test]
fn nextcloud_sync_between_app_and_phone() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));

    let srv = FakeDav::start("anna", "app-pass");
    let dav = Dav::new(&srv.url, "anna", "app-pass").unwrap();

    let music = tmp.path().join("Music");
    let phone_music = tmp.path().join("PhoneMusic");
    std::fs::create_dir_all(&music).unwrap();
    std::fs::create_dir_all(&phone_music).unwrap();
    std::fs::write(music.join("Blue Hour.wav"), wav(3000)).unwrap();
    std::fs::write(music.join("Slow Rise.wav"), wav(3100)).unwrap();
    std::fs::write(phone_music.join("Blue Hour.wav"), wav(3000)).unwrap();
    std::fs::write(phone_music.join("Only On Phone.wav"), wav(3200)).unwrap();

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
            std::thread::sleep(Duration::from_millis(40));
        }
    };
    let events = Arc::new(Mutex::new(Vec::<String>::new()));
    let ev2 = events.clone();
    app.listen_any("musiccore://sync", move |e| ev2.lock().unwrap().push(e.payload().to_string()));

    assert_eq!(ok("api_info", json!({}))["apiVersion"], json!("1.6.0"));
    assert!(ok("api_info", json!({}))["capabilities"].as_array().unwrap().contains(&json!("sync")));

    // The PC's library: a playlist and a favorite.
    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    ok("scan", json!({}));
    wait("scan", &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(2));
    let tracks = ok("query_tracks", json!({ "query": { "sort": "title" } }))["items"].clone();
    let id_of = |title: &str| tracks.as_array().unwrap().iter().find(|t| t["title"] == json!(title)).unwrap()["id"].clone();
    let pl = ok("create_playlist", json!({ "name": "Focus" }))["id"].clone();
    ok("add_to_playlist", json!({ "id": pl, "trackIds": [id_of("Blue Hour"), id_of("Slow Rise")] }));
    ok("set_favorite", json!({ "trackId": id_of("Slow Rise"), "favorite": true }));

    // Account: checked with the server before it is kept.
    let st = ok("sync_status", json!({}));
    assert_eq!(st["configured"], json!(false));
    let e = call("sync_set_account", json!({ "server": srv.url, "user": "anna", "appPassword": "nope" })).unwrap_err();
    assert!(e.as_str().unwrap().contains("nextcloudLogin"), "{e}");
    let e = call("sync_set_account", json!({ "server": "http://cloud.example.com", "user": "anna", "appPassword": "x" })).unwrap_err();
    assert!(e.as_str().unwrap().contains("nextcloudNeedsHttps"), "{e}");
    let st = ok("sync_set_account", json!({ "server": srv.url, "user": "anna", "appPassword": "app-pass" }));
    assert_eq!(st["configured"], json!(true), "{st}");
    assert_eq!(st["uploadFiles"], json!(false));
    let st = ok("sync_now", json!({}));
    assert!(st["lastSync"].as_i64().unwrap() > 0 && st["lastError"].is_null(), "{st}");
    let a_id = st["deviceId"].as_str().unwrap().to_string();
    assert!(srv.file("musiccore/state.json").is_some());
    assert!(srv.file(&format!("musiccore/devices/{a_id}.json")).is_some());
    assert!(!events.lock().unwrap().is_empty(), "status events");
    // Music files stay on the device unless uploading is turned on.
    assert!(!srv.store.lock().unwrap().files.keys().any(|k| k.starts_with("musiccore/files/")));

    // The phone: gets the playlist (one song it has, one it lacks), renames it, adds its own song.
    let phone = Phone::new(tmp.path());
    phone.sync(&dav);
    let pid = pl.as_str().unwrap();
    {
        let mut l = phone.lib.lock().unwrap();
        assert_eq!(l.playlists().unwrap()[0].name, "Focus");
        let items = l.playlist_items(pid).unwrap();
        assert!(items[0].track.is_some() && items[1].track.is_none());
        assert_eq!(items[1].hint.as_ref().unwrap().t, "Slow Rise");
        std::thread::sleep(Duration::from_millis(5));
        l.rename_playlist(pid, "Focus (phone)").unwrap();
        let only = l.query(&Default::default()).unwrap().items.into_iter().find(|t| t.title == "Only On Phone").unwrap();
        l.add_tracks_to_playlist(pid, &[only.id]).unwrap();
    }
    phone.sync(&dav);
    // The phone has uploading on: its song goes to the Nextcloud.
    let only_uid = musiccore_core::uid::track_uid(&phone_music.join("Only On Phone.wav")).unwrap();
    dav.ensure_dir(cs::FILES_DIR).unwrap();
    dav.upload(&cs::file_path(&only_uid, "wav"), &phone_music.join("Only On Phone.wav"), &AtomicBool::new(false), &mut |_| {}).unwrap();

    ok("sync_now", json!({}));
    let pls = ok("list_playlists", json!({}));
    assert_eq!(pls[0]["name"], json!("Focus (phone)"));
    let devs = ok("sync_devices", json!({}));
    assert_eq!((devs[0]["name"].clone(), devs[0]["tracks"].clone()), (json!("Phone"), json!(2)), "{devs}");
    let items = ok("playlist_items", json!({ "id": pl }));
    assert_eq!(items[2]["track"], Value::Null);
    assert_eq!(items[2]["hint"]["t"], json!("Only On Phone"));

    // Download the missing song: it lands in a library folder and the entry plays here.
    let missing = ok("sync_missing", json!({ "playlistId": pl }));
    assert_eq!(missing.as_array().unwrap().len(), 1, "{missing}");
    assert_eq!((missing[0]["device"].clone(), missing[0]["available"].clone()), (json!("Phone"), json!(true)));
    assert_eq!(ok("sync_download_missing", json!({ "playlistId": pl })), json!(1));
    wait("download and scan", &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(3));
    wait("entry resolved", &|| !ok("playlist_items", json!({ "id": pl }))[2]["track"].is_null());
    assert!(ok("sync_log", json!({})).as_array().unwrap().iter().any(|e| e["kind"] == json!("download") && e["detail"] == json!("1")));

    // Conflict: both rename while apart; the PC's change is later, and it is logged here.
    phone.lib.lock().unwrap().rename_playlist(pid, "Phone name").unwrap();
    phone.sync(&dav);
    std::thread::sleep(Duration::from_millis(5));
    ok("rename_playlist", json!({ "id": pl, "name": "PC name" }));
    ok("sync_now", json!({}));
    let log = ok("sync_log", json!({}));
    assert!(
        log.as_array()
            .unwrap()
            .iter()
            .any(|e| e["kind"] == json!("conflict") && e["item"] == json!("PC name") && e["detail"] == json!("playlist|this")),
        "{log}"
    );
    phone.sync(&dav);
    assert_eq!(phone.lib.lock().unwrap().playlists().unwrap()[0].name, "PC name");

    // Shared settings: the equalizer travels.
    ok("set_eq", json!({ "eq": { "enabled": true, "gains": [3, 0, 0, 0, 0, 0, 0, 0, 0, 0], "preamp": -2 } }));
    ok("sync_now", json!({}));
    let o = phone.sync(&dav);
    let s = o.received.settings.expect("settings");
    assert_eq!(s.v["eq"]["enabled"], json!(true));
    assert_eq!(s.v["lyricsOnline"], json!(true));

    // Uploading music files: only when turned on; songs of playlists and favorites.
    ok("sync_set_options", json!({ "uploadFiles": true, "deviceName": "Desk" }));
    let st = ok("sync_now", json!({}));
    assert_eq!((st["uploadFiles"].clone(), st["deviceName"].clone()), (json!(true), json!("Desk")));
    wait("uploads", &|| srv.store.lock().unwrap().files.keys().filter(|k| k.starts_with("musiccore/files/")).count() == 3);
    assert!(ok("sync_log", json!({})).as_array().unwrap().iter().any(|e| e["kind"] == json!("upload") && e["detail"] == json!("2")));
    phone.sync(&dav);
    assert_eq!(phone.lib.lock().unwrap().remote_devices().unwrap()[0].name, "Desk");

    // Remove the uploaded files again; uploading is turned off.
    let st = ok("sync_remove_uploads", json!({}));
    assert_eq!(st["uploadFiles"], json!(false));
    assert!(!srv.store.lock().unwrap().files.keys().any(|k| k.starts_with("musiccore/files/")));

    // Forget the account: nothing is deleted, but this device stops syncing.
    let st = ok("sync_forget_account", json!({}));
    assert_eq!(st["configured"], json!(false));
    assert_eq!(ok("sync_devices", json!({})), json!([]));
    assert_eq!(ok("list_playlists", json!({})).as_array().unwrap().len(), 1, "local data stays");
    assert!(call("sync_download_missing", json!({ "playlistId": pl })).is_err());
}
