//! Online lookups: LRCLIB (lyrics) and AcoustID (song recognition, MusicBrainz data).
//!
//! Only song metadata or an audio fingerprint is sent, never audio or personal data.
//! Every call is made on an explicit user action or when lyrics are shown with
//! "search lyrics online" switched on.

use std::time::Duration;

use serde::{Deserialize, Serialize};
use ureq::Agent;

use crate::lyrics::{self, Parsed};
use crate::{Error, Result};

/// Identifies the app to the services, as their terms ask. No user data.
pub const USER_AGENT: &str = concat!("MusicCore/", env!("CARGO_PKG_VERSION"), " (https://github.com/lrhzhs/System)");

fn agent(timeout_s: u64) -> Agent {
    Agent::config_builder()
        .timeout_global(Some(Duration::from_secs(timeout_s)))
        .http_status_as_error(false)
        .user_agent(USER_AGENT)
        .build()
        .into()
}

fn net_err(e: impl std::fmt::Display) -> Error {
    Error::Net(e.to_string())
}

// ------------------------------------------------------------------ LRCLIB

#[derive(Debug, Clone, Default)]
pub struct SongQuery {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LrclibRecord {
    #[serde(default)]
    track_name: Option<String>,
    #[serde(default)]
    artist_name: Option<String>,
    #[serde(default)]
    duration: Option<f64>,
    #[serde(default)]
    instrumental: bool,
    #[serde(default)]
    plain_lyrics: Option<String>,
    #[serde(default)]
    synced_lyrics: Option<String>,
}

/// What LRCLIB knows about a song.
#[derive(Debug, Clone, PartialEq)]
pub enum LrclibResult {
    Found { lyrics: Parsed, text: String },
    Instrumental,
    NotFound,
}

pub struct Lrclib {
    base: String,
    agent: Agent,
}

impl Default for Lrclib {
    fn default() -> Self {
        Self::new("https://lrclib.net")
    }
}

impl Lrclib {
    pub fn new(base: &str) -> Self {
        Self { base: base.trim_end_matches('/').to_string(), agent: agent(12) }
    }

    /// Exact lookup by title + artist (+ album, duration), then a search as fallback.
    pub fn find(&self, q: &SongQuery) -> Result<LrclibResult> {
        let title = q.title.trim();
        if title.is_empty() {
            return Ok(LrclibResult::NotFound);
        }
        if !q.artist.trim().is_empty() && q.duration_ms > 0 {
            let mut req = self
                .agent
                .get(format!("{}/api/get", self.base))
                .query("track_name", title)
                .query("artist_name", q.artist.trim())
                .query("duration", (q.duration_ms as f64 / 1000.0).round().to_string());
            if !q.album.trim().is_empty() {
                req = req.query("album_name", q.album.trim());
            }
            let mut resp = req.call().map_err(net_err)?;
            match resp.status().as_u16() {
                200 => {
                    let rec: LrclibRecord = resp.body_mut().read_json().map_err(net_err)?;
                    if let Some(r) = Self::to_result(rec) {
                        return Ok(r);
                    }
                }
                404 => {}
                s => return Err(Error::Net(format!("LRCLIB answered {s}"))),
            }
        }
        // Fallback: search, then keep a result whose length matches.
        let mut req = self.agent.get(format!("{}/api/search", self.base)).query("track_name", title);
        if !q.artist.trim().is_empty() {
            req = req.query("artist_name", q.artist.trim());
        }
        let mut resp = req.call().map_err(net_err)?;
        if resp.status().as_u16() != 200 {
            return Err(Error::Net(format!("LRCLIB answered {}", resp.status().as_u16())));
        }
        let list: Vec<LrclibRecord> = resp.body_mut().read_json().map_err(net_err)?;
        Ok(Self::pick(list, q).and_then(Self::to_result).unwrap_or(LrclibResult::NotFound))
    }

    fn pick(list: Vec<LrclibRecord>, q: &SongQuery) -> Option<LrclibRecord> {
        let want = q.duration_ms as f64 / 1000.0;
        let title = q.title.trim().to_lowercase();
        let artist = q.artist.trim().to_lowercase();
        list.into_iter()
            .filter(|r| {
                // Without a known length, at least title and artist must match exactly.
                match (q.duration_ms > 0, r.duration) {
                    (true, Some(d)) => (d - want).abs() <= 3.0,
                    (true, None) => false,
                    (false, _) => {
                        r.track_name.as_deref().is_some_and(|t| t.trim().to_lowercase() == title)
                            && (artist.is_empty() || r.artist_name.as_deref().is_some_and(|a| a.trim().to_lowercase() == artist))
                    }
                }
            })
            .max_by_key(|r| (r.synced_lyrics.as_ref().is_some_and(|s| !s.trim().is_empty()), r.plain_lyrics.is_some()))
    }

    fn to_result(r: LrclibRecord) -> Option<LrclibResult> {
        if r.instrumental {
            return Some(LrclibResult::Instrumental);
        }
        for text in [r.synced_lyrics, r.plain_lyrics].into_iter().flatten() {
            let p = lyrics::parse(&text);
            if !p.is_empty() {
                return Some(LrclibResult::Found { lyrics: p, text });
            }
        }
        None
    }
}

// ---------------------------------------------------------------- AcoustID

/// One possible identity of a song.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Candidate {
    /// MusicBrainz recording id.
    pub recording_id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    /// AcoustID match score, 0…1.
    pub score: f64,
}

