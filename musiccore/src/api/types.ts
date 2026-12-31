/**
 * MusicCore public types, interface version 1 (see docs/API.md).
 * Mirrors the JSON the Rust plugin sends (camelCase).
 */

export type TrackSource = "local" | "youtube";

export interface Track {
  id: number;
  /** Stable across devices (content hash). */
  uid: string;
  path: string;
  title: string;
  artist: string;
  album: string;
  albumArtist: string;
  trackNo: number | null;
  discNo: number | null;
  year: number | null;
  genre: string;
  durationMs: number;
  codec: string;
  hasLyrics: boolean;
  favorite: boolean;
  playCount: number;
  source: TrackSource;
  /** Set for YouTube videos (source "youtube", negative id). v1.2 */
  youtube?: YtInfo | null;
}

/** A YouTube video in the library. It plays only in the official YouTube player. */
export interface YtInfo {
  videoId: string;
  channel: string;
  /** Thumbnail URL on i.ytimg.com. */
  thumb: string;
  /** The owner allows playback outside youtube.com. Others are skipped when playing. */
  embeddable: boolean;
  /** The local song the user matched to this video; it plays instead. */
  matchedId: number | null;
}

export type SortKey = "artist" | "title" | "album" | "added" | "duration" | "playCount";

export interface TrackQuery {
  search?: string;
  sort?: SortKey;
  descending?: boolean;
  favoritesOnly?: boolean;
  artist?: string | null;
  album?: string | null;
  albumArtist?: string | null;
  offset?: number;
  limit?: number;
}

export interface Page<T> {
  total: number;
  offset: number;
  items: T[];
}

export interface AlbumRow {
  album: string;
  albumArtist: string;
  tracks: number;
  year: number | null;
  coverTrackId: number;
}

/** A mix on the Start tab. Play it with `playMix(id)` (its songs: `mixTracks(id)`). */
export interface Mix {
  /** "daily", "favorites", "discover", "artist:<name>", "genre:<name>" or "decade:<year>". */
  id: string;
  kind: "daily" | "favorites" | "discover" | "artist" | "genre" | "decade";
  /** Artist or genre name, or the decade's first year ("1990"); empty for the others. */
  name: string;
  tracks: number;
  /** Up to four songs from different albums, for a cover collage. */
  coverIds: number[];
}

export interface DayStat {
  /** Start of the local day (epoch ms). */
  start: number;
  ms: number;
  plays: number;
}

export interface ArtistStat {
  artist: string;
  plays: number;
  ms: number;
  coverId: number;
}

/** Listening on this device, from the plays counted since version 0.13. */
export interface ListenStats {
  /** Last 7 days including today. */
  weekMs: number;
  weekPlays: number;
  /** The 7 days before. */
  prevWeekMs: number;
  /** Seven days, oldest first, today last. */
  days: DayStat[];
  /** Most played artists of the last 30 days (up to 5). */
  topArtists: ArtistStat[];
  /** Days in a row with at least one play. */
  streakDays: number;
  /** All plays ever counted, all devices. */
  totalPlays: number;
}

/** Everything the Start tab shows. Mixes keep their order for the whole (local) day. */
export interface Home {
  totalTracks: number;
  recent: Track[];
  added: Track[];
  top: Track[];
  /** Favourites and much-played songs not heard for 30 days. */
  rediscover: Track[];
  mixes: Mix[];
  stats: ListenStats;
}

export interface ArtistRow {
  artist: string;
  tracks: number;
  albums: number;
}

export interface Folder {
  id: number;
  path: string;
  tracks: number;
}

export interface Playlist {
  id: string;
  name: string;
  items: number;
  durationMs: number;
  updatedAt: number;
}

export interface PlaylistItem {
  pos: number;
  kind: TrackSource;
  ref: string;
  /** Resolved local track, or null if this device does not have the file. */
  track: Track | null;
  /** v1.3: what the song is (title, artist, length in ms), for entries whose file is not here. */
  hint?: SongHint | null;
}

