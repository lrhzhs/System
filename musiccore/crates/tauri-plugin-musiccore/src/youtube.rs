//! YouTube account: sign-in, tokens, and keeping the stored playlists in step with YouTube.
//!
//! * Windows/desktop: Google's installed-app flow. The system browser opens Google's sign-in
//!   page, the answer comes back to a one-time `http://127.0.0.1:<port>` listener (PKCE).
//!   The refresh token goes to the Windows Credential Manager; elsewhere on desktop it is
//!   kept in memory only (the status says so).
//! * Android: Google Play services' AuthorizationClient (Kotlin). It keeps the grant itself
//!   and hands out short-lived access tokens; MusicCore stores no token at all.
//!
//! Only `youtube.readonly` is requested. Client ID/secret come from the environment
//! (`MUSICCORE_GOOGLE_CLIENT_ID`, `MUSICCORE_GOOGLE_CLIENT_SECRET`, at build or run time),
//! never from the repository.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};

use musiccore_core::db::Library;
use musiccore_core::now_ms;
use musiccore_core::youtube::{Endpoints, OAuth, Tokens, YouTube, MAX_AGE_MS, REFRESH_AFTER_MS};
use serde::{Deserialize, Serialize};

use crate::{Error, Result};

/// Playlist contents are loaded again when older than this (on opening the YouTube tab).
const ITEMS_MAX_AGE_MS: i64 = 6 * 3600 * 1000;
const SETTINGS_KEY: &str = "youtube";
/// The Google client the user entered (desktop). Client ID and the "secret" of a desktop
/// client are not confidential (Google says so for installed apps); kept in the local
/// library only, never synced.
const CLIENT_KEY: &str = "youtubeClient";

#[derive(Debug, Clone, Serialize, Deserialize)]
struct UserClient {
    id: String,
    secret: Option<String>,
}

/// `<digits>-<letters/digits>.apps.googleusercontent.com`
pub fn valid_client_id(id: &str) -> bool {
    id.len() <= 200
        && id.strip_suffix(".apps.googleusercontent.com").is_some_and(|head| {
            !head.is_empty() && head.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
        })
}

