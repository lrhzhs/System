//! YouTube through the IPC layer with a local stand-in for Google (sign-in, token, revoke)
//! and the YouTube Data API: sign-in via the loopback redirect, sync, playlists, matching,
//! the hand-over to the UI's player, the background rule, and disconnect.

use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;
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
    v.extend_from_slice(&1u16.to_le_bytes()); // PCM
    v.extend_from_slice(&1u16.to_le_bytes()); // mono
    v.extend_from_slice(&rate.to_le_bytes());
    v.extend_from_slice(&(rate * 2).to_le_bytes());
    v.extend_from_slice(&2u16.to_le_bytes());
    v.extend_from_slice(&16u16.to_le_bytes());
    v.extend_from_slice(b"data");
    v.extend_from_slice(&(n * 2).to_le_bytes());
    v.resize(v.len() + (n * 2) as usize, 0);
    v
}

const SCOPE: &str = "https://www.googleapis.com/auth/youtube.readonly";

fn query(path: &str) -> std::collections::HashMap<String, String> {
    path.split_once('?')
        .map(|(_, q)| q)
        .unwrap_or("")
        .split('&')
        .filter_map(|kv| kv.split_once('='))
        .map(|(k, v)| (k.to_string(), v.replace("%3A", ":").replace("%2F", "/")))
        .collect()
}

