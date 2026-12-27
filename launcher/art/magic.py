"""An enchanted forest: glowing mushrooms, a brook and a little mushroom house."""
import math
from kit import *


def build():
    w = World(haze='#2f7a86', haze_start=26, haze_end=150, haze_max=0.93, seed=11)
    R = w.rnd
    w.ambient([(-1, '#0a1e26'), (-0.02, '#3f9a9c'), (0.10, '#7fd0c0'), (0.24, '#2f7d8c'), (0.5, '#153a58'), (1, '#0b1a38')], 0.55)
    w.camera((0, -30, 7.4), (0, 40, 10.8), 47)
    barks = w.mat('trunk', '#4a4250', .95, vary=.15)

    def bumpy(n, l, b):
        tc = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (5, 5, .7)
        nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 1.6; nz.inputs['Detail'].default_value = 5
        bp = n.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = .8; bp.inputs['Distance'].default_value = .25
        l.new(tc.outputs['Object'], mp.inputs[0]); l.new(mp.outputs[0], nz.inputs['Vector']); l.new(nz.outputs[0], bp.inputs['Height']); l.new(bp.outputs[0], b.inputs['Normal'])
    barkn = w.mat('bark_near', '#54434a', .95, custom=bumpy)
    moss = w.mat('moss', '#3f6b4a', 1.0, vary=.15)
    leaf = w.mat('leafy', '#2d6a5c', .95, vary=.3)

    def tree(x, y, z, r, h, mat, seed, roots=6, crown=None):
        q = random.Random(seed); seg, rings = 26, 22; v, f = [], []
        lean = (q.uniform(-.05, .05), q.uniform(-.03, .03)); ph = q.random() * 6
        for j in range(rings + 1):
            t = (j / rings) ** 1.6; zz = -1 + (h + 1) * t
            flare = 1 + 1.5 * math.exp(-max(0, zz) / (r * 1.2))
            for i in range(seg):
                a = 2 * math.pi * i / seg
                rr = r * (.62 + .38 * (1 - t)) * (1 + (flare - 1) * (.55 + .45 * math.cos(a * roots + ph))) * (1 + .13 * noise.noise(Vector((math.cos(a) * 1.4, math.sin(a) * 1.4, zz * .22 + seed))))
                v.append((x + rr * math.cos(a) + lean[0] * zz + .25 * r * math.sin(zz * .22 + ph), y + rr * math.sin(a) + lean[1] * zz, z + zz))
        for j in range(rings):
            for i in range(seg): a, b = j * seg + i, j * seg + (i + 1) % seg; f.append((a, b, b + seg, a + seg))
        w.mesh('tree', v, f, mat, True)
        for k in range(crown or 0):
            a = q.random() * 6.28; d = q.uniform(r * 2, r * 7); hh = h * q.uniform(.62, .98)
            e = Vector((x + d * math.cos(a), y + d * .7 * math.sin(a), z + hh + d * .25)); s0 = Vector((x + lean[0] * hh, y, z + hh * .86))
            w.tube([s0, s0.lerp(e, .5) + Vector((0, 0, .5)), e], r * .22, mat, taper=.3)
            for _ in range(5): w.ball(e + Vector((q.uniform(-1, 1), q.uniform(-1, 1), q.uniform(-.5, .7))) * r * 1.9, r * q.uniform(1.3, 2.3), leaf, (1, 1, .72), 2, .55, False, q.random() * 9)

    w.layer = 'back'
    fl = w.mat('floor_back', '#2d5a52', 1)
    back = lambda x, y: 1 + .05 * max(0, y - 60) + 1.2 * fbm(x, y, .05)
    w.terrain('back', -90, 90, 58, 170, 70, 40, back, fl)
    for i in range(80):
        x, y = R.uniform(-60, 60), R.uniform(74, 160)
        if abs(x + 1) < 4 + (y - 74) * .035: continue
        tree(x, y, back(x, y), R.uniform(.8, 1.7), 60, barks, i)
    w.layer = 'middle'
    mid = lambda x, y: .9 + 2.2 * min(1, max(0, (abs(x + 2 - 3 * math.sin(y * .07)) - 3) / 14)) + .8 * fbm(x, y, .08)
    w.terrain('mid', -60, 60, 40, 76, 90, 36, mid, w.mat('floor_mid', '#35604c', 1))
    for i, (x, y, r) in enumerate(((-13.5, 54, 1.5), (-8.8, 66, 1.3), (8.6, 58, 1.4), (15.5, 52, 1.8), (13, 70, 1.4), (-19, 60, 1.8), (-22, 50, 1.6), (21, 62, 1.7), (-5, 74, 1.0), (5.6, 73, 1.0))):
        tree(x, y, mid(x, y), r, 46, barks, 200 + i, crown=5)
    for i in range(60):
        x, y = R.uniform(-22, 22), R.uniform(44, 70)
        if abs(x + 2) > 5: w.ball((x, y, mid(x, y)), R.uniform(.7, 1.7), leaf, (1, 1, .7), 2, .5, False, i)
    cup(w, (-7.4, 50, mid(-7.4, 50)), 1.5, '#5fe0d0', 3); cup(w, (6.6, 51, mid(6.6, 51)), 1.25, '#8f8bff', 4)

    w.layer = 'water'
    def ripples(n, l, b):
        tc = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (.7, 1.5, 1)
        nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = .9; nz.inputs['Detail'].default_value = 3
        bp = n.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = .12; bp.inputs['Distance'].default_value = .3
        l.new(tc.outputs['Object'], mp.inputs[0]); l.new(mp.outputs[0], nz.inputs['Vector']); l.new(nz.outputs[0], bp.inputs['Height']); l.new(bp.outputs[0], b.inputs['Normal'])
        b.inputs['Specular IOR Level'].default_value = .9
    w.terrain('brook', -40, 40, -26, 44, 2, 2, lambda x, y: 0, w.mat('brook', '#0c2f38', .05, custom=ripples), kind='water')

    w.layer = 'glade'
    line = lambda y: -1.2 + 3.4 * math.sin(y * .085 + .5)
    def glade(x, y):
        d = abs(x - line(y)); half = 2.3 + .045 * max(0, 20 - y)
        bank = min(1, max(0, (d - half) / 3.2))
        return -.9 + 2.0 * (bank * bank * (3 - 2 * bank)) + .035 * max(0, d - half) + .35 * fbm(x, y, .15) * bank + .02 * max(0, y) * bank
    w.terrain('glade', -40, 40, -14, 48, 170, 130, glade, w.mat('grass', '#3f7350', 1), True)
    mushroom_house(w, (6.2, 26, glade(6.2, 26) - .15), -.3)
    tree(-9.8, 30, glade(-9.8, 30), 1.75, 44, barkn, 301, crown=5); tree(12.6, 34, glade(12.6, 34), 1.7, 44, barkn, 302, crown=5)
    stone = w.mat('pebble', '#6a7686', .8, vary=.2)
    for i in range(120):
        y = R.uniform(-8, 42); sd = R.choice((-1, 1)); x = line(y) + sd * (2.3 + .045 * max(0, 20 - y) + R.uniform(.5, 1.3))
        w.ball((x, y, R.uniform(-.1, .2)), R.uniform(.15, .55), stone, (1, 1, .6), 2, .45, False, i)
    spots = [(-5.4, 19, 1.5, '#5fe0d0'), (-6.7, 21, 1.0, '#5fe0d0'), (-4.9, 16.6, .7, '#5fe0d0'), (-7.6, 26, 1.2, '#8f8bff'), (6.3, 12.5, .95, '#8f8bff'), (7.2, 13.6, .65, '#8f8bff'), (3.4, 32, 1.1, '#5fe0d0'),
             (8.9, 20, .9, '#ff8fb8'), (9.6, 21.2, .6, '#ff8fb8'), (-3.9, 8, .6, '#ff8fb8'), (-4.6, 7, .9, '#ff8fb8'), (-8.8, 14, 1.3, '#5fe0d0'), (7.2, 9, .8, '#5fe0d0'), (-5.2, 33, 1.1, '#5fe0d0')]
    for i, (x, y, s, c) in enumerate(spots): cup(w, (x, y, glade(x, y) - .1), s, c, 20 + i)
    fern(w, R, glade, [(R.uniform(-13, 13), R.uniform(2, 38)) for _ in range(95)], lambda x, y: abs(x - line(y)) > 3.6 and math.hypot(x - 6.2, y - 25) > 3.4 and not (abs(x - 5.6) < 1.8 and y < 25 and y > 14), (.7, 1.35), leaf)
    lily = w.mat('lily', '#4f9a68', .6)
    for x, y, r in ((line(9) + .9, 9, .42), (line(8) - .7, 7.6, .34), (line(15) - 1.0, 15.5, .4), (line(3) + 1.2, 3, .36)): w.lathe([(0, .03), (r, .03)], lily, (x, y, .02), 14)

    w.layer = 'near'
    dark = w.mat('bark_front', '#2a242c', .95, custom=bumpy); ground = w.mat('ground', '#142b27', 1)
    front = lambda x, y: -.8 + 3.3 * max(0, 1 - math.hypot((x + 5.4) / 4.6, (y + 13) / 6)) ** .7 + 3.0 * max(0, 1 - math.hypot((x - 5.2) / 3.8, (y + 14) / 5)) ** .7
    w.terrain('front', -14, 14, -20, -5, 90, 45, front, ground, True)
    tree(-6.0, -10, 0, .95, 26, dark, 401, crown=0)
    nl = w.mat('leaf_near', '#17392f', .95, vary=.25)
    fern(w, R, front, [(R.uniform(-7, 7), R.uniform(-17, -10)) for _ in range(60)], lambda x, y: front(x, y) > .1, (.7, 1.3), nl)
    for x, y, s, c in ((-3.5, -14.2, .42, '#5fe0d0'), (-3.05, -14.8, .27, '#5fe0d0'), (3.7, -14.6, .36, '#8f8bff')): cup(w, (x, y, front(x, y) - .05), s, c, int(s * 100), power=.55)
    q = random.Random(5)
    for i in range(34):   # leaves hanging in from the top left
        w.ball((-5.6 + q.uniform(-2.2, 2.6), -10 + q.uniform(-1.5, 1.5), 17.4 + q.uniform(-1.1, 1.6) - .25 * abs(i % 5)), q.uniform(.5, 1.0), nl, (1, 1, .65), 2, .5, False, i)

    w.light('SUN', (0, 0, 50), '#a8fff0', 1.5, .1, aim=(-14, -60, -46))
    w.light('SUN', (0, 0, 50), '#9fc4ff', .8, .4, aim=(16, 50, -20))
    w.sky = dict(moon=None, stars=.35)
    w.dark = ('back',)
    w.soft = ('middle', 'near')
    w.mists = [(0, .56, .16, 9, .42), (1, .60, .10, 14, .42), (2, .668, .055, 16, .55), (3, .70, .07, 20, .18)]
    w.mist = '#8fe0d4'
    w.fx = dict(fireflies=1.0)
    w.depth = dict(back=.018, middle=.036, water=(.036, .125), glade=.062, near=.125)
    return w