pub fn valid_client_secret(s: &str) -> bool {
    !s.is_empty() && s.len() <= 100 && s.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// `Auth` errors from the core, with the short code they carry.
fn auth_code(e: &Error) -> Option<&str> {
    match e {
        Error::Core(musiccore_core::Error::Auth(c)) => Some(c.as_str()),
        _ => None,
    }
}

fn auth(code: &str) -> Error {
    Error::Core(musiccore_core::Error::Auth(code.into()))
}

/// A build-time or run-time setting (run time wins). Empty counts as unset.
#[cfg_attr(mobile, allow(dead_code))]
pub fn env_setting(name: &str, built_in: Option<&'static str>) -> Option<String> {
    std::env::var(name).ok().or(built_in.map(str::to_string)).map(|s| s.trim().to_string()).filter(|s| !s.is_empty())
}

pub use crate::secrets::SecretStore;

/// Credential name of the YouTube sign-in (Windows Credential Manager).
pub const SECRET_KEY: &str = "google-youtube";

// -------------------------------------------------------------- sign-in

/// How tokens are obtained on this platform.
pub trait Authorizer: Send + Sync {
    /// The app has what it needs to sign in (a client ID on desktop).
    fn configured(&self) -> bool;
    /// Interactive sign-in. Blocks until done, cancelled or timed out.
    fn sign_in(&self, cancel: &AtomicBool) -> Result<Tokens>;
    /// A new access token without asking the user. Desktop needs the refresh token.
    fn silent(&self, refresh_token: Option<&str>) -> Result<Tokens>;
    /// Desktop keeps a refresh token; Android leaves that to Google Play services.
    fn uses_refresh_token(&self) -> bool;
    /// Drop a token from any platform cache (after revoking).
    fn forget(&self, _access_token: &str) {}
    /// The token store is the platform's own (Android: Google Play services).
    fn platform_secure(&self) -> bool {
        false
    }
    /// The user can bring their own Google client (desktop: client ID and secret).
    fn accepts_client(&self) -> bool {
        false
    }
    /// Use the user's own Google client; None goes back to the built-in one (if any).
    fn set_client(&self, _oauth: Option<OAuth>) {}
    /// A client the user entered is in use.
    fn custom_client(&self) -> bool {
        false
    }
}

/// Hosts `open_external` may open: YouTube and Google's terms, privacy and account pages.
const EXTERNAL_HOSTS: &[&str] = &[
    "www.youtube.com",
    "youtube.com",
    "m.youtube.com",
    "policies.google.com",
    "myaccount.google.com",
    "security.google.com",
    "support.google.com",
    // The user's own Google Cloud project, for YouTube sign-in (setup guide).
    "console.cloud.google.com",
];

/// A plain https link to one of [`EXTERNAL_HOSTS`] (no user info, port, spaces or quotes).
pub fn external_link_allowed(url: &str) -> bool {
    let Some(rest) = url.strip_prefix("https://") else { return false };
    if url.len() > 2000 || url.chars().any(|c| c.is_whitespace() || c.is_control() || matches!(c, '"' | '\'' | '<' | '>' | '`' | '\\')) {
        return false;
    }
    let host = rest.split(['/', '?', '#']).next().unwrap_or("");
    EXTERNAL_HOSTS.contains(&host)
}

#[cfg(desktop)]
pub mod loopback {
    //! Installed-app sign-in for desktop: system browser + loopback redirect + PKCE (RFC 8252).

    use std::io::{BufRead, BufReader, Write};
    use std::net::{TcpListener, TcpStream};
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::time::{Duration, Instant};

    use musiccore_core::youtube::{self, OAuth, Pkce, Tokens};

    use super::{auth, Authorizer};
    use crate::{Error, Result};

    pub type Opener = Box<dyn Fn(&str) -> Result<()> + Send + Sync>;

    pub struct LoopbackAuth {
        /// Built into the app (environment at build or run time), if any.
        pub oauth: Option<OAuth>,
        /// Entered by the user in the settings; wins over the built-in one.
        pub user: std::sync::Mutex<Option<std::sync::Arc<OAuth>>>,
        pub opener: Opener,
        pub timeout: Duration,
    }

    /// Opens a URL in the user's default browser (never inside the app: Google requires a
    /// real browser for sign-in).
    pub fn open_browser(url: &str) -> Result<()> {
        let mut cmd;
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd = std::process::Command::new("rundll32");
            cmd.args(["url.dll,FileProtocolHandler", url]).creation_flags(0x0800_0000);
        }
        #[cfg(target_os = "macos")]
        {
            cmd = std::process::Command::new("open");
            cmd.arg(url);
        }
        #[cfg(not(any(windows, target_os = "macos")))]
        {
            cmd = std::process::Command::new("xdg-open");
            cmd.arg(url);
        }
        cmd.spawn().map(|_| ()).map_err(|e| Error::Other(format!("could not open the browser: {e}")))
    }

    const PAGE: &str = "<!doctype html><meta charset=utf-8><title>MusicCore</title>\
        <body style=\"font:16px system-ui;background:#111;color:#eee;display:grid;place-items:center;height:90vh\">\
        <div><h2>MusicCore</h2><p>{de}</p><p>{en}</p></div>";

    fn answer(mut s: &TcpStream, status: &str, de: &str, en: &str) {
        let body = PAGE.replace("{de}", de).replace("{en}", en);
        let _ = write!(
            s,
            "HTTP/1.1 {status}\r\ncontent-type: text/html; charset=utf-8\r\ncontent-length: {}\r\nconnection: close\r\ncache-control: no-store\r\n\r\n{body}",
            body.len()
        );
    }

    impl LoopbackAuth {
        fn user_client(&self) -> Option<std::sync::Arc<OAuth>> {
            self.user.lock().unwrap_or_else(|e| e.into_inner()).clone()
        }
    }

    impl Authorizer for LoopbackAuth {
        fn configured(&self) -> bool {
            self.oauth.is_some() || self.user_client().is_some()
        }

        fn accepts_client(&self) -> bool {
            true
        }

        fn set_client(&self, oauth: Option<OAuth>) {
            *self.user.lock().unwrap_or_else(|e| e.into_inner()) = oauth.map(std::sync::Arc::new);
        }

        fn custom_client(&self) -> bool {
            self.user_client().is_some()
        }

        fn uses_refresh_token(&self) -> bool {
            true
        }

        fn silent(&self, refresh_token: Option<&str>) -> Result<Tokens> {
            let user = self.user_client();
            let oauth = user.as_deref().or(self.oauth.as_ref()).ok_or_else(|| Error::Other("youtubeNotConfigured".into()))?;
            let rt = refresh_token.ok_or_else(|| auth("signedOut"))?;
            Ok(oauth.refresh(rt)?)
        }

        fn sign_in(&self, cancel: &AtomicBool) -> Result<Tokens> {
            let user = self.user_client();
            let oauth = user.as_deref().or(self.oauth.as_ref()).ok_or_else(|| Error::Other("youtubeNotConfigured".into()))?;
            let listener = TcpListener::bind("127.0.0.1:0").map_err(|e| Error::Other(e.to_string()))?;
            listener.set_nonblocking(true).map_err(|e| Error::Other(e.to_string()))?;
            let redirect = format!("http://127.0.0.1:{}", listener.local_addr().map_err(|e| Error::Other(e.to_string()))?.port());
            let pkce = Pkce::new()?;
            let state = youtube::random_token(24)?;
            (self.opener)(&oauth.auth_url(&redirect, &pkce, &state))?;

            let deadline = Instant::now() + self.timeout;
            loop {
                if cancel.load(Ordering::Relaxed) {
                    return Err(Error::Other("cancelled".into()));
                }
                if Instant::now() > deadline {
                    return Err(Error::Other("signInTimeout".into()));
                }
                let stream = match listener.accept() {
                    Ok((s, _)) => s,
                    Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        std::thread::sleep(Duration::from_millis(100));
                        continue;
                    }
                    Err(e) => return Err(Error::Other(e.to_string())),
                };
                let _ = stream.set_nonblocking(false);
                let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
                let mut line = String::new();
                let _ = BufReader::new(&stream).read_line(&mut line);
                match youtube::parse_redirect(&line) {
                    // A stray request (favicon, port scan): wait for the real one.
                    Err(e) if e == "no_code" => answer(&stream, "404 Not Found", "", ""),
                    Err(e) => {
                        answer(&stream, "200 OK", "Anmeldung abgebrochen.", "Sign-in was cancelled.");
                        return Err(Error::Other(if e == "access_denied" { "cancelled".into() } else { format!("signInFailed: {e}") }));
                    }
                    Ok((_, got)) if got != state => {
                        answer(&stream, "400 Bad Request", "Ungültige Antwort.", "Invalid response.");
                        return Err(Error::Other("signInFailed: state".into()));
                    }
                    Ok((code, _)) => {
                        let r = oauth.exchange_code(&code, &pkce.verifier, &redirect);
                        match &r {
                            Ok(_) => answer(
                                &stream,
                                "200 OK",
                                "Angemeldet. Du kannst dieses Fenster schließen.",
                                "Signed in. You can close this window.",
                            ),
                            Err(_) => answer(&stream, "200 OK", "Anmeldung fehlgeschlagen.", "Sign-in failed."),
                        }
                        return Ok(r?);
                    }
                }
            }
        }
    }
}

