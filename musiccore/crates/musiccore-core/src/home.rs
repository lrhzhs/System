//! Start tab: recently played, recently added, most played, songs to rediscover, automatic
//! mixes and listening stats, all from the local library and its play history.
//!
//! Mixes are rebuilt from the library on every call. Their order is random but fixed for a
//! day (seeded by the local date), so the covers shown on the card are what plays.

use std::collections::{HashMap, HashSet};

use rusqlite::params;
use serde::Serialize;

use crate::db::{track_from_row, Library, TRACK_COLS};
use crate::model::Track;
use crate::Result;

const DAY: i64 = 86_400_000;
/// Songs per row on the Start tab.
const ROW: usize = 12;
/// Songs per mix.
pub const MIX_SIZE: usize = 60;
/// A genre, decade or artist needs this many songs for its own mix.
const MIX_MIN: usize = 5;

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Home {
    pub total_tracks: u32,
    pub recent: Vec<Track>,
    pub added: Vec<Track>,
    pub top: Vec<Track>,
    pub rediscover: Vec<Track>,
    pub mixes: Vec<Mix>,
    pub stats: ListenStats,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Mix {
    /// Pass to [`Library::mix_ids`]: "daily", "favorites", "discover", "artist:…", "genre:…", "decade:1990".
    pub id: String,
    /// daily | favorites | discover | artist | genre | decade
    pub kind: String,
    /// Artist or genre name, or the decade's first year; empty for the others.
    pub name: String,
    pub tracks: u32,
    /// Up to four songs from different albums, for a cover collage.
    pub cover_ids: Vec<i64>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ListenStats {
    /// Last 7 days including today.
    pub week_ms: i64,
    pub week_plays: u32,
    /// The 7 days before that.
    pub prev_week_ms: i64,
    /// One entry per day, oldest first, today last.
    pub days: Vec<DayStat>,
    /// Most played artists of the last 30 days.
    pub top_artists: Vec<ArtistStat>,
    /// Days in a row with at least one play, up to today (or yesterday).
    pub streak_days: u32,
    /// All plays ever counted (all devices, from the library's counters).
    pub total_plays: u64,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DayStat {
    /// Start of the local day (epoch ms).
    pub start: i64,
    pub ms: i64,
    pub plays: u32,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ArtistStat {
    pub artist: String,
    pub plays: u32,
    pub ms: i64,
    pub cover_id: i64,
}

/// What the mixes are made from: one row per song, no strings beyond what grouping needs.
#[derive(Debug, Clone)]
struct Cand {
    id: i64,
    uid: String,
    artist: String,
    album: String,
    genre: String,
    year: Option<u32>,
    added_at: i64,
    plays: u32,
    fav: bool,
    last: i64,
}

/// splitmix64: a small, good, seedable hash for "random but the same all day".
fn mix64(mut x: u64) -> u64 {
    x = x.wrapping_add(0x9E37_79B9_7F4A_7C15);
    x = (x ^ (x >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    x = (x ^ (x >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    x ^ (x >> 31)
}

/// 0..1, fixed for (seed, id).
fn rand01(seed: u64, id: i64) -> f64 {
    (mix64(seed ^ (id as u64).wrapping_mul(0x2545_F491_4F6C_DD1D)) >> 11) as f64 / (1u64 << 53) as f64
}

fn shuffle(v: &mut [&Cand], seed: u64) {
    v.sort_by(|a, b| rand01(seed, a.id).total_cmp(&rand01(seed, b.id)));
}

/// Reorder so the same artist does not play twice in a row where that can be avoided.
fn spread(list: Vec<&Cand>) -> Vec<&Cand> {
    let mut rest = list;
    let mut out: Vec<&Cand> = Vec::with_capacity(rest.len());
    while !rest.is_empty() {
        let last = out.last().map(|c| c.artist.to_lowercase());
        let i = rest.iter().position(|c| Some(c.artist.to_lowercase()) != last).unwrap_or(0);
        out.push(rest.remove(i));
    }
    out
}

/// The genre a song is grouped under: the first of "Rock; Pop" or "Rock/Pop", lower case.
fn genre_key(g: &str) -> String {
    g.split([';', ',', '/', '|']).next().unwrap_or("").trim().to_lowercase()
}

fn decade(y: Option<u32>) -> Option<u32> {
    y.filter(|y| (1900..=2100).contains(y)).map(|y| y / 10 * 10)
}

fn local_day(ts: i64, offset_ms: i64) -> i64 {
    (ts + offset_ms).div_euclid(DAY)
}

impl Library {
    fn candidates(&self) -> Result<Vec<Cand>> {
        let mut st = self.conn.prepare(
            "SELECT t.id, t.uid, t.artist, t.album, t.genre, t.year, t.added_at,
                    COALESCE(s.play_count,0), COALESCE(s.favorite,0), COALESCE(s.last_played,0)
             FROM tracks t LEFT JOIN stats s ON s.uid=t.uid ORDER BY t.id",
        )?;
        let rows = st.query_map([], |r| {
            Ok(Cand {
                id: r.get(0)?,
                uid: r.get(1)?,
                artist: r.get(2)?,
                album: r.get(3)?,
                genre: r.get(4)?,
                year: r.get(5)?,
                added_at: r.get(6)?,
                plays: r.get::<_, i64>(7)?.max(0) as u32,
                fav: r.get::<_, i64>(8)? != 0,
                last: r.get(9)?,
            })
        })?;
        let mut seen = HashSet::new();
        // The same file in two folders has one uid: keep it once.
        Ok(rows.collect::<rusqlite::Result<Vec<_>>>()?.into_iter().filter(|c| seen.insert(c.uid.clone())).collect())
    }

    fn tracks_where(&self, cond: &str, order: &str, limit: usize, p: &[&dyn rusqlite::ToSql]) -> Result<Vec<Track>> {
        let sql = format!("SELECT {TRACK_COLS} FROM tracks t LEFT JOIN stats s ON s.uid=t.uid WHERE {cond} ORDER BY {order} LIMIT {limit}");
        let mut st = self.conn.prepare(&sql)?;
        let v = st.query_map(p, track_from_row)?.collect::<rusqlite::Result<Vec<_>>>()?;
        let mut seen = HashSet::new();
        Ok(v.into_iter().filter(|t| seen.insert(t.uid.clone())).collect())
    }

    /// Everything the Start tab shows. `tz_offset_min`: the device's offset from UTC (minutes,
    /// east positive), so "today" and the daily mix follow the local date.
    pub fn home(&self, now: i64, tz_offset_min: i32) -> Result<Home> {
        let off = tz_offset_min as i64 * 60_000;
        let total_tracks: i64 = self.conn.query_row("SELECT COUNT(*) FROM tracks", [], |r| r.get(0))?;
        let recent = self.tracks_where("s.last_played IS NOT NULL", "s.last_played DESC", ROW * 2, &[])?.into_iter().take(ROW).collect();
        // At most two songs per album, so one album added at once does not fill the row.
        let mut per_album: HashMap<String, u32> = HashMap::new();
        let added = self
            .tracks_where("1", "t.added_at DESC, t.id DESC", ROW * 10, &[])?
            .into_iter()
            .filter(|t| {
                let n = per_album.entry(format!("{}\u{1}{}", t.album, t.artist)).or_default();
                *n += 1;
                t.album.is_empty() || *n <= 2
            })
            .take(ROW)
            .collect();
        let top = self.tracks_where("COALESCE(s.play_count,0) > 0", "s.play_count DESC, s.last_played DESC", ROW, &[])?;
        let month_ago = now - 30 * DAY;
        let rediscover = self.tracks_where(
            "(COALESCE(s.favorite,0)=1 OR COALESCE(s.play_count,0)>=3) AND COALESCE(s.last_played,0) < ?1",
            "COALESCE(s.favorite,0) DESC, s.play_count DESC",
            ROW,
            &[&month_ago],
        )?;
        let cands = self.candidates()?;
        let day = local_day(now, off);
        let mixes = mix_list(&cands, now, day);
        let stats = self.listen_stats(now, off)?;
        Ok(Home { total_tracks: total_tracks as u32, recent, added, top, rediscover, mixes, stats })
    }

    /// The songs of a mix from [`Library::home`], in play order. Empty if the mix is gone.
    pub fn mix_ids(&self, id: &str, now: i64, tz_offset_min: i32) -> Result<Vec<i64>> {
        let cands = self.candidates()?;
        let day = local_day(now, tz_offset_min as i64 * 60_000);
        Ok(build_mix(&cands, id, now, day).into_iter().map(|c| c.id).collect())
    }

    /// Songs to go on with when the queue has run out ("Autoplay"): like `seed_track` (its
    /// artist first, then songs of the same genre), never one in `exclude` (the queue) or one
    /// heard in the last three hours, topped up from the daily mix. Different every time.
    pub fn autoplay_ids(&self, seed_track: Option<i64>, exclude: &[i64], now: i64, n: usize) -> Result<Vec<i64>> {
        let cands = self.candidates()?;
        let skip: HashSet<i64> = exclude.iter().copied().collect();
        // Leave out what may not come back first, so the mix starts with the artist when it can.
        let pool: Vec<Cand> =
            cands.iter().filter(|c| !skip.contains(&c.id) && (c.last == 0 || now - c.last >= 3 * 3_600_000)).cloned().collect();
        let salt = (mix64(now as u64) >> 1) as i64;
        let seed = seed_track.and_then(|id| cands.iter().find(|c| c.id == id));
        let mut out: Vec<&Cand> = Vec::new();
        if let Some(s) = seed {
            if !s.artist.trim().is_empty() {
                out = build_mix(&pool, &format!("artist:{}", s.artist.trim()), now, salt);
            }
            // None of the artist's songs left: the same genre, then.
            let genre = genre_key(&s.genre);
            if out.is_empty() && !genre.is_empty() {
                out = build_mix(&pool, &format!("genre:{genre}"), now, salt);
            }
        }
        if out.len() < n {
            let have: HashSet<i64> = out.iter().map(|c| c.id).collect();
            out.extend(build_mix(&pool, "daily", now, salt ^ 1).into_iter().filter(|c| !have.contains(&c.id)));
        }
        out.truncate(n);
        Ok(out.into_iter().map(|c| c.id).collect())
    }

    fn listen_stats(&self, now: i64, off: i64) -> Result<ListenStats> {
        let today = local_day(now, off);
        let first_day = today - 13;
        let since = first_day * DAY - off;
        let mut by_day: HashMap<i64, (i64, u32)> = HashMap::new();
        {
            let mut st = self.conn.prepare("SELECT at, ms FROM play_log WHERE at >= ?1")?;
            let rows = st.query_map([since], |r| Ok((r.get::<_, i64>(0)?, r.get::<_, i64>(1)?)))?;
            for row in rows {
                let (at, ms) = row?;
                let e = by_day.entry(local_day(at, off)).or_default();
                e.0 += ms;
                e.1 += 1;
            }
        }
        let days: Vec<DayStat> = (today - 6..=today)
            .map(|d| {
                let (ms, plays) = by_day.get(&d).copied().unwrap_or_default();
                DayStat { start: d * DAY - off, ms, plays }
            })
            .collect();
        let prev_week_ms = (today - 13..=today - 7).map(|d| by_day.get(&d).map_or(0, |e| e.0)).sum();
        // Streak: count back from today (or from yesterday if nothing played yet today).
        let mut streak_days = 0;
        let mut first_played: i64 = self.conn.query_row("SELECT COALESCE(MIN(at),0) FROM play_log", [], |r| r.get(0))?;
        if first_played == 0 {
            first_played = now;
        }
        let start = if by_day.contains_key(&today) { today } else { today - 1 };
        let mut d = start;
        loop {
            let played = if d >= first_day {
                by_day.contains_key(&d)
            } else {
                let from = d * DAY - off;
                self.conn.query_row("SELECT EXISTS(SELECT 1 FROM play_log WHERE at >= ?1 AND at < ?2)", params![from, from + DAY], |r| {
                    r.get::<_, bool>(0)
                })?
            };
            if !played || d < local_day(first_played, off) {
                break;
            }
            streak_days += 1;
            d -= 1;
        }
        let mut st = self.conn.prepare(
            "SELECT t.artist, COUNT(*), SUM(p.ms), MIN(t.id) FROM play_log p
             JOIN (SELECT uid, MIN(id) id FROM tracks GROUP BY uid) u ON u.uid=p.uid
             JOIN tracks t ON t.id=u.id
             WHERE p.at >= ?1 AND t.artist <> ''
             GROUP BY t.artist COLLATE NOCASE ORDER BY COUNT(*) DESC, SUM(p.ms) DESC LIMIT 5",
        )?;
        let top_artists = st
            .query_map([now - 30 * DAY], |r| {
                Ok(ArtistStat { artist: r.get(0)?, plays: r.get::<_, i64>(1)? as u32, ms: r.get(2)?, cover_id: r.get(3)? })
            })?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        let total_plays: i64 = self.conn.query_row("SELECT COALESCE(SUM(play_count),0) FROM stats", [], |r| r.get(0))?;
        Ok(ListenStats {
            week_ms: days.iter().map(|d| d.ms).sum(),
            week_plays: days.iter().map(|d| d.plays).sum(),
            prev_week_ms,
            days,
            top_artists,
            streak_days,
            total_plays: total_plays.max(0) as u64,
        })
    }
}

fn covers(list: &[&Cand]) -> Vec<i64> {
    let mut albums = HashSet::new();
    let mut out: Vec<i64> = list.iter().filter(|c| albums.insert(format!("{}\u{1}{}", c.album, c.artist))).map(|c| c.id).take(4).collect();
    // Fewer than four albums: fill up with other songs.
    for c in list {
        if out.len() >= 4 {
            break;
        }
        if !out.contains(&c.id) {
            out.push(c.id);
        }
    }
    out
}

/// Top artists, genres and decades (by plays, then by number of songs).
fn ranked(cands: &[Cand], key: impl Fn(&Cand) -> Option<String>) -> Vec<(String, Vec<&Cand>)> {
    let mut groups: HashMap<String, Vec<&Cand>> = HashMap::new();
    for c in cands {
        if let Some(k) = key(c) {
            groups.entry(k).or_default().push(c);
        }
    }
    let mut v: Vec<_> = groups.into_iter().filter(|(k, g)| !k.is_empty() && g.len() >= MIX_MIN).collect();
    v.sort_by(|a, b| {
        let pa: u64 = a.1.iter().map(|c| c.plays as u64 + c.fav as u64 * 3).sum();
        let pb: u64 = b.1.iter().map(|c| c.plays as u64 + c.fav as u64 * 3).sum();
        pb.cmp(&pa).then(b.1.len().cmp(&a.1.len())).then(a.0.cmp(&b.0))
    });
    v
}

/// The name to show for a group: the spelling most of its songs use.
fn display_name(group: &[&Cand], field: impl Fn(&Cand) -> String) -> String {
    let mut n: HashMap<String, usize> = HashMap::new();
    for c in group {
        *n.entry(field(c)).or_default() += 1;
    }
    n.into_iter().max_by(|a, b| a.1.cmp(&b.1).then(b.0.cmp(&a.0))).map(|e| e.0).unwrap_or_default()
}

fn mix_list(cands: &[Cand], now: i64, day: i64) -> Vec<Mix> {
    let mut out = Vec::new();
    let mut add = |id: String, kind: &str, name: String| {
        let list = build_mix(cands, &id, now, day);
        if list.len() >= 3 {
            out.push(Mix { cover_ids: covers(&list), tracks: list.len() as u32, id, kind: kind.into(), name });
        }
    };
    if cands.len() >= 10 {
        add("daily".into(), "daily", String::new());
    }
    for (_, g) in ranked(cands, |c| Some(c.artist.trim().to_lowercase())).into_iter().take(4) {
        let name = display_name(&g, |c| c.artist.trim().to_string());
        add(format!("artist:{name}"), "artist", name);
    }
    add("favorites".into(), "favorites", String::new());
    for (_, g) in ranked(cands, |c| Some(genre_key(&c.genre))).into_iter().take(4) {
        let name = display_name(&g, |c| c.genre.split([';', ',', '/', '|']).next().unwrap_or("").trim().to_string());
        add(format!("genre:{name}"), "genre", name);
    }
    for (k, _) in ranked(cands, |c| decade(c.year).map(|d| d.to_string())).into_iter().take(3) {
        add(format!("decade:{k}"), "decade", k);
    }
    add("discover".into(), "discover", String::new());
    out
}

fn build_mix<'a>(cands: &'a [Cand], id: &str, now: i64, day: i64) -> Vec<&'a Cand> {
    let seed = mix64(day as u64 ^ mix64(id.len() as u64 + id.bytes().map(|b| b as u64).sum::<u64>()));
    let (kind, name) = id.split_once(':').unwrap_or((id, ""));
    let mut list: Vec<&Cand> = match kind {
        "daily" => {
            // Favourites, much-played and new songs come up more often; just-played ones less.
            let mut scored: Vec<(f64, &Cand)> = cands
                .iter()
                .map(|c| {
                    let mut w = 1.0 + 2.0 * c.fav as u8 as f64 + (c.plays.min(10) as f64) * 0.3;
                    if now - c.added_at < 30 * DAY {
                        w += 1.5;
                    }
                    if c.last > 0 && now - c.last < 2 * DAY {
                        w *= 0.3;
                    }
                    (rand01(seed, c.id).powf(1.0 / w), c)
                })
                .collect();
            scored.sort_by(|a, b| b.0.total_cmp(&a.0));
            return spread(scored.into_iter().take(MIX_SIZE).map(|e| e.1).collect());
        }
        "favorites" => cands.iter().filter(|c| c.fav).collect(),
        "discover" => cands.iter().filter(|c| c.plays == 0).collect(),
        "genre" => {
            let k = genre_key(name);
            cands.iter().filter(|c| !k.is_empty() && genre_key(&c.genre) == k).collect()
        }
        "decade" => {
            let d: Option<u32> = name.parse().ok();
            cands.iter().filter(|c| d.is_some() && decade(c.year) == d).collect()
        }
        "artist" => {
            // The artist's songs, mixed with songs of the same genres by others.
            let a = name.trim().to_lowercase();
            let mut own: Vec<&Cand> = cands.iter().filter(|c| c.artist.trim().to_lowercase() == a).collect();
            if own.is_empty() {
                return Vec::new();
            }
            let genres: HashSet<String> = own.iter().map(|c| genre_key(&c.genre)).filter(|g| !g.is_empty()).collect();
            let mut similar: Vec<&Cand> =
                cands.iter().filter(|c| c.artist.trim().to_lowercase() != a && genres.contains(&genre_key(&c.genre))).collect();
            shuffle(&mut own, seed);
            shuffle(&mut similar, seed ^ 1);
            let mut out = Vec::new();
            let (mut i, mut j) = (0, 0);
            while out.len() < MIX_SIZE && (i < own.len() || j < similar.len()) {
                if i < own.len() {
                    out.push(own[i]);
                    i += 1;
                }
                if j < similar.len() && out.len() < MIX_SIZE {
                    out.push(similar[j]);
                    j += 1;
                }
            }
            return out;
        }
        _ => Vec::new(),
    };
    shuffle(&mut list, seed);
    list.truncate(MIX_SIZE);
    spread(list)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::TagInfo;
    use std::path::Path;

    fn lib_with(songs: &[(&str, &str, &str, Option<u32>)]) -> Library {
        let mut lib = Library::open_in_memory().unwrap();
        let f = lib.add_folder("/m").unwrap();
        let tx = lib.transaction().unwrap();
        for (i, (title, artist, genre, year)) in songs.iter().enumerate() {
            let info = TagInfo {
                title: title.to_string(),
                artist: artist.to_string(),
                album: format!("{artist} album"),
                genre: genre.to_string(),
                year: *year,
                duration_ms: 200_000,
                codec: "mp3".into(),
                ..Default::default()
            };
            Library::upsert_track(&tx, f.id, Path::new(&format!("/m/{i}.mp3")), 1, 1, &format!("uid{i}"), &info).unwrap();
        }
        tx.commit().unwrap();
        lib
    }

    fn songs() -> Vec<(String, String, String, Option<u32>)> {
        let mut v = Vec::new();
        for i in 0..12 {
            v.push((format!("Rock {i}"), if i < 6 { "Aurora".into() } else { "Blue Fields".into() }, "Rock".into(), Some(1995)));
        }
        for i in 0..6 {
            v.push((format!("Jazz {i}"), "Cool Cats".into(), "Jazz; Swing".into(), Some(1962)));
        }
        v
    }

    fn lib() -> Library {
        let s = songs();
        let refs: Vec<(&str, &str, &str, Option<u32>)> = s.iter().map(|(a, b, c, d)| (a.as_str(), b.as_str(), c.as_str(), *d)).collect();
        lib_with(&refs)
    }

    #[test]
    fn mixes_cover_artists_genres_decades_and_stay_fixed_for_a_day() {
        let lib = lib();
        let now = 1_750_000_000_000;
        let h = lib.home(now, 60).unwrap();
        assert_eq!(h.total_tracks, 18);
        let ids: Vec<&str> = h.mixes.iter().map(|m| m.id.as_str()).collect();
        assert!(ids.contains(&"daily"), "{ids:?}");
        assert!(ids.contains(&"genre:Rock") && ids.contains(&"genre:Jazz"), "{ids:?}");
        assert!(ids.contains(&"decade:1990") && ids.contains(&"decade:1960"), "{ids:?}");
        assert!(ids.contains(&"artist:Aurora"), "{ids:?}");
        assert!(ids.contains(&"discover"), "{ids:?}");
        assert!(!ids.contains(&"favorites"), "no favorites yet: {ids:?}");
        // Covers come from the mix's own songs, which play in the same order all day.
        let jazz = lib.mix_ids("genre:Jazz", now, 60).unwrap();
        assert_eq!(jazz.len(), 6);
        assert_eq!(lib.mix_ids("genre:Jazz", now + 3_600_000, 60).unwrap(), jazz);
        let m = h.mixes.iter().find(|m| m.id == "genre:Jazz").unwrap();
        assert_eq!(m.cover_ids[0], jazz[0]);
        // Artist mix: the artist first, then songs of the same genre by others.
        let aurora = lib.mix_ids("artist:Aurora", now, 60).unwrap();
        let tracks = lib.tracks_by_ids(&aurora).unwrap();
        assert_eq!(tracks[0].artist, "Aurora");
        assert!(tracks.iter().any(|t| t.artist == "Blue Fields"));
        assert!(tracks.iter().all(|t| t.artist != "Cool Cats"));
        assert!(lib.mix_ids("artist:Nobody", now, 60).unwrap().is_empty());
    }

    #[test]
    fn daily_mix_spreads_artists() {
        let lib = lib();
        let ids = lib.mix_ids("daily", 1_750_000_000_000, 0).unwrap();
        assert_eq!(ids.len(), 18);
        let t = lib.tracks_by_ids(&ids).unwrap();
        let by_id: HashMap<i64, &Track> = t.iter().map(|t| (t.id, t)).collect();
        let repeats = ids.windows(2).filter(|w| by_id[&w[0]].artist == by_id[&w[1]].artist).count();
        // 6+6+6 songs over three artists: no artist twice in a row.
        assert_eq!(repeats, 0, "{ids:?}");
    }

    #[test]
    fn autoplay_goes_on_with_similar_new_songs() {
        let lib = lib();
        let now = crate::now_ms();
        let all = lib.mix_ids("discover", now, 0).unwrap();
        let tracks = lib.tracks_by_ids(&all).unwrap();
        let aurora: Vec<i64> = tracks.iter().filter(|t| t.artist == "Aurora").map(|t| t.id).collect();
        // The queue was two Aurora songs; one of the others was just heard elsewhere.
        let queue = vec![aurora[0], aurora[1]];
        let heard = tracks.iter().find(|t| t.artist == "Aurora" && !queue.contains(&t.id)).unwrap();
        lib.record_play(&heard.uid).unwrap();
        let next = lib.autoplay_ids(Some(aurora[1]), &queue, now, 10).unwrap();
        assert_eq!(next.len(), 10);
        assert!(next.iter().all(|id| !queue.contains(id) && *id != heard.id), "{next:?}");
        let got = lib.tracks_by_ids(&next).unwrap();
        let by_id: HashMap<i64, &Track> = got.iter().map(|t| (t.id, t)).collect();
        // Same artist first, mixed with the same genre (Rock), before anything else.
        assert_eq!(by_id[&next[0]].artist, "Aurora");
        assert!(next[..6].iter().all(|id| by_id[id].genre == "Rock"), "{next:?}");
        // Random each time, and fills up from the rest of the library.
        let all_but_queue = lib.autoplay_ids(Some(aurora[1]), &queue, now + 1, 100).unwrap();
        assert_eq!(all_but_queue.len(), 18 - 2 - 1);
        assert!(lib.autoplay_ids(None, &[], now, 5).unwrap().len() == 5);
        // All the artist's songs already queued: the same genre goes on.
        let all_aurora: Vec<i64> = tracks.iter().filter(|t| t.artist == "Aurora").map(|t| t.id).collect();
        let next = lib.autoplay_ids(Some(aurora[0]), &all_aurora, now, 6).unwrap();
        assert!(lib.tracks_by_ids(&next).unwrap().iter().all(|t| t.artist == "Blue Fields"), "{next:?}");
        let everything: Vec<i64> = tracks.iter().map(|t| t.id).collect();
        assert!(lib.autoplay_ids(Some(aurora[0]), &everything, now, 5).unwrap().is_empty());
    }

    #[test]
    fn plays_fill_recent_top_and_stats() {
        let lib = lib();
        let all = lib.mix_ids("discover", 1_750_000_000_000, 0).unwrap();
        let tracks = lib.tracks_by_ids(&all).unwrap();
        let first = &tracks[0];
        let second = &tracks[1];
        lib.record_play(&first.uid).unwrap();
        lib.record_play(&first.uid).unwrap();
        lib.record_play(&second.uid).unwrap();
        lib.set_favorite(&second.uid, true).unwrap();
        let now = crate::now_ms();
        let h = lib.home(now, 0).unwrap();
        assert_eq!(h.recent.len(), 2);
        assert_eq!(h.top[0].uid, first.uid);
        assert_eq!(h.stats.week_plays, 3);
        assert_eq!(h.stats.week_ms, 600_000);
        assert_eq!(h.stats.days.len(), 7);
        assert_eq!(h.stats.days[6].plays, 3);
        assert_eq!(h.stats.streak_days, 1);
        assert_eq!(h.stats.total_plays, 3);
        assert_eq!(h.stats.top_artists[0].plays, 2);
        assert!(h.mixes.iter().any(|m| m.id == "favorites" && m.tracks == 1) || !h.mixes.iter().any(|m| m.id == "favorites"));
        assert_eq!(lib.mix_ids("favorites", now, 0).unwrap(), vec![second.id]);
        // Played songs are no longer in "discover".
        assert_eq!(lib.mix_ids("discover", now, 0).unwrap().len(), 16);
    }

    #[test]
    fn empty_library_has_an_empty_start_tab() {
        let lib = Library::open_in_memory().unwrap();
        let h = lib.home(1_750_000_000_000, 0).unwrap();
        assert_eq!(h.total_tracks, 0);
        assert!(h.mixes.is_empty() && h.recent.is_empty() && h.added.is_empty());
        assert_eq!(h.stats.streak_days, 0);
    }

    #[test]
    fn genre_and_day_helpers() {
        assert_eq!(genre_key(" Jazz; Swing"), "jazz");
        assert_eq!(genre_key("Rock/Pop"), "rock");
        assert_eq!(decade(Some(1999)), Some(1990));
        assert_eq!(decade(Some(0)), None);
        // 23:30 UTC is already the next day at UTC+1.
        let t = 86_400_000 * 100 + 23 * 3_600_000 + 1_800_000;
        assert_eq!(local_day(t, 0), 100);
        assert_eq!(local_day(t, 3_600_000), 101);
    }
}
