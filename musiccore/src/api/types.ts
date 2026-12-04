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
