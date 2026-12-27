"""Rainy city, space, underwater."""
from parts import *


def city():
    """A wet street between towers at night."""
    w = World('#3f4a86', 40, 330, .86, seed=41); R = w.rnd
    w.ambient([(-1, '#0c1024'), (-.02, '#6a5a94'), (.05, '#9a6a94'), (.16, '#4a4a88'), (.4, '#20285c'), (1, '#0a1030')], .62)
    w.camera((0, -34, 7.2), (0, 40, 13.4), 47); lit = [w.mat('win' + c, c, .5, emit=c, strength=k) for c, k in (('#ffc878', 3.2), ('#ffe0a8', 2.6), ('#8fc8ff', 1.8), ('#ff9a68', 2.4))]; off = w.mat('winoff', '#2a3454', .15)
    def tower(x, y, wd, dp, h, c, seed, z=0, fh=2.5, share=.42):
        r = random.Random(seed); body = w.mat('tower' + c, c, .75, vary=.12); w.box((x, y, z + h / 2), (wd, dp, h), body)
        if r.random() < .6: w.box((x, y, z + h + 1), (wd * .6, dp * .6, 2.2), body)
        if r.random() < .5: w.tube([(x, y, z + h), (x, y, z + h + r.uniform(4, 9))], .10, w.mat('mast', '#2a2c3c', .6)); w.ball((x, y, z + h + 3), .28, w.mat('red', '#ff5a4a', .4, emit='#ff4030', strength=12), detail=1)
        v, f, mi = [], [], []; n = max(2, int(wd / 1.7)); inner = 1 if x < 0 else -1; m = max(2, int(dp / 1.9))
        for j in range(int(h / fh)):
            zz = z + (j + .62) * fh; row = r.random() < .12
            for side, cnt, L in (('f', n, wd), ('s', m, dp)):
                for i in range(cnt):
                    q = -L / 2 + (i + .5) * L / cnt; half, hh = L / cnt * .31, fh * .28; b = len(v)
                    if side == 'f': v += [(x + q + a * half, y - dp / 2 - .04, zz + e * hh) for a, e in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
                    else: v += [(x + inner * (wd / 2 + .04), y + q + a * half, zz + e * hh) for a, e in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
                    f.append((b, b + 1, b + 2, b + 3)); mi.append(4 if row or r.random() > share else r.choice((0, 0, 1, 1, 2, 3)))
        o = w.mesh('windows', v, f, None); [o.data.materials.append(q) for q in lit + [off]]; o.data.polygons.foreach_set('material_index', mi)
    cols = ['#3a4270', '#4a4678', '#324064', '#54486c', '#3c5070']
    w.layer = 'far'
    for i in range(44): x = -90 + i * 4.2 + R.uniform(-1, 1); tower(x, R.uniform(240, 330), R.uniform(7, 13), 9, R.uniform(26, 66) * (1.35 - abs(x) / 130), cols[i % 5], i, share=.32)
    w.layer = 'middle'
    for i in range(20):
        sd = -1 if i % 2 else 1; k = i // 2; tower(sd * R.uniform(13 + k * .9, 17 + k * 2.4), 96 + k * 13, R.uniform(9, 13), 11, R.uniform(28, 52), cols[(i + 2) % 5], 100 + i)
    w.layer = 'street'; wet = w.mat('asphalt', '#1a1e2c', .16, custom=lambda n, l, b: puddles(n, l, b)); w.terrain('road', -9.2, 9.2, -24, 230, 2, 2, lambda x, y: 0, wet); pave = w.mat('pavement', '#4a4e64', .35)
    for sd in (-1, 1): w.box((sd * 13, 100, .12), (7.8, 260, .5), pave)
    for y in range(-14, 200, 7): w.box((0, y, .02), (.22, 3.2, .03), w.mat('line', '#c8c4b8', .5))
    for sd in (-1, 1):
        for i, (y, h) in enumerate(((18, 13), (31, 17), (45, 14), (60, 21), (76, 18))): tower(sd * (14.4 + .3 * i), y, 9.4, 12, h, ['#5a4460', '#44506e', '#64505c', '#3f4a70', '#4c4468'][(i + (sd > 0) * 2) % 5], 200 + i + 40 * sd, .3, 3.0, .5); shop(w, sd, y, R)
    for i, y in enumerate((8, 24, 40, 56, 74, 92)):
        for sd in (-1, 1): lamp_arm(w, sd * 8.0, y, -sd)
    car(w, (3.6, 26, 0), 1, '#c84a3c'); car(w, (-3.6, 44, 0), -1, '#e0b83c'); car(w, (3.5, 60, 0), 1, '#4a7ab8'); car(w, (-3.7, 19, 0), -1, '#5f8a94')
    w.layer = 'near'; umbrella(w, (-2.7, -9.6, 0), 1.0, '#d8483c'); dark = w.mat('ironn', '#141824', .5, metallic=.5)
    w.tube([(5.0, -11, -1), (5.0, -11, 15.4), (4.4, -11, 16.2), (2.9, -11, 16.3)], .13, dark); w.lathe([(.55, 0), (.42, .22), (.1, .36), (0, .36)], dark, (2.7, -11, 16.0), 16); w.ball((2.7, -11, 15.98), .3, w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=14), (1, 1, .5), 2)
    w.points.setdefault('halos', []).append((Vector((2.7, -11, 15.9)), w.layer, .9)); w.light('POINT', (2.7, -11.4, 15), '#ff9d4a', 160, .3, warm=True)
    w.light('SUN', (0, 0, 50), '#a8a8ff', .55, .3, aim=(20, 50, -30)); w.sky = dict(moon=None); w.mist = '#a890c8'; w.mists = [(0, .52, .12, 7, .4), (1, .565, .08, 10, .35)]; w.fx = dict(rain=1.0); w.calm = (.62, .5); w.soft = (); w.moves = {}; w.depth = dict(far=.012, middle=.028, street=.062, near=.125); return w


def puddles(n, l, b):
    tc = n.new('ShaderNodeTexCoord'); nz = n.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = .35; nz.inputs['Detail'].default_value = 5; r = n.new('ShaderNodeMapRange'); r.inputs['From Min'].default_value, r.inputs['From Max'].default_value = .42, .6; r.inputs['To Min'].default_value, r.inputs['To Max'].default_value = .05, .34
    l.new(tc.outputs['Object'], nz.inputs['Vector']); l.new(nz.outputs[0], r.inputs['Value']); l.new(r.outputs[0], b.inputs['Roughness']); b.inputs['Specular IOR Level'].default_value = .8


def shop(w, sd, y, R):
    x = sd * 9.62; glow = w.mat('shop', '#ffd09a', .5, emit='#ffae5c', strength=3.4); frame = w.mat('shopframe', '#2c2a3c', .6)
    for k in (-3, 0, 3): w.box((x, y + k, 1.9), (.12, 2.4, 2.5), glow); w.box((x - sd * .02, y + k + 1.45, 1.9), (.24, .25, 3.1), frame)
    c = R.choice(('#c84a4a', '#3c8a8a', '#d8963c', '#6a5ab8')); v = [(x - sd * .1, y - 4.6, 3.75), (x - sd * .1, y + 4.6, 3.75), (x - sd * 1.7, y + 4.6, 3.1), (x - sd * 1.7, y - 4.6, 3.1)]; w.mesh('awning', v, [(0, 1, 2, 3)], w.mat('awning' + c, c, .8)); neon = R.choice(('#ff5a9a', '#5ae0ff', '#ffb040', '#8aff9a')); m = w.mat('neon' + neon, neon, .4, emit=neon, strength=7)
    z = R.uniform(5.6, 7.4); w.box((x - sd * .8, y - 3.4, z), (1.35, .16, 3.0), frame, bevel=.05); [w.box((x - sd * .8, y - 3.5, z + q), (.85, .08, .34), m, bevel=.05) for q in (-.95, -.3, .35, 1.0)]
    w.light('POINT', (x - sd * 1.5, y, 2.4), '#ffae5c', 150, .5, warm=True); w.light('POINT', (x - sd * 1.6, y - 4.4, z), neon, 60, .3, warm=True)


def lamp_arm(w, x, y, d):
    dark = w.mat('iron', '#23262f', .5, metallic=.6); w.tube([(x, y, 0), (x, y, 6.6), (x + d * .5, y, 7.3), (x + d * 1.7, y, 7.4)], .08, dark); w.box((x + d * 1.8, y, 7.32), (.8, .3, .14), dark, bevel=.04); w.box((x + d * 1.8, y, 7.22), (.62, .22, .08), w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=14))
    w.light('POINT', (x + d * 1.8, y, 6.8), '#ffa858', 170, .25, warm=True); w.points.setdefault('halos', []).append((Vector((x + d * 1.8, y, 7.15)), w.layer, 1.0)) if y < 60 else None


