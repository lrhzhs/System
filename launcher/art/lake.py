"""A cabin at a mountain lake, just after sunset."""
import math
from kit import *


def build():
    w = World(haze='#4a5f8c', haze_start=40, haze_end=420, haze_max=0.82, seed=4)
    R = w.rnd
    w.ambient([(-1, '#0c1426'), (-0.02, '#5b6a95'), (0.05, '#ffb48c'), (0.15, '#b880a8'), (0.36, '#4b5c9c'), (1, '#141d48')], 1.0)
    w.camera((0, -34, 7.6), (0, 40, 11.2), 47)

    # ---- mountains
    w.layer = 'far'
    def rocky(n, l, b):
        geo = n.new('ShaderNodeNewGeometry'); s = n.new('ShaderNodeSeparateXYZ'); p = n.new('ShaderNodeSeparateXYZ')
        l.new(geo.outputs['Normal'], s.inputs[0]); l.new(geo.outputs['Position'], p.inputs[0])
        a = n.new('ShaderNodeMapRange'); a.inputs['From Min'].default_value, a.inputs['From Max'].default_value = .45, .62
        c = n.new('ShaderNodeMapRange'); c.inputs['From Min'].default_value, c.inputs['From Max'].default_value = 26, 46
        m = n.new('ShaderNodeMath'); m.operation = 'MULTIPLY'
        l.new(s.outputs['Z'], a.inputs['Value']); l.new(p.outputs['Z'], c.inputs['Value']); l.new(a.outputs[0], m.inputs[0]); l.new(c.outputs[0], m.inputs[1])
        mix = n.new('ShaderNodeMix'); mix.data_type = 'RGBA'
        cols = [i for i in mix.inputs if i.type == 'RGBA']; cols[0].default_value = srgb('#46506e'); cols[1].default_value = srgb('#eef2ff')
        l.new(m.outputs[0], mix.inputs[0]); l.new([o for o in mix.outputs if o.type == 'RGBA'][0], b.inputs['Base Color'])
    rock = w.mat('rock', '#46506e', 0.9, custom=rocky)
    def peaks(x, y):
        e = max(0, 1 - abs((y - 420) / 170)) ** 1.1
        middle = 0.72 + 0.5 * math.exp(-((x + 45) / 60) ** 2)
        return -4 + e * middle * 82 * (0.35 + 0.55 * ridged(x, y, .011))
    w.terrain('peaks', -330, 330, 250, 600, 150, 80, peaks, rock)

    w.layer = 'hills'
    leaf_far = w.mat('leaf_far', '#23405a', 0.95, vary=.25)
    bark = w.mat('bark', '#3a2a22', 0.9)
    slope = w.mat('slope', '#2a4152', 0.95)
    def hill(x, y):
        return -1 + 26 * max(0, min(1, (y - 150) / 90)) * (0.35 + 0.42 * (abs(x + 8) / 85) + 0.35 * (fbm(x, y, .018) + .4))
    w.terrain('hill', -170, 170, 146, 262, 80, 40, hill, slope)
    pf = w.pine_meshes(3, leaf_far, bark, 5)
    for _ in range(950):
        x, y = R.uniform(-125, 125), R.uniform(152, 248)
        w.place(R.choice(pf), (x, y, hill(x, y) - .4), R.uniform(7, 13), kind=None)

    # ---- water
    w.layer = 'water'
    def ripples(n, l, b):
        tc = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (.35, 1.5, 1)
        nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = .55; nz.inputs['Detail'].default_value = 4
        bp = n.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = .10; bp.inputs['Distance'].default_value = .35
        l.new(tc.outputs['Object'], mp.inputs[0]); l.new(mp.outputs[0], nz.inputs['Vector']); l.new(nz.outputs[0], bp.inputs['Height']); l.new(bp.outputs[0], b.inputs['Normal'])
        b.inputs['Specular IOR Level'].default_value = .9
    lake = w.mat('lake', '#0b1a2e', 0.06, custom=ripples)
    w.terrain('lake', -200, 200, -40, 175, 2, 2, lambda x, y: 0, lake, kind='water')

    # ---- the shore with the cabin
    w.layer = 'shore'
    grass = w.mat('grass', '#3d5a42', 0.95)
    dirt = w.mat('stone', '#59606e', 0.85, vary=.2)
    leaf = w.mat('leaf', '#2c5647', 0.9, vary=.28)
    def bank(x, y):
        d = math.hypot((x - 13) / 15.5, (y - 37) / 15)
        d2 = math.hypot((x + 31) / 17, (y - 62) / 17)
        k = max(1 - d, 1 - d2)
        return -1.4 + 5.2 * max(-.2, k) ** .62 * 1.0 + .35 * fbm(x, y, .16) if k > 0 else -1.4
    w.terrain('bank', -70, 60, 12, 84, 130, 72, bank, grass)
    pn = w.pine_meshes(5, leaf, bark, 7)
    spots = [(3.4, 44, 8), (5.6, 46, 11), (8.2, 47.5, 14), (11.2, 46.5, 12), (13.6, 47, 16), (16.5, 45, 14), (19, 46, 17), (17.4, 40, 12), (20.5, 41, 15), (15.6, 35.5, 7), (10, 49, 12), (22, 36, 12), (24, 43, 16)]
    for x, y, s in spots: w.place(R.choice(pn), (x, y, bank(x, y) - .3), s)
    for _ in range(46):
        x, y = R.uniform(-52, -19), R.uniform(50, 72)
        if bank(x, y) > .5: w.place(R.choice(pn), (x, y, bank(x, y) - .3), R.uniform(8, 15))
    for i in range(70):
        a = R.uniform(2.6, 5.6); x, y = 13 + 15.3 * math.cos(a) * R.uniform(.93, 1.0), 37 + 14.8 * math.sin(a) * R.uniform(.93, 1.0)
        w.ball((x, y, R.uniform(-.1, .25)), R.uniform(.25, .9), dirt, (1, 1, .65), 2, .5, False, i)
    cabin(w, (8.6, 37, bank(8.6, 37) - .1), -0.38, 1.0)
    # jetty with a lantern and a boat
    plank = w.mat('plank', '#7a5a42', 0.8, vary=.2)
    ang = math.radians(218); dx, dy = math.cos(ang), math.sin(ang); sx, sy = 4.4, 27.6
    for i in range(18):
        w.box((sx + dx * i * .62, sy + dy * i * .62, .75), (.5, 2.1, .12), plank, (0, 0, ang), .02)
    for i in (0, 5, 10, 16):
        for s in (-1, 1):
            w.lathe([(0, -1.6), (.13, -1.6), (.13, 1.25), (.0, 1.25)], bark, (sx + dx * i * .62 - dy * s * 1.0, sy + dy * i * .62 + dx * s * 1.0, 0), 8)
    lamp(w, (sx + dx * 10.6 - dy * 1.0, sy + dy * 10.6 + dx * 1.0, .8), 1.7, bark)
    boat(w, (2.6, 17.6, .0), 0.35)

    # ---- close to the viewer
    w.layer = 'near'
    leaf_near = w.mat('leaf_near', '#16302c', 0.95, vary=.2)
    ground = w.mat('ground', '#1d2f2b', 1)
    def front(x, y): return -1.2 + 3.7 * max(0, 1 - math.hypot((x + 6.4) / 6, (y + 14.5) / 7)) ** .7 + 3.0 * max(0, 1 - math.hypot((x - 6.3) / 4, (y + 16) / 5)) ** .7 + .1 * fbm(x, y, .5)
    w.terrain('front', -20, 16, -24, -4, 90, 50, front, ground)
    pq = w.pine_meshes(4, leaf_near, bark, 8)
    for x, y, s in ((-5.4, -13, 9.0), (-4.3, -11.0, 5.2), (-7.2, -11, 12), (5.4, -14, 3.0), (6.6, -12.5, 5.2)): w.place(R.choice(pq), (x, y, front(x, y) - .2), s)
    reed = w.mat('reed', '#33503c', .9, vary=.3)
    for _ in range(130):
        x, y = R.uniform(-8, 8), R.uniform(-17, -12)
        z = front(x, y)
        if -.75 < z < .5:
            hh = R.uniform(.5, 1.3); b = R.uniform(-.3, .3)
            w.tube([(x, y, z - .2), (x + b * .3, y, hh * .6), (x + b, y, hh)], .018, reed, kind='sway', taper=.2)
    for i in range(22):
        x, y = R.uniform(-8, 9), R.uniform(-17, -11)
        if front(x, y) > -.9: w.ball((x, y, front(x, y) + .05), R.uniform(.15, .5), dirt, (1, 1, .6), 2, .5, False, 50 + i)

    # last light from behind the mountains, sky light, and the warm lamps
    w.light('SUN', (0, 0, 50), '#ffb08a', 2.6, .12, aim=(60, 26, 32))
    w.light('SUN', (0, 0, 50), '#8fb0ff', 1.3, .5, aim=(20, 60, -30))
    w.sky = dict(moon=(.86, .105), stars=.55)
    w.dark = ('far', 'hills', 'near')
    w.mists = [(1, .575, .07, 9, .42), (2, .60, .05, 14, .30)]
    w.moves = dict(near='sway')
    w.mist = '#c9b8e0'
    w.fx = dict(fireflies=.4)
    w.depth = dict(far=.012, hills=.026, water=(.026, .125), shore=.058, near=.125)
    return w


