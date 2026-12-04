//! YouTube part of the library: playlists, videos, matches to local files.
//!
//! The YouTube API Services Developer Policies allow keeping API data (titles, thumbnails,
//! video IDs…) 30 days, then it must be refreshed or deleted. So:
//! * every stored video carries `fetched_at`; the plugin refreshes them after 20 days;
//! * [`Library::yt_purge`] deletes videos older than 30 days and **everything that names a
//!   video without a fresh record**: matches, YouTube entries in local playlists, favorites,
//!   play counts and lyrics of that video;
//! * [`Library::yt_clear_all`] deletes all of it when the user disconnects.

use std::collections::HashMap;

use rusqlite::{params, params_from_iter, OptionalExtension, Row};

use crate::db::Library;
use crate::model::{MatchCandidate, Track, YtInfo, YtPlaylistRow};
use crate::youtube::{self, Items, YtItem, YtPlaylist, YtVideo, MAX_AGE_MS, SURE_MATCH, UID_PREFIX};
use crate::{now_ms, Result};

const YT_COLS: &str = "v.id, v.video_id, v.title, v.channel, v.duration_ms, v.thumb, v.embeddable, \
     COALESCE(s.favorite,0), COALESCE(s.play_count,0), \
     (SELECT MIN(t.id) FROM yt_matches m JOIN tracks t ON t.uid=m.uid WHERE m.video_id=v.video_id), \
     EXISTS(SELECT 1 FROM lyrics l WHERE l.uid='yt:'||v.video_id AND l.missing=0 AND l.instrumental=0)";

const YT_FROM: &str = "FROM yt_videos v LEFT JOIN stats s ON s.uid='yt:'||v.video_id";

fn yt_track(r: &Row) -> rusqlite::Result<Track> {
    let video_id: String = r.get(1)?;
    let channel: String = r.get(3)?;
    Ok(Track {
        id: -r.get::<_, i64>(0)?,
        uid: youtube::uid_of(&video_id),
        path: format!("https://www.youtube.com/watch?v={video_id}"),
        title: r.get(2)?,
        artist: youtube::channel_artist(&channel),
        duration_ms: r.get::<_, i64>(4)? as u64,
        codec: "youtube".into(),
        has_lyrics: r.get::<_, i64>(10)? != 0,
        favorite: r.get::<_, i64>(7)? != 0,
        play_count: r.get::<_, i64>(8)? as u32,
        source: "youtube".into(),
        youtube: Some(YtInfo { video_id, channel, thumb: r.get(5)?, embeddable: r.get::<_, i64>(6)? != 0, matched_id: r.get(9)? }),
        ..Default::default()
    })
}

/// What to put in the queue for a track: the matched local file, the video if it can be
/// played embedded, or nothing.
pub fn queue_id(t: &Track) -> Option<i64> {
    match &t.youtube {
        None => Some(t.id),
        Some(y) => y.matched_id.or(y.embeddable.then_some(t.id)),
    }
}

impl Library {
    /// YouTube tracks by (negative) queue id.
    pub(crate) fn yt_tracks(&self, ids: &[i64]) -> Result<HashMap<i64, Track>> {
        let mut map = HashMap::new();
        for chunk in ids.chunks(500) {
            let marks = vec!["?"; chunk.len()].join(",");
            let sql = format!("SELECT {YT_COLS} {YT_FROM} WHERE v.id IN ({marks})");
            let mut st = self.conn.prepare(&sql)?;
            let pos: Vec<i64> = chunk.iter().map(|i| -i).collect();
            for t in st.query_map(params_from_iter(pos.iter()), yt_track)? {
                let t = t?;
                map.insert(t.id, t);
            }
        }
        Ok(map)
    }