def cup(w, pos, s, color, seed, power=1.0):
    """A glowing mushroom."""
    r = random.Random(seed); P = Vector(pos)
    skin = w.mat('stem', '#d9e6dc', .8, sss=.3, emit='#7fd8c8', strength=.08)
    cap = w.mat('cap' + color, color, .45, sss=.4, emit=color, strength=.3); gills = w.mat('gill' + color, '#ffffff', .6, emit=color, strength=2.0)
    lean = Vector((r.uniform(-.2, .2), r.uniform(-.1, .1), 0)) * s
    w.tube([P - Vector((0, 0, .2)), P + lean * .2 + Vector((0, 0, .8 * s)), P + lean + Vector((0, 0, 1.55 * s))], .17 * s, skin, taper=.7)
    top = P + lean + Vector((0, 0, 1.45 * s))
    o = w.lathe([(.02, .02), (.55, .0), (.86, -.06)], gills, top, 24, scale=s); o.rotation_euler = (lean.y, lean.x, 0)
    o = w.lathe([(.86, -.07), (.93, .02), (.84, .26), (.6, .5), (.3, .63), (0, .68)], cap, top, 24, scale=s); o.rotation_euler = (lean.y, lean.x, 0)
    dot = w.mat('dots', '#f4fff8', .5, emit='#ffffff', strength=.6)
    for i in range(7):
        a, t = i * 2.4, r.uniform(.25, .72); w.ball(top + Vector((t * math.cos(a), t * math.sin(a), .66 - .5 * t * t - .02)) * s, .085 * s, dot, (1, 1, .5), 1)
    w.light('POINT', top + Vector((0, -.3 * s, -.35 * s)), color, 26 * s * s * power, .3 * s, warm=True)
    w.points.setdefault('glows', []).append((top, w.layer, color, s))


