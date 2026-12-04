# MusicCore

Music player module for FocusForest. Targets Windows and Android with shared code (Tauri 2, Rust and React).

**Status: Phase 3. Local library, queue, playlists, tags, EQ, sleep timer, lyrics and song recognition.**
Not yet built: YouTube (Phase 4), Nextcloud sync (5), focus mode (6).

## Layout

```
crates/musiccore-core          platform-free Rust: SQLite library, scanner, tags, covers, queue, EQ,
                                 LRC parser, LRCLIB and AcoustID clients, Chromaprint fingerprints
crates/tauri-plugin-musiccore  Tauri plugin: commands, player, audio engines, media keys
  src/engine/desktop.rs          rodio engine (gapless, EQ), Windows/Linux
  src/transcribe.rs              optional faster-whisper run (desktop only)
  android/                       Kotlin: Media3 ExoPlayer in a MediaSessionService
src/api                        typed TypeScript client: the versioned interface for FocusForest
src/ui                         React UI (MusicPanel), styles.css
src-tauri                      small standalone app around the plugin (development and testing)
docs/FOCUSFOREST_CHANGES.md    what FocusForest changes to host MusicCore
```

## Run and test

```
npm install
npm run tauri dev               # standalone window
cargo test --workspace          # Rust unit and IPC tests
npm run typecheck
```

On Linux, the standalone app needs the usual Tauri system packages (WebKitGTK and so on).

## How it stays light

- **Songs list**: loaded in pages of 100 and drawn as a virtual list. At most 800 songs are held in the page.
- **Covers**: 256 px thumbnails, made once per album and cached on disk.
- **Scans**: only changed files are read again (file size and modification time).
- **No idle work**: no background service runs while nothing plays. The position display only updates while the window is visible.
- **Lyrics**: an LRCLIB answer (or "nothing found", retried after 7 days) is cached, so a song is looked up at most once.
- **Recognition and transcription** run only when the user asks for them, for one song at a time.

## Lyrics

Sources, best first: lyrics the user imported (file or pasted), then synced lyrics from the music file's tags,
an `.lrc` file next to the song, LRCLIB, faster-whisper; then plain (unsynced) text in the same order.
The user can pick another source and shift the timing per song (−/+ 0.25 s). Music files are never changed.

- **Search online** (LRCLIB, lrclib.net): free, no key. Sends title, artist, album and length. Can be switched off in the settings.
- **Identify song**: a Chromaprint fingerprint of the first two minutes goes to AcoustID; the details come from MusicBrainz.
  Needs an AcoustID application key (free for non-commercial use): entered in the settings, or built in
  through the environment variable `MUSICCORE_ACOUSTID_KEY` at build time (also read at run time). Never in this repository.
- **Transcribe** (desktop, optional, off by default): runs an installed `whisper-ctranslate2`
  (`pip install whisper-ctranslate2`) at low priority. The command, model and language are settings.

## Interface for FocusForest (v1.1.0)

```ts
import { getMusicCore, MusicPanel, isCompatible } from "musiccore";
const mc = getMusicCore();
await mc.playPlaylist(id); await mc.pause(); await mc.getNowPlaying();
mc.on("trackChanged", e => …); mc.on("paused", …); mc.on("ended", …);
```

v1.1.0 adds lyrics and recognition (`getLyrics`, `importLyrics`, `identifyTrack`, …); everything from v1.0.0 is unchanged.

Raw Tauri events: `musiccore://state` (full snapshot), `musiccore://event`, `musiccore://scan`, `musiccore://scan-done`.

## Privacy

- No telemetry, no ads.
- Network use so far: LRCLIB (only with "Search lyrics online" on) and AcoustID (only when the user clicks "Identify song"). Requests carry a plain `MusicCore/<version>` user agent and no personal data.
- Lyrics are copyrighted. MusicCore shows them only to the user and never shares or uploads them.
- No secrets in this repository. Later phases read client IDs from environment variables and keep tokens in the OS keystore.
