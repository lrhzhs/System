# THE SYSTEM — Training (v2.2)

All-in-one training app in THE SYSTEM style. Static files, works offline, also ships as an
Android app (`apk/`, built from `android/`).

## Tabs

- **Home** — hunter card (level, rank E→S, XP, week and day streaks), today's planned workout
  with a readiness score, daily check-in (sleep, energy, soreness), daily quests, water /
  protein / calorie tracking with quick-add foods, bodyweight log with trend.
- **Body** — front and back anatomy with 17 muscle groups. Colour modes: recovery (green →
  red), sets in the last 7 days, or plain map. Tap a muscle for fatigue, time to recover,
  weekly sets and its best exercises.
- **Train** — weekly plan (tap a day to assign a workout), ⚡ workout generator (smart mode
  picks the most recovered split; or full body, upper, lower, push, pull, legs, core),
  program builder from your profile, workout editor (sets × reps × rest), interval timer
  (Tabata, EMOM, HIIT, custom), 1RM and plate calculators.
  The live session shows last performance and a target for today (progressive overload),
  flags personal records, adds warm-up sets, swaps exercises, keeps notes, runs a rest timer
  with sound, vibration and a notification, and ends with a summary (XP, records, feel).
- **Library** — 873 exercises with photos, instructions and muscle maps; filters for muscle,
  equipment, type, your equipment, recovered muscles and favourites; your own exercises.
- **Progress** — training calendar, weekly volume, strength curve per exercise, muscle
  balance, XP per day, personal records, bodyweight chart with 7-day average,
  measurements, progress photos with before/after compare, editable history, achievements.
- **⚙ Settings** — profile and goal, equipment, units, rest, recovery speed, sounds,
  vibration, keep screen on, training reminders (Android), nutrition targets, your own
  daily quests, JSON backup, CSV export, import, reset.

## FocusForest link (Settings → 🌲 Links)

FocusForest syncs to Nextcloud as `focusforest-sync.json` (plus `focusforest-session.json` for the
running timer). Training reads those two files with the same Nextcloud address, user and app
password — read-only, it never writes to FocusForest's data. On start, on resume and every
5 minutes while open (`js/forest.js`):

- finished focus rounds (kind `focus`, ≥ 5 min, newer than the chosen import window) whose task
  matches FocusForest's own STR rule (gym, training, workout, laufen, yoga …) or your extra words
  become sessions with the real start and duration;
- the task name is matched to one of your workouts, else to the workout planned that day: its sets
  are filled from your last numbers and flagged `est` — they count for fatigue, XP and streaks but
  not for records or next targets until you confirm them in Progress → History;
- running, cycling, walking, rowing, rope, boxing, stairs tasks become one cardio entry with the
  real minutes;
- a round that overlaps a session logged in Training (±10 min) links to it instead of duplicating;
- a workout timer running in FocusForest is shown on Home with **Log sets**, which starts the
  session at the timer's start time.

The Android app uses native HTTP (no CORS). In a browser the Nextcloud server would have to allow
CORS, which it does not by default.

## Models

- **Fatigue**: each finished set adds load to its muscles (primary 100 %, secondary 50 %),
  scaled by effort (RPE), reps and weight relative to your best; warm-ups count 30 %.
  It wears off linearly: ~30 h for small muscles up to ~72 h for quads, hamstrings and lower
  back, adjustable in Settings.
- **Records**: heaviest weight and best estimated 1RM (Epley, reps capped at 12) per
  exercise; longest hold or session for timed and cardio work.
- **Next target**: if every working set last time reached the planned reps at RPE ≤ 8.5,
  add one step (2.5 kg barbell/machine, 2 kg dumbbell; 5 lb); otherwise repeat or hold.
- **XP**: working set 5–15 by effort, session 50, record 25, daily quests 10–60, every quest
  in a day +50, achievement 100. Level L needs 60 × L^1.25 XP.
- **Targets**: calories from Mifflin–St Jeor × activity (training days) ± goal; protein
  1.6–2.2 g/kg by goal; water 35 ml/kg. Each can be overridden.

## Data

Stored on the device (`localStorage`, key `system_training_v1`; progress photos in
IndexedDB). v1 data is migrated automatically. Use **Settings → Data → Export backup**.

## Look (v2.2)

`app.css` is the design system: Rajdhani for headings, numbers and labels, Inter for text (both
bundled in `fonts/`, SIL Open Font License), a deep-navy HUD backdrop, rounded glass panels
(corner brackets only on `.panel.hud`), gradient primary buttons, an app bar with the screen title
and level chip, and SVG navigation icons. The anatomy (`anatomy.js`) is drawn with curves, detail
lines and a light sheen. Motion (screen fade, button press, check pop, XP shimmer) is switched
off when the phone asks for reduced motion. Every SVG gradient gets its own id, because Chrome
does not render a gradient that is defined inside a hidden screen.

## Credits

Exercise photos and instructions: [free-exercise-db](https://github.com/yuhonas/free-exercise-db),
public domain. Fonts: Rajdhani (Indian Type Foundry) and Inter (Rasmus Andersson), SIL OFL 1.1. A 480 px copy of every photo is bundled in `img/`; a missing photo falls back
to the original on GitHub. `capacitor.js` is Capacitor's MIT-licensed runtime.
