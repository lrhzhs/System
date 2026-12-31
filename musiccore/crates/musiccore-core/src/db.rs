//! SQLite library: folders, tracks, stats, playlists, settings.
//!
//! The UI never loads the whole library: lists are fetched in pages ([`Library::query`]),
//! and playing "all" only moves integer ids around ([`Library::query_ids`]).

use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};

use rusqlite::{params, params_from_iter, Connection, OptionalExtension, Row, ToSql, Transaction};
use serde::de::DeserializeOwned;
use serde::Serialize;
use xxhash_rust::xxh3::xxh3_64;

use crate::model::*;
use crate::{now_ms, Error, Result};

const SCHEMA_VERSION: i64 = 2;

const SCHEMA: &str = r#"
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS folders(
  id INTEGER PRIMARY KEY,
  path TEXT NOT NULL UNIQUE,
  added_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS tracks(
  id INTEGER PRIMARY KEY,
  uid TEXT NOT NULL,
  path TEXT NOT NULL UNIQUE,
  folder_id INTEGER NOT NULL REFERENCES folders(id) ON DELETE CASCADE,
  size INTEGER NOT NULL,
  mtime INTEGER NOT NULL,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  album TEXT NOT NULL,
  album_artist TEXT NOT NULL,
  track_no INTEGER,
  disc_no INTEGER,
  year INTEGER,
  genre TEXT NOT NULL,
  duration_ms INTEGER NOT NULL,
  codec TEXT NOT NULL,
  has_lyrics INTEGER NOT NULL DEFAULT 0,
  added_at INTEGER NOT NULL,
  search TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS tracks_uid ON tracks(uid);
CREATE INDEX IF NOT EXISTS tracks_folder ON tracks(folder_id);
CREATE INDEX IF NOT EXISTS tracks_artist ON tracks(artist COLLATE NOCASE);
CREATE INDEX IF NOT EXISTS tracks_album ON tracks(album COLLATE NOCASE);
CREATE INDEX IF NOT EXISTS tracks_title ON tracks(title COLLATE NOCASE);
-- One row per counted play (local songs), for the Start tab's listening stats. Kept 400 days.
CREATE TABLE IF NOT EXISTS play_log(
  at INTEGER NOT NULL,
  uid TEXT NOT NULL,
  ms INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS play_log_at ON play_log(at);
CREATE TABLE IF NOT EXISTS stats(
  uid TEXT PRIMARY KEY,
  play_count INTEGER NOT NULL DEFAULT 0,
  last_played INTEGER,
  favorite INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS playlists(
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS playlist_items(
  playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
  pos INTEGER NOT NULL,
  kind TEXT NOT NULL,
  ref TEXT NOT NULL,
  PRIMARY KEY(playlist_id, pos)
);
-- Lyrics found online, imported or transcribed (embedded and .lrc are read from the files).
-- missing=1 remembers "LRCLIB has nothing" so it is not asked again every time.
CREATE TABLE IF NOT EXISTS lyrics(
  uid TEXT NOT NULL,
  source TEXT NOT NULL,
  text TEXT NOT NULL,
  instrumental INTEGER NOT NULL DEFAULT 0,
  missing INTEGER NOT NULL DEFAULT 0,
  fetched_at INTEGER NOT NULL,
  PRIMARY KEY(uid, source)
);
CREATE TABLE IF NOT EXISTS lyrics_prefs(
  uid TEXT PRIMARY KEY,
  offset_ms INTEGER NOT NULL DEFAULT 0,
  source TEXT
);
-- Song details the user accepted from recognition; they win over the file's tags.
-- YouTube API data. Refreshed or deleted within 30 days (YouTube API Services policies);
-- see ytdb.rs. A video's queue id is -yt_videos.id; AUTOINCREMENT so ids are never reused.
CREATE TABLE IF NOT EXISTS yt_videos(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  video_id TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  channel TEXT NOT NULL,
  duration_ms INTEGER NOT NULL DEFAULT 0,
  thumb TEXT NOT NULL DEFAULT '',
  embeddable INTEGER NOT NULL DEFAULT 1,
  fetched_at INTEGER NOT NULL,
  details_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS yt_playlists(
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  item_count INTEGER NOT NULL,
  thumb TEXT NOT NULL,
  pos INTEGER NOT NULL,
  special TEXT,
  hidden INTEGER NOT NULL DEFAULT 0,
  fetched_at INTEGER NOT NULL,
  items_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS yt_items(
  playlist_id TEXT NOT NULL REFERENCES yt_playlists(id) ON DELETE CASCADE,
  pos INTEGER NOT NULL,
  video_id TEXT NOT NULL,
  PRIMARY KEY(playlist_id, pos)
);
-- "This video is my local file X" (the user's choice).
CREATE TABLE IF NOT EXISTS yt_matches(
  video_id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  updated_at INTEGER NOT NULL
);
-- Sync (phase 5). Play counts per device: plays on two devices add up instead of one
-- overwriting the other. stats.play_count is their sum.
CREATE TABLE IF NOT EXISTS sync_plays(
  uid TEXT NOT NULL,
  device TEXT NOT NULL,
  count INTEGER NOT NULL,
  last_played INTEGER,
  PRIMARY KEY(uid, device)
);
-- Deletions to pass on to other devices (kind: playlist | lyrics), kept 90 days.
CREATE TABLE IF NOT EXISTS sync_tombstones(
  kind TEXT NOT NULL,
  key TEXT NOT NULL,
  at INTEGER NOT NULL,
  PRIMARY KEY(kind, key)
);
-- What sync did, shown to the user (conflicts, errors, transfers).
CREATE TABLE IF NOT EXISTS sync_log(
  id INTEGER PRIMARY KEY,
  at INTEGER NOT NULL,
  kind TEXT NOT NULL,
  item TEXT NOT NULL DEFAULT '',
  detail TEXT NOT NULL DEFAULT ''
);
-- The libraries of the other devices (their index files), for "on <device>" and downloads.
CREATE TABLE IF NOT EXISTS remote_devices(
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  platform TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  tracks INTEGER NOT NULL,
  etag TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS remote_tracks(
  device TEXT NOT NULL REFERENCES remote_devices(id) ON DELETE CASCADE,
  uid TEXT NOT NULL,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  album TEXT NOT NULL,
  duration_ms INTEGER NOT NULL,
  size INTEGER NOT NULL,
  ext TEXT NOT NULL,
  PRIMARY KEY(device, uid)
);
CREATE INDEX IF NOT EXISTS remote_tracks_uid ON remote_tracks(uid);
-- When another device last confirmed a YouTube video (so playlist entries survive on
-- devices without YouTube); same 30-day limit as yt_videos.
CREATE TABLE IF NOT EXISTS yt_seen(
  video_id TEXT PRIMARY KEY,
  seen_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS overrides(
  uid TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  album TEXT NOT NULL,
  mbid TEXT,
  updated_at INTEGER NOT NULL
);
"#;

/// "Album artist, else artist": how albums are grouped.
pub(crate) const AA: &str = "COALESCE(NULLIF(t.album_artist,''), t.artist)";

pub(crate) const TRACK_COLS: &str = "t.id, t.uid, t.path, t.title, t.artist, t.album, t.album_artist, t.track_no, t.disc_no, \
     t.year, t.genre, t.duration_ms, t.codec, \
     (t.has_lyrics OR EXISTS(SELECT 1 FROM lyrics l WHERE l.uid=t.uid AND l.missing=0 AND l.instrumental=0)), \
     COALESCE(s.favorite,0), COALESCE(s.play_count,0)";

pub(crate) fn track_from_row(r: &Row) -> rusqlite::Result<Track> {
    Ok(Track {
        id: r.get(0)?,
        uid: r.get(1)?,
        path: r.get(2)?,
        title: r.get(3)?,
        artist: r.get(4)?,
        album: r.get(5)?,
        album_artist: r.get(6)?,
        track_no: r.get(7)?,
        disc_no: r.get(8)?,
        year: r.get(9)?,
        genre: r.get(10)?,
        duration_ms: r.get::<_, i64>(11)? as u64,
        codec: r.get(12)?,
        has_lyrics: r.get::<_, i64>(13)? != 0,
        favorite: r.get::<_, i64>(14)? != 0,
        play_count: r.get::<_, i64>(15)? as u32,
        source: "local".into(),
        youtube: None,
    })
}

fn search_text(path: &Path, t: &TagInfo) -> String {
    let file = path.file_stem().and_then(|s| s.to_str()).unwrap_or("");
    format!("{} {} {} {} {} {}", t.title, t.artist, t.album, t.album_artist, t.genre, file).to_lowercase()
}

pub(crate) fn like_escape(w: &str) -> String {
    let mut s = String::with_capacity(w.len() + 2);
    s.push('%');
    for c in w.chars() {
        if matches!(c, '%' | '_' | '\\') {
            s.push('\\');
        }
        s.push(c);
    }
    s.push('%');
    s
}

fn new_id() -> String {
    static N: AtomicU64 = AtomicU64::new(0);
    let nanos = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
    let seed = format!("{nanos}:{}:{}", N.fetch_add(1, Ordering::Relaxed), std::process::id());
    format!("{:016x}", xxh3_64(seed.as_bytes()))
}

/// Normalised folder path used for comparison (forward slashes, no trailing slash).
fn norm(p: &str) -> String {
    let s = p.replace('\\', "/");
    let s = s.trim_end_matches('/');
    if s.is_empty() {
        "/".into()
    } else {
        s.to_string()
    }
}

fn is_inside(child: &str, parent: &str) -> bool {
    let (c, p) = (norm(child), norm(parent));
    let (c, p) = if cfg!(windows) { (c.to_lowercase(), p.to_lowercase()) } else { (c, p) };
    c == p || c.starts_with(&format!("{}/", p.trim_end_matches('/')))
}

/// What the scanner needs to know about an indexed file.
#[derive(Debug, Clone, Copy)]
pub struct Indexed {
    pub id: i64,
    pub size: u64,
    pub mtime: i64,
}

pub struct Library {
    pub(crate) conn: Connection,
}

impl Library {
    pub fn open(path: &Path) -> Result<Self> {
        if let Some(dir) = path.parent() {
            std::fs::create_dir_all(dir)?;
        }
        Self::init(Connection::open(path)?)
    }

    pub fn open_in_memory() -> Result<Self> {
        Self::init(Connection::open_in_memory()?)
    }

    fn init(conn: Connection) -> Result<Self> {
        // Small page cache: the library is paged, we do not need SQLite's default 2 MB.
        conn.execute_batch("PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA cache_size=-512; PRAGMA synchronous=NORMAL;")?;
        conn.execute_batch(SCHEMA)?;
        let lib = Self { conn };
        lib.migrate()?;
        lib.set_setting("schemaVersion", &SCHEMA_VERSION)?;
        Ok(lib)
    }

    fn has_column(&self, table: &str, col: &str) -> Result<bool> {
        let mut st = self.conn.prepare(&format!("PRAGMA table_info({table})"))?;
        let names = st.query_map([], |r| r.get::<_, String>(1))?.collect::<rusqlite::Result<Vec<_>>>()?;
        Ok(names.iter().any(|n| n == col))
    }

    /// Schema 1 → 2 (sync): new columns; existing favorites and play counts become this device's.
    fn migrate(&self) -> Result<()> {
        for (table, col, decl) in [
            ("playlist_items", "hint", "TEXT"),
            ("playlists", "changed_by", "TEXT NOT NULL DEFAULT ''"),
            ("stats", "fav_at", "INTEGER NOT NULL DEFAULT 0"),
            ("lyrics_prefs", "updated_at", "INTEGER NOT NULL DEFAULT 0"),
        ] {
            if !self.has_column(table, col)? {
                self.conn.execute_batch(&format!("ALTER TABLE {table} ADD COLUMN {col} {decl}"))?;
                if (table, col) == ("stats", "fav_at") {
                    self.conn.execute_batch("UPDATE stats SET fav_at=updated_at WHERE favorite=1")?;
                }
            }
        }
        let me = self.device_id()?;
        if self.get_setting::<bool>("syncPlaysReady") != Some(true) {
            self.conn.execute(
                "INSERT OR IGNORE INTO sync_plays(uid,device,count,last_played) SELECT uid, ?1, play_count, last_played FROM stats WHERE play_count>0",
                [&me],
            )?;
            self.set_setting("syncPlaysReady", &true)?;
        }
        Ok(())
    }

    /// This installation's id (random, made once). Sync tells devices apart by it.
    pub fn device_id(&self) -> Result<String> {
        if let Some(id) = self.get_setting::<String>("deviceId") {
            return Ok(id);
        }
        let id = new_id();
        self.set_setting("deviceId", &id)?;
        Ok(id)
    }

    // ---------------------------------------------------------------- settings

    pub fn get_setting<T: DeserializeOwned>(&self, key: &str) -> Option<T> {
        let raw: Option<String> = self.conn.query_row("SELECT value FROM meta WHERE key=?1", [key], |r| r.get(0)).optional().ok().flatten();
        raw.and_then(|s| serde_json::from_str(&s).ok())
    }

    pub fn set_setting<T: Serialize + ?Sized>(&self, key: &str, value: &T) -> Result<()> {
        let v = serde_json::to_string(value)?;
        self.conn
            .execute("INSERT INTO meta(key,value) VALUES(?1,?2) ON CONFLICT(key) DO UPDATE SET value=excluded.value", params![key, v])?;
        Ok(())
    }

    // ----------------------------------------------------------------- folders

    pub fn folders(&self) -> Result<Vec<Folder>> {
        let mut st = self
            .conn
            .prepare("SELECT f.id, f.path, (SELECT COUNT(*) FROM tracks t WHERE t.folder_id=f.id) FROM folders f ORDER BY f.path")?;
        let rows = st.query_map([], |r| Ok(Folder { id: r.get(0)?, path: r.get(1)?, tracks: r.get::<_, i64>(2)? as u32 }))?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Adds a music folder. Nested folders are refused so a file is never indexed twice.
    pub fn add_folder(&self, path: &str) -> Result<Folder> {
        let path = path.trim();
        if path.is_empty() {
            return Err(Error::Other("empty folder path".into()));
        }
        for f in self.folders()? {
            if is_inside(path, &f.path) || is_inside(&f.path, path) {
                return Err(Error::Other(format!("overlaps with library folder {}", f.path)));
            }
        }
        self.conn.execute("INSERT INTO folders(path, added_at) VALUES(?1, ?2)", params![path, now_ms()])?;
        Ok(Folder { id: self.conn.last_insert_rowid(), path: path.to_string(), tracks: 0 })
    }

    /// Removes a folder and its tracks from the index (files on disk are never touched).
    pub fn remove_folder(&self, id: i64) -> Result<()> {
        self.conn.execute("DELETE FROM tracks WHERE folder_id=?1", [id])?;
        self.conn.execute("DELETE FROM folders WHERE id=?1", [id])?;
        Ok(())
    }

    // ------------------------------------------------------------ scan helpers

    pub fn folder_index(&self, folder_id: i64) -> Result<HashMap<String, Indexed>> {
        let mut st = self.conn.prepare("SELECT path, id, size, mtime FROM tracks WHERE folder_id=?1")?;
        let rows = st.query_map([folder_id], |r| {
            Ok((r.get::<_, String>(0)?, Indexed { id: r.get(1)?, size: r.get::<_, i64>(2)? as u64, mtime: r.get(3)? }))
        })?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn transaction(&mut self) -> Result<Transaction<'_>> {
        Ok(self.conn.transaction()?)
    }

    /// Inserts or updates one file; returns true if it was new.
    pub fn upsert_track(tx: &Transaction, folder_id: i64, path: &Path, size: u64, mtime: i64, uid: &str, t: &TagInfo) -> Result<bool> {
        let p = path.to_string_lossy();
        let over: Option<(String, String, String)> = tx
            .query_row("SELECT title, artist, album FROM overrides WHERE uid=?1", [uid], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))
            .optional()?;
        let patched;
        let t = match over {
            Some((title, artist, album)) => {
                patched = TagInfo { title, artist, album, ..t.clone() };
                &patched
            }
            None => t,
        };
        let existed: bool = tx.query_row("SELECT 1 FROM tracks WHERE path=?1", [p.as_ref()], |_| Ok(())).optional()?.is_some();
        tx.execute(
            "INSERT INTO tracks(uid,path,folder_id,size,mtime,title,artist,album,album_artist,track_no,disc_no,year,genre,
                                duration_ms,codec,has_lyrics,added_at,search)
             VALUES(?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16,?17,?18)
             ON CONFLICT(path) DO UPDATE SET uid=excluded.uid, folder_id=excluded.folder_id, size=excluded.size,
               mtime=excluded.mtime, title=excluded.title, artist=excluded.artist, album=excluded.album,
               album_artist=excluded.album_artist, track_no=excluded.track_no, disc_no=excluded.disc_no,
               year=excluded.year, genre=excluded.genre, duration_ms=excluded.duration_ms, codec=excluded.codec,
               has_lyrics=excluded.has_lyrics, search=excluded.search",
            params![
                uid,
                p,
                folder_id,
                size as i64,
                mtime,
                t.title,
                t.artist,
                t.album,
                t.album_artist,
                t.track_no,
                t.disc_no,
                t.year,
                t.genre,
                t.duration_ms as i64,
                t.codec,
                t.has_lyrics as i64,
                now_ms(),
                search_text(path, t)
            ],
        )?;
        Ok(!existed)
    }

    pub fn delete_tracks(&mut self, ids: &[i64]) -> Result<()> {
        let tx = self.conn.transaction()?;
        {
            let mut st = tx.prepare("DELETE FROM tracks WHERE id=?1")?;
            for id in ids {
                st.execute([id])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    // ------------------------------------------------------------------ lyrics

    /// Stored lyrics rows for a song (all sources).
    pub fn lyrics_rows(&self, uid: &str) -> Result<Vec<StoredLyrics>> {
        let mut st = self.conn.prepare("SELECT source, text, instrumental, missing, fetched_at FROM lyrics WHERE uid=?1")?;
        let rows = st.query_map([uid], |r| {
            Ok(StoredLyrics {
                source: r.get(0)?,
                text: r.get(1)?,
                instrumental: r.get::<_, i64>(2)? != 0,
                missing: r.get::<_, i64>(3)? != 0,
                fetched_at: r.get(4)?,
            })
        })?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn put_lyrics(&self, uid: &str, source: &str, text: &str, instrumental: bool, missing: bool) -> Result<()> {
        self.conn.execute(
            "INSERT INTO lyrics(uid,source,text,instrumental,missing,fetched_at) VALUES(?1,?2,?3,?4,?5,?6)
             ON CONFLICT(uid,source) DO UPDATE SET text=excluded.text, instrumental=excluded.instrumental,
               missing=excluded.missing, fetched_at=excluded.fetched_at",
            params![uid, source, text, instrumental as i64, missing as i64, now_ms()],
        )?;
        if source == "imported" {
            self.conn.execute("DELETE FROM sync_tombstones WHERE kind='lyrics' AND key=?1", [uid])?;
        }
        Ok(())
    }

    pub fn delete_lyrics(&self, uid: &str, source: &str) -> Result<()> {
        let n = self.conn.execute("DELETE FROM lyrics WHERE uid=?1 AND source=?2", params![uid, source])?;
        if source == "imported" && n > 0 {
            self.tombstone("lyrics", uid, now_ms())?;
        }
        Ok(())
    }

    /// Remembers a deletion so sync passes it on.
    pub(crate) fn tombstone(&self, kind: &str, key: &str, at: i64) -> Result<()> {
        self.conn.execute(
            "INSERT INTO sync_tombstones(kind,key,at) VALUES(?1,?2,?3) ON CONFLICT(kind,key) DO UPDATE SET at=max(at,excluded.at)",
            params![kind, key, at],
        )?;
        Ok(())
    }

    /// (offset in ms, preferred source) for a song.
    pub fn lyrics_prefs(&self, uid: &str) -> Result<(i64, Option<String>)> {
        let v = self
            .conn
            .query_row("SELECT offset_ms, source FROM lyrics_prefs WHERE uid=?1", [uid], |r| Ok((r.get(0)?, r.get(1)?)))
            .optional()?;
        Ok(v.unwrap_or((0, None)))
    }

    pub fn set_lyrics_offset(&self, uid: &str, offset_ms: i64) -> Result<()> {
        self.conn.execute(
            "INSERT INTO lyrics_prefs(uid,offset_ms,updated_at) VALUES(?1,?2,?3)
             ON CONFLICT(uid) DO UPDATE SET offset_ms=excluded.offset_ms, updated_at=excluded.updated_at",
            params![uid, offset_ms, now_ms()],
        )?;
        Ok(())
    }

    pub fn set_lyrics_source(&self, uid: &str, source: Option<&str>) -> Result<()> {
        self.conn.execute(
            "INSERT INTO lyrics_prefs(uid,source,updated_at) VALUES(?1,?2,?3)
             ON CONFLICT(uid) DO UPDATE SET source=excluded.source, updated_at=excluded.updated_at",
            params![uid, source, now_ms()],
        )?;
        Ok(())
    }

    // --------------------------------------------------------------- overrides

    /// Applies details the user accepted (e.g. from recognition) to every copy of the song,
    /// and keeps them across rescans.
    pub fn set_override(&mut self, uid: &str, title: &str, artist: &str, album: &str, mbid: Option<&str>) -> Result<()> {
        self.set_override_at(uid, title, artist, album, mbid, now_ms())
    }

    /// [`Self::set_override`] with the time of the change (sync keeps the other device's time).
    pub fn set_override_at(&mut self, uid: &str, title: &str, artist: &str, album: &str, mbid: Option<&str>, at: i64) -> Result<()> {
        let tx = self.conn.transaction()?;
        tx.execute(
            "INSERT INTO overrides(uid,title,artist,album,mbid,updated_at) VALUES(?1,?2,?3,?4,?5,?6)
             ON CONFLICT(uid) DO UPDATE SET title=excluded.title, artist=excluded.artist, album=excluded.album,
               mbid=excluded.mbid, updated_at=excluded.updated_at",
            params![uid, title, artist, album, mbid, at],
        )?;
        let rows: Vec<(i64, String, String, String)> = {
            let mut st = tx.prepare("SELECT id, path, album_artist, genre FROM tracks WHERE uid=?1")?;
            let r = st.query_map([uid], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)))?;
            r.collect::<rusqlite::Result<_>>()?
        };
        for (id, path, album_artist, genre) in rows {
            let t = TagInfo { title: title.into(), artist: artist.into(), album: album.into(), album_artist, genre, ..Default::default() };
            tx.execute(
                "UPDATE tracks SET title=?1, artist=?2, album=?3, search=?4 WHERE id=?5",
                params![title, artist, album, search_text(Path::new(&path), &t), id],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    pub fn uid_of(&self, track_id: i64) -> Result<Option<String>> {
        Ok(self.conn.query_row("SELECT uid FROM tracks WHERE id=?1", [track_id], |r| r.get(0)).optional()?)
    }

    // ------------------------------------------------------------------ tracks

    /// A local track (positive id) or a YouTube video (negative id).
    pub fn track(&self, id: i64) -> Result<Option<Track>> {
        if id < 0 {
            return Ok(self.yt_tracks(&[id])?.remove(&id));
        }
        let sql = format!("SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid WHERE t.id=?1");
        Ok(self.conn.query_row(&sql, [id], track_from_row).optional()?)
    }

    pub fn track_count(&self) -> Result<u32> {
        Ok(self.conn.query_row("SELECT COUNT(*) FROM tracks", [], |r| r.get::<_, i64>(0))? as u32)
    }

    /// Tracks for the given ids, in the same order; unknown ids are skipped.
    pub fn tracks_by_ids(&self, ids: &[i64]) -> Result<Vec<Track>> {
        let neg: Vec<i64> = ids.iter().copied().filter(|i| *i < 0).collect();
        let mut map: HashMap<i64, Track> = if neg.is_empty() { HashMap::with_capacity(ids.len()) } else { self.yt_tracks(&neg)? };
        let pos: Vec<i64> = ids.iter().copied().filter(|i| *i > 0).collect();
        for chunk in pos.chunks(500) {
            let marks = vec!["?"; chunk.len()].join(",");
            let sql = format!("SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid WHERE t.id IN ({marks})");
            let mut st = self.conn.prepare(&sql)?;
            for t in st.query_map(params_from_iter(chunk.iter()), track_from_row)? {
                let t = t?;
                map.insert(t.id, t);
            }
        }
        Ok(ids.iter().filter_map(|id| map.get(id).cloned()).collect())
    }

    fn where_clause(q: &TrackQuery) -> (String, Vec<Box<dyn ToSql>>) {
        let mut w: Vec<String> = Vec::new();
        let mut p: Vec<Box<dyn ToSql>> = Vec::new();
        for word in q.search.split_whitespace() {
            w.push("t.search LIKE ? ESCAPE '\\'".into());
            p.push(Box::new(like_escape(&word.to_lowercase())));
        }
        if q.favorites_only {
            w.push("COALESCE(s.favorite,0)=1".into());
        }
        if let Some(a) = &q.artist {
            w.push("t.artist=?".into());
            p.push(Box::new(a.clone()));
        }
        if let Some(a) = &q.album {
            w.push("t.album=?".into());
            p.push(Box::new(a.clone()));
            if let Some(aa) = &q.album_artist {
                w.push(format!("{AA}=?"));
                p.push(Box::new(aa.clone()));
            }
        }
        let clause = if w.is_empty() { String::new() } else { format!("WHERE {}", w.join(" AND ")) };
        (clause, p)
    }

    fn order_clause(q: &TrackQuery) -> String {
        let dir = if q.descending { "DESC" } else { "ASC" };
        let album_order = "t.album COLLATE NOCASE, COALESCE(t.disc_no,0), COALESCE(t.track_no,0), t.title COLLATE NOCASE";
        let sort = if q.album.is_some() { SortKey::Album } else { q.sort };
        match sort {
            SortKey::Artist => format!("ORDER BY {AA} COLLATE NOCASE {dir}, {album_order}"),
            SortKey::Title => format!("ORDER BY t.title COLLATE NOCASE {dir}, t.artist COLLATE NOCASE"),
            SortKey::Album => {
                format!("ORDER BY t.album COLLATE NOCASE {dir}, COALESCE(t.disc_no,0), COALESCE(t.track_no,0), t.title COLLATE NOCASE")
            }
            SortKey::Added => format!("ORDER BY t.added_at {dir}, t.id {dir}"),
            SortKey::Duration => format!("ORDER BY t.duration_ms {dir}"),
            SortKey::PlayCount => format!("ORDER BY COALESCE(s.play_count,0) {dir}, t.title COLLATE NOCASE"),
        }
    }

    /// One page of tracks. `limit` is clamped to 1..=500 (default 100).
    pub fn query(&self, q: &TrackQuery) -> Result<Page<Track>> {
        let (wh, p) = Self::where_clause(q);
        let refs: Vec<&dyn ToSql> = p.iter().map(|b| b.as_ref()).collect();
        let total: i64 =
            self.conn.query_row(&format!("SELECT COUNT(*) FROM tracks t LEFT JOIN stats s ON s.uid=t.uid {wh}"), refs.as_slice(), |r| {
                r.get(0)
            })?;
        let limit = if q.limit == 0 { 100 } else { q.limit.min(500) };
        let sql = format!(
            "SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid {wh} {} LIMIT {limit} OFFSET {}",
            Self::order_clause(q),
            q.offset
        );
        let mut st = self.conn.prepare(&sql)?;
        let items = st.query_map(refs.as_slice(), track_from_row)?.collect::<rusqlite::Result<Vec<_>>>()?;
        Ok(Page { total: total as u32, offset: q.offset, items })
    }

    /// All ids matching the query, in display order (for "play all" / "shuffle all").
    pub fn query_ids(&self, q: &TrackQuery) -> Result<Vec<i64>> {
        let (wh, p) = Self::where_clause(q);
        let refs: Vec<&dyn ToSql> = p.iter().map(|b| b.as_ref()).collect();
        let sql = format!("SELECT t.id FROM tracks t LEFT JOIN stats s ON s.uid=t.uid {wh} {}", Self::order_clause(q));
        let mut st = self.conn.prepare(&sql)?;
        let v = st.query_map(refs.as_slice(), |r| r.get(0))?.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn albums(&self, search: &str) -> Result<Vec<AlbumRow>> {
        let q = TrackQuery { search: search.into(), ..Default::default() };
        let (wh, p) = Self::where_clause(&q);
        let refs: Vec<&dyn ToSql> = p.iter().map(|b| b.as_ref()).collect();
        let extra = if wh.is_empty() { "WHERE t.album<>''".to_string() } else { format!("{wh} AND t.album<>''") };
        let sql = format!(
            "SELECT t.album, {AA} aa, COUNT(*), MAX(t.year), MIN(t.id) FROM tracks t LEFT JOIN stats s ON s.uid=t.uid
             {extra} GROUP BY t.album, aa ORDER BY aa COLLATE NOCASE, t.album COLLATE NOCASE"
        );
        let mut st = self.conn.prepare(&sql)?;
        let rows = st.query_map(refs.as_slice(), |r| {
            Ok(AlbumRow {
                album: r.get(0)?,
                album_artist: r.get(1)?,
                tracks: r.get::<_, i64>(2)? as u32,
                year: r.get(3)?,
                cover_track_id: r.get(4)?,
            })
        })?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn artists(&self, search: &str) -> Result<Vec<ArtistRow>> {
        let q = TrackQuery { search: search.into(), ..Default::default() };
        let (wh, p) = Self::where_clause(&q);
        let refs: Vec<&dyn ToSql> = p.iter().map(|b| b.as_ref()).collect();
        let sql = format!(
            "SELECT t.artist, COUNT(*), COUNT(DISTINCT t.album) FROM tracks t LEFT JOIN stats s ON s.uid=t.uid
             {wh} GROUP BY t.artist ORDER BY t.artist COLLATE NOCASE"
        );
        let mut st = self.conn.prepare(&sql)?;
        let rows = st.query_map(refs.as_slice(), |r| {
            Ok(ArtistRow { artist: r.get(0)?, tracks: r.get::<_, i64>(1)? as u32, albums: r.get::<_, i64>(2)? as u32 })
        })?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    // ------------------------------------------------------------------- stats

    pub fn record_play(&self, uid: &str) -> Result<()> {
        let now = now_ms();
        self.conn.execute(
            "INSERT INTO stats(uid, play_count, last_played, updated_at) VALUES(?1, 1, ?2, ?2)
             ON CONFLICT(uid) DO UPDATE SET play_count=play_count+1, last_played=?2, updated_at=?2",
            params![uid, now],
        )?;
        let me = self.device_id()?;
        self.conn.execute(
            "INSERT INTO sync_plays(uid,device,count,last_played) VALUES(?1,?2,1,?3)
             ON CONFLICT(uid,device) DO UPDATE SET count=count+1, last_played=?3",
            params![uid, me, now],
        )?;
        self.conn.execute(
            "INSERT INTO play_log(at, uid, ms) SELECT ?1, ?2, COALESCE((SELECT duration_ms FROM tracks WHERE uid=?2 LIMIT 1), 0)",
            params![now, uid],
        )?;
        self.conn.execute("DELETE FROM play_log WHERE at < ?1", [now - 400 * 86_400_000])?;
        Ok(())
    }

    pub fn set_favorite(&self, uid: &str, on: bool) -> Result<()> {
        self.conn.execute(
            "INSERT INTO stats(uid, favorite, updated_at, fav_at) VALUES(?1, ?2, ?3, ?3)
             ON CONFLICT(uid) DO UPDATE SET favorite=?2, updated_at=?3, fav_at=?3",
            params![uid, on as i64, now_ms()],
        )?;
        Ok(())
    }

    // --------------------------------------------------------------- playlists

    pub fn playlists(&self) -> Result<Vec<Playlist>> {
        let mut st = self.conn.prepare(
            "SELECT p.id, p.name, p.updated_at, COUNT(i.pos), COALESCE(SUM(COALESCE(d.duration_ms, y.duration_ms)),0)
             FROM playlists p
             LEFT JOIN playlist_items i ON i.playlist_id=p.id
             LEFT JOIN (SELECT uid, MIN(duration_ms) duration_ms FROM tracks GROUP BY uid) d
                    ON i.kind='local' AND d.uid=i.ref
             LEFT JOIN yt_videos y ON i.kind='youtube' AND y.video_id=i.ref
             GROUP BY p.id ORDER BY p.name COLLATE NOCASE",
        )?;
        let rows = st.query_map([], |r| {
            Ok(Playlist {
                id: r.get(0)?,
                name: r.get(1)?,
                updated_at: r.get(2)?,
                items: r.get::<_, i64>(3)? as u32,
                duration_ms: r.get::<_, i64>(4)? as u64,
            })
        })?;
        let v = rows.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn create_playlist(&self, name: &str) -> Result<Playlist> {
        let name = name.trim();
        if name.is_empty() {
            return Err(Error::Other("empty playlist name".into()));
        }
        let id = new_id();
        let now = now_ms();
        self.conn.execute("INSERT INTO playlists(id,name,created_at,updated_at) VALUES(?1,?2,?3,?3)", params![id, name, now])?;
        Ok(Playlist { id, name: name.into(), items: 0, duration_ms: 0, updated_at: now })
    }

    pub fn rename_playlist(&self, id: &str, name: &str) -> Result<()> {
        let name = name.trim();
        if name.is_empty() {
            return Err(Error::Other("empty playlist name".into()));
        }
        self.conn.execute("UPDATE playlists SET name=?2, updated_at=?3, changed_by='' WHERE id=?1", params![id, name, now_ms()])?;
        Ok(())
    }

    pub fn delete_playlist(&self, id: &str) -> Result<()> {
        self.conn.execute("DELETE FROM playlist_items WHERE playlist_id=?1", [id])?;
        let n = self.conn.execute("DELETE FROM playlists WHERE id=?1", [id])?;
        if n > 0 {
            self.tombstone("playlist", id, now_ms())?;
        }
        Ok(())
    }

    pub(crate) fn raw_items(&self, id: &str) -> Result<Vec<RawItem>> {
        let mut st = self.conn.prepare("SELECT kind, ref, hint FROM playlist_items WHERE playlist_id=?1 ORDER BY pos")?;
        let v = st
            .query_map([id], |r| {
                let hint: Option<String> = r.get(2)?;
                Ok(RawItem { kind: r.get(0)?, r#ref: r.get(1)?, hint: hint.and_then(|h| serde_json::from_str(&h).ok()) })
            })?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    fn write_items(&mut self, id: &str, items: &[RawItem]) -> Result<()> {
        let exists: bool = self.conn.query_row("SELECT 1 FROM playlists WHERE id=?1", [id], |_| Ok(())).optional()?.is_some();
        if !exists {
            return Err(Error::Other("playlist not found".into()));
        }
        let tx = self.conn.transaction()?;
        tx.execute("DELETE FROM playlist_items WHERE playlist_id=?1", [id])?;
        {
            let mut st = tx.prepare("INSERT INTO playlist_items(playlist_id,pos,kind,ref,hint) VALUES(?1,?2,?3,?4,?5)")?;
            for (i, it) in items.iter().enumerate() {
                let hint = it.hint.as_ref().map(serde_json::to_string).transpose()?;
                st.execute(params![id, i as i64, it.kind, it.r#ref, hint])?;
            }
        }
        tx.execute("UPDATE playlists SET updated_at=?2, changed_by='' WHERE id=?1", params![id, now_ms()])?;
        tx.commit()?;
        Ok(())
    }

    /// Appends tracks (by library id; negative = YouTube video) to a playlist.
    pub fn add_tracks_to_playlist(&mut self, id: &str, track_ids: &[i64]) -> Result<()> {
        let mut items = self.raw_items(id)?;
        for t in self.tracks_by_ids(track_ids)? {
            match t.youtube {
                Some(y) => items.push(RawItem { kind: "youtube".into(), r#ref: y.video_id, hint: None }),
                None => {
                    let hint = Some(Hint::of(&t));
                    items.push(RawItem { kind: "local".into(), r#ref: t.uid, hint })
                }
            }
        }
        self.write_items(id, &items)
    }

    pub fn remove_from_playlist(&mut self, id: &str, positions: &[u32]) -> Result<()> {
        let items: Vec<_> =
            self.raw_items(id)?.into_iter().enumerate().filter(|(i, _)| !positions.contains(&(*i as u32))).map(|(_, x)| x).collect();
        self.write_items(id, &items)
    }

    pub fn move_in_playlist(&mut self, id: &str, from: u32, to: u32) -> Result<()> {
        let mut items = self.raw_items(id)?;
        let (from, to) = (from as usize, to as usize);
        if from >= items.len() || to >= items.len() {
            return Err(Error::Other("position out of range".into()));
        }
        let it = items.remove(from);
        items.insert(to, it);
        self.write_items(id, &items)
    }

    pub fn tracks_by_uid(&self, uids: &[&str]) -> Result<HashMap<String, Track>> {
        let mut map = HashMap::new();
        for chunk in uids.chunks(500) {
            let marks = vec!["?"; chunk.len()].join(",");
            let sql = format!("SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid WHERE t.uid IN ({marks}) ORDER BY t.id");
            let mut st = self.conn.prepare(&sql)?;
            for t in st.query_map(params_from_iter(chunk.iter()), track_from_row)? {
                let t = t?;
                map.entry(t.uid.clone()).or_insert(t);
            }
        }
        Ok(map)
    }

    pub fn playlist_items(&self, id: &str) -> Result<Vec<PlaylistItem>> {
        let raw = self.raw_items(id)?;
        let uids: Vec<&str> = raw.iter().filter(|x| x.kind == "local").map(|x| x.r#ref.as_str()).collect();
        let map = self.tracks_by_uid(&uids)?;
        let vids: Vec<&str> = raw.iter().filter(|x| x.kind == "youtube").map(|x| x.r#ref.as_str()).collect();
        let yt = self.yt_tracks_by_video(&vids)?;
        let mut out = Vec::with_capacity(raw.len());
        for (i, it) in raw.into_iter().enumerate() {
            let track = match it.kind.as_str() {
                // Another device's copy of the song may differ (other format, re-tagged):
                // then the hint (title, artist, length) finds this device's copy.
                "local" => match map.get(&it.r#ref) {
                    Some(t) => Some(t.clone()),
                    None => match &it.hint {
                        Some(h) => self.track_by_hint(h)?,
                        None => None,
                    },
                },
                "youtube" => yt.get(&it.r#ref).cloned(),
                _ => None,
            };
            out.push(PlaylistItem { pos: i as u32, kind: it.kind, r#ref: it.r#ref, track, hint: it.hint });
        }
        Ok(out)
    }

    /// The one local song that matches a hint (same title and artist, length within 3 s).
    pub fn track_by_hint(&self, h: &Hint) -> Result<Option<Track>> {
        if h.t.trim().is_empty() {
            return Ok(None);
        }
        let sql = format!(
            "SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid
             WHERE t.title=?1 COLLATE NOCASE AND t.artist=?2 COLLATE NOCASE AND abs(t.duration_ms-?3) <= 3000 LIMIT 3"
        );
        let mut st = self.conn.prepare(&sql)?;
        let found = st.query_map(params![h.t.trim(), h.a.trim(), h.d as i64], track_from_row)?.collect::<rusqlite::Result<Vec<_>>>()?;
        let first_uid = found.first().map(|t| t.uid.clone());
        // Several different songs fit: do not guess.
        if found.iter().any(|t| Some(&t.uid) != first_uid.as_ref()) {
            return Ok(None);
        }
        Ok(found.into_iter().next())
    }

    /// Ids to queue for a playlist, in order: local files, and YouTube videos
    /// (as their matched local file when there is one).
    pub fn playlist_track_ids(&self, id: &str) -> Result<Vec<i64>> {
        Ok(self.playlist_items(id)?.into_iter().filter_map(|i| i.track.and_then(|t| crate::ytdb::queue_id(&t))).collect())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn info(title: &str, artist: &str, album: &str, n: u32) -> TagInfo {
        TagInfo {
            title: title.into(),
            artist: artist.into(),
            album: album.into(),
            track_no: Some(n),
            duration_ms: 1000 * n as u64,
            codec: "mp3".into(),
            ..Default::default()
        }
    }

    fn seed(lib: &mut Library) -> i64 {
        let f = lib.add_folder("/music").unwrap();
        let tx = lib.transaction().unwrap();
        let rows =
            [("Song B", "Zed", "Second", 2), ("Song A", "Zed", "Second", 1), ("Über", "Ärzte", "First", 1), ("Lonely", "Abba", "", 1)];
        for (i, (t, a, al, n)) in rows.iter().enumerate() {
            let p = format!("/music/{i}.mp3");
            Library::upsert_track(&tx, f.id, Path::new(&p), 10, 1, &format!("uid{i}"), &info(t, a, al, *n)).unwrap();
        }
        tx.commit().unwrap();
        f.id
    }

    #[test]
    fn paging_search_and_sort() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let all = lib.query(&TrackQuery { limit: 2, ..Default::default() }).unwrap();
        assert_eq!(all.total, 4);
        assert_eq!(all.items.len(), 2);
        assert_eq!(all.items[0].artist, "Abba");

        let s = lib.query(&TrackQuery { search: "über".into(), ..Default::default() }).unwrap();
        assert_eq!(s.total, 1);
        assert_eq!(s.items[0].title, "Über");

        let s = lib.query(&TrackQuery { search: "zed song".into(), ..Default::default() }).unwrap();
        assert_eq!(s.total, 2);
        assert_eq!(lib.query(&TrackQuery { search: "100%".into(), ..Default::default() }).unwrap().total, 0);

        let alb = lib.query(&TrackQuery { album: Some("Second".into()), album_artist: Some("Zed".into()), ..Default::default() }).unwrap();
        assert_eq!(alb.items.iter().map(|t| t.title.as_str()).collect::<Vec<_>>(), ["Song A", "Song B"]);

        let ids = lib.query_ids(&TrackQuery { sort: SortKey::Title, ..Default::default() }).unwrap();
        assert_eq!(lib.tracks_by_ids(&ids).unwrap()[0].title, "Lonely");
        assert_eq!(lib.albums("").unwrap().len(), 2);
        assert_eq!(lib.artists("").unwrap().len(), 3);
    }

    #[test]
    fn upsert_updates_in_place() {
        let mut lib = Library::open_in_memory().unwrap();
        let fid = seed(&mut lib);
        let tx = lib.transaction().unwrap();
        let new = Library::upsert_track(&tx, fid, Path::new("/music/0.mp3"), 11, 2, "uidX", &info("Renamed", "Zed", "Second", 2)).unwrap();
        tx.commit().unwrap();
        assert!(!new);
        assert_eq!(lib.track_count().unwrap(), 4);
        assert_eq!(lib.query(&TrackQuery { search: "renamed".into(), ..Default::default() }).unwrap().total, 1);
    }

    #[test]
    fn nested_folders_are_refused_and_remove_cascades() {
        let mut lib = Library::open_in_memory().unwrap();
        let fid = seed(&mut lib);
        assert!(lib.add_folder("/music/sub").is_err());
        assert!(lib.add_folder("/").is_err());
        assert!(lib.add_folder("/musicals").is_ok());
        lib.remove_folder(fid).unwrap();
        assert_eq!(lib.track_count().unwrap(), 0);
    }

    #[test]
    fn stats_and_favorites() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        lib.record_play("uid2").unwrap();
        lib.record_play("uid2").unwrap();
        lib.set_favorite("uid2", true).unwrap();
        let favs = lib.query(&TrackQuery { favorites_only: true, ..Default::default() }).unwrap();
        assert_eq!(favs.total, 1);
        assert_eq!(favs.items[0].play_count, 2);
        assert!(favs.items[0].favorite);
        lib.set_favorite("uid2", false).unwrap();
        assert_eq!(lib.query(&TrackQuery { favorites_only: true, ..Default::default() }).unwrap().total, 0);
    }

    #[test]
    fn playlists_crud_and_order() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let ids = lib.query_ids(&TrackQuery::default()).unwrap();
        let p = lib.create_playlist("Focus").unwrap();
        assert!(lib.create_playlist("  ").is_err());
        lib.add_tracks_to_playlist(&p.id, &ids[..3]).unwrap();
        lib.move_in_playlist(&p.id, 0, 2).unwrap();
        let got = lib.playlist_track_ids(&p.id).unwrap();
        assert_eq!(got, vec![ids[1], ids[2], ids[0]]);
        lib.remove_from_playlist(&p.id, &[1]).unwrap();
        assert_eq!(lib.playlist_track_ids(&p.id).unwrap(), vec![ids[1], ids[0]]);
        let pl = &lib.playlists().unwrap()[0];
        assert_eq!(pl.items, 2);
        assert!(pl.duration_ms > 0);
        lib.rename_playlist(&p.id, "Deep work").unwrap();
        assert_eq!(lib.playlists().unwrap()[0].name, "Deep work");
        lib.delete_playlist(&p.id).unwrap();
        assert!(lib.playlists().unwrap().is_empty());
    }

    #[test]
    fn settings_roundtrip() {
        let lib = Library::open_in_memory().unwrap();
        lib.set_setting("eq", &vec![1.0f32, -2.0]).unwrap();
        assert_eq!(lib.get_setting::<Vec<f32>>("eq"), Some(vec![1.0, -2.0]));
        assert_eq!(lib.get_setting::<u32>("missing"), None);
    }

    #[test]
    fn lyrics_cache_and_prefs() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let id = lib.query(&TrackQuery { search: "lonely".into(), ..Default::default() }).unwrap().items[0].id;
        assert!(!lib.track(id).unwrap().unwrap().has_lyrics);
        lib.put_lyrics("uid3", "lrclib", "", false, true).unwrap();
        assert!(!lib.track(id).unwrap().unwrap().has_lyrics, "a remembered miss is not lyrics");
        lib.put_lyrics("uid3", "lrclib", "[00:01.00]hi", false, false).unwrap();
        lib.put_lyrics("uid3", "imported", "hello", false, false).unwrap();
        assert!(lib.track(id).unwrap().unwrap().has_lyrics);
        let rows = lib.lyrics_rows("uid3").unwrap();
        assert_eq!(rows.len(), 2);
        assert!(rows.iter().any(|r| r.source == "lrclib" && r.text == "[00:01.00]hi" && !r.missing));
        lib.delete_lyrics("uid3", "imported").unwrap();
        assert_eq!(lib.lyrics_rows("uid3").unwrap().len(), 1);

        assert_eq!(lib.lyrics_prefs("uid3").unwrap(), (0, None));
        lib.set_lyrics_offset("uid3", -250).unwrap();
        lib.set_lyrics_source("uid3", Some("embedded")).unwrap();
        assert_eq!(lib.lyrics_prefs("uid3").unwrap(), (-250, Some("embedded".into())));
        lib.set_lyrics_source("uid3", None).unwrap();
        assert_eq!(lib.lyrics_prefs("uid3").unwrap(), (-250, None));
    }

    #[test]
    fn overrides_apply_now_and_survive_rescan() {
        let mut lib = Library::open_in_memory().unwrap();
        let fid = seed(&mut lib);
        lib.set_override("uid3", "Lonely Night", "Abba", "Gold", Some("mbid-1")).unwrap();
        let found = lib.query(&TrackQuery { search: "gold".into(), ..Default::default() }).unwrap();
        assert_eq!(found.total, 1);
        assert_eq!(found.items[0].title, "Lonely Night");
        // The file changes and is read again: the accepted details stay.
        let tx = lib.transaction().unwrap();
        Library::upsert_track(&tx, fid, Path::new("/music/3.mp3"), 99, 9, "uid3", &info("Lonely", "Abba", "", 1)).unwrap();
        tx.commit().unwrap();
        let t = lib.query(&TrackQuery { search: "lonely".into(), ..Default::default() }).unwrap().items[0].clone();
        assert_eq!((t.title.as_str(), t.album.as_str()), ("Lonely Night", "Gold"));
        assert_eq!(lib.uid_of(t.id).unwrap().as_deref(), Some("uid3"));
    }
}
