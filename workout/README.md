# THE SYSTEM — Training

Workout tracker in THE SYSTEM style. Static files only, works offline once opened.

## What it does

- **Body**: front and back anatomy with 17 muscle groups. Each muscle is coloured by
  fatigue: green = ready, yellow = recovering, orange = tired, red = exhausted (rest).
  Tap a muscle to see its fatigue, when it will have recovered, and its best exercises.
- **Gallery**: 873 exercises with photos, instructions and primary/secondary muscles.
  Filter by muscle, equipment and type, or show only exercises for recovered muscles.
  **+ Own exercise** adds your own, with a photo and muscles picked on the body.
- **Workouts**: build routines (sets × reps), see which muscles each one hits and how
  ready they are. **Start** opens the live log: reps, weight and RPE per set, a rest timer,
  and a live fatigue map.
- **Log**: session history, sets per muscle over the last 7 days, settings and backup.

## How fatigue is calculated

Each ticked set adds fatigue to the muscles it works: 100 % of the load to primary muscles
and 50 % to secondary ones. The load grows with effort (RPE 6–10), with reps, and a little
with weight relative to your best on that exercise. Fatigue then wears off over time: about
30 h for small muscles (forearms, calves, abs) and up to 72 h for big ones (quads,
hamstrings, lower back). You can make recovery slower or faster in Settings.

## Putting it on your phone

Same as THE SYSTEM: upload this `workout` folder to the GitHub Pages repo, then open
`https://<your-username>.github.io/<repo>/workout/` and choose *Add to Home Screen*.

Or install the Android app: `apk/Training-v1.0.apk` (see `android/README.md`).

Data is stored on the device (`localStorage`). Use **Log → Export backup** to keep a copy.

## Credits

Exercise photos and instructions: [free-exercise-db](https://github.com/yuhonas/free-exercise-db),
released into the public domain. A 480 px copy of every photo is bundled in `img/`, so the
app works offline; a missing photo falls back to the original on GitHub.