#[derive(Deserialize)]
struct AcResp {
    status: String,
    #[serde(default)]
    error: Option<AcError>,
    #[serde(default)]
    results: Vec<AcResult>,
}
#[derive(Deserialize)]
struct AcError {
    message: String,
}
#[derive(Deserialize)]
struct AcResult {
    score: f64,
    #[serde(default)]
    recordings: Vec<AcRecording>,
}
#[derive(Deserialize)]
struct AcRecording {
    id: String,
    #[serde(default)]
    title: Option<String>,
    #[serde(default)]
    artists: Vec<AcName>,
    #[serde(default)]
    releasegroups: Vec<AcReleaseGroup>,
}
#[derive(Deserialize)]
struct AcName {
    name: String,
    #[serde(default)]
    joinphrase: Option<String>,
}
#[derive(Deserialize)]
struct AcReleaseGroup {
    #[serde(default)]
    title: Option<String>,
    #[serde(default, rename = "type")]
    kind: Option<String>,
}

pub struct AcoustId {
    base: String,
    key: String,
    agent: Agent,
}

impl AcoustId {
    pub fn new(key: &str) -> Self {
        Self::with_base("https://api.acoustid.org", key)
    }

    pub fn with_base(base: &str, key: &str) -> Self {
        Self { base: base.trim_end_matches('/').to_string(), key: key.trim().to_string(), agent: agent(20) }
    }

    /// Looks a fingerprint up; returns up to 5 candidates, best first.
    pub fn lookup(&self, fingerprint: &str, duration_s: u32) -> Result<Vec<Candidate>> {
        if self.key.is_empty() {
            return Err(Error::Other("no AcoustID key".into()));
        }
        let duration = duration_s.to_string();
        let mut resp = self
            .agent
            .post(format!("{}/v2/lookup", self.base))
            .send_form([
                ("client", self.key.as_str()),
                ("format", "json"),
                ("meta", "recordings releasegroups compress"),
                ("duration", duration.as_str()),
                ("fingerprint", fingerprint),
            ])
            .map_err(net_err)?;
        let r: AcResp = resp.body_mut().read_json().map_err(net_err)?;
        if r.status != "ok" {
            return Err(Error::Net(r.error.map(|e| format!("AcoustID: {}", e.message)).unwrap_or_else(|| "AcoustID error".into())));
        }
        Ok(Self::candidates(r.results))
    }

    fn candidates(results: Vec<AcResult>) -> Vec<Candidate> {
        let mut out: Vec<Candidate> = Vec::new();
        for res in results {
            for rec in res.recordings {
                let Some(title) = rec.title.filter(|t| !t.is_empty()) else { continue };
                let artist = rec.artists.iter().map(|a| format!("{}{}", a.name, a.joinphrase.as_deref().unwrap_or(""))).collect::<String>();
                // Prefer the album a song was released on over singles and compilations.
                let album = rec
                    .releasegroups
                    .iter()
                    .find(|g| g.kind.as_deref() == Some("Album"))
                    .or(rec.releasegroups.first())
                    .and_then(|g| g.title.clone())
                    .unwrap_or_default();
                if let Some(c) = out.iter_mut().find(|c| c.title.eq_ignore_ascii_case(&title) && c.artist.eq_ignore_ascii_case(&artist)) {
                    if c.album.is_empty() {
                        c.album = album;
                    }
                    continue;
                }
                out.push(Candidate { recording_id: rec.id, title, artist, album, score: res.score });
            }
        }
        out.sort_by(|a, b| b.score.total_cmp(&a.score));
        out.truncate(5);
        out
    }
}

/// Tiny HTTP server for tests: answers each request with the next canned response.
#[cfg(test)]
pub(crate) mod mock {
    use std::io::{BufRead, BufReader, Read, Write};
    use std::net::TcpListener;
    use std::sync::{Arc, Mutex};

    pub struct Server {
        pub base: String,
        pub requests: Arc<Mutex<Vec<String>>>,
    }