def car(w, pos, way, color):
    P = Vector(pos); body = w.mat('car' + color, color, .3, coat=.7); glass = w.mat('carglass', '#1c2434', .08); black = w.mat('tyre', '#16181e', .8); at = lambda x, y, z: P + Vector((x, y * way, z)); f = lambda c, s, m, b=.05: w.box(at(*c), s, m, bevel=b)
    f((0, 0, .72), (1.9, 4.3, .62), body, .18); f((0, .25, 1.28), (1.6, 2.3, .62), glass, .2); f((0, .3, 1.58), (1.5, 1.8, .12), body, .06)
    for x in (-.88, .88):
        for y in (-1.35, 1.35): o = w.lathe([(0, -.13), (.36, -.13), (.36, .13), (0, .13)], black, at(x, y, .36), 18); o.rotation_euler = (0, math.pi / 2, 0)
    # way 1 drives away from us: tail lamps; -1 comes towards us: headlamps
    tail = w.mat('tail', '#ff4a3a', .4, emit='#ff3020', strength=12); head = w.mat('head', '#fff0d0', .3, emit='#ffe8c0', strength=22); yb = -2.17 if way == 1 else 2.17
    for x in (-.65, .65): f((x, -2.17, .82), (.36, .06, .17), tail, .02); f((x, 2.17, .78), (.34, .06, .2), head, .02)
    if way == 1: w.light('POINT', at(0, -2.9, .7), '#ff3020', 46, .3, warm=True)
    else: w.light('POINT', at(0, 3.3, .8), '#ffe8c0', 170, .3, warm=True); [w.points.setdefault('halos', []).append((at(x, 2.3, .78), w.layer, .5)) for x in (-.65, .65)]


