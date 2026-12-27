"""A snowed-in village on a clear winter night."""
import math
from kit import *


SNOWY = '#dfe8fb'


def build():
    w = World(haze='#38508c', haze_start=45, haze_end=430, haze_max=0.85, seed=7)
    R = w.rnd
    w.ambient([(-1, '#22305c'), (-0.02, '#6d86c4'), (0.06, '#8fa3dc'), (0.2, '#4d65ae'), (0.45, '#22336f'), (1, '#0d1638')], 0.52)
    w.camera((0, -34, 9.5), (0, 40, 11.8), 47)

    snowy = '#dfe8fb'
    w.layer = 'far'
    peak = w.mat('peak', '#c3cfee', .9)
    def peaks(x, y):
        e = max(0, 1 - abs((y - 430) / 170)) ** 1.1
        return -4 + e * (0.62 + .42 * math.exp(-((x - 42) / 55) ** 2)) * 84 * (.35 + .55 * ridged(x + 300, y, .0115))
    w.terrain('peaks', -330, 330, 260, 610, 150, 80, peaks, peak)

    snow = w.mat('snow', snowy, .85, sss=.15)
    bark = w.mat('bark', '#3a2a26', .9)

    w.layer = 'hills'
    def hill(x, y): return 1 + 30 * max(0, min(1, (y - 150) / 95)) * (.34 + .42 * abs(x + 14) / 85 + .35 * (fbm(x + 90, y, .018) + .4))
    w.terrain('hill', -170, 170, 146, 262, 80, 40, hill, snow)
    pf = snowed(w, 3, '_far', '#2c4a66', 5)
    for _ in range(620):
        x, y = R.uniform(-125, 125), R.uniform(152, 248)
        if fbm(x + 9, y, .03) > -.18: w.place(R.choice(pf), (x, y, hill(x, y) - .4), R.uniform(7, 13), kind=None)

    # ---- upper village with the church
    w.layer = 'upper'
    def upper(x, y): return 2.2 + 6.5 * max(0, min(1, (y - 58) / 52)) ** 1.2 + .5 * fbm(x, y, .05) - 6 * max(0, (62 - y) / 10)
    w.terrain('upper', -75, 75, 52, 128, 90, 50, upper, snow, True)
    pn = snowed(w, 4, '', '#2a5350', 7)
    walls = ['#a8624a', '#8a6a52', '#b98f63', '#6f7f98', '#9a5650', '#7b6a8c']
    for i, (x, y, t, s) in enumerate(((-17, 72, .25, .95), (-8.6, 80, -.15, 1.0), (3.5, 74, .2, .95), (19.5, 77, -.35, 1.05), (-21.5, 92, .1, 1), (0.5, 95, .05, 1), (24, 99, -.2, 1))):
        house(w, (x, y, upper(x, y) - .1), t, s, walls[i % 6], seed=i, lights=60)
    church(w, (10.8, 89, upper(10.8, 89) - .1), -.12)
    for _ in range(75):
        x, y = R.uniform(-48, 48), R.uniform(70, 122)
        if all(math.hypot(x - a, y - b) > 6.3 for a, b in ((-17, 72), (-8.6, 80), (3.5, 74), (19.5, 77), (-21.5, 92), (.5, 95), (24, 99), (10.8, 89), (10.8, 95), (10.8, 82))):
            w.place(R.choice(pn), (x, y, upper(x, y) - .3), R.uniform(6, 12), kind=None)

    # ---- the square
    w.layer = 'square'
    def square(x, y):
        path = math.exp(-((x + 1.5 - 5 * math.sin((y - 5) * .06)) / 2.6) ** 2)
        return 1.0 + 2.6 * max(0, min(1, (y - 8) / 34)) + .75 * abs(fbm(x, y, .09)) * (1 - path) + .5 * (1 - path) - 9 * max(0, (y - 47) / 8) - 5 * max(0, (2 - y) / 10)
    w.terrain('square', -45, 45, -8, 56, 160, 110, square, snow, True)
    house(w, (-9.2, 33, square(-9.2, 33) - .1), .42, 1.12, '#9c5a45', seed=21, lights=120)
    house(w, (9.6, 37, square(9.6, 37) - .1), -.40, 1.18, '#5f7596', seed=22, lights=120)
    xmas(w, (1.6, 28.5, square(1.6, 28.5) - .2), 8.4, pn[1])
    for x, y, s in ((-16, 42, 12), (-3.5, 44, 9), (16.5, 43, 14), (4.6, 45, 10), (-14.5, 27, 8), (14.6, 27.5, 9.5), (-18, 35, 14), (19, 36, 13)): w.place(R.choice(pn), (x, y, square(x, y) - .3), s, kind=None)
    snowman(w, (-3.9, 14.5, square(-3.9, 14.5)), .5, 1.0)
    street_lamp(w, (5.4, 17, square(5.4, 17)), 4.6, 'lamp')
    garland(w, (-5.6, 30, 8.2), (5.4, 33.6, 8.6), 1.7, 16)
    wood = w.mat('fence', '#6a4a3a', .85, vary=.2)
    for i in range(9):
        x = -11 + i * .95; y = 19.5 + .35 * i; z = square(x, y)
        w.box((x, y, z + .45), (.16, .16, 1.5), wood, (0, 0, .35), .02); w.ball((x, y, z + 1.24), .17, snow, (1, 1, .55), 2)
        if i < 8:
            for h in (.45, .9): w.box((x + .47, y + .17, square(x + .47, y + .17) + h), (1.0, .07, .13), wood, (0, 0, .35), .01)

    # ---- close to the viewer
    w.layer = 'near'
    def front(x, y): return -.4 + 4.6 * max(0, 1 - math.hypot((x + 6.4) / 6, (y + 15) / 7)) ** .75 + 4.1 * max(0, 1 - math.hypot((x - 6.2) / 5, (y + 16) / 6)) ** .75 + 2.2 * max(0, 1 - ((y + 18) / 5) ** 2) + .15 * fbm(x, y, .4)
    w.terrain('front', -20, 20, -23, -7, 100, 50, front, snow, True)
    pq = snowed(w, 3, '_near', '#1f3f44', 8)
    for x, y, s in ((-5.6, -13.5, 9.5), (-7.6, -11, 13), (6.6, -13.5, 6.4), (7.9, -12, 9)): w.place(R.choice(pq), (x, y, front(x, y) - .3), s)

    w.light('SUN', (0, 0, 50), '#b9ceff', 1.0, .06, aim=(26, 42, 6))
    w.light('SUN', (0, 0, 50), '#8fa6ff', .3, .5, aim=(-40, 30, 10))
    w.sky = dict(moon=(.86, .105), stars=1.0, aurora=False)
    w.dark = ('far', 'hills')
    w.mists = [(0, .475, .08, 7, .35), (1, .50, .06, 11, .32)]
    w.soft = ('near',)
    w.moves = dict(near='sway')
    w.mist = '#c9d8ff'
    w.fx = dict(snow=1.0)
    w.depth = dict(far=.012, hills=.024, upper=.036, square=.062, near=.125)
    return w