    /// YouTube tracks by video ID.
    pub fn yt_tracks_by_video(&self, video_ids: &[&str]) -> Result<HashMap<String, Track>> {
        let mut map = HashMap::new();
        for chunk in video_ids.chunks(500) {
            let marks = vec!["?"; chunk.len()].join(",");
            let sql = format!("SELECT {YT_COLS} {YT_FROM} WHERE v.video_id IN ({marks})");
            let mut st = self.conn.prepare(&sql)?;
            for t in st.query_map(params_from_iter(chunk.iter()), yt_track)? {
                let t = t?;
                map.insert(t.youtube.as_ref().map(|y| y.video_id.clone()).unwrap_or_default(), t);
            }
        }
        Ok(map)
    }

    fn put_basic(tx: &rusqlite::Transaction, items: &[YtItem], now: i64) -> Result<()> {
        let mut st = tx.prepare(
            "INSERT INTO yt_videos(video_id,title,channel,thumb,fetched_at) VALUES(?1,?2,?3,?4,?5)
             ON CONFLICT(video_id) DO UPDATE SET title=excluded.title, channel=excluded.channel,
               thumb=excluded.thumb, fetched_at=excluded.fetched_at",
        )?;
        for i in items {
            st.execute(params![i.video_id, i.title, i.channel, i.thumb, now])?;
        }
        Ok(())
    }

