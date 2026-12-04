/** German / English texts. Inside FocusForest the language follows FocusForest's setting (`ff.lang`). */

export type Lang = "de" | "en";

const de = {
  songs: "Titel",
  albums: "Alben",
  artists: "Interpreten",
  playlists: "Playlists",
  queue: "Warteschlange",
  settings: "Einstellungen",
  search: "Suchen …",
  local: "Lokal",
  localHint: "Datei auf diesem Gerät",
  unknownArtist: "Unbekannter Interpret",
  unknownAlbum: "Unbekanntes Album",
  playAll: "Alle abspielen",
  shuffleAll: "Zufällig abspielen",
  play: "Abspielen",
  pause: "Pause",
  next: "Nächster Titel",
  previous: "Vorheriger Titel",
  shuffle: "Zufallswiedergabe",
  repeatOff: "Wiederholen: aus",
  repeatAll: "Alle wiederholen",
  repeatOne: "Titel wiederholen",
  volume: "Lautstärke",
  favorite: "Favorit",
  favorites: "Favoriten",
  playNext: "Als Nächstes abspielen",
  addToQueue: "Zur Warteschlange",
  addToPlaylist: "Zur Playlist hinzufügen",
  newPlaylist: "Neue Playlist",
  playlistName: "Name der Playlist",
  create: "Anlegen",
  cancel: "Abbrechen",
  rename: "Umbenennen",
  delete: "Löschen",
  remove: "Entfernen",
  more: "Mehr",
  moveUp: "Nach oben",
  moveDown: "Nach unten",
  clearQueue: "Warteschlange leeren",
  emptyQueue: "Die Warteschlange ist leer.",
  emptyLibrary: "Noch keine Musik. Füge in den Einstellungen einen Musikordner hinzu.",
  emptyPlaylist: "Diese Playlist ist leer.",
  noPlaylists: "Noch keine Playlists.",
  missingFile: "Datei fehlt auf diesem Gerät",
  tracksCount: "{n} Titel",
  albumsCount: "{n} Album|{n} Alben",
  back: "Zurück",
  sortBy: "Sortieren",
  sortArtist: "Interpret",
  sortTitle: "Titel",
  sortAlbum: "Album",
  sortAdded: "Hinzugefügt",
  sortDuration: "Dauer",
  sortPlayCount: "Meistgehört",
  folders: "Musikordner",
  addFolder: "Ordner hinzufügen",
  folderPath: "Ordnerpfad",
  add: "Hinzufügen",
  phoneFolders: "Ordner mit Musik auf dem Handy",
  permissionNeeded: "MusicCore braucht die Berechtigung „Musik und Audio“, um deine Dateien zu lesen.",
  grant: "Erlauben",
  scanNow: "Jetzt einlesen",
  scanning: "Lese ein … {seen} Dateien, {changed} neu oder geändert",
  scanDone: "Fertig: {added} neu, {updated} geändert, {removed} entfernt",
  scanErrors: "{n} Datei konnte nicht gelesen werden|{n} Dateien konnten nicht gelesen werden",
  stop: "Stopp",
  equalizer: "Equalizer",
  enabled: "An",
  preamp: "Vorverstärkung",
  preset: "Voreinstellung",
  presetFlat: "Neutral",
  presetBass: "Mehr Bass",
  presetTreble: "Mehr Höhen",
  presetVocal: "Stimme",
  presetLoudness: "Loudness",
  presetFocus: "Fokus (weich)",
  sleepTimer: "Schlaf-Timer",
  sleepOff: "Aus",
  sleepMinutes: "{n} min",
  sleepEndOfTrack: "Nach diesem Titel",
  sleepActive: "Stoppt um {time}",
  sleepActiveEot: "Stoppt nach diesem Titel",
  language: "Sprache",
  about: "Info",
  apiVersion: "Schnittstelle v{v} · {platform}",
  privacy: "Keine Telemetrie, keine Werbung. Deine Musik bleibt auf deinem Gerät.",
  error: "Fehler",
  nothingPlaying: "Nichts wird gespielt",
  seek: "Position",
};

export type TextKey = keyof typeof de;