def fern(w, R, ground, spots, ok, size, mat):
    v0, f0 = [], []
    for k in range(9):
        a = k * 2 * math.pi / 9 + .2 * (k % 2); n = 9
        for i in range(n):
            t = i / (n - 1); out = t * .95; z = .95 * math.sin(t * 2.2) * .8; half = .15 * math.sin(math.pi * min(1, t * .9 + .1)) * (1 if i % 2 else .55)
            for sd in (-1, 1): v0.append((out * math.cos(a) - sd * half * math.sin(a), out * math.sin(a) + sd * half * math.cos(a), z - .03 * abs(sd)))
        b = len(v0) - 2 * n
        for i in range(n - 1): f0.append((b + 2 * i, b + 2 * i + 1, b + 2 * i + 3, b + 2 * i + 2))
    me = bpy.data.meshes.new('fern'); me.from_pydata(v0, [], f0); me.materials.append(mat)
    for x, y in spots:
        if ok(x, y): w.place(me, (x, y, ground(x, y) - .05), R.uniform(*size), lean=.12, name='fern')


def mushroom_house(w, pos, turn):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z))
    wall = w.mat('housewall', '#e8dcc2', .85, sss=.1); red = w.mat('housecap', '#c8483f', .5); white = w.mat('housedot', '#fff4e2', .7)
    wood = w.mat('housewood', '#6a4430', .8); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=7)
    w.lathe([(1.75, -.3), (1.72, .3), (1.5, 1.3), (1.38, 2.3), (1.45, 3.1)], wall, pos, 32)
    w.lathe([(1.4, 3.0), (2.5, 2.82), (2.95, 2.78)], w.mat('housegill', '#d8c4a4', .9), pos, 36)
    w.lathe([(2.95, 2.76), (3.12, 2.95), (2.95, 3.6), (2.35, 4.45), (1.4, 5.1), (.55, 5.4), (0, 5.45)], red, pos, 40)
    r = random.Random(2)
    prof = [(2.98, 3.5), (2.5, 4.3), (1.7, 4.95), (.6, 5.38)]
    for i in range(20):
        a = i * 2.399; rr, z = prof[i % 4]
        w.ball(P + Vector((rr * math.cos(a), rr * math.sin(a), z)), r.uniform(.18, .36), white, (1, 1, .75), 2)
    def disc(x, z, rad, m, out, h=1.0):
        rr = 1.5 + out; a = x / rr
        o = w.lathe([(0, .06), (rad, .06), (rad, -.12)], m, at(rr * math.sin(a), -rr * math.cos(a), z), 20, smooth=False); o.rotation_euler = (math.pi / 2, 0, turn + a); o.scale = (1, h, 1)
    disc(-.55, .95, .66, wood, .10, 1.5); disc(-.55, .95, .54, w.mat('housedoor', '#8a5238', .7), .16, 1.5); disc(-.55, 1.25, .2, glass, .2)
    disc(.85, 1.75, .46, wood, .02); disc(.85, 1.75, .36, glass, .08)
    for q in (-1.4, .0): pass
    w.box(at(1.7, .6, 4.6), (.5, .5, 1.7), w.mat('housestone', '#7c7683', .9), (0, 0, turn), .05); w.points['chimneys'] = [(at(1.7, .6, 5.6), w.layer)]
    for i in range(6): w.ball(at(-.75 - .28 * i * (1 if i % 2 else .4), -2.3 - i * 1.15, -.02 - .03 * i), .5, w.mat('step', '#8a93a0', .85), (1, .8, .2), 2, .3, False, i)
    w.light('POINT', at(-.5, -2.5, 1.7), '#ff9d4a', 210, .3, warm=True); w.light('POINT', at(1.3, -2.4, 1.9), '#ff9d4a', 70, .3, warm=True)
    a = at(-1.7, -2.2, 0); w.lathe([(.06, -.3), (.05, 1.7), (0, 1.7)], wood, a, 8); w.ball(a + Vector((0, 0, 1.85)), .17, w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=20), (1, 1, 1.2), 2)
    w.light('POINT', a + Vector((0, -.3, 1.9)), '#ff9d4a', 60, .2, warm=True); w.points['lamp'] = (a + Vector((0, 0, 1.85)), w.layer)