def umbrella(w, pos, s, color):
    """Someone on the way home, seen from behind."""
    P = Vector(pos); coat = w.mat('coat', '#e0b040', .8); dark = w.mat('trousers', '#23283c', .9); red = w.mat('umb' + color, color, .6, sss=.1)
    for x in (-.16, .16): w.tube([P + Vector((x, 0, 1.0)), P + Vector((x * 1.15, .05 * (1 if x > 0 else -2), 0))], .13, dark); w.ball(P + Vector((x * 1.15, .06, .1)), .17, w.mat('boots', '#8a3c34', .5), (.85, 1.4, .8), 2)
    w.lathe([(.52, .72), (.44, 1.2), (.34, 1.85), (.16, 2.1), (0, 2.12)], coat, P, 22); w.ball(P + Vector((0, 0, 2.38)), .27, w.mat('hood', '#c89a34', .8), (1, 1, 1.05), 3); w.tube([P + Vector((.3, .1, 1.75)), P + Vector((.55, .15, 1.45)), P + Vector((.34, .3, 1.85))], .11, coat)
    c = P + Vector((.22, .22, 3.35)); v, f = [], []; N = 8
    for j, (r, z) in enumerate(((0.02, .0), (.62, -.12), (1.12, -.38), (1.45, -.78))): v += [c + Vector((r * (1 if i % 2 == 0 or j == 0 else .93) * math.cos(i * math.pi / N), r * (1 if i % 2 == 0 or j == 0 else .93) * math.sin(i * math.pi / N), z + (.0 if i % 2 == 0 else .05 * j / 3))) for i in range(2 * N)]
    for j in range(3):
        for i in range(2 * N): a, b = j * 2 * N + i, j * 2 * N + (i + 1) % (2 * N); f.append((a, a + 2 * N, b + 2 * N, b))
    w.mesh('umbrella', v, f, red); w.tube([c + Vector((0, 0, .18)), c - Vector((0, .0, 1.7))], .03, w.mats['trousers']); w.light('POINT', c + Vector((-1.5, -1.8, .2)), '#ffa858', 26, .3, warm=True)


