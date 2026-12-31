# MusicCore

Music player module for FocusForest. Targets Windows and Android with shared code (Tauri 2, Rust and React).

**Status: all eight phases done (not yet tried on a real Windows PC or Android phone). Local library, queue, playlists, tags, EQ, sleep timer, lyrics, song recognition, YouTube playlists,
Nextcloud sync between devices and focus mode for FocusForest's timer.**

## Documentation

| For | Read |
|---|---|
| Users | [docs/USER_GUIDE.md](docs/USER_GUIDE.md) · [docs/BENUTZERHANDBUCH.md](docs/BENUTZERHANDBUCH.md) |
| FocusForest's owner | [docs/FOCUSFOREST_CHANGES.md](docs/FOCUSFOREST_CHANGES.md) (what to change) · [docs/MIGRATION.md](docs/MIGRATION.md) (replacing `VideoPanel`, step by step) |
| Developers | [docs/API.md](docs/API.md) (interface 1.4.0) · [docs/PACKAGING.md](docs/PACKAGING.md) · [docs/PERFORMANCE.md](docs/PERFORMANCE.md) |
| Privacy | [docs/PRIVACY.md](docs/PRIVACY.md) |

## Layout

```
crates/musiccore-core          platform-free Rust: SQLite library, scanner, tags, covers, queue, EQ,
                                 LRC parser, LRCLIB and AcoustID clients, Chromaprint fingerprints,
                                 YouTube Data API client, Google OAuth token calls, YouTube tables
crates/tauri-plugin-musiccore  Tauri plugin: commands, player, audio engines, media keys
  src/engine/desktop.rs          rodio engine (gapless, EQ), Windows/Linux
  src/transcribe.rs              optional faster-whisper run (desktop only)
  src/youtube.rs                 Google sign-in (desktop browser / Android Play services), sync
  android/                       Kotlin: Media3 ExoPlayer in a MediaSessionService
src/api                        typed TypeScript client: the versioned interface for FocusForest
src/ui                         React UI (MusicPanel), styles.css
src-tauri                      small standalone app around the plugin (development and testing)
docs/FOCUSFOREST_CHANGES.md    what FocusForest changes to host MusicCore
docs/PRIVACY.md                privacy policy draft (needed for Google's consent screen)
```

## Run and test

```
npm install
npm run tauri dev               # standalone window
cargo test --workspace          # Rust unit and IPC tests
npm run typecheck
npm test                        # TypeScript unit tests (vitest)
```

Performance check with a large library (see `docs/PERFORMANCE.md`):
`cargo test --release -p musiccore-standalone --test perf -- --ignored --nocapture`.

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

## YouTube

Sign in with Google, see your playlists and liked videos, play them, and link videos to local files.

- **Read-only**: the only scope is `youtube.readonly`. MusicCore never changes anything on YouTube.
- **Official player only**: videos play in YouTube's embedded player (`youtube-nocookie.com`), which stays
  visible (356×200, full width on phones). Nothing is downloaded or extracted, and videos do not play in the
  background: when the window is hidden, a playing video pauses and the queue skips to the next local song.
  Videos whose owner forbids embedding are marked "YouTube only" and skipped.
- **Local and YouTube are always marked**: a red YOUTUBE chip, a blue LOCAL chip, "⇄ LOCAL" for a video linked to a local file.
- **Link to a local file**: for songs you own legally. The file then plays instead of the video, offline too.
  "Find local files" links the clear matches of a playlist automatically (title, artist and length).
- **Sign-in**: Windows and other desktops use the system browser (OAuth with PKCE, loopback address). On Windows the
  refresh token is kept in Windows Credential Manager; elsewhere on desktop only in memory. On Android,
  Google Play services handles the sign-in; the app keeps no token.
- **YouTube API rules**: data not refreshed for 30 days is deleted (a refresh happens after 20 days, once a day at most in
  the background). "Disconnect" revokes access at Google and deletes every YouTube record.
- **Setup**: needs a Google Cloud project, see `docs/FOCUSFOREST_CHANGES.md` §5. Client ID and secret come from
  `MUSICCORE_GOOGLE_CLIENT_ID` / `MUSICCORE_GOOGLE_CLIENT_SECRET` (build or run time), never from this repository.

## Sync between PC and phone (Nextcloud)

Through the user's own Nextcloud, with the account FocusForest already uses for its sync (WebDAV, app password).

