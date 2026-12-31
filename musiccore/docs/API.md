# MusicCore API reference (interface 1.8.0)

Everything a host app (FocusForest) uses comes from the package's entry point:

```ts
import {
  getMusicCore, MusicCore, isCompatible, MUSICCORE_API_VERSION,   // client
  MusicPanel, YouTubeDock,                                          // UI
  useFocusSession, createFocusBridge,                               // timer → focus mode
  setLanguage, getLanguage, coverUrl, currentPosition,              // helpers
} from "musiccore";
import "musiccore/styles.css";
```

Types are exported too (`Track`, `PlayerSnapshot`, `FocusSettings`, …; see `src/api/types.ts`, every field is documented there).

The client is a thin layer over the plugin's Tauri commands (`plugin:musiccore|<name>`). Every method returns a
promise; errors reject with a string. Nothing in the API blocks the UI: scans, sync and downloads run in the background
and report through events.

## Versioning

- `MUSICCORE_API_VERSION` (client) and `(await mc.info()).apiVersion` (plugin) follow `MAJOR.MINOR.PATCH`.
- Minor versions only add commands, fields, events and capabilities. Major versions may break; there has been none.
- `isCompatible(required, actual)`: same major and `actual.minor >= required.minor`.
- `info().capabilities` lists what this build and platform can do: `library playlists queue shuffle repeat eq
  sleepTimer gapless events lyrics identify youtube sync focus`, plus `transcribe` (desktop) and `mediaControls`
  (desktop and Android).

| Version | Phase | Added |
|---|---|---|
| 1.0.0 | 2 | Library, folders, scan, queue, playlists, transport, EQ, sleep timer, events, `MusicPanel` |
| 1.1.0 | 3 | Lyrics (embedded, .lrc, LRCLIB, import, offset), song recognition, Whisper transcription |
| 1.2.0 | 4 | YouTube: sign-in, playlists, playback in the official player (`YouTubeDock`), matching to local files |
| 1.3.0 | 5 | Nextcloud sync of playlists, favorites, play counts, settings; optional music-file upload/download |
| 1.4.0 | 6 | Focus mode: session reports, rules per session type, `useFocusSession`, `focus` event |
| 1.8.0 | – | Autoplay: `setAutoplay(on)`, `PlayerSnapshot.autoplay` (on by default): when the queue runs out with repeat off, similar songs are appended and play on (also on "next" at the last song) |
| 1.7.0 | – | Start tab: `home`, `mixTracks`, `playMix`; YouTube: `youtubeSearch`, `youtubeSetClient` (own Google client on desktop), `youtubeAppIdentity`; `YtStatus.canSetClient/customClient` |
| 1.6.0 | – | Sync: copy all songs (`copyAll`, `fromOtherDevices`); other devices' players: `remoteDevices`, `remoteWatch`, `remoteCommand`, `remotePlayHere`, `remote` event |
| 1.5.0 | – | Android: `importPhoneMusic`, `pickFolder` (system picker), `systemInsets`; phone layout; YouTube links without sign-in |

## Client

`getMusicCore()` returns the window-wide instance. `new MusicCore()` is possible (each instance listens to events
separately); `dispose()` stops listening.

### Player

| Method | Notes |
|---|---|
| `info(): ApiInfo` | `{ apiVersion, platform, capabilities }` |
| `getState(): PlayerSnapshot` | status, track, index, queue length, position (+ the time it was taken), volume, shuffle, repeat, EQ, sleep timer |
| `getNowPlaying(): NowPlaying \| null` | track, status, current position, duration |
| `play() pause() toggle() stop() next() previous()` | |
| `seek(positionMs)` | |
| `setVolume(0..1)` `setShuffle(on)` `setRepeat("off" \| "all" \| "one")` | |
| `setEq(EqSettings)` | 10 bands (31 Hz–16 kHz, ±12 dB) and preamp |
| `setSleepTimer(minutes \| null, endOfTrack?)` | fades out, then pauses |

### Queue

| Method | Notes |
|---|---|
| `playTracks(ids, { startIndex?, shuffle? })` | replaces the queue |
| `playPlaylist(id, opts)` | also remembered as the last playlist of the running focus session type |
| `playQuery(TrackQuery, opts)` | e.g. a whole album or the search result |
| `enqueue(ids, next?)` | at the end, or after the current song |
| `queuePage(offset, limit)` `queueRemove(i)` `queueMove(from, to)` `queueClear()` `queueJump(i)` | |

### Library