def space():
    """A small base on a moon, a ringed planet above."""
    w = World('#2a1f54', 60, 600, .55, seed=42); R = w.rnd
    w.ambient([(-1, '#0a0820'), (-.02, '#33265c'), (.06, '#3a2a68'), (.2, '#211c4c'), (.5, '#120f30'), (1, '#070718')], .9)
    w.camera((0, -34, 7.6), (0, 40, 14.0), 47)
    w.layer = 'planet'
    def bands(n, l, b):
        tc = n.new('ShaderNodeTexCoord'); wv = n.new('ShaderNodeTexWave'); wv.bands_direction = 'Z'; wv.inputs['Scale'].default_value = .013; wv.inputs['Distortion'].default_value = 5.5; wv.inputs['Detail'].default_value = 3; wv.inputs['Detail Scale'].default_value = .5
        r = n.new('ShaderNodeValToRGB'); e = r.color_ramp.elements; e[0].color, e[1].color = srgb('#b8607a'), srgb('#f4c49a'); q = e.new(.45); q.color = srgb('#d98a84'); q = e.new(.72); q.color = srgb('#e8a890'); l.new(tc.outputs['Object'], wv.inputs['Vector']); l.new(wv.outputs[0], r.inputs[0]); l.new(r.outputs[0], b.inputs['Base Color'])
    c = w.in_frame(.66, .245, 900); o = w.ball(c, 74, w.mat('planet', '#d98a84', .8, custom=bands, haze=False), detail=6); o.scale = (1, 1, 1); me = o.data
    for q in me.vertices: q.co *= 74
    tilt = Euler((.36, .42, 0)); o.rotation_euler = tilt; ring = w.mat('ring', '#d8b4b0', .8, haze=False, custom=ringed); prof = [96 + i * 2.6 for i in range(23)]
    v = [(r * math.cos(a * math.pi / 60), r * math.sin(a * math.pi / 60), 0) for r in prof for a in range(120)]; f = [(j * 120 + i, j * 120 + (i + 1) % 120, (j + 1) * 120 + (i + 1) % 120, (j + 1) * 120 + i) for j in range(22) for i in range(120) if j not in (8, 15)]; k = w.mesh('ring', v, f, ring); k.location = c; k.rotation_euler = tilt
    def craters(seed, n):
        r = random.Random(seed); cs = [(Vector((r.gauss(0, 1), r.gauss(0, 1), r.gauss(0, 1))).normalized(), r.uniform(.12, .36)) for _ in range(n)]
        def f(p): q = p.normalized(); return 1 + .03 * noise.noise(q * 3) + sum((-.055 * (1 - (d / s) ** 2) + .02 if d < s else .022 * math.exp(-((d - s) / (.25 * s)) ** 2)) for u, s in cs for d in [(q - u).length] if d < s * 1.8)
        return f
    m = w.ball(w.in_frame(.20, .40, 700), 1, w.mat('moonlet', '#8fa8d8', .9, haze=False), detail=5); g = craters(3, 26); 
    for q in m.data.vertices: q.co = q.co * 19 * g(q.co)
    w.layer = 'rocks'; st = w.mat('asteroid', '#6a5c80', .95, vary=.2, haze=False)
    for i in range(26): u = R.uniform(-.1, 1.1); d = R.uniform(120, 260); w.ball(w.in_frame(u, .50 - .16 * u + R.gauss(0, .025), d), R.uniform(.5, 2.3) * d / 160, st, (1, R.uniform(.6, 1), R.uniform(.6, .9)), 3, .6, False, i)
    w.layer = 'ridge'; ground = w.mat('moonrock', '#8a78a4', .95); hole = [(R.uniform(-60, 60), R.uniform(66, 180), R.uniform(3, 9)) for _ in range(44)]
    dent = lambda x, y, cs: sum((-.32 * s * (1 - (d / s) ** 2) + .10 * s if d < s else .10 * s * math.exp(-((d - s) / (.35 * s)) ** 2)) for a, b, s in cs for d in [math.hypot(x - a, y - b)] if d < 2.2 * s)
    w.terrain('ridge', -110, 110, 58, 250, 190, 150, lambda x, y: -1 + dent(x, y, hole) + 15 * max(0, min(1, (y - 110) / 90)) * ridged(x, y, .018) * .8 + 1.2 * fbm(x, y, .06), ground)
    w.layer = 'base'; h2 = [(-6.5, 12, 3.2), (4.8, 6, 2.2), (-2.4, 1, 1.6), (9.5, 17, 2.6), (-11, 26, 3.6), (-1.6, 24, 1.8), (7.5, -3, 1.4), (-5, -6, 1.5), (13, 30, 3), (1.6, 15, 1.2)]
    land = lambda x, y: 1 + dent(x, y, h2) + 1.0 * fbm(x, y, .07) + 1.6 * min(1.5, max(0, (abs(x) - 8) / 9)) - 7 * max(0, (y - 56) / 10); w.terrain('land', -44, 44, -24, 68, 230, 230, land, w.mat('moonrock2', '#9a86b0', .95), True); white = w.mat('hull', '#e4e2ee', .45, coat=.3); dark = w.mat('frame', '#34304c', .6); orange = w.mat('orange', '#e8743c', .5); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6)
    for x, y, r in ((-4.6, 41, 4.1), (2.0, 45.5, 2.9), (-9.6, 47, 2.6)):
        z = land(x, y) - .2; prof = [(r * math.cos(a), r * .92 * math.sin(a)) for a in [i * math.pi / 28 for i in range(15)]]; w.lathe([(r * 1.04, -.8), (r * 1.04, .35), (r, .36)] + prof[1:], white, (x, y, z), 40); w.lathe([(r * 1.055, .1), (r * 1.055, .3), (r, .31)], orange, (x, y, z), 40)
        for i in range(9): a = -math.pi / 2 + (i - 4) * .42; e = .42; w.ball((x + r * .985 * math.cos(e) * math.cos(a), y + r * .985 * math.cos(e) * math.sin(a), z + r * .93 * math.sin(e)), .115 * r, glass, (1, 1, 1), 2)
        w.light('POINT', (x, y - r - 1.6, z + 1.5), '#ff9d4a', 34 * r, .4, warm=True)
    a = Vector((-1.2, 42.5, land(-1.2, 42.5) + .9)); w.tube([(-3, 41.6, a.z), (1.6, 45, a.z)], .8, white); w.tube([(-8.6, 46.4, a.z), (-6, 43, a.z)], .7, white); d = Vector((-3.9, 37.0, land(-3.9, 37))); w.box(d + Vector((0, 0, 1)), (1.7, 1.4, 2.4), white, bevel=.2); w.box(d + Vector((0, -.72, .9)), (1.1, .1, 1.8), orange, bevel=.05); w.box(d + Vector((0, -.8, 1.3)), (.5, .05, .4), glass)
    rocket(w, (7.8, 40, land(7.8, 40)), 1.12); rover(w, (.6, 27.5, land(.6, 27.5)), .5); ast = Vector((-3.4, 24, land(-3.4, 24))); astronaut(w, ast, .5)
    dish = Vector((11.2, 48, land(11.2, 48))); w.tube([dish, dish + Vector((0, 0, 3))], .16, dark); o = w.lathe([(0, 0), (.9, .12), (1.6, .45), (2.0, .85)], white, dish + Vector((0, 0, 3.2)), 28); o.rotation_euler = (.9, -.5, 0); o.modifiers.new('s', 'SOLIDIFY').thickness = .08
    rocks(w, [(x, y, land(x, y)) for x, y in scatter(w, 70, -14, 14, -10, 44)], (.12, .6), st)
    w.layer = 'near'; rise = lambda x, y: 3.9 * max(0, 1 - math.hypot((x + 6) / 6, (y + 14) / 6.5)) ** .8 + 3.3 * max(0, 1 - math.hypot((x - 6.4) / 4.6, (y + 15) / 5.4)) ** .8; front = lambda x, y: -1 + rise(x, y) + .3 * fbm(x, y, .5) * min(1, rise(x, y)); w.terrain('front', -14, 14, -21, -6, 100, 60, front, w.mat('ground', '#3a305a', 1)); cr = w.mat('crystal', '#8fd8ff', .15, emit='#5ab8ff', strength=1.6, sss=.2)
    for x, y, n in ((-3.6, -13.6, 7), (4.6, -14.2, 5)):
        for i in range(n): q = R.uniform(.5, 1.5); o = w.lathe([(.0, -.2), (.16, -.2), (.19, .75), (0, 1.1)], cr, (x + R.uniform(-.5, .5), y + R.uniform(-.4, .4), front(x, y)), 6, smooth=False, scale=q); o.rotation_euler = (R.uniform(-.5, .5), R.uniform(-.6, .6), i)
        w.light('POINT', (x, y - .5, front(x, y) + .8), '#5ab8ff', 26, .3, warm=True); w.points.setdefault('glows', []).append((Vector((x, y, front(x, y) + .7)), w.layer, '#6ac0ff', .8))
    w.light('SUN', (0, 0, 50), '#ffe0c8', 3.0, .02, aim=(-64, 34, 22)); w.light('SUN', (0, 0, 50), '#8a7aff', .5, .5, aim=(40, 40, 10))
    def glow(a, b):
        n = cloudy(a, b, 2.2, seed=6, warp=.5); m = cloudy(a, b, 3.1, seed=15, warp=.45); q = np.clip(n * 2.3 - .85, 0, 1); p = np.clip(m * 2.2 - .9, 0, 1); d = np.clip(cloudy(a, b, 5, seed=30, warp=.5) * 2.4 - .8, 0, 1)
        img = q[..., None] * np.array([.46, .16, .52]) + p[..., None] * np.array([.10, .26, .55]) + (q * p)[..., None] * np.array([.55, .28, .30]); img = img * (1 - .55 * d[..., None]) * .72; img = sky_stars(img, 2600, 8, 1.0); y = np.mgrid[0:b, 0:a][0] / b; return img * np.clip((.66 - y) / .2, 0, 1)[..., None]
    w.skyglow = glow; w.sky = dict(stars=1.2); w.mist = '#a890e8'; w.mists = [(2, .555, .05, 6, .28)]; w.fx = dict(); w.dark = ('planet', 'rocks', 'ridge'); w.moves = dict(rocks='bob'); w.depth = dict(planet=.008, rocks=.030, ridge=.030, base=.062, near=.125); return w


