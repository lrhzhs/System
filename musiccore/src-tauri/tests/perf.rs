//! Memory and speed with a large library, through the whole plugin (not run by default).
//!
//!   cargo test --release -p musiccore-standalone --test perf -- --ignored --nocapture
//!
//! `MUSICCORE_PERF_TRACKS` sets the library size (default 20000). Linux only (reads /proc/self).
//! Numbers are for the Rust side; the webview's memory comes on top.

use std::time::{Duration, Instant};

use serde_json::{json, Value};
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::Arc;
use tauri::test::{get_ipc_response, mock_builder, INVOKE_KEY};
use tauri::webview::InvokeRequest;

use tauri::{ipc::CallbackFn, Listener, WebviewWindowBuilder};

/// Silent 8 kHz mono WAV with a RIFF INFO tag (title, artist, album, track number).
fn tagged_wav(title: &str, artist: &str, album: &str, track: u32, ms: u32) -> Vec<u8> {
    let sub = |id: &[u8; 4], text: &str| {
        let mut d = text.as_bytes().to_vec();
        d.push(0);
        let mut v = id.to_vec();
        v.extend_from_slice(&(d.len() as u32).to_le_bytes());
        if d.len() % 2 == 1 {
            d.push(0);
        }
        v.extend_from_slice(&d);
        v
    };
    let mut info = b"INFO".to_vec();
    info.extend(sub(b"INAM", title));
    info.extend(sub(b"IART", artist));
    info.extend(sub(b"IPRD", album));
    info.extend(sub(b"IPRT", &track.to_string()));
    let n = 8000 * ms / 1000;
    let mut fmt = b"fmt ".to_vec();
    fmt.extend_from_slice(&16u32.to_le_bytes());
    fmt.extend_from_slice(&1u16.to_le_bytes());
    fmt.extend_from_slice(&1u16.to_le_bytes());
    fmt.extend_from_slice(&8000u32.to_le_bytes());
    fmt.extend_from_slice(&16000u32.to_le_bytes());
    fmt.extend_from_slice(&2u16.to_le_bytes());
    fmt.extend_from_slice(&16u16.to_le_bytes());
    let mut body = b"WAVE".to_vec();
    body.extend(fmt);
    body.extend_from_slice(b"LIST");
    body.extend_from_slice(&(info.len() as u32).to_le_bytes());
    body.extend(info);
    body.extend_from_slice(b"data");
    body.extend_from_slice(&(n * 2).to_le_bytes());
    body.resize(body.len() + (n * 2) as usize, 0);
    let mut v = b"RIFF".to_vec();
    v.extend_from_slice(&(body.len() as u32).to_le_bytes());
    v.extend(body);
    v
}

fn proc_kb(field: &str) -> u64 {
    let s = std::fs::read_to_string("/proc/self/status").unwrap();
    s.lines().find(|l| l.starts_with(field)).and_then(|l| l.split_whitespace().nth(1)).and_then(|v| v.parse().ok()).unwrap_or(0)
}
fn rss_mb() -> f64 {
    proc_kb("VmRSS:") as f64 / 1024.0
}
fn peak_mb() -> f64 {
    proc_kb("VmHWM:") as f64 / 1024.0
}
/// CPU time of this process (user + system) in ms.
fn cpu_ms() -> u64 {
    let s = std::fs::read_to_string("/proc/self/stat").unwrap();
    let rest = &s[s.rfind(')').unwrap() + 2..];
    let f: Vec<&str> = rest.split_whitespace().collect();
    let tick = 100; // USER_HZ on Linux
    (f[11].parse::<u64>().unwrap() + f[12].parse::<u64>().unwrap()) * 1000 / tick
}

