# Cascade — a minimal, private Android launcher

A Niagara-*style* home screen on pure black: one clean list, big favorites at the top, an A–Z rail on the
right edge, and search at the bottom. Built with Kotlin + Jetpack Compose. minSdk 26 (Android 8).

## Layout

```
  ← swipe right            HOME              swipe left →
┌──────────────┐   ┌──────────────────┐   ┌──────────────┐
│ Widgets      │   │ 10:03            │   │ All apps  A  │
│ [Tasks]      │   │ Thu, 26 Nov      │   │ Authent…  B  │
│ [Notes]      │   │ Battery 84 %     │   │ Banking   …  │
│ + Add widget │   │ [Summary · 4]    │   │ …            │
│              │   │ Phone            │   │ Hidden apps  │
│              │   │ Messages …   (▦) │   │ [Search]     │
└──────────────┘   └──────────────────┘   └──────────────┘
                     (▦) = quick widget, e.g. your calendar
```

## Features

- **Home page = favorites only**, with time, date and battery (long-press an app → add / remove / move)
- **Folders** among the favorites: long-press an app → *New folder with this app…* (or *Put in „Social“*),
  pick the apps and a name. Tapping the folder opens a small window with its apps; long-press it to
  edit, move or dissolve it (dissolving puts the apps back as favorites)
- **Widgets page** (swipe right): any widget your apps offer — task list, notes counter, … —
  stacked full width; *Edit* to reorder, resize or remove
- **Quick button** (bottom-right on home): opens a small window with one widget of your choice,
  e.g. a calendar. Long-press it to pick another widget.
- **Notification filter**: per app *Allow*, *Summary* or *Block*. *Summary* notifications are removed
  immediately and delivered as one summary at your chosen times (default 12:00 and 18:00).
  Calls, alarms, media, navigation and ongoing notifications are never touched.
- **Looks**: the whole phone with one tap. Ten built in (*Cabin evening*, *By the fire*, *Rainy day*, …),
  each a set of background, theme, icons, typeface, clock and layout. Change anything and keep the mix as
  your own look (up to 6). *Day and evening* can switch between two looks by itself
- **Icons in one style, no icon pack**: tinted, dark, glass, pastel, one color, full color or none, in five
  shapes. Apps without a themed icon get one: Cascade finds the symbol inside the normal icon
- **Customize an app** (long-press → *Customize…*): own name, original icon or an emoji
- **App shortcuts** at the top of the long-press menu ("New message", …)
- **Typefaces** (bundled, SIL Open Font License): Nunito, Lora, Space Grotesk, Patrick Hand or the phone's own
- **Clocks**: classic, big, hands, in words, small. Favorites as a list or a 4-column grid
- **Gestures**: swipe down on any page and double-tap on home (notifications, search, tasks, next look)
- **Move favorites with the finger**: hold, then pull; works in the list and the grid
- **Backup**: all settings in one file, locked with your password (Settings → Info)
- **Crash reports** stay on the phone until you share them
- **Set up your phone** (Settings): home app, look, wallpaper, notification dots, screen time in one list
- **Phone colours**: as live wallpaper, Cascade tells Android its accent colour; from Android 12 quick
  settings, keyboard and many apps follow it (if wallpaper colours are on in the phone's settings)
- **Themes**: Black (AMOLED), Graphite, Midnight, Forest, Sand (light) and Wallpaper; small / normal / large text
- **Animated backgrounds**: four cosy ones, *Snow cabin* (lit windows, chimney smoke, fairy lights,
  snowfall), *Campfire* (flames, rising sparks, glowing tent), *Rainy window* (drops running down the
  glass, town lights, candle, sleeping cat) and *Lanterns* (paper lanterns over a lake); plus *Forest* (pines swaying, fog, fireflies at dusk), *Starry night*
  (twinkling stars, moon, shooting stars, a cabin light), *Sea* (sunset, waves, birds) and
  *Aurora* (northern lights reflected in a lake), *Winter forest* (snowfall), *Blossom*
  (cherry petals in front of a mountain), *Desert* (dunes, heat shimmer), *Rainy city* (lit windows,
  rain), *Space* (nebula, planet), *Autumn* (falling leaves), *Lavender* (field at sunset, butterflies)
  and *Underwater* (light rays, fish, bubbles). The landscape is drawn on its own render thread
  (~60 fps), so it never slows down scrolling. Buttons can take their accent colour from the scene. Drawn in code, with parallax
  when you swipe between pages; they stop while the launcher isn't visible. Animation can be
  turned off (still picture). Scenes cross-fade when you change them, and with *Light follows the time
  of day* they turn golden in the evening and darker at night.
- **3D backgrounds** (5.3): *Mountain lake*, *Winter village* and *Magic forest*, rendered in Blender
  (`art/`) and taken apart into depth layers. They shift against each other when you swipe pages
  or tilt the phone (motion sensor, no permission, only while visible; can be turned off), lamps
  flicker and light their surroundings, water, smoke, mist, snow and fireflies move
- **Live wallpaper**: the same scenes as the phone's real wallpaper (home + lock screen);
  Settings → *Use as phone wallpaper*
- **Today** card on home: your **frog** (the hardest, most important task, done first) plus up to
  2 **important** tasks, with a progress ring; *▶* on the frog starts a focus session. Unfinished
  tasks move to *Later* at midnight instead of disappearing.
- **Tasks window** (tap the card's title): the week at a glance, today, routines and *Later*. Swipe right =
  done, swipe left = remove (with undo), tap the text = edit, ⋮ = make it the frog or move it to later.
- **Routines**: up to 6 small daily habits, ticked off on the Today card, with a 7-day line and a streak
  Or let the card show another app's widget instead (e.g. ForestTask's task list):
  Settings → Productivity → *Today card shows* — in the widget's own setup screen (always shown for the
  Today card) pick the list or filter with only your important tasks; *Filter* on the card
  reopens it