/// Google's sign-in page (redirects straight back with a code), token, revoke, YouTube API.
fn fake_google() -> (String, Arc<Mutex<Vec<String>>>) {
    let l = TcpListener::bind("127.0.0.1:0").unwrap();
    let base = format!("http://{}", l.local_addr().unwrap());
    let log = Arc::new(Mutex::new(Vec::new()));
    let log2 = log.clone();
    std::thread::spawn(move || {
        for s in l.incoming() {
            let Ok(mut s) = s else { return };
            let mut r = BufReader::new(s.try_clone().unwrap());
            let mut first = String::new();
            r.read_line(&mut first).unwrap();
            let mut len = 0;
            loop {
                let mut h = String::new();
                if r.read_line(&mut h).unwrap_or(0) == 0 || h == "\r\n" {
                    break;
                }
                if let Some(v) = h.to_ascii_lowercase().strip_prefix("content-length:") {
                    len = v.trim().parse().unwrap();
                }
            }
            let mut body = vec![0; len];
            r.read_exact(&mut body).unwrap();
            let line = format!("{} {}", first.trim(), String::from_utf8_lossy(&body));
            log2.lock().unwrap().push(line.clone());
            let path = first.split_whitespace().nth(1).unwrap_or("").to_string();
            if path.starts_with("/auth?") {
                let q = query(&path);
                let ok =
                    q.get("scope").map(String::as_str) == Some(SCOPE) && q.get("code_challenge_method").map(String::as_str) == Some("S256");
                let to = format!("{}/?code={}&state={}", q["redirect_uri"], if ok { "good" } else { "bad" }, q["state"]);
                let _ = write!(s, "HTTP/1.1 302 Found\r\nlocation: {to}\r\ncontent-length: 0\r\nconnection: close\r\n\r\n");
                continue;
            }
            let (status, reply): (u16, String) = if path == "/token" && line.contains("code=good") && line.contains("client_id=test-client")
            {
                (200, format!(r#"{{"access_token":"at","expires_in":3600,"refresh_token":"rt","scope":"{SCOPE}"}}"#))
            } else if path == "/token" {
                (400, r#"{"error":"invalid_grant"}"#.into())
            } else if path == "/revoke" {
                (200, "{}".into())
            } else if path.starts_with("/youtube/v3/channels") {
                (200, r#"{"items":[{"snippet":{"title":"Test Channel"},"contentDetails":{"relatedPlaylists":{"likes":"LL"}}}]}"#.into())
            } else if path.starts_with("/youtube/v3/playlists") {
                (200, r#"{"items":[{"id":"PL1","snippet":{"title":"Focus"},"contentDetails":{"itemCount":3}}]}"#.into())
            } else if path.starts_with("/youtube/v3/playlistItems") && path.contains("playlistId=PL1") {
                let item = |id: &str, t: &str| {
                    format!(
                        r#"{{"snippet":{{"title":"{t}","videoOwnerChannelTitle":"Aurora Fields - Topic"}},"contentDetails":{{"videoId":"{id}"}},"status":{{"privacyStatus":"public"}}}}"#
                    )
                };
                (
                    200,
                    format!(
                        r#"{{"items":[{},{},{}]}}"#,
                        item("aaaaaaaaaaa", "Slow Rise"),
                        item("bbbbbbbbbbb", "Blue Hour"),
                        item("ccccccccccc", "Locked")
                    ),
                )
            } else if path.starts_with("/youtube/v3/playlistItems") {
                (200, r#"{"items":[]}"#.into())
            } else if path.starts_with("/youtube/v3/videos") {
                let v = |id: &str, t: &str, emb: bool| {
                    format!(
                        r#"{{"id":"{id}","snippet":{{"title":"{t}","channelTitle":"Aurora Fields - Topic"}},"contentDetails":{{"duration":"PT3S"}},"status":{{"embeddable":{emb}}}}}"#
                    )
                };
                (
                    200,
                    format!(
                        r#"{{"items":[{},{},{}]}}"#,
                        v("aaaaaaaaaaa", "Slow Rise", true),
                        v("bbbbbbbbbbb", "Blue Hour", true),
                        v("ccccccccccc", "Locked", false)
                    ),
                )
            } else {
                (404, "{}".into())
            };
            let _ = write!(
                s,
                "HTTP/1.1 {status} X\r\ncontent-type: application/json\r\ncontent-length: {}\r\nconnection: close\r\n\r\n{reply}",
                reply.len()
            );
        }
    });
    (base, log)
}

#[test]
fn youtube_sign_in_playlists_matching_playback_and_disconnect() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));
    let (base, log) = fake_google();
    std::env::set_var("MUSICCORE_GOOGLE_URL", &base);
    std::env::set_var("MUSICCORE_GOOGLE_CLIENT_ID", "test-client");

    let music = tmp.path().join("Music");
    std::fs::create_dir_all(&music).unwrap();
    std::fs::write(music.join("Blue Hour.wav"), wav(3000)).unwrap();
    // A different length, so the two files have different content ids (identical bytes = the same song).
    std::fs::write(music.join("Other Song.wav"), wav(3500)).unwrap();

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
    let events = Arc::new(Mutex::new(Vec::<String>::new()));
    let ev2 = events.clone();
    app.listen_any("musiccore://event", move |e| ev2.lock().unwrap().push(e.payload().to_string()));
    let seeks = Arc::new(Mutex::new(Vec::<String>::new()));
    let s2 = seeks.clone();
    app.listen_any("musiccore://youtube", move |e| s2.lock().unwrap().push(e.payload().to_string()));
    let wait = |what: &str, f: &dyn Fn() -> bool| {
        let t = Instant::now();
        while !f() {
            assert!(t.elapsed() < Duration::from_secs(10), "timed out waiting for {what}");
            std::thread::sleep(Duration::from_millis(30));
        }
    };

    assert!(ok("api_info", json!({}))["capabilities"].as_array().unwrap().contains(&json!("youtube")));
    let st = ok("youtube_status", json!({}));
    assert_eq!((st["configured"].clone(), st["signedIn"].clone()), (json!(true), json!(false)));

    // Sign-in: browser → Google → loopback redirect → code exchange with PKCE.
    let st = ok("youtube_sign_in", json!({}));
    assert_eq!(st["signedIn"], json!(true), "{st}");
    let r = ok("youtube_sync", json!({ "force": true }));
    assert_eq!((r["playlists"].clone(), r["videos"].clone()), (json!(2), json!(3)), "{r}");
    assert_eq!(ok("youtube_status", json!({}))["channel"], json!("Test Channel"));
    let pls = ok("youtube_playlists", json!({}));
    assert_eq!(pls.as_array().unwrap().iter().map(|p| p["id"].as_str().unwrap()).collect::<Vec<_>>(), ["LL", "PL1"]);
    assert_eq!(pls[0]["special"], json!("likes"));

    let vids = ok("youtube_playlist_tracks", json!({ "id": "PL1" }));
    let v = |i: usize| vids[i].clone();
    assert_eq!(v(0)["source"], json!("youtube"));
    assert!(v(0)["id"].as_i64().unwrap() < 0);
    assert_eq!(v(0)["youtube"]["videoId"], json!("aaaaaaaaaaa"));
    assert_eq!(v(2)["youtube"]["embeddable"], json!(false));

    // A local copy of "Blue Hour": suggested, then matched.
    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    ok("scan", json!({}));
    wait("scan", &|| ok("query_tracks", json!({ "query": {} }))["total"] == json!(2));
    let cands = ok("youtube_match_candidates", json!({ "trackId": v(1)["id"] }));
    assert_eq!(cands[0]["track"]["title"], json!("Blue Hour"), "{cands}");
    let local_blue = cands[0]["track"]["id"].clone();
    let m = ok("youtube_set_match", json!({ "trackId": v(1)["id"], "localTrackId": local_blue }));
    assert_eq!(m["youtube"]["matchedId"], local_blue);
    assert!(call("youtube_set_match", json!({ "trackId": local_blue, "localTrackId": local_blue })).is_err());

    // Without a visible YouTube player, video A is skipped for the local Blue Hour.
    ok("play_youtube_playlist", json!({ "id": "PL1" }));
    let st = ok("get_state", json!({}));
    assert_eq!(st["track"]["id"], local_blue, "{st}");
    assert_eq!(st["queueLength"], json!(2), "the locked video is left out");
    assert!(events.lock().unwrap().iter().any(|e| e.contains("youtubeHidden")));

    // The UI shows the player: the video is handed over to it.
    ok("youtube_set_ready", json!({ "ready": true }));
    ok("play_youtube_playlist", json!({ "id": "PL1", "startTrackId": v(0)["id"] }));
    let st = ok("get_state", json!({}));
    assert_eq!((st["track"]["source"].clone(), st["status"].clone()), (json!("youtube"), json!("playing")));
    ok("youtube_report", json!({ "videoId": "aaaaaaaaaaa", "report": { "kind": "playing", "positionMs": 1200 } }));
    let p = ok("get_state", json!({}))["positionMs"].as_u64().unwrap();
    assert!((1200..2500).contains(&p), "{p}");
    ok("seek", json!({ "positionMs": 2000 }));
    assert!(seeks.lock().unwrap().iter().any(|s| s.contains("\"seekMs\":2000")));
    ok("pause", json!({}));
    assert_eq!(ok("get_state", json!({}))["status"], json!("paused"));
    // Paused from the player's own button, then played again from there.
    ok("youtube_report", json!({ "videoId": "aaaaaaaaaaa", "report": { "kind": "playing", "positionMs": 2000 } }));
    assert_eq!(ok("get_state", json!({}))["status"], json!("playing"));
    // A late report about another video changes nothing.
    ok("youtube_report", json!({ "videoId": "zzzzzzzzzzz", "report": { "kind": "ended" } }));
    assert_eq!(ok("get_state", json!({}))["track"]["youtube"]["videoId"], json!("aaaaaaaaaaa"));

    // The window is hidden: YouTube may not play in the background.
    ok("youtube_set_ready", json!({ "ready": false }));
    assert_eq!(ok("get_state", json!({}))["status"], json!("paused"));
    ok("youtube_set_ready", json!({ "ready": true }));
    ok("play", json!({}));

    // The video ends: the matched local file plays next, in the audio engine.
    ok("youtube_report", json!({ "videoId": "aaaaaaaaaaa", "report": { "kind": "ended" } }));
    let st = ok("get_state", json!({}));
    assert_eq!(st["track"]["id"], local_blue, "{st}");
    assert_eq!(st["index"], json!(1));

    // A mixed local playlist: YouTube entries next to local songs.
    let pl = ok("create_playlist", json!({ "name": "Mixed" }));
    ok("add_to_playlist", json!({ "id": pl["id"], "trackIds": [v(0)["id"], local_blue] }));
    let items = ok("playlist_items", json!({ "id": pl["id"] }));
    assert_eq!((items[0]["kind"].clone(), items[0]["track"]["title"].clone()), (json!("youtube"), json!("Slow Rise")));

    // Disconnect: revoked at Google, all YouTube data gone, local data kept.
    ok("youtube_sign_out", json!({}));
    assert!(log.lock().unwrap().iter().any(|l| l.starts_with("POST /revoke") && l.contains("token=rt")));
    assert_eq!(ok("youtube_playlists", json!({})), json!([]));
    let items = ok("playlist_items", json!({ "id": pl["id"] }));
    assert_eq!(items.as_array().unwrap().len(), 1);
    assert_eq!(items[0]["kind"], json!("local"));
    let q = ok("queue_page", json!({ "offset": 0, "limit": 10 }));
    assert_eq!(q["total"], json!(1), "videos left the queue: {q}");
    assert_eq!(ok("youtube_status", json!({}))["signedIn"], json!(false));
    assert_eq!(ok("query_tracks", json!({ "query": {} }))["total"], json!(2));

    let log = log.lock().unwrap();
    assert!(log.iter().any(|l| l.contains("code_verifier=")), "PKCE verifier sent");
    assert!(!log.iter().any(|l| l.contains("music") || l.contains("Music")), "no local data sent to Google");
}
