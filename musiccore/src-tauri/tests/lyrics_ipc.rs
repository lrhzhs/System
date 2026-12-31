//! Lyrics and song recognition through the IPC layer, with a local stand-in for
//! LRCLIB and AcoustID (no real network).

use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};

use serde_json::{json, Value};
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;
use tauri::{ipc::CallbackFn, WebviewWindowBuilder};

/// Mono 16-bit WAV at 11025 Hz. `tune` adds changing tones so the song has a real fingerprint.
fn wav(ms: u32, tune: bool) -> Vec<u8> {
    let rate = 11025u32;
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
    for i in 0..n {
        let t = i as f64 / rate as f64;
        let s = if tune {
            let f1 = 220.0 + 110.0 * (t / 2.0).floor();
            let f2 = 330.0 + 55.0 * (t / 3.0).floor();
            0.4 * (2.0 * std::f64::consts::PI * f1 * t).sin() + 0.3 * (2.0 * std::f64::consts::PI * f2 * t).sin()
        } else {
            0.0
        };
        v.extend_from_slice(&((s * 20000.0) as i16).to_le_bytes());
    }
    v
}

const SYNCED: &str = "[00:01.00]First line\\n[00:03.50]Second line";

/// Answers like LRCLIB and AcoustID do; logs every request line (and form body).
fn fake_services() -> (String, Arc<Mutex<Vec<String>>>) {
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
            // Spaces may arrive as %20 or +: compare one way.
            let line = format!("{} {}", first.trim(), String::from_utf8_lossy(&body)).replace("%20", "+");
            log2.lock().unwrap().push(line.clone());
            let (status, reply) = if line.starts_with("GET /api/search?track_name=Blue+Hour") {
                (200, format!(r#"[{{"trackName":"Blue Hour","artistName":"","duration":4.0,"syncedLyrics":"{SYNCED}"}}]"#))
            } else if line.starts_with("GET /api/get?track_name=Tidal+Lock&artist_name=Kepler+Trio") {
                (200, format!(r#"{{"trackName":"Tidal Lock","artistName":"Kepler Trio","duration":30,"syncedLyrics":"{SYNCED}"}}"#))
            } else if line.starts_with("GET /api/get") {
                (404, r#"{"code":404}"#.to_string())
            } else if line.starts_with("GET /api/search") {
                (200, "[]".to_string())
            } else if line.starts_with("POST /v2/lookup") {
                let ok = line.contains("client=TESTKEY") && line.contains("duration=30") && line.contains("fingerprint=AQA");
                let reply = if ok {
                    r#"{"status":"ok","results":[{"id":"x","score":0.93,"recordings":[{"id":"mbid-7","title":"Tidal Lock",
                        "artists":[{"name":"Kepler Trio"}],"releasegroups":[{"title":"Orbit","type":"Album"}]}]}]}"#
                } else {
                    r#"{"status":"error","error":{"code":4,"message":"bad request"}}"#
                };
                (200, reply.to_string())
            } else {
                (500, "{}".to_string())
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
fn lyrics_sources_offsets_and_recognition() {
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));
    let (base, log) = fake_services();
    std::env::set_var("MUSICCORE_LRCLIB_URL", &base);
    std::env::set_var("MUSICCORE_ACOUSTID_URL", &base);
    std::env::set_var("MUSICCORE_ACOUSTID_KEY", "TESTKEY");

    let music = tmp.path().join("Music");
    std::fs::create_dir_all(&music).unwrap();
    std::fs::write(music.join("Blue Hour.wav"), wav(4000, false)).unwrap();
    std::fs::write(music.join("Mystery.wav"), wav(2000, false)).unwrap();
    std::fs::write(music.join("Mystery.lrc"), "[ti:Mystery]\n[00:00.50]From the lrc file\n").unwrap();
    std::fs::write(music.join("track07.wav"), wav(30_000, true)).unwrap();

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
    let requests = || log.lock().unwrap().len();

    assert_eq!(ok("api_info", json!({}))["apiVersion"], tauri_plugin_musiccore::API_VERSION);
    ok("add_folder", json!({ "path": music.to_string_lossy() }));
    ok("scan", json!({}));
    let id_of = |title: &str| -> i64 {
        for _ in 0..200 {
            let p = ok("query_tracks", json!({ "query": { "search": title } }));
            if let Some(id) = p["items"][0]["id"].as_i64() {
                return id;
            }
            std::thread::sleep(std::time::Duration::from_millis(25));
        }
        panic!("{title} not scanned")
    };
    let blue = id_of("blue hour");
    let mystery = id_of("mystery");
    let seven = id_of("track07");

    // .lrc next to the song: found offline, no request.
    let ms = ok("query_tracks", json!({ "query": { "search": "mystery" } }));
    assert_eq!(ms["items"][0]["hasLyrics"], true, "the scanner notices the .lrc file");
    let l = ok("get_lyrics", json!({ "trackId": mystery }));
    assert_eq!(l["source"], "sidecar");
    assert_eq!(l["lines"][0], json!({ "timeMs": 500, "text": "From the lrc file" }));
    assert_eq!(requests(), 0);

    // No artist known: LRCLIB search by title, length must match.
    let l = ok("get_lyrics", json!({ "trackId": blue }));
    assert_eq!(l["source"], "lrclib", "{:?}", log.lock().unwrap());
    assert_eq!(l["synced"], true);
    assert_eq!(l["lines"][1]["timeMs"], 3500);
    assert_eq!(requests(), 1);
    // Cached now: no new request, and the song shows as having lyrics.
    ok("get_lyrics", json!({ "trackId": blue }));
    assert_eq!(requests(), 1);
    assert_eq!(ok("get_tracks", json!({ "ids": [blue] }))[0]["hasLyrics"], true);

    // Timing correction.
    ok("set_lyrics_offset", json!({ "trackId": blue, "offsetMs": 750 }));
    assert_eq!(ok("get_lyrics", json!({ "trackId": blue }))["offsetMs"], 750);

    // Imported lyrics win; the user can still switch back, and remove them.
    let l = ok("import_lyrics", json!({ "trackId": blue, "text": "My own words\nline two" }));
    assert_eq!(l["source"], "imported");
    assert_eq!(l["synced"], false);
    assert_eq!(l["available"], json!(["imported", "lrclib"]));
    assert_eq!(ok("set_lyrics_source", json!({ "trackId": blue, "source": "lrclib" }))["source"], "lrclib");
    assert_eq!(ok("remove_lyrics", json!({ "trackId": blue, "source": "imported" }))["available"], json!(["lrclib"]));
    assert!(call("import_lyrics", json!({ "trackId": blue, "text": "  \n " })).is_err());
    assert!(call("remove_lyrics", json!({ "trackId": mystery, "source": "sidecar" })).is_err(), "files are never changed");

    // Removed LRCLIB lyrics stay removed until the user asks again.
    assert!(ok("remove_lyrics", json!({ "trackId": blue, "source": "lrclib" })).is_null());
    assert!(ok("get_lyrics", json!({ "trackId": blue })).is_null());
    assert_eq!(requests(), 1);
    assert_eq!(ok("refresh_lyrics", json!({ "trackId": blue }))["source"], "lrclib");
    assert_eq!(requests(), 2);

    // Nothing anywhere: the miss is remembered.
    assert!(ok("get_lyrics", json!({ "trackId": seven })).is_null());
    let after_miss = requests();
    assert!(ok("get_lyrics", json!({ "trackId": seven })).is_null());
    assert_eq!(requests(), after_miss);

    // Online lookups can be switched off.
    let mut s = ok("get_lyrics_settings", json!({}));
    assert_eq!(s["online"], true);
    assert_eq!(s["builtinAcoustidKey"], true);
    s["online"] = json!(false);
    ok("set_lyrics_settings", json!({ "settings": s }));
    assert!(ok("refresh_lyrics", json!({ "trackId": seven })).is_null());
    assert_eq!(requests(), after_miss, "no request while switched off");
    s["online"] = json!(true);
    ok("set_lyrics_settings", json!({ "settings": s }));

    // Recognition: fingerprint → AcoustID → apply → LRCLIB finds it under its real name.
    let id = ok("identify_track", json!({ "trackId": seven }));
    let c = &id["candidates"][0];
    assert_eq!(c["title"], "Tidal Lock");
    assert_eq!(c["album"], "Orbit");
    assert_eq!(c["recordingId"], "mbid-7");
    let t = ok("apply_identity", json!({ "trackId": seven, "candidate": c }));
    assert_eq!(t["title"], "Tidal Lock");
    assert_eq!(t["artist"], "Kepler Trio");
    assert_eq!(ok("query_tracks", json!({ "query": { "search": "orbit" } }))["total"], 1);
    let l = ok("get_lyrics", json!({ "trackId": seven }));
    assert_eq!(l["source"], "lrclib");
    assert!(log.lock().unwrap().iter().any(|r| r.starts_with("GET /api/get?track_name=Tidal+Lock&artist_name=Kepler+Trio")));

    // Transcription is off unless the user switches it on.
    let e = call("transcribe_lyrics", json!({ "trackId": blue })).unwrap_err();
    assert!(e.as_str().unwrap().contains("switched off"), "{e}");
}