- **Mindful opening**: long-press an app → *Pause before opening*. It then shows a breathing
  circle for 5 seconds before it opens; *Not now* is counted ("resisted 3× today")
- **Screen time & limits**: today's minutes per app (home chip *⏱ 2 h 10 min*, Settings →
  Productivity → Screen time). Tap an app to set a daily limit (15 min … 3 h); app rows show
  "12 min left". When the limit is used up, opening the app from Cascade shows a stop screen;
  *5 more minutes* unlocks after a 10-second wait. Needs Android's *Usage access*. The screen-time page
  also shows the last 7 days as a bar chart with your daily average, and how often you
  opened each app today
- **Windows** are rounded sheets: they slide up while home steps back, and close by dragging down
  or with Android's back gesture (with preview)
- **Notification dots** behind app names (Settings → Notifications; needs notification access)
- Modern glass look for cards, chips and menus; rolling clock digits; favorites slide in one after
  another; page indicator stretches with your swipe; menus and folders grow from where you tapped
- **Focus sessions**: 25 | 5, 50 | 10 or 90 | 15 rounds with a live ring on home (pause / stop); during
  focus, apps with a limit or pause show *You're in focus* first; a buzz + notification at each phase end
- **Streaks** (🔥 frog days in a row, days under your screen-time goal) and a **daily screen-time goal**
  on the ⏱ chip (amber at 80 %, red above)
