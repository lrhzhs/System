# MusicCore

Music player module for FocusForest. Targets Windows and Android with shared code (Tauri 2, Rust and React).

**Status: Phase 2. Local library, queue, playlists, tags, EQ and sleep timer.**
Not yet built: lyrics (Phase 3), YouTube (4), Nextcloud sync (5), focus mode (6).

## Layout

```
crates/musiccore-core          platform-free Rust: SQLite library, scanner, tags, covers, queue, EQ
crates/tauri-plugin-musiccore  Tauri plugin: commands, player, audio engines, media keys
  src/engine/desktop.rs          rodio engine (gapless, EQ), Windows/Linux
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

## Interface for FocusForest (v1.0.0)

```ts
import { getMusicCore, MusicPanel, isCompatible } from "musiccore";
const mc = getMusicCore();
await mc.playPlaylist(id); await mc.pause(); await mc.getNowPlaying();
mc.on("trackChanged", e => …); mc.on("paused", …); mc.on("ended", …);
```

Raw Tauri events: `musiccore://state` (full snapshot), `musiccore://event`, `musiccore://scan`, `musiccore://scan-done`.

## Privacy

- No telemetry, no ads, no network access in Phase 2.
- No secrets in this repository. Later phases read client IDs from environment variables and keep tokens in the OS keystore.
