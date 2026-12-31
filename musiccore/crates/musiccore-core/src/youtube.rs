//! YouTube: Google OAuth token calls and the YouTube Data API v3, read-only.
//!
//! Only `youtube.readonly` is requested. Nothing here plays or downloads video or audio:
//! playback happens in the official embedded player in the UI. The sign-in window and
//! secure token storage are platform code and live in the plugin.
//!
//! Every function takes the endpoints from [`Endpoints`], so tests run against a local server.

use std::time::Duration;

use serde::{Deserialize, Serialize};
use serde_json::Value;
use ureq::Agent;

use crate::net::USER_AGENT;
use crate::{Error, Result};

pub const SCOPE: &str = "https://www.googleapis.com/auth/youtube.readonly";

/// YouTube API data (titles, IDs, thumbnails…) may be kept 30 days, then must be refreshed
/// or deleted (YouTube API Services Developer Policies III.E.4).
pub const MAX_AGE_MS: i64 = 30 * 24 * 3600 * 1000;
/// Refreshed well before the limit, so a few days offline do not lose anything.
pub const REFRESH_AFTER_MS: i64 = 20 * 24 * 3600 * 1000;

/// Prefix of the uid of a YouTube video (`yt:<videoId>`); local songs use content hashes.
pub const UID_PREFIX: &str = "yt:";

pub fn uid_of(video_id: &str) -> String {
    format!("{UID_PREFIX}{video_id}")
}

pub fn video_of_uid(uid: &str) -> Option<&str> {
    uid.strip_prefix(UID_PREFIX)
}

/// A YouTube video ID is 11 characters of [A-Za-z0-9_-].
pub fn is_video_id(s: &str) -> bool {
    s.len() == 11 && s.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

#[derive(Debug, Clone)]
pub struct Endpoints {
    pub auth: String,
    pub token: String,
    pub revoke: String,
    pub api: String,
}

impl Default for Endpoints {
    fn default() -> Self {
        Self {
            auth: "https://accounts.google.com/o/oauth2/v2/auth".into(),
            token: "https://oauth2.googleapis.com/token".into(),
            revoke: "https://oauth2.googleapis.com/revoke".into(),
            api: "https://www.googleapis.com/youtube/v3".into(),
        }
    }
}

impl Endpoints {
    /// All four under one base URL (tests).
    pub fn local(base: &str) -> Self {
        let b = base.trim_end_matches('/');
        Self { auth: format!("{b}/auth"), token: format!("{b}/token"), revoke: format!("{b}/revoke"), api: format!("{b}/youtube/v3") }
    }
}

fn agent() -> Agent {
    Agent::config_builder().timeout_global(Some(Duration::from_secs(20))).http_status_as_error(false).user_agent(USER_AGENT).build().into()
}

fn net_err(e: impl std::fmt::Display) -> Error {
    Error::Net(e.to_string())
}

fn enc(s: &str) -> String {
    let mut o = String::with_capacity(s.len() * 3);
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            o.push(b as char);
        } else {
            o.push_str(&format!("%{b:02X}"));
        }
    }
    o
}

// ------------------------------------------------------------------ OAuth

/// PKCE pair (RFC 7636, S256).
#[derive(Debug, Clone)]
pub struct Pkce {
    pub verifier: String,
    pub challenge: String,
}

/// URL-safe random string from `n` random bytes.
pub fn random_token(n: usize) -> Result<String> {
    let mut b = vec![0u8; n];
    getrandom::fill(&mut b).map_err(|e| Error::Other(format!("random: {e}")))?;
    Ok(crate::fingerprint::encode(&b))
}

impl Pkce {
    pub fn new() -> Result<Self> {
        let verifier = random_token(48)?;
        Ok(Self::from_verifier(verifier))
    }

