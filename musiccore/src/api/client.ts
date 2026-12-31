import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import type {
  AppIdentity,
  AlbumRow,
  ApiInfo,
  ArtistRow,
  EqSettings,
  FocusSettings,
  FocusStatus,
  Home,
  Folder,
  Insets,
  RemoteCommand,
  RemoteNow,
  IdentifyCandidate,
  Lyrics,
  LyricsSettings,
  LyricsSettingsView,
  LyricsSource,
  MatchCandidate,
  MusicCoreEvents,
  NowPlaying,
  Page,
  PlayerEvent,
  PlayerSnapshot,
  Playlist,
  PlaylistItem,
  PlayOptions,
  QueueEntry,
  Repeat,
  ScanProgress,
  ScanReport,
  SessionType,
  Track,
  TrackQuery,
  SyncReport,
  SyncStatus,
  SyncTransfer,
  SyncLogEntry,
  SyncDevice,
  MissingSong,
  YtCommand,
  YtPlaylistRow,
  YtReport,
  YtStatus,
  YtVideo,
} from "./types";

/** Version of this interface. Major = breaking change; FocusForest checks it with `isCompatible`. */
export const MUSICCORE_API_VERSION = "1.8.0";

export function isCompatible(required: string, actual: string = MUSICCORE_API_VERSION): boolean {
  const [rMaj, rMin = 0] = required.split(".").map(Number);
  const [aMaj, aMin = 0] = actual.split(".").map(Number);
  return rMaj === aMaj && aMin >= rMin;
}

const call = <T>(cmd: string, args?: Record<string, unknown>) => invoke<T>(`plugin:musiccore|${cmd}`, args);

type Handler<K extends keyof MusicCoreEvents> = (payload: MusicCoreEvents[K]) => void;

/**
 * The MusicCore client: everything the UI and FocusForest use.
 * One instance per window is enough (`getMusicCore()`).
 */
export class MusicCore {
  readonly apiVersion = MUSICCORE_API_VERSION;
  private handlers = new Map<keyof MusicCoreEvents, Set<Handler<never>>>();
  private unlisten: Promise<UnlistenFn[]> | null = null;
  /** `positionAt` of the newest snapshot handed out, so an older one never replaces it. */
  private lastStateAt = 0;

  // ------------------------------------------------------------- events

  /** Subscribe; returns an unsubscribe function. */
  on<K extends keyof MusicCoreEvents>(event: K, handler: Handler<K>): () => void {
    this.ensureListening();
    let set = this.handlers.get(event);
    if (!set) this.handlers.set(event, (set = new Set()));
    set.add(handler as Handler<never>);
    return () => set!.delete(handler as Handler<never>);
  }

  private emit<K extends keyof MusicCoreEvents>(event: K, payload: MusicCoreEvents[K]) {
    this.handlers.get(event)?.forEach((h) => {
      try {
        (h as Handler<K>)(payload);
      } catch (e) {
        console.error("musiccore handler", e);
      }
    });
  }

  private ensureListening() {
    if (this.unlisten) return;
    this.unlisten = Promise.all([
      listen<PlayerSnapshot>("musiccore://state", (e) => {
        this.lastStateAt = Math.max(this.lastStateAt, e.payload.positionAt);
        this.emit("state", e.payload);
      }),
      listen<PlayerEvent>("musiccore://event", (e) => {
        const p = e.payload;
        this.emit(p.type, p as never);
      }),
      listen<ScanProgress>("musiccore://scan", (e) => this.emit("scan", e.payload)),
      listen<ScanReport>("musiccore://scan-done", (e) => this.emit("scanDone", e.payload)),
      listen<YtCommand>("musiccore://youtube", (e) => this.emit("youtubeSeek", e.payload)),
      listen<SyncReport>("musiccore://youtube-sync", (e) => this.emit("youtubeSync", e.payload)),
      listen<SyncStatus>("musiccore://sync", (e) => this.emit("sync", e.payload)),
      listen<SyncTransfer>("musiccore://sync-transfer", (e) => this.emit("syncTransfer", e.payload)),
      listen<FocusStatus>("musiccore://focus", (e) => this.emit("focus", e.payload)),
      listen<RemoteNow[]>("musiccore://remote", (e) => this.emit("remote", e.payload)),
    ]);
  }