/** v1.3 */
export interface SongHint {
  t: string;
  a: string;
  d: number;
}

export interface QueueEntry {
  index: number;
  track: Track | null;
}

export type Status = "playing" | "paused" | "stopped";
export type Repeat = "off" | "all" | "one";

export interface EqSettings {
  enabled: boolean;
  /** dB per band: 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz (±12). */
  gains: number[];
  preamp: number;
}

export interface SleepState {
  endsAt: number | null;
  endOfTrack: boolean;
}

export interface PlayerSnapshot {
  apiVersion: string;
  status: Status;
  track: Track | null;
  index: number | null;
  queueLength: number;
  queueVersion: number;
  /** Position measured at `positionAt` (epoch ms); add elapsed time while playing. */
  positionMs: number;
  positionAt: number;
  volume: number;
  shuffle: boolean;
  repeat: Repeat;
  eq: EqSettings;
  sleep: SleepState | null;
  /** When the queue runs out, similar songs are added and play on (1.8). */
  autoplay: boolean;
}

export interface NowPlaying {
  track: Track;
  status: Status;
  positionMs: number;
  durationMs: number;
}

export type PlayerEvent =
  | { type: "trackChanged"; track: Track | null; index: number | null }
  | { type: "paused"; track: Track | null }
  | { type: "resumed"; track: Track | null }
  | { type: "stopped" }
  | { type: "ended" }
  | { type: "error"; message: string; track: Track | null };

export interface ScanProgress {
  folder: string;
  seen: number;
  changed: number;
  done: boolean;
}

export interface ScanReport {
  scanned: number;
  added: number;
  updated: number;
  removed: number;
  errors: string[];
}

export interface Insets {
  top: number;
  right: number;
  bottom: number;
  left: number;
}

export interface ApiInfo {
  apiVersion: string;
  platform: string;
  capabilities: string[];
}

export interface PlayOptions {
  startIndex?: number;
  /** Omit to keep the current shuffle setting. */
  shuffle?: boolean;
}

export interface MusicCoreEvents {
  state: PlayerSnapshot;
  trackChanged: Extract<PlayerEvent, { type: "trackChanged" }>;
  paused: Extract<PlayerEvent, { type: "paused" }>;
  resumed: Extract<PlayerEvent, { type: "resumed" }>;
  stopped: Extract<PlayerEvent, { type: "stopped" }>;
  ended: Extract<PlayerEvent, { type: "ended" }>;
  error: Extract<PlayerEvent, { type: "error" }>;
  scan: ScanProgress;
  scanDone: ScanReport;
  /** v1.2: the YouTube player must jump (the user seeked in MusicCore's controls). */
  youtubeSeek: YtCommand;
  /** v1.2: YouTube playlists changed (sync, sign-out). */
  youtubeSync: SyncReport;
  /** v1.3: Nextcloud sync status changed (started, finished, failed). Reload playlists after it. */
  sync: SyncStatus;
  /** v1.3: progress of a music-file upload or download. */
  syncTransfer: SyncTransfer;
  /** v1.4: focus mode changed (session started/ended, paused, settings). */
  focus: FocusStatus;
  /** v1.6: what the other devices play changed. */
  remote: RemoteNow[];
}

/** v1.6: another device's player (same Nextcloud as sync). */
export interface RemoteNow {
  id: string;
  name: string;
  platform: string;
  status: "playing" | "paused" | "stopped";
  /** Content id of the song (the same file has the same uid on every device). */
  uid: string | null;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  positionMs: number;
  /** When positionMs was taken (ms since 1970, that device's clock). */
  at: number;
  /** That device shows its devices view. */
  watching: boolean;
  doneCmd: number;
  /** The same song on this device, if it is here ("continue here"). */
  localTrackId: number | null;
}