#[cfg(target_os = "android")]
pub struct PlayServicesAuth<R: tauri::Runtime> {
    pub handle: tauri::plugin::PluginHandle<R>,
}

#[cfg(target_os = "android")]
impl<R: tauri::Runtime> PlayServicesAuth<R> {
    fn authorize(&self, interactive: bool) -> Result<Tokens> {
        #[derive(Deserialize)]
        #[serde(rename_all = "camelCase")]
        struct T {
            access_token: String,
        }
        match self.handle.run_mobile_plugin::<T>("youtubeAuthorize", serde_json::json!({ "interactive": interactive })) {
            Ok(t) => Ok(Tokens {
                access_token: t.access_token,
                // Play services tokens last an hour; ask again a little earlier.
                expires_at: now_ms() + 50 * 60 * 1000,
                refresh_token: None,
                scope: musiccore_core::youtube::SCOPE.into(),
            }),
            Err(e) => {
                let m = e.to_string();
                Err(if m.contains("needsConsent") {
                    auth("expired")
                } else if m.contains("cancelled") {
                    Error::Other("cancelled".into())
                } else if m.contains("scopeDenied") {
                    auth("scopeDenied")
                } else {
                    Error::Other(format!("signInFailed: {m}"))
                })
            }
        }
    }
}

#[cfg(target_os = "android")]
impl<R: tauri::Runtime> Authorizer for PlayServicesAuth<R> {
    fn configured(&self) -> bool {
        true
    }
    fn sign_in(&self, _cancel: &AtomicBool) -> Result<Tokens> {
        self.authorize(true)
    }
    fn silent(&self, _refresh_token: Option<&str>) -> Result<Tokens> {
        self.authorize(false)
    }
    fn uses_refresh_token(&self) -> bool {
        false
    }
    fn forget(&self, access_token: &str) {
        let _ = self.handle.run_mobile_plugin::<serde_json::Value>("youtubeClearToken", serde_json::json!({ "token": access_token }));
    }
    fn platform_secure(&self) -> bool {
        true
    }
}

/// No YouTube sign-in on this platform.
#[cfg(target_os = "ios")]
pub struct Unsupported;

#[cfg(target_os = "ios")]
impl Authorizer for Unsupported {
    fn configured(&self) -> bool {
        false
    }
    fn sign_in(&self, _: &AtomicBool) -> Result<Tokens> {
        Err(Error::Other("youtubeNotConfigured".into()))
    }
    fn silent(&self, _: Option<&str>) -> Result<Tokens> {
        Err(auth("signedOut"))
    }
    fn uses_refresh_token(&self) -> bool {
        false
    }
}

