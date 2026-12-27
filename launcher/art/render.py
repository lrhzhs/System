"""python render.py <scene> preview|final <out folder>

final writes what the app needs: every depth layer as its own picture (lamps off), the light
the lamps add to it as a second picture, a thumbnail and scene.json with positions.
"""
import json, math, os, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from bpy_extras.object_utils import world_to_camera_view

W, H = 960, 2080         # the part a phone shows
MX, MY = 136, 52         # spare room around it for the movement


def setup(w, width, height, samples):
    s = w.scene
    s.render.engine = 'CYCLES'; s.cycles.device = 'CPU'; s.cycles.samples = samples
    s.cycles.use_denoising = True; s.cycles.denoiser = 'OPENIMAGEDENOISE'; s.cycles.denoising_quality = 'BALANCED'; s.cycles.denoising_prefilter = 'FAST'; s.cycles.use_adaptive_sampling = True
    s.cycles.max_bounces = 6; s.cycles.sample_clamp_indirect = 4; s.cycles.caustics_reflective = False; s.cycles.caustics_refractive = False
    s.render.resolution_x, s.render.resolution_y = width, height
    s.render.use_persistent_data = True
    s.view_settings.view_transform = 'AgX'
    try: s.view_settings.look = 'AgX - Medium High Contrast'
    except TypeError: pass
    s.render.image_settings.file_format = 'PNG'


def shot(w, path, part=None):
    """part: (x0, y0, x1, y1) as shares of the picture, y from the top. The rest stays empty."""
    from PIL import Image
    r = w.scene.render; r.filepath = path; r.use_border = part is not None; r.use_crop_to_border = False
    if part: r.border_min_x, r.border_min_y, r.border_max_x, r.border_max_y = part[0], 1 - part[3], part[2], 1 - part[1]
    bpy.ops.render.render(write_still=True)
    return np.asarray(Image.open(path).convert('RGBA')).astype(np.float32) / 255


def used(w, path):
    """Where the visible objects are, found with a tiny picture: denoising empty space is slow."""
    r, c = w.scene.render, w.scene.cycles; keep = r.resolution_x, r.resolution_y, c.samples
    r.resolution_x, r.resolution_y, c.samples, c.use_denoising = keep[0] // 8, keep[1] // 8, 4, False
    a = shot(w, path)[..., 3]; r.resolution_x, r.resolution_y, c.samples = keep; c.use_denoising = True
    x0, y0, x1, y1 = crop(a > .002); h, wd = a.shape
    return max(0, (x0 - 2) / wd), max(0, (y0 - 2) / h), min(1, (x1 + 2) / wd), min(1, (y1 + 2) / h)


def crop(mask):
    ys, xs = np.where(mask)
    if len(ys) == 0: return None
    return max(0, xs.min() - 2), max(0, ys.min() - 2), min(mask.shape[1], xs.max() + 3), min(mask.shape[0], ys.max() + 3)


