//! Nextcloud WebDAV: the files MusicCore keeps in the user's Nextcloud (same account and
//! protocol as FocusForest's sync: an app password, `remote.php/dav/files/<user>/`).
//!
//! Small JSON files are read whole; music files (only when the user turns file upload on)
//! are streamed. Writes of shared files use ETags (`If-Match`) so two devices never
//! overwrite each other's changes.

use std::io::{Read, Write};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use ureq::http::{Method, Request};
use ureq::{Agent, Body, SendBody};

use crate::net::USER_AGENT;
use crate::{Error, Result};

/// The largest JSON file read into memory (the shared state of a big library is a few MB).
const MAX_JSON: u64 = 64 * 1024 * 1024;

/// One file or folder from a listing.
#[derive(Debug, Clone, PartialEq)]
pub struct Entry {
    /// Name inside the listed folder (decoded).
    pub name: String,
    pub size: u64,
    pub etag: String,
    pub dir: bool,
}

/// Result of a conditional write.
#[derive(Debug, Clone, PartialEq)]
pub enum Put {
    /// Written; the new ETag if the server sent one.
    Done(Option<String>),
    /// Someone else changed the file first (412): read it again and merge.
    Changed,
}

pub struct Dav {
    /// `https://cloud.example.com/remote.php/dav/files/<user>/`
    root: String,
    auth: String,
    agent: Agent,
}

/// The server address as typed by the user ("https://" added if missing; plain http only for local addresses).
pub fn normalize_server(server: &str) -> Result<String> {
    let s = server.trim().trim_end_matches('/');
    let s = s.strip_suffix("/index.php").unwrap_or(s);
    let s = match s.find("/remote.php") {
        Some(i) => &s[..i],
        None => s,
    };
    let s = if s.contains("://") { s.to_string() } else { format!("https://{s}") };
    let rest = s.strip_prefix("https://").or_else(|| s.strip_prefix("http://")).ok_or_else(|| Error::Other("nextcloudBadAddress".into()))?;
    let host = rest.split(['/', ':']).next().unwrap_or("");
    if host.is_empty() || rest.chars().any(|c| c.is_whitespace() || c == '@' || c == '?' || c == '#') {
        return Err(Error::Other("nextcloudBadAddress".into()));
    }
    if s.starts_with("http://") && !is_local_host(host) {
        // The app password would travel unencrypted over the internet.
        return Err(Error::Other("nextcloudNeedsHttps".into()));
    }
    Ok(s)
}

fn is_local_host(host: &str) -> bool {
    host == "localhost"
        || host.ends_with(".local")
        || host.ends_with(".lan")
        || host.ends_with(".home.arpa")
        || host.starts_with("127.")
        || host.starts_with("10.")
        || host.starts_with("192.168.")
        || (host.starts_with("172.") && host.split('.').nth(1).and_then(|x| x.parse::<u8>().ok()).is_some_and(|x| (16..=31).contains(&x)))
}

