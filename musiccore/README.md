# MusicCore

Music player module for FocusForest. Targets Windows and Android with shared code (Tauri 2, Rust and React).

**Status: Phase 4. Local library, queue, playlists, tags, EQ, sleep timer, lyrics, song recognition and YouTube playlists.**
Not yet built: Nextcloud sync (5), focus mode (6).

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

## Interface for FocusForest (v1.2.0)

```ts
import { getMusicCore, MusicPanel, isCompatible } from "musiccore";
const mc = getMusicCore();
await mc.playPlaylist(id); await mc.pause(); await mc.getNowPlaying();
mc.on("trackChanged", e => …); mc.on("paused", …); mc.on("ended", …);
```

v1.1.0 adds lyrics and recognition (`getLyrics`, `importLyrics`, `identifyTrack`, …). v1.2.0 adds YouTube
(`youtubeSignIn`, `youtubePlaylists`, `playYoutubePlaylist`, `youtubeSetMatch`, …, the `<YouTubeDock>` component,
`Track.youtube`). Only additions: code written for 1.0.0 keeps working.

Raw Tauri events: `musiccore://state` (full snapshot), `musiccore://event`, `musiccore://scan`, `musiccore://scan-done`,
`musiccore://youtube` (seek command for the player), `musiccore://youtube-sync`.

## Privacy

- No telemetry, no ads.
- Network use: LRCLIB (only with "Search lyrics online" on), AcoustID (only when the user clicks "Identify song"),
  and Google / YouTube (only after the user connects YouTube: sign-in, the YouTube Data API, the embedded player and
  thumbnails from `i.ytimg.com`). Requests carry a plain `MusicCore/<version>` user agent and no other personal data.
- Lyrics are copyrighted. MusicCore shows them only to the user and never shares or uploads them.
- No secrets in this repository. Client IDs come from environment variables; tokens are kept by the OS (see YouTube).
- `docs/PRIVACY.md` is a privacy policy draft to complete and publish (Google requires one for the sign-in).
