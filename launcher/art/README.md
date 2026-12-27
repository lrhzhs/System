# 3D wallpapers

All 19 backgrounds are built and rendered in Blender by these scripts. No downloaded models or textures are used.

```
python3 -m venv v && v/bin/pip install bpy pillow numpy   # Blender as a Python module
v/bin/python render.py lake preview out                   # quick look
v/bin/python render.py lake final out                     # what the app needs, a few minutes
cp -r out/lake ../app/src/main/assets/scenes/
```

`final` writes one picture per depth layer with the lamps off, a second one with only the light the lamps add, a thumbnail and `scene.json` (positions, depths, mist). `LayeredScene.kt` puts them together: it shifts the layers by depth, lets the lamps flicker, bends water and trees, and draws smoke, mist, snow and fireflies; `SceneEffects.kt` adds aurora, rain, petals, fish, fire and so on.

- `kit.py`: building blocks (terrain, pines, materials with haze, lights, camera)
- `parts.py`: things several scenes use (mountains, water, leafy trees, pagoda, bridge, windmill, night sky)
- `lake.py`, `village.py`, `magic.py`, `nature.py`, `cozy.py`, `wonder.py`: the scenes; `w.layer = '…'` starts a new layer, from far to near
- `scenes.py`: which name belongs to which scene
- `sprites.py`: fish, leaves, petals and the sky lantern (`python sprites.py out`, goes to `assets/scenes/sprites/`)