def ringed(n, l, b):
    geo = n.new('ShaderNodeTexCoord'); ln = n.new('ShaderNodeVectorMath'); ln.operation = 'LENGTH'; nz = n.new('ShaderNodeTexNoise'); nz.noise_dimensions = '1D'; nz.inputs['Scale'].default_value = .16; r = n.new('ShaderNodeValToRGB'); r.color_ramp.elements[0].color, r.color_ramp.elements[1].color = srgb('#8a6a8c'), srgb('#f4dcc8'); r.color_ramp.elements[0].position, r.color_ramp.elements[1].position = .35, .65
    l.new(geo.outputs['Object'], ln.inputs[0]); l.new(ln.outputs['Value'], nz.inputs['W']); l.new(nz.outputs[0], r.inputs[0]); l.new(r.outputs[0], b.inputs['Base Color'])


def rocket(w, pos, s):
    P = Vector(pos); white = w.mats['hull']; red = w.mat('rocketred', '#d8483c', .45, coat=.3); dark = w.mats['frame']; w.lathe([(0, 1.1), (.75, 1.1), (1.15, 1.6), (1.4, 3.2), (1.42, 5.6), (1.15, 7.4)], white, P, 32, scale=s); w.lathe([(1.16, 7.38), (.8, 8.6), (.3, 9.7), (0, 10.2)], red, P, 32, scale=s); w.lathe([(.55, .55), (.85, .45), (.6, 1.15)], dark, P, 20, scale=s)
    for i in range(3):
        a = -1.2 + i * 2.094; d = Vector((math.cos(a), math.sin(a), 0)); v = [P + (d * r + Vector((0, 0, z))) * s for r, z in ((1.1, 3.4), (2.5, 1.6), (2.6, 0), (2.2, 0), (1.05, 1.5))]; o = w.mesh('fin', v, [(0, 1, 2, 3, 4)], red); o.modifiers.new('s', 'SOLIDIFY').thickness = .16
    for z, r in ((5.8, .52), (3.9, .36)): w.ball(P + Vector((0, -1.32, z)) * s, r * s, dark, (1, .32, 1), 3); w.ball(P + Vector((0, -1.42, z)) * s, r * .78 * s, w.mats['window'], (1, .32, 1), 3)
    w.lathe([(1.435, 4.7), (1.435, 4.95)], red, P, 32, scale=s); w.light('POINT', P + Vector((-1, -3.2, 2.5)) * s, '#ff9d4a', 110, .3, warm=True)


