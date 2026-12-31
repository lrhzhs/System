# What FocusForest needs to change to host MusicCore

For the order of the steps, a flag-based rollout and how to undo it, see [MIGRATION.md](MIGRATION.md).

For the FocusForest owner. These are all the changes needed so FocusForest can
load MusicCore (Phase 2: local library, queue, tags; Phase 3: lyrics; Phase 4:
YouTube, see §5). Nothing in FocusForest is removed: the old YouTube `VideoPanel`
stays until you switch it off.

MusicCore lives in `musiccore/` of `github.com/lrhzhs/System`. It comes in two parts:

| Part | What it is | Where FocusForest uses it |
| --- | --- | --- |
| `tauri-plugin-musiccore` | Rust Tauri 2 plugin: library database, scanner, audio engine, media keys | `src-tauri` |
| `musiccore` (TypeScript) | `MusicPanel` React component and a typed client (`getMusicCore()`) | `src` |

Line numbers below refer to the FocusForest copy we received.

---

## 1. Rust side (`src-tauri`)

### 1.1 `src-tauri/Cargo.toml`: add the plugin

```toml
[dependencies]
tauri-plugin-musiccore = { git = "https://github.com/lrhzhs/System", branch = "claude/musiccore-architecture-inspection-dg0bcs" }
```

Later, pin it to a tag or commit (`rev = "…"`) instead of a branch.

For local development with both repos next to each other, use a path instead:
`tauri-plugin-musiccore = { path = "../../System/musiccore/crates/tauri-plugin-musiccore" }`.

### 1.2 `src-tauri/src/lib.rs`: register the plugin

Add it next to the other `.plugin(...)` calls (around line 59):

```rust
.plugin(tauri_plugin_musiccore::Builder::new().display_name("FocusForest").build())
```

- `display_name` is the name Windows shows in the media overlay (volume flyout and lock screen).
- The plugin expects the main window label `"main"`. FocusForest's main window has no label, so it is already `"main"`. If that changes, use `.window_label("…")`.

### 1.3 `src-tauri/capabilities/default.json`: allow its commands

Add one entry to `"permissions"`:

```json
"musiccore:default"
```

It only needs to cover the `"main"` window. The mini/widget/popup windows do not need it.

### 1.4 Nothing else on Rust

- No new Tauri features are needed.
- The plugin creates its own files:
  - `<app data>/musiccore/library.db`
  - `<app cache>/musiccore/covers/`
- It serves cover images on its own URL scheme (`musiccore`). FocusForest's CSP is `null`, so nothing blocks it.
- If you ever turn on a CSP, add `http://musiccore.localhost musiccore:` to `img-src`.

---

## 2. Frontend side (`src`, `package.json`, `vite.config.ts`)

### 2.1 Get the package

npm can't install a sub-folder of a git repo, so clone `lrhzhs/System` next to FocusForest and link it:

```
npm install ../System/musiccore      # adds "musiccore": "file:../System/musiccore"
```

MusicCore uses FocusForest's own `react`, `react-dom` and `@tauri-apps/api` (peer dependencies). It brings no new runtime libraries.

### 2.2 `vite.config.ts`

The package is a symlink to TypeScript source outside the project, so Vite needs two settings:

```ts
export default defineConfig({
  plugins: [react()],
  clearScreen: false,
  server: { port: 1420, strictPort: true, fs: { allow: [".", "../System/musiccore"] } },
  resolve: { dedupe: ["react", "react-dom", "@tauri-apps/api"] },
});
```

`dedupe` is required. Without it, two copies of React end up in the bundle and hooks crash.

### 2.3 Show the panel

`src/App.tsx` line 2241 currently renders the YouTube panel:

```tsx
<VideoPanel visible={view === "video"} wantPlay={wantMusic} />
```

Put MusicCore behind a flag next to it. Both stay available while testing:

```tsx
import { MusicPanel } from "musiccore";
import "musiccore/styles.css";
import { getLang } from "./i18n";

const USE_MUSICCORE = true; // later: a setting

{USE_MUSICCORE ? (
  view === "video" && (
    <div className="musiccore-host">
      <MusicPanel lang={getLang()} />
    </div>
  )
) : (
  <VideoPanel visible={view === "video"} wantPlay={wantMusic} />
)}
```