  /** Stop listening to the backend (e.g. when the host unmounts the module). */
  async dispose() {
    const fns = await this.unlisten;
    fns?.forEach((f) => f());
    this.unlisten = null;
    this.handlers.clear();
  }

  // ---------------------------------------------------------- transport

  info = () => call<ApiInfo>("api_info");
  /**
   * Measures the position again and hands the fresh snapshot to `state` listeners. Between
   * snapshots the UI counts time itself; this corrects any difference (lyrics stay in step).
   */
  resyncState = async (): Promise<PlayerSnapshot> => {
    const s = await this.getState();
    if (s.positionAt >= this.lastStateAt) {
      this.lastStateAt = s.positionAt;
      this.emit("state", s);
    }
    return s;
  };
  getState = () => call<PlayerSnapshot>("get_state");
  play = () => call<void>("play");
  pause = () => call<void>("pause");
  toggle = () => call<void>("toggle");
  stop = () => call<void>("stop");
  next = () => call<void>("next");
  previous = () => call<void>("previous");
  seek = (positionMs: number) => call<void>("seek", { positionMs: Math.max(0, Math.round(positionMs)) });
  setVolume = (volume: number) => call<void>("set_volume", { volume: Math.min(1, Math.max(0, volume)) });
  setShuffle = (on: boolean) => call<void>("set_shuffle", { on });
  /** When the queue runs out, go on with similar songs (on by default). */
  setAutoplay = (on: boolean) => call<void>("set_autoplay", { on });
  setRepeat = (repeat: Repeat) => call<void>("set_repeat", { repeat });
  setEq = (eq: EqSettings) => call<void>("set_eq", { eq });
  /** minutes: fade out and pause after n minutes; endOfTrack: pause after this song; neither: cancel. */
  setSleepTimer = (minutes: number | null, endOfTrack = false) => call<void>("set_sleep_timer", { minutes, endOfTrack });

  async getNowPlaying(): Promise<NowPlaying | null> {
    const s = await this.getState();
    if (!s.track) return null;
    return { track: s.track, status: s.status, positionMs: currentPosition(s), durationMs: s.track.durationMs };
  }

  // -------------------------------------------------------------- queue

  playTracks = (trackIds: number[], o: PlayOptions = {}) =>
    call<void>("play_tracks", { trackIds, startIndex: o.startIndex ?? 0, shuffle: o.shuffle ?? null });
  playPlaylist = (id: string, o: PlayOptions = {}) =>
    call<void>("play_playlist", { id, startIndex: o.startIndex ?? 0, shuffle: o.shuffle ?? null });
  playQuery = (query: TrackQuery, o: PlayOptions = {}) =>
    call<void>("play_query", { query, startIndex: o.startIndex ?? 0, shuffle: o.shuffle ?? null });
  enqueue = (trackIds: number[], next = false) => call<void>("enqueue", { trackIds, next });
  queuePage = (offset: number, limit: number) => call<Page<QueueEntry>>("queue_page", { offset, limit });
  queueRemove = (index: number) => call<void>("queue_remove", { index });
  queueMove = (from: number, to: number) => call<void>("queue_move", { from, to });
  queueClear = () => call<void>("queue_clear");
  queueJump = (index: number) => call<void>("queue_jump", { index });

  // ------------------------------------------------------------ library

