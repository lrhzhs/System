"""Things several scenes use."""
import math, random
import numpy as np
from kit import *


def place_many(w, meshes, spots, ground, sizes, sink=.3, kind=None, lean=.03, ok=lambda x, y: True):
    for x, y in spots:
        if ok(x, y): w.place(w.rnd.choice(meshes), (x, y, ground(x, y) - sink), w.rnd.uniform(*sizes), kind=kind, lean=lean)


def scatter(w, n, x0, x1, y0, y1):
    return [(w.rnd.uniform(x0, x1), w.rnd.uniform(y0, y1)) for _ in range(n)]


def leafy_meshes(w, count, leaf, bark, blobs=11, blob=.17, spread=.27, low=.46, tag='leafy'):
    """Broad-leaved trees, height 1: a forked trunk with clumps of leaves."""
    import bmesh
    out = []
    for k in range(count):
        r = random.Random(700 + k * 13 + blobs); bm = bmesh.new()
        def limb(a, b, ra, rb, seg=7):
            a, b = Vector(a), Vector(b); q = (b - a).to_track_quat('Z', 'Y'); rings = []
            for p, rr in ((a, ra), (b, rb)): rings.append([bm.verts.new(p + q @ Vector((rr * math.cos(i * 2 * math.pi / seg), rr * math.sin(i * 2 * math.pi / seg), 0))) for i in range(seg)])
            for i in range(seg): bm.faces.new((rings[0][i], rings[0][(i + 1) % seg], rings[1][(i + 1) % seg], rings[1][i])).material_index = 1
        bend = Vector((r.uniform(-.05, .05), r.uniform(-.05, .05), .42)); limb((0, 0, -.04), bend * .5, .042, .03); limb(bend * .5, bend, .03, .025)
        for i in range(blobs):
            a = i * 2.399 + r.random(); q = i / max(1, blobs - 1); d = spread * math.sqrt(1 - (q * 1.7 - .75) ** 2 * .75) * r.uniform(.75, 1.05)
            c = Vector((d * math.cos(a), d * math.sin(a), low + q * (.95 - low)))
            if i % 3 == 0: limb(bend * .95, c, .016, .006, 5)
            n0 = len(bm.verts); size = blob * r.uniform(.78, 1.2)
            made = bmesh.ops.create_icosphere(bm, subdivisions=2, radius=1)
            off = Vector((r.random() * 50, k, i))
            for v in made['verts']: v.co = c + Vector((v.co.x, v.co.y, v.co.z * .8)) * size * (1 + .42 * noise.noise(v.co * 2.1 + off))
        me = bpy.data.meshes.new(tag); bm.to_mesh(me); bm.free(); me.materials.append(leaf); me.materials.append(bark); out.append(me)
    return out


def tuft_mesh(mat, blades=9, height=1.0, spread=.35, width=.035, seed=1):
    r = random.Random(seed); v, f = [], []
    for i in range(blades):
        a = r.random() * 6.28; x, y = r.uniform(-.12, .12), r.uniform(-.12, .12); h = height * r.uniform(.6, 1.1); o = spread * r.uniform(.3, 1); b = len(v)
        for t in (0, .5, 1):
            cx, cy = x + o * t * t * math.cos(a), y + o * t * t * math.sin(a); half = width * (1 - t) + .002
            v += [(cx - half * math.sin(a), cy + half * math.cos(a), h * t), (cx + half * math.sin(a), cy - half * math.cos(a), h * t)]
        f += [(b, b + 1, b + 3, b + 2), (b + 2, b + 3, b + 5, b + 4)]
    me = bpy.data.meshes.new('tuft'); me.from_pydata(v, [], f); me.materials.append(mat); return me


def rocks(w, spots, sizes, mat, flat=.65, detail=2):
    for i, (x, y, z) in enumerate(spots): w.ball((x, y, z), w.rnd.uniform(*sizes), mat, (1, w.rnd.uniform(.7, 1.1), flat), detail, .5, False, i)


