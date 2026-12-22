# Migration guide: replacing FocusForest's `VideoPanel` with MusicCore

For the FocusForest owner. It assumes FocusForest as in the archive I inspected (`src/App.tsx` ~2,400 lines,
`src/VideoPanel.tsx`, `src/video.ts`). Line numbers may have moved; search for the quoted code.

The migration is done in four stages. FocusForest stays releasable after each one, and every stage can be undone by changing one flag.

| Stage | What changes | Users see |
|---|---|---|
| 0. Install | Plugin and package added, nothing shown | nothing |
| 1. Side by side | MusicCore behind a setting, off by default | a new "MusicCore (beta)" option |
| 2. Default | The setting is on by default | MusicCore; the old panel is still selectable |
| 3. Remove | `VideoPanel`, `video.ts` and the setting are deleted | MusicCore only |

---

## Feature mapping

| `VideoPanel` today | MusicCore | Notes |
|---|---|---|
| Paste a YouTube link (video or playlist), no Google account | **Not available.** MusicCore lists the playlists of the signed-in YouTube account (read-only) | See "Gaps". |
| Plays during focus and review, pauses otherwise (`wantPlay`) | Focus mode with one rule per session type (play / keep playing / quieter / pause / nothing) | Defaults: focus plays, review keeps playing, breaks pause. Same behaviour as today, plus fades. |
| "Probehören" (preview outside a session) | Ordinary play button | MusicCore is a full player; it plays whenever the user wants. |
| "Mix: ähnliche Songs" / shuffle | Shuffle per rule and in the player | YouTube's "similar songs" radio is not available through the API. |
| "Nächster Titel" | Next button, media keys, Android notification | |
| "Videobild anzeigen" off = audio only | **The YouTube player is always visible** | YouTube's terms forbid hiding the player. Local files have no such limit. |
| "Eigenes Fenster" (opens youtube.com) | "Open on YouTube" in the YouTube tab | Opens the system browser. |
| Recent links (`ff.video.recent`) | Playlists, history of the last playlist per session type | No import (links aren't playlists of an account). |
| Nothing for local files | Local library, playlists, tags, EQ, lyrics, recognition, sleep timer, Nextcloud sync | |
| Keeps playing when the view changes (iframe stays mounted) | Playback runs in Rust / the Android service | The panel can be unmounted. |

### Gaps (decide before stage 2)

1. **Pasting arbitrary YouTube links.** Users who used `VideoPanel` without a Google account lose this. Options:
   a) keep stage 1 (both available) for those users; b) I add a "Play a YouTube link" box to MusicCore: the
   video or playlist plays in the official embedded player without sign-in; c) accept the loss. I recommend (b). It is
   a small addition (interface 1.5.0), allowed by YouTube's embedding terms, and needs no Google account.
2. **Audio-only YouTube.** Not possible within YouTube's terms. The `VideoPanel` audio-only mode
   (`picture: false`) breaks them today, so this should change even without MusicCore (see `FOCUSFOREST_CHANGES.md` §7).
3. **Break sounds.** FocusForest plays relaxation sounds in breaks (`audio.ts`). Keep MusicCore's break rule on
   "Pause" (default) so both don't play at once. "Play quieter" in breaks would mix with them.

---

## Stage 0: install (no visible change)

Do `FOCUSFOREST_CHANGES.md` §1 (Rust: dependency, `.plugin(...)`, capability) and §2.1–2.2 (npm package, Vite).
Build for Windows and Android once. Nothing is rendered yet, so nothing changes for users.

Check: FocusForest starts; in the dev console, `(await import("musiccore")).getMusicCore().info()` answers with
`apiVersion: "1.4.0"`.

## Stage 1: side by side, off by default

