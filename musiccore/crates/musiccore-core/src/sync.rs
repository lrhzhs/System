//! Sync between devices through the user's Nextcloud (the account FocusForest uses).
//!
//! Files in the Nextcloud, next to FocusForest's:
//!
//! ```text
//! musiccore/state.json           shared: playlists, favorites, play counts, lyrics fixes, settings
//! musiccore/devices/<id>.json    each device's library index (what songs it has)
//! musiccore/files/<uid>.<ext>    music files, only if the user turns uploading on
//! ```
//!
//! `state.json` is merged record by record. Conflicts (both devices changed the same thing
//! since they last synced) are resolved last-write-wins and written to the sync log the
//! user can read. Play counts are kept per device and added up, so they never conflict.
//! Deletions travel as tombstones for 90 days. Songs are named by their content id (uid);
//! a hint (title, artist, length) finds the same song when two devices have different files.

use std::collections::{BTreeMap, HashSet};
use std::sync::Mutex;

use rusqlite::{params, OptionalExtension};
use serde::{Deserialize, Serialize};

use crate::dav::{Dav, Put};
use crate::db::Library;
use crate::model::Hint;
use crate::youtube::{MAX_AGE_MS, UID_PREFIX};
use crate::{now_ms, Error, Result};

pub const DIR: &str = "musiccore";
pub const STATE_FILE: &str = "musiccore/state.json";
pub const DEVICES_DIR: &str = "musiccore/devices";
pub const FILES_DIR: &str = "musiccore/files";
/// Format of state.json. A newer format is not touched by this version.
pub const DOC_VERSION: u32 = 1;
pub const TOMBSTONE_TTL_MS: i64 = 90 * 24 * 3600 * 1000;
const LOG_KEEP: i64 = 300;

// ----------------------------------------------------------------- the document

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Doc {
    pub version: u32,
    #[serde(default)]
    pub devices: BTreeMap<String, DeviceName>,
    #[serde(default)]
    pub playlists: BTreeMap<String, SPlaylist>,
    #[serde(default)]
    pub songs: BTreeMap<String, SSong>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub settings: Option<Stamped<serde_json::Value>>,
}

impl Default for Doc {
    fn default() -> Self {
        Self { version: DOC_VERSION, devices: BTreeMap::new(), playlists: BTreeMap::new(), songs: BTreeMap::new(), settings: None }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DeviceName {
    pub name: String,
    pub platform: String,
    /// Last sync of that device.
    pub seen: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SPlaylist {
    pub name: String,
    pub created: i64,
    /// Last change.
    pub at: i64,
    /// Device that made it.
    pub dev: String,
    #[serde(default, skip_serializing_if = "is_false")]
    pub deleted: bool,
    #[serde(default)]
    pub items: Vec<SItem>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SItem {
    pub kind: String,
    #[serde(rename = "ref")]
    pub r#ref: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hint: Option<Hint>,
    /// YouTube entries: when a device last loaded the video from YouTube (30-day rule).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub seen: Option<i64>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct SSong {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hint: Option<Hint>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fav: Option<Stamped<bool>>,
    /// Plays per device.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub plays: BTreeMap<String, Plays>,
    /// Lyrics timing and preferred source.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub lyr: Option<Stamped<LyrPref>>,
    /// Title / artist / album the user accepted (song recognition).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ovr: Option<Stamped<Override>>,
    /// Lyrics the user imported or pasted; None = removed.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub imp: Option<Stamped<Option<String>>>,
}

impl SSong {
    fn is_empty(&self) -> bool {
        self.fav.is_none() && self.plays.is_empty() && self.lyr.is_none() && self.ovr.is_none() && self.imp.is_none()
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Stamped<T> {
    pub v: T,
    pub at: i64,
    #[serde(default)]
    pub dev: String,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize, Deserialize)]
pub struct Plays {
    pub n: u64,
    #[serde(default)]
    pub last: i64,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct LyrPref {
    #[serde(default)]
    pub offset: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub source: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct Override {
    pub title: String,
    pub artist: String,
    pub album: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mbid: Option<String>,
}

fn is_false(b: &bool) -> bool {
    !*b
}

/// Stable text of a document: equal documents give equal bytes (maps are sorted).
pub fn canonical(d: &Doc) -> String {
    serde_json::to_string(d).unwrap_or_default()
}

fn key<T: Serialize>(v: &T) -> String {
    serde_json::to_string(v).unwrap_or_default()
}

/// `a` wins over `b`: later change; on a tie the larger value (same answer on every device).
fn wins<T: Serialize>(a: &Stamped<T>, b: &Stamped<T>) -> bool {
    a.at > b.at || (a.at == b.at && key(&a.v) > key(&b.v))
}

fn lww<T: Serialize + Clone>(local: &Option<Stamped<T>>, remote: &Option<Stamped<T>>) -> Option<Stamped<T>> {
    match (local, remote) {
        (Some(l), Some(r)) => Some(if wins(l, r) { l.clone() } else { r.clone() }),
        (Some(x), None) | (None, Some(x)) => Some(x.clone()),
        (None, None) => None,
    }
}

// ------------------------------------------------------------------- the log

/// One line of the sync log.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LogEntry {
    pub id: i64,
    pub at: i64,
    /// sync | conflict | error | upload | download
    pub kind: String,
    /// What it is about (playlist or song name).
    pub item: String,
    /// Details; for conflicts the device whose version was kept.
    pub detail: String,
}

impl Library {
    pub fn sync_log_add(&self, kind: &str, item: &str, detail: &str) -> Result<()> {
        self.conn.execute("INSERT INTO sync_log(at,kind,item,detail) VALUES(?1,?2,?3,?4)", params![now_ms(), kind, item, detail])?;
        self.conn.execute("DELETE FROM sync_log WHERE id <= (SELECT max(id) FROM sync_log) - ?1", [LOG_KEEP])?;
        Ok(())
    }

    pub fn sync_log(&self, limit: u32) -> Result<Vec<LogEntry>> {
        let mut st = self.conn.prepare("SELECT id, at, kind, item, detail FROM sync_log ORDER BY id DESC LIMIT ?1")?;
        let v = st
            .query_map([limit], |r| Ok(LogEntry { id: r.get(0)?, at: r.get(1)?, kind: r.get(2)?, item: r.get(3)?, detail: r.get(4)? }))?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }
}

// ----------------------------------------------------------------- export

/// This device's view of the shared data.
pub fn export(lib: &Library, me: &str, settings: Option<Stamped<serde_json::Value>>) -> Result<Doc> {
    let c = &lib.conn;
    let now = now_ms();
    let mut doc = Doc { settings, ..Doc::default() };

    // Playlists, with the 30-day freshness of their YouTube entries.
    let mut seen = std::collections::HashMap::new();
    {
        let mut st = c.prepare("SELECT video_id, fetched_at FROM yt_videos UNION ALL SELECT video_id, seen_at FROM yt_seen")?;
        for r in st.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?)))? {
            let (v, at) = r?;
            let e = seen.entry(v).or_insert(at);
            *e = (*e).max(at);
        }
    }
    let lists: Vec<(String, String, i64, i64, String)> = {
        let mut st = c.prepare("SELECT id, name, created_at, updated_at, changed_by FROM playlists")?;
        let v = st.query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?, r.get(4)?)))?.collect::<rusqlite::Result<_>>()?;
        v
    };
    for (id, name, created, at, by) in lists {
        let items = lib
            .raw_items(&id)?
            .into_iter()
            .map(|it| {
                let s = if it.kind == "youtube" { seen.get(&it.r#ref).copied() } else { None };
                SItem { kind: it.kind, r#ref: it.r#ref, hint: it.hint, seen: s }
            })
            .collect();
        let dev = if by.is_empty() { me.to_string() } else { by };
        doc.playlists.insert(id, SPlaylist { name, created, at, dev, deleted: false, items });
    }
    for (kind, k, at) in tombstones(lib)? {
        if kind == "playlist" && now - at < TOMBSTONE_TTL_MS {
            doc.playlists.entry(k).or_insert(SPlaylist { name: String::new(), created: 0, at, dev: me.into(), deleted: true, items: vec![] });
        }
    }

    // Songs. YouTube videos' own stats stay on the device (YouTube data, 30-day rule).
    let not_yt = format!("uid NOT LIKE '{UID_PREFIX}%'");
    {
        let mut st = c.prepare(&format!("SELECT uid, favorite, fav_at FROM stats WHERE fav_at > 0 AND {not_yt}"))?;
        let rows = st.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)? != 0, r.get::<_, i64>(2)?)))?.collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, fav, at) in rows {
            doc.songs.entry(uid).or_default().fav = Some(Stamped { v: fav, at, dev: me.into() });
        }
    }
    {
        let mut st = c.prepare(&format!("SELECT uid, device, count, COALESCE(last_played,0) FROM sync_plays WHERE count > 0 AND {not_yt}"))?;
        let rows = st
            .query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?, r.get::<_, i64>(2)?, r.get::<_, i64>(3)?)))?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, dev, n, last) in rows {
            doc.songs.entry(uid).or_default().plays.insert(dev, Plays { n: n as u64, last });
        }
    }
    {
        let mut st = c.prepare(&format!("SELECT uid, offset_ms, source, updated_at FROM lyrics_prefs WHERE updated_at > 0 AND {not_yt}"))?;
        let rows = st
            .query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?, r.get::<_, Option<String>>(2)?, r.get::<_, i64>(3)?)))?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, offset, source, at) in rows {
            doc.songs.entry(uid).or_default().lyr = Some(Stamped { v: LyrPref { offset, source }, at, dev: me.into() });
        }
    }
    {
        let mut st = c.prepare(&format!("SELECT uid, title, artist, album, mbid, updated_at FROM overrides WHERE {not_yt}"))?;
        let rows = st
            .query_map([], |r| {
                Ok((
                    r.get::<_, String>(0)?,
                    Override { title: r.get(1)?, artist: r.get(2)?, album: r.get(3)?, mbid: r.get(4)? },
                    r.get::<_, i64>(5)?,
                ))
            })?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, o, at) in rows {
            doc.songs.entry(uid).or_default().ovr = Some(Stamped { v: o, at, dev: me.into() });
        }
    }
    {
        let mut st = c.prepare(&format!("SELECT uid, text, fetched_at FROM lyrics WHERE source='imported' AND {not_yt}"))?;
        let rows = st.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?, r.get::<_, i64>(2)?)))?.collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, text, at) in rows {
            doc.songs.entry(uid).or_default().imp = Some(Stamped { v: Some(text), at, dev: me.into() });
        }
    }
    for (kind, k, at) in tombstones(lib)? {
        if kind == "lyrics" && now - at < TOMBSTONE_TTL_MS && !k.starts_with(UID_PREFIX) {
            let s = doc.songs.entry(k).or_default();
            if s.imp.as_ref().is_none_or(|x| x.at < at) {
                s.imp = Some(Stamped { v: None, at, dev: me.into() });
            }
        }
    }
    // Hints for the songs this device has.
    let uids: Vec<String> = doc.songs.keys().cloned().collect();
    for chunk in uids.chunks(500) {
        let marks = vec!["?"; chunk.len()].join(",");
        let mut st = c.prepare(&format!("SELECT uid, title, artist, duration_ms FROM tracks WHERE uid IN ({marks}) GROUP BY uid"))?;
        let rows = st
            .query_map(rusqlite::params_from_iter(chunk.iter()), |r| Ok((r.get::<_, String>(0)?, Hint { t: r.get(1)?, a: r.get(2)?, d: r.get::<_, i64>(3)? as u64 })))?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        for (uid, h) in rows {
            if let Some(s) = doc.songs.get_mut(&uid) {
                s.hint = Some(h);
            }
        }
    }
    Ok(doc)
}

