//! A tiny in-process WebDAV server that behaves like Nextcloud for the calls [`crate::dav`]
//! makes (GET, HEAD, PUT with If-Match / If-None-Match, MKCOL, DELETE, PROPFIND depth 0/1).
//! For tests only (feature `fake-dav`); listens on 127.0.0.1.

use std::collections::{BTreeMap, BTreeSet};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Arc, Mutex};

#[derive(Default)]
pub struct Store {
    pub files: BTreeMap<String, (Vec<u8>, u64)>,
    pub dirs: BTreeSet<String>,
    pub next_tag: u64,
    /// Requests seen, as "METHOD path".
    pub log: Vec<String>,
    /// Answer the next PUT to this path with 412 once (simulates another device writing).
    pub race_once: Option<String>,
}

pub struct FakeDav {
    pub url: String,
    pub user: String,
    pub password: String,
    pub store: Arc<Mutex<Store>>,
}

const BASE: &str = "/remote.php/dav/files/";

impl FakeDav {
    pub fn start(user: &str, password: &str) -> FakeDav {
        let l = TcpListener::bind("127.0.0.1:0").expect("bind");
        let url = format!("http://127.0.0.1:{}", l.local_addr().unwrap().port());
        let store = Arc::new(Mutex::new(Store::default()));
        let (s, u, p) = (store.clone(), user.to_string(), password.to_string());
        std::thread::spawn(move || {
            for c in l.incoming().flatten() {
                let (s, u, p) = (s.clone(), u.clone(), p.clone());
                std::thread::spawn(move || {
                    let _ = serve(c, &s, &u, &p);
                });
            }
        });
        FakeDav { url, user: user.into(), password: password.into(), store }
    }

    pub fn file(&self, path: &str) -> Option<Vec<u8>> {
        self.store.lock().unwrap().files.get(path).map(|f| f.0.clone())
    }

    pub fn put_file(&self, path: &str, body: &[u8]) {
        let mut s = self.store.lock().unwrap();
        s.next_tag += 1;
        let t = s.next_tag;
        s.files.insert(path.into(), (body.to_vec(), t));
    }
}

fn b64(s: &str) -> String {
    crate::dav::base64(s.as_bytes())
}