// --------------------------------------------------------------- session

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
struct Saved {
    signed_in: bool,
    /// Google ended the grant (revoked, or 7 days passed while the Google app is in "Testing").
    expired: bool,
    channel: String,
    channel_at: i64,
    last_sync: i64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct YtStatus {
    pub configured: bool,
    pub signed_in: bool,
    /// Was signed in, Google needs the user to sign in again.
    pub expired: bool,
    pub channel: Option<String>,
    pub last_sync: i64,
    /// The sign-in is kept by the system (Credential Manager / Google Play services).
    pub secure_storage: bool,
    pub signing_in: bool,
    /// The user can enter their own Google client here (desktop).
    pub can_set_client: bool,
    /// A client the user entered is in use.
    pub custom_client: bool,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncReport {
    pub playlists: u32,
    pub videos: u32,
    /// Videos no longer on YouTube, or older than 30 days without a refresh.
    pub removed: u32,
}

pub struct YouTubeSession {
    pub ep: Endpoints,
    auth: Box<dyn Authorizer>,
    store: Box<dyn SecretStore>,
    tokens: Mutex<Option<Tokens>>,
    signing_in: Mutex<Option<Arc<AtomicBool>>>,
    sync: Mutex<()>,
}

impl YouTubeSession {
    pub fn new(ep: Endpoints, auth: Box<dyn Authorizer>, store: Box<dyn SecretStore>) -> Self {
        Self { ep, auth, store, tokens: Mutex::new(None), signing_in: Mutex::new(None), sync: Mutex::new(()) }
    }

    fn saved(lib: &Mutex<Library>) -> Saved {
        lock(lib).get_setting(SETTINGS_KEY).unwrap_or_default()
    }

    fn save(lib: &Mutex<Library>, s: &Saved) {
        let _ = lock(lib).set_setting(SETTINGS_KEY, s);
    }

    fn has_grant(&self) -> bool {
        !self.auth.uses_refresh_token()
            || lock(&self.tokens).as_ref().is_some_and(|t| t.refresh_token.is_some())
            || self.store.get().is_some()
    }

    pub fn status(&self, lib: &Mutex<Library>) -> YtStatus {
        let s = Self::saved(lib);
        let fresh = now_ms() - s.channel_at < MAX_AGE_MS;
        YtStatus {
            configured: self.auth.configured(),
            signed_in: s.signed_in && !s.expired && self.has_grant(),
            expired: s.expired,
            channel: (fresh && !s.channel.is_empty()).then_some(s.channel),
            last_sync: s.last_sync,
            secure_storage: self.store.secure() || self.auth.platform_secure(),
            signing_in: lock(&self.signing_in).is_some(),
            can_set_client: self.auth.accepts_client(),
            custom_client: self.auth.custom_client(),
        }
    }

    /// Interactive sign-in; the playlists are loaded right after by the caller.
    pub fn sign_in(&self, lib: &Mutex<Library>) -> Result<()> {
        let cancel = Arc::new(AtomicBool::new(false));
        {
            let mut g = lock(&self.signing_in);
            if let Some(old) = g.replace(cancel.clone()) {
                old.store(true, Ordering::Relaxed);
            }
        }
        let r = self.auth.sign_in(&cancel);
        {
            let mut g = lock(&self.signing_in);
            if g.as_ref().is_some_and(|c| Arc::ptr_eq(c, &cancel)) {
                *g = None;
            }
        }
        let t = r?;
        if let Some(rt) = &t.refresh_token {
            if let Err(e) = self.store.set(rt) {
                eprintln!("musiccore: {e}; the sign-in is kept until the app closes");
            }
        }
        *lock(&self.tokens) = Some(t);
        let mut s = Self::saved(lib);
        s.signed_in = true;
        s.expired = false;
        Self::save(lib, &s);
        Ok(())
    }

    pub fn cancel_sign_in(&self) {
        if let Some(c) = lock(&self.signing_in).take() {
            c.store(true, Ordering::Relaxed);
        }
    }

    /// A valid access token, refreshed when needed.
    fn access_token(&self, lib: &Mutex<Library>) -> Result<String> {
        let cached = lock(&self.tokens).clone();
        if let Some(t) = &cached {
            if t.expires_at > now_ms() {
                return Ok(t.access_token.clone());
            }
        }
        if !Self::saved(lib).signed_in {
            return Err(auth("signedOut"));
        }
        let refresh = cached.and_then(|t| t.refresh_token).or_else(|| self.store.get());
        match self.auth.silent(refresh.as_deref()) {
            Ok(t) => {
                let a = t.access_token.clone();
                *lock(&self.tokens) = Some(t);
                Ok(a)
            }
            Err(e) if matches!(auth_code(&e), Some("invalid_grant" | "expired")) => {
                // Google ended the grant. The data stays until the 30-day rule removes it.
                self.store.delete();
                *lock(&self.tokens) = None;
                let mut s = Self::saved(lib);
                s.expired = true;
                Self::save(lib, &s);
                Err(auth("expired"))
            }
            Err(e) => Err(e),
        }
    }

    /// Runs an API call with a fresh token; on "unauthorized" gets a new token once more.
    fn call<T>(&self, lib: &Mutex<Library>, f: impl Fn(&str) -> musiccore_core::Result<T>) -> Result<T> {
        let tok = self.access_token(lib)?;
        match f(&tok) {
            Err(musiccore_core::Error::Auth(_)) => {
                self.auth.forget(&tok);
                if let Some(t) = lock(&self.tokens).as_mut() {
                    t.expires_at = 0;
                }
                let tok = self.access_token(lib)?;
                Ok(f(&tok)?)
            }
            r => Ok(r?),
        }
    }

    /// Brings the stored playlists and videos up to date with YouTube.
    /// `force`: reload every playlist's videos (otherwise only those older than 6 hours).
    pub fn sync(&self, lib: &Mutex<Library>, force: bool) -> Result<SyncReport> {
        let _one_at_a_time = lock(&self.sync);
        let yt = YouTube::new(&self.ep);
        let mut report = SyncReport::default();

        let channel = self.call(lib, |t| yt.channel(t))?;
        let lists = self.call(lib, |t| yt.playlists(t))?;
        lock(lib).yt_set_playlists(&lists, channel.likes.as_deref())?;
        report.playlists = lists.len() as u32 + channel.likes.is_some() as u32;

        let stale = lock(lib).yt_stale_playlists(if force { -1 } else { ITEMS_MAX_AGE_MS })?;
        for id in stale {
            match self.call(lib, |t| yt.playlist_items(t, &id)) {
                Ok(items) => lock(lib).yt_set_items(&id, &items)?,
                // Removed meanwhile, or "Liked videos" switched to private by YouTube.
                Err(Error::Core(musiccore_core::Error::Other(m))) if m == "notFound" => {}
                Err(e) => return Err(e),
            }
        }

        // Lengths and "may be embedded" for new videos, and the 30-day refresh for all others.
        let ids = lock(lib).yt_stale_videos(REFRESH_AFTER_MS)?;
        let found = self.call(lib, |t| yt.videos(t, &ids))?;
        let gone: Vec<String> = ids.iter().filter(|id| !found.iter().any(|v| &v.video_id == *id)).cloned().collect();
        report.videos = found.len() as u32;
        {
            let mut l = lock(lib);
            l.yt_put_videos(&found)?;
            report.removed = l.yt_delete_videos(&gone)?;
            report.removed += l.yt_purge()?;
        }

        let mut s = Self::saved(lib);
        s.channel = channel.title;
        s.channel_at = now_ms();
        s.last_sync = now_ms();
        Self::save(lib, &s);
        Ok(report)
    }

    /// Loads one playlist's videos now (first time it is opened).
    pub fn load_playlist(&self, lib: &Mutex<Library>, id: &str) -> Result<()> {
        let yt = YouTube::new(&self.ep);
        let items = self.call(lib, |t| yt.playlist_items(t, id))?;
        lock(lib).yt_set_items(id, &items)?;
        let ids: Vec<String> = items.items.iter().map(|i| i.video_id.clone()).collect();
        let found = self.call(lib, |t| yt.videos(t, &ids))?;
        lock(lib).yt_put_videos(&found)?;
        Ok(())
    }

    /// Disconnect: revoke the grant at Google and delete everything YouTube from the library
    /// (the YouTube API policies ask for both). Local songs and playlists are kept.
    /// At start: use the Google client the user entered earlier, if any.
    pub fn load_client(&self, lib: &Mutex<Library>) {
        if let Some(c) = lock(lib).get_setting::<UserClient>(CLIENT_KEY) {
            self.auth.set_client(Some(OAuth::new(self.ep.clone(), &c.id, c.secret.as_deref())));
        }
    }

    /// Uses the user's own Google client (desktop), or forgets it with `None`. Changing the
    /// client ends the current sign-in: its tokens belong to the old client.
    pub fn set_client(&self, lib: &Mutex<Library>, client: Option<(String, Option<String>)>) -> Result<()> {
        if !self.auth.accepts_client() {
            return Err(Error::Other("notSupported".into()));
        }
        let new = match client {
            Some((id, secret)) => {
                let id = id.trim().to_string();
                let secret = secret.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
                if !valid_client_id(&id) {
                    return Err(Error::Other("badClientId".into()));
                }
                if secret.as_deref().is_some_and(|s| !valid_client_secret(s)) {
                    return Err(Error::Other("badClientSecret".into()));
                }
                Some(UserClient { id, secret })
            }
            None => None,
        };
        let old = lock(lib).get_setting::<UserClient>(CLIENT_KEY);
        if old.as_ref().map(|c| &c.id) != new.as_ref().map(|c| &c.id) && Self::saved(lib).signed_in {
            self.sign_out(lib)?;
        }
        lock(lib).set_setting(CLIENT_KEY, &new)?;
        self.auth.set_client(new.map(|c| OAuth::new(self.ep.clone(), &c.id, c.secret.as_deref())));
        Ok(())
    }

    /// Videos on YouTube for a search (needs the sign-in; costs 101 of the 10 000 daily
    /// quota units of the user's Google project).
    pub fn search(&self, lib: &Mutex<Library>, query: &str) -> Result<Vec<musiccore_core::youtube::YtVideo>> {
        let q = query.trim();
        if q.is_empty() {
            return Ok(Vec::new());
        }
        let api = musiccore_core::youtube::YouTube::new(&self.ep);
        self.call(lib, |tok| api.search(tok, q, 20))
    }

    pub fn sign_out(&self, lib: &Mutex<Library>) -> Result<()> {
        self.cancel_sign_in();
        let tokens = lock(&self.tokens).take();
        let refresh = tokens.as_ref().and_then(|t| t.refresh_token.clone()).or_else(|| self.store.get());
        let access = tokens.map(|t| t.access_token).or_else(|| {
            // Android: ask Play services for the current token so it can be revoked.
            (!self.auth.uses_refresh_token()).then(|| self.auth.silent(None).ok().map(|t| t.access_token)).flatten()
        });
        // Revoking either token ends the whole grant.
        if let Some(t) = refresh.as_ref().or(access.as_ref()) {
            if let Err(e) = musiccore_core::youtube::revoke_token(&self.ep, t) {
                eprintln!("musiccore: could not revoke at Google ({e}); revoke at myaccount.google.com/permissions");
            }
        }
        if let Some(a) = &access {
            self.auth.forget(a);
        }
        self.store.delete();
        lock(lib).yt_clear_all()?;
        Self::save(lib, &Saved::default());
        Ok(())
    }

    /// At start: drop data past the 30-day limit (works offline).
    pub fn maintain(lib: &Mutex<Library>) {
        let _ = lock(lib).yt_purge();
        let mut s = Self::saved(lib);
        if s.channel_at > 0 && now_ms() - s.channel_at >= MAX_AGE_MS {
            s.channel.clear();
            s.channel_at = 0;
            Self::save(lib, &s);
        }
    }

    /// Signed in and not synced for a day: worth a quiet sync in the background.
    pub fn wants_background_sync(&self, lib: &Mutex<Library>) -> bool {
        let s = Self::saved(lib);
        s.signed_in && !s.expired && self.auth.configured() && self.has_grant() && now_ms() - s.last_sync > 24 * 3600 * 1000
    }
}

#[cfg(test)]
mod link_tests {
    use super::external_link_allowed as ok;

    #[test]
    fn only_known_https_hosts() {
        assert!(ok("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
        assert!(ok("https://policies.google.com/privacy"));
        assert!(ok("https://www.youtube.com/t/terms"));
        assert!(!ok("http://www.youtube.com/"));
        assert!(!ok("https://www.youtube.com.evil.example/"));
        assert!(!ok("https://user@www.youtube.com/"));
        assert!(!ok("https://www.youtube.com:444/"));
        assert!(!ok("https://www.youtube.com/a b"));
        assert!(!ok("file:///etc/passwd"));
        assert!(!ok("https://evil.example/?u=https://www.youtube.com"));
    }
}

#[cfg(all(test, desktop))]
mod tests {
    use std::time::Duration;

    use crate::secrets::MemoryStore;

    use super::loopback::LoopbackAuth;
    use super::*;
    use musiccore_core::youtube::{OAuth, SCOPE};

    /// Fake Google: token endpoint, revoke, and a small YouTube API.
    fn fake_google() -> (String, Arc<Mutex<Vec<String>>>) {
        use std::io::{BufRead, BufReader, Read, Write};
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", l.local_addr().unwrap());
        let log = Arc::new(Mutex::new(Vec::new()));
        let log2 = log.clone();
        std::thread::spawn(move || {
            let mut refreshes = 0;
            for s in l.incoming() {
                let Ok(mut s) = s else { continue };
                let mut r = BufReader::new(s.try_clone().unwrap());
                let mut first = String::new();
                r.read_line(&mut first).unwrap();
                let mut len = 0;
                loop {
                    let mut h = String::new();
                    r.read_line(&mut h).unwrap();
                    if h == "\r\n" || h.is_empty() {
                        break;
                    }
                    if let Some(v) = h.to_ascii_lowercase().strip_prefix("content-length:") {
                        len = v.trim().parse().unwrap();
                    }
                }
                let mut b = vec![0; len];
                r.read_exact(&mut b).unwrap();
                let body = String::from_utf8_lossy(&b).to_string();
                log2.lock().unwrap().push(format!("{} {body}", first.trim()));
                let path = first.split_whitespace().nth(1).unwrap_or("");
                let (status, reply) = if path == "/token" && body.contains("grant_type=authorization_code") {
                    (200, format!(r#"{{"access_token":"at0","expires_in":3600,"refresh_token":"rt0","scope":"{SCOPE}"}}"#))
                } else if path == "/token" {
                    refreshes += 1;
                    if refreshes == 1 {
                        (200, format!(r#"{{"access_token":"at1","expires_in":3600,"scope":"{SCOPE}"}}"#))
                    } else {
                        (400, r#"{"error":"invalid_grant"}"#.to_string())
                    }
                } else if path == "/revoke" {
                    (200, "{}".into())
                } else if path.starts_with("/youtube/v3/channels") {
                    (200, r#"{"items":[{"snippet":{"title":"Test Channel"},"contentDetails":{"relatedPlaylists":{"likes":"LL"}}}]}"#.into())
                } else if path.starts_with("/youtube/v3/playlists") {
                    (200, r#"{"items":[{"id":"PL1","snippet":{"title":"Focus"},"contentDetails":{"itemCount":1}}]}"#.into())
                } else if path.starts_with("/youtube/v3/playlistItems") && path.contains("playlistId=LL") {
                    (404, r#"{"error":{"errors":[{"reason":"playlistNotFound"}]}}"#.into())
                } else if path.starts_with("/youtube/v3/playlistItems") {
                    (
                        200,
                        r#"{"items":[{"snippet":{"title":"Aurora Fields - Slow Rise","videoOwnerChannelTitle":"Aurora Fields"},
                            "contentDetails":{"videoId":"aaaaaaaaaaa"},"status":{"privacyStatus":"public"}}]}"#
                            .into(),
                    )
                } else if path.starts_with("/youtube/v3/search") {
                    // The second video no longer exists: `videos` will not list it.
                    (200, r#"{"items":[{"id":{"videoId":"aaaaaaaaaaa"}},{"id":{"videoId":"bbbbbbbbbbb"}},{"id":{"kind":"channel"}}]}"#.into())
                } else if path.starts_with("/youtube/v3/videos") {
                    (
                        200,
                        r#"{"items":[{"id":"aaaaaaaaaaa","snippet":{"title":"Aurora Fields - Slow Rise","channelTitle":"Aurora Fields"},
                            "contentDetails":{"duration":"PT2M50S"},"status":{"embeddable":true}}]}"#
                            .into(),
                    )
                } else {
                    (404, "{}".into())
                };
                let _ = write!(
                    s,
                    "HTTP/1.1 {status} X\r\ncontent-type: application/json\r\ncontent-length: {}\r\nconnection: close\r\n\r\n{reply}",
                    reply.len()
                );
            }
        });
        (base, log)
    }

    /// Plays the browser: follows the sign-in URL's redirect with a code, like Google would.
    fn fake_browser(answer: &'static str) -> loopback::Opener {
        Box::new(move |url: &str| {
            let q: std::collections::HashMap<String, String> = url
                .split_once('?')
                .unwrap()
                .1
                .split('&')
                .map(|kv| {
                    let (k, v) = kv.split_once('=').unwrap();
                    (k.to_string(), v.replace("%3A", ":").replace("%2F", "/"))
                })
                .collect();
            let target = format!("{}/?{answer}&state={}", q["redirect_uri"], q["state"]);
            std::thread::spawn(move || {
                let _ = ureq::get(&target).call();
            });
            Ok(())
        })
    }

    fn session(base: &str, answer: &'static str) -> YouTubeSession {
        let ep = Endpoints::local(base);
        let auth = LoopbackAuth {
            oauth: Some(OAuth::new(ep.clone(), "cid", None)),
            user: Default::default(),
            opener: fake_browser(answer),
            timeout: Duration::from_secs(10),
        };
        YouTubeSession::new(ep, Box::new(auth), Box::new(MemoryStore::default()))
    }

    #[test]
    fn search_and_own_client() {
        let (base, log) = fake_google();
        let lib = Mutex::new(Library::open_in_memory().unwrap());
        let s = session(&base, "code=c0de");
        assert!(s.search(&lib, "aurora").is_err(), "needs the sign-in");
        s.sign_in(&lib).unwrap();
        assert!(s.search(&lib, "  ").unwrap().is_empty());
        let found = s.search(&lib, "aurora fields").unwrap();
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].video_id, "aaaaaaaaaaa");
        assert_eq!(found[0].duration_ms, 170_000);
        assert!(log.lock().unwrap().iter().any(|l| l.contains("/youtube/v3/search?") && l.contains("q=aurora%20fields")));

        let st = s.status(&lib);
        assert!(st.can_set_client && !st.custom_client);
        assert_eq!(s.set_client(&lib, Some(("nope".into(), None))).unwrap_err().to_string(), "badClientId");
        let id = "123-abc_DEF.apps.googleusercontent.com";
        assert!(s.set_client(&lib, Some((id.into(), Some("bad secret".into())))).is_err());
        // A new client ends the sign-in made with the old one.
        s.set_client(&lib, Some((format!(" {id} "), Some("GOCSPX-x_1".into())))).unwrap();
        let st = s.status(&lib);
        assert!(st.custom_client && st.configured && !st.signed_in);
        // Kept for the next start.
        let s2 = session(&base, "code=c0de");
        s2.load_client(&lib);
        assert!(s2.status(&lib).custom_client);
        s2.set_client(&lib, None).unwrap();
        assert!(!s2.status(&lib).custom_client);
    }

    #[test]
    fn sign_in_sync_expire_and_sign_out() {
        let (base, log) = fake_google();
        let lib = Mutex::new(Library::open_in_memory().unwrap());
        let s = session(&base, "code=c0de");
        assert!(!s.status(&lib).signed_in);
        s.sign_in(&lib).unwrap();
        let st = s.status(&lib);
        assert!(st.signed_in && !st.expired && !st.secure_storage);

        let r = s.sync(&lib, true).unwrap();
        assert_eq!((r.playlists, r.videos, r.removed), (2, 1, 0));
        assert_eq!(s.status(&lib).channel.as_deref(), Some("Test Channel"));
        let tracks = lib.lock().unwrap().yt_playlist_tracks("PL1").unwrap();
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].duration_ms, 170_000);

        // The access token runs out: refreshed with the stored refresh token…
        s.tokens.lock().unwrap().as_mut().unwrap().expires_at = 0;
        s.sync(&lib, false).unwrap();
        // …until Google refuses it (revoked, or the 7-day "Testing" limit).
        s.tokens.lock().unwrap().as_mut().unwrap().expires_at = 0;
        assert_eq!(auth_code(&s.sync(&lib, false).unwrap_err()), Some("expired"));
        let st = s.status(&lib);
        assert!(!st.signed_in && st.expired);
        // The data stays until the 30-day rule or a disconnect removes it.
        assert_eq!(lib.lock().unwrap().yt_playlist_tracks("PL1").unwrap().len(), 1);
        // Nothing left to revoke now; sign in again so disconnecting has a grant to end.
        s.sign_in(&lib).unwrap();
        assert!(s.status(&lib).signed_in && !s.status(&lib).expired);

        s.sign_out(&lib).unwrap();
        assert!(lib.lock().unwrap().yt_playlists().unwrap().is_empty());
        let st = s.status(&lib);
        assert!(!st.signed_in && !st.expired && st.channel.is_none());

        let log = log.lock().unwrap();
        let exchange = log.iter().find(|l| l.contains("grant_type=authorization_code")).unwrap();
        assert!(exchange.contains("code=c0de") && exchange.contains("code_verifier="), "{exchange}");
        assert!(log.iter().any(|l| l.starts_with("POST /revoke") && l.contains("token=rt0")), "{log:?}");
    }

    #[test]
    fn cancelled_or_refused_sign_in() {
        let (base, _) = fake_google();
        let lib = Mutex::new(Library::open_in_memory().unwrap());
        let s = session(&base, "error=access_denied");
        assert_eq!(s.sign_in(&lib).unwrap_err().to_string(), "cancelled");
        assert!(!s.status(&lib).signed_in);

        // Nobody answers: cancel from another thread.
        let s = Arc::new(YouTubeSession::new(
            Endpoints::local(&base),
            Box::new(LoopbackAuth {
                oauth: Some(OAuth::new(Endpoints::local(&base), "cid", None)),
                user: Default::default(),
                opener: Box::new(|_| Ok(())),
                timeout: Duration::from_secs(30),
            }),
            Box::new(MemoryStore::default()),
        ));
        let s2 = s.clone();
        std::thread::spawn(move || {
            std::thread::sleep(Duration::from_millis(300));
            s2.cancel_sign_in();
        });
        let t = std::time::Instant::now();
        assert_eq!(s.sign_in(&lib).unwrap_err().to_string(), "cancelled");
        assert!(t.elapsed() < Duration::from_secs(5));

        let none = YouTubeSession::new(
            Endpoints::local(&base),
            Box::new(LoopbackAuth { oauth: None, user: Default::default(), opener: Box::new(|_| Ok(())), timeout: Duration::from_secs(1) }),
            Box::new(MemoryStore::default()),
        );
        assert!(!none.status(&lib).configured);
        assert_eq!(none.sign_in(&lib).unwrap_err().to_string(), "youtubeNotConfigured");
    }
}