export type RemoteCommand = "play" | "pause" | "toggle" | "next" | "previous";

// ------------------------------------------------------------- lyrics (v1.1)

/** Where lyrics come from. Files (embedded, sidecar .lrc) are never changed by MusicCore. */
export type LyricsSource = "imported" | "embedded" | "sidecar" | "lrclib" | "transcribed";

export interface LyricLine {
  /** Start in ms; null for plain (unsynced) lyrics. */
  timeMs: number | null;
  text: string;
}

export interface Lyrics {
  trackId: number;
  source: LyricsSource;
  synced: boolean;
  lines: LyricLine[];
  /** The song has no vocals (LRCLIB). */
  instrumental: boolean;
  /** Timing correction in ms; positive = lines appear later. */
  offsetMs: number;
  /** Every source that has lyrics for this song. */
  available: LyricsSource[];
}

export interface LyricsSettings {
  /** Look lyrics up on LRCLIB (sends title, artist, album and length). */
  online: boolean;
  /** Own AcoustID application key; optional when the build has one. */
  acoustidKey: string;
  whisperEnabled: boolean;
  whisperCommand: string;
  whisperModel: string;
  /** Empty = detect. */
  whisperLanguage: string;
}

export interface LyricsSettingsView extends LyricsSettings {
  builtinAcoustidKey: boolean;
  transcriptionSupported: boolean;
}

/** A possible identity of a song (AcoustID / MusicBrainz). */
export interface IdentifyCandidate {
  /** MusicBrainz recording id. */
  recordingId: string;
  title: string;
  artist: string;
  album: string;
  /** 0…1 */
  score: number;
}

// ------------------------------------------------------------ YouTube (v1.2)

export interface YtStatus {
  /** The build or environment has a Google client id. */
  configured: boolean;
  signedIn: boolean;
  /** Was signed in; Google needs the user to sign in again. */
  expired: boolean;
  channel: string | null;
  /** Epoch ms, 0 = never. */
  lastSync: number;
  /** The sign-in is kept by the system (Windows Credential Manager / Google Play services). */
  secureStorage: boolean;
  signingIn: boolean;
  /** The user can enter their own Google client (desktop). */
  canSetClient: boolean;
  /** A client the user entered is in use. */
  customClient: boolean;
}

/** A video from a YouTube search. Plays in YouTube's embedded player. */
export interface YtVideo {
  videoId: string;
  title: string;
  channel: string;
  durationMs: number;
  thumb: string;
  embeddable: boolean;
}

/** What Google asks for when registering MusicCore for sign-in (Android; null on desktop). */
export interface AppIdentity {
  package: string | null;
  sha1: string | null;
}

export interface SyncReport {
  playlists: number;
  videos: number;
  /** Videos gone from YouTube, or not refreshed for 30 days (YouTube API rules). */
  removed: number;
}

/** One of the user's YouTube playlists; `special` "likes" = Liked videos. */
export interface YtPlaylistRow {
  id: string;
  title: string;
  itemCount: number;
  thumb: string;
  special: "likes" | null;
  /** Private or deleted videos not shown. */
  hidden: number;
  /** When the videos were last loaded (0 = not yet). */
  itemsAt: number;
}

/** A local song that may be the same as a YouTube video. */
export interface MatchCandidate {
  track: Track;
  /** 0…1 */
  score: number;
}

/** What the UI's YouTube player reports to MusicCore. */
export type YtReport =
  | { kind: "playing"; positionMs: number }
  | { kind: "paused"; positionMs: number }
  | { kind: "progress"; positionMs: number }
  | { kind: "ended" }
  /** YouTube player error code (2, 5, 100, 101, 150). */
  | { kind: "error"; code: number };

export interface YtCommand {
  seekMs: number;
}

// --------------------------------------------------------- Nextcloud sync (v1.3)

