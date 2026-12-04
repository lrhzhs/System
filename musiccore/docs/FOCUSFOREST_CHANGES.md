# What FocusForest needs to change to host MusicCore

For the FocusForest owner. These are all the changes needed so FocusForest can
load MusicCore (Phase 2: local library, queue, tags). Nothing in FocusForest is
removed: the old YouTube `VideoPanel` stays until you switch it off.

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

### 2.4 Focus timer (simple version now, full version in Phase 6)

Phase 6 adds "focus playlist per session type", lower volume on breaks, and so on. Until then, this reproduces what `VideoPanel` does today (play during focus and review, pause otherwise):

```tsx
import { getMusicCore } from "musiccore";

const mc = getMusicCore();
useEffect(() => {
  (wantMusic ? mc.play() : mc.pause()).catch(() => {});
}, [wantMusic]);
```

If nothing is queued, `play()` does nothing. To react to the music in FocusForest, use the client's events:

```ts
mc.on("trackChanged", e => …)
mc.on("paused", …)
mc.on("ended", …)
```

The interface is versioned: check `isCompatible("1.0.0", (await mc.info()).apiVersion)`.
Phase 3 raised it to 1.1.0 (lyrics, recognition). Only additions, so code written for 1.0.0 keeps working.

---

## 3. Android (`src-tauri/gen/android`)

The plugin's own manifest is merged in automatically. It adds:

- the `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` permissions
- the foreground-service media-playback permissions
- `WAKE_LOCK`
- `INTERNET` (Phase 3: LRCLIB lyrics and AcoustID recognition; FocusForest already uses the network for Nextcloud and YouTube)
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

## 5. Recommended, not required

- **Nextcloud app password**: FocusForest stores it in plain text in `localStorage` (`ff.sync`, `App.tsx` line 465). MusicCore's sync (Phase 5) will keep its own credentials in Windows Credential Manager or the Android Keystore. It would be good to move FocusForest's password there too. MusicCore can share that code once Phase 5 is done.
- **AcoustID key (optional)**: to have "Identify song" work without users entering their own key, register FocusForest at acoustid.org/new-application and set the environment variable `MUSICCORE_ACOUSTID_KEY` when building the release. Do not commit the key. Without it, users can enter their own key in the settings.
- **YouTube audio-only mode**: `VideoPanel` hides the YouTube player and plays only the sound (`picture: false`). YouTube's terms require the player to stay visible. MusicCore's YouTube part (Phase 4) will keep the official player visible. Consider changing or removing the hidden mode in `VideoPanel`.

---

## 6. Checklist

- [ ] `Cargo.toml`: `tauri-plugin-musiccore` dependency
- [ ] `lib.rs`: `.plugin(tauri_plugin_musiccore::Builder::new().display_name("FocusForest").build())`
- [ ] `capabilities/default.json`: `"musiccore:default"`
- [ ] `npm install ../System/musiccore`
- [ ] `vite.config.ts`: `resolve.dedupe` and `server.fs.allow`
- [ ] `App.tsx`: `<MusicPanel lang={getLang()} />` behind a flag, plus `import "musiccore/styles.css"`
- [ ] `App.tsx`: `wantMusic` → `mc.play()` / `mc.pause()` (optional until Phase 6)
- [ ] Android: `requestLegacyExternalStorage="true"` (only for Android 10 devices)