fn tombstones(lib: &Library) -> Result<Vec<(String, String, i64)>> {
    let mut st = lib.conn.prepare("SELECT kind, key, at FROM sync_tombstones")?;
    let v = st.query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?.collect::<rusqlite::Result<_>>()?;
    Ok(v)
}

// ------------------------------------------------------------------ merge

/// Something the user should know about a merge.
#[derive(Debug, Clone, PartialEq)]
pub struct Conflict {
    /// playlist | favorite | lyrics | settings
    pub what: String,
    pub item: String,
    /// Device whose version was kept.
    pub kept: String,
}

pub struct MergeInput<'a> {
    pub me: &'a str,
    /// When this device last synced (0 = never).
    pub last_sync: i64,
    /// YouTube videos this device has data for.
    pub known_videos: &'a HashSet<String>,
    /// YouTube videos this device has had in a playlist (data or not); see [`keep_unknown_videos`].
    pub had_videos: &'a HashSet<String>,
    pub now: i64,
}

/// Merges this device's data with the shared document.
pub fn merge(local: &Doc, remote: &Doc, inp: &MergeInput) -> (Doc, Vec<Conflict>) {
    let mut out = Doc { version: DOC_VERSION, ..Doc::default() };
    let mut conflicts = Vec::new();
    let changed_since = |at: i64| at > inp.last_sync;

    // Devices: everyone's latest name and sync time.
    out.devices = remote.devices.clone();
    for (id, d) in &local.devices {
        out.devices.insert(id.clone(), d.clone());
    }

    // Playlists: last change wins, whole list.
    let ids: std::collections::BTreeSet<&String> = local.playlists.keys().chain(remote.playlists.keys()).collect();
    for id in ids {
        let merged = match (local.playlists.get(id), remote.playlists.get(id)) {
            (Some(l), None) => l.clone(),
            (None, Some(r)) => r.clone(),
            (Some(l), Some(r)) => {
                let local_wins = l.at > r.at || (l.at == r.at && l.dev == r.dev && l == r) || (l.at == r.at && l.dev != r.dev && l.dev > r.dev);
                let mut m = if local_wins { l.clone() } else { r.clone() };
                if l != r && changed_since(l.at) && changed_since(r.at) && r.dev != inp.me && !(l.deleted && r.deleted) {
                    let name = if l.name.is_empty() { r.name.clone() } else { l.name.clone() };
                    conflicts.push(Conflict { what: "playlist".into(), item: name, kept: m.dev.clone() });
                }
                if local_wins && !m.deleted {
                    keep_unknown_videos(&mut m.items, &r.items, inp.had_videos);
                }
                // The newest "seen" of each YouTube entry.
                for it in m.items.iter_mut().filter(|i| i.kind == "youtube") {
                    let other = l.items.iter().chain(r.items.iter()).filter(|o| o.kind == "youtube" && o.r#ref == it.r#ref).filter_map(|o| o.seen).max();
                    it.seen = it.seen.max(other);
                }
                m
            }
            (None, None) => continue,
        };
        if merged.deleted && inp.now - merged.at > TOMBSTONE_TTL_MS {
            continue;
        }
        let mut merged = merged;
        // 30-day rule: YouTube entries no device has refreshed in 30 days are dropped.
        merged.items.retain(|i| i.kind != "youtube" || i.seen.is_some_and(|s| inp.now - s < MAX_AGE_MS) || inp.known_videos.contains(&i.r#ref));
        out.playlists.insert(id.clone(), merged);
    }

    // Songs: each part on its own.
    let uids: std::collections::BTreeSet<&String> = local.songs.keys().chain(remote.songs.keys()).collect();
    for uid in uids {
        let empty = SSong::default();
        let l = local.songs.get(uid).unwrap_or(&empty);
        let r = remote.songs.get(uid).unwrap_or(&empty);
        let mut m = SSong { hint: l.hint.clone().or_else(|| r.hint.clone()), ..SSong::default() };
        m.fav = lww(&l.fav, &r.fav);
        if let (Some(a), Some(b)) = (&l.fav, &r.fav) {
            if a.v != b.v && changed_since(a.at) && changed_since(b.at) && b.dev != inp.me {
                let item = m.hint.as_ref().map(|h| h.t.clone()).unwrap_or_default();
                conflicts.push(Conflict { what: "favorite".into(), item, kept: m.fav.as_ref().map(|x| x.dev.clone()).unwrap_or_default() });
            }
        }
        m.plays = r.plays.clone();
        for (dev, p) in &l.plays {
            let e = m.plays.entry(dev.clone()).or_default();
            e.n = e.n.max(p.n);
            e.last = e.last.max(p.last);
        }
        m.lyr = lww(&l.lyr, &r.lyr);
        m.ovr = lww(&l.ovr, &r.ovr);
        m.imp = lww(&l.imp, &r.imp);
        if m.imp.as_ref().is_some_and(|x| x.v.is_none() && inp.now - x.at > TOMBSTONE_TTL_MS) {
            m.imp = None;
        }
        if !m.is_empty() {
            out.songs.insert(uid.clone(), m);
        }
    }

    out.settings = lww(&local.settings, &remote.settings);
    if let (Some(a), Some(b)) = (&local.settings, &remote.settings) {
        if a.v != b.v && changed_since(a.at) && changed_since(b.at) && b.dev != inp.me {
            conflicts.push(Conflict { what: "settings".into(), item: String::new(), kept: out.settings.as_ref().map(|x| x.dev.clone()).unwrap_or_default() });
        }
    }
    (out, conflicts)
}

/// This device's version of a playlist wins, but another device added YouTube videos this
/// device never had (it may not be connected to YouTube): keep those entries from the other
/// version, after the entry they followed. Videos this device had and removed stay removed.
fn keep_unknown_videos(items: &mut Vec<SItem>, other: &[SItem], had: &HashSet<String>) {
    for (i, it) in other.iter().enumerate() {
        if it.kind != "youtube" || had.contains(&it.r#ref) || items.iter().any(|x| x.kind == "youtube" && x.r#ref == it.r#ref) {
            continue;
        }
        let at = if i == 0 {
            0
        } else {
            let prev = &other[i - 1];
            items.iter().position(|x| x.kind == prev.kind && x.r#ref == prev.r#ref).map(|p| p + 1).unwrap_or(items.len())
        };
        items.insert(at.min(items.len()), it.clone());
    }
}

// ------------------------------------------------------------------ apply

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Applied {
    pub playlists: u32,
    pub songs: u32,
    /// The shared settings changed on another device: the caller applies them and keeps the stamp.
    #[serde(skip)]
    pub settings: Option<Stamped<serde_json::Value>>,
}

/// Writes what the merge changed into this device's library.
pub fn apply(lib: &mut Library, merged: &Doc, local: &Doc, me: &str) -> Result<Applied> {
    let mut out = Applied::default();
    let tx = lib.conn.transaction()?;
    for (id, p) in &merged.playlists {
        let mine = local.playlists.get(id);
        if mine == Some(p) || (mine.is_none() && p.deleted) {
            continue;
        }
        out.playlists += 1;
        tx.execute("DELETE FROM playlist_items WHERE playlist_id=?1", [id])?;
        if p.deleted {
            tx.execute("DELETE FROM playlists WHERE id=?1", [id])?;
            tx.execute(
                "INSERT INTO sync_tombstones(kind,key,at) VALUES('playlist',?1,?2) ON CONFLICT(kind,key) DO UPDATE SET at=excluded.at",
                params![id, p.at],
            )?;
            continue;
        }
        let by = if p.dev == me { "" } else { p.dev.as_str() };
        tx.execute(
            "INSERT INTO playlists(id,name,created_at,updated_at,changed_by) VALUES(?1,?2,?3,?4,?5)
             ON CONFLICT(id) DO UPDATE SET name=excluded.name, updated_at=excluded.updated_at, changed_by=excluded.changed_by",
            params![id, p.name, p.created, p.at, by],
        )?;
        tx.execute("DELETE FROM sync_tombstones WHERE kind='playlist' AND key=?1", [id])?;
        for (i, it) in p.items.iter().enumerate() {
            let hint = it.hint.as_ref().map(serde_json::to_string).transpose()?;
            tx.execute(
                "INSERT INTO playlist_items(playlist_id,pos,kind,ref,hint) VALUES(?1,?2,?3,?4,?5)",
                params![id, i as i64, it.kind, it.r#ref, hint],
            )?;
            if let (true, Some(s)) = (it.kind == "youtube", it.seen) {
                tx.execute(
                    "INSERT INTO yt_seen(video_id,seen_at) VALUES(?1,?2) ON CONFLICT(video_id) DO UPDATE SET seen_at=max(seen_at,excluded.seen_at)",
                    params![it.r#ref, s],
                )?;
            }
        }
    }
    tx.commit()?;

    for (uid, s) in &merged.songs {
        let empty = SSong::default();
        let mine = local.songs.get(uid).unwrap_or(&empty);
        if mine == s {
            continue;
        }
        let mut targets = vec![uid.clone()];
        let has: bool = lib.conn.query_row("SELECT 1 FROM tracks WHERE uid=?1", [uid], |_| Ok(())).optional()?.is_some();
        if !has {
            // Another file of the same song on this device.
            if let Some(h) = &s.hint {
                if let Some(t) = lib.track_by_hint(h)? {
                    targets.push(t.uid);
                }
            }
        }
        let mut changed = false;
        for target in &targets {
            changed |= apply_song(lib, target, s, me)?;
        }
        if changed {
            out.songs += 1;
        }
    }
    if merged.settings != local.settings {
        out.settings = merged.settings.clone();
    }
    Ok(out)
}

fn apply_song(lib: &mut Library, uid: &str, s: &SSong, me: &str) -> Result<bool> {
    let c = &lib.conn;
    let mut changed = false;
    if let Some(f) = &s.fav {
        let cur: Option<(i64, i64)> = c.query_row("SELECT favorite, fav_at FROM stats WHERE uid=?1", [uid], |r| Ok((r.get(0)?, r.get(1)?))).optional()?;
        let local = cur.map(|(v, at)| Stamped { v: v != 0, at, dev: String::new() });
        if local.as_ref().is_none_or(|l| l.at < f.at || (l.at == f.at && l.v != f.v && wins(f, l))) {
            c.execute(
                "INSERT INTO stats(uid,favorite,fav_at,updated_at) VALUES(?1,?2,?3,?3)
                 ON CONFLICT(uid) DO UPDATE SET favorite=excluded.favorite, fav_at=excluded.fav_at",
                params![uid, f.v as i64, f.at],
            )?;
            changed = true;
        }
    }
    let others: Vec<(&String, &Plays)> = s.plays.iter().filter(|(d, _)| d.as_str() != me).collect();
    if !others.is_empty() {
        for (dev, p) in others {
            let n = c.execute(
                "INSERT INTO sync_plays(uid,device,count,last_played) VALUES(?1,?2,?3,?4)
                 ON CONFLICT(uid,device) DO UPDATE SET count=max(count,excluded.count), last_played=max(COALESCE(last_played,0),excluded.last_played)
                 WHERE excluded.count > count OR excluded.last_played > COALESCE(last_played,0)",
                params![uid, dev, p.n as i64, p.last],
            )?;
            changed |= n > 0;
        }
        c.execute(
            "INSERT INTO stats(uid,play_count,last_played,updated_at)
               SELECT ?1, sum(count), max(last_played), ?2 FROM sync_plays WHERE uid=?1
             ON CONFLICT(uid) DO UPDATE SET play_count=excluded.play_count, last_played=excluded.last_played",
            params![uid, now_ms()],
        )?;
    }
    if let Some(l) = &s.lyr {
        let at: Option<i64> = c.query_row("SELECT updated_at FROM lyrics_prefs WHERE uid=?1", [uid], |r| r.get(0)).optional()?;
        if at.is_none_or(|a| a < l.at) {
            c.execute(
                "INSERT INTO lyrics_prefs(uid,offset_ms,source,updated_at) VALUES(?1,?2,?3,?4)
                 ON CONFLICT(uid) DO UPDATE SET offset_ms=excluded.offset_ms, source=excluded.source, updated_at=excluded.updated_at",
                params![uid, l.v.offset, l.v.source, l.at],
            )?;
            changed = true;
        }
    }
    if let Some(o) = &s.ovr {
        let at: Option<i64> = c.query_row("SELECT updated_at FROM overrides WHERE uid=?1", [uid], |r| r.get(0)).optional()?;
        if at.is_none_or(|a| a < o.at) {
            lib.set_override_at(uid, &o.v.title, &o.v.artist, &o.v.album, o.v.mbid.as_deref(), o.at)?;
            changed = true;
        }
    }
    let c = &lib.conn;
    if let Some(i) = &s.imp {
        let cur: Option<i64> = c.query_row("SELECT fetched_at FROM lyrics WHERE uid=?1 AND source='imported'", [uid], |r| r.get(0)).optional()?;
        let gone: Option<i64> = c.query_row("SELECT at FROM sync_tombstones WHERE kind='lyrics' AND key=?1", [uid], |r| r.get(0)).optional()?;
        let local_at = cur.or(gone).unwrap_or(0);
        if local_at < i.at {
            match &i.v {
                Some(text) => {
                    c.execute(
                        "INSERT INTO lyrics(uid,source,text,instrumental,missing,fetched_at) VALUES(?1,'imported',?2,0,0,?3)
                         ON CONFLICT(uid,source) DO UPDATE SET text=excluded.text, missing=0, instrumental=0, fetched_at=excluded.fetched_at",
                        params![uid, text, i.at],
                    )?;
                    c.execute("DELETE FROM sync_tombstones WHERE kind='lyrics' AND key=?1", [uid])?;
                }
                None => {
                    c.execute("DELETE FROM lyrics WHERE uid=?1 AND source='imported'", [uid])?;
                    lib.tombstone("lyrics", uid, i.at)?;
                }
            }
            changed = true;
        }
    }
    Ok(changed)
}

// -------------------------------------------------------- the whole round

/// Who this device is and what it shares.
pub struct Me {
    pub id: String,
    pub name: String,
    pub platform: String,
    /// Shared settings as this device has them, with the time they last changed.
    pub settings: Option<Stamped<serde_json::Value>>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Outcome {
    /// Changes taken over from other devices.
    pub received: Applied,
    /// This device's changes were uploaded.
    pub sent: bool,
    pub conflicts: u32,
    /// state.json was unreadable and was replaced (the old file was kept as a copy).
    pub repaired: bool,
}

fn lock(m: &Mutex<Library>) -> std::sync::MutexGuard<'_, Library> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// One sync of the shared state: download, merge, apply here, upload if changed.
/// The library is locked only while reading and writing it, not during network calls.
pub fn sync_state(lib: &Mutex<Library>, dav: &Dav, me: &Me) -> Result<Outcome> {
    let mut outcome = Outcome::default();
    let mut made_dir = false;
    let mut logged: HashSet<(String, String, String)> = HashSet::new();
    for _ in 0..4 {
        let mut repaired = false;
        let (remote, etag, exists) = match dav.get(STATE_FILE)? {
            None => (Doc::default(), None, false),
            Some((bytes, etag)) => match serde_json::from_slice::<Doc>(&bytes) {
                Ok(d) if d.version > DOC_VERSION => return Err(Error::Other("syncNewerVersion".into())),
                Ok(d) => (d, etag, true),
                Err(_) => {
                    // Damaged (cut off?): keep a copy, start again from this device's data.
                    let copy = format!("{DIR}/state.damaged-{}.json", now_ms());
                    let _ = dav.put_own(&copy, &bytes, "application/json");
                    repaired = true;
                    (Doc::default(), etag, true)
                }
            },
        };
        outcome.repaired |= repaired;
        let last_sync: i64 = lock(lib).get_setting("syncLastAt").unwrap_or(0);
        let now = now_ms();
        let (merged, applied) = {
            let mut l = lock(lib);
            let mut local = export(&l, &me.id, me.settings.clone())?;
            local.devices.insert(me.id.clone(), DeviceName { name: me.name.clone(), platform: me.platform.clone(), seen: now });
            let known: HashSet<String> = {
                let mut st = l.conn.prepare("SELECT video_id FROM yt_videos")?;
                let v = st.query_map([], |r| r.get(0))?.collect::<rusqlite::Result<_>>()?;
                v
            };
            let mut had = known.clone();
            {
                let mut st = l.conn.prepare("SELECT video_id FROM yt_seen")?;
                for v in st.query_map([], |r| r.get::<_, String>(0))? {
                    had.insert(v?);
                }
            }
            let inp = MergeInput { me: &me.id, last_sync, known_videos: &known, had_videos: &had, now };
            let (merged, conflicts) = merge(&local, &remote, &inp);
            let applied = apply(&mut l, &merged, &local, &me.id)?;
            for c in conflicts.iter().filter(|c| logged.insert((c.what.clone(), c.item.clone(), c.kept.clone()))) {
                let kept = if c.kept == me.id { "this".to_string() } else { merged.devices.get(&c.kept).map(|d| d.name.clone()).unwrap_or_default() };
                l.sync_log_add("conflict", &c.item, &format!("{}|{}", c.what, kept))?;
            }
            (merged, applied)
        };
        outcome.received.playlists += applied.playlists;
        outcome.received.songs += applied.songs;
        if applied.settings.is_some() {
            outcome.received.settings = applied.settings;
        }
        outcome.conflicts = logged.len() as u32;

        // Upload only when the cloud copy would change (the device's "seen" time alone is not worth it).
        let mut cmp_remote = remote.clone();
        let mut cmp_merged = merged.clone();
        for d in [&mut cmp_remote, &mut cmp_merged] {
            for v in d.devices.values_mut() {
                v.seen = 0;
            }
        }
        if exists && !repaired && canonical(&cmp_merged) == canonical(&cmp_remote) {
            finish(lib, now)?;
            return Ok(outcome);
        }
        if !exists && !made_dir {
            dav.ensure_dir(DIR)?;
            made_dir = true;
        }
        let body = serde_json::to_vec(&merged)?;
        let put = match (exists, etag.as_deref()) {
            // A server that sends no ETag: plain overwrite.
            (true, None) => dav.put_own(STATE_FILE, &body, "application/json").map(|_| Put::Done(None))?,
            (_, tag) => dav.put(STATE_FILE, &body, tag)?,
        };
        match put {
            Put::Done(_) => {
                outcome.sent = true;
                finish(lib, now)?;
                return Ok(outcome);
            }
            // Another device wrote in between: read again and merge again.
            Put::Changed => continue,
        }
    }
    Err(Error::Net("syncBusy".into()))
}

fn finish(lib: &Mutex<Library>, now: i64) -> Result<()> {
    let l = lock(lib);
    l.set_setting("syncLastAt", &now)?;
    // Deletions older than 90 days have reached every device that syncs at all.
    l.conn.execute("DELETE FROM sync_tombstones WHERE at < ?1", [now - TOMBSTONE_TTL_MS])?;
    Ok(())
}

// ---------------------------------------------------------- library index

/// One device's library, as other devices see it.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceIndex {
    pub id: String,
    pub name: String,
    pub platform: String,
    pub updated_at: i64,
    pub tracks: Vec<IndexTrack>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct IndexTrack {
    pub u: String,
    pub t: String,
    pub a: String,
    #[serde(default)]
    pub al: String,
    pub d: u64,
    pub s: u64,
    pub x: String,
}

/// Another device, for the UI.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct RemoteDevice {
    pub id: String,
    pub name: String,
    pub platform: String,
    pub updated_at: i64,
    pub tracks: u32,
}

impl Library {
    pub fn index_export(&self, me: &Me) -> Result<DeviceIndex> {
        let mut st = self.conn.prepare("SELECT uid, title, artist, album, duration_ms, size, path FROM tracks GROUP BY uid ORDER BY uid")?;
        let tracks = st
            .query_map([], |r| {
                let path: String = r.get(6)?;
                let x = std::path::Path::new(&path).extension().and_then(|e| e.to_str()).unwrap_or("").to_lowercase();
                Ok(IndexTrack { u: r.get(0)?, t: r.get(1)?, a: r.get(2)?, al: r.get(3)?, d: r.get::<_, i64>(4)? as u64, s: r.get::<_, i64>(5)? as u64, x })
            })?
            .collect::<rusqlite::Result<_>>()?;
        Ok(DeviceIndex { id: me.id.clone(), name: me.name.clone(), platform: me.platform.clone(), updated_at: now_ms(), tracks })
    }

    pub fn index_import(&mut self, idx: &DeviceIndex, etag: &str) -> Result<()> {
        let tx = self.conn.transaction()?;
        tx.execute("DELETE FROM remote_tracks WHERE device=?1", [&idx.id])?;
        tx.execute(
            "INSERT INTO remote_devices(id,name,platform,updated_at,tracks,etag) VALUES(?1,?2,?3,?4,?5,?6)
             ON CONFLICT(id) DO UPDATE SET name=excluded.name, platform=excluded.platform, updated_at=excluded.updated_at,
               tracks=excluded.tracks, etag=excluded.etag",
            params![idx.id, idx.name, idx.platform, idx.updated_at, idx.tracks.len() as i64, etag],
        )?;
        {
            let mut st = tx.prepare(
                "INSERT OR REPLACE INTO remote_tracks(device,uid,title,artist,album,duration_ms,size,ext) VALUES(?1,?2,?3,?4,?5,?6,?7,?8)",
            )?;
            for t in &idx.tracks {
                st.execute(params![idx.id, t.u, t.t, t.a, t.al, t.d as i64, t.s as i64, t.x])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn remote_devices(&self) -> Result<Vec<RemoteDevice>> {
        let mut st = self.conn.prepare("SELECT id, name, platform, updated_at, tracks FROM remote_devices ORDER BY name")?;
        let v = st
            .query_map([], |r| Ok(RemoteDevice { id: r.get(0)?, name: r.get(1)?, platform: r.get(2)?, updated_at: r.get(3)?, tracks: r.get(4)? }))?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    fn remote_etags(&self) -> Result<std::collections::HashMap<String, String>> {
        let mut st = self.conn.prepare("SELECT id, etag FROM remote_devices")?;
        let v = st.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Forgets another device's index (it is gone, or this device left the account).
    pub fn forget_remote_device(&self, id: &str) -> Result<()> {
        self.conn.execute("DELETE FROM remote_tracks WHERE device=?1", [id])?;
        self.conn.execute("DELETE FROM remote_devices WHERE id=?1", [id])?;
        Ok(())
    }

    /// Where else a song is: (device name, file extension, size) of the first device that has it.
    pub fn remote_copy(&self, uid: &str) -> Result<Option<(String, String, u64)>> {
        Ok(self
            .conn
            .query_row(
                "SELECT d.name, t.ext, t.size FROM remote_tracks t JOIN remote_devices d ON d.id=t.device WHERE t.uid=?1 LIMIT 1",
                [uid],
                |r| Ok((r.get(0)?, r.get(1)?, r.get::<_, i64>(2)? as u64)),
            )
            .optional()?)
    }
}

/// Uploads this device's index when it changed, and reads the other devices' indexes
/// that changed. Returns the number of other devices.
pub fn sync_index(lib: &Mutex<Library>, dav: &Dav, me: &Me) -> Result<u32> {
    let (body, hash, old_hash) = {
        let l = lock(lib);
        let mut idx = l.index_export(me)?;
        let hash = {
            idx.updated_at = 0;
            format!("{:x}", xxhash_rust::xxh3::xxh3_64(serde_json::to_string(&idx)?.as_bytes()))
        };
        idx.updated_at = now_ms();
        (serde_json::to_vec(&idx)?, hash, l.get_setting::<String>("syncIndexHash"))
    };
    // A missing folder lists as empty.
    let listed = dav.list(DEVICES_DIR)?;
    let mine = format!("{}.json", me.id);
    if old_hash.as_deref() != Some(hash.as_str()) || !listed.iter().any(|e| e.name == mine) {
        dav.ensure_dir(DEVICES_DIR)?;
        dav.put_own(&format!("{DEVICES_DIR}/{mine}"), &body, "application/json")?;
        lock(lib).set_setting("syncIndexHash", &hash)?;
    }
    let known = lock(lib).remote_etags()?;
    let mut others = 0;
    let mut present = HashSet::new();
    for e in listed.iter().filter(|e| !e.dir && e.name.ends_with(".json")) {
        let id = e.name.trim_end_matches(".json").to_string();
        if id == me.id {
            continue;
        }
        others += 1;
        present.insert(id.clone());
        if known.get(&id).is_some_and(|t| *t == e.etag && !e.etag.is_empty()) {
            continue;
        }
        if let Some((bytes, etag)) = dav.get(&format!("{DEVICES_DIR}/{}", e.name))? {
            if let Ok(idx) = serde_json::from_slice::<DeviceIndex>(&bytes) {
                if idx.id == id {
                    lock(lib).index_import(&idx, &etag.unwrap_or_else(|| e.etag.clone()))?;
                }
            }
        }
    }
    let l = lock(lib);
    for id in known.keys().filter(|id| !present.contains(*id)) {
        l.forget_remote_device(id)?;
    }
    Ok(others)
}

// ------------------------------------------------------------ music files

/// Path of a song's file in the Nextcloud (named by content, so copies never clash).
pub fn file_path(uid: &str, ext: &str) -> String {
    let ext: String = ext.chars().filter(|c| c.is_ascii_alphanumeric()).take(5).collect();
    format!("{FILES_DIR}/{uid}.{}", if ext.is_empty() { "bin" } else { &ext })
}

/// A local file to upload.
#[derive(Debug, Clone, PartialEq)]
pub struct UploadItem {
    pub uid: String,
    pub path: String,
    pub size: u64,
    pub ext: String,
    pub title: String,
}

/// A song in a playlist that this device lacks but another device uploaded.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct MissingSong {
    pub uid: String,
    pub title: String,
    pub artist: String,
    pub ext: String,
    pub size: u64,
}

impl Library {
    /// Songs worth having on the other devices: in a playlist or a favorite.
    pub fn upload_candidates(&self) -> Result<Vec<UploadItem>> {
        self.upload_list(false)
    }

    /// Every song of this device ("copy all songs between my devices").
    pub fn upload_candidates_all(&self) -> Result<Vec<UploadItem>> {
        self.upload_list(true)
    }

    fn upload_list(&self, all: bool) -> Result<Vec<UploadItem>> {
        let filter = if all {
            ""
        } else {
            "WHERE t.uid IN (SELECT ref FROM playlist_items WHERE kind='local')
                OR t.uid IN (SELECT uid FROM stats WHERE favorite=1)"
        };
        let mut st = self.conn.prepare(&format!(
            "SELECT t.uid, t.path, t.size, t.title FROM tracks t {filter} GROUP BY t.uid ORDER BY t.uid"
        ))?;
        let v = st
            .query_map([], |r| {
                let path: String = r.get(1)?;
                let ext = std::path::Path::new(&path).extension().and_then(|e| e.to_str()).unwrap_or("").to_lowercase();
                Ok(UploadItem { uid: r.get(0)?, path, size: r.get::<_, i64>(2)? as u64, ext, title: r.get(3)? })
            })?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Songs the other devices have and this one does not (from their library indexes).
    pub fn missing_from_devices(&self) -> Result<Vec<MissingSong>> {
        let mut st = self.conn.prepare(
            "SELECT r.uid, r.title, r.artist, r.ext, r.size FROM remote_tracks r
             WHERE NOT EXISTS (SELECT 1 FROM tracks t WHERE t.uid = r.uid)
             GROUP BY r.uid ORDER BY r.artist, r.title",
        )?;
        let v = st
            .query_map([], |r| {
                Ok(MissingSong { uid: r.get(0)?, title: r.get(1)?, artist: r.get(2)?, ext: r.get(3)?, size: r.get::<_, i64>(4)? as u64 })
            })?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Songs of a playlist (all playlists if None) not on this device, with what is known about them.
    pub fn missing_songs(&self, playlist: Option<&str>) -> Result<Vec<MissingSong>> {
        let ids: Vec<String> = match playlist {
            Some(p) => vec![p.to_string()],
            None => {
                let mut st = self.conn.prepare("SELECT id FROM playlists")?;
                let v = st.query_map([], |r| r.get(0))?.collect::<rusqlite::Result<_>>()?;
                v
            }
        };
        let mut out: Vec<MissingSong> = Vec::new();
        for id in ids {
            for it in self.playlist_items(&id)? {
                if it.kind != "local" || it.track.is_some() || out.iter().any(|m| m.uid == it.r#ref) {
                    continue;
                }
                let remote = self.remote_copy(&it.r#ref)?;
                let (title, artist) = it.hint.as_ref().map(|h| (h.t.clone(), h.a.clone())).unwrap_or_default();
                let (ext, size) = remote.map(|(_, x, s)| (x, s)).unwrap_or_default();
                out.push(MissingSong { uid: it.r#ref, title, artist, ext, size });
            }
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::fakedav::FakeDav;
    use std::sync::atomic::AtomicBool;
    use crate::model::TagInfo;
    use std::path::Path;

    struct Dev {
        lib: Mutex<Library>,
        me: Me,
    }

    /// A device with songs (title, artist, seconds, uid).
    fn device(name: &str, songs: &[(&str, &str, u64, &str)]) -> Dev {
        let mut lib = Library::open_in_memory().unwrap();
        let f = lib.add_folder("/music").unwrap();
        let tx = lib.transaction().unwrap();
        for (i, (t, a, secs, uid)) in songs.iter().enumerate() {
            let info = TagInfo { title: (*t).into(), artist: (*a).into(), duration_ms: secs * 1000, codec: "mp3".into(), ..Default::default() };
            Library::upsert_track(&tx, f.id, Path::new(&format!("/music/{i}.mp3")), 1000 + i as u64, 1, uid, &info).unwrap();
        }
        tx.commit().unwrap();
        let id = lib.device_id().unwrap();
        Dev { lib: Mutex::new(lib), me: Me { id, name: name.into(), platform: "test".into(), settings: None } }
    }

    fn track_id(d: &Dev, uid: &str) -> i64 {
        d.lib.lock().unwrap().conn.query_row("SELECT id FROM tracks WHERE uid=?1", [uid], |r| r.get(0)).unwrap()
    }

    fn sql<T: rusqlite::types::FromSql>(d: &Dev, q: &str) -> T {
        d.lib.lock().unwrap().conn.query_row(q, [], |r| r.get(0)).unwrap()
    }

    fn exec(d: &Dev, q: &str) {
        d.lib.lock().unwrap().conn.execute_batch(q).unwrap();
    }

    fn server() -> (FakeDav, Dav) {
        let s = FakeDav::start("anna", "app-pass");
        let dav = Dav::new(&s.url, "anna", "app-pass").unwrap();
        (s, dav)
    }

    const SONGS: &[(&str, &str, u64, &str)] = &[("Blue Hour", "Aurora Fields", 200, "u1"), ("Slow Rise", "Aurora Fields", 180, "u2")];

    #[test]
    fn playlists_favorites_and_play_counts_travel() {
        let (srv, dav) = server();
        let a = device("PC", SONGS);
        let b = device("Phone", SONGS);
        {
            let mut l = a.lib.lock().unwrap();
            let p = l.create_playlist("Focus").unwrap();
            drop(l);
            let (t1, t2) = (track_id(&a, "u1"), track_id(&a, "u2"));
            l = a.lib.lock().unwrap();
            l.add_tracks_to_playlist(&p.id, &[t2, t1]).unwrap();
            l.set_favorite("u1", true).unwrap();
            l.record_play("u1").unwrap();
            l.record_play("u1").unwrap();
        }
        b.lib.lock().unwrap().record_play("u1").unwrap();

        let o = sync_state(&a.lib, &dav, &a.me).unwrap();
        assert!(o.sent);
        assert!(srv.file(STATE_FILE).is_some());
        let o = sync_state(&b.lib, &dav, &b.me).unwrap();
        assert_eq!(o.received.playlists, 1);
        assert!(o.sent, "B adds its own plays");

        let bl = b.lib.lock().unwrap();
        let pls = bl.playlists().unwrap();
        assert_eq!(pls.len(), 1);
        assert_eq!(pls[0].name, "Focus");
        let items = bl.playlist_items(&pls[0].id).unwrap();
        assert_eq!(items.iter().map(|i| i.r#ref.as_str()).collect::<Vec<_>>(), ["u2", "u1"]);
        drop(bl);
        assert_eq!(sql::<i64>(&b, "SELECT favorite FROM stats WHERE uid='u1'"), 1);
        assert_eq!(sql::<i64>(&b, "SELECT play_count FROM stats WHERE uid='u1'"), 3);

        // A picks up B's play; counts never double.
        sync_state(&a.lib, &dav, &a.me).unwrap();
        sync_state(&a.lib, &dav, &a.me).unwrap();
        assert_eq!(sql::<i64>(&a, "SELECT play_count FROM stats WHERE uid='u1'"), 3);
        // Nothing new: no upload.
        let puts = srv.store.lock().unwrap().log.iter().filter(|l| l.starts_with("PUT")).count();
        let o = sync_state(&b.lib, &dav, &b.me).unwrap();
        assert!(!o.sent);
        assert_eq!(srv.store.lock().unwrap().log.iter().filter(|l| l.starts_with("PUT")).count(), puts);
        // The playlist on B keeps A as the device that changed it, and A's own time.
        assert_eq!(sql::<String>(&b, "SELECT changed_by FROM playlists"), a.me.id);
        assert_eq!(sql::<i64>(&b, "SELECT updated_at FROM playlists"), sql::<i64>(&a, "SELECT updated_at FROM playlists"));
    }

    #[test]
    fn conflicts_last_write_wins_and_are_logged() {
        let (_srv, dav) = server();
        let a = device("PC", SONGS);
        let b = device("Phone", SONGS);
        let id = a.lib.lock().unwrap().create_playlist("Focus").unwrap().id;
        sync_state(&a.lib, &dav, &a.me).unwrap();
        sync_state(&b.lib, &dav, &b.me).unwrap();

        // Both rename it while apart; the phone's change is later.
        let t = now_ms() + 1000;
        exec(&a, &format!("UPDATE playlists SET name='Work', updated_at={t}, changed_by='' WHERE id='{id}'"));
        exec(&b, &format!("UPDATE playlists SET name='Study', updated_at={}, changed_by='' WHERE id='{id}'", t + 5));
        // And both change the favorite; the PC's is later.
        exec(&a, &format!("INSERT INTO stats(uid,favorite,fav_at,updated_at) VALUES('u2',1,{},0)", t + 9));
        exec(&b, &format!("INSERT INTO stats(uid,favorite,fav_at,updated_at) VALUES('u2',0,{},0)", t + 3));

        sync_state(&a.lib, &dav, &a.me).unwrap();
        let o = sync_state(&b.lib, &dav, &b.me).unwrap();
        assert_eq!(o.conflicts, 2);
        sync_state(&a.lib, &dav, &a.me).unwrap();
        for d in [&a, &b] {
            assert_eq!(sql::<String>(d, "SELECT name FROM playlists"), "Study");
            assert_eq!(sql::<i64>(d, "SELECT favorite FROM stats WHERE uid='u2'"), 1);
        }
        let log = b.lib.lock().unwrap().sync_log(10).unwrap();
        let conflicts: Vec<_> = log.iter().filter(|e| e.kind == "conflict").map(|e| (e.item.clone(), e.detail.clone())).collect();
        assert!(conflicts.contains(&("Study".into(), "playlist|this".into())), "{conflicts:?}");
        assert!(conflicts.contains(&("Slow Rise".into(), "favorite|PC".into())), "{conflicts:?}");
    }

    #[test]
    fn deletions_travel_and_tombstones_expire() {
        let (_srv, dav) = server();
        let a = device("PC", SONGS);
        let b = device("Phone", SONGS);
        let id = a.lib.lock().unwrap().create_playlist("Old").unwrap().id;
        a.lib.lock().unwrap().put_lyrics("u1", "imported", "[00:01.00]hi", false, false).unwrap();
        sync_state(&a.lib, &dav, &a.me).unwrap();
        sync_state(&b.lib, &dav, &b.me).unwrap();
        assert_eq!(sql::<i64>(&b, "SELECT count(*) FROM playlists"), 1);
        assert_eq!(sql::<String>(&b, "SELECT text FROM lyrics WHERE uid='u1' AND source='imported'"), "[00:01.00]hi");

        std::thread::sleep(std::time::Duration::from_millis(5));
        b.lib.lock().unwrap().delete_playlist(&id).unwrap();
        b.lib.lock().unwrap().delete_lyrics("u1", "imported").unwrap();
        sync_state(&b.lib, &dav, &b.me).unwrap();
        sync_state(&a.lib, &dav, &a.me).unwrap();
        assert_eq!(sql::<i64>(&a, "SELECT count(*) FROM playlists"), 0);
        assert_eq!(sql::<i64>(&a, "SELECT count(*) FROM lyrics WHERE source='imported'"), 0);

        // Older than 90 days: gone from the shared file too.
        let old = now_ms() - TOMBSTONE_TTL_MS - 1;
        exec(&a, &format!("UPDATE sync_tombstones SET at={old}"));
        let mut doc: Doc = serde_json::from_slice(&_srv.file(STATE_FILE).unwrap()).unwrap();
        for p in doc.playlists.values_mut() {
            p.at = old;
        }
        for s in doc.songs.values_mut() {
            if let Some(i) = s.imp.as_mut() {
                i.at = old;
            }
        }
        _srv.put_file(STATE_FILE, &serde_json::to_vec(&doc).unwrap());
        sync_state(&a.lib, &dav, &a.me).unwrap();
        let doc: Doc = serde_json::from_slice(&_srv.file(STATE_FILE).unwrap()).unwrap();
        assert!(doc.playlists.is_empty());
        assert!(doc.songs.values().all(|s| s.imp.is_none()));
        assert_eq!(sql::<i64>(&a, "SELECT count(*) FROM sync_tombstones"), 0);
    }

    #[test]
    fn same_song_in_another_file_is_found_by_its_hint() {
        let (_srv, dav) = server();
        let a = device("PC", &[("Blue Hour", "Aurora Fields", 200, "flac-copy")]);
        // The phone has an mp3 of the same song: another uid, length within 3 s.
        let b = device("Phone", &[("blue hour", "AURORA FIELDS", 202, "mp3-copy")]);
        let p = a.lib.lock().unwrap().create_playlist("Mix").unwrap();
        let t = track_id(&a, "flac-copy");
        a.lib.lock().unwrap().add_tracks_to_playlist(&p.id, &[t]).unwrap();
        a.lib.lock().unwrap().set_favorite("flac-copy", true).unwrap();
        a.lib.lock().unwrap().set_lyrics_offset("flac-copy", 350).unwrap();
        sync_state(&a.lib, &dav, &a.me).unwrap();
        sync_state(&b.lib, &dav, &b.me).unwrap();
        assert_eq!(sql::<i64>(&b, "SELECT favorite FROM stats WHERE uid='mp3-copy'"), 1);
        assert_eq!(sql::<i64>(&b, "SELECT offset_ms FROM lyrics_prefs WHERE uid='mp3-copy'"), 350);
        let items = b.lib.lock().unwrap().playlist_items(&p.id).unwrap();
        assert_eq!(items[0].track.as_ref().map(|t| t.uid.as_str()), Some("mp3-copy"));
    }

    #[test]
    fn settings_follow_the_latest_change() {
        let (_srv, dav) = server();
        let mut a = device("PC", SONGS);
        let mut b = device("Phone", SONGS);
        let now = now_ms();
        a.me.settings = Some(Stamped { v: serde_json::json!({"eq": [1]}), at: now, dev: a.me.id.clone() });
        b.me.settings = Some(Stamped { v: serde_json::json!({"eq": [2]}), at: now - 50, dev: b.me.id.clone() });
        sync_state(&a.lib, &dav, &a.me).unwrap();
        let o = sync_state(&b.lib, &dav, &b.me).unwrap();
        let got = o.received.settings.unwrap();
        assert_eq!(got.v, serde_json::json!({"eq": [1]}));
        assert_eq!(got.dev, a.me.id);
        // B takes them over with A's stamp: nothing more to send.
        b.me.settings = Some(got);
        let o = sync_state(&b.lib, &dav, &b.me).unwrap();
        assert!(o.received.settings.is_none() && !o.sent);
    }

    #[test]
    fn another_device_writing_in_between_is_merged_again() {
        let (srv, dav) = server();
        let a = device("PC", SONGS);
        a.lib.lock().unwrap().create_playlist("One").unwrap();
        sync_state(&a.lib, &dav, &a.me).unwrap();
        a.lib.lock().unwrap().create_playlist("Two").unwrap();
        srv.store.lock().unwrap().race_once = Some(STATE_FILE.into());
        let o = sync_state(&a.lib, &dav, &a.me).unwrap();
        assert!(o.sent);
        let doc: Doc = serde_json::from_slice(&srv.file(STATE_FILE).unwrap()).unwrap();
        assert_eq!(doc.playlists.len(), 2);
    }

    #[test]
    fn damaged_or_newer_files() {
        let (srv, dav) = server();
        let a = device("PC", SONGS);
        srv.store.lock().unwrap().dirs.insert(DIR.into());
        srv.put_file(STATE_FILE, b"{\"version\":1,\"playl");
        let o = sync_state(&a.lib, &dav, &a.me).unwrap();
        assert!(o.repaired && o.sent);
        assert!(srv.store.lock().unwrap().files.keys().any(|k| k.starts_with("musiccore/state.damaged-")));
        srv.put_file(STATE_FILE, br#"{"version":2}"#);
        let e = sync_state(&a.lib, &dav, &a.me).unwrap_err();
        assert_eq!(e.to_string(), "syncNewerVersion");
        assert_eq!(srv.file(STATE_FILE).unwrap(), br#"{"version":2}"#, "a newer format is left alone");
    }

    #[test]
    fn wrong_password() {
        let (srv, _) = server();
        let dav = Dav::new(&srv.url, "anna", "wrong").unwrap();
        assert_eq!(dav.check().unwrap_err().to_string(), "auth: nextcloudLogin");
        let ok = Dav::new(&srv.url, "anna", "app-pass").unwrap();
        ok.check().unwrap();
    }

    #[test]
    fn library_index_and_missing_songs() {
        let (srv, dav) = server();
        let a = device("PC", SONGS);
        let b = device("Phone", &[("Slow Rise", "Aurora Fields", 180, "u2")]);
        let p = a.lib.lock().unwrap().create_playlist("Focus").unwrap();
        let (t1, t2) = (track_id(&a, "u1"), track_id(&a, "u2"));
        a.lib.lock().unwrap().add_tracks_to_playlist(&p.id, &[t1, t2]).unwrap();
        assert_eq!(sync_index(&a.lib, &dav, &a.me).unwrap(), 0);
        assert_eq!(sync_index(&b.lib, &dav, &b.me).unwrap(), 1);
        sync_state(&a.lib, &dav, &a.me).unwrap();
        sync_state(&b.lib, &dav, &b.me).unwrap();

        let bl = b.lib.lock().unwrap();
        let devs = bl.remote_devices().unwrap();
        assert_eq!((devs[0].name.as_str(), devs[0].tracks), ("PC", 2));
        let missing = bl.missing_songs(Some(&p.id)).unwrap();
        assert_eq!(missing.len(), 1);
        assert_eq!((missing[0].uid.as_str(), missing[0].title.as_str(), missing[0].ext.as_str()), ("u1", "Blue Hour", "mp3"));
        assert_eq!(bl.remote_copy("u1").unwrap().unwrap().0, "PC");
        let items = bl.playlist_items(&p.id).unwrap();
        assert!(items[0].track.is_none());
        assert_eq!(items[0].hint.as_ref().unwrap().t, "Blue Hour");
        drop(bl);

        // Unchanged index: not uploaded again; the other side is not downloaded again.
        assert_eq!(sync_index(&a.lib, &dav, &a.me).unwrap(), 1);
        let before = srv.store.lock().unwrap().log.len();
        sync_index(&a.lib, &dav, &a.me).unwrap();
        let log = srv.store.lock().unwrap().log[before..].to_vec();
        assert_eq!(log, vec!["PROPFIND musiccore/devices".to_string()]);

        // A device whose index disappeared is forgotten.
        srv.store.lock().unwrap().files.retain(|k, _| !k.ends_with(&format!("{}.json", a.me.id)));
        sync_index(&b.lib, &dav, &b.me).unwrap();
        assert!(b.lib.lock().unwrap().remote_devices().unwrap().is_empty());

        // Upload list: songs in playlists or favorites.
        let up = a.lib.lock().unwrap().upload_candidates().unwrap();
        assert_eq!(up.iter().map(|u| u.uid.as_str()).collect::<Vec<_>>(), ["u1", "u2"]);
        assert_eq!(file_path("u1", "mp3"), "musiccore/files/u1.mp3");
    }

    #[test]
    fn copy_all_lists() {
        let (_srv, dav) = server();
        let a = device("PC", &[("Blue Hour", "Aurora Fields", 200, "u1"), ("Night Drive", "Kerala Dust", 250, "u3")]);
        let b = device("Phone", &[("Slow Rise", "Aurora Fields", 180, "u2"), ("Blue Hour", "Aurora Fields", 200, "u1")]);
        // No playlists or favorites: the normal upload list is empty, "all" has everything.
        assert!(a.lib.lock().unwrap().upload_candidates().unwrap().is_empty());
        let all = a.lib.lock().unwrap().upload_candidates_all().unwrap();
        assert_eq!(all.iter().map(|u| u.uid.as_str()).collect::<Vec<_>>(), ["u1", "u3"]);
        sync_index(&a.lib, &dav, &a.me).unwrap();
        sync_index(&b.lib, &dav, &b.me).unwrap();
        sync_index(&a.lib, &dav, &a.me).unwrap();
        // Each side lacks exactly what only the other has.
        let on_b = b.lib.lock().unwrap().missing_from_devices().unwrap();
        assert_eq!(on_b.iter().map(|m| (m.uid.as_str(), m.title.as_str())).collect::<Vec<_>>(), [("u3", "Night Drive")]);
        let on_a = a.lib.lock().unwrap().missing_from_devices().unwrap();
        assert_eq!(on_a.iter().map(|m| m.uid.as_str()).collect::<Vec<_>>(), ["u2"]);
        assert_eq!(file_path("u1", "../x"), "musiccore/files/u1.x");
    }

    fn yt(r: &str, seen: Option<i64>) -> SItem {
        SItem { kind: "youtube".into(), r#ref: r.into(), hint: None, seen }
    }
    fn loc(r: &str) -> SItem {
        SItem { kind: "local".into(), r#ref: r.into(), hint: None, seen: None }
    }

    #[test]
    fn youtube_entries_another_device_added_are_kept() {
        let now = now_ms();
        let pl = |items: Vec<SItem>, at: i64, dev: &str| SPlaylist { name: "P".into(), created: 1, at, dev: dev.into(), deleted: false, items };
        let mut local = Doc::default();
        let mut remote = Doc::default();
        // The phone (not connected to YouTube) reorders; the PC had added video V after "a".
        local.playlists.insert("p".into(), pl(vec![loc("b"), loc("a")], now, "phone"));
        remote.playlists.insert("p".into(), pl(vec![loc("a"), yt("V", Some(now - 10)), loc("b"), yt("OLD", Some(now - MAX_AGE_MS - 1))], now - 5, "pc"));
        let none = HashSet::new();
        let inp = MergeInput { me: "phone", last_sync: now - 100, known_videos: &none, had_videos: &none, now };
        let (m, conflicts) = merge(&local, &remote, &inp);
        let refs: Vec<_> = m.playlists["p"].items.iter().map(|i| i.r#ref.as_str()).collect();
        // V kept after "a"; OLD not refreshed by anyone for 30 days: dropped.
        assert_eq!(refs, ["b", "a", "V"]);
        assert_eq!(conflicts.len(), 1);

        // A video the phone had and removed stays removed.
        let had: HashSet<String> = ["V".to_string()].into();
        let inp = MergeInput { had_videos: &had, ..inp };
        let (m, _) = merge(&local, &remote, &inp);
        assert_eq!(m.playlists["p"].items.len(), 2);
    }

    #[test]
    fn merge_gives_the_same_answer_on_every_device() {
        let s = |v: bool, at: i64, dev: &str| Some(Stamped { v, at, dev: dev.into() });
        let mut x = Doc::default();
        let mut y = Doc::default();
        x.songs.insert("u".into(), SSong { fav: s(true, 10, "x"), plays: [("x".into(), Plays { n: 3, last: 5 })].into(), ..Default::default() });
        y.songs.insert("u".into(), SSong { fav: s(false, 10, "y"), plays: [("x".into(), Plays { n: 2, last: 4 }), ("y".into(), Plays { n: 1, last: 9 })].into(), ..Default::default() });
        x.playlists.insert("p".into(), SPlaylist { name: "X".into(), created: 1, at: 7, dev: "x".into(), deleted: false, items: vec![] });
        y.playlists.insert("p".into(), SPlaylist { name: "Y".into(), created: 1, at: 7, dev: "y".into(), deleted: false, items: vec![] });
        let none = HashSet::new();
        let (m1, _) = merge(&x, &y, &MergeInput { me: "x", last_sync: 0, known_videos: &none, had_videos: &none, now: 100 });
        let (m2, _) = merge(&y, &x, &MergeInput { me: "y", last_sync: 0, known_videos: &none, had_videos: &none, now: 100 });
        assert_eq!(canonical(&m1), canonical(&m2));
        assert_eq!(m1.songs["u"].plays["x"].n, 3);
        assert_eq!(m1.songs["u"].plays["y"].n, 1);
    }

    /// Against a real WebDAV server: `MUSICCORE_TEST_DAV=http://127.0.0.1:8099 MUSICCORE_TEST_DAV_USER=anna
    /// MUSICCORE_TEST_DAV_PASSWORD=app-pass cargo test -p musiccore-core real_server -- --ignored`
    /// (needs an empty account; tried with WsgiDAV mounted at /remote.php/dav/files/<user>).
    #[test]
    #[ignore]
    fn real_server() {
        let env = |k: &str| std::env::var(k).unwrap_or_else(|_| panic!("{k} not set"));
        let dav = Dav::new(&env("MUSICCORE_TEST_DAV"), &env("MUSICCORE_TEST_DAV_USER"), &env("MUSICCORE_TEST_DAV_PASSWORD")).unwrap();
        dav.check().unwrap();
        let a = device("PC", SONGS);
        let b = device("Phone", &SONGS[..1]);
        let id = a.lib.lock().unwrap().create_playlist("Focus").unwrap().id;
        let (t1, t2) = (track_id(&a, "u1"), track_id(&a, "u2"));
        a.lib.lock().unwrap().add_tracks_to_playlist(&id, &[t1, t2]).unwrap();
        a.lib.lock().unwrap().set_favorite("u2", true).unwrap();
        for d in [&a, &b, &a] {
            sync_index(&d.lib, &dav, &d.me).unwrap();
            sync_state(&d.lib, &dav, &d.me).unwrap();
        }
        assert_eq!(sql::<String>(&b, "SELECT name FROM playlists"), "Focus");
        assert_eq!(b.lib.lock().unwrap().remote_devices().unwrap()[0].name, "PC");
        assert_eq!(a.lib.lock().unwrap().remote_devices().unwrap()[0].name, "Phone");
        // If-Match: a stale ETag is refused.
        let (_, tag) = dav.get(STATE_FILE).unwrap().unwrap();
        let tag = tag.expect("server sends ETags");
        assert!(matches!(dav.put(STATE_FILE, br#"{"version":1}"#, Some("\"stale\"")).unwrap(), Put::Changed));
        assert_eq!(dav.etag(STATE_FILE).unwrap().as_deref(), Some(tag.as_str()));
        // Conflict, logged on the device that syncs second.
        let t = now_ms() + 1000;
        exec(&a, &format!("UPDATE playlists SET name='Work', updated_at={t}, changed_by=''"));
        exec(&b, &format!("UPDATE playlists SET name='Study', updated_at={}, changed_by=''", t + 5));
        sync_state(&a.lib, &dav, &a.me).unwrap();
        assert_eq!(sync_state(&b.lib, &dav, &b.me).unwrap().conflicts, 1);
        sync_state(&a.lib, &dav, &a.me).unwrap();
        assert_eq!(sql::<String>(&a, "SELECT name FROM playlists"), "Study");
        // A file up and down, with a name that needs encoding, then the folder removed.
        let dir = std::env::temp_dir().join(format!("mc-real-{}", now_ms()));
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("a b ü.bin");
        let data: Vec<u8> = (0..300_000u32).map(|i| (i % 251) as u8).collect();
        std::fs::write(&src, &data).unwrap();
        dav.ensure_dir(FILES_DIR).unwrap();
        let path = format!("{FILES_DIR}/a b ü.bin");
        let mut seen = 0;
        dav.upload(&path, &src, &AtomicBool::new(false), &mut |n| seen = n).unwrap();
        assert_eq!(seen, data.len() as u64);
        let listed = dav.list(FILES_DIR).unwrap();
        assert_eq!((listed[0].name.as_str(), listed[0].size), ("a b ü.bin", data.len() as u64));
        let dst = dir.join("back.bin");
        dav.download(&path, &dst, &AtomicBool::new(false), &mut |_| {}).unwrap();
        assert_eq!(std::fs::read(&dst).unwrap(), data);
        dav.delete(&format!("{FILES_DIR}/")).unwrap();
        assert!(dav.list(FILES_DIR).unwrap().is_empty());
        let _ = std::fs::remove_dir_all(dir);
    }
}