def cabin(w, pos, turn, s, snow=False):
    """Log cabin with porch, lit windows and a chimney."""
    log = w.mat('log', '#8a5d3f', .75, vary=.16)
    roof = w.mat('roof', '#4a3a44', .8, vary=.12)
    glass = w.mat('window', '#ffcf8a', .4, emit='#ffb45e', strength=7)
    dark = w.mat('frame', '#3a2820', .7)
    stone = w.mat('chimney', '#6c6870', .9, vary=.2)
    M = Euler((0, 0, turn)).to_matrix()
    P = Vector(pos)
    def at(x, y, z): return P + M @ Vector((x * s, y * s, z * s))
    def bx(c, size, m, rx=0, ry=0, bevel=.03):
        o = w.box(at(*c), [q * s for q in size], m, bevel=bevel * s); o.rotation_euler = (M @ Euler((rx, ry, 0)).to_matrix()).to_euler(); return o
    L, D, H = 7.4, 5.4, 3.0
    def beam(a, b, r=.19):
        a, b = at(*a), at(*b); d = b - a
        o = w.lathe([(0, 0), (r * s, 0), (r * s, d.length), (0, d.length)], log, a, 10, 'log'); o.rotation_euler = d.to_track_quat('Z', 'Y').to_euler()
    n = 9
    for i in range(n):
        z = .2 + i * .335
        for y in (-D / 2, D / 2): beam((-L / 2 - .3, y, z), (L / 2 + .3, y, z))
        for x in (-L / 2, L / 2): beam((x, -D / 2 - .3, z + .16), (x, D / 2 + .3, z + .16))
    bx((0, 0, 1.5), (L - .2, D - .2, 3), dark)
    bx((0, 0, -.35), (L + 1, D + 1, .9), stone)
    # gables and roof
    rise = 2.5
    for x in (-L / 2 + .05, L / 2 - .05):
        for i in range(8):
            q = i / 8; half = (D / 2 + .1) * (1 - q)
            beam((x, -half, H + .1 + rise * q), (x, half, H + .1 + rise * q), .17)
    slope = math.atan2(rise, D / 2); wide = math.hypot(rise, D / 2) + 1.0
    for side in (-1, 1):
        for i in range(9):
            q = (i + .5) / 9 * wide
            y, z = side * q * math.cos(slope), H + .32 + rise - q * math.sin(slope)
            bx((0, y, z), (L + 1.7, wide / 9 * 1.25, .11), roof, rx=-side * slope + side * .06)
    bx((0, 0, H + rise + .42), (L + 1.8, .4, .16), roof)
    bx((L * .22, D * .22, H + rise + .2), (.95, .95, 2.4), stone); bx((L * .22, D * .22, H + rise + 1.45), (1.2, 1.2, .22), stone)
    w.points['chimneys'] = [(at(L * .22, D * .22, H + rise + 1.7), w.layer)]
    if snow:
        white = w.mats['snow']
        for side in (-1, 1):
            q = wide / 2; bx((0, side * q * math.cos(slope), H + .62 + rise - q * math.sin(slope)), (L + 1.6, wide, .5), white, rx=-side * slope, bevel=.22)
        bx((0, -D / 2 - 1.1, 3.17), (L + 1.35, 2.4, .32), white, rx=.24, bevel=.14); bx((L * .22, D * .22, H + rise + 1.68), (1.15, 1.15, .3), white, bevel=.13)
    # front: door, windows; side window; attic window
    y = -D / 2 - .16
    bx((.2, y, 1.25), (1.25, .16, 2.5), dark); bx((.2, y - .06, 1.2), (1.0, .1, 2.2), w.mat('door', '#6b3f2b', .7))
    bx((.2, y - .12, 1.75), (.5, .06, .5), glass)
    def window(c, ww, hh, side=False):
        def q(ox, oz, sx, sz, m, out): return bx((c[0] + (0 if side else ox), c[1] + (ox if side else 0) - (0 if side else out), c[2] + oz) if not side else (c[0] - out, c[1] + ox, c[2] + oz), ((sx, .08, sz) if not side else (.08, sx, sz)), m, bevel=.01)
        q(0, 0, ww + .3, hh + .3, dark, 0); q(0, 0, ww, hh, glass, .05); q(0, 0, .08, hh, dark, .10); q(0, 0, ww, .08, dark, .10)
        q(0, -hh / 2 - .18, ww + .5, .12, log, .12)
    window((-2.1, y, 1.75), 1.35, 1.15); window((2.35, y, 1.75), 1.35, 1.15)
    window((-L / 2 - .16, 0, 1.75), 1.5, 1.15, side=True); window((-L / 2 - .16, 0, 4.05), .8, .8, side=True)
    # porch
    bx((0, -D / 2 - 1.05, .1), (L + .6, 2.0, .16), log)
    for x in (-L / 2, -1.1, 1.5, L / 2): beam((x, -D / 2 - 1.9, .1), (x, -D / 2 - 1.9, 2.75), .1)
    bx((0, -D / 2 - 1.1, 2.95), (L + 1.4, 2.5, .12), roof, rx=.24)
    for a, b in ((-L / 2, -1.1), (1.5, L / 2)): beam((a, -D / 2 - 1.9, 1.05), (b, -D / 2 - 1.9, 1.05), .07)
    for x in (-2.1, .2, 2.35):
        w.light('POINT', at(x, -D / 2 - .9, 1.9), '#ff9d4a', 150 * s * s, .25, warm=True)
    w.light('POINT', at(-L / 2 - 1.2, 0, 2), '#ff9d4a', 170 * s * s, .3, warm=True)