/// Percent-encodes one path segment.
pub fn enc(seg: &str) -> String {
    let mut out = String::with_capacity(seg.len());
    for b in seg.bytes() {
        if b.is_ascii_alphanumeric() || b"-._~".contains(&b) {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

pub fn dec(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        if b[i] == b'%' && i + 2 < b.len() {
            if let Ok(v) = u8::from_str_radix(&s[i + 1..i + 3], 16) {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(b[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

pub fn base64(data: &[u8]) -> String {
    const T: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for c in data.chunks(3) {
        let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
        out.push(T[(n >> 18) as usize & 63] as char);
        out.push(T[(n >> 12) as usize & 63] as char);
        out.push(if c.len() > 1 { T[(n >> 6) as usize & 63] as char } else { '=' });
        out.push(if c.len() > 2 { T[n as usize & 63] as char } else { '=' });
    }
    out
}

fn etag_of(r: &ureq::http::Response<Body>) -> Option<String> {
    let h = r.headers();
    h.get("oc-etag").or_else(|| h.get("etag")).and_then(|v| v.to_str().ok()).map(|s| s.trim().to_string())
}

fn net(e: impl std::fmt::Display) -> Error {
    Error::Net(e.to_string())
}

fn status_err(status: u16) -> Error {
    match status {
        401 => Error::Auth("nextcloudLogin".into()),
        403 => Error::Auth("nextcloudForbidden".into()),
        404 => Error::Other("nextcloudNotFound".into()),
        507 => Error::Other("nextcloudFull".into()),
        s => Error::Net(format!("nextcloud {s}")),
    }
}

impl Dav {
    /// `server`: as the user typed it (see [`normalize_server`]); `password`: a Nextcloud app password.
    pub fn new(server: &str, user: &str, password: &str) -> Result<Self> {
        let server = normalize_server(server)?;
        let user = user.trim();
        if user.is_empty() || password.is_empty() {
            return Err(Error::Other("nextcloudMissing".into()));
        }
        let agent: Agent = Agent::config_builder()
            .timeout_connect(Some(Duration::from_secs(15)))
            .timeout_recv_response(Some(Duration::from_secs(60)))
            .timeout_per_read(Some(Duration::from_secs(60)))
            .http_status_as_error(false)
            .allow_non_standard_methods(true)
            .user_agent(USER_AGENT)
            .build()
            .into();
        Ok(Self {
            root: format!("{server}/remote.php/dav/files/{}/", enc(user)),
            auth: format!("Basic {}", base64(format!("{user}:{password}").as_bytes())),
            agent,
        })
    }

    fn url(&self, path: &str) -> String {
        let p: Vec<String> = path.split('/').filter(|s| !s.is_empty()).map(enc).collect();
        format!("{}{}", self.root, p.join("/"))
    }

    fn request(&self, method: &str, path: &str) -> ureq::http::request::Builder {
        Request::builder()
            .method(Method::from_bytes(method.as_bytes()).expect("method"))
            .uri(self.url(path))
            .header("Authorization", &self.auth)
    }

    fn run(&self, req: Request<impl ureq::AsSendBody>) -> Result<ureq::http::Response<Body>> {
        self.agent.run(req).map_err(net)
    }

    /// Signs in once: checks address, user and app password.
    pub fn check(&self) -> Result<()> {
        let req = self.request("PROPFIND", "").header("Depth", "0").header("Content-Type", "application/xml").body(PROPFIND_BODY).map_err(net)?;
        let r = self.run(req)?;
        match r.status().as_u16() {
            207 | 200 => Ok(()),
            404 => Err(Error::Other("nextcloudNotFound".into())),
            s => Err(status_err(s)),
        }
    }

    /// A small file and its ETag; None if it does not exist.
    pub fn get(&self, path: &str) -> Result<Option<(Vec<u8>, Option<String>)>> {
        let req = self.request("GET", path).header("Cache-Control", "no-cache").body(()).map_err(net)?;
        let mut r = self.run(req)?;
        match r.status().as_u16() {
            404 => Ok(None),
            200..=299 => {
                let etag = etag_of(&r);
                let body = r.body_mut().with_config().limit(MAX_JSON).read_to_vec().map_err(net)?;
                Ok(Some((body, etag)))
            }
            s => Err(status_err(s)),
        }
    }

    /// ETag of a file without downloading it; None if it does not exist.
    pub fn etag(&self, path: &str) -> Result<Option<String>> {
        let req = self.request("HEAD", path).body(()).map_err(net)?;
        let r = self.run(req)?;
        match r.status().as_u16() {
            404 => Ok(None),
            200..=299 => Ok(Some(etag_of(&r).unwrap_or_default())),
            s => Err(status_err(s)),
        }
    }

    /// Writes a small file. `if_match`: the ETag read before (None = the file must not exist yet).
    pub fn put(&self, path: &str, body: &[u8], if_match: Option<&str>) -> Result<Put> {
        let mut b = self.request("PUT", path).header("Content-Type", "application/json");
        b = match if_match {
            Some(e) => b.header("If-Match", e),
            None => b.header("If-None-Match", "*"),
        };
        let r = self.run(b.body(body).map_err(net)?)?;
        match r.status().as_u16() {
            200..=299 => Ok(Put::Done(etag_of(&r))),
            412 => Ok(Put::Changed),
            409 => Err(Error::Other("nextcloudNoFolder".into())),
            s => Err(status_err(s)),
        }
    }

    /// Writes a file nobody else writes (this device's own files), without conditions.
    pub fn put_own(&self, path: &str, body: &[u8], content_type: &str) -> Result<()> {
        let r = self.run(self.request("PUT", path).header("Content-Type", content_type).body(body).map_err(net)?)?;
        match r.status().as_u16() {
            200..=299 => Ok(()),
            409 => Err(Error::Other("nextcloudNoFolder".into())),
            s => Err(status_err(s)),
        }
    }

    /// Creates the folders of `path` ("a/b/c") that do not exist yet.
    pub fn ensure_dir(&self, path: &str) -> Result<()> {
        let mut cur = String::new();
        for seg in path.split('/').filter(|s| !s.is_empty()) {
            cur.push_str(seg);
            cur.push('/');
            let r = self.run(self.request("MKCOL", &cur).body(()).map_err(net)?)?;
            match r.status().as_u16() {
                200..=299 | 405 => {} // created, or exists already
                s => return Err(status_err(s)),
            }
        }
        Ok(())
    }

    pub fn delete(&self, path: &str) -> Result<()> {
        let r = self.run(self.request("DELETE", path).body(()).map_err(net)?)?;
        match r.status().as_u16() {
            200..=299 | 404 => Ok(()),
            s => Err(status_err(s)),
        }
    }

    /// The files in a folder (not recursive). Missing folder = empty.
    pub fn list(&self, dir: &str) -> Result<Vec<Entry>> {
        let req = self.request("PROPFIND", &format!("{dir}/")).header("Depth", "1").header("Content-Type", "application/xml").body(PROPFIND_BODY).map_err(net)?;
        let mut r = self.run(req)?;
        match r.status().as_u16() {
            404 => Ok(Vec::new()),
            207 | 200 => {
                let xml = r.body_mut().with_config().limit(MAX_JSON).read_to_string().map_err(net)?;
                Ok(parse_multistatus(&xml).into_iter().skip_while(|e| e.name.is_empty()).filter(|e| !e.name.is_empty()).collect())
            }
            s => Err(status_err(s)),
        }
    }

    /// Uploads a file from disk. `progress(bytes sent)`; stops when `cancel` is set.
    pub fn upload(&self, path: &str, file: &std::path::Path, cancel: &AtomicBool, progress: &mut dyn FnMut(u64)) -> Result<()> {
        let f = std::fs::File::open(file)?;
        let len = f.metadata()?.len();
        let mut reader = Progress { inner: f, done: 0, cancel, progress };
        let req = self
            .request("PUT", path)
            .header("Content-Type", "application/octet-stream")
            .header("Content-Length", len.to_string())
            .header("OC-Total-Length", len.to_string())
            .body(SendBody::from_reader(&mut reader))
            .map_err(net)?;
        let r = self.agent.run(req);
        if cancel.load(Ordering::Relaxed) {
            let _ = self.delete(path);
            return Err(Error::Other("cancelled".into()));
        }
        let r = r.map_err(net)?;
        match r.status().as_u16() {
            200..=299 => Ok(()),
            409 => Err(Error::Other("nextcloudNoFolder".into())),
            s => Err(status_err(s)),
        }
    }

    /// Downloads a file to `dest` (written as `dest.part`, renamed when complete).
    pub fn download(&self, path: &str, dest: &std::path::Path, cancel: &AtomicBool, progress: &mut dyn FnMut(u64)) -> Result<()> {
        let req = self.request("GET", path).body(()).map_err(net)?;
        let mut r = self.run(req)?;
        match r.status().as_u16() {
            200..=299 => {}
            s => return Err(status_err(s)),
        }
        let part = dest.with_extension("part");
        let result = (|| -> Result<()> {
            let mut out = std::fs::File::create(&part)?;
            let mut body = r.body_mut().with_config().limit(u64::MAX).reader();
            let mut buf = vec![0u8; 64 * 1024];
            let mut done = 0u64;
            loop {
                if cancel.load(Ordering::Relaxed) {
                    return Err(Error::Other("cancelled".into()));
                }
                let n = body.read(&mut buf).map_err(net)?;
                if n == 0 {
                    break;
                }
                out.write_all(&buf[..n])?;
                done += n as u64;
                progress(done);
            }
            out.sync_all()?;
            Ok(())
        })();
        match result {
            Ok(()) => {
                std::fs::rename(&part, dest)?;
                Ok(())
            }
            Err(e) => {
                let _ = std::fs::remove_file(&part);
                Err(e)
            }
        }
    }
}

struct Progress<'a, R> {
    inner: R,
    done: u64,
    cancel: &'a AtomicBool,
    progress: &'a mut dyn FnMut(u64),
}

impl<R: Read> Read for Progress<'_, R> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        if self.cancel.load(Ordering::Relaxed) {
            return Err(std::io::Error::new(std::io::ErrorKind::Interrupted, "cancelled"));
        }
        let n = self.inner.read(buf)?;
        self.done += n as u64;
        (self.progress)(self.done);
        Ok(n)
    }
}

const PROPFIND_BODY: &str = r#"<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/><d:getcontentlength/><d:resourcetype/></d:prop></d:propfind>"#;

/// Reads a WebDAV multistatus answer. The first entry is the folder itself (empty name).
/// Tolerates any namespace prefix; no XML library needed for these few fields.
pub fn parse_multistatus(xml: &str) -> Vec<Entry> {
    let mut out = Vec::new();
    for block in split_elements(xml, "response") {
        let href = inner(block, "href").map(|h| dec(h.trim())).unwrap_or_default();
        let dir = inner(block, "resourcetype").is_some_and(|r| has_element(r, "collection")) || href.ends_with('/');
        let name = href.trim_end_matches('/').rsplit('/').next().unwrap_or("").to_string();
        let size = inner(block, "getcontentlength").and_then(|s| s.trim().parse().ok()).unwrap_or(0);
        let etag = inner(block, "getetag").map(|s| s.trim().replace("&quot;", "\"")).unwrap_or_default();
        out.push(Entry { name, size, etag, dir });
    }
    // The folder itself comes first; mark it with an empty name so callers can skip it.
    if let Some(first) = out.first_mut() {
        if first.dir {
            first.name.clear();
        }
    }
    out
}

/// Start index of an element `<prefix:local ...>` or `<local ...>`, and where its open tag ends.
fn find_open(s: &str, local: &str, from: usize) -> Option<(usize, usize)> {
    let mut i = from;
    while let Some(p) = s[i..].find('<') {
        let start = i + p;
        let rest = &s[start + 1..];
        if rest.starts_with('/') || rest.starts_with('?') || rest.starts_with('!') {
            i = start + 1;
            continue;
        }
        let end = rest.find(|c: char| c == '>' || c.is_whitespace() || c == '/').unwrap_or(rest.len());
        let name = &rest[..end];
        let lname = name.rsplit(':').next().unwrap_or(name);
        if lname.eq_ignore_ascii_case(local) {
            let close = rest.find('>')? + start + 1;
            return Some((start, close));
        }
        i = start + 1;
    }
    None
}

fn find_close(s: &str, local: &str, from: usize) -> Option<(usize, usize)> {
    let mut i = from;
    while let Some(p) = s[i..].find("</") {
        let start = i + p;
        let rest = &s[start + 2..];
        let end = rest.find('>')?;
        let name = rest[..end].trim();
        if name.rsplit(':').next().unwrap_or(name).eq_ignore_ascii_case(local) {
            return Some((start, start + 2 + end));
        }
        i = start + 2;
    }
    None
}

fn split_elements<'a>(s: &'a str, local: &str) -> Vec<&'a str> {
    let mut out = Vec::new();
    let mut i = 0;
    while let Some((_, open_end)) = find_open(s, local, i) {
        let Some((close_start, close_end)) = find_close(s, local, open_end) else { break };
        out.push(&s[open_end + 1..close_start]);
        i = close_end;
    }
    out
}

fn inner<'a>(s: &'a str, local: &str) -> Option<&'a str> {
    let (_, open_end) = find_open(s, local, 0)?;
    if s[..open_end].ends_with('/') {
        return Some("");
    }
    let (close_start, _) = find_close(s, local, open_end)?;
    Some(&s[open_end + 1..close_start])
}