def rocky(low, high, z0, z1):
    """Mountain with snow where it is high and not too steep."""
    def f(n, l, b):
        geo = n.new('ShaderNodeNewGeometry'); s = n.new('ShaderNodeSeparateXYZ'); p = n.new('ShaderNodeSeparateXYZ')
        l.new(geo.outputs['Normal'], s.inputs[0]); l.new(geo.outputs['Position'], p.inputs[0])
        a = n.new('ShaderNodeMapRange'); a.inputs['From Min'].default_value, a.inputs['From Max'].default_value = .42, .6
        c = n.new('ShaderNodeMapRange'); c.inputs['From Min'].default_value, c.inputs['From Max'].default_value = z0, z1
        m = n.new('ShaderNodeMath'); m.operation = 'MULTIPLY'; mix = n.new('ShaderNodeMix'); mix.data_type = 'RGBA'; q = [i for i in mix.inputs if i.type == 'RGBA']
        q[0].default_value, q[1].default_value = srgb(low), srgb(high)
        l.new(s.outputs['Z'], a.inputs['Value']); l.new(p.outputs['Z'], c.inputs['Value']); l.new(a.outputs[0], m.inputs[0]); l.new(c.outputs[0], m.inputs[1]); l.new(m.outputs[0], mix.inputs[0])
        l.new([o for o in mix.outputs if o.type == 'RGBA'][0], b.inputs['Base Color'])
    return f


def mountains(w, mat, y0=260, y1=610, height=80, peak_x=0, seed=0, base=.6):
    mid = (y0 + y1) / 2; half = (y1 - y0) / 2
    def f(x, y):
        e = max(0, 1 - abs((y - mid) / half)) ** 1.1
        return -4 + e * (base + .45 * math.exp(-((x - peak_x) / 58) ** 2)) * height * (.35 + .55 * ridged(x + seed, y, .0112))
    w.terrain('peaks', -330, 330, y0, y1, 150, 80, f, mat)


def water(w, color, x0=-200, x1=200, y0=-45, y1=175, scale=.55, bump=.10, rough=.06, stretch=(.35, 1.5)):
    def ripples(n, l, b):
        tc = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (*stretch, 1)
        nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = scale; nz.inputs['Detail'].default_value = 4
        bp = n.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = bump; bp.inputs['Distance'].default_value = .35
        l.new(tc.outputs['Object'], mp.inputs[0]); l.new(mp.outputs[0], nz.inputs['Vector']); l.new(nz.outputs[0], bp.inputs['Height']); l.new(bp.outputs[0], b.inputs['Normal'])
        b.inputs['Specular IOR Level'].default_value = .9
    w.terrain('water', x0, x1, y0, y1, 2, 2, lambda x, y: 0, w.mat('water', color, rough, custom=ripples), kind='water')


def deer(w, pos, turn, s, color='#9a6a48'):
    fur = w.mat('fur' + color, color, .9); pale = w.mat('furpale', '#e8d8c4', .9); horn = w.mat('horn', '#5a4334', .8)
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x * s, y * s, z * s)); e = (0, 0, turn)
    def b(c, r, sc, m=fur, rot=(0, 0, 0)):
        o = w.ball(at(*c), r * s, m, sc, 3); o.rotation_euler = (M @ Euler(rot).to_matrix()).to_euler()
    b((0, 0, 1.15), .36, (1.75, .82, .95)); b((.5, 0, 1.25), .3, (.9, .8, 1.15)); b((-.6, 0, 1.3), .12, (1, .7, 1), pale)
    w.tube([at(.55, 0, 1.3), at(.78, 0, 1.75), at(.86, 0, 2.05)], .15 * s, fur, taper=.7); b((.98, 0, 2.12), .16, (1.45, .75, .8), rot=(0, .3, 0)); b((1.17, 0, 2.05), .07, (1, .8, .8), horn)
    for y in (-.13, .13):
        b((.85, y * 1.4, 2.27), .08, (.5, 1.3, .8))
        w.tube([at(.86, y * .6, 2.24), at(.72, y * 2.2, 2.62), at(.86, y * 3.4, 3.0)], .026 * s, horn, taper=.4)
        w.tube([at(.76, y * 1.9, 2.52), at(1.0, y * 2.4, 2.8)], .02 * s, horn, taper=.3); w.tube([at(.74, y * 2.6, 2.75), at(.6, y * 3.4, 3.0)], .02 * s, horn, taper=.3)
        for x in (.5, -.45): w.tube([at(x, y, 1.0), at(x + .03, y, .5), at(x, y, 0)], .062 * s, fur, taper=.55)