def rover(w, pos, turn):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)); bx = lambda c, s, m, b=.05: w.box(at(*c), s, m, (0, 0, turn), b); bx((0, 0, .95), (2.8, 1.5, .5), w.mats['hull'], .12); bx((.4, 0, 1.45), (1.2, 1.2, .6), w.mats['window'], .15); bx((.4, 0, 1.8), (1.35, 1.35, .1), w.mats['hull']); bx((-.9, 0, 1.4), (.8, 1.1, .45), w.mats['orange'], .08)
    for x in (-1.05, 0, 1.05):
        for y in (-.85, .85): o = w.lathe([(0, -.16), (.36, -.16), (.42, 0), (.36, .16), (0, .16)], w.mats['frame'], at(x, y, .42), 16); o.rotation_euler = (math.pi / 2, 0, turn)
    for y in (-.45, .45): w.ball(at(1.42, y, 1.0), .11, w.mat('head', '#fff0d0', .3, emit='#ffe8c0', strength=16), detail=2)
    w.light('POINT', at(2.6, 0, .9), '#ffe8c0', 60, .3, warm=True)


def astronaut(w, P, turn):
    s = w.mats['hull']; v = w.mat('visor', '#e8a040', .08, metallic=.6); o = w.mats['orange']; b = lambda c, r, sc, m=s: w.ball(P + Vector(c), r, m, sc, 3); b((0, 0, 1.15), .36, (1, .8, 1.15)); b((0, 0, 1.75), .34, (1, 1, .95)); b((.0, -.17, 1.76), .25, (1, .8, .8), v); w.box(P + Vector((0, .36, 1.25)), (.6, .3, .8), o, bevel=.08)
    for x in (-1, 1): w.tube([P + Vector((x * .16, 0, .9)), P + Vector((x * .19, -.03, .15))], .15, s); b((x * .19, -.08, .1), .16, (.9, 1.35, .7), o)
    w.tube([P + Vector((-.32, 0, 1.4)), P + Vector((-.55, -.1, 1.1)), P + Vector((-.5, -.2, .85))], .11, s); w.tube([P + Vector((.32, 0, 1.4)), P + Vector((.68, -.05, 1.6)), P + Vector((.78, -.08, 2.05))], .11, s)
    f = P + Vector((-1.3, .3, 0)); w.tube([f, f + Vector((0, 0, 2.5))], .035, w.mats['frame']); w.mesh('flag', [f + Vector((0, 0, 2.5)), f + Vector((-1.15, .05, 2.45)), f + Vector((-1.15, .05, 1.8)), f + Vector((0, 0, 1.78))], [(0, 1, 2, 3)], o)


