# Performance check (Phase 7)

Measured on 2026-12-04 in a Linux container (x86-64, release build), because Windows and Android devices were not
available. Windows and Android will differ in absolute numbers (slower disks on phones, NTFS), but the shape should hold:
what grows with the library and what does not.

## Rust side (plugin, database, player)

`src-tauri/tests/perf.rs` builds a library of **20,000 songs** (1,000 albums, 200 artists; tagged WAV files) and drives
the plugin through its real commands. Run it with:

```
cargo test --release -p musiccore-standalone --test perf -- --ignored --nocapture
MUSICCORE_PERF_TRACKS=50000 cargo test --release …   # another size
```

| | Result |
|---|---|
| Plugin started (database open, player, threads) | +5.9 MB |
| Scan of 20,000 new files | 1.9 s (~10,600 files/s), 1.6 s CPU |
| Memory after the scan | +7.4 MB over the empty process; peak +9.3 MB |
| Rescan, nothing changed | 81 ms |
| First page of songs (200, by title) | 4.5 ms |
| Page at offset 15,000 (by artist) | 59 ms |
| Search ("aurora", 4,000 hits) | 18 ms |
| Album list (1,000) / artist list (200) | 21 ms / 10 ms |
| Play the whole library (20,000-song queue) | 23 ms |
| Memory with the 20,000-song queue | **+13.7 MB** over the empty process (27.5 MB total, test harness included) |
| CPU while paused | 0.00 % (10 s sampled) |

Lazy loading means the UI asks for 200 songs at a time and only for what is on screen. The full library never sits in memory.
Album art is cached on disk as small thumbnails (`<cache>/musiccore/covers`) and loaded only when a cover scrolls into
view. There are no background services: nothing runs while paused, except the
Nextcloud sync timer when sync is set up (one check every 15 minutes, plus 30 s after a change; a check without changes
is a single small request).

### Fixed during this check

- **Playing a very long queue** built the details of every song in it for the audio engine at once: +34 MB and 147 ms
  for 20,000 songs, and the memory grew again each time. The engine now gets a window of the queue (20 songs back, 250
  ahead); the next window is loaded when one ends. Starting the 20,000-song queue now adds 0.9 MB and takes 23 ms, and
  repeating it adds nothing. Cost: playback across a window edge is not gapless (a few milliseconds of silence, once every ~250 songs). `src-tauri/tests/window_ipc.rs` plays 600
  songs through the real audio engine and checks that every song plays once, in order.

## UI (webview)

Measured in Chromium with a mocked backend and the same 20,000-song library (`JSHeapUsedSize` after garbage
collection, DOM node count):

| View | JS heap | DOM nodes |
|---|---|---|
| Songs, first screen | 2.9 MB | 703 |
| Songs, after scrolling 3,000 rows / at the end | 5.0 / 4.9 MB | 879 / 679 |
| Albums (1,000) | 4.8 MB | 568 |
| Artists (200) | 4.6 MB | 352 |
| Queue (20,000) | 5.2 MB | 861 |

### Fixed during this check

- **Albums view** rendered every album at once: 8,252 DOM nodes and 8.0 MB for 1,000 albums, growing with the
  library. It is now a virtual grid like the song list: 568 nodes, 4.8 MB, the same for any library size.

## Not measured

- **Windows and Android devices.** The numbers above need confirming on real hardware, above all scan speed on a
  phone and memory of the Android player service (ExoPlayer).
- **The webview process itself.** Inside FocusForest, MusicCore adds no webview or window of its own: it renders in
  FocusForest's page. Only its JS heap (above) and the Rust side are extra.
- **Libraries with real covers.** WAV test files have no artwork. Thumbnails are generated once per album and stored
  on disk, so memory should not change; the first scroll through the album view creates them.