def arch_bridge(w, a, b, rise, width, deck, rail, post=1.0, snow=None):
    """Curved bridge from a to b."""
    a, b = Vector(a), Vector(b); d = (b - a); L = d.length; ang = math.atan2(d.y, d.x); n = int(L / .42); side = Vector((-d.y, d.x, 0)).normalized()
    pt = lambda t: a.lerp(b, t) + Vector((0, 0, rise * 4 * t * (1 - t)))
    for i in range(n + 1):
        t = i / n; s = -math.atan2(rise * 4 * (1 - 2 * t), L)
        w.box(pt(t), (.40, width, .14), deck, (0, s, ang), .02)
        if snow: w.box(pt(t) + Vector((0, 0, .13)), (.46, width * .96, .16), snow, (0, s, ang), .05)
    for sd in (-1, 1):
        off = side * sd * (width / 2 - .08); q = [pt(i / 16) + off for i in range(17)]
        w.tube([p + Vector((0, 0, post)) for p in q], .085, rail); w.tube([p + Vector((0, 0, post * .55)) for p in q], .05, rail); w.tube([p - Vector((0, 0, .2)) for p in q], .16, rail)
        if snow: w.tube([p + Vector((0, 0, post + .1)) for p in q], .085, snow)
        for i in range(0, 17, 2): w.lathe([(.09, -.3), (.09, post + .12), (.12, post + .14), (.0, post + .3)], rail, q[i], 8)


def pagoda(w, pos, turn, s, tiers=3, wall='#b8483c', roof='#2e3346', lights=150, snow=False):
    red = w.mat('pagoda' + wall, wall, .7); tile = w.mat('tile' + roof, roof, .6); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6); gold = w.mat('gold', '#e0b050', .35, metallic=.8); stone = w.mat('plinth', '#8a8a94', .9)
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x * s, y * s, z * s))
    def bx(c, size, m, bevel=.03): o = w.box(at(*c), [q * s for q in size], m, (0, 0, turn), bevel * s)
    bx((0, 0, .1), (7.4, 7.4, 1.0), stone); z = .6; half = 2.5
    for k in range(tiers):
        h = 2.3 - .15 * k; bx((0, 0, z + h / 2), (half * 2, half * 2, h), glass if False else red)
        for i in range(-1, 2):
            for sx, sy in ((i * half * .62, -half - .03), (half + .03, i * half * .62), (-half - .03, i * half * .62)):
                bx((sx, sy, z + h * .5), (half * .42 if abs(sy) > half else .08, .08 if abs(sy) > half else half * .42, h * .55), glass, .0)
        for cx in (-half, half):
            for cy in (-half, half): bx((cx, cy, z + h / 2), (.26, .26, h), tile)
        z += h
        prof = [(half * 1.95, .0), (half * 1.42, .28), (half * .98, .75), (half * .72, 1.25)]
        o = w.lathe([(r_ * 1.0, q) for r_, q in prof], tile, at(0, 0, z - .12), 4, smooth=False, scale=s); o.rotation_euler = (0, 0, turn + math.pi / 4)
        o = w.lathe([(half * 1.95, 0), (half * 1.95, -.14), (half * 1.2, -.05)], gold, at(0, 0, z - .1), 4, smooth=False, scale=s); o.rotation_euler = (0, 0, turn + math.pi / 4)
        for cx in (-1, 1):
            for cy in (-1, 1): w.tube([at(cx * half * 1.2, cy * half * 1.2, z + .05), at(cx * half * 1.42, cy * half * 1.42, z), at(cx * half * 1.55, cy * half * 1.55, z + .35)], .07 * s, gold, taper=.5)
        w.light('POINT', at(0, -half - 1.1, z - .9), '#ff9d4a', lights * s * s * .55, .3, warm=True)
        z += .95; half *= .80
    w.lathe([(.5, 0), (.12, .5), (.12, 1.6), (.3, 1.75), (.1, 1.95), (.22, 2.15), (0, 3.0)], gold, at(0, 0, z - .1), 12, scale=s)


def stone_lantern(w, pos, s=1.0, light=60):
    st = w.mat('lanternstone', '#8d929c', .95); P = Vector(pos)
    w.lathe([(.42, -.2), (.42, .15), (.17, .3), (.15, 1.1), (.4, 1.25), (.4, 1.36), (0, 1.36)], st, P, 6, smooth=False, scale=s)
    w.lathe([(.24, 1.36), (.24, 1.8), (0, 1.8)], w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=12), P, 6, smooth=False, scale=s)
    w.lathe([(.62, 1.78), (.5, 1.9), (.16, 2.2), (.1, 2.42), (0, 2.5)], st, P, 6, smooth=False, scale=s)
    w.light('POINT', P + Vector((0, -.7 * s, 1.6 * s)), '#ff9d4a', light * s * s, .2, warm=True); w.points.setdefault('halos', []).append((P + Vector((0, 0, 1.6 * s)), w.layer, .8 * s))