def underwater():
    """A coral reef with a sunken ship."""
    w = World('#1f7f9c', 30, 205, .93, seed=43); R = w.rnd
    w.ambient([(-1, '#0a2a40'), (-.1, '#176a8a'), (.06, '#2f9ab0'), (.25, '#45b4c4'), (.6, '#7fd8dc'), (1, '#b4f0ec')], .42)
    w.camera((0, -34, 7.8), (0, 40, 11.6), 47); sand = w.mat('sand', '#a89a78', .95)
    w.layer = 'back'; floor = lambda x, y: .5 + 1.6 * fbm(x, y, .035) + .03 * (y - 60) + 13 * max(0, (abs(x + 2) - 12) / 34) ** 1.3 * (.8 + .5 * ridged(x, y, .03)); w.terrain('back', -80, 80, 58, 170, 100, 70, floor, w.mat('reef', '#4f8a8c', .95)); ship(w, (4.0, 84, floor(4, 84) - .6), .5, 1.55)
    kelp = w.mat('kelp', '#3f8a5c', .8, vary=.25)
    def strand(x, y, z, h, r=.32, kind=None):
        ph = R.random() * 6; v, f = [], []; n = 22; a = R.random() * 3.1
        for i in range(n): t = i / (n - 1); cx = x + .05 * h * math.sin(t * 5 + ph); half = r * (1 - .6 * t) * (1.25 if i % 2 else .7); v += [(cx - half * math.cos(a), y - half * math.sin(a), z + h * t), (cx + half * math.cos(a), y + half * math.sin(a), z + h * t)]
        for i in range(n - 1): f.append((i * 2, i * 2 + 1, i * 2 + 3, i * 2 + 2))
        w.mesh('kelp', v, f, kelp, True, kind)
    for i in range(70): x, y = R.choice((-1, 1)) * R.uniform(9, 30), R.uniform(62, 110); strand(x, y, floor(x, y) - .3, R.uniform(9, 24), .45)
    w.layer = 'reef'; bed = lambda x, y: .4 + .8 * fbm(x, y, .06) + 3.6 * min(1.5, max(0, (abs(x + .6) - 4.6) / 9)) ** 1.2 - 6 * max(0, (y - 48) / 10); w.terrain('bed', -40, 40, -24, 58, 150, 150, bed, sand, True); st = w.mat('stone', '#5f7a80', .95, vary=.2)
    for i in range(46): x = R.choice((-1, 1)) * R.uniform(5.2, 13); y = R.uniform(2, 44); w.ball((x, y, bed(x, y)), R.uniform(.6, 1.9), st, (1, 1, .75), 3, .6, False, i)
    pal = ['#f0687c', '#f79a50', '#b070e0', '#f4c858', '#50d0c0', '#f088c0']; cm = [w.mat('coral' + c, c, .75, vary=.1, sss=.15) for c in pal]
    def branch(p, d, L, r, m, depth):
        q = p + d * L; w.tube([p, q], r, m, taper=.75); w.ball(q, r * .85, m, detail=2) if depth == 0 else [branch(q, (d + Vector((R.uniform(-.75, .75), R.uniform(-.5, .5), R.uniform(.0, .4)))).normalized(), L * .74, r * .72, m, depth - 1) for _ in range(3)]
    def fan(P, s, m):
        for i in range(17): a = (i - 8) * .15; w.tube([P, P + Vector((math.sin(a) * .5, .04 * math.sin(i), math.cos(a) * .55)) * s, P + Vector((math.sin(a * 1.25) * 1.05, .05, math.cos(a * 1.25) * 1.15)) * s], .035 * s, m, taper=.5)
        for r in (.45, .7, .95): w.tube([P + Vector((math.sin(q * .16) * r, .03, math.cos(q * .16) * r)) * s for q in range(-8, 9)], .022 * s, m)
    def brain(P, s, m): o = w.ball(P, s, m, (1, 1, .72), 4); [setattr(v, 'co', v.co * (1 + .045 * math.sin(14 * noise.noise(v.co * 1.8) * 2.2))) for v in o.data.vertices]
    def tubes(P, s, m): [w.lathe([(.16, 0), (.20, h * .7), (.25, h), (.17, h + .02), (.13, h * .6)], m, P + Vector((R.uniform(-.5, .5), R.uniform(-.4, .4), -.1)) * s, 12, scale=s) for h in [R.uniform(.8, 2.0) for _ in range(6)]]
    spots = [(-5.6, 12, 1.3), (-7.2, 17, 1.6), (-5.4, 23, 1.2), (-8.4, 26, 1.8), (-6.4, 32, 1.5), (-9.4, 36, 1.8), (6.0, 14, 1.4), (7.6, 19, 1.6), (5.4, 25, 1.2), (8.6, 29, 1.7), (6.8, 35, 1.5), (9.8, 39, 1.8), (-4.4, 5, .9), (4.8, 6, 1.0), (-6.4, 6.5, 1.2), (6.8, 8, 1.2), (-3.9, 38, 1.1), (4.0, 41, 1.1), (-10.8, 20, 1.9), (11.2, 22, 1.9)]
    for i, (x, y, s) in enumerate(spots):
        P = Vector((x, y, bed(x, y) - .1)); k = i % 4
        if k == 0: [branch(P, Vector((R.uniform(-.4, .4), R.uniform(-.3, .3), 1)).normalized(), .72 * s, .13 * s, cm[i % 6], 3) for _ in range(2)]
        elif k == 1: fan(P, 1.5 * s, cm[(i + 1) % 6])
        elif k == 2: brain(P + Vector((0, 0, .2)), .9 * s, cm[(i + 2) % 6]); tubes(P + Vector((1.3 * s, .3, 0)), s * .8, cm[(i + 5) % 6])
        else: tubes(P, 1.1 * s, cm[i % 6])
    for i, (x, y, c, s) in enumerate(((-3.6, 14, '#5fe8e0', .9), (3.9, 19, '#ff8fd0', .9), (-4.4, 28, '#a08fff', 1.0), (4.6, 32, '#5fe8e0', 1.0), (-2.9, 4, '#ff8fd0', .7), (3.4, .5, '#a08fff', .7))): anemone(w, (x, y, bed(x, y) - .1), s, c)
    chest(w, (1.2, 24, bed(1.2, 24)), -.5); star = w.mat('starfish', '#f0784c', .8)
    for x, y in ((-1.8, 9), (2.2, 12), (-.6, 18), (1.6, 4)): z = bed(x, y) + .08; [w.tube([(x, y, z), (x + .42 * math.cos(q * 1.257), y + .42 * math.sin(q * 1.257), z - .02)], .12, star, taper=.35) for q in range(5)]
    w.layer = 'near'; nr = w.mat('ground', '#174858', 1); front = lambda x, y: -1 + 4.0 * max(0, 1 - math.hypot((x + 6) / 5.6, (y + 14) / 6.5)) ** .7 + 3.4 * max(0, 1 - math.hypot((x - 6.2) / 4.4, (y + 15) / 5.4)) ** .7; w.terrain('front', -14, 14, -21, -6, 80, 40, front, nr); kelp = w.mat('kelp_near', '#1c5f58', .85, vary=.2)
    for i in range(20): x, y = R.choice((-1, -1, 1)) * R.uniform(3.6, 6.8), R.uniform(-15, -9); strand(x, y, front(x, y) - .3, R.uniform(4, 13) if x < 0 else R.uniform(2.5, 6), .22, 'sway')
    w.light('SUN', (0, 0, 50), '#d8fff4', 1.7, .15, aim=(8, 24, -10)); w.light('SUN', (0, 0, 50), '#5fc8e0', .7, .5, aim=(-10, 60, -30))
    w.sky = {}; w.mist = '#8fe0e0'; w.mists = [(0, .58, .12, 6, .28)]; w.fx = dict(rays=1.0, fish=1.0, bubbles=1.0); w.dark = ('back', 'near'); w.moves = dict(near='sway'); w.depth = dict(back=.022, reef=.066, near=.125); return w