def final(w, name, out):
    from PIL import Image, ImageFilter
    os.makedirs(out, exist_ok=True); tmp = f'{out}/../_{name}.png'
    FW, FH = W + 2 * MX, H + 2 * MY
    setup(w, FW, FH, int(os.environ.get('SAMPLES', 24)))
    c = w.cam.data; c.angle = 2 * math.atan(math.tan(c.angle / 2) * FH / H)
    s = w.scene; every = [o for l in w.layers.values() for o in l]
    def lamps(on):
        for target, attr, value in w.warm: setattr(target, attr, value if on else 0)

    for o in every: o.visible_camera = False
    s.cycles.samples, keep = 1, s.cycles.samples; s.render.resolution_x = 8
    sky = shot(w, tmp)[:, 4, :3]
    s.cycles.samples = keep; s.render.resolution_x = FW; s.render.film_transparent = True
    hexa = lambda c: '#%02x%02x%02x' % tuple(int(round(float(v) * 255)) for v in c)
    stops = [[round(i / 27, 4), hexa(sky[int(MY + i / 27 * (H - 1))])] for i in range(28)]
    picture = np.repeat(sky[:, None, :], FW, 1).copy()

    # ONLY=near,far: render just these again and keep the others from last time
    only = os.environ.get('ONLY'); before = {l['name']: l for l in json.load(open(f'{out}/scene.json'))['layers']} if only else {}
    layers = []; seen_water = False
    for lname, objs in w.layers.items():
        t = time.time(); water = lname == 'water'; seen_water |= water
        if only and lname not in only.split(','):
            e = before[lname]; layers.append(e)
            for file, box, light in ((lname, e['box'], False), (lname + '_light', e.get('light'), True)):
                if not box: continue
                x0, y0, x1, y1 = box[0] + MX, box[1] + MY, box[2] + MX, box[3] + MY
                q = np.asarray(Image.open(f'{out}/{file}.webp').convert('RGBA').resize((x1 - x0, y1 - y0))).astype(np.float32) / 255; p = picture[y0:y1, x0:x1]
                picture[y0:y1, x0:x1] = np.clip(p + q[..., :3], 0, 1) if light else p * (1 - q[..., 3:]) + q[..., :3] * q[..., 3:]
            continue
        for o in every:
            o.visible_camera = o in objs
            o.is_holdout = False
        if seen_water and not water:
            for o in w.layers['water']: o.visible_camera = o.is_holdout = True
        lamps(False); part = used(w, tmp); base = shot(w, tmp, part)
        if lname in w.dark: full = base      # no lamp reaches it: one picture is enough
        else: lamps(True); full = shot(w, tmp, part)
        if lname in w.blur:
            base, full = (np.asarray(Image.fromarray((q * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(w.blur[lname]))).astype(np.float32) / 255 for q in (base, full))
        a = base[..., 3:]
        glow = np.clip(full[..., :3] - base[..., :3] - 1.5 / 255, 0, 1) * a
        # lamps shine into the air around them a little
        im = Image.fromarray((glow * 255).astype(np.uint8))
        for radius, k in ((7, .22), (30, .20), (80, .12)):
            glow = glow + k * np.asarray(im.filter(ImageFilter.GaussianBlur(radius))).astype(np.float32) / 255
        glow = np.clip(glow, 0, 1) * calm(w)
        picture = picture * (1 - a) + base[..., :3] * a; picture = np.clip(picture + glow, 0, 1)
        d = w.depth[lname]; d = list(d) if isinstance(d, tuple) else [d, d]
        x0, y0, x1, y1 = crop(base[..., 3] > .004)
        Image.fromarray((base[y0:y1, x0:x1] * 255 + .5).astype(np.uint8)).save(f'{out}/{lname}.webp', quality=93, method=6, alpha_quality=100)
        e = dict(name=lname, depth=d, box=[int(x0) - MX, int(y0) - MY, int(x1) - MX, int(y1) - MY])
        moves = getattr(w, 'moves', {})
        if water: e['move'] = 'water'
        elif lname in moves: e['move'] = moves[lname]
        g = crop(glow.max(-1) > 5 / 255)
        if g and glow.max() > .06:
            x0, y0, x1, y1 = g
            im = Image.fromarray((glow[y0:y1, x0:x1] * 255 + .5).astype(np.uint8))
            if lname in getattr(w, 'soft', ()): im = im.resize((im.width // 2, im.height // 2), Image.LANCZOS)  # only a glow: saves memory
            im.save(f'{out}/{lname}_light.webp', quality=90, method=6)
            e['light'] = [int(x0) - MX, int(y0) - MY, int(x1) - MX, int(y1) - MY]
        layers.append(e); print(name, lname, e, round(time.time() - t), 's', flush=True)

    names = list(w.layers)
    def at(p):
        q = world_to_camera_view(s, w.cam, p)
        return [round((q.x * FW - MX) / W, 4), round(((1 - q.y) * FH - MY) / H, 4)]
    pts = dict(smoke=[], halo=[], glow=[], fire=[], beam=[], steam=[])
    near = lambda p: 20 / (p - w.cam.location).length
    for key in ('fire', 'beam'):
        for p, l, k in w.points.pop(key, []): pts[key].append(at(p) + [names.index(l), round(near(p) * k, 4)])
    for p, l, k in w.points.pop('steam', []): pts['steam'].append(at(p) + [names.index(l), round(near(p) * k, 4)])
    for key, v in w.points.items():
        if key == 'chimneys': pts['smoke'] += [at(p) + [names.index(l), round(20 / q, 4)] for p, l in v for q in [(p - w.cam.location).length]]
        elif key == 'glows': pts['glow'] += [at(p) + [names.index(l), round(sz * 20 / (p - w.cam.location).length, 3), col] for p, l, col, sz in v]
        elif key == 'halos': pts['halo'] += [at(p) + [names.index(l), round(near(p) * k, 4)] for p, l, k in v]
        else: pts['halo'].append(at(v[0]) + [names.index(v[1]), round(20 / (v[0] - w.cam.location).length, 4)])
    if w.skyglow is not None:
        g = np.clip(w.skyglow(W // 2, H // 2), 0, 1)
        Image.fromarray((g * 255 + .5).astype(np.uint8)).save(f'{out}/sky_light.webp', quality=90, method=6)
    json.dump(dict(frame=[W, H], sky=stops, skyLight=w.skyglow is not None, moon=w.sky.get('moon'), sun=w.sky.get('sun'), stars=w.sky.get('stars', 0), mist=w.mist, mists=w.mists, fx=w.fx, layers=layers, points=pts), open(f'{out}/scene.json', 'w'), indent=1)
    im = Image.fromarray((picture[MY:MY + H, MX:MX + W] * 255).astype(np.uint8))
    im.save(f'{out}/../{name}_check.png'); im.resize((270, 585), Image.LANCZOS).save(f'{out}/thumb.webp', quality=86, method=6)
    os.remove(tmp)


def calm(w):
    """w.calm = (y, k): lamps above y only shine with share k, where the app names are written."""
    y, k = getattr(w, 'calm', None) or (0, 1)
    if k == 1: return 1
    q = np.clip((np.arange(H + 2 * MY) - MY) / H - y, 0, .08) / .08
    return (k + (1 - k) * q)[:, None, None].astype(np.float32)


def heal(out):
    """What a layer in front hides gets no light and is black: water under the banks, ground under
    the hills in front. It shows when the layers shift, so continue the open surface there."""
    from PIL import Image, ImageFilter
    info = json.load(open(f'{out}/scene.json')); every = info['layers']; full = (H + 2 * MY, W + 2 * MX)
    def alpha(l):
        a = np.zeros(full, np.uint8); b = l['box']; a[b[1] + MY:b[3] + MY, b[0] + MX:b[2] + MX] = np.asarray(Image.open(f"{out}/{l['name']}.webp").convert('RGBA'))[..., 3]; return a
    for i, l in enumerate(every[:-1]):
        x0, y0, x1, y1 = l['box']; h, wd = y1 - y0, x1 - x0; cut = np.s_[y0 + MY:y1 + MY, x0 + MX:x1 + MX]; hidden = np.zeros((h, wd), bool); water = l['name'] == 'water'
        img = np.asarray(Image.open(f"{out}/{l['name']}.webp").convert('RGBA')).astype(np.float32)
        for o in every[i + 1:]: hidden |= np.asarray(Image.fromarray(alpha(o)).filter(ImageFilter.MaxFilter(9)))[cut] > 8
        if not water:
            solid = img[..., 3] > 250; lit = img[..., :3].max(-1); level = np.median(lit[solid & ~hidden]) if (solid & ~hidden).any() else 0
            black = hidden & (lit < max(9, .3 * level)) & solid
            black = np.asarray(Image.fromarray((black * 255).astype(np.uint8)).filter(ImageFilter.MinFilter(9)).filter(ImageFilter.MaxFilter(61))) > 0   # only large dark areas, with their soft edge
            hidden = black & hidden & solid
        if hidden.mean() < .002: continue
        cols = np.arange(wd); filled = img.copy(); ok = ~hidden & (img[..., 3] > 250)
        for y in range(h):
            open_ = cols[ok[y]]
            if len(open_) < 2: continue
            k = np.clip(np.searchsorted(open_, cols), 1, len(open_) - 1); left, right = open_[k - 1], open_[k]
            filled[y] = np.where(hidden[y][:, None], img[y, np.where(np.abs(cols - left) <= np.abs(right - cols), left, right)], img[y])
        soft = np.asarray(Image.fromarray(filled.astype(np.uint8)).filter(ImageFilter.GaussianBlur(3))).astype(np.float32)
        print('healed', os.path.basename(out), l['name'], f'{hidden.mean():.1%}')
        Image.fromarray(np.where(hidden[..., None], soft, img).astype(np.uint8)).save(f"{out}/{l['name']}.webp", quality=93, method=6, alpha_quality=100)


if __name__ == '__main__':
    name, mode, out = sys.argv[1:4]
    if mode == 'heal': heal(f'{out}/{name}'); sys.exit()
    from scenes import SCENES
    w = SCENES[name]()
    if mode == 'preview':
        k = float(os.environ.get('SIZE', 1)); setup(w, int(480 * k), int(1040 * k), 16)
        w.scene.render.filepath = f'{out}/{name}.png'
        t = time.time(); bpy.ops.render.render(write_still=True); print('TIME', round(time.time() - t, 1), 'objects', len(bpy.data.objects))
    else:
        final(w, name, f'{out}/{name}'); heal(f'{out}/{name}')