| Method | Notes |
|---|---|
| `listFolders()` `addFolder(path)` `pickFolder()` `removeFolder(id)` | `pickFolder`: system dialog (desktop), Android's folder picker (phone storage and SD card only; rejects `unsupportedFolder` otherwise) |
| `androidAudioDirs()` `requestAudioPermission()` | Android |
| `importPhoneMusic(): number \| null` | Android: permission, then adds every folder with music from the phone's media index and scans. Folders added, or `null` without permission |
| `systemInsets(): Insets` | Android (edge-to-edge): space of status bar, navigation bar and keyboard in CSS px; the plugin also sets `--mc-safe-top/right/bottom/left` on the page. Zero elsewhere |
| `scan()` `cancelScan()` | events `scan`, `scanDone` |
| `queryTracks(TrackQuery): Page<Track>` | search, filter (artist, album, favorites, …), sort, paging |
| `queryTrackIds(TrackQuery)` `getTracks(ids)` | |
| `listAlbums(search?)` `listArtists(search?)` | |
| `setFavorite(trackId, on)` | |
| `coverUrl(trackId, large?)` | URL of the cached album art: a 256 px thumbnail, or up to 1000 px with `large` |

### Start tab (1.7)

| Method | Notes |
|---|---|
| `home(): Home` | Recently played, recently added (at most two per album), most played, `rediscover` (favourites and much-played songs not heard for 30 days), `mixes`, and `stats` for the last 7 days (time, plays, per day, streak, top artists of 30 days). Follows the device's time zone |
| `mixTracks(id): number[]` | A mix's songs in play order: `daily`, `favorites`, `discover`, `artist:<name>` (with similar songs by genre), `genre:<name>`, `decade:<year>`. Random, but fixed for the local day |
| `playMix(id, PlayOptions?)` | `mixTracks` + `playTracks`; resolves to the number of songs |

Listening stats come from plays counted on this device since 0.13 (kept 400 days, never synced).

### Playlists

`listPlaylists()`, `createPlaylist(name)`, `renamePlaylist(id, name)`, `deletePlaylist(id)`, `playlistItems(id)`
(items whose file is missing on this device carry a `hint` with title/artist), `addToPlaylist(id, trackIds)`,
`removeFromPlaylist(id, positions)`, `moveInPlaylist(id, from, to)`.

### Lyrics and recognition (1.1)

`getLyrics(trackId, online?)`, `refreshLyrics`, `importLyrics(trackId, text)`, `removeLyrics(trackId, source)`,
`setLyricsOffset(trackId, ms)`, `setLyricsSource(trackId, source | null)`, `getLyricsSettings()`, `setLyricsSettings(s)`,
`identifyTrack(trackId)` (AcoustID; sends a fingerprint, not audio), `applyIdentity(trackId, candidate)` (the file is not
changed), `transcribeLyrics(trackId)` / `cancelTranscription()` (faster-whisper, desktop, opt-in).

### YouTube (1.2)

`youtubeStatus()`, `youtubeSignIn()`, `youtubeCancelSignIn()`, `youtubeSignOut()` (revokes and deletes all YouTube
data), `youtubeSync(force?)`, `youtubePlaylists()`, `youtubePlaylistTracks(id)`, `playYoutubePlaylist(id, startTrackId?,
shuffle?)`, `youtubeMatchCandidates(trackId)`, `youtubeSetMatch(trackId, localTrackId | null)`,
`youtubeAutoMatch(playlistId)`, `openExternal(url)` (YouTube and Google pages only).
`youtubeSearch(query): YtVideo[]` (1.7, signed in; embeddable videos only; about 101 quota units),
`youtubeSetClient(clientId | null, clientSecret?)` (1.7, desktop: the user's own Google client from their Cloud project,
kept in the local library; changing it signs out), `youtubeAppIdentity()` (1.7, Android: package name and signing
SHA-1 to register with Google).
For the player host only: `youtubeReport`, `youtubeSetReady`. Scope: `youtube.readonly`. Videos play only in the official,
visible embedded player.

### Nextcloud sync (1.3)