#[test]
#[ignore]
fn large_library() {
    let n: usize = std::env::var("MUSICCORE_PERF_TRACKS").ok().and_then(|v| v.parse().ok()).unwrap_or(20_000);
    let tmp = tempfile::tempdir().unwrap();
    std::env::set_var("XDG_DATA_HOME", tmp.path().join("data"));
    std::env::set_var("XDG_CACHE_HOME", tmp.path().join("cache"));
    std::env::set_var("HOME", tmp.path());
    std::env::set_var("ALSA_CONFIG_PATH", tmp.path().join("no-alsa.conf"));

    // Artist/Album/NN Title.wav: 20 songs per album, 5 albums per artist.
    let music = tmp.path().join("Music");
    let t = Instant::now();
    for i in 0..n {
        let (artist, album, no) = (i / 100, i / 20, i % 20 + 1);
        let dir = music.join(format!("Artist {artist}")).join(format!("Album {album}"));
        if no == 1 {
            std::fs::create_dir_all(&dir).unwrap();
        }
        let title = format!("Song {i} {}", ["Blue", "Night", "Slow", "River", "Aurora"][i % 5]);
        std::fs::write(
            dir.join(format!("{no:02} {title}.wav")),
            tagged_wav(&title, &format!("Artist {artist}"), &format!("Album {album}"), no as u32, 200),
        )
        .unwrap();
    }
    println!("generated {n} files in {:.1} s", t.elapsed().as_secs_f64());

    let rss0 = rss_mb();
    let app = mock_builder().plugin(tauri_plugin_musiccore::init()).build(tauri::generate_context!(test = true)).unwrap();
    let w = WebviewWindowBuilder::new(&app, "main", Default::default()).build().unwrap();
    let call = |cmd: &str, body: Value| -> Value {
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
        .unwrap_or_else(|e| panic!("{cmd}: {e:?}"))
        .deserialize::<Value>()
        .unwrap()
    };
    let timed = |label: &str, f: &dyn Fn() -> Value| -> Value {
        let t = Instant::now();
        let v = f();
        println!("{label:<34} {:>8.1} ms", t.elapsed().as_secs_f64() * 1000.0);
        v
    };
    let done = Arc::new(AtomicU32::new(0));
    let d2 = done.clone();
    app.listen_any("musiccore://scan-done", move |_| {
        d2.fetch_add(1, Ordering::SeqCst);
    });
    let wait_scans = |k: u32| {
        let t = Instant::now();
        while done.load(Ordering::SeqCst) < k {
            assert!(t.elapsed() < Duration::from_secs(900), "scan too slow");
            std::thread::sleep(Duration::from_millis(20));
        }
    };
    call("get_state", json!({}));
    let rss_start = rss_mb();
    println!("plugin started: +{:.1} MB (RSS {rss_start:.1} MB)", rss_start - rss0);

    let cpu0 = cpu_ms();
    let t = Instant::now();
    call("add_folder", json!({ "path": music.to_string_lossy() }));
    call("scan", json!({}));
    wait_scans(1);
    let scan_s = t.elapsed().as_secs_f64();
    println!("scan {n} files: {scan_s:.1} s ({:.0} files/s), CPU {:.1} s", n as f64 / scan_s, (cpu_ms() - cpu0) as f64 / 1000.0);
    println!("after scan: RSS {:.1} MB, peak {:.1} MB", rss_mb(), peak_mb());

    let page = timed("first page (200, by title)", &|| call("query_tracks", json!({ "query": { "sort": "title", "limit": 200 } })));
    assert_eq!(page["total"].as_u64().unwrap(), n as u64);
    timed("page at offset 15000", &|| call("query_tracks", json!({ "query": { "sort": "artist", "offset": 15000, "limit": 200 } })));
    let s = timed("search \"aurora\"", &|| call("query_tracks", json!({ "query": { "search": "aurora", "limit": 200 } })));
    assert_eq!(s["total"].as_u64().unwrap(), (n / 5) as u64);
    let albums = timed("albums", &|| call("list_albums", json!({ "search": "" })));
    let artists = timed("artists", &|| call("list_artists", json!({ "search": "" })));
    println!("  ({} albums, {} artists)", albums.as_array().unwrap().len(), artists.as_array().unwrap().len());
    timed("play whole library (queue)", &|| call("play_query", json!({ "query": {}, "startIndex": 0, "shuffle": true })));
    timed("queue page", &|| call("queue_page", json!({ "offset": 10000, "limit": 100 })));
    timed("rescan (nothing changed)", &|| {
        call("scan", json!({}));
        wait_scans(2);
        Value::Null
    });
    println!("with {n}-song queue: RSS {:.1} MB, peak {:.1} MB", rss_mb(), peak_mb());

    call("pause", json!({}));
    std::thread::sleep(Duration::from_millis(500));
    let (c, t) = (cpu_ms(), Instant::now());
    std::thread::sleep(Duration::from_secs(10));
    println!("idle (paused) CPU: {:.2} %", (cpu_ms() - c) as f64 / t.elapsed().as_millis() as f64 * 100.0);
    println!("final: RSS {:.1} MB (plugin share ≈ {:.1} MB), peak {:.1} MB", rss_mb(), rss_mb() - rss0, peak_mb());
}