def windmill(w, pos, turn, s):
    wall = w.mat('mill', '#d8cbb4', .9); cap = w.mat('millcap', '#7a4a3a', .8); wood = w.mat('millwood', '#5c4334', .8); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6); cloth = w.mat('sail', '#efe6d4', .9)
    P = Vector(pos); w.lathe([(2.3, -1), (2.1, 1), (1.45, 7), (1.45, 7.2)], wall, P, 20, scale=s); w.lathe([(1.75, 7.1), (1.6, 7.5), (.9, 8.7), (0, 9.2)], cap, P, 20, scale=s)
    M = Euler((0, 0, turn)).to_matrix(); hub = P + M @ Vector((0, -1.9, 7.5)) * s; w.tube([P + Vector((0, 0, 7.5 * s)), hub], .14 * s, wood)
    for i in range(4):
        a = .5 + i * math.pi / 2; R = M @ Euler((0, a, 0)).to_matrix(); at = lambda x, z: hub + R @ Vector((x, 0, z)) * s
        w.tube([hub, at(0, 5.6)], .07 * s, wood); o = w.box(at(.5, 3.2), (.95 * s, .04 * s, 4.4 * s), cloth); o.rotation_euler = R.to_euler()
        for k in range(8):
            o = w.box(at(.5, 1.2 + k * .58), (1.05 * s, .07 * s, .06 * s), wood); o.rotation_euler = R.to_euler()
    for x, z in ((0, 1.6), (.2, 4.4)): o = w.box(P + M @ Vector((x, -2.02 + .11 * z, z)) * s, (.75 * s, .2 * s, 1.0 * s), glass, (0, 0, turn))
    w.light('POINT', P + M @ Vector((0, -3.4, 2)) * s, '#ff9d4a', 90 * s * s, .3, warm=True)


# ---- colours in the sky, added by the app over the gradient -------------------------------------

def cloudy(wd, h, f, octaves=6, seed=0, warp=.0):
    """Soft noise 0..1 as a picture, without any library."""
    rng = np.random.default_rng(seed); y, x = np.mgrid[0:h, 0:wd].astype(np.float32); x /= wd; y /= wd
    def layer(x, y, k):
        g = rng.random((256, 256)).astype(np.float32); xi, yi = np.floor(x * k).astype(int), np.floor(y * k).astype(int); fx, fy = x * k - xi, y * k - yi
        fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy); q = lambda a, b: g[(yi + b) % 256, (xi + a) % 256]
        return (q(0, 0) * (1 - fx) + q(1, 0) * fx) * (1 - fy) + (q(0, 1) * (1 - fx) + q(1, 1) * fx) * fy
    if warp: x, y = x + warp * (layer(x, y, 3) - .5), y + warp * (layer(x, y, 3) - .5)
    out = sum(layer(x + 5, y + 5, f * 2 ** o) * .5 ** o for o in range(octaves)); return out / sum(.5 ** o for o in range(octaves))


def sky_stars(img, n, seed, bright=1.0, mask=None):
    rng = np.random.default_rng(seed); h, wd = img.shape[:2]
    for _ in range(n):
        x, y = rng.integers(1, wd - 1), rng.integers(1, h - 1); b = rng.random() ** 3 * bright
        if mask is not None and rng.random() > mask[y, x]: continue
        img[y, x] += b * np.array([1, .96, .9]) if rng.random() < .5 else b * np.array([.85, .92, 1])
        img[y, x - 1] += b * .25; img[y, x + 1] += b * .25; img[y - 1, x] += b * .25; img[y + 1, x] += b * .25
    return img


def milky_way(wd, h, angle=.62, center=.42, strength=1.0, seed=4, fade=.62):
    y, x = np.mgrid[0:h, 0:wd].astype(np.float32); u, v = x / wd - .5, y / wd - center * h / wd
    d = v * math.cos(angle) + u * math.sin(angle) ; n = cloudy(wd, h, 3, seed=seed, warp=.25); dust = cloudy(wd, h, 5, seed=seed + 9, warp=.4)
    band = np.exp(-(d / .23) ** 2) * (.35 + .9 * n); lane = np.exp(-((d + .02) / .07) ** 2) * np.clip(dust * 2.2 - .7, 0, 1); band = np.clip(band - .75 * lane, 0, 1)
    core = np.exp(-(d / .10) ** 2) * n
    img = band[..., None] * np.array([.30, .36, .62]) * .75 + core[..., None] * np.array([.62, .42, .46]) * .5
    img = sky_stars(img * strength, 5200, seed, .95, np.clip(band * 1.3 + .10, 0, 1))
    return img * np.clip((fade - y / h) / .22, 0, 1)[..., None]