def anemone(w, pos, s, color):
    P = Vector(pos); m = w.mat('ane' + color, color, .6, sss=.4, emit=color, strength=.55); r = random.Random(int(s * 100) + ord(color[1]))
    for i in range(34): a = i * 2.4; q = .42 * math.sqrt(i / 34); d = Vector((math.cos(a), math.sin(a), 0)); L = r.uniform(.6, .95); w.tube([P + d * q * s, P + (d * q * 1.5 + Vector((0, 0, L * .6))) * s, P + (d * q * (2.1 + r.uniform(-.3, .3)) + Vector((r.uniform(-.1, .1), 0, L))) * s], .045 * s, m); w.ball(P + (d * q * 2.1 + Vector((0, 0, L))) * s, .055 * s, m, detail=1)
    w.light('POINT', P + Vector((0, -.5, .9 * s)), color, 34 * s * s, .4, warm=True); w.points.setdefault('glows', []).append((P + Vector((0, 0, .7 * s)), w.layer, color, s))


def chest(w, pos, turn):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)); wood = w.mat('chest', '#7a4c30', .85, vary=.1); gold = w.mat('coin', '#ffcf5a', .3, metallic=.5, emit='#ffb030', strength=.8); iron = w.mat('band', '#c49a4a', .4, metallic=.7); bx = lambda c, s, m, rx=0: setattr(w.box(at(*c), s, m, bevel=.03), 'rotation_euler', (M @ Euler((rx, 0, 0)).to_matrix()).to_euler())
    bx((0, 0, .4), (1.9, 1.2, .9), wood); bx((0, .85, 1.35), (1.9, .25, 1.1), wood, -.35); [(bx((x, -.02, .4), (.14, 1.26, .94), iron), bx((x, .83, 1.36), (.14, .32, 1.14), iron, -.35)) for x in (-.7, .7)]; r = random.Random(3); [w.ball(at(r.uniform(-.8, .8), r.uniform(-.45, .45), .86 + r.uniform(0, .18)), .12, gold, (1, 1, .4), 2) for _ in range(50)]; [w.ball(at(r.uniform(-1.6, 1.6), r.uniform(-1.6, -.7), .02), .11, gold, (1, 1, .4), 2) for _ in range(12)]
    w.light('POINT', at(0, -.4, 1.5), '#ffb848', 60, .3, warm=True); w.points.setdefault('halos', []).append((at(0, 0, 1), w.layer, .8))


def ship(w, pos, turn, s):
    """Wreck of a sailing ship, leaning."""
    P = Vector(pos); M = Euler((.10, -.24, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)) * s; wood = w.mat('wreck', '#5a5248', .9, vary=.15); N, K = 18, 8; v, f = [], []
    for i in range(N + 1):
        q = i / N * 2 - 1; half = 1.9 * (1 - abs(q) ** 3) * (1 if q < 0 else .95) + .05; deck = 3.0 + 1.5 * q ** 2 + (.8 if q < -.55 else 0)
        for j in range(K + 1): a = math.pi * j / K; v.append(at(q * 7, -half * math.cos(a) * (.75 + .25 * abs(math.cos(a))), deck * (1 - math.sin(a) ** .8) + .2 * q * q))
    for i in range(N):
        for j in range(K):
            if (i, j) in ((6, 1), (7, 1), (7, 2), (11, 2), (12, 2), (12, 1)): continue
            a = i * (K + 1) + j; f.append((a, a + 1, a + K + 2, a + K + 1))
    o = w.mesh('hull', v, f, wood); o.modifiers.new('s', 'SOLIDIFY').thickness = .15
    for x, h in ((-3.6, 7.5), (.4, 10), (3.8, 6)): w.tube([at(x, 0, .5), at(x, 0, h)], .17 * s, wood, taper=.6); w.tube([at(x, -2.1, h * .74), at(x, 2.1, h * .74)], .09 * s, wood)
    w.tube([at(6.6, 0, 4.3), at(9.6, 0, 5.6)], .13 * s, wood, taper=.5); cloth = w.mat('rag', '#8a9a90', .95)
    for x, h in ((.4, 10),): v = [at(x, -1.9, h * .73), at(x, 1.9, h * .73), at(x + .3, 1.5, h * .45), at(x + .5, .5, h * .52), at(x + .3, -.4, h * .42), at(x + .2, -1.6, h * .5)]; w.mesh('rag', v, [(0, 1, 2, 3, 4, 5)], cloth)