  listFolders = () => call<Folder[]>("list_folders");
  addFolder = (path: string) => call<Folder>("add_folder", { path });
  pickFolder = () => call<string | null>("pick_folder");
  removeFolder = (id: number) => call<void>("remove_folder", { id });
  androidAudioDirs = () => call<string[]>("android_audio_dirs");
  requestAudioPermission = () => call<boolean>("request_audio_permission");
  /** Space the Android status bar, navigation bar and keyboard take (CSS px). Zero elsewhere. */
  systemInsets = () => call<Insets>("system_insets");
  /**
   * Android: asks for the audio permission, adds every folder that holds music (from the
   * phone's media index) and scans. Returns the number of folders added, or null when the
   * permission was refused.
   */
  importPhoneMusic = async (): Promise<number | null> => {
    if (!(await this.requestAudioPermission())) return null;
    const [dirs, have] = await Promise.all([this.androidAudioDirs(), this.listFolders()]);
    const known = new Set(have.map((f) => f.path));
    let added = 0;
    for (const d of dirs) {
      if (known.has(d) || have.some((f) => d.startsWith(f.path + "/"))) continue;
      await this.addFolder(d);
      added++;
    }
    if (dirs.length) await this.scan();
    return added;
  };
  scan = () => call<void>("scan");
  cancelScan = () => call<void>("cancel_scan");
  queryTracks = (query: TrackQuery) => call<Page<Track>>("query_tracks", { query });
  queryTrackIds = (query: TrackQuery) => call<number[]>("query_track_ids", { query });
  getTracks = (ids: number[]) => call<Track[]>("get_tracks", { ids });
  listAlbums = (search = "") => call<AlbumRow[]>("list_albums", { search });
  listArtists = (search = "") => call<ArtistRow[]>("list_artists", { search });
  // ---------------------------------------------------------- start tab
  /** Start tab data. Mixes and "today" follow the device's time zone. */
  home = () => call<Home>("home", { tzOffsetMin: -new Date().getTimezoneOffset() });
  /** A mix's songs in play order (the same all day). */
  mixTracks = (id: string) => call<number[]>("mix_tracks", { id, tzOffsetMin: -new Date().getTimezoneOffset() });
  /** Plays a mix from the start; `shuffle` as in `playTracks`. */
  playMix = async (id: string, o: PlayOptions = {}) => {
    const ids = await this.mixTracks(id);
    if (ids.length) await this.playTracks(ids, o);
    return ids.length;
  };

  setFavorite = (trackId: number, favorite: boolean) => call<void>("set_favorite", { trackId, favorite });

  // ---------------------------------------------------------- playlists

  listPlaylists = () => call<Playlist[]>("list_playlists");
  createPlaylist = (name: string) => call<Playlist>("create_playlist", { name });
  renamePlaylist = (id: string, name: string) => call<void>("rename_playlist", { id, name });
  deletePlaylist = (id: string) => call<void>("delete_playlist", { id });
  playlistItems = (id: string) => call<PlaylistItem[]>("playlist_items", { id });
  addToPlaylist = (id: string, trackIds: number[]) => call<void>("add_to_playlist", { id, trackIds });
  removeFromPlaylist = (id: string, positions: number[]) => call<void>("remove_from_playlist", { id, positions });
  moveInPlaylist = (id: string, from: number, to: number) => call<void>("move_in_playlist", { id, from, to });

  // ------------------------------------------------------- lyrics (v1.1)

  /** Lyrics to show (null: none found). `online` allows an LRCLIB lookup if enabled in the settings. */
  getLyrics = (trackId: number, online = true) => call<Lyrics | null>("get_lyrics", { trackId, online });
  /** Ask LRCLIB again, even after an earlier miss. */
  refreshLyrics = (trackId: number) => call<Lyrics | null>("refresh_lyrics", { trackId });
  /** LRC or plain text chosen by the user; wins over other sources. */
  importLyrics = (trackId: number, text: string) => call<Lyrics | null>("import_lyrics", { trackId, text });
  removeLyrics = (trackId: number, source: LyricsSource) => call<Lyrics | null>("remove_lyrics", { trackId, source });
  setLyricsOffset = (trackId: number, offsetMs: number) => call<void>("set_lyrics_offset", { trackId, offsetMs: Math.round(offsetMs) });
  /** Prefer this source for the song (null: automatic). */
  setLyricsSource = (trackId: number, source: LyricsSource | null) => call<Lyrics | null>("set_lyrics_source", { trackId, source });
  getLyricsSettings = () => call<LyricsSettingsView>("get_lyrics_settings");
  setLyricsSettings = (s: LyricsSettings) =>
    call<void>("set_lyrics_settings", {
      settings: {
        online: s.online,
        acoustidKey: s.acoustidKey,
        whisperEnabled: s.whisperEnabled,
        whisperCommand: s.whisperCommand,
        whisperModel: s.whisperModel,
        whisperLanguage: s.whisperLanguage,
      },
    });
  /** Song recognition (sends an audio fingerprint, not audio, to AcoustID). */
  identifyTrack = (trackId: number) => call<{ candidates: IdentifyCandidate[] }>("identify_track", { trackId }).then((r) => r.candidates);
  /** Use a recognised title / artist / album for this song (the file is not changed). */
  applyIdentity = (trackId: number, candidate: IdentifyCandidate) => call<Track | null>("apply_identity", { trackId, candidate });
  /** faster-whisper transcription (desktop, when enabled). Can take minutes. */
  transcribeLyrics = (trackId: number) => call<Lyrics | null>("transcribe_lyrics", { trackId });
  cancelTranscription = () => call<void>("cancel_transcription");