def house(w, pos, turn, s, wall, seed=0, lights=100):
    r = random.Random(seed)
    W = w.mat('wall' + wall, wall, .85); snow = w.mats['snow']; trim = w.mat('trim', '#e6dccb', .7); dark = w.mat('frame', '#3b2a26', .7)
    stone = w.mat('chimney', '#75707c', .9); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6)
    M = Euler((0, 0, turn)).to_matrix(); P = Vector(pos)
    at = lambda x, y, z: P + M @ Vector((x * s, y * s, z * s))
    def bx(c, size, m, rx=0, ry=0, bevel=.04):
        o = w.box(at(*c), [q * s for q in size], m, bevel=bevel * s); o.rotation_euler = (M @ Euler((rx, ry, 0)).to_matrix()).to_euler(); return o
    L, D, H, rise = 5.0, 5.6, 3.2, 3.1     # gable faces the viewer
    v = [(-L/2, -D/2, -1), (L/2, -D/2, -1), (L/2, -D/2, H), (0, -D/2, H + rise), (-L/2, -D/2, H)]
    v += [(x, D/2, z) for x, _, z in v]
    o = w.mesh('house', [at(*q) for q in v], [(0, 1, 2, 3, 4), (9, 8, 7, 6, 5), (1, 6, 7, 2), (0, 4, 9, 5), (2, 7, 8, 3), (3, 8, 9, 4)], W)
    a = math.atan2(rise, L / 2); wide = math.hypot(rise, L / 2) + .75
    for side in (-1, 1):
        c = (side * (wide / 2) * math.cos(a), 0, H + rise + .10 - (wide / 2) * math.sin(a))
        bx(c, (wide, D + 1.1, .14), dark, ry=side * a)
        c2 = (c[0] + side * .15 * math.sin(a), 0, c[2] + .23)
        bx(c2, (wide - .05, D + 1.0, .42), snow, ry=side * a, bevel=.19)
        for i in range(5 if getattr(w, 'icicles', True) else 0):
            w.lathe([(.05, 0), (0, -r.uniform(.25, .6))], w.mat('ice', '#e8f2ff', .1), at(side * (L/2 + .42), -D/2 - .45 + i * 1.4, H - .42), 6, scale=s)
    bx((L * .24, D * .15, H + rise * .72), (.75, .75, 2.2), stone); bx((L * .24, D * .15, H + rise * .72 + 1.2), (.95, .95, .3), snow, bevel=.12)
    w.points.setdefault('chimneys', []).append((at(L * .24, D * .15, H + rise * .72 + 1.4), w.layer))
    y = -D / 2
    def window(x, z, ww, hh):
        bx((x, y, z), (ww + .26, .14, hh + .26), trim); bx((x, y - .06, z), (ww, .08, hh), glass, bevel=.01)
        bx((x, y - .11, z), (.07, .05, hh), trim, bevel=.01); bx((x, y - .11, z), (ww, .05, .07), trim, bevel=.01)
        bx((x, y - .16, z - hh / 2 - .15), (ww + .5, .34, .16), snow, bevel=.07)
    window(-1.35, 1.6, .95, 1.1); window(0, 4.25, .9, 1.0)
    bx((1.15, y, 1.05), (1.25, .14, 2.3), trim); bx((1.15, y - .06, 1.0), (1.0, .1, 2.1), w.mat('door' + str(seed % 3), ['#7c2f2c', '#2f5b4c', '#3a4a7c'][seed % 3], .6))
    bx((1.15, y - .13, 1.5), (.42, .05, .42), glass, bevel=.01)
    bx((1.15, y - .6, 2.5), (1.9, 1.2, .1), dark, rx=.2); bx((1.15, y - .6, 2.66), (1.85, 1.15, .22), snow, rx=.2, bevel=.09)
    bx((1.15, y - .7, -.02), (1.7, 1.3, .3), stone)
    side_x = -L / 2 if turn < 0 else L / 2
    sg = -1 if turn < 0 else 1
    for yy in (-1.2, 1.2):
        bx((side_x, yy, 1.6), (.14, 1.2, 1.3), trim); bx((side_x + sg * .06, yy, 1.6), (.08, .95, 1.05), glass, bevel=.01); bx((side_x + sg * .11, yy, 1.6), (.05, .07, 1.05), trim, bevel=.01)
    w.light('POINT', at(-.4, y - 1.3, 2.1), '#ff9d4a', lights * s * s, .3, warm=True)
    w.light('POINT', at(side_x + sg * 1.3, 0, 1.7), '#ff9d4a', lights * .5 * s * s, .3, warm=True)