/**
 * Error codes of the sync commands (in the error text): nextcloudLogin, nextcloudForbidden,
 * nextcloudNotFound, nextcloudFull, nextcloudNoFolder, nextcloudBadAddress, nextcloudNeedsHttps,
 * nextcloudMissing, syncNewerVersion, syncBusy, syncTransferRunning, network.
 */
export interface SyncStatus {
  /** Server, user and app password are known. */
  configured: boolean;
  server: string;
  user: string;
  deviceId: string;
  deviceName: string;
  /** Music files of playlists and favorites are uploaded (off unless the user turns it on). */
  uploadFiles: boolean;
  /** v1.6: every song is copied between the devices (all uploaded, the others' downloaded). */
  copyAll: boolean;
  /** v1.6: songs the other devices have and this one does not (yet). */
  fromOtherDevices: number;
  /** The app password is kept by Windows Credential Manager / Android Keystore. */
  secureStorage: boolean;
  running: boolean;
  lastSync: number;
  /** Code of the last failure; null after a successful sync. */
  lastError: string | null;
  transfer: SyncTransfer | null;
}

export interface SyncTransfer {
  kind: "upload" | "download";
  done: number;
  total: number;
  bytes: number;
  totalBytes: number;
  title: string;
}

/**
 * One line of the sync log. kind / detail:
 * - "conflict": detail "playlist|<device>", "favorite|<device>", "settings|<device>" — whose version was kept ("this" = this device)
 * - "sync": detail "<playlists>|<songs>" received
 * - "upload" / "download": detail = number of files
 * - "error": detail = error code
 */
export interface SyncLogEntry {
  id: number;
  at: number;
  kind: "conflict" | "sync" | "upload" | "download" | "error";
  item: string;
  detail: string;
}

export interface SyncDevice {
  id: string;
  name: string;
  platform: string;
  updatedAt: number;
  tracks: number;
}

/** A song of a playlist that is not on this device. */
export interface MissingSong {
  uid: string;
  title: string;
  artist: string;
  ext: string;
  size: number;
  /** Device that has it. */
  device: string | null;
  /** Its file is in the Nextcloud and can be downloaded. */
  available: boolean;
}

// --------------------------------------------------------- focus mode (v1.4)

/** FocusForest's timer sessions. A long break is a break of the long length. */
export type SessionType = "focus" | "review" | "break" | "longBreak";

/**
 * What the music does when a session of a type starts.
 * play: play the rule's playlist (or continue it); continue: keep going, resume if focus mode paused it;
 * lower: keep playing, quieter; pause: fade out and pause; nothing: leave the music alone.
 */
export type FocusAction = "play" | "continue" | "lower" | "pause" | "nothing";

export interface PlaylistRef {
  kind: "local" | "youtube";
  id: string;
  /** For display only. */
  name: string;
}

export interface FocusRule {
  action: FocusAction;
  /** For "play". null = the last playlist used in this session type. */
  playlist: PlaylistRef | null;
  shuffle: boolean;
}

export interface FocusSettings {
  enabled: boolean;
  focus: FocusRule;
  review: FocusRule;
  break: FocusRule;
  longBreak: FocusRule;
  /** "lower": share of the normal volume, 0.05–0.9. */
  lowerTo: number;
  /** Fade length in ms, 0–10000. */
  fadeMs: number;
  /** Coming back to the same playlist continues where it stopped (otherwise it starts over). */
  resume: boolean;
}

export interface FocusStatus {
  enabled: boolean;
  /** The running session, as last reported by the host app. */
  session: SessionType | null;
  /** The host's timer is paused. */
  paused: boolean;
  /** Epoch ms when this session type started. */
  since: number;
  label: string | null;
  /** Focus mode lowered the volume. */
  lowered: boolean;
  /** Playlist focus mode started or continued in this session. */
  playlist: PlaylistRef | null;
  /** Last playlist used per session type (remembered across runs). */
  last: Partial<Record<SessionType, PlaylistRef>>;
}