    pub fn from_verifier(verifier: String) -> Self {
        use sha2::{Digest, Sha256};
        let challenge = crate::fingerprint::encode(&Sha256::digest(verifier.as_bytes()));
        Self { verifier, challenge }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Tokens {
    pub access_token: String,
    /// Milliseconds since the epoch.
    pub expires_at: i64,
    pub refresh_token: Option<String>,
    pub scope: String,
}

/// Google OAuth for an installed (desktop) app: authorization code + PKCE, loopback redirect.
pub struct OAuth {
    ep: Endpoints,
    client_id: String,
    client_secret: Option<String>,
    agent: Agent,
}

impl OAuth {
    /// `client_secret`: Google gives desktop clients one, but it is not secret (RFC 8252);
    /// it is still read from the environment, never from the repository.
    pub fn new(ep: Endpoints, client_id: &str, client_secret: Option<&str>) -> Self {
        Self { ep, client_id: client_id.into(), client_secret: client_secret.filter(|s| !s.is_empty()).map(str::to_string), agent: agent() }
    }

    pub fn auth_url(&self, redirect_uri: &str, pkce: &Pkce, state: &str) -> String {
        format!(
            "{}?client_id={}&redirect_uri={}&response_type=code&scope={}&code_challenge={}&code_challenge_method=S256&state={}&access_type=offline&prompt=consent",
            self.ep.auth,
            enc(&self.client_id),
            enc(redirect_uri),
            enc(SCOPE),
            pkce.challenge,
            enc(state)
        )
    }

    fn token_call(&self, form: Vec<(&str, &str)>) -> Result<Tokens> {
        let mut form = form;
        form.push(("client_id", &self.client_id));
        if let Some(s) = &self.client_secret {
            form.push(("client_secret", s));
        }
        let mut resp = self.agent.post(&self.ep.token).send_form(form).map_err(net_err)?;
        let status = resp.status().as_u16();
        let v: Value = resp.body_mut().read_json().unwrap_or(Value::Null);
        if status != 200 {
            let code = v["error"].as_str().unwrap_or("");
            // Revoked, expired (7 days while the Google app is in "Testing") or wrong client.
            if code == "invalid_grant" || code == "unauthorized_client" || code == "invalid_client" {
                return Err(Error::Auth(code.into()));
            }
            return Err(Error::Net(format!("Google sign-in: HTTP {status} {code}")));
        }
        let access_token = v["access_token"].as_str().ok_or_else(|| Error::Net("no access token".into()))?.to_string();
        let expires_in = v["expires_in"].as_i64().unwrap_or(3600);
        Ok(Tokens {
            access_token,
            // A minute early, so a call never starts with a token about to expire.
            expires_at: crate::now_ms() + (expires_in - 60).max(0) * 1000,
            refresh_token: v["refresh_token"].as_str().map(str::to_string),
            scope: v["scope"].as_str().unwrap_or("").to_string(),
        })
    }

    pub fn exchange_code(&self, code: &str, verifier: &str, redirect_uri: &str) -> Result<Tokens> {
        let t = self.token_call(vec![
            ("grant_type", "authorization_code"),
            ("code", code),
            ("code_verifier", verifier),
            ("redirect_uri", redirect_uri),
        ])?;
        if !t.scope.split(' ').any(|s| s == SCOPE) {
            return Err(Error::Auth("scopeDenied".into()));
        }
        Ok(t)
    }

    pub fn refresh(&self, refresh_token: &str) -> Result<Tokens> {
        let mut t = self.token_call(vec![("grant_type", "refresh_token"), ("refresh_token", refresh_token)])?;
        t.refresh_token.get_or_insert_with(|| refresh_token.to_string());
        Ok(t)
    }

    /// Revokes the grant at Google (refresh or access token; either ends it).
    pub fn revoke(&self, token: &str) -> Result<()> {
        revoke(&self.agent, &self.ep.revoke, token)
    }
}

pub fn revoke_token(ep: &Endpoints, token: &str) -> Result<()> {
    revoke(&agent(), &ep.revoke, token)
}

fn revoke(agent: &Agent, url: &str, token: &str) -> Result<()> {
    let resp = agent.post(url).send_form([("token", token)]).map_err(net_err)?;
    match resp.status().as_u16() {
        // 400 = already invalid: nothing left to revoke.
        200 | 400 => Ok(()),
        s => Err(Error::Net(format!("revoke: HTTP {s}"))),
    }
}

/// Reads `code` and `state` from the loopback redirect's request line
/// (`GET /?code=…&state=… HTTP/1.1`). Returns the error Google sent, if any.
pub fn parse_redirect(request_line: &str) -> std::result::Result<(String, String), String> {
    let target = request_line.split_whitespace().nth(1).unwrap_or("");
    let query = target.split_once('?').map(|(_, q)| q).unwrap_or("");
    let mut code = None;
    let mut state = None;
    let mut error = None;
    for pair in query.split('&') {
        let (k, v) = pair.split_once('=').unwrap_or((pair, ""));
        let v = decode(v);
        match k {
            "code" => code = Some(v),
            "state" => state = Some(v),
            "error" => error = Some(v),
            _ => {}
        }
    }
    if let Some(e) = error {
        return Err(e);
    }
    match (code, state) {
        (Some(c), Some(s)) => Ok((c, s)),
        _ => Err("no_code".into()),
    }
}

fn decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'+' => out.push(b' '),
            b'%' if i + 2 < b.len() => match u8::from_str_radix(std::str::from_utf8(&b[i + 1..i + 3]).unwrap_or("zz"), 16) {
                Ok(v) => {
                    out.push(v);
                    i += 2;
                }
                Err(_) => out.push(b'%'),
            },
            c => out.push(c),
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

// --------------------------------------------------------------- Data API

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Channel {
    pub title: String,
    /// The "Liked videos" playlist, if the account has one.
    pub likes: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtPlaylist {
    pub id: String,
    pub title: String,
    pub item_count: u32,
    pub thumb: String,
}

/// One playable entry of a playlist.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtItem {
    pub video_id: String,
    pub title: String,
    pub channel: String,
    pub thumb: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtVideo {
    pub video_id: String,
    pub title: String,
    pub channel: String,
    pub duration_ms: u64,
    pub thumb: String,
    /// The owner allows playback in other sites' players.
    pub embeddable: bool,
}

/// Items of a playlist plus how many were left out (private or deleted videos).
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Items {
    pub items: Vec<YtItem>,
    pub hidden: u32,
}

pub struct YouTube {
    base: String,
    agent: Agent,
}

/// Safety net against endless paging (5 000 videos per playlist, 1 000 playlists).
const MAX_PAGES: usize = 100;

fn thumb(snippet: &Value) -> String {
    let t = &snippet["thumbnails"];
    ["medium", "default", "high"].iter().find_map(|k| t[*k]["url"].as_str()).unwrap_or("").to_string()
}

fn text(v: &Value) -> String {
    v.as_str().unwrap_or("").trim().to_string()
}

impl YouTube {
    pub fn new(ep: &Endpoints) -> Self {
        Self { base: ep.api.trim_end_matches('/').to_string(), agent: agent() }
    }

    fn get(&self, token: &str, path: &str) -> Result<Value> {
        let mut resp =
            self.agent.get(&format!("{}/{path}", self.base)).header("Authorization", &format!("Bearer {token}")).call().map_err(net_err)?;
        let status = resp.status().as_u16();
        let v: Value = resp.body_mut().read_json().unwrap_or(Value::Null);
        match status {
            200 => Ok(v),
            401 => Err(Error::Auth("unauthorized".into())),
            _ => {
                let reason = v["error"]["errors"][0]["reason"].as_str().unwrap_or("");
                Err(match reason {
                    "quotaExceeded" | "rateLimitExceeded" => Error::Net("youtubeQuota".into()),
                    "playlistNotFound" | "videoNotFound" => Error::Other("notFound".into()),
                    _ => Error::Net(format!("YouTube: HTTP {status} {reason}")),
                })
            }
        }
    }

    fn pages(&self, token: &str, path: &str, mut each: impl FnMut(&Value)) -> Result<()> {
        let mut page: Option<String> = None;
        for _ in 0..MAX_PAGES {
            let p = match &page {
                Some(t) => format!("{path}&pageToken={}", enc(t)),
                None => path.to_string(),
            };
            let v = self.get(token, &p)?;
            for it in v["items"].as_array().into_iter().flatten() {
                each(it);
            }
            match v["nextPageToken"].as_str() {
                Some(t) if !t.is_empty() => page = Some(t.to_string()),
                _ => break,
            }
        }
        Ok(())
    }

    pub fn channel(&self, token: &str) -> Result<Channel> {
        let v = self.get(token, "channels?part=snippet,contentDetails&mine=true")?;
        let c = &v["items"][0];
        Ok(Channel {
            title: text(&c["snippet"]["title"]),
            likes: c["contentDetails"]["relatedPlaylists"]["likes"].as_str().filter(|s| !s.is_empty()).map(str::to_string),
        })
    }

    pub fn playlists(&self, token: &str) -> Result<Vec<YtPlaylist>> {
        let mut out = Vec::new();
        self.pages(token, "playlists?part=snippet,contentDetails&mine=true&maxResults=50", |it| {
            if let Some(id) = it["id"].as_str() {
                out.push(YtPlaylist {
                    id: id.into(),
                    title: text(&it["snippet"]["title"]),
                    item_count: it["contentDetails"]["itemCount"].as_u64().unwrap_or(0) as u32,
                    thumb: thumb(&it["snippet"]),
                });
            }
        })?;
        Ok(out)
    }

    pub fn playlist_items(&self, token: &str, playlist_id: &str) -> Result<Items> {
        let mut out = Items::default();
        let path = format!("playlistItems?part=snippet,contentDetails,status&maxResults=50&playlistId={}", enc(playlist_id));
        self.pages(token, &path, |it| {
            let s = &it["snippet"];
            let id = it["contentDetails"]["videoId"].as_str().or_else(|| s["resourceId"]["videoId"].as_str()).unwrap_or("");
            let privacy = it["status"]["privacyStatus"].as_str().unwrap_or("public");
            // Deleted and private videos stay in playlists as placeholders without an owner.
            let gone = privacy == "private" || privacy == "privacyStatusUnspecified" || s["videoOwnerChannelTitle"].is_null();
            if !is_video_id(id) || gone {
                out.hidden += 1;
                return;
            }
            out.items.push(YtItem {
                video_id: id.into(),
                title: text(&s["title"]),
                channel: text(&s["videoOwnerChannelTitle"]),
                thumb: thumb(s),
            });
        })?;
        Ok(out)
    }

    /// Videos for a search, best match first. Only videos other sites may embed are kept
    /// (MusicCore plays them in YouTube's embedded player).
    pub fn search(&self, token: &str, query: &str, max: u32) -> Result<Vec<YtVideo>> {
        let path = format!("search?part=snippet&type=video&videoEmbeddable=true&maxResults={}&q={}", max.clamp(1, 50), enc(query));
        let v = self.get(token, &path)?;
        let ids: Vec<String> = v["items"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|it| it["id"]["videoId"].as_str())
            .filter(|id| is_video_id(id))
            .map(str::to_string)
            .collect();
        let mut found = self.videos(token, &ids)?;
        found.retain(|d| d.embeddable);
        found.sort_by_key(|d| ids.iter().position(|i| *i == d.video_id).unwrap_or(usize::MAX));
        Ok(found)
    }

    /// Details (length, embeddable) for up to any number of videos, 50 per request.
    /// Videos that no longer exist are simply missing from the result.
    pub fn videos(&self, token: &str, ids: &[String]) -> Result<Vec<YtVideo>> {
        let mut out = Vec::with_capacity(ids.len());
        for chunk in ids.chunks(50) {
            let list = chunk.iter().filter(|i| is_video_id(i)).cloned().collect::<Vec<_>>().join(",");
            if list.is_empty() {
                continue;
            }
            let v = self.get(token, &format!("videos?part=snippet,contentDetails,status&maxResults=50&id={list}"))?;
            for it in v["items"].as_array().into_iter().flatten() {
                let Some(id) = it["id"].as_str() else { continue };
                out.push(YtVideo {
                    video_id: id.into(),
                    title: text(&it["snippet"]["title"]),
                    channel: text(&it["snippet"]["channelTitle"]),
                    duration_ms: parse_duration(it["contentDetails"]["duration"].as_str().unwrap_or("")),
                    thumb: thumb(&it["snippet"]),
                    embeddable: it["status"]["embeddable"].as_bool().unwrap_or(true),
                });
            }
        }
        Ok(out)
    }
}

/// ISO 8601 duration as YouTube sends it (`PT4M13S`, `P1DT2H`, `PT0S` for live) → ms.
pub fn parse_duration(s: &str) -> u64 {
    let Some(rest) = s.strip_prefix('P') else { return 0 };
    let mut total = 0f64;
    let mut num = String::new();
    let mut in_time = false;
    for c in rest.chars() {
        match c {
            'T' => in_time = true,
            '0'..='9' | '.' => num.push(c),
            _ => {
                let n: f64 = num.parse().unwrap_or(0.0);
                num.clear();
                total += n * match (c, in_time) {
                    ('W', false) => 604_800.0,
                    ('D', false) => 86_400.0,
                    ('H', true) => 3_600.0,
                    ('M', true) => 60.0,
                    ('S', true) => 1.0,
                    _ => 0.0,
                };
            }
        }
    }
    (total * 1000.0).round() as u64
}

// --------------------------------------------------------------- matching

/// Best guess of (artist, title) for a YouTube video, for lyrics and local matches.
/// "Artist - Title (Official Video)" by "ArtistVEVO" → ("Artist", "Title").
pub fn song_of(title: &str, channel: &str) -> (String, String) {
    let clean = strip_noise(title);
    for sep in [" - ", " – ", " — ", " | "] {
        if let Some((a, t)) = clean.split_once(sep) {
            let (a, t) = (a.trim(), t.trim());
            if !a.is_empty() && !t.is_empty() {
                return (a.to_string(), t.to_string());
            }
        }
    }
    (channel_artist(channel), clean)
}

/// "Name - Topic" and "NameVEVO" are channels YouTube runs for an artist.
pub fn channel_artist(channel: &str) -> String {
    let c = channel.trim();
    let c = c.strip_suffix(" - Topic").unwrap_or(c);
    let c = c.strip_suffix("VEVO").unwrap_or(c);
    c.trim().to_string()
}

const NOISE: &[&str] = &[
    "official",
    "video",
    "audio",
    "lyric",
    "lyrics",
    "visualizer",
    "visualiser",
    "hd",
    "hq",
    "4k",
    "mv",
    "m/v",
    "remaster",
    "remastered",
    "explicit",
    "clean",
    "live",
    "music video",
];

/// Drops bracketed tags such as "(Official Music Video)", "[HD]", "【MV】".
fn strip_noise(title: &str) -> String {
    let mut out = String::with_capacity(title.len());
    let mut depth_start: Option<(usize, char)> = None;
    for (i, c) in title.char_indices() {
        match (c, depth_start) {
            ('(' | '[' | '【', None) => depth_start = Some((i, c)),
            (')' | ']' | '】', Some((start, open))) if matches!((open, c), ('(', ')') | ('[', ']') | ('【', '】')) => {
                let inner = title[start + open.len_utf8()..i].to_lowercase();
                let noisy = NOISE.iter().any(|n| inner.split(|ch: char| !ch.is_alphanumeric() && ch != '/').any(|w| w == *n))
                    || inner.starts_with("feat")
                    || inner.starts_with("ft.");
                if !noisy {
                    out.push_str(&title[start..=i]);
                }
                depth_start = None;
            }
            (_, Some(_)) => {}
            (c, None) => out.push(c),
        }
    }
    if let Some((start, _)) = depth_start {
        out.push_str(&title[start..]);
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Lower case, letters and digits only, split into words.
pub fn words(s: &str) -> Vec<String> {
    s.to_lowercase()
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty() && !matches!(*w, "the" | "a" | "feat" | "ft" | "and"))
        .map(str::to_string)
        .collect()
}

fn overlap(a: &[String], b: &[String]) -> f32 {
    if a.is_empty() || b.is_empty() {
        return 0.0;
    }
    let common = a.iter().filter(|w| b.contains(w)).count() as f32;
    // Dice coefficient: 1.0 for the same words, small for little overlap.
    2.0 * common / (a.len() + b.len()) as f32
}

/// How well a local song fits a YouTube video, 0.0 – 1.0.
/// Title counts most, then artist; a length within a few seconds adds confidence.
pub fn match_score(video_title: &str, channel: &str, video_ms: u64, title: &str, artist: &str, track_ms: u64) -> f32 {
    let (va, vt) = song_of(video_title, channel);
    let t = overlap(&words(&vt), &words(title));
    let a = overlap(&words(&va), &words(artist)).max(overlap(&words(&channel_artist(channel)), &words(artist)));
    let mut s = 0.6 * t + 0.3 * a;
    if video_ms > 0 && track_ms > 0 {
        let d = (video_ms as i64 - track_ms as i64).unsigned_abs();
        s += if d <= 3_000 {
            0.1
        } else if d <= 10_000 {
            0.05
        } else if d > 60_000 {
            -0.2
        } else {
            0.0
        };
    }
    s.clamp(0.0, 1.0)
}

/// Scores at or above this count as "the same song" for automatic matching.
pub const SURE_MATCH: f32 = 0.9;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::net::mock;

    #[test]
    fn durations() {
        assert_eq!(parse_duration("PT4M13S"), 253_000);
        assert_eq!(parse_duration("PT1H2M"), 3_720_000);
        assert_eq!(parse_duration("P1DT1S"), 86_401_000);
        assert_eq!(parse_duration("PT0S"), 0);
        assert_eq!(parse_duration("PT12.5S"), 12_500);
        assert_eq!(parse_duration(""), 0);
        assert_eq!(parse_duration("garbage"), 0);
    }

    #[test]
    fn titles_to_songs() {
        assert_eq!(
            song_of("Aurora Fields - Slow Rise (Official Music Video)", "AuroraFieldsVEVO"),
            ("Aurora Fields".into(), "Slow Rise".into())
        );
        assert_eq!(song_of("Slow Rise [HD]", "Aurora Fields - Topic"), ("Aurora Fields".into(), "Slow Rise".into()));
        assert_eq!(song_of("Blue Hour (Acoustic)", "Aurora Fields"), ("Aurora Fields".into(), "Blue Hour (Acoustic)".into()));
        assert_eq!(song_of("Kepler Trio – Drift 【MV】", "x"), ("Kepler Trio".into(), "Drift".into()));
        assert_eq!(song_of("Song (feat. Someone)", "Band"), ("Band".into(), "Song".into()));
    }

    #[test]
    fn scores() {
        let sure =
            match_score("Aurora Fields - Slow Rise (Official Video)", "AuroraFieldsVEVO", 170_000, "Slow Rise", "Aurora Fields", 171_000);
        assert!(sure >= SURE_MATCH, "{sure}");
        let other_artist = match_score("Aurora Fields - Slow Rise", "x", 170_000, "Slow Rise", "Kepler Trio", 171_000);
        assert!(other_artist < SURE_MATCH && other_artist > 0.5, "{other_artist}");
        let other_song = match_score("Aurora Fields - Slow Rise", "x", 170_000, "Blue Hour", "Aurora Fields", 190_000);
        assert!(other_song < 0.5, "{other_song}");
        let long_version = match_score("Aurora Fields - Slow Rise", "x", 600_000, "Slow Rise", "Aurora Fields", 170_000);
        assert!(long_version < SURE_MATCH, "{long_version}");
    }

    #[test]
    fn pkce_matches_rfc7636_example() {
        let p = Pkce::from_verifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk".into());
        assert_eq!(p.challenge, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
        let a = Pkce::new().unwrap();
        let b = Pkce::new().unwrap();
        assert_ne!(a.verifier, b.verifier);
        assert!(a.verifier.len() >= 43 && a.verifier.len() <= 128);
    }

    #[test]
    fn redirect_parsing() {
        assert_eq!(parse_redirect("GET /?state=ab%2Bc&code=4%2F0AX-y&scope=x HTTP/1.1"), Ok(("4/0AX-y".into(), "ab+c".into())));
        assert_eq!(parse_redirect("GET /?error=access_denied&state=s HTTP/1.1"), Err("access_denied".into()));
        assert_eq!(parse_redirect("GET /favicon.ico HTTP/1.1"), Err("no_code".into()));
        assert_eq!(parse_redirect("GET /?code=a%&state=b HTTP/1.1"), Ok(("a%".into(), "b".into())));
    }

    #[test]
    fn auth_url_has_minimal_scope_and_pkce() {
        let o = OAuth::new(Endpoints::default(), "id.apps.googleusercontent.com", None);
        let p = Pkce::from_verifier("v".repeat(50));
        let u = o.auth_url("http://127.0.0.1:5555", &p, "st");
        assert!(u.starts_with("https://accounts.google.com/o/oauth2/v2/auth?client_id=id.apps.googleusercontent.com&"));
        assert!(u.contains("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fyoutube.readonly&"), "{u}");
        assert!(u.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A5555&"));
        assert!(u.contains(&format!("code_challenge={}&code_challenge_method=S256", p.challenge)));
    }

    #[test]
    fn token_exchange_refresh_and_errors() {
        let ok = format!(r#"{{"access_token":"at1","expires_in":3599,"refresh_token":"rt1","scope":"{SCOPE}","token_type":"Bearer"}}"#);
        let narrow = r#"{"access_token":"at","expires_in":3599,"scope":"openid"}"#;
        let refreshed = format!(r#"{{"access_token":"at2","expires_in":3599,"scope":"{SCOPE}"}}"#);
        let s = mock::serve(vec![
            (200, ok),
            (200, narrow.into()),
            (200, refreshed),
            (400, r#"{"error":"invalid_grant","error_description":"Token has been expired or revoked."}"#.into()),
            (200, "{}".into()),
        ]);
        let o = OAuth::new(Endpoints::local(&s.base), "cid", Some("csec"));
        let t = o.exchange_code("c0de", "verif", "http://127.0.0.1:1").unwrap();
        assert_eq!((t.access_token.as_str(), t.refresh_token.as_deref()), ("at1", Some("rt1")));
        assert!(t.expires_at > crate::now_ms() + 3_000_000);
        assert!(matches!(o.exchange_code("c", "v", "r"), Err(Error::Auth(e)) if e == "scopeDenied"));
        let t = o.refresh("rt1").unwrap();
        assert_eq!((t.access_token.as_str(), t.refresh_token.as_deref()), ("at2", Some("rt1")));
        assert!(matches!(o.refresh("rt1"), Err(Error::Auth(e)) if e == "invalid_grant"));
        o.revoke("rt1").unwrap();
        let r = s.requests.lock().unwrap();
        assert!(r[0].starts_with("POST /token"));
        for k in ["grant_type=authorization_code", "code=c0de", "code_verifier=verif", "client_id=cid", "client_secret=csec"] {
            assert!(r[0].contains(k), "{k} in {}", r[0]);
        }
        assert!(r[2].contains("grant_type=refresh_token") && r[2].contains("refresh_token=rt1"));
        assert!(r[4].starts_with("POST /revoke") && r[4].contains("token=rt1"));
    }

    #[test]
    fn api_paging_items_and_videos() {
        let pl1 = r#"{"nextPageToken":"P2","items":[{"id":"PL1","snippet":{"title":"Focus","thumbnails":{"medium":{"url":"https://i.ytimg.com/a.jpg"}}},"contentDetails":{"itemCount":3}}]}"#;
        let pl2 = r#"{"items":[{"id":"PL2","snippet":{"title":"Run"},"contentDetails":{"itemCount":0}}]}"#;
        let items = r#"{"items":[
            {"snippet":{"title":"Aurora Fields - Slow Rise","videoOwnerChannelTitle":"Aurora Fields - Topic","resourceId":{"videoId":"aaaaaaaaaaa"}},"contentDetails":{"videoId":"aaaaaaaaaaa"},"status":{"privacyStatus":"public"}},
            {"snippet":{"title":"Private video","resourceId":{"videoId":"bbbbbbbbbbb"}},"contentDetails":{"videoId":"bbbbbbbbbbb"},"status":{"privacyStatus":"private"}},
            {"snippet":{"title":"Deleted video","resourceId":{"videoId":"ccccccccccc"}},"contentDetails":{"videoId":"ccccccccccc"},"status":{"privacyStatus":"public"}}]}"#;
        let videos = r#"{"items":[{"id":"aaaaaaaaaaa","snippet":{"title":"Aurora Fields - Slow Rise","channelTitle":"Aurora Fields - Topic"},
            "contentDetails":{"duration":"PT2M50S"},"status":{"embeddable":false}}]}"#;
        let chan =
            r#"{"items":[{"snippet":{"title":"Test Channel"},"contentDetails":{"relatedPlaylists":{"likes":"LL","uploads":"UU1"}}}]}"#;
        let quota = r#"{"error":{"code":403,"errors":[{"reason":"quotaExceeded"}]}}"#;
        let s = mock::serve(vec![
            (200, pl1.into()),
            (200, pl2.into()),
            (200, items.into()),
            (200, videos.into()),
            (200, chan.into()),
            (401, "{}".into()),
            (403, quota.into()),
        ]);
        let yt = YouTube::new(&Endpoints::local(&s.base));
        let pls = yt.playlists("tok").unwrap();
        assert_eq!(pls.iter().map(|p| p.id.as_str()).collect::<Vec<_>>(), ["PL1", "PL2"]);
        assert_eq!((pls[0].item_count, pls[0].thumb.as_str()), (3, "https://i.ytimg.com/a.jpg"));
        let it = yt.playlist_items("tok", "PL1").unwrap();
        assert_eq!(it.items.len(), 1);
        assert_eq!(it.hidden, 2);
        assert_eq!(it.items[0].channel, "Aurora Fields - Topic");
        let v = yt.videos("tok", &["aaaaaaaaaaa".into(), "bad id".into()]).unwrap();
        assert_eq!((v[0].duration_ms, v[0].embeddable), (170_000, false));
        assert_eq!(yt.channel("tok").unwrap(), Channel { title: "Test Channel".into(), likes: Some("LL".into()) });
        assert!(matches!(yt.playlists("tok"), Err(Error::Auth(_))));
        assert!(matches!(yt.playlists("tok"), Err(Error::Net(e)) if e == "youtubeQuota"));
        let r = s.requests.lock().unwrap();
        assert!(r[0].starts_with("GET /youtube/v3/playlists?part=snippet,contentDetails&mine=true&maxResults=50 "), "{}", r[0]);
        assert!(r[1].contains("&pageToken=P2 "), "{}", r[1]);
        assert!(r[0].to_lowercase().contains("authorization: bearer tok"));
        assert!(r[3].contains("id=aaaaaaaaaaa "), "{}", r[3]);
    }
}