def church(w, pos, turn):
    s = 1.0; P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z))
    stone = w.mat('church', '#c9c0b4', .9); snow = w.mats['snow']; glass = w.mats['window']; dark = w.mats['frame']
    def bx(c, size, m, ry=0, bevel=.05):
        o = w.box(at(*c), size, m, bevel=bevel); o.rotation_euler = (M @ Euler((0, ry, 0)).to_matrix()).to_euler()
    bx((0, 6, 2.5), (5.6, 9, 7), stone)
    a = math.radians(50)
    for side in (-1, 1): bx((side * 1.6, 6, 7.7), (5.0, 9.6, .5), snow, ry=side * a, bevel=.2)
    bx((0, 0, 5), (3.4, 3.4, 12), stone); bx((0, 0, 11.1), (3.8, 3.8, .3), dark)
    w.lathe([(2.65, 0), (1.5, 1.3), (.75, 4.2), (0, 8.2)], snow, at(0, 0, 11.2), 4, smooth=False).rotation_euler = (0, 0, turn + math.pi / 4)
    bx((0, 0, 20.1), (.1, .1, 1.6), dark); bx((0, 0, 20.4), (.75, .1, .1), dark)
    for z, h in ((8.9, 1.9), (4.3, 1.6)): bx((0, -1.72, z), (1.0, .1, h), glass, bevel=.01); bx((0, -1.78, z), (.08, .08, h), dark, bevel=.01)
    bx((0, -1.72, 1.2), (1.5, .12, 2.6), w.mat('gate', '#5a3528', .7))
    w.light('POINT', at(0, -4, 3), '#ff9d4a', 220, .4, warm=True); w.light('POINT', at(0, -3, 9), '#ffb060', 90, .3, warm=True)


