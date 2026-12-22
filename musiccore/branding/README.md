# MusicCore logo

A glossy music note whose flag is a leaf, standing on a small floating forest island,
with fireflies, falling leaves, small glowing notes rising from the trees and rings that
spread over the grass on the beat. It is a real 3D scene (three.js, with bloom) that loops every 6 seconds.

| File | What |
| --- | --- |
| `out/musiccore-logo.png` | Logo with the name, 1024 × 1024 |
| `out/musiccore-logo.mp4` | Animated logo with the name, 1080 × 1080, 6 s loop |
| `out/musiccore-icon.png` | App icon (rounded square), source for `npx tauri icon` |
| `out/musiccore-icon-android.png` | Android adaptive icon foreground (island kept in the safe zone) |
| `../src/ui/assets/logo-loop.*` | Small loop shown in Settings → About |

## Change and render again

`logo.html` + `logo.js` hold the scene (`npm install` brings three.js).
Open it through any static file server on the `musiccore` folder, for example
`npx serve -l 8766 .`, then `http://localhost:8766/branding/logo.html` (add `?mode=icon` or `?mode=adaptive`).

Frames for a video: `node branding/frames.cjs logo 1080 30 /tmp/frames` (see the top of `frames.cjs`).
App icons: `npx tauri icon branding/out/musiccore-icon.png`, then copy the Android
`ic_launcher_foreground.png` files from `musiccore-icon-android.png` (the generated ones crop the note).