- **Evening review** from 19:00: tasks, focus, screen time vs. average, top apps — then *Plan tomorrow*
  (tomorrow's frog + important tasks land in Today at midnight)
- **Quick capture** from search: *Add as task* or *Focus 25 min* for whatever you typed
- **Wind-down** time: calm banner, no screen-time numbers, distracting apps always get the breathing pause
- **Speed measurement** (Settings → About): live frame read-out (share of stuttering frames, median / 99 %
  frame time) and start-up times, measured on the phone itself with Android's `FrameMetrics`; a shareable
  text report. Off by default, nothing leaves the phone unless you share it
- Speed: baseline profile installed with the APK, icon memory cache (an update redraws only that app's icon), remembered app list, fewer recompositions while swiping
- **Focus mode** (home page): for 30 min, 1 h or 2 h every app on *Allow* also goes to the
  summary (favorites, calls and alarms still come through); when it ends, the summary is released
- **Summary screen**: grouped by app, *Show more* for busy apps, swipe an app or a single message
  to clear it, *Clear* for everything, *Show now* for what is still waiting
- **All apps page** (swipe left): alphabetical list of every app, including work-profile apps
- **A–Z rail**: touch or drag to jump; letters near your finger bend out in a wave and grow, with a
  springy letter bubble and haptic ticks. Right or left edge: Settings → Appearance → *A–Z rail*
- **Search** at the bottom: accent-insensitive, ranks prefix > word start > initials ("gm" → Google Maps) > contains.
  Press *Go* to open the top hit; falls back to "search the web" in your browser app.
- **Hidden apps**, revealed only after fingerprint / face / PIN
- **Pure-black (AMOLED) dark theme**: OLED pixels are fully off behind the list, saving battery
- Tap the clock to open your alarms; **long-press the clock** (or "Settings" at the end of all apps) for settings
- Home or Back returns to the home page, clears search and re-locks hidden apps
- Settings split into simple pages: Looks, Background, Appearance, Productivity, Notifications, Widgets, About
- English + German UI

## Security & privacy

| Measure | Where |
|---|---|
| **No INTERNET permission**; it's explicitly stripped even if a library adds it | `AndroidManifest.xml` |
| Uses `LauncherApps` + a `<queries>` LAUNCHER filter, **not** `QUERY_ALL_PACKAGES` | `AppRepository.kt` |
| Only the home activity is exported; a library's exported receiver is removed | `AndroidManifest.xml` |
| `allowBackup=false` + data-extraction rules that exclude everything (no cloud backup, no device transfer) | `xml/data_extraction_rules.xml` |
| Favorites / hidden list stored with **DataStore, encrypted AES-256-GCM** with a key in the **Android Keystore** | `data/Crypto.kt`, `data/SettingsStore.kt` |
| Backup file: **AES-256-GCM**, key from your password (**PBKDF2-SHA-256**, 310,000 rounds). Saving with hidden apps needs the screen lock; loading never reveals hidden apps | `data/Backup.kt` |
| The remembered app list (for a fast start) is encrypted with the Keystore key; crash reports are plain text in the app's private folder | `data/AppListCache.kt`, `CrashLog.kt` |
| Hidden apps need **BiometricPrompt** (strong biometrics or device PIN/pattern); no screen lock = no hidden apps | `MainActivity.requestUnlockHidden` |
| Hidden apps re-lock as soon as the launcher leaves the screen; they're not searchable while locked | `MainActivity.onStop`, `LauncherViewModel` |
| `FLAG_SECURE` while hidden apps are visible (no screenshots / recording / recents thumbnail) | `MainActivity` |
| `filterTouchesWhenObscured` against tapjacking overlays | `MainActivity` |
| Release: R8 minify + resource shrinking, not debuggable, **all `Log` calls stripped** | `app/build.gradle.kts`, `proguard-rules.pro` |
| Screen time reads only today's per-app minutes (usage access), kept in memory, never stored or sent | `data/UsageRepository.kt` |
| Notification dots: only which apps have one, in memory, never stored | `NotificationFilterService.kt` |
| Live wallpaper service is exported only behind `BIND_WALLPAPER` (system only); it just draws | `AndroidManifest.xml` |
| Notification filter service and summary receiver are **not exported**; only the system can bind the listener | `AndroidManifest.xml` |
| Held-back notification texts are **truncated, encrypted** (same Keystore key) and deleted when you clear the summary | `data/DigestStore.kt` |
| Summary notification is `VISIBILITY_PRIVATE`: the lock screen only shows "Your summary is ready" | `DigestScheduler.post` |
| All PendingIntents are explicit and `FLAG_IMMUTABLE`; inexact alarm, so no exact-alarm permission | `DigestScheduler` |
| Widgets need your one-time OK per app (Android's bind dialog); unused widget ids are freed on start | `MainActivity` |
| Few dependencies, AndroidX only; Dependabot checks them weekly | `.github/dependabot.yml` |

Permissions in the final APK: `REQUEST_DELETE_PACKAGES` (lets the system show its own
uninstall dialog), `EXPAND_STATUS_BAR` (swipe down opens the notifications), `POST_NOTIFICATIONS` (the summary) and `USE_BIOMETRIC` / `USE_FINGERPRINT`
(added by androidx.biometric). Notification access is granted separately by you in Android settings.

### Screen-time limits: limits

- Limits apply when you open an app **from Cascade**. Android doesn't let a launcher block an
  app opened from a notification, the recent-apps list or another app; for a hard block use
  Android's own *Digital Wellbeing → App timers* as well.
- Minutes update each time you come back to the home screen.

### Notification filter: limits

- Android plays a notification's sound / vibration **before** any listener sees it. So for apps
  set to *Summary* or *Block*, also make their notifications silent (⚙ next to the app in
  Settings opens Android's page for it).
- Android 13+ blocks notification access for apps installed from a file until you allow it:
  **App info → ⋮ → Allow restricted settings**, then turn on access.
- Summary times are inexact alarms: Android may deliver them a few minutes late.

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

### Recomposition report

`./gradlew :app:compileDebugKotlin -PcomposeReports` writes the Compose compiler's stability and
skippability reports to `app/build/compose-reports` (counts: `*-module.json`, per function: `*-composables.csv`).
Off in normal builds.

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

## Updates

Released versions are under [Releases](https://github.com/lrhzhs/System/releases). Cascade has no internet
access, so it can't look there itself; an updater such as [Obtainium](https://github.com/ImranR98/Obtainium)
can: add `https://github.com/lrhzhs/System` once, and it offers every new version.

For a new release:

1. Raise `versionCode` and `versionName`, run the tests.
2. `./gradlew :app:assembleRelease -PwithoutNotificationFilter`: without notification access, because Play
   Protect blocks APKs from outside the Play Store that ask for it. Signed with the same key as always.
3. Tag `v<versionName>`, one APK named `Cascade-<versionName>.apk`. The signing key is never uploaded.

## Test checklist

- [ ] Set as default home; Home button returns to top of the list
- [ ] Install and uninstall an app — list updates without restarting
- [ ] Favorites survive a reboot; reorder works
- [ ] Hide an app → it disappears from list and search; "Hidden apps" asks for fingerprint/PIN
- [ ] Screenshot is blocked while hidden apps are shown; they re-lock after opening another app
- [ ] Work profile apps appear with the "Work" badge
- [ ] Swipe right → widgets page; add a widget (Android asks once to allow it); Edit → resize / remove
- [ ] Round button → choose a calendar widget → it opens in the small window
- [ ] Settings → turn on notification filter; set an app to Summary → its notifications vanish
      and appear in the summary at the next summary time; Block → they vanish for good
- [ ] Settings → Background → Forest: the scene moves; swipe pages → parallax; Animation off → still
- [ ] Settings → Background → Mountain lake 3D: tilt the phone → near things move more than far ones; hold still → it settles
- [ ] "Use as phone wallpaper" opens the system preview; lock screen shows the scene
- [ ] Add a frog + 2 important tasks; tick one; next day the open ones are under *Later*
- [ ] Tasks window: swipe right / left, Undo, edit, add a routine; drag the window down to close it
- [ ] Settings → Today card shows → Widget → pick ForestTask → its widget appears on home
- [ ] Long-press an app → Pause before opening → tapping it shows the 5 s breathing pause
- [ ] Screen time → Allow usage access → minutes appear; set a 15 min limit on an app,
      use it 15 min → opening it from Cascade shows the stop screen
- [ ] Long-press an app → New folder → pick 3 apps → folder appears; tap → small window opens
- [ ] Drag along the A–Z rail → letters wave; switch the rail to the left side
- [ ] Settings → About → Show frame measurement: numbers appear top-right; Share report opens the share sheet
- [ ] Settings → Looks → tap a look: background, icons, typeface and clock change together
- [ ] Hold a favorite, pull it to another place, restart: the order stays
- [ ] Settings → Info → Backup: save, change something, load: it is back; a wrong password changes nothing
- [ ] Set as wallpaper, change the look → lock screen and (Android 12+) quick settings follow
- [ ] Look → Change by itself: the evening look appears after the chosen time
- [ ] Swipe down on home → notifications; long-press an app → its shortcuts, Customize → name / emoji
- [ ] Device with no screen lock: hidden apps can't be revealed (toast explains why)

## Project layout

```
app/src/main/java/dev/cascade/launcher/
  MainActivity.kt          home activity, biometric unlock, intents
  LauncherViewModel.kt     state, search ranking, favorites/hidden edits
  data/AppRepository.kt    LauncherApps loading, change callbacks, icon cache
  data/SettingsStore.kt    encrypted DataStore
  data/Crypto.kt           Keystore AES-GCM
  data/Looks.kt            looks, day/evening switch, own names and icons (pure functions)
  data/IconRenderer.kt     draws every icon in the chosen style and shape
  data/GlyphExtractor.kt   finds the symbol inside a normal app icon
  CascadeApp.kt            notification channel, summary alarm on start
  notifications/           filter service, summary alarm + notification
  data/DigestStore.kt      encrypted held-back notifications
  ui/LauncherScreen.kt     3-page pager + overlays
  ui/HomePage.kt           clock, battery, summary chip, favorites, quick button
  ui/WidgetsPage.kt        hosted widgets, picker, quick-widget window
  ui/AllAppsPage.kt        list, A–Z rail, search, hidden section
  ui/SettingsScreen.kt     notification modes, summary times, quick widget
  ui/DigestSheet.kt        the summary
  ui/AlphabetRail.kt       A–Z scrubber with wave animation
  ui/Folders.kt            folder row, folder window, folder editor
  ui/Looks.kt              look gallery, appearance, customize an app, set-up
  ui/Clock.kt              the five clocks
  ui/Fonts.kt              typefaces
  ui/AppRow.kt             row + long-press menu
  ui/Productivity.kt       Today card, mindful breathing pause
  ui/TasksScreen.kt        tasks window: week, today, routines, later
  ui/Sheet.kt              the window all overlays share
  data/Tasks.kt            task + routine rules (pure functions)
  scene/Scenes.kt          the animated landscapes (plain android.graphics)
  scene/CozyScenes.kt      cabin, campfire, rainy window, lanterns
  scene/LayeredScene.kt    3D scenes: depth layers, lamp light, water, smoke, snow
  scene/SceneFile.kt       reads assets/scenes/<name>/scene.json
  scene/Tilt.kt            motion sensor -> small camera movement
  scene/Daylight.kt        light over the scene by time of day
  scene/SceneBackground.kt scene behind the launcher, settings thumbnails
  scene/SceneWallpaperService.kt  live wallpaper using the same scenes
```