const en: Record<TextKey, string> = {
  songs: "Songs",
  albums: "Albums",
  artists: "Artists",
  playlists: "Playlists",
  queue: "Queue",
  settings: "Settings",
  search: "Search …",
  local: "Local",
  localHint: "File on this device",
  unknownArtist: "Unknown artist",
  unknownAlbum: "Unknown album",
  playAll: "Play all",
  shuffleAll: "Shuffle",
  play: "Play",
  pause: "Pause",
  next: "Next",
  previous: "Previous",
  shuffle: "Shuffle",
  repeatOff: "Repeat: off",
  repeatAll: "Repeat all",
  repeatOne: "Repeat one",
  volume: "Volume",
  favorite: "Favorite",
  favorites: "Favorites",
  playNext: "Play next",
  addToQueue: "Add to queue",
  addToPlaylist: "Add to playlist",
  newPlaylist: "New playlist",
  playlistName: "Playlist name",
  create: "Create",
  cancel: "Cancel",
  rename: "Rename",
  delete: "Delete",
  remove: "Remove",
  more: "More",
  moveUp: "Move up",
  moveDown: "Move down",
  clearQueue: "Clear queue",
  emptyQueue: "The queue is empty.",
  emptyLibrary: "No music yet. Add a music folder in Settings.",
  emptyPlaylist: "This playlist is empty.",
  noPlaylists: "No playlists yet.",
  missingFile: "File missing on this device",
  tracksCount: "{n} song|{n} songs",
  albumsCount: "{n} album|{n} albums",
  back: "Back",
  sortBy: "Sort",
  sortArtist: "Artist",
  sortTitle: "Title",
  sortAlbum: "Album",
  sortAdded: "Recently added",
  sortDuration: "Duration",
  sortPlayCount: "Most played",
  folders: "Music folders",
  addFolder: "Add folder",
  folderPath: "Folder path",
  add: "Add",
  phoneFolders: "Folders with music on this phone",
  permissionNeeded: "MusicCore needs the “Music and audio” permission to read your files.",
  grant: "Allow",
  scanNow: "Scan now",
  scanning: "Scanning … {seen} files, {changed} new or changed",
  scanDone: "Done: {added} new, {updated} changed, {removed} removed",
  scanErrors: "{n} file could not be read|{n} files could not be read",
  stop: "Stop",
  equalizer: "Equalizer",
  enabled: "On",
  preamp: "Preamp",
  preset: "Preset",
  presetFlat: "Flat",
  presetBass: "Bass boost",
  presetTreble: "Treble boost",
  presetVocal: "Vocal",
  presetLoudness: "Loudness",
  presetFocus: "Focus (soft)",
  sleepTimer: "Sleep timer",
  sleepOff: "Off",
  sleepMinutes: "{n} min",
  sleepEndOfTrack: "After this song",
  sleepActive: "Stops at {time}",
  sleepActiveEot: "Stops after this song",
  language: "Language",
  about: "About",
  apiVersion: "Interface v{v} · {platform}",
  privacy: "No telemetry, no ads. Your music stays on your device.",
  error: "Error",
  nothingPlaying: "Nothing playing",
  seek: "Position",
};

const dicts: Record<Lang, Record<TextKey, string>> = { de, en };

function detect(): Lang {
  try {
    const ff = localStorage.getItem("ff.lang");
    if (ff === "de" || ff === "en") return ff;
    const own = localStorage.getItem("musiccore.lang");
    if (own === "de" || own === "en") return own;
  } catch {
    /* storage blocked */
  }
  return typeof navigator !== "undefined" && /^de/i.test(navigator.language) ? "de" : "en";
}

let current: Lang = detect();

export const getLanguage = (): Lang => current;

/** Standalone app only; inside FocusForest pass the `lang` prop instead. */
export function setLanguage(l: Lang) {
  current = l;
  try {
    localStorage.setItem("musiccore.lang", l);
  } catch {
    /* ignore */
  }
}

export function translate(lang: Lang, key: TextKey, vars?: Record<string, string | number>): string {
  let s = dicts[lang][key] ?? de[key];
  // "singular|plural" strings pick by {n}.
  if (s.includes("|")) s = s.split("|")[vars?.n === 1 ? 0 : 1];
  if (vars) for (const [k, v] of Object.entries(vars)) s = s.replace(`{${k}}`, String(v));
  return s;
}

export const locale = (lang: Lang) => (lang === "de" ? "de-DE" : "en-GB");