    /// Stores full details from `videos.list` (also refreshes `fetched_at`).
    pub fn yt_put_videos(&mut self, videos: &[YtVideo]) -> Result<()> {
        let now = now_ms();
        let tx = self.conn.transaction()?;
        {
            let mut st = tx.prepare(
                "INSERT INTO yt_videos(video_id,title,channel,duration_ms,thumb,embeddable,fetched_at,details_at)
                 VALUES(?1,?2,?3,?4,?5,?6,?7,?7)
                 ON CONFLICT(video_id) DO UPDATE SET title=excluded.title, channel=excluded.channel,
                   duration_ms=excluded.duration_ms, thumb=excluded.thumb, embeddable=excluded.embeddable,
                   fetched_at=excluded.fetched_at, details_at=excluded.details_at",
            )?;
            for v in videos {
                st.execute(params![v.video_id, v.title, v.channel, v.duration_ms as i64, v.thumb, v.embeddable as i64, now])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    /// Videos YouTube no longer returns (deleted, made private): removed with everything naming them.
    pub fn yt_delete_videos(&mut self, video_ids: &[String]) -> Result<u32> {
        if video_ids.is_empty() {
            return Ok(0);
        }
        {
            let mut st = self.conn.prepare("DELETE FROM yt_videos WHERE video_id=?1")?;
            for v in video_ids {
                st.execute([v])?;
            }
        }
        self.yt_drop_orphans()
    }

    /// Replaces the list of the user's playlists. `likes` is the "Liked videos" list, shown first.
    pub fn yt_set_playlists(&mut self, lists: &[YtPlaylist], likes: Option<&str>) -> Result<()> {
        let now = now_ms();
        let tx = self.conn.transaction()?;
        {
            let mut keep: Vec<&str> = lists.iter().map(|p| p.id.as_str()).collect();
            keep.extend(likes);
            let marks = vec!["?"; keep.len()].join(",");
            let sql = if keep.is_empty() {
                "DELETE FROM yt_playlists".to_string()
            } else {
                format!("DELETE FROM yt_playlists WHERE id NOT IN ({marks})")
            };
            tx.execute(&sql, params_from_iter(keep.iter()))?;
            let mut st = tx.prepare(
                "INSERT INTO yt_playlists(id,title,item_count,thumb,pos,special,fetched_at) VALUES(?1,?2,?3,?4,?5,?6,?7)
                 ON CONFLICT(id) DO UPDATE SET title=excluded.title, item_count=excluded.item_count, thumb=excluded.thumb,
                   pos=excluded.pos, special=excluded.special, fetched_at=excluded.fetched_at",
            )?;
            if let Some(l) = likes {
                st.execute(params![l, "", 0, "", -1, "likes", now])?;
            }
            for (i, p) in lists.iter().enumerate() {
                st.execute(params![p.id, p.title, p.item_count, p.thumb, i as i64, None::<String>, now])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    /// Replaces the videos of one playlist.
    pub fn yt_set_items(&mut self, playlist_id: &str, items: &Items) -> Result<()> {
        let now = now_ms();
        let tx = self.conn.transaction()?;
        Self::put_basic(&tx, &items.items, now)?;
        tx.execute("DELETE FROM yt_items WHERE playlist_id=?1", [playlist_id])?;
        {
            let mut st = tx.prepare("INSERT INTO yt_items(playlist_id,pos,video_id) VALUES(?1,?2,?3)")?;
            for (i, it) in items.items.iter().enumerate() {
                st.execute(params![playlist_id, i as i64, it.video_id])?;
            }
        }
        tx.execute(
            "UPDATE yt_playlists SET items_at=?2, hidden=?3, item_count=?4, fetched_at=?2,
               thumb=CASE WHEN thumb='' THEN ?5 ELSE thumb END WHERE id=?1",
            params![playlist_id, now, items.hidden, items.items.len() as i64, items.items.first().map(|i| i.thumb.as_str()).unwrap_or("")],
        )?;
        tx.commit()?;
        Ok(())
    }

    pub fn yt_playlists(&self) -> Result<Vec<YtPlaylistRow>> {
        let mut st = self.conn.prepare("SELECT id,title,item_count,thumb,special,hidden,items_at FROM yt_playlists ORDER BY pos")?;
        let v = st
            .query_map([], |r| {
                Ok(YtPlaylistRow {
                    id: r.get(0)?,
                    title: r.get(1)?,
                    item_count: r.get::<_, i64>(2)? as u32,
                    thumb: r.get(3)?,
                    special: r.get(4)?,
                    hidden: r.get::<_, i64>(5)? as u32,
                    items_at: r.get(6)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    pub fn yt_playlist(&self, id: &str) -> Result<Option<YtPlaylistRow>> {
        Ok(self.yt_playlists()?.into_iter().find(|p| p.id == id))
    }

    /// The videos of a playlist, in order.
    pub fn yt_playlist_tracks(&self, id: &str) -> Result<Vec<Track>> {
        let sql = format!("SELECT {YT_COLS} FROM yt_items i JOIN yt_videos v ON v.video_id=i.video_id LEFT JOIN stats s ON s.uid='yt:'||v.video_id WHERE i.playlist_id=?1 ORDER BY i.pos");
        let mut st = self.conn.prepare(&sql)?;
        let v = st.query_map([id], yt_track)?.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Queue ids for a YouTube playlist (matched local files instead of videos).
    pub fn yt_queue_ids(&self, id: &str) -> Result<Vec<i64>> {
        Ok(self.yt_playlist_tracks(id)?.iter().filter_map(queue_id).collect())
    }

    /// Video IDs whose details are older than `older_than_ms` (or were never loaded),
    /// including videos only named by matches or local playlists.
    pub fn yt_stale_videos(&self, older_than_ms: i64) -> Result<Vec<String>> {
        let cut = now_ms() - older_than_ms;
        let mut st = self.conn.prepare("SELECT video_id FROM yt_videos WHERE details_at < ?1 ORDER BY details_at")?;
        let v = st.query_map([cut], |r| r.get(0))?.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    /// Playlists whose videos were loaded longer than `older_than_ms` ago (or never).
    pub fn yt_stale_playlists(&self, older_than_ms: i64) -> Result<Vec<String>> {
        let cut = now_ms() - older_than_ms;
        let mut st = self.conn.prepare("SELECT id FROM yt_playlists WHERE items_at < ?1 ORDER BY pos")?;
        let v = st.query_map([cut], |r| r.get(0))?.collect::<rusqlite::Result<_>>()?;
        Ok(v)
    }

    // ------------------------------------------------------------- matching

    pub fn yt_set_match(&self, video_id: &str, uid: &str) -> Result<()> {
        self.conn.execute(
            "INSERT INTO yt_matches(video_id,uid,updated_at) VALUES(?1,?2,?3)
             ON CONFLICT(video_id) DO UPDATE SET uid=excluded.uid, updated_at=excluded.updated_at",
            params![video_id, uid, now_ms()],
        )?;
        Ok(())
    }

    pub fn yt_clear_match(&self, video_id: &str) -> Result<()> {
        self.conn.execute("DELETE FROM yt_matches WHERE video_id=?1", [video_id])?;
        Ok(())
    }

    /// Local songs that may be this video, best first (at most `limit`, score ≥ 0.3).
    pub fn yt_match_candidates(&self, video_track_id: i64, limit: usize) -> Result<Vec<MatchCandidate>> {
        let Some(v) = self.track(video_track_id)? else { return Ok(vec![]) };
        let Some(y) = &v.youtube else { return Ok(vec![]) };
        let (artist, title) = youtube::song_of(&v.title, &y.channel);
        let mut w = youtube::words(&title);
        w.sort_by_key(|x| std::cmp::Reverse(x.chars().count()));
        w.truncate(4);
        if w.is_empty() {
            w = youtube::words(&artist);
            w.truncate(2);
        }
        if w.is_empty() {
            return Ok(vec![]);
        }
        let cond = vec!["t.search LIKE ? ESCAPE '\\'"; w.len()].join(" OR ");
        let sql = format!("SELECT t.id FROM tracks t WHERE {cond} LIMIT 400");
        let pats: Vec<String> = w.iter().map(|x| crate::db::like_escape(x)).collect();
        let ids: Vec<i64> = {
            let mut st = self.conn.prepare(&sql)?;
            let r = st.query_map(params_from_iter(pats.iter()), |r| r.get(0))?;
            r.collect::<rusqlite::Result<_>>()?
        };
        let mut out: Vec<MatchCandidate> = self
            .tracks_by_ids(&ids)?
            .into_iter()
            .map(|t| {
                let score = youtube::match_score(&v.title, &y.channel, v.duration_ms, &t.title, &t.artist, t.duration_ms);
                MatchCandidate { track: t, score }
            })
            .filter(|c| c.score >= 0.3)
            .collect();
        out.sort_by(|a, b| b.score.total_cmp(&a.score));
        out.truncate(limit);
        Ok(out)
    }

    /// Matches every unmatched video of a playlist whose best local candidate is a sure
    /// match and clearly ahead of the next one. Returns how many were matched.
    pub fn yt_auto_match(&self, playlist_id: &str) -> Result<u32> {
        let mut n = 0;
        for t in self.yt_playlist_tracks(playlist_id)? {
            let Some(y) = &t.youtube else { continue };
            if y.matched_id.is_some() {
                continue;
            }
            let c = self.yt_match_candidates(t.id, 2)?;
            let Some(best) = c.first() else { continue };
            let clear = c.get(1).map(|s| best.score - s.score >= 0.1).unwrap_or(true);
            if best.score >= SURE_MATCH && clear {
                self.yt_set_match(&y.video_id, &best.track.uid)?;
                n += 1;
            }
        }
        Ok(n)
    }

    // ------------------------------------------------------- 30-day rule

    /// Deletes YouTube data older than 30 days and everything naming such videos.
    /// Returns the number of videos removed.
    pub fn yt_purge(&mut self) -> Result<u32> {
        let cut = now_ms() - MAX_AGE_MS;
        let n = self.conn.execute("DELETE FROM yt_videos WHERE fetched_at < ?1", [cut])? as u32;
        self.conn.execute("DELETE FROM yt_playlists WHERE fetched_at < ?1", [cut])?;
        self.conn.execute("DELETE FROM yt_seen WHERE seen_at < ?1", [cut])?;
        self.yt_drop_orphans()?;
        Ok(n)
    }

    /// Removes rows that name a video without a stored record.
    fn yt_drop_orphans(&mut self) -> Result<u32> {
        let tx = self.conn.transaction()?;
        let gone = "NOT IN (SELECT video_id FROM yt_videos)";
        // Playlist entries stay while another device confirmed the video in the last 30 days
        // (yt_seen, from sync); they show as "not loaded" here.
        let not_seen = "ref NOT IN (SELECT video_id FROM yt_seen)";
        let gone_uid = format!("LIKE '{UID_PREFIX}%' AND substr(uid,{}) {gone}", UID_PREFIX.len() + 1);
        tx.execute(&format!("DELETE FROM yt_items WHERE video_id {gone}"), [])?;
        let n = tx.execute(&format!("DELETE FROM yt_matches WHERE video_id {gone}"), [])? as u32;
        let changed: Vec<String> = {
            let mut st = tx.prepare(&format!("SELECT DISTINCT playlist_id FROM playlist_items WHERE kind='youtube' AND ref {gone} AND {not_seen}"))?;
            let r = st.query_map([], |r| r.get(0))?;
            r.collect::<rusqlite::Result<_>>()?
        };
        tx.execute(&format!("DELETE FROM playlist_items WHERE kind='youtube' AND ref {gone} AND {not_seen}"), [])?;
        for p in &changed {
            // Close the gaps left in the positions.
            let rest: Vec<(String, String, Option<String>)> = {
                let mut st = tx.prepare("SELECT kind, ref, hint FROM playlist_items WHERE playlist_id=?1 ORDER BY pos")?;
                let r = st.query_map([p], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?;
                r.collect::<rusqlite::Result<_>>()?
            };
            tx.execute("DELETE FROM playlist_items WHERE playlist_id=?1", [p])?;
            for (i, (k, r, h)) in rest.iter().enumerate() {
                tx.execute("INSERT INTO playlist_items(playlist_id,pos,kind,ref,hint) VALUES(?1,?2,?3,?4,?5)", params![p, i as i64, k, r, h])?;
            }
            // Not a change by the user: updated_at stays, so sync does not pass the removal
            // on to devices that still have the video.
        }
        for table in ["stats", "lyrics", "lyrics_prefs"] {
            tx.execute(&format!("DELETE FROM {table} WHERE uid {gone_uid}"), [])?;
        }
        tx.commit()?;
        Ok(n)
    }

    /// Everything from YouTube, for "disconnect": videos, playlists, matches, YouTube entries
    /// in local playlists, and favorites, play counts and lyrics of videos.
    pub fn yt_clear_all(&mut self) -> Result<()> {
        self.conn.execute_batch("DELETE FROM yt_items; DELETE FROM yt_playlists; DELETE FROM yt_videos; DELETE FROM yt_seen;")?;
        self.yt_drop_orphans()?;
        Ok(())
    }

    /// The match of a video, if any (uid of the local file).
    pub fn yt_match_of(&self, video_id: &str) -> Result<Option<String>> {
        Ok(self.conn.query_row("SELECT uid FROM yt_matches WHERE video_id=?1", [video_id], |r| r.get(0)).optional()?)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::TagInfo;

    fn local(lib: &mut Library, title: &str, artist: &str, ms: u64) -> i64 {
        let folder = match lib.folders().unwrap().first() {
            Some(f) => f.id,
            None => lib.add_folder("/music").unwrap().id,
        };
        let tx = lib.transaction().unwrap();
        let path = format!("/music/{title}.mp3");
        let t = TagInfo { title: title.into(), artist: artist.into(), duration_ms: ms, codec: "mp3".into(), ..Default::default() };
        Library::upsert_track(&tx, folder, std::path::Path::new(&path), 1, 1, &format!("uid-{title}"), &t).unwrap();
        tx.commit().unwrap();
        lib.query_ids(&Default::default()).unwrap().into_iter().find(|id| lib.track(*id).unwrap().unwrap().title == title).unwrap()
    }

    fn item(id: &str, title: &str) -> YtItem {
        YtItem {
            video_id: id.into(),
            title: title.into(),
            channel: "Aurora Fields - Topic".into(),
            thumb: "https://i.ytimg.com/x.jpg".into(),
        }
    }

    fn seed(lib: &mut Library) {
        lib.yt_set_playlists(&[YtPlaylist { id: "PL1".into(), title: "Focus".into(), item_count: 2, thumb: "".into() }], Some("LL"))
            .unwrap();
        let items = Items { items: vec![item("aaaaaaaaaaa", "Slow Rise"), item("bbbbbbbbbbb", "Blue Hour (Official Video)")], hidden: 1 };
        lib.yt_set_items("PL1", &items).unwrap();
        lib.yt_put_videos(&[
            YtVideo {
                video_id: "aaaaaaaaaaa".into(),
                title: "Slow Rise".into(),
                channel: "Aurora Fields - Topic".into(),
                duration_ms: 170_000,
                thumb: "t".into(),
                embeddable: true,
            },
            YtVideo {
                video_id: "bbbbbbbbbbb".into(),
                title: "Blue Hour (Official Video)".into(),
                channel: "Aurora Fields - Topic".into(),
                duration_ms: 190_000,
                thumb: "t".into(),
                embeddable: false,
            },
        ])
        .unwrap();
    }

    #[test]
    fn playlists_tracks_and_queue_ids() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let pls = lib.yt_playlists().unwrap();
        assert_eq!(pls.iter().map(|p| p.id.as_str()).collect::<Vec<_>>(), ["LL", "PL1"]);
        assert_eq!(pls[0].special.as_deref(), Some("likes"));
        assert_eq!((pls[1].hidden, pls[1].item_count, pls[1].thumb.as_str()), (1, 2, "https://i.ytimg.com/x.jpg"));
        let tracks = lib.yt_playlist_tracks("PL1").unwrap();
        assert_eq!(tracks.len(), 2);
        let t = &tracks[0];
        assert!(t.id < 0);
        assert_eq!(
            (t.source.as_str(), t.uid.as_str(), t.artist.as_str(), t.duration_ms),
            ("youtube", "yt:aaaaaaaaaaa", "Aurora Fields", 170_000)
        );
        // Same track through the generic lookups, mixed with nothing else.
        assert_eq!(lib.track(t.id).unwrap().as_ref(), Some(t));
        assert_eq!(lib.tracks_by_ids(&[tracks[1].id, t.id, 999]).unwrap().len(), 2);
        // The second video may not be embedded: left out of the queue.
        assert_eq!(lib.yt_queue_ids("PL1").unwrap(), vec![t.id]);
        // Ids stay stable when the playlist is loaded again.
        lib.yt_set_items("PL1", &Items { items: vec![item("aaaaaaaaaaa", "Slow Rise")], hidden: 0 }).unwrap();
        assert_eq!(lib.yt_playlist_tracks("PL1").unwrap()[0].id, t.id);
        // A playlist gone from the account disappears with its items.
        lib.yt_set_playlists(&[], None).unwrap();
        assert!(lib.yt_playlists().unwrap().is_empty());
        assert!(lib.yt_playlist_tracks("PL1").unwrap().is_empty());
    }

    #[test]
    fn matching_and_mixed_local_playlists() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let slow = local(&mut lib, "Slow Rise", "Aurora Fields", 171_000);
        local(&mut lib, "Slow Train", "Somebody Else", 300_000);
        let blue = local(&mut lib, "Blue Hour", "Aurora Fields", 190_500);
        let vids = lib.yt_playlist_tracks("PL1").unwrap();
        let c = lib.yt_match_candidates(vids[0].id, 5).unwrap();
        assert_eq!(c[0].track.id, slow);
        assert!(c[0].score >= SURE_MATCH);
        assert!(c.iter().all(|x| x.track.title != "Blue Hour"));
        assert_eq!(lib.yt_auto_match("PL1").unwrap(), 2);
        let vids = lib.yt_playlist_tracks("PL1").unwrap();
        assert_eq!(vids[0].youtube.as_ref().unwrap().matched_id, Some(slow));
        // Matched videos play the local file, even the one that may not be embedded.
        assert_eq!(lib.yt_queue_ids("PL1").unwrap(), vec![slow, blue]);

        // A local playlist can hold YouTube videos next to local songs.
        let p = lib.create_playlist("Mixed").unwrap();
        lib.yt_clear_match("aaaaaaaaaaa").unwrap();
        lib.add_tracks_to_playlist(&p.id, &[blue, vids[0].id]).unwrap();
        let items = lib.playlist_items(&p.id).unwrap();
        assert_eq!((items[1].kind.as_str(), items[1].r#ref.as_str()), ("youtube", "aaaaaaaaaaa"));
        assert_eq!(items[1].track.as_ref().unwrap().id, vids[0].id);
        assert_eq!(lib.playlist_track_ids(&p.id).unwrap(), vec![blue, vids[0].id]);
        assert_eq!(lib.playlists().unwrap()[0].duration_ms, 190_500 + 170_000);
    }

    #[test]
    fn thirty_day_rule_and_disconnect() {
        let mut lib = Library::open_in_memory().unwrap();
        seed(&mut lib);
        let slow = local(&mut lib, "Slow Rise", "Aurora Fields", 171_000);
        let vids = lib.yt_playlist_tracks("PL1").unwrap();
        lib.yt_set_match("aaaaaaaaaaa", "uid-Slow Rise").unwrap();
        lib.set_favorite("yt:aaaaaaaaaaa", true).unwrap();
        lib.set_favorite("yt:bbbbbbbbbbb", true).unwrap();
        lib.put_lyrics("yt:aaaaaaaaaaa", "lrclib", "[00:01.00]x", false, false).unwrap();
        let p = lib.create_playlist("Mixed").unwrap();
        lib.add_tracks_to_playlist(&p.id, &[vids[0].id, slow, vids[1].id]).unwrap();

        // Nothing is old yet.
        assert_eq!(lib.yt_purge().unwrap(), 0);
        assert_eq!(lib.playlist_items(&p.id).unwrap().len(), 3);
        assert!(lib.yt_stale_videos(youtube::REFRESH_AFTER_MS).unwrap().is_empty());

        // Video A was last confirmed 31 days ago.
        let old = now_ms() - MAX_AGE_MS - 86_400_000;
        lib.conn.execute("UPDATE yt_videos SET fetched_at=?1, details_at=?1 WHERE video_id='aaaaaaaaaaa'", [old]).unwrap();
        assert_eq!(lib.yt_stale_videos(youtube::REFRESH_AFTER_MS).unwrap(), vec!["aaaaaaaaaaa".to_string()]);
        assert_eq!(lib.yt_purge().unwrap(), 1);
        assert!(lib.yt_match_of("aaaaaaaaaaa").unwrap().is_none());
        assert!(lib.lyrics_rows("yt:aaaaaaaaaaa").unwrap().is_empty());
        let items = lib.playlist_items(&p.id).unwrap();
        assert_eq!(items.iter().map(|i| (i.pos, i.kind.as_str())).collect::<Vec<_>>(), [(0, "local"), (1, "youtube")]);
        assert_eq!(lib.yt_playlist_tracks("PL1").unwrap().len(), 1);
        // The local song and its stats are untouched.
        assert!(lib.track(slow).unwrap().is_some());

        // Disconnect: everything from YouTube goes, local data stays.
        lib.yt_clear_all().unwrap();
        assert!(lib.yt_playlists().unwrap().is_empty());
        assert_eq!(lib.playlist_items(&p.id).unwrap().len(), 1);
        assert!(!lib
            .conn
            .query_row("SELECT COUNT(*) FROM stats WHERE uid LIKE 'yt:%'", [], |r| r.get::<_, i64>(0))
            .map(|n| n > 0)
            .unwrap());
        assert_eq!(lib.track_count().unwrap(), 1);
    }
}