fn has_element(s: &str, local: &str) -> bool {
    find_open(s, local, 0).is_some()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn server_addresses() {
        assert_eq!(normalize_server("cloud.example.com").unwrap(), "https://cloud.example.com");
        assert_eq!(normalize_server("https://cloud.example.com/nextcloud/").unwrap(), "https://cloud.example.com/nextcloud");
        assert_eq!(normalize_server("https://c.example.com/remote.php/dav/files/x").unwrap(), "https://c.example.com");
        assert_eq!(normalize_server("http://192.168.1.5:8080").unwrap(), "http://192.168.1.5:8080");
        assert!(normalize_server("http://cloud.example.com").is_err());
        assert!(normalize_server("https://user@cloud.example.com").is_err());
        assert!(normalize_server("").is_err());
    }

    #[test]
    fn encoding() {
        assert_eq!(enc("Anna Müller"), "Anna%20M%C3%BCller");
        assert_eq!(dec("Anna%20M%C3%BCller"), "Anna Müller");
        assert_eq!(base64(b"user:pass"), "dXNlcjpwYXNz");
        assert_eq!(base64(b"ab"), "YWI=");
    }

    #[test]
    fn multistatus() {
        let xml = r#"<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
 <d:response><d:href>/remote.php/dav/files/u/musiccore/devices/</d:href>
  <d:propstat><d:prop><d:getetag>&quot;abc&quot;</d:getetag><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/files/u/musiccore/devices/pc%201.json</d:href>
  <d:propstat><d:prop><d:getetag>"e1"</d:getetag><d:getcontentlength>120</d:getcontentlength><d:resourcetype/></d:prop></d:propstat></d:response>
</d:multistatus>"#;
        let e = parse_multistatus(xml);
        assert_eq!(e.len(), 2);
        assert_eq!(e[0].name, "");
        assert_eq!(e[1], Entry { name: "pc 1.json".into(), size: 120, etag: "\"e1\"".into(), dir: false });
        // Other prefixes (Apache mod_dav, wsgidav).
        let xml2 = r#"<D:multistatus xmlns:D="DAV:"><D:response><D:href>/x/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response><D:response><D:href>/x/a.mp3</D:href><D:propstat><D:prop><D:getcontentlength>5</D:getcontentlength><D:resourcetype/></D:prop></D:propstat></D:response></D:multistatus>"#;
        let e = parse_multistatus(xml2);
        assert_eq!(e[1].name, "a.mp3");
        assert_eq!(e[1].size, 5);
    }
}