```css
/* styles.css: the panel fills the area it is given */
.musiccore-host { height: 100%; min-height: 0; display: flex; flex-direction: column; }
```

Notes:

- **Playback keeps running when the panel is hidden or unmounted.** It runs in Rust or the Android service, not in the page. So rendering the panel only while `view === "video"` is fine and saves memory.
- **`lang`**: pass FocusForest's language. MusicCore then hides its own language switch.
- **Translation**: MusicCore marks its root `translate="no"`, so FocusForest's translation observer (`startTranslation` in `src/i18n.ts`) leaves it alone. MusicCore has its own German and English texts.
- **Colours**: MusicCore reads FocusForest's CSS variables (`--bg`, `--panel`, `--accent`, `--text`, `--border`, …), so it follows the dark and light themes automatically.

### 2.4 Focus timer → focus mode (Phase 6)

FocusForest only *reports* its timer; what the music does is a MusicCore setting
(Settings → Focus mode, one rule per session type: play a playlist, keep playing, play quieter, pause, do nothing).
Add one hook call in `App` (the component that owns `timer`, `tasks` and `settings`), next to `wantMusic` (line 1721):

```tsx
import { useFocusSession } from "musiccore";

useFocusSession(
  timer && {
    mode: timer.mode,                                   // "focus" | "review" | "break"
    paused: timer.pausedAt !== null,
    key: timer.startedAt,                               // a new round of the same type counts as a new session
    long: timer.mode === "break" && settings.longBreakMin > settings.breakMin
      && timer.durationMs >= settings.longBreakMin * 60_000,
    label: tasks.find((t) => t.id === timer.taskId)?.title ?? null,
  },
);
```

That is all. The hook turns changes of `timer` into the calls `focusSessionStart`, `focusSessionPause`,
`focusSessionResume` and `focusSessionEnd` (when `timer` becomes `null`). It must live in a component that stays
mounted (`App`), not in the music view. Outside React, use `createFocusBridge(mc).update(sameObject)`.

Defaults, which the user can change: focus → play (the playlist chosen for focus, or the last one used in focus),
review → keep playing, short and long break → fade out and pause. Volume changes fade (1.5 s). MusicCore remembers the last
playlist per session type; the user's own volume changes are respected. With focus mode switched off, the
timer does not touch the music.

When MusicCore replaces `VideoPanel`, remove `wantPlay={wantMusic}` with it: both must not steer music at the same time
(see `docs/MIGRATION.md`).

To react to the music in FocusForest, use the client's events:

```ts
mc.on("trackChanged", e => …)
mc.on("paused", …)
mc.on("ended", …)
mc.on("focus", status => …)   // session, playlist, lowered
```

The interface is versioned: check `isCompatible("1.4.0", (await mc.info()).apiVersion)`.
Phase 3 raised it to 1.1.0 (lyrics, recognition), Phase 4 to 1.2.0 (YouTube), Phase 5 to 1.3.0 (sync), Phase 6 to 1.4.0
(focus mode). Only additions, so code written for 1.0.0 keeps working.

---

## 3. Android (`src-tauri/gen/android`)

The plugin's own manifest is merged in automatically. It adds:

- the `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` permissions
- the foreground-service media-playback permissions
- `WAKE_LOCK`
- `INTERNET` (Phase 3: LRCLIB lyrics and AcoustID recognition; Phase 4: YouTube; FocusForest already uses the network for Nextcloud and YouTube)
- Phase 4: the `com.google.android.gms:play-services-auth` library (Google sign-in). The phone needs Google Play services for YouTube; everything else works without it.
- the playback service

There is **one manual change**, for Android 10 phones only. In `app/src/main/AndroidManifest.xml`, add this attribute to `<application>`:

```xml
android:requestLegacyExternalStorage="true"
```

Without it, Android 10 can't open music files by path. Android 9 and older, and 11 and newer, don't need it.

- After adding the plugin, run `npm run tauri android build` once, so the Gradle project picks up the new module.
- The music permission is requested inside MusicCore (Settings → Music folders), not at app start.

---

## 4. Windows

No changes. Media keys and the Windows media overlay (SMTC) work through the main window. The audio output is the system default device.

