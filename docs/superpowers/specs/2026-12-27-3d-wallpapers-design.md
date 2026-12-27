# Cascade 5.3: 3D wallpapers made with Blender

**Why:** the background should feel alive, deep and cozy. The 16 existing scenes are flat shapes drawn by the phone.

**What the user sees:** three new scenes, next to the existing ones (which all stay):
1. *Mountain lake*: cabin with warm windows, jetty, lantern, boat; glittering water, smoke.
2. *Winter village*: snowy houses, string lights, falling snow.
3. *Magic forest*: glowing mushrooms, a brook, fireflies, mist.

**How they move**
- Depth: near layers move more than far ones, when swiping pages and when tilting the phone. Tilt can be switched off.
- Light: lanterns and windows flicker and really light their surroundings (separate light pass).
- Battery: nothing runs while the background isn't visible, the sensor included.
- Also in the live wallpaper (home and, where the phone allows it, lock screen).

**Constraints:** no new permissions, no internet access, minSdk 26, drawing stays on the render thread, app about 8-12 MB.

**Not included:** camera flights, changes to the existing scenes.

**Approaches**
- *3D layers (chosen by the user):* rendered once in Blender, moved by the app. Reacts to the user, has no visible loop, small. The camera only moves a little.
- *Video loop:* any movement possible, but can't react and makes the app much larger.

**Left to the builder:** layer count, image format and size, which movements are drawn by the app (smoke, snow, fireflies, water) and which come from the render.
