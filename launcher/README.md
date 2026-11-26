# Cascade — a minimal, private Android launcher

A Niagara-*style* home screen on pure black: one clean list, big favorites at the top, an A–Z rail on the
right edge, and search at the bottom. Built with Kotlin + Jetpack Compose. minSdk 26 (Android 8).

## Features

- **Favorites** pinned at the top in large type (long-press → add / remove / move up / move down)
- **Alphabetical list** of every app, including work-profile apps (badged)
- **A–Z rail**: touch or drag on the right edge to jump, with haptic ticks and a letter bubble
- **Search** at the bottom: accent-insensitive, ranks prefix > word start > initials ("gm" → Google Maps) > contains.
  Press *Go* to open the top hit; falls back to "search the web" in your browser app.
- **Hidden apps**, revealed only after fingerprint / face / PIN
- **Pure-black (AMOLED) dark theme**: OLED pixels are fully off behind the list, saving battery
- **Monochrome icons**: apps that ship an Android 13+ themed-icon glyph show it in white;
  others get a grey version of their normal icon
- Clock + date header (tap opens your alarms), live updates on install / uninstall
- Home or Back on the home screen scrolls to top, clears search and re-locks hidden apps
- English + German UI

## Security & privacy

| Measure | Where |
|---|---|
| **No INTERNET permission**; it's explicitly stripped even if a library adds it | `AndroidManifest.xml` |
| Uses `LauncherApps` + a `<queries>` LAUNCHER filter, **not** `QUERY_ALL_PACKAGES` | `AppRepository.kt` |
| Only the home activity is exported; a library's exported receiver is removed | `AndroidManifest.xml` |
| `allowBackup=false` + data-extraction rules that exclude everything (no cloud backup, no device transfer) | `xml/data_extraction_rules.xml` |
| Favorites / hidden list stored with **DataStore, encrypted AES-256-GCM** with a key in the **Android Keystore** | `data/Crypto.kt`, `data/SettingsStore.kt` |
| Hidden apps need **BiometricPrompt** (strong biometrics or device PIN/pattern); no screen lock = no hidden apps | `MainActivity.requestUnlockHidden` |
| Hidden apps re-lock as soon as the launcher leaves the screen; they're not searchable while locked | `MainActivity.onStop`, `LauncherViewModel` |
| `FLAG_SECURE` while hidden apps are visible (no screenshots / recording / recents thumbnail) | `MainActivity` |
| `filterTouchesWhenObscured` against tapjacking overlays | `MainActivity` |
| Release: R8 minify + resource shrinking, not debuggable, **all `Log` calls stripped** | `app/build.gradle.kts`, `proguard-rules.pro` |
| No PendingIntents at all (so nothing to make mutable) | — |
| Few dependencies, AndroidX only; Dependabot checks them weekly | `.github/dependabot.yml` |

Permissions in the final APK: `REQUEST_DELETE_PACKAGES` (lets the system show its own
uninstall dialog) and `USE_BIOMETRIC` / `USE_FINGERPRINT` (added by androidx.biometric).

> Note: `filterTouchesWhenObscured` ignores taps while another app draws over the launcher
> (e.g. a screen-dimmer or chat bubble). That is the intended protection, but if taps seem
> to "do nothing", close the overlay app.

## Build

Requirements: JDK 17+ and the Android SDK (Android Studio is the easiest way).

```bash
cd launcher
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # needs signing, see below
```

### Release signing

Create a key once and **keep it safe** — you need the same key for every future update:

```bash
keytool -genkeypair -v -keystore ~/cascade-release.jks -alias cascade \
  -keyalg RSA -keysize 4096 -validity 10000
```

Then create `launcher/keystore.properties` (git-ignored, never commit it):

```properties
storeFile=/absolute/path/to/cascade-release.jks
storePassword=...
keyAlias=cascade
keyPassword=...
```

## Install & set as default

1. `adb install app/build/outputs/apk/release/app-release.apk` (or copy the APK to the phone and open it).
2. Press Home → choose **Cascade** → **Always**.
   Or: Settings → Apps → Default apps → Home app → Cascade.
3. Long-press any app to add it to favorites.

## Test checklist

- [ ] Set as default home; Home button returns to top of the list
- [ ] Install and uninstall an app — list updates without restarting
- [ ] Favorites survive a reboot; reorder works
- [ ] Hide an app → it disappears from list and search; "Hidden apps" asks for fingerprint/PIN
- [ ] Screenshot is blocked while hidden apps are shown; they re-lock after opening another app
- [ ] Work profile apps appear with the "Work" badge
- [ ] Device with no screen lock: hidden apps can't be revealed (toast explains why)

## Project layout

```
app/src/main/java/dev/cascade/launcher/
  MainActivity.kt          home activity, biometric unlock, intents
  LauncherViewModel.kt     state, search ranking, favorites/hidden edits
  data/AppRepository.kt    LauncherApps loading, change callbacks, icon cache
  data/SettingsStore.kt    encrypted DataStore
  data/Crypto.kt           Keystore AES-GCM
  data/IconRenderer.kt     monochrome / greyscale icons
  ui/LauncherScreen.kt     clock, list, search, hidden section
  ui/AlphabetRail.kt       A–Z scrubber
  ui/AppRow.kt             row + long-press menu
```