    pub fn serve(responses: Vec<(u16, String)>) -> Server {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", l.local_addr().unwrap());
        let requests = Arc::new(Mutex::new(Vec::new()));
        let log = requests.clone();
        std::thread::spawn(move || {
            for (status, body) in responses {
                let Ok((mut s, _)) = l.accept() else { return };
                let mut r = BufReader::new(s.try_clone().unwrap());
                let mut head = String::new();
                let mut len = 0usize;
                loop {
                    let mut line = String::new();
                    if r.read_line(&mut line).unwrap_or(0) == 0 || line == "\r\n" {
                        break;
                    }
                    if let Some(v) = line.to_ascii_lowercase().strip_prefix("content-length:") {
                        len = v.trim().parse().unwrap_or(0);
                    }
                    head.push_str(&line);
                }
                let mut b = vec![0; len];
                let _ = r.read_exact(&mut b);
                head.push_str(&String::from_utf8_lossy(&b));
                log.lock().unwrap().push(head);
                let _ = write!(
                    s,
                    "HTTP/1.1 {status} X\r\ncontent-type: application/json\r\ncontent-length: {}\r\nconnection: close\r\n\r\n{body}",
                    body.len()
                );
            }
        });
        Server { base, requests }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn q() -> SongQuery {
        SongQuery { title: "Blue Hour".into(), artist: "Aurora Fields".into(), album: "Night Lines".into(), duration_ms: 190_400 }
    }

    #[test]
    fn lrclib_exact_hit_prefers_synced() {
        let body = r#"{"trackName":"Blue Hour","artistName":"Aurora Fields","duration":190,"instrumental":false,
            "plainLyrics":"one\ntwo","syncedLyrics":"[00:01.00]one\n[00:02.00]two"}"#;
        let s = mock::serve(vec![(200, body.into())]);
        let r = Lrclib::new(&s.base).find(&q()).unwrap();
        let LrclibResult::Found { lyrics, .. } = r else { panic!("{r:?}") };
        assert!(lyrics.synced);
        let req = s.requests.lock().unwrap()[0].clone();
        assert!(req.starts_with("GET /api/get?"), "{req}");
        assert!(req.contains("track_name=Blue+Hour") || req.contains("track_name=Blue%20Hour"), "{req}");
        assert!(req.contains("duration=190"), "{req}");
        assert!(req.to_lowercase().contains("user-agent: musiccore/"), "{req}");
    }

    #[test]
    fn lrclib_falls_back_to_search_and_checks_length() {
        let search = r#"[{"trackName":"Blue Hour","artistName":"X","duration":100,"plainLyrics":"wrong song"},
                         {"trackName":"Blue Hour","artistName":"Aurora Fields","duration":191.5,"plainLyrics":"right song"}]"#;
        let s = mock::serve(vec![(404, r#"{"code":404}"#.into()), (200, search.into())]);
        let r = Lrclib::new(&s.base).find(&q()).unwrap();
        let LrclibResult::Found { lyrics, .. } = r else { panic!("{r:?}") };
        assert_eq!(lyrics.lines[0].text, "right song");
        assert!(s.requests.lock().unwrap()[1].starts_with("GET /api/search?"));
    }

    #[test]
    fn lrclib_instrumental_and_not_found() {
        let s = mock::serve(vec![(200, r#"{"instrumental":true}"#.into())]);
        assert_eq!(Lrclib::new(&s.base).find(&q()).unwrap(), LrclibResult::Instrumental);
        let s = mock::serve(vec![(404, "{}".into()), (200, "[]".into())]);
        assert_eq!(Lrclib::new(&s.base).find(&q()).unwrap(), LrclibResult::NotFound);
        // No title: nothing is sent at all.
        assert_eq!(Lrclib::new("http://127.0.0.1:9").find(&SongQuery::default()).unwrap(), LrclibResult::NotFound);
    }

    #[test]
    fn lrclib_server_error_is_reported() {
        let s = mock::serve(vec![(500, "{}".into())]);
        assert!(matches!(Lrclib::new(&s.base).find(&q()), Err(Error::Net(_))));
    }

    #[test]
    fn acoustid_lookup_builds_candidates() {
        let body = r#"{"status":"ok","results":[
            {"id":"a","score":0.95,"recordings":[
                {"id":"rec1","title":"Blue Hour","artists":[{"name":"Aurora Fields","joinphrase":" feat. "},{"name":"Guest"}],
                 "releasegroups":[{"title":"Blue Hour (Single)","type":"Single"},{"title":"Night Lines","type":"Album"}]},
                {"id":"rec1b","title":"blue hour","artists":[{"name":"Aurora Fields feat. Guest"}]},
                {"id":"rec2"}]},
            {"id":"b","score":0.40,"recordings":[{"id":"rec3","title":"Other","artists":[{"name":"Y"}]}]}]}"#;
        let s = mock::serve(vec![(200, body.into())]);
        let c = AcoustId::with_base(&s.base, "KEY").lookup("AQAAfp", 191).unwrap();
        assert_eq!(c.len(), 2);
        assert_eq!(c[0].recording_id, "rec1");
        assert_eq!(c[0].artist, "Aurora Fields feat. Guest");
        assert_eq!(c[0].album, "Night Lines");
        assert_eq!(c[1].title, "Other");
        let req = s.requests.lock().unwrap()[0].clone();
        assert!(req.starts_with("POST /v2/lookup"), "{req}");
        assert!(req.contains("client=KEY") && req.contains("fingerprint=AQAAfp") && req.contains("duration=191"), "{req}");
    }

    #[test]
    fn acoustid_errors() {
        let s = mock::serve(vec![(400, r#"{"status":"error","error":{"code":4,"message":"invalid API key"}}"#.into())]);
        let e = AcoustId::with_base(&s.base, "bad").lookup("x", 1).unwrap_err();
        assert!(e.to_string().contains("invalid API key"), "{e}");
        assert!(AcoustId::new("").lookup("x", 1).is_err());
    }
}
