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
}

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