Add a setting (FocusForest's `Settings` in `lib.ts`):

```ts
// lib.ts: Settings
musicPlayer: "classic" | "musiccore";
// DEFAULT_SETTINGS
musicPlayer: "classic",
```

and a choice in the settings view (`SettingsPrefs.tsx` or wherever the music options fit):

```tsx
<label>
  Musik-Player
  <select value={settings.musicPlayer} onChange={(e) => update({ musicPlayer: e.target.value as Settings["musicPlayer"] })}>
    <option value="classic">YouTube-Link (klassisch)</option>
    <option value="musiccore">MusicCore (beta)</option>
  </select>
</label>
```

In `App.tsx`, replace line 2241 (`<VideoPanel visible={view === "video"} wantPlay={wantMusic} />`):

```tsx
import { MusicPanel, useFocusSession, isCompatible, getMusicCore } from "musiccore";
import "musiccore/styles.css";

const useMc = settings.musicPlayer === "musiccore";

// near line 1721, next to wantMusic. Always called (hooks rule); null when MusicCore is not in use.
useFocusSession(
  useMc && timer
    ? {
        mode: timer.mode,
        paused: timer.pausedAt !== null,
        key: timer.startedAt,
        long: timer.mode === "break" && settings.longBreakMin > settings.breakMin
          && timer.durationMs >= settings.longBreakMin * 60_000,
        label: tasks.find((t) => t.id === timer.taskId)?.title ?? null,
      }
    : null,
);

// line 2241
{useMc ? (
  view === "video" && (
    <div className="musiccore-host">
      <MusicPanel lang={getLang()} />
    </div>
  )
) : (
  <VideoPanel visible={view === "video"} wantPlay={wantMusic} />
)}
```

**Only one of the two may steer the music.** With `useMc`, `VideoPanel` is not mounted (its iframe is gone, so it cannot play).
When switching back to "classic", MusicCore keeps its state but receives no more timer
reports (the hook gets `null` and ends the session, so the music fades out).

Version guard (optional, recommended once FocusForest and MusicCore are updated separately):

```ts
useEffect(() => {
  getMusicCore().info().then((i) => {
    if (!isCompatible("1.4.0", i.apiVersion)) console.warn("MusicCore too old:", i.apiVersion);
  });
}, []);
```

Test (both platforms):

- [ ] Switch to MusicCore: the view shows the library; add a music folder; songs appear.
- [ ] Start a focus round: the focus playlist plays (Settings → Focus mode → Focus: choose one first).
- [ ] Pause the round: music fades out; resume: it continues.
- [ ] Break: pauses (default); FocusForest's break sounds play alone.
- [ ] Next focus round: same playlist continues where it stopped.
- [ ] Stop the timer: music fades out.
- [ ] Switch the view away and back: playback is not interrupted.
- [ ] Android: screen off during a round, music continues; notification controls work.
- [ ] Switch back to "classic": `VideoPanel` works as before.

## Stage 2: MusicCore by default

Change `DEFAULT_SETTINGS.musicPlayer` to `"musiccore"`. Existing users keep their stored choice. If you want them
moved too, migrate once when settings are loaded:

```ts
if (!localStorage.getItem("ff.musicPlayerMigrated")) {
  update({ musicPlayer: "musiccore" });
  localStorage.setItem("ff.musicPlayerMigrated", "1");
}
```

Before this stage: decide the gaps above, set up the Google Cloud project (`FOCUSFOREST_CHANGES.md` §5) if YouTube
should work, and publish the privacy policy (§5.6).

## Stage 3: remove the old panel

After a release or two without problems:

1. Delete `src/VideoPanel.tsx`, `src/video.ts`, and the `openVideoWindow` helper in `guard.ts` if nothing else uses it.
2. Remove the `musicPlayer` setting and its choice; render `MusicPanel` unconditionally.
3. Remove `wantMusic` if nothing else uses it.
4. Optionally clear the old data once: `localStorage.removeItem("ff.video")`.
5. CSS: remove `.video-wrap`, `.video-audio`, `.offscreen` if they become unused.

## Rollback

- Stages 1–2: set the setting (or its default) back to `"classic"`. No data is lost: MusicCore keeps its library
  in its own database (`<app data>/musiccore/library.db`), `VideoPanel` its state in `localStorage["ff.video"]`.
- Stage 3: revert the removal commit.
- Removing MusicCore completely: undo stage 0 (plugin, capability, package). Its database and caches stay in
  the app data folder until deleted. Saved passwords and tokens stay in Windows Credential Manager or the Android
  Keystore: before removing it, use "Disconnect" in MusicCore's YouTube and sync settings, or delete the entries
  of `MusicCore` in the Windows Credential Manager (on Android they go with the app's data).

## Data MusicCore keeps

| What | Where |
|---|---|
| Library, playlists, settings, lyrics cache | `<app data>/musiccore/library.db` (SQLite) |
| Album art thumbnails | `<app cache>/musiccore/covers/` (can be deleted any time) |
| YouTube sign-in, Nextcloud app password | Windows Credential Manager / Android Keystore |
| Shared with the user's Nextcloud (only if sync is on) | `musiccore/` next to FocusForest's sync file |

MusicCore never changes the user's music files.

## Interface stability

FocusForest uses only the exports of the `musiccore` package (`src/index.ts`). The interface version
(`MUSICCORE_API_VERSION`, `info().apiVersion`) follows these rules: minor versions only add things; a major version
(2.0.0) would mean a breaking change and would come with a section in this guide. Check with
`isCompatible(required, actual)`. History: `docs/API.md`.