`syncStatus()`, `syncSetAccount(server, user, appPassword)` (checked with the server first; the password goes to the
system's protected storage), `syncForgetAccount()`, `syncNow()`, `syncSetOptions({ deviceName?, uploadFiles? })`,
`syncLog(limit?)`, `syncDevices()`, `syncMissing(playlistId)`, `syncDownloadMissing(playlistId)`, `syncCancelTransfer()`,
`syncRemoveUploads()`.

### Focus mode (1.4)

The host reports its timer; MusicCore applies the user's rules (Settings → Focus mode).

| Method | Notes |
|---|---|
| `focusSessionStart(session, label?)` | `session`: `"focus" \| "review" \| "break" \| "longBreak"`. Call again for a new round of the same type. |
| `focusSessionPause()` `focusSessionResume()` | the host's timer was paused / resumed |
| `focusSessionEnd()` | no session runs any more (timer stopped) |
| `focusStatus(): FocusStatus` | `{ enabled, session, paused, since, label, lowered, playlist, last }` |
| `focusSettings()` `setFocusSettings(FocusSettings)` | rule per session type, `lowerTo`, `fadeMs`, `resume`, `enabled` |

`FocusRule = { action: "play" | "continue" | "lower" | "pause" | "nothing", playlist: PlaylistRef | null, shuffle }`,
where `playlist: null` means the last playlist used in that session type. `PlaylistRef = { kind: "local" | "youtube", id, name }`.

What the actions do:

- **play**: plays the rule's playlist. If that playlist is still loaded, it continues (or restarts, with `resume: false`). Fades in.
- **continue**: keeps the music as it is; resumes it if focus mode paused it; undoes "lower".
- **lower**: keeps playing at `lowerTo` × the user's volume (starts quietly if focus mode had paused it).
- **pause**: fades out and pauses; the volume is restored while silent.
- **nothing**: focus mode leaves the music alone.

When the timer is paused, music that focus mode is managing fades out; on resume, the rule applies again
(without restarting a playlist). A volume the user sets by hand during a session becomes the new volume. With `enabled: false`, reports are
recorded but the music is never touched.

#### `useFocusSession(timer, client?)` and `createFocusBridge(client?)`

Turn a timer state into the calls above, only on changes and in order:

```ts
interface FocusTimer {
  mode: "focus" | "review" | "break" | null;
  paused: boolean;
  long?: boolean;               // a break of the long length → "longBreak"
  key?: string | number | null; // changes per round (e.g. the start time): a new round restarts the session
  label?: string | null;
}
useFocusSession(timer ? { mode: timer.mode, paused: timer.pausedAt !== null, key: timer.startedAt } : null);

const bridge = createFocusBridge();
await bridge.update({ mode: "focus", paused: false, key: Date.now() });
await bridge.update(null);  // → focusSessionEnd
```

## Events

`mc.on(name, handler)` returns an unsubscribe function.

| Event | Payload | When |
|---|---|---|
| `state` | `PlayerSnapshot` | any player change (track, status, position jump, volume, queue, …) |
| `trackChanged` | `{ track, index }` | |
| `paused` `resumed` | `{ track }` | |
| `stopped` `ended` | | `ended`: the queue ran out |
| `error` | `{ message, track }` | a file could not be played (skipped) |
| `scan` `scanDone` | `ScanProgress`, `ScanReport` | |
| `youtubeSeek` | `YtCommand` | internal, for `YouTubeDock` |
| `youtubeSync` | `SyncReport` | YouTube playlists changed |
| `sync` | `SyncStatus` | Nextcloud sync started/finished/failed; reload playlists after it |
| `syncTransfer` | `SyncTransfer` | file upload/download progress |
| `focus` | `FocusStatus` | session started/ended/paused, focus settings changed |

Raw Tauri event names (for Rust or non-TS hosts): `musiccore://state`, `musiccore://event` (the `PlayerEvent` union),
`musiccore://scan`, `musiccore://scan-done`, `musiccore://youtube`, `musiccore://youtube-sync`, `musiccore://sync`,
`musiccore://sync-transfer`, `musiccore://focus`.

## Components

### `<MusicPanel lang? client? className? youtubeDock? />`

The whole player: library (songs, albums, artists), playlists, YouTube, queue, settings, now-playing bar, lyrics.
It fills its parent (give the parent a height). Playback does not depend on it being mounted. `lang` makes it follow the
host's language and hides its own switch. It uses the host's CSS variables (`--bg`, `--panel`, `--accent`, `--text`, `--border`, …)
when they exist and is dark by default.

### `<YouTubeDock lang? client? className? />`

The official YouTube player for the YouTube videos in the queue. `MusicPanel` contains one. A host that hides the
panel but wants videos to keep playing mounts exactly one visible dock elsewhere and passes `youtubeDock={false}`.

## Rust side

Hosts register the plugin with `tauri_plugin_musiccore::init()` or
`tauri_plugin_musiccore::Builder::new().display_name("FocusForest").build()` and allow `musiccore:default` in a
capability. The command list and permissions are in
`crates/tauri-plugin-musiccore/permissions/autogenerated/reference.md`.

## Other devices (1.6.0)

Through the same Nextcloud as sync. Each device writes `musiccore/now/<deviceId>.json` (song, position, state; on
every change and once a minute while playing) and reads the others' files: every 4 s while any device has a devices
view open (`remoteWatch(true)`), every 20 s otherwise. Remote commands go to `musiccore/now/<target>.cmd.json`; the
target carries out each command once and only if it is less than 5 minutes old.

| Method | Notes |
|---|---|
| `remoteDevices(): RemoteNow[]` | the other devices' players; `localTrackId` is set when the same song (same content) is on this device |
| `remoteWatch(on)` | call with true while showing them, false after |
| `remoteCommand(deviceId, "play" \| "pause" \| "toggle" \| "next" \| "previous")` | |
| `remotePlayHere(deviceId)` | plays that device's song here at its position and sends it `pause`. Rejects `remoteNotHere` when the song is not on this device |
| `syncSetOptions({ copyAll })` | every song uploaded; the other devices' uploaded songs downloaded into the MusicCore folder and scanned. `SyncStatus.fromOtherDevices`: how many are still missing here |

Event `remote`: the list changed.