- **What travels**: playlists, favorites, play counts, lyrics fixes (timing, chosen source, imported lyrics), song details
  accepted from recognition, the equalizer and "Search lyrics online". Also each device's library index (title, artist,
  album, length, size of each song), so a playlist can say "on Pixel" for a song this device lacks.
- **Where**: a folder `musiccore/` next to FocusForest's `focusforest-sync.json`: `state.json` (the shared data),
  `devices/<id>.json` (library indexes), and `files/` only if uploading is on.
- **Conflicts**: merged record by record. When two devices changed the same thing since they last synced, the later change
  wins and the sync log (Settings → Sync) says which device's version was kept. Play counts are counted per device and
  added up, so they never conflict. Deletions travel for 90 days. Songs are recognised by their content; a copy with other
  tags is found by title, artist and length.
- **Music files** are never uploaded unless "Also upload music files" is turned on (songs in playlists and favorites only).
  Other devices download them only on "Download missing" in a playlist. "Delete uploaded music" removes them again.
- **When**: about 10 s after start, 30 s after a change, every 15 minutes if another device changed something (one small
  request), and on "Sync now". No background service.
- **App password**: Windows Credential Manager, Android Keystore (AES key in the Keystore, only the ciphertext in the
  app's private storage); elsewhere in memory only. Never in the database or in this repository. `https://` is required
  except for addresses in the home network.

## Focus mode

FocusForest reports its timer (focus, review, short break, long break, paused, stopped) with `useFocusSession`
or `createFocusBridge`; each session type has a rule chosen in Settings → Focus mode: play a playlist (a fixed
one or the last used in that type), keep playing, play quieter, pause, or do nothing. Volume changes fade. A volume the user sets
by hand wins. The last playlist per session type is remembered, and the rules sync with the other settings.
Code: `crates/tauri-plugin-musiccore/src/focus.rs`, `src/api/focus.ts`, `src/ui/FocusSection.tsx`.

## Interface for FocusForest (v1.4.0)

MusicCore runs inside FocusForest's process as a Tauri plugin, so the interface is a shared module (this package's
TypeScript client plus the plugin's commands and events), not a local network API: no port is opened, nothing else
on the machine can control the music.

```ts
import { getMusicCore, MusicPanel, isCompatible } from "musiccore";
const mc = getMusicCore();
await mc.playPlaylist(id); await mc.pause(); await mc.getNowPlaying();
mc.on("trackChanged", e => …); mc.on("paused", …); mc.on("ended", …);
```

v1.1.0 adds lyrics and recognition (`getLyrics`, `importLyrics`, `identifyTrack`, …). v1.2.0 adds YouTube
(`youtubeSignIn`, `youtubePlaylists`, `playYoutubePlaylist`, `youtubeSetMatch`, …, the `<YouTubeDock>` component,
`Track.youtube`). v1.3.0 adds Nextcloud sync (`syncSetAccount`, `syncStatus`, `syncNow`, `syncLog`, `syncMissing`,
`syncDownloadMissing`, …, the `sync` and `syncTransfer` events, `PlaylistItem.hint`). v1.4.0 adds focus mode
(`focusSessionStart/Pause/Resume/End`, `focusStatus`, `focusSettings`, `setFocusSettings`, the `focus` event,
`useFocusSession`, `createFocusBridge`). Only additions: code written for 1.0.0
keeps working.

Raw Tauri events: `musiccore://state` (full snapshot), `musiccore://event`, `musiccore://scan`, `musiccore://scan-done`,
`musiccore://youtube` (seek command for the player), `musiccore://youtube-sync`, `musiccore://sync`, `musiccore://sync-transfer`, `musiccore://focus`.

## Privacy

- No telemetry, no ads.
- Network use: LRCLIB (only with "Search lyrics online" on), AcoustID (only when the user clicks "Identify song"),
  and Google / YouTube (only after the user connects YouTube: sign-in, the YouTube Data API, the embedded player and
  thumbnails from `i.ytimg.com`), and the user's own Nextcloud (only after sync is set up). Requests carry a plain `MusicCore/<version>` user agent and no other personal data.
- Lyrics are copyrighted. MusicCore shows them only to the user and never shares or uploads them.
- No secrets in this repository. Client IDs come from environment variables; tokens are kept by the OS (see YouTube).
- `docs/PRIVACY.md` is a privacy policy draft to complete and publish (Google requires one for the sign-in).