---

## 5. YouTube (Phase 4)

### 5.1 Google Cloud project (once, by the FocusForest owner)

MusicCore reads the user's YouTube playlists with the YouTube Data API. Google needs to know the app:

1. In the Google Cloud console, create a project (for example "FocusForest").
2. **APIs & Services → Library**: enable **YouTube Data API v3**.
3. **OAuth consent screen** (Google Auth Platform): user type *External*; app name, support e-mail, and the
   **privacy policy URL** (publish `musiccore/docs/PRIVACY.md` after filling in the contact; see §5.6).
   Add the scope `https://www.googleapis.com/auth/youtube.readonly`. Nothing else.
4. **Clients → Create client → Desktop app.** You get a client ID and a client secret. Google treats a desktop
   app's secret as not confidential, but keep it out of git anyway.
5. **Clients → Create client → Android**: package name of the FocusForest Android app and the **SHA-1** of the
   signing certificate. Add one client for the debug key and one for the release key (with Play App Signing,
   the SHA-1 from Play Console → App integrity). The Android app needs no client ID in code.

**Testing vs. published**: while the consent screen is in *Testing*, only the test users you list (up to 100)
can sign in, and Google ends their sign-in after **7 days** (MusicCore then shows "Please connect again").
`youtube.readonly` is a *sensitive* scope: to publish the app for everyone, Google has to verify it
(privacy policy, a short video of the sign-in, domain verification). Plan a few weeks for that.

### 5.2 Build settings

Set these when building the Windows (desktop) release. They can also be set at run time.

```
MUSICCORE_GOOGLE_CLIENT_ID=<desktop client id>.apps.googleusercontent.com
MUSICCORE_GOOGLE_CLIENT_SECRET=<desktop client secret>
```

Without them, the YouTube tab says that YouTube is not set up; everything else works. Do not commit them.
For a CI build, store them as CI secrets.

### 5.3 Where the YouTube player appears

YouTube only allows its videos in the official player, **visible**, at least 200×200 px, and not in the
background. `<MusicPanel>` contains this player (`<YouTubeDock>`) above the player bar while a video plays.

- With the setup from §2.3 (panel shown only while `view === "video"`), switching to another view unmounts the
  panel: **a playing YouTube video pauses**, and when the queue reaches a video while no player is shown, it skips
  to the next local song. Local songs keep playing as before.
- If videos should keep playing while the user looks at the timer, mount exactly one dock somewhere that stays
  visible (for example under the timer) and tell the panel not to show its own:

```tsx
import { MusicPanel, YouTubeDock } from "musiccore";

<YouTubeDock lang={getLang()} />            {/* always mounted, visible; renders nothing for local songs */}
<MusicPanel lang={getLang()} youtubeDock={false} />
```

Minimised or hidden windows pause videos either way.

### 5.4 Content Security Policy