def xmas(w, pos, size, mesh):
    w.place(mesh, pos, size, kind=None, turn=.3, lean=0)
    r = random.Random(3); P = Vector(pos)
    cols = [w.mat('bulb' + c, c, .3, emit=c, strength=9) for c in ('#ffb347', '#ff6a55', '#ffd98a', '#7fc4ff')]
    for i in range(74):
        q = i / 74; z = .16 + .76 * q; rad = (.235 * (1 - (z - .13) / .87) ** .85 + .02) * size * 1.08
        a = i * 2.399
        w.ball(P + Vector((rad * math.cos(a), rad * math.sin(a), z * size)), .10, cols[i % 4], detail=1)
    v, f = [], []
    for i in range(10):
        a = math.pi / 2 + i * math.pi / 5; q = .55 if i % 2 == 0 else .23
        v.append((q * math.cos(a), 0, q * math.sin(a)))
    v += [(0, -.16, 0), (0, .16, 0)]
    for i in range(10): f += [(i, (i + 1) % 10, 10), ((i + 1) % 10, i, 11)]
    o = w.mesh('star', v, f, w.mat('star', '#ffe2a0', .3, emit='#ffcf6a', strength=14)); o.location = P + Vector((0, 0, size * 1.03))
    w.points['star'] = (P + Vector((0, 0, size * 1.03)), w.layer)
    for a in (-2.2, -.9, .6): w.light('POINT', P + Vector((2.6 * math.cos(a), 2.6 * math.sin(a), 2.2)), '#ffae5e', 90, .5, warm=True)


def garland(w, a, b, sag, n):
    a, b = Vector(a), Vector(b)
    pts = [a.lerp(b, i / n) - Vector((0, 0, sag * 4 * (i / n) * (1 - i / n))) for i in range(n + 1)]
    w.tube(pts, .025, w.mats['frame'])
    for i in range(1, n):
        w.ball(pts[i] - Vector((0, 0, .16)), .12, w.mats[['bulb#ffb347', 'bulb#ff6a55', 'bulb#ffd98a', 'bulb#7fc4ff'][i % 4]], (1, 1, 1.25), 1)