def lamp(w, pos, height, wood):
    w.lathe([(0, 0), (.07, 0), (.06, height), (0, height)], wood, pos, 8)
    glow = w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=22)
    w.ball(Vector(pos) + Vector((0, 0, height + .22)), .19, glow, (1, 1, 1.25), 2)
    w.lathe([(.26, 0), (.2, .06), (.0, .26)], w.mats['frame'], Vector(pos) + Vector((0, 0, height + .42)), 8)
    w.light('POINT', Vector(pos) + Vector((0, -.35, height + .2)), '#ff9d4a', 130, .2, warm=True)
    w.points['lamp'] = (Vector(pos) + Vector((0, 0, height + .2)), w.layer)


def boat(w, pos, turn):
    wood = w.mat('boat', '#9a4f3c', .6); inner = w.mats['plank']
    v, f = [], []; N, K = 14, 7
    for i in range(N + 1):
        q = i / N * 2 - 1; half = .72 * (1 - abs(q) ** 2.6); up = .18 * q * q
        for j in range(K + 1):
            a = math.pi * j / K
            v.append((q * 2.1, -half * math.cos(a), .42 + up - (.55) * math.sin(a) * (1 - abs(q) ** 4)))
    for i in range(N):
        for j in range(K): a = i * (K + 1) + j; f.append((a, a + 1, a + K + 2, a + K + 1))
    o = w.mesh('boat', v, f, wood, True); m = o.modifiers.new('s', 'SOLIDIFY'); m.thickness = .07
    o.location, o.rotation_euler = pos, (0, 0, turn)
    for x in (-.8, .6):
        b = w.box((0, 0, 0), (.3, 1.25, .06), inner); b.parent = o; b.location = (x, 0, .3)