FocusForest has `"csp": null`, so nothing to do. If you add a CSP later, it needs
`frame-src https://www.youtube-nocookie.com` and `img-src https://i.ytimg.com https://*.ytimg.com`
(plus MusicCore's `http://musiccore.localhost musiccore:` for covers).

### 5.5 Quota

The YouTube Data API allows **10,000 units per day per Google project**, shared by all users of the app.
A sync costs about 1 unit per 50 playlists or videos (a user with 20 playlists of 100 videos each: about 80 units).
MusicCore syncs at most once a day in the background, and on "Refresh". If many people use FocusForest, ask
Google for more quota (needs the app to pass an audit). When the quota is used up, users see a message and
their saved playlists stay.

### 5.6 Privacy policy and terms

Google requires a privacy policy for the consent screen, and the YouTube API Services terms require that the app
links the YouTube Terms of Service and the Google Privacy Policy and lets users revoke access. MusicCore shows
these links on the YouTube tab and in its settings. `musiccore/docs/PRIVACY.md` is a draft: fill in who runs the
app and a contact address, check it (it is not legal advice), and publish it at a public URL.

---

## 6. Nextcloud sync (Phase 5)

MusicCore syncs through the same Nextcloud account as FocusForest. It does not touch `focusforest-sync.json`; its files
live in the folder `musiccore/` next to it. FocusForest only has to hand over the account.

### 6.1 Pass the account to MusicCore

Where FocusForest saves its sync settings (`setSyncCfg` in `App.tsx`, config `ff.sync`), add:

```ts
import { getMusicCore } from "musiccore";

// After the user saved working sync settings (and once at start if sync is enabled):
if (cfg.enabled && cfg.url && cfg.user && cfg.password) {
  getMusicCore().syncSetAccount(cfg.url, cfg.user, cfg.password).catch(() => {
    /* wrong password or offline: MusicCore shows it in its own settings */
  });
}
// When the user turns FocusForest's sync off or removes the account:
getMusicCore().syncForgetAccount();
```

`syncSetAccount` checks the account with the server first, then keeps the app password in Windows Credential Manager or
the Android Keystore. Calling it again with the same account changes nothing. If FocusForest never calls it, users can
enter the account in MusicCore's own settings (Settings → Sync).

Differences to know:

- MusicCore requires `https://` (it adds it when the address has no scheme). Plain `http://` is accepted only for
  addresses in the home network (`localhost`, `192.168.x.x`, `*.local`, …), so the app password never crosses the
  internet unencrypted. FocusForest currently allows `http://` everywhere.
- MusicCore asks for an **app password** (Nextcloud → Settings → Security → Devices & sessions), like FocusForest.

### 6.2 Android: nothing extra

The Keystore code is inside the plugin (`Secrets.kt`). Clearing the app's data or uninstalling removes the password;
a backup restored on another phone cannot decrypt it, so the user enters the account again.

### 6.3 Music files and copyright

Uploading music files is **off by default** and only the user can turn it on (Settings → Sync → "Also upload music
files"). The text next to the switch says it is for music the user owns, for private use, and that the folder must not
be shared. Downloading happens only when the user clicks "Download missing" in a playlist. "Delete uploaded music from
Nextcloud" removes the folder `musiccore/files` again. Nothing else uploads audio.

---

## 7. Recommended, not required

- **Nextcloud app password**: FocusForest stores it in plain text in `localStorage` (`ff.sync`, `App.tsx` line 465). MusicCore keeps its copy in Windows Credential Manager or the Android Keystore (`crates/tauri-plugin-musiccore/src/secrets.rs`, `Secrets.kt`). FocusForest could use the same code for its own password; ask me if you want a small command for that.
- **AcoustID key (optional)**: to have "Identify song" work without users entering their own key, register FocusForest at acoustid.org/new-application and set the environment variable `MUSICCORE_ACOUSTID_KEY` when building the release. Do not commit the key. Without it, users can enter their own key in the settings.
- **YouTube audio-only mode**: `VideoPanel` hides the YouTube player and plays only the sound (`picture: false`). YouTube's terms require the player to stay visible, and MusicCore's YouTube part keeps it visible. Please change or remove the hidden mode in `VideoPanel` (for example, keep `picture` always on), or switch it off once MusicCore replaces it.

---

## 8. Checklist

- [ ] `Cargo.toml`: `tauri-plugin-musiccore` dependency
- [ ] `lib.rs`: `.plugin(tauri_plugin_musiccore::Builder::new().display_name("FocusForest").build())`
- [ ] `capabilities/default.json`: `"musiccore:default"`
- [ ] `npm install ../System/musiccore`
- [ ] `vite.config.ts`: `resolve.dedupe` and `server.fs.allow`
- [ ] `App.tsx`: `<MusicPanel lang={getLang()} />` behind a flag, plus `import "musiccore/styles.css"`
- [ ] `App.tsx`: `useFocusSession(…)` with the timer (§2.4)
- [ ] Android: `requestLegacyExternalStorage="true"` (only for Android 10 devices)
- [ ] YouTube: Google Cloud project, Desktop and Android clients, consent screen (§5.1)
- [ ] YouTube: `MUSICCORE_GOOGLE_CLIENT_ID` / `MUSICCORE_GOOGLE_CLIENT_SECRET` in the release build (§5.2)
- [ ] YouTube: decide where the player is shown (§5.3)
- [ ] Privacy policy filled in and published (§5.6)
- [ ] Sync: pass FocusForest's Nextcloud account with `syncSetAccount` (§6.1)