  // ------------------------------------------------- Nextcloud sync (v1.3)
  // Playlists, favorites, play counts, lyrics fixes and settings travel between devices through
  // the user's Nextcloud (FocusForest's account). Music files only if `uploadFiles` is on.

  syncStatus = () => call<SyncStatus>("sync_status");
  /** Checks the account with the server, keeps the app password in the system's protected storage, syncs. */
  syncSetAccount = (server: string, user: string, appPassword: string) =>
    call<SyncStatus>("sync_set_account", { server, user, appPassword });
  /** Stops syncing on this device. Deletes nothing (neither here nor in the Nextcloud). */
  syncForgetAccount = () => call<SyncStatus>("sync_forget_account");
  syncNow = () => call<SyncStatus>("sync_now");
  syncSetOptions = (options: { deviceName?: string; uploadFiles?: boolean; copyAll?: boolean }) =>
    call<SyncStatus>("sync_set_options", { deviceName: options.deviceName, uploadFiles: options.uploadFiles, copyAll: options.copyAll });
  syncLog = (limit = 100) => call<SyncLogEntry[]>("sync_log", { limit });
  syncDevices = () => call<SyncDevice[]>("sync_devices");
  syncMissing = (playlistId: string) => call<MissingSong[]>("sync_missing", { playlistId });
  /** Downloads the playlist's missing songs another device uploaded; returns how many. */
  syncDownloadMissing = (playlistId: string) => call<number>("sync_download_missing", { playlistId });
  syncCancelTransfer = () => call<void>("sync_cancel_transfer");
  /** Deletes the uploaded music files from the Nextcloud and turns uploading off. */
  syncRemoveUploads = () => call<SyncStatus>("sync_remove_uploads");

  // ------------------------------------------------------- other devices (v1.6)

  /** What the other devices (same Nextcloud) play. Updates come as the `remote` event. */
  remoteDevices = () => call<RemoteNow[]>("remote_devices");
  /** Call with true while a devices view is shown (faster updates, here and there), false after. */
  remoteWatch = (on: boolean) => call<void>("remote_watch", { on });
  /** Remote control of another device. Arrives there within a few seconds. */
  remoteCommand = (device: string, cmd: RemoteCommand) => call<void>("remote_command", { device, cmd });
  /** Continues another device's song here (at its position) and pauses it there. */
  remotePlayHere = (device: string) => call<void>("remote_play_here", { device });

  // --------------------------------------------------- focus mode (v1.4)
  // The host app reports its timer; MusicCore does what the user's rules say.
  // `createFocusBridge` turns a timer state into these calls.

  focusStatus = () => call<FocusStatus>("focus_status");
  focusSettings = () => call<FocusSettings>("focus_settings");
  setFocusSettings = (settings: FocusSettings) => call<FocusStatus>("set_focus_settings", { settings });
  /** A session of this type started (also when the type did not change, e.g. a skipped break). */
  focusSessionStart = (session: SessionType, label: string | null = null) =>
    call<FocusStatus>("focus_session_start", { session, label });
  /** The host's timer was paused / resumed. */
  focusSessionPause = () => call<FocusStatus>("focus_session_pause");
  focusSessionResume = () => call<FocusStatus>("focus_session_resume");
  /** The timer stopped (no session runs any more). */
  focusSessionEnd = () => call<FocusStatus>("focus_session_end");

