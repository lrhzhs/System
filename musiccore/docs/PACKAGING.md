# Packaging MusicCore

MusicCore ships in two ways:

1. **Inside FocusForest** (the goal). FocusForest's own build makes the installer and the APK; MusicCore is a
   plugin and an npm package in it. See `FOCUSFOREST_CHANGES.md` and `MIGRATION.md`.
2. **As the standalone app** in `src-tauri` (for development and testing). This file covers that build. FocusForest's
   build needs the same tools and environment variables.

Nothing secret is in the repository. Keys and client IDs come from environment variables at build time.

| Variable | Needed for | Without it |
|---|---|---|
| `MUSICCORE_GOOGLE_CLIENT_ID`, `MUSICCORE_GOOGLE_CLIENT_SECRET` | YouTube sign-in on Windows (Desktop OAuth client) | The YouTube tab shows "not set up in this build". |
| `MUSICCORE_ACOUSTID_KEY` | A built-in key for "Identify song" | Users can enter their own key in the settings. |

On Android, Google sign-in is tied to the app's package name and signing certificate (registered in the
Google Cloud project), not to a variable. See `FOCUSFOREST_CHANGES.md` §5.

## Windows

Needs: Windows 10/11, Rust (MSVC toolchain), Node 20+, and the "Desktop development with C++" build tools.

```powershell
cd musiccore
npm ci
$env:MUSICCORE_GOOGLE_CLIENT_ID = "…"; $env:MUSICCORE_GOOGLE_CLIENT_SECRET = "…"   # optional
npx tauri build
```

Output in `target\release\bundle\`:

- `nsis\MusicCore_<version>_x64-setup.exe`: installs for the current user (no admin rights), German or English
  installer (asks which).
- `msi\MusicCore_<version>_x64_<lang>.msi`: one per language, for managed installs.

The WebView2 runtime is part of Windows 10 (since 2021) and 11. On machines without it, the installer downloads
Microsoft's small bootstrapper. For fully offline installs, set
`bundle.windows.webviewInstallMode` to `{ "type": "offlineInstaller" }` (adds about 130 MB).

Code signing: not set up. Unsigned installers trigger SmartScreen warnings. To sign, add a certificate in
`bundle.windows.certificateThumbprint` (or `signCommand`) on the build machine; see Tauri's "Windows code signing" guide.

## Android

Needs: JDK 17, Android SDK (platform 36, build tools 36), NDK 27, Rust targets
`aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`, and Node 20+.
Installing the SDK means accepting Google's Android SDK licenses; that is your decision, so MusicCore's scripts
never do it for you.

```bash
cd musiccore
npm ci
export ANDROID_HOME=…  NDK_HOME=$ANDROID_HOME/ndk/<version>
npx tauri android init          # once; creates src-tauri/gen/android (not committed)
npx tauri android build --apk   # or --aab for Google Play
```

The APK is unsigned (`app/build/outputs/apk/universal/release/app-universal-release-unsigned.apk`). Sign it with
your keystore:

```bash
zipalign -f 4 app-universal-release-unsigned.apk aligned.apk
apksigner sign --ks release.jks --ks-key-alias musiccore --out MusicCore.apk aligned.apk
```

Keep the keystore out of the repository. The certificate's SHA-1 must be registered in the Google Cloud
project for YouTube sign-in to work.

Minimum Android version: 7.0 (API 24). Permissions the plugin adds: `READ_MEDIA_AUDIO` (Android 13+) or
`READ_EXTERNAL_STORAGE` (Android 12 and older), `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (playback with the
screen off), `WAKE_LOCK`, `INTERNET` (lyrics, YouTube, Nextcloud; all optional). The media notification
needs no notification permission (Android exempts media sessions).

**Status:** the Kotlin part (player service, Keystore secrets, sign-in) has not been compiled yet, because that needs the
Android SDK and its licenses. The Rust part is type-checked for `aarch64-linux-android`.

## GitHub Actions

`.github/workflows/musiccore.yml` (at the repository root) runs only when started by hand (Actions → MusicCore →
Run workflow; GitHub offers this once the file is on the default branch), for a tag `musiccore-v*`, or for a push to a
`claude/musiccore-*` branch whose commit message contains `[musiccore build]`:

- **test**: TypeScript check, unit tests (vitest), clippy, all Rust tests (Linux).
- **windows**: builds the NSIS and MSI installers and uploads them as an artifact.
- **android**: only if you tick "Also build the Android APK". That job installs the Android SDK and so accepts its licenses on the
  build machine. Signs the APK if the keystore secrets are set.

Secrets go in the repository settings (Settings → Secrets and variables → Actions); the workflow file lists their names.
