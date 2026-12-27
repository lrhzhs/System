# 3D wallpapers (Cascade 5.3) Implementation Plan

**Goal:** three layered 3D scenes, rendered in Blender, moved by the app.

**Architecture:** `launcher/art/*.py` builds each scene and renders it layer by layer: a base picture (lamps off) and, where light falls, a "warm" picture (lamps on minus lamps off) that the app adds on top with flickering strength. `scene/LayeredScene.kt` reads `assets/scenes/<name>/scene.json` and draws the layers with depth-dependent shift, water and wind as bitmap meshes, and particles in code.

**Tech Stack:** Blender 5.3 (`bpy`), Kotlin, android.graphics.Canvas, SensorManager.

**Spec:** docs/superpowers/specs/2026-12-27-3d-wallpapers-design.md

**Execution:** inline, by the session that wrote it (the user asked to build it right away).

## Global Constraints
- No new permissions, no INTERNET. minSdk 26. App about 8-12 MB.
- All existing scenes, looks and settings stay as they are.
- Nothing is decoded or drawn on the main thread on a phone.
- The sensor runs only while the scene is visible and animated.

## Review Focus
1. Very wide or very tall screens: layers must cover the screen at every tilt and page (no gaps at the edges).
2. Software canvas (hardware canvas refused): hardware bitmaps can't be drawn there.
3. "Animation off": the picture must still appear once decoding is done.
4. Phone lying flat or held sideways: the neutral position adapts, the picture never sticks at the edge.
5. A phone without a gravity sensor: works, just without tilt.

## Tasks
- [ ] **1 Art.** `launcher/art/{kit,lake,village,magic,render}.py` -> `app/src/main/assets/scenes/<name>/{scene.json,*.webp,thumb.webp}`. Check: recomposed layers look like the full render.
- [ ] **2 Renderer.** `scene/SceneFile.kt` (`data class SceneLayer`, `SceneFile.parse(json)`, `coverFrame(w,h)`), `scene/LayeredScene.kt : SceneRenderer`, `Scenes.create(scene, assets)`. Tests: `SceneFileTest` (coverage at all extremes and aspect ratios for all three scenes; files exist), software canvas draws.
- [ ] **3 Tilt.** `scene/Tilt.kt` (`class TiltFilter { fun add(x,y,z) ; x ; y }`, `class TiltSensor`), `SceneRenderer.tilt(x,y)`, setting `tiltScene` (default on), backup included. Tests: `TiltFilterTest` (still phone -> 0, quick tilt -> moves, held tilt -> back to 0, bounded).
- [ ] **4 App.** Enum entries `LAKE, VILLAGE, MAGIC`, names (de/en), accents, picker first, looks, switch. Tests: screenshots of each scene and the settings.
- [ ] **5 Release.** Version 5.3.0 (code 22), README, full suite, both APKs, size and manifest check.