  // ------------------------------------------------------ YouTube (v1.2)
  // Videos play only in the official YouTube player (<YouTubeDock>); nothing is downloaded.

  youtubeStatus = () => call<YtStatus>("youtube_status");
  /** Desktop: use your own Google client (Google Cloud project); `null` forgets it. */
  youtubeSetClient = (clientId: string | null, clientSecret: string | null = null) =>
    call<YtStatus>("youtube_set_client", { clientId, clientSecret });
  /** Searches YouTube (signed in). About 1 % of the project's daily quota per search. */
  youtubeSearch = (query: string) => call<YtVideo[]>("youtube_search", { query });
  /** Android: package name and signing SHA-1 to register with Google. */
  youtubeAppIdentity = () => call<AppIdentity>("youtube_app_identity");
  /** Opens Google's sign-in and waits for it (desktop: system browser, up to 5 minutes). */
  youtubeSignIn = () => call<YtStatus>("youtube_sign_in");
  youtubeCancelSignIn = () => call<void>("youtube_cancel_sign_in");
  /** Revokes access at Google and deletes every YouTube record. */
  youtubeSignOut = () => call<void>("youtube_sign_out");
  /** Loads playlists from YouTube (skipped if done in the last minutes unless `force`). */
  youtubeSync = (force = false) => call<SyncReport>("youtube_sync", { force });
  youtubePlaylists = () => call<YtPlaylistRow[]>("youtube_playlists");
  youtubePlaylistTracks = (id: string) => call<Track[]>("youtube_playlist_tracks", { id });
  playYoutubePlaylist = (id: string, startTrackId: number | null = null, shuffle: boolean | null = null) =>
    call<void>("play_youtube_playlist", { id, startTrackId, shuffle });
  youtubeMatchCandidates = (trackId: number) => call<MatchCandidate[]>("youtube_match_candidates", { trackId });
  /** Use a local file for this video (null: undo). Returns the updated video. */
  youtubeSetMatch = (trackId: number, localTrackId: number | null) => call<Track | null>("youtube_set_match", { trackId, localTrackId });
  /** Matches the videos that clearly are one of the local songs; returns how many. */
  youtubeAutoMatch = (playlistId: string) => call<number>("youtube_auto_match", { playlistId });
  /** For the YouTube player host only. */
  youtubeReport = (videoId: string, report: YtReport) => call<void>("youtube_report", { videoId, report });
  /** For the YouTube player host only: true while the player is shown in a visible window. */
  youtubeSetReady = (ready: boolean) => call<void>("youtube_set_ready", { ready });
  /** Opens a YouTube or Google page in the system browser (other links are refused). */
  openExternal = (url: string) => call<void>("open_external", { url });
}

/** Position now, extrapolated from a snapshot. */
export function currentPosition(s: PlayerSnapshot, now = Date.now()): number {
  const base = s.positionMs + (s.status === "playing" ? Math.max(0, now - s.positionAt) : 0);
  const dur = s.track?.durationMs ?? 0;
  return dur > 0 ? Math.min(base, dur) : base;
}

const isWinOrAndroid = typeof navigator !== "undefined" && /windows|android/i.test(navigator.userAgent);

/** URL of a track's cover thumbnail (served by the plugin, cached on disk). */
export function coverUrl(trackId: number, large = false): string {
  // YouTube videos (negative ids) have no cover file; use `track.youtube.thumb`.
  const path = `/cover/${trackId}` + (large ? "/large" : "");
  return isWinOrAndroid ? `http://musiccore.localhost${path}` : `musiccore://localhost${path}`;
}

let shared: MusicCore | null = null;

/** The window-wide client instance. */
export function getMusicCore(): MusicCore {
  return (shared ??= new MusicCore());
}