def street_lamp(w, pos, height, name):
    dark = w.mat('iron', '#23262f', .5, metallic=.6); P = Vector(pos); snow = w.mats['snow']
    w.lathe([(.22, -.3), (.2, .3), (.09, .5), (.07, height), (0, height)], dark, pos, 10)
    glow = w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=18)
    w.lathe([(.12, 0), (.26, .62), (0, .62)], glow, P + Vector((0, 0, height)), 6, smooth=False)
    w.lathe([(.36, .6), (.3, .72), (0, .98)], dark, P + Vector((0, 0, height)), 6, smooth=False); w.lathe([(.36, .72), (.28, .88), (0, 1.1)], snow, P + Vector((0, 0, height)), 12)
    w.light('POINT', P + Vector((0, -.55, height + .1)), '#ff9d4a', 260, .25, warm=True)
    w.points[name] = (P + Vector((0, 0, height + .3)), w.layer)


def snowman(w, pos, turn, s):
    P = Vector(pos); snow = w.mats['snow']; coal = w.mat('coal', '#1b1b22', .6); red = w.mat('scarf', '#c4473c', .9)
    for z, r in ((.55, .72), (1.52, .52), (2.25, .36)): w.ball(P + Vector((0, 0, z)), r, snow, (1, 1, .93), 3)
    w.lathe([(.33, -.09), (.41, 0), (.33, .09)], red, P + Vector((0, 0, 1.96)), 16); w.box(P + Vector((.2, -.42, 1.68)), (.17, .08, .55), red, (.2, 0, .1), .02)
    w.lathe([(.42, 0), (.42, .05), (.25, .06), (.24, .46), (0, .46)], coal, P + Vector((0, 0, 2.5)), 16)
    o = w.lathe([(.06, 0), (0, .42)], w.mat('carrot', '#f08a3c', .7), P + Vector((0, -.32, 2.25)), 8); o.rotation_euler = (math.radians(95), 0, -.2)
    for x in (-.13, .13): w.ball(P + Vector((x, -.33, 2.36)), .045, coal, detail=1)
    for z in (1.3, 1.6): w.ball(P + Vector((0, -.5, z)), .05, coal, detail=1)
    for sd in (-1, 1): w.tube([P + Vector((sd * .45, 0, 1.6)), P + Vector((sd * .95, -.05, 1.95)), P + Vector((sd * 1.2, -.05, 2.3))], .03, w.mats['bark'])


def snowed(w, count, tag, green, tiers):
    """Pines with snow lying on the upper side of the branches."""
    def cover(n, l, b):
        g = n.new('ShaderNodeNewGeometry'); s = n.new('ShaderNodeSeparateXYZ'); m = n.new('ShaderNodeMapRange')
        m.inputs['From Min'].default_value, m.inputs['From Max'].default_value = .30, .42
        nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 9; tc = n.new('ShaderNodeTexCoord')
        a = n.new('ShaderNodeMath'); a.operation = 'MULTIPLY_ADD'; a.inputs[1].default_value = .55
        q = n.new('ShaderNodeMath'); q.operation = 'SUBTRACT'; q.inputs[1].default_value = .27
        mix = n.new('ShaderNodeMix'); mix.data_type = 'RGBA'; c = [i for i in mix.inputs if i.type == 'RGBA']
        c[0].default_value, c[1].default_value = srgb(green), srgb(SNOWY)
        l.new(g.outputs['Normal'], s.inputs[0]); l.new(tc.outputs['Object'], nz.inputs['Vector']); l.new(nz.outputs[0], a.inputs[0]); l.new(s.outputs['Z'], a.inputs[2])
        l.new(a.outputs[0], q.inputs[0]); l.new(q.outputs[0], m.inputs['Value']); l.new(m.outputs[0], mix.inputs[0])
        l.new([o for o in mix.outputs if o.type == 'RGBA'][0], b.inputs['Base Color'])
    return w.pine_meshes(count, w.mat('needles' + tag, green, .9, custom=cover), w.mats['bark'], tiers)