fn serve(c: TcpStream, store: &Mutex<Store>, user: &str, password: &str) -> std::io::Result<()> {
    let mut r = BufReader::new(c.try_clone()?);
    let mut w = c;
    loop {
        let mut line = String::new();
        if r.read_line(&mut line)? == 0 {
            return Ok(());
        }
        let mut parts = line.split_whitespace();
        let (method, target) = (parts.next().unwrap_or("").to_string(), parts.next().unwrap_or("").to_string());
        let mut headers = BTreeMap::new();
        loop {
            let mut h = String::new();
            r.read_line(&mut h)?;
            let h = h.trim_end();
            if h.is_empty() {
                break;
            }
            if let Some((k, v)) = h.split_once(':') {
                headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
            }
        }
        let len: usize = headers.get("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);
        let mut body = vec![0; len];
        r.read_exact(&mut body)?;

        let (status, extra, out) = handle(store, user, password, &method, &target, &headers, body);
        let mut head = format!("HTTP/1.1 {status} X\r\nContent-Length: {}\r\n", out.len());
        for (k, v) in extra {
            head.push_str(&format!("{k}: {v}\r\n"));
        }
        head.push_str("\r\n");
        w.write_all(head.as_bytes())?;
        if method != "HEAD" {
            w.write_all(&out)?;
        }
        w.flush()?;
    }
}

type Answer = (u16, Vec<(&'static str, String)>, Vec<u8>);

fn handle(store: &Mutex<Store>, user: &str, password: &str, method: &str, target: &str, h: &BTreeMap<String, String>, body: Vec<u8>) -> Answer {
    if h.get("authorization").map(String::as_str) != Some(&format!("Basic {}", b64(&format!("{user}:{password}")))) {
        return (401, vec![], vec![]);
    }
    let root = format!("{BASE}{}/", crate::dav::enc(user));
    let Some(rel) = target.strip_prefix(&root).or(if target == root.trim_end_matches('/') { Some("") } else { None }) else {
        return (404, vec![], vec![]);
    };
    let rel = crate::dav::dec(rel);
    let path = rel.trim_end_matches('/').to_string();
    let mut s = store.lock().unwrap();
    s.log.push(format!("{method} {path}"));
    let parent_ok = |s: &Store, p: &str| match p.rsplit_once('/') {
        Some((parent, _)) => s.dirs.contains(parent),
        None => true,
    };
    let tag = |t: u64| format!("\"e{t}\"");
    match method {
        "GET" | "HEAD" => match s.files.get(&path) {
            Some((b, t)) => (200, vec![("ETag", tag(*t))], b.clone()),
            None => (404, vec![], vec![]),
        },
        "PUT" => {
            if !parent_ok(&s, &path) {
                return (409, vec![], vec![]);
            }
            if s.race_once.as_deref() == Some(path.as_str()) {
                s.race_once = None;
                return (412, vec![], vec![]);
            }
            let cur = s.files.get(&path).map(|f| tag(f.1));
            if let Some(m) = h.get("if-match") {
                if cur.as_deref() != Some(m.as_str()) {
                    return (412, vec![], vec![]);
                }
            }
            if h.get("if-none-match").map(String::as_str) == Some("*") && cur.is_some() {
                return (412, vec![], vec![]);
            }
            s.next_tag += 1;
            let t = s.next_tag;
            let created = cur.is_none();
            s.files.insert(path, (body, t));
            (if created { 201 } else { 204 }, vec![("ETag", tag(t))], vec![])
        }
        "MKCOL" => {
            if s.dirs.contains(&path) {
                (405, vec![], vec![])
            } else if !parent_ok(&s, &path) {
                (409, vec![], vec![])
            } else {
                s.dirs.insert(path);
                (201, vec![], vec![])
            }
        }
        "DELETE" => {
            // A folder goes with everything in it.
            let pre = format!("{path}/");
            let before = s.files.len() + s.dirs.len();
            s.files.retain(|k, _| *k != path && !k.starts_with(&pre));
            s.dirs.retain(|k| *k != path && !k.starts_with(&pre));
            (if s.files.len() + s.dirs.len() < before { 204 } else { 404 }, vec![], vec![])
        }
        "PROPFIND" => {
            let is_dir = path.is_empty() || s.dirs.contains(&path);
            if !is_dir && !s.files.contains_key(&path) {
                return (404, vec![], vec![]);
            }
            let mut xml = String::from(r#"<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">"#);
            let href = |p: &str, dir: bool| {
                let segs: Vec<String> = p.split('/').filter(|x| !x.is_empty()).map(crate::dav::enc).collect();
                format!("{root}{}{}", segs.join("/"), if dir && !p.is_empty() { "/" } else { "" })
            };
            let mut add = |p: &str, dir: bool, f: Option<&(Vec<u8>, u64)>| {
                xml.push_str(&format!("<d:response><d:href>{}</d:href><d:propstat><d:prop>", href(p, dir)));
                if dir {
                    xml.push_str("<d:resourcetype><d:collection/></d:resourcetype>");
                } else if let Some((b, t)) = f {
                    xml.push_str(&format!("<d:resourcetype/><d:getcontentlength>{}</d:getcontentlength><d:getetag>&quot;e{t}&quot;</d:getetag>", b.len()));
                }
                xml.push_str("</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>");
            };
            add(&path, is_dir, s.files.get(&path));
            if is_dir && h.get("depth").map(String::as_str) == Some("1") {
                let pre = if path.is_empty() { String::new() } else { format!("{path}/") };
                let child = |k: &String| k.starts_with(&pre) && !k[pre.len()..].contains('/');
                for d in s.dirs.iter().filter(|k| child(k)) {
                    add(d, true, None);
                }
                for (k, f) in s.files.iter().filter(|(k, _)| child(k)) {
                    add(k, false, Some(f));
                }
            }
            xml.push_str("</d:multistatus>");
            (207, vec![("Content-Type", "application/xml".into())], xml.into_bytes())
        }
        _ => (405, vec![], vec![]),
    }
}
