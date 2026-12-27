"""Forest, starry night, sea, aurora, winter, autumn, lavender, desert."""
from parts import *
from lake import cabin, lamp, boat
from village import house, snowed, street_lamp, SNOWY
from magic import fern, bumpy, old_tree, cup


def forest():
    """Morning in the mountains, first sun between the pines."""
    w = World('#8fbfa6', 34, 300, .9, seed=21); R = w.rnd
    w.ambient([(-1, '#14302c'), (-.02, '#a9c9a6'), (.05, '#ffe3b0'), (.14, '#b4d3b4'), (.4, '#4f8f8f'), (1, '#1f4d5c')], .62)
    w.camera((0, -34, 7.6), (0, 40, 11.8), 47)
    w.layer = 'far'; mountains(w, w.mat('peak', '#5d8f86', .95), peak_x=-20, seed=50, height=74)
    bark = w.mat('bark', '#4a3428', .9)
    w.layer = 'hills'
    hill = lambda x, y: -1 + 30 * max(0, min(1, (y - 140) / 95)) * (.32 + .5 * abs(x - 12) / 85 + .35 * (fbm(x + 40, y, .018) + .4))
    w.terrain('hill', -170, 170, 136, 262, 80, 40, hill, w.mat('slope', '#3a6b55', 1)); place_many(w, w.pine_meshes(3, w.mat('leaf_far', '#2f6652', .95, vary=.25), bark, 5), scatter(w, 900, -125, 125, 142, 248), hill, (7, 13), .4)
    w.layer = 'slopes'
    valley = lambda x, y: -.5 + 11 * min(1.4, max(0, (abs(x + 4 - 6 * math.sin(y * .03)) - 5) / 22)) ** 1.1 + 1.2 * fbm(x, y, .05) + .03 * (y - 60)
    grass = w.mat('grass', '#4f7d4c', 1, vary=.0); w.terrain('valley', -60, 60, 56, 134, 90, 56, valley, grass)
    leaf = w.mat('leaf', '#2c6148', .9, vary=.3); pn = w.pine_meshes(5, leaf, bark, 7)
    place_many(w, pn, scatter(w, 230, -38, 38, 62, 128), valley, (8, 15), ok=lambda x, y: abs(x + 4 - 6 * math.sin(y * .03)) > 6.5)
    w.layer = 'glade'
    path = lambda y: 1.5 + 3.2 * math.sin(y * .07 + .6)
    def glade(x, y): return .4 + 3.0 * min(1, max(0, (abs(x - path(y)) - 2) / 13)) ** 1.2 + .5 * fbm(x, y, .12) + .02 * max(0, y) - 8 * max(0, (y - 50) / 12)
    def trail(n, l, b):
        at = n.new('ShaderNodeAttribute'); at.attribute_name = 'path'; mix = n.new('ShaderNodeMix'); mix.data_type = 'RGBA'; q = [i for i in mix.inputs if i.type == 'RGBA']
        q[0].default_value, q[1].default_value = srgb('#4c7a45'), srgb('#a98d63'); l.new(at.outputs['Fac'], mix.inputs[0]); l.new([o for o in mix.outputs if o.type == 'RGBA'][0], b.inputs['Base Color'])
    o = w.terrain('glade', -40, 40, -24, 60, 160, 150, glade, w.mat('meadow', '#4c7a45', 1, custom=trail), True)
    a = o.data.attributes.new('path', 'FLOAT', 'POINT')
    for i, v in enumerate(o.data.vertices): a.data[i].value = max(0, min(1, (1.35 - abs(v.co.x - path(v.co.y)) + .5 * fbm(v.co.x, v.co.y, .6)) / .5))
    for x, y, s in ((-10, 40, 16), (-7.4, 45, 12), (-12.5, 33, 13), (9.4, 43, 15), (12.4, 38, 18), (7.2, 48, 11), (13.5, 30, 12), (-14, 45, 18), (16, 44, 17), (-9.6, 24, 6)): w.place(R.choice(pn), (x, y, glade(x, y) - .3), s, None)
    deer(w, (-4.6, 26, glade(-4.6, 26)), .15, 1.25); deer(w, (-6.8, 28.5, glade(-6.8, 28.5)), 2.7, .95, '#a87a54')
    tuft = [tuft_mesh(w.mat('tuft', '#6f9a50', 1, vary=.3), seed=i) for i in range(3)]; bloom = [w.mat('bloom' + c, c, .7) for c in ('#f3e6a6', '#e8a0b4', '#f7f3ea')]
    place_many(w, tuft, scatter(w, 900, -14, 14, -8, 40), glade, (.45, 1.0), .05, ok=lambda x, y: abs(x - path(y)) > 1.7)
    for x, y in scatter(w, 260, -12, 12, -6, 34):
        if abs(x - path(y)) > 1.8: w.ball((x, y, glade(x, y) + R.uniform(.35, .7)), .10, R.choice(bloom), (1, 1, .6), 1)
    rocks(w, [(x, y, glade(x, y)) for x, y in scatter(w, 26, -10, 10, 0, 34) if abs(x - path(y)) > 1.6], (.25, .8), w.mat('stone', '#7d8a86', .9, vary=.2))
    w.layer = 'near'
    front = lambda x, y: -1 + 3.8 * max(0, 1 - math.hypot((x + 6) / 5, (y + 14) / 6)) ** .7 + 3.4 * max(0, 1 - math.hypot((x - 6) / 4, (y + 15) / 5)) ** .7
    w.terrain('front', -14, 14, -20, -6, 80, 40, front, w.mat('ground', '#26443a', 1), True); nl = w.mat('leaf_near', '#1f4a3c', .95, vary=.2)
    for x, y, s in ((-5.6, -12.5, 9.5), (-7.4, -10, 13), (6.8, -12, 7)): w.place(R.choice(w.pine_meshes(3, nl, bark, 8)), (x, y, front(x, y) - .3), s)
    fern(w, R, front, scatter(w, 60, -7, 7, -17, -10), lambda x, y: front(x, y) > 0, (.6, 1.2), nl)
    w.light('SUN', (0, 0, 50), '#ffd9a0', 3.0, .06, aim=(-50, -120, -46)); w.light('SUN', (0, 0, 50), '#a9d8d0', .7, .5, aim=(20, 60, -40))
    w.sky = dict(sun=[.66, .415, .05, '#fff0c8']); w.mist = '#e8efd2'; w.mists = [(0, .52, .10, 7, .5), (1, .56, .10, 10, .55), (2, .60, .06, 15, .35)]
    w.fx = dict(rays=.7, fireflies=.35, birds=5); w.dark = ('far', 'hills', 'slopes', 'glade', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.022, slopes=.038, glade=.066, near=.125)
    return w


def night():
    """An observatory on a hill under the Milky Way."""
    w = World('#263a6e', 40, 380, .85, seed=22); R = w.rnd
    w.ambient([(-1, '#0a1024'), (-.02, '#3c5490'), (.05, '#4a63a4'), (.18, '#2f4688'), (.5, '#18275a'), (1, '#0b1434')], 1.05)
    w.camera((0, -34, 7.6), (0, 40, 13.6), 47); bark = w.mat('bark', '#2c2430', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#44598c', .95), peak_x=-50, seed=130, height=62)
    w.layer = 'hills'
    hill = lambda x, y: -2 + 24 * max(0, min(1, (y - 130) / 95)) * (.4 + .35 * math.sin(x * .03 + 1) + .3 * (fbm(x + 40, y, .015) + .4))
    w.terrain('hill', -170, 170, 126, 262, 80, 40, hill, w.mat('slope', '#26406a', 1)); place_many(w, w.pine_meshes(3, w.mat('leaf_far', '#1f3a5e', .95, vary=.25), bark, 5), scatter(w, 520, -125, 125, 132, 248), hill, (6, 12), .4, ok=lambda x, y: fbm(x, y, .03) > -.1)
    w.layer = 'summit'
    top = lambda x, y: -3 + 3.2 * max(0, min(1, (30 - y) / 26)) + 9.4 * math.exp(-((x - 5.5) / 15) ** 2 - ((y - 48) / 20) ** 2) + 4.5 * math.exp(-((x + 17) / 11) ** 2 - ((y - 62) / 18) ** 2) + .5 * fbm(x, y, .1)
    w.terrain('summit', -60, 60, -24, 96, 130, 130, top, w.mat('grass', '#2f5260', 1), True)
    observatory(w, (6.6, 47, top(6.6, 47) - .2), -.35, 1.05)
    pn = w.pine_meshes(4, w.mat('leaf', '#2a5a62', .9, vary=.25), bark, 7)
    for x, y, s in ((13, 50, 10), (15.5, 46, 13), (-1.6, 53, 7), (-14, 58, 11), (-17.5, 60, 14), (-20, 56, 10), (-10.5, 61, 8), (18, 52, 12), (.8, 57, 9), (-13, 66, 13)): w.place(R.choice(pn), (x, y, top(x, y) - .3), s, None)
    tuft = [tuft_mesh(w.mat('tuft', '#3d6a70', 1, vary=.3), seed=i) for i in range(3)]; place_many(w, tuft, scatter(w, 1500, -14, 14, -14, 48), top, (.5, 1.1), .05)
    for i in range(5): # lamps along the path up
        t = i / 4; x, y = -5.4 + 10.5 * t + 1.6 * math.sin(t * 5), 24 + 18.5 * t; small_lamp(w, (x, y, top(x, y)), .8)
    w.layer = 'near'
    front = lambda x, y: -1.2 + 4.2 * max(0, 1 - math.hypot((x + 5.4) / 6, (y + 14) / 7)) ** .7 + 3.2 * max(0, 1 - math.hypot((x - 6.5) / 5, (y + 15) / 6)) ** .7
    w.terrain('front', -14, 14, -21, -6, 80, 40, front, w.mat('ground', '#16283c', 1), True); nl = w.mat('leaf_near', '#13283a', .95, vary=.2)
    tn = [tuft_mesh(nl, 11, 1.2, .5, .03, i) for i in range(3)]; place_many(w, tn, scatter(w, 420, -7.5, 7.5, -18, -9), front, (.6, 1.25), .05, 'sway')
    for x, y, s in ((-5.4, -9, 11), (-7.3, -7, 14), (6.6, -9, 7)): w.place(w.rnd.choice(w.pine_meshes(3, nl, w.mat('bark_front', '#1a1a26', .95), 8)), (x, y, front(x, y) - .3), s)
    w.light('SUN', (0, 0, 50), '#b9ccff', 1.7, .1, aim=(40, 40, -14)); w.light('SUN', (0, 0, 50), '#7f8fe0', .35, .5, aim=(-30, 50, -20))
    w.skyglow = lambda a, b: milky_way(a, b, .75, .27, 1.05, 4, .6)
    w.sky = dict(stars=1.1); w.mist = '#8fa6e0'; w.mists = [(0, .60, .08, 7, .4), (1, .63, .08, 10, .42)]; w.fx = dict(fireflies=.7); w.dark = ('far', 'hills'); w.soft = ('near',); w.moves = dict(near='sway')
    w.depth = dict(far=.012, hills=.024, summit=.058, near=.125); return w


def small_lamp(w, pos, s=1.0, light=38):
    P = Vector(pos); w.lathe([(.07, -.2), (.05, 1.0), (.14, 1.02), (.0, 1.02)], w.mat('lamppost', '#2b2830', .7), P, 8, scale=s); w.ball(P + Vector((0, 0, 1.18 * s)), .15 * s, w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=16), (1, 1, 1.1), 2)
    w.light('POINT', P + Vector((0, -.3, 1.3 * s)), '#ff9d4a', light * s * s, .2, warm=True); w.points.setdefault('halos', []).append((P + Vector((0, 0, 1.18 * s)), w.layer, .55 * s))


def observatory(w, pos, turn, s):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)) * s
    wall = w.mat('obswall', '#c4c8d8', .8); dome = w.mat('dome', '#8fa0c0', .35, metallic=.5); dark = w.mat('frame', '#2a2c3a', .7); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6)
    w.lathe([(3.4, -1.5), (3.4, 3.2), (3.65, 3.25), (3.65, 3.6), (3.3, 3.6)], wall, P, 40, scale=s)
    # dome: a half ball with an open slit towards the viewer's left, telescope looking out
    v, f = [], []; N, K = 48, 14
    for j in range(K + 1):
        e = j / K * math.pi / 2
        for i in range(N + 1):
            a = -math.pi / 2 - .5 + .17 + (2 * math.pi - .34) * i / N; v.append((3.35 * math.cos(e) * math.cos(a), 3.35 * math.cos(e) * math.sin(a), 3.6 + 3.35 * math.sin(e)))
    for j in range(K):
        for i in range(N): q = j * (N + 1) + i; f.append((q, q + 1, q + N + 2, q + N + 1))
    o = w.mesh('dome', [at(*q) for q in v], f, dome, True); m = o.modifiers.new('s', 'SOLIDIFY'); m.thickness = .12
    d = (M @ Vector((math.cos(-math.pi / 2 - .5), math.sin(-math.pi / 2 - .5), 1.05))).normalized(); c = at(0, 0, 4.4)
    w.tube([c, c + d * 3.9 * s], .42 * s, w.mat('scope', '#e4e8f4', .4)); w.tube([c + d * 3.5 * s, c + d * 4.1 * s], .52 * s, dark)
    w.light('POINT', at(0, 0, 5), '#ffb060', 260 * s * s, .5, warm=True)
    for a in (-2.35, -1.05): w.box(at(3.42 * math.cos(a), 3.42 * math.sin(a), 1.7), (.9 * s, .16 * s, 1.2 * s), glass, (0, 0, turn + a + math.pi / 2), .01)
    a = -1.7; w.box(at(3.42 * math.cos(a), 3.42 * math.sin(a), 1.0), (1.25 * s, .2 * s, 2.3 * s), dark, (0, 0, turn + a + math.pi / 2), .02); w.box(at(3.5 * math.cos(a), 3.5 * math.sin(a), 1.5), (.6 * s, .2 * s, .6 * s), glass, (0, 0, turn + a + math.pi / 2), .01)
    for a in (-2.35, -1.7, -1.05): w.light('POINT', at(4.8 * math.cos(a), 4.8 * math.sin(a), 1.8), '#ff9d4a', 90 * s * s, .3, warm=True)


def ocean():
    """Lighthouse at sunset."""
    w = World('#e39a7c', 60, 900, .8, seed=23); R = w.rnd
    w.ambient([(-1, '#1c2340'), (-.02, '#d98a76'), (.03, '#ffb680'), (.12, '#e08a86'), (.3, '#7f6aa8'), (.6, '#36447e'), (1, '#1b2656')], .85)
    w.camera((0, -34, 7.6), (0, 40, 9.6), 47)
    w.layer = 'far'; isle = w.mat('isle', '#5d5a86', .95)
    w.terrain('isle', -260, 60, 330, 470, 90, 30, lambda x, y: -6 + 34 * max(0, 1 - abs((y - 400) / 60)) * (max(0, .5 + .5 * math.sin(x * .022 + .4)) ** 1.6) * (.6 + .5 * ridged(x, y, .02)), isle)
    w.layer = 'water'; water(w, '#16294a', -900, 900, -45, 1200, .30, .22, .08, (.5, 1.4))
    w.icicles = False; w.mat('snow', '#a8523c', .85)
    w.layer = 'cliff'; rock = w.mat('rock', '#6a5a62', .95, vary=.0); green = w.mat('grass', '#5f7a4c', 1)
    def cliff(x, y):
        d = math.hypot((x - 17) / 14.5, (y - 60) / 19) + .16 * fbm(x, y, .12); return -2 + 10.5 * max(0, min(1, (1 - d) * 3.4)) + (1.6 * max(0, 1 - d) if d < 1 else 0)
    o = w.terrain('cliff', -4, 50, 34, 90, 110, 100, cliff, rock); o.data.materials.append(green)
    for p in o.data.polygons: p.material_index = 1 if p.normal.z > .86 and p.center.z > 6 else 0
    lighthouse(w, (9.8, 55, cliff(9.8, 55) - .3), 1.0); house(w, (15.4, 57, cliff(15.4, 57) - .1), -.35, .62, '#e0d2bc', seed=9, lights=60)
    rocks(w, [(R.uniform(1.5, 20), R.uniform(36, 46), R.uniform(-.2, .3)) for _ in range(34)], (.5, 1.7), rock, .7)
    sail(w, (-7.6, 46, 0), .35, 1.0)
    w.layer = 'near'
    dune = lambda x, y: -1.4 + 4.4 * max(0, 1 - math.hypot((x + 6) / 6.5, (y + 14) / 7)) ** .7 + 2.8 * max(0, 1 - math.hypot((x - 6.6) / 4.4, (y + 15.5) / 5)) ** .7
    w.terrain('dune', -14, 14, -21, -6, 80, 40, dune, w.mat('sand', '#7a5f5c', 1), True); t = [tuft_mesh(w.mat('reed', '#5e6248', .95, vary=.25), 13, 1.5, .55, .022, i) for i in range(3)]
    place_many(w, t, scatter(w, 330, -8, 8, -18, -10), dune, (.6, 1.3), .05, 'sway', ok=lambda x, y: dune(x, y) > .3); wood = w.mat('fence', '#6d5648', .9, vary=.2)
    for i in range(6): x, y = -5.6 + i * .62, -13.4 + i * .16; w.box((x, y, dune(x, y) + .45), (.12, .07, 1.35), wood, (R.uniform(-.1, .1), R.uniform(-.12, .12), 0), .01)
    w.light('SUN', (0, 0, 50), '#ffa268', 3.2, .05, aim=(28, -120, -20)); w.light('SUN', (0, 0, 50), '#9fa4ff', .8, .5, aim=(10, 60, -40))
    w.sky = dict(sun=[.30, .488, .058, '#ffe2b0'], stars=.25); w.mirrored(.30, .488, '#ffb070', 7, .026); w.mist = '#ffc9a8'; w.mists = [(0, .525, .035, 8, .35)]
    w.fx = dict(birds=6); w.dark = ('far', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.010, water=(.010, .125), cliff=.05, near=.125); return w


def lighthouse(w, pos, s):
    P = Vector(pos); white = w.mat('lhwhite', '#f2ece2', .7); red = w.mat('lhred', '#c4473c', .6); dark = w.mat('frame', '#2b2a34', .6); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6)
    rad = lambda z: 1.55 - .062 * z
    for i in range(5): z0, z1 = i * 2.4, (i + 1) * 2.4; w.lathe([(rad(z0), z0 - (.8 if i == 0 else 0)), (rad(z1), z1)], red if i % 2 else white, P, 28, scale=s)
    w.lathe([(.8, 12), (1.35, 12.1), (1.35, 12.3), (0, 12.3)], dark, P, 28, scale=s)
    for i in range(14): a = i * 2 * math.pi / 14; w.tube([P + Vector((1.28 * math.cos(a), 1.28 * math.sin(a), 12.3)) * s, P + Vector((1.28 * math.cos(a), 1.28 * math.sin(a), 13.1)) * s], .03 * s, dark)
    w.tube([P + Vector((1.28 * math.cos(i * math.pi / 14), 1.28 * math.sin(i * math.pi / 14), 13.1)) * s for i in range(29)], .04 * s, dark)
    w.lathe([(.72, 12.3), (.72, 13.7), (0, 13.7)], w.mat('lampglow', '#fff0c8', .3, emit='#ffd890', strength=16), P, 16, scale=s); w.lathe([(.98, 13.7), (.85, 13.95), (.3, 14.7), (.08, 14.9), (.05, 15.6), (0, 15.6)], red, P, 20, scale=s)
    for z, a in ((2.4, -1.9), (5.4, -1.3), (8.4, -1.9)): w.box(P + Vector((rad(z) * math.cos(a), rad(z) * math.sin(a), z)) * s, (.5 * s, .2 * s, .8 * s), glass, (0, 0, a + math.pi / 2), .01)
    w.box(P + Vector((0, -1.5, 1.0)) * s, (.95 * s, .25 * s, 1.9 * s), dark, bevel=.02); w.light('POINT', P + Vector((-.6, -2.8, 2)) * s, '#ff9d4a', 110, .3, warm=True); w.light('POINT', P + Vector((0, -2.2, 13)) * s, '#ffd890', 160, .3, warm=True)
    c = P + Vector((0, 0, 13)) * s; w.points['beam'] = [(c, w.layer, 1.0)]; w.points.setdefault('halos', []).append((c, w.layer, 1.6))


def sail(w, pos, turn, s):
    boat(w, pos, turn) if 'plank' in w.mats else (w.mat('plank', '#7a5a42', .8), boat(w, pos, turn)); o = w.layers[w.layer]
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, z: P + M @ Vector((x, 0, z)) * s; cloth = w.mat('sail', '#f6e8d8', .9)
    w.tube([at(.1, .2), at(.1, 5.6)], .05 * s, w.mat('mast', '#5c4334', .8), taper=.6)
    for pts in ([(.2, .75), (2.1, .85), (.2, 5.4)], [(-.02, .8), (-1.9, .75), (-.02, 4.7)]):
        v = [at(*pts[0]), at(*pts[1]), at(*pts[2]), at((pts[0][0] + pts[1][0] + pts[2][0]) / 3, (pts[0][1] + pts[1][1] + pts[2][1]) / 3) + M @ Vector((0, -.35, 0))]; w.mesh('sail', v, [(0, 1, 3), (1, 2, 3), (2, 0, 3)], cloth, True)


def aurora():
    """Red cabins at a fjord, northern lights above."""
    w = World('#2c5a78', 45, 430, .8, seed=24); R = w.rnd
    w.ambient([(-1, '#0c1e30'), (-.02, '#3f7f92'), (.05, '#4fa79c'), (.16, '#2f8a86'), (.35, '#1b4a6a'), (.7, '#101f48'), (1, '#0a1230')], .72)
    w.camera((0, -34, 7.6), (0, 40, 12.4), 47); snow = w.mat('snow', SNOWY, .85, sss=.15); bark = w.mat('bark', '#3a2a26', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#56708f', .9, custom=rocky('#4a6484', '#eaf4ff', 8, 26)), 230, 560, 92, 24, 410, .55)
    w.layer = 'hills'; hill = lambda x, y: -1 + 13 * max(0, min(1, (y - 150) / 60)) * (.3 + .9 * min(1, abs(x + 6) / 60) + .3 * fbm(x, y, .03)); w.terrain('hill', -170, 170, 148, 236, 90, 30, hill, snow)
    place_many(w, snowed(w, 3, '_far', '#2a4a60', 5), scatter(w, 330, -110, 110, 154, 220), hill, (5, 9), .4, ok=lambda x, y: hill(x, y) > 1.5)
    w.layer = 'water'; water(w, '#0b2338', bump=.07)
    w.layer = 'shore'
    def bank(x, y): k = max(1 - math.hypot((x - 13.5) / 15.5, (y - 45) / 15), 1 - math.hypot((x + 24) / 13, (y - 62) / 13)); return -1.4 + 4.6 * max(-.2, k) ** .6 + .3 * fbm(x, y, .15) if k > 0 else -1.4
    w.terrain('bank', -60, 60, 24, 84, 120, 70, bank, snow, True); wood = w.mat('plank', '#7a5a42', .8, vary=.2)
    for i, (x, y, t, s) in enumerate(((10.6, 45, -.35, .92), (4.4, 40.5, -.1, .82), (16.5, 48, -.5, .95))):
        z = max(1.25, bank(x, y) - .1); house(w, (x, y, z), t, s, '#a8392f' if i != 1 else '#b5823a', seed=40 + i, lights=110)
        for a in (-1.7, 1.7):
            for b in (-2, 0): w.tube([(x + a * s, y + b * s, -1), (x + a * s, y + b * s, z)], .13, wood)
    for i in range(20): w.box((3.2 - .15 * i, 36.2 - i * .56, .8), (1.9, .5, .12), wood, (0, 0, -.26), .02); (w.tube([(2.4 - .15 * i, 36.2 - i * .56, -1), (2.4 - .15 * i, 36.2 - i * .56, .8)], .09, wood), w.tube([(4.1 - .15 * i, 36.4 - i * .56, -1), (4.1 - .15 * i, 36.4 - i * .56, .8)], .09, wood)) if i % 4 == 0 else None
    w.mat('frame', '#3b2a26', .7); lamp(w, (1.4, 26.4, .85), 1.7, bark); boat(w, (-2.6, 27, 0), 1.2)
    for x, y, s in ((21, 52, 11), (18.6, 40, 8), (13.5, 54, 10), (-20, 60, 10), (-23, 57, 12), (-17, 63, 8), (-26, 62, 13), (7.5, 52, 9)): w.place(R.choice(snowed(w, 4, '', '#2a5350', 7)), (x, y, bank(x, y) - .3), s, None)
    rocks(w, [(13.5 + 15 * math.cos(a), 45 + 14.6 * math.sin(a), .05) for a in [R.uniform(3, 5.6) for _ in range(40)]], (.35, .95), snow, .6)
    w.layer = 'near'; front = lambda x, y: -1 + 3.8 * max(0, 1 - math.hypot((x + 6) / 6, (y + 14.5) / 7)) ** .75 + 3 * max(0, 1 - math.hypot((x - 6.4) / 4.4, (y + 15.5) / 5)) ** .75
    w.terrain('front', -16, 16, -21, -6, 80, 40, front, snow, True)
    for x, y, s in ((-5.5, -13, 8.5), (-7.4, -10.5, 12), (6.7, -13, 5)): w.place(R.choice(snowed(w, 3, '_near', '#1f3f44', 8)), (x, y, front(x, y) - .3), s)
    w.light('SUN', (0, 0, 50), '#8fffd0', 1.1, .6, aim=(-10, 30, -50)); w.light('SUN', (0, 0, 50), '#a8c0ff', .5, .3, aim=(40, 40, -10))
    for u, v, c in ((.35, .22, '#4fffb0'), (.62, .16, '#4fd0c0'), (.2, .12, '#9a7fff')): w.mirrored(u, v, c, .55, .13)
    w.sky = dict(stars=1.0); w.mist = '#a8e0d8'; w.mists = [(1, .585, .05, 8, .35)]; w.fx = dict(aurora=1.0); w.dark = ('far', 'hills', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.024, water=(.024, .125), shore=.056, near=.125); return w


def snow():
    """A frozen pond in the winter forest at first light."""
    w = World('#c8a8c0', 34, 330, .88, seed=25); R = w.rnd
    w.ambient([(-1, '#4a5a8c'), (-.02, '#d8a8b8'), (.05, '#ffc9b0'), (.16, '#d0a0c0'), (.4, '#7f86c0'), (1, '#3c4c8c')], .50)
    w.camera((0, -34, 7.8), (0, 40, 11.6), 47); sn = w.mat('snow', '#e6e6f6', .85, sss=.15); bark = w.mat('bark', '#4a3630', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#b0a4cc', .9, custom=rocky('#8f8cb8', '#ffe9ea', 4, 20)), peak_x=30, seed=77, height=80)
    w.layer = 'hills'; hill = lambda x, y: 0 + 26 * max(0, min(1, (y - 140) / 95)) * (.34 + .45 * abs(x + 4) / 85 + .35 * (fbm(x + 70, y, .018) + .4)); w.terrain('hill', -170, 170, 134, 262, 80, 40, hill, sn); place_many(w, snowed(w, 3, '_far', '#5a6a90', 5), scatter(w, 720, -125, 125, 142, 248), hill, (7, 13), .4)
    w.layer = 'wood'; back = lambda x, y: 1.4 + 6 * min(1.4, max(0, (abs(x + 1) - 7) / 24)) + 1.0 * fbm(x, y, .06) + .02 * (y - 60); w.terrain('back', -60, 60, 54, 130, 80, 50, back, sn, True); pn = snowed(w, 5, '', '#3d6470', 7)
    place_many(w, pn, scatter(w, 190, -34, 34, 60, 124), back, (7, 14), ok=lambda x, y: abs(x + 1) > 6)
    w.layer = 'pond'
    def bank(x, y): d = math.hypot((x + .5) / (8.2 + 1.2 * math.sin(y * .3)), (y - 21) / 19); return -.5 + 2.4 * min(1, max(0, (d - .92) / .5)) ** .8 + .04 * max(0, y - 20) + .5 * fbm(x, y, .12) * min(1, d) + 1.6 * min(1, max(0, (d - 1.2) / .8)) - 7 * max(0, (y - 54) / 8)
    w.terrain('bank', -44, 44, -24, 62, 170, 160, bank, sn, True); ice = w.mat('ice', '#9fc0e0', .12, coat=.6)
    w.terrain('ice', -14, 14, 0, 44, 2, 2, lambda x, y: 0, ice)
    arch_bridge(w, (-9.6, 34, 1.25), (9.4, 36.5, 1.35), 1.9, 2.0, w.mat('deck', '#7a5642', .85, vary=.15), w.mat('rail', '#6a4536', .8), 1.0, sn)
    for x, y, s in ((-11, 42, 13), (-13.6, 36, 11), (11.8, 43, 14), (14, 37, 12), (-8.4, 48, 9), (8.6, 49, 10), (-14.6, 27, 9), (13.4, 27, 8), (15.8, 45, 17), (-16, 46, 17)): w.place(R.choice(pn), (x, y, bank(x, y) - .3), s, None)
    deer(w, (-5.9, 17.5, bank(-5.9, 17.5) - .05), -.5, 1.15, '#8a5f45'); w.mat('frame', '#3b2a26', .7)
    street_lamp(w, (8.6, 29.5, bank(8.6, 29.5)), 3.8, 'lamp'); street_lamp(w, (-8.8, 30, bank(-8.8, 30)), 3.8, 'lamp2')
    rocks(w, [(x, y, 0) for x, y in [(-.5 + 8.4 * math.cos(a), 21 + 18.6 * math.sin(a)) for a in [R.uniform(0, 6.28) for _ in range(44)]]], (.3, .8), sn, .6)
    w.layer = 'near'; front = lambda x, y: -.8 + 4.0 * max(0, 1 - math.hypot((x + 6) / 6, (y + 14.5) / 7)) ** .75 + 3.4 * max(0, 1 - math.hypot((x - 6.2) / 4.6, (y + 15.5) / 5.5)) ** .75
    w.terrain('front', -16, 16, -22, -6, 80, 40, front, sn, True)
    for x, y, s in ((-5.6, -13, 9), (-7.5, -10.5, 13), (6.8, -13, 6)): w.place(R.choice(snowed(w, 3, '_near', '#2c4a58', 8)), (x, y, front(x, y) - .3), s)
    w.light('SUN', (0, 0, 50), '#ffc8a0', 1.7, .06, aim=(-70, -30, -26)); w.light('SUN', (0, 0, 50), '#a8b4ff', .7, .5, aim=(30, 50, -30))
    w.sky = dict(sun=[.80, .43, .040, '#fff0e0']); w.mist = '#ffe4e4'; w.mists = [(0, .53, .08, 7, .45), (1, .57, .08, 10, .45)]; w.fx = dict(snow=.85); w.dark = ('far', 'hills', 'wood', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.022, wood=.036, pond=.064, near=.125); return w


def autumn():
    """Golden trees along a river, an old stone bridge."""
    w = World('#e0a878', 36, 330, .86, seed=26); R = w.rnd
    w.ambient([(-1, '#2c2430'), (-.02, '#e0a070'), (.05, '#ffcf90'), (.16, '#dca88c'), (.42, '#8088a8'), (1, '#40558c')], .66)
    w.camera((0, -34, 7.8), (0, 40, 11.6), 47); bark = w.mat('bark', '#4a3028', .9); cols = ['#d8702c', '#e09a34', '#b8482c', '#c98a3a', '#8f8a3c']
    w.layer = 'far'; mountains(w, w.mat('peak', '#9a86a0', .95), peak_x=-36, seed=210, height=74)
    w.layer = 'hills'; hill = lambda x, y: 0 + 26 * max(0, min(1, (y - 135) / 95)) * (.34 + .45 * abs(x - 6) / 85 + .35 * (fbm(x + 20, y, .018) + .4)); w.terrain('hill', -170, 170, 130, 262, 80, 40, hill, w.mat('slope', '#a8703c', 1))
    farl = [m for i, c in enumerate(cols) for m in leafy_meshes(w, 2, w.mat('far' + c, c, .95, vary=.15), bark, 6, .24, .2, .5)]; place_many(w, farl, scatter(w, 820, -120, 120, 138, 246), hill, (7, 12), .4)
    trees = [m for c in cols for m in leafy_meshes(w, 2, w.mat('leaf' + c, c, .9, vary=.18), bark, 13, .155, .27)]
    w.layer = 'water'; water(w, '#1c2e40', y1=140, bump=.09)
    w.layer = 'banks'; river = lambda y: -1.5 + 4.5 * math.sin(y * .05 + .3); wide = lambda y: 4.4 + .02 * max(0, 40 - y)
    def bank(x, y): d = abs(x - river(y)) - wide(y); return -1.2 + 2.6 * min(1, max(0, d / 3.4)) ** .8 + .10 * max(0, d - 3) + .5 * fbm(x, y, .12) * min(1, max(0, d)) + .015 * max(0, y)
    grass = w.mat('grass', '#9a7a3c', 1); w.terrain('banks', -60, 60, -24, 128, 190, 210, bank, grass, True)
    ok = lambda x, y: abs(x - river(y)) > wide(y) + 2.6; place_many(w, trees, scatter(w, 130, -36, 36, 46, 126), bank, (8, 13), ok=ok)
    for x, y, s in ((-9.5, 33, 11), (-12.6, 27, 9), (9.2, 38, 12), (13.4, 33, 13), (-13, 41, 14), (11, 24, 8)): w.place(R.choice(trees), (x, y, bank(x, y) - .3), s, None)
    stone_bridge(w, river(44) - 7.6, river(44) + 7.6, 44, 1.5, 3.4); cabin(w, (11.6, 52, bank(11.6, 52)), -.5, .8)
    litter = [w.mat('litter' + c, c, .9) for c in cols[:4]]
    for x, y in scatter(w, 900, -13, 13, 4, 42):
        z = bank(x, y)
        if z > .1: w.ball((x, y, z + .03), R.uniform(.10, .19), R.choice(litter), (1, .7, .15), 1)
    rocks(w, [(river(y) + sd * (wide(y) + R.uniform(.5, 1.4)), y, .05) for y, sd in [(R.uniform(4, 60), R.choice((-1, 1))) for _ in range(90)]], (.25, .8), w.mat('stone', '#7f7a80', .9, vary=.2))
    w.layer = 'near'; front = lambda x, y: -1 + 3.8 * max(0, 1 - math.hypot((x + 6) / 5.4, (y + 14) / 7)) ** .7 + 3.2 * max(0, 1 - math.hypot((x - 6.2) / 4.2, (y + 15) / 5.5)) ** .7
    w.terrain('front', -14, 14, -21, -6, 80, 40, front, w.mat('ground', '#4a3428', 1), True); nl = w.mat('leaf_near', '#8a4422', .9, vary=.2); old_tree(w, nl, -5.1, -10, 0, .48, 14, w.mat('bark_front', '#2a1f20', .95, custom=bumpy), 31, crown=9); fern(w, R, front, scatter(w, 50, -7, 7, -17, -10), lambda x, y: front(x, y) > 0, (.6, 1.1), w.mat('fern', '#7a5a2a', .95, vary=.2))
    w.light('SUN', (0, 0, 50), '#ffc080', 2.8, .06, aim=(-60, -60, -40)); w.light('SUN', (0, 0, 50), '#a8b8ff', .6, .5, aim=(30, 50, -30))
    w.sky = dict(sun=[.74, .40, .046, '#fff0c8']); w.mirrored(.74, .43, '#ffc080', 12, .04); w.mist = '#ffe0b8'; w.mists = [(0, .53, .08, 7, .4), (1, .565, .07, 10, .4)]; w.fx = dict(leaves=1.0, birds=4); w.dark = ('far', 'hills', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.022, water=(.022, .125), banks=.06, near=.125); return w


def stone_bridge(w, x0, x1, y, rise, width):
    st = w.mat('bridge', '#8a8078', .95, vary=.18); n = 26; mid = (x0 + x1) / 2; half = (x1 - x0) / 2; r = half * .62; top = lambda x: 1.7 + rise * (1 - ((x - mid) / half) ** 2)
    for i in range(n):
        x = x0 + (i + .5) * (x1 - x0) / n; q = (x - mid) / r; under = -1 if abs(q) >= 1 else r * .55 * math.sqrt(1 - q * q) - .2; h = top(x) - under
        k = max(1, int(h / .5))
        for j in range(k): w.box((x + w.rnd.uniform(-.02, .02), y, under + (j + .5) * h / k), ((x1 - x0) / n * .98, width + w.rnd.uniform(-.06, .06), h / k * .97), st, bevel=.04)
        for sd in (-1, 1): w.box((x, y + sd * width / 2, top(x) + .38), ((x1 - x0) / n * .98, .34, .72), st, (0, -math.atan(-2 * rise * (x - mid) / half ** 2), 0), .05)


def lavender():
    """Lavender rows, a farmhouse and hot-air balloons."""
    w = World('#d8a0b0', 40, 420, .85, seed=27); R = w.rnd
    w.ambient([(-1, '#2c2440'), (-.02, '#e0a0a0'), (.05, '#ffc9a0'), (.16, '#dca0b8'), (.42, '#8a86c8'), (1, '#46549c')], .72)
    w.camera((0, -34, 7.4), (0, 40, 10.6), 47); bark = w.mat('bark', '#4a3430', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#8f7fb0', .95), peak_x=34, seed=330, height=62)
    w.layer = 'balloons'; balloon(w, w.in_frame(.76, .235, 95), 5.2, ('#e0584a', '#f6e2c4')); balloon(w, w.in_frame(.30, .345, 150), 5.0, ('#5f7fd0', '#f6d27a')); balloon(w, w.in_frame(.90, .40, 230), 5.4, ('#e8a040', '#fff0dc'))
    w.layer = 'hills'; hill = lambda x, y: 0 + 20 * max(0, min(1, (y - 120) / 100)) * (.4 + .3 * math.sin(x * .03 + 2) + .3 * (fbm(x + 40, y, .015) + .4)); w.terrain('hill', -170, 170, 112, 262, 80, 50, hill, w.mat('slope', '#8a9a5c', 1)); g = w.mat('leaf_far', '#5a7a4c', .95, vary=.25)
    place_many(w, leafy_meshes(w, 3, g, bark, 6, .24, .2, .5), scatter(w, 260, -110, 110, 124, 240), hill, (5, 9), .4, ok=lambda x, y: fbm(x, y, .03) > .02)
    w.layer = 'field'; field = lambda x, y: .4 + 3.4 * max(0, min(1, (y - 20) / 80)) ** 1.3 + .5 * math.sin(x * .07 + .5) ; w.terrain('field', -90, 90, -24, 120, 120, 100, lambda x, y: field(x, y) - .02, w.mat('earth', '#8a6a5c', 1), True)
    import bmesh
    bushes = []
    for k in range(4): # a bush is a cushion of flower spikes
        r = random.Random(k); lm = [w.mat('lav' + c, c, .85, vary=.22) for c in ('#7a58c4', '#9a78e0', '#6748a8')]; v, f, mi = [], [], []
        for i in range(46):
            a = r.random() * 6.28; d = .5 * math.sqrt(r.random()); lean = .55 * d; h = r.uniform(.62, 1.0) * (1 - .35 * d); x, y = d * math.cos(a), d * math.sin(a); tx, ty = x + lean * math.cos(a), y + lean * math.sin(a); b = len(v)
            for t, rr in ((.0, .012), (.45, .05), (.75, .055), (1, .004)):
                cx, cy = x + (tx - x) * t, y + (ty - y) * t; v += [(cx + rr * math.cos(q * 2.094), cy + rr * math.sin(q * 2.094), h * t) for q in range(3)]
            for s_ in range(3):
                for q in range(3): f.append((b + s_ * 3 + q, b + s_ * 3 + (q + 1) % 3, b + s_ * 3 + 3 + (q + 1) % 3, b + s_ * 3 + 3 + q)); mi.append(3 if s_ == 0 else r.choice((0, 1, 2)))
        me = bpy.data.meshes.new('lav'); me.from_pydata(v, [], f); [me.materials.append(q) for q in lm]; me.materials.append(w.mat('lavstem', '#6f8a58', .95)); me.polygons.foreach_set('material_index', mi); bushes.append(me)
    for row in range(-19, 20):
        y = -15.0
        while y < 78:
            x = row * 1.55 + .1 * math.sin(y * .3 + row); step = .62 + .008 * max(0, y)
            if abs(x) < .24 * (y + 34) + 2: w.place(bushes[int(R.random() * 4)], (x, y, field(x, y) - .05), 1.02, None, lean=.05)
            y += step
    farmhouse(w, (7.6, 84, field(7.6, 84)), -.3, 1.15); windmill(w, (-13.5, 92, field(-13.5, 92)), .25, 1.25)
    cy = []
    for k in range(3):
        r = random.Random(k); o = [(0, 0)] ; v, f = [], []
        for j in range(12):
            q = j / 11; rr = .11 * math.sin(math.pi * min(1, q * .88 + .1)) ** .7
            for i in range(9): v.append((rr * math.cos(i * .698) * r.uniform(.8, 1.15), rr * math.sin(i * .698) * r.uniform(.8, 1.15), q))
        for j in range(11):
            for i in range(9): f.append((j * 9 + i, j * 9 + (i + 1) % 9, (j + 1) * 9 + (i + 1) % 9, (j + 1) * 9 + i))
        me = bpy.data.meshes.new('cypress'); me.from_pydata(v, [], f); me.materials.append(w.mat('cypress', '#3d5f48', .95, vary=.2)); cy.append(me)
    for x, y, s in ((.6, 88, 11), (2.4, 90, 13), (14.6, 86, 12), (16.6, 88, 14), (18.8, 87, 11), (-7.8, 96, 9), (-19, 94, 10)): w.place(R.choice(cy), (x, y, field(x, y) - .2), s, None, lean=.01)
    w.layer = 'near'; front = lambda x, y: -1.4 + 3.4 * max(0, 1 - math.hypot((x + 5.6) / 5.4, (y + 14) / 7)) ** .7 + 3.2 * max(0, 1 - math.hypot((x - 5.8) / 4.6, (y + 15) / 5.5)) ** .7; w.terrain('front', -14, 14, -21, -7, 80, 40, front, w.mat('ground', '#4a3a48', 1), True)
    place_many(w, bushes, scatter(w, 230, -7.5, 7.5, -18, -10), front, (1.2, 1.9), .05, 'sway', ok=lambda x, y: front(x, y) > -.2)
    w.light('SUN', (0, 0, 50), '#ffb888', 2.6, .06, aim=(60, -50, -30)); w.light('SUN', (0, 0, 50), '#a8a8ff', .7, .5, aim=(-20, 60, -40))
    w.sky = dict(sun=[.20, .462, .048, '#fff0d0']); w.mist = '#ffd8cc'; w.mists = [(0, .535, .06, 7, .4), (2, .56, .05, 10, .35)]; w.fx = dict(birds=4, fireflies=.4); w.dark = ('far', 'balloons', 'hills', 'near'); w.moves = dict(near='sway', balloons='bob'); w.depth = dict(far=.012, balloons=.02, hills=.026, field=.066, near=.125); return w


def balloon(w, pos, r, cols):
    P = Vector(pos); v, f, mi = [], [], []; N, K = 32, 18
    prof = [(math.sin(math.pi * min(1, .02 + .80 * j / K)) ** .85 * (1 if j < K * .72 else 1), math.cos(math.pi * .80 * j / K)) for j in range(K + 1)]
    for a, z in prof: v += [(r * a * math.cos(i * 2 * math.pi / N), r * a * math.sin(i * 2 * math.pi / N), r * (z * 1.12)) for i in range(N)]
    for j in range(K):
        for i in range(N): f.append((j * N + i, j * N + (i + 1) % N, (j + 1) * N + (i + 1) % N, (j + 1) * N + i)); mi.append((i // 2) % 2)
    o = w.mesh('balloon', v, f, None, True); o.location = P; [o.data.materials.append(w.mat('bal' + c, c, .7, haze=True)) for c in cols]; o.data.polygons.foreach_set('material_index', mi)
    low = r * prof[-1][1] * 1.12; wood = w.mat('basket', '#7a5238', .9); w.box(P + Vector((0, 0, low - r * .42)), (r * .3, r * .3, r * .24), wood, bevel=.05)
    for x in (-1, 1):
        for y in (-1, 1): w.tube([P + Vector((x * r * .14, y * r * .14, low - r * .32)), P + Vector((x * r * .36, y * r * .36, low + .1))], .025 * r / 4, wood)


def farmhouse(w, pos, turn, s):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)) * s
    wall = w.mat('farmwall', '#d8c4a4', .95, vary=.05); roof = w.mat('farmroof', '#b8664a', .9, vary=.12); glass = w.mat('window', '#ffd18f', .4, emit='#ffb255', strength=6); blue = w.mat('shutter', '#7f9ac0', .7); dark = w.mat('frame', '#4a3428', .8)
    def bx(c, size, m, rx=0, bevel=.04): o = w.box(at(*c), [q * s for q in size], m, bevel=bevel * s); o.rotation_euler = (M @ Euler((rx, 0, 0)).to_matrix()).to_euler()
    for cx, L, D, H in ((0, 9, 5, 4.6), (6.2, 4.6, 4.2, 3.0)):
        bx((cx, 0, H / 2 - .5), (L, D, H + 1), wall); rise = D * .28; a = math.atan2(rise, D / 2); wd = math.hypot(rise, D / 2) + .5
        for sd in (-1, 1): bx((cx, sd * wd / 2 * math.cos(a), H + rise - wd / 2 * math.sin(a) + .08), (L + .7, wd, .22), roof, -sd * a)
        v = [at(cx + q * L / 2, y, z) for q in (-1, 1) for y, z in ((-D / 2, H), (D / 2, H), (0, H + rise))]; w.mesh('gable', v, [(0, 1, 2), (3, 5, 4)], wall)
    for x, z in ((-3, 3.4), (-1, 3.4), (1, 3.4), (3, 3.4), (-3, 1.4), (-1, 1.4), (3, 1.4), (5.4, 1.5), (7.2, 1.5)):
        y = -2.52 if x < 5 else -2.12; bx((x, y, z), (.75, .12, 1.0), glass, bevel=.01)
        for sd in (-1, 1): bx((x + sd * .58, y - .02, z), (.36, .1, 1.08), blue, bevel=.01)
    bx((1.0, -2.52, .95), (1.0, .14, 2.0), dark); bx((-3, .6, 6.2), (.8, .8, 1.5), wall); w.points.setdefault('chimneys', []).append((at(-3, .6, 7.1), w.layer))
    for x in (-2.4, .8, 3.4, 6.4): w.light('POINT', at(x, -4, 2), '#ff9d4a', 110 * s * s, .3, warm=True)


def desert():
    """An oasis with tents between the dunes at dusk."""
    w = World('#c88a86', 40, 430, .86, seed=28); R = w.rnd
    w.ambient([(-1, '#3a2430'), (-.02, '#d88a70'), (.05, '#ffb080'), (.15, '#d07f8c'), (.36, '#6a5a9c'), (.7, '#2a3470'), (1, '#161f4c')], .80)
    w.camera((0, -34, 7.8), (0, 40, 11.8), 47); sand = w.mat('sand', '#d89a66', .95); 
    w.layer = 'far'
    def mesa(x, y): e = max(0, 1 - abs((y - 400) / 90)); n = fbm(x, y * .4, .011, 3); return -4 + e * (30 * min(1, max(0, (n - .02) * 9)) + 14 * min(1, max(0, (n + .15) * 6)) + 4)
    w.terrain('mesa', -300, 300, 300, 500, 170, 50, mesa, w.mat('mesa', '#a0605c', .95))
    def dunes(x, y, f, a, ph): q = (y * f + .45 * math.sin(x * f * .55 + ph) + .22 * fbm(x, y, f * .35)) % 1; return a * (q / .72 if q < .72 else (1 - q) / .28) ** 1.35
    w.layer = 'dunes'; mid = lambda x, y: 0 + dunes(x, y, .017, 9.5, .7) + .03 * (y - 100); w.terrain('dunes', -150, 150, 92, 270, 200, 170, mid, w.mat('sandfar', '#cf8f64', .95), True)
    w.layer = 'water'; water(w, '#1f3a56', -14, 14, 12, 42, bump=.05)
    w.layer = 'oasis'
    def oasis(x, y): d = math.hypot((x + .5) / 7.4, (y - 27) / 9.6) + .1 * fbm(x, y, .2); return -.9 + 2.0 * min(1, max(0, (d - .72) / .55)) ** .8 + .055 * max(0, y - 34) + dunes(x + 9, y + 20, .03, 3.2, 2.1) * min(1, max(0, (d - 1.25) / .9)) - 6 * max(0, (y - 82) / 14)
    w.terrain('oasis', -50, 50, -24, 96, 190, 210, oasis, sand, True)
    for x, y, h in ((-7.8, 33, 9.5), (-9.6, 36, 11.5), (-6.4, 38, 8), (7.6, 37.5, 9), (10.4, 33, 12), (8.6, 29.5, 6.5), (-10.6, 27, 7)): palm(w, (x, y, oasis(x, y) - .2), h, R)
    tent(w, (3.0, 43.5, oasis(3, 43.5)), -.2, 1.15, '#e8d4b4', '#b8483c'); tent(w, (-3.8, 46.5, oasis(-3.8, 46.5)), .3, .95, '#e0c49a', '#3d6a8c'); tent(w, (9.4, 48.5, oasis(9.4, 48.5)), -.4, 1.0, '#ead8bc', '#c98a3a')
    fire(w, (-.6, 39.2, oasis(-.6, 39.2)), .8, 260); grass = [tuft_mesh(w.mat('reed', '#7f9a58', .95, vary=.25), 11, 1.3, .4, .03, i) for i in range(3)]
    for i in range(240): a = R.uniform(0, 6.28); q = R.uniform(.93, 1.12); x, y = -.5 + 7.4 * q * math.cos(a), 27 + 9.6 * q * math.sin(a); w.place(R.choice(grass), (x, y, max(oasis(x, y), -.1) - .05), R.uniform(.5, 1.1), None)
    rocks(w, [(x, y, oasis(x, y)) for x, y in scatter(w, 24, -12, 12, 4, 40) if oasis(x, y) > .5], (.25, .8), w.mat('stone', '#b07a62', .9, vary=.15))
    w.layer = 'near'; front = lambda x, y: -1.4 + 4.4 * max(0, 1 - math.hypot((x + 7) / 8, (y + 14) / 7)) ** .8 + 3.0 * max(0, 1 - math.hypot((x - 7) / 6, (y + 16) / 5)) ** .8; w.terrain('front', -18, 18, -22, -6, 80, 40, front, w.mat('ground', '#8a5a4c', 1), True)
    place_many(w, [tuft_mesh(w.mat('dry', '#8a6a48', .95, vary=.2), 12, 1.4, .6, .02, i) for i in range(3)], scatter(w, 60, -7, 7, -17, -11), front, (.6, 1.2), .05, 'sway', ok=lambda x, y: front(x, y) > .6); palm(w, (-5.4, -11.2, front(-5.4, -11.2) - .3), 12.6, R, .26)
    w.light('SUN', (0, 0, 50), '#ffa878', 2.4, .05, aim=(80, -20, -24)); w.light('SUN', (0, 0, 50), '#9f9fff', .8, .5, aim=(-20, 60, -40))
    w.sky = dict(moon=(.86, .115), stars=.8); w.mist = '#ffc4a4'; w.mists = [(0, .53, .05, 9, .35), (1, .565, .04, 14, .28)]; w.fx = dict(); w.dark = ('far', 'dunes', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, dunes=.026, water=(.052, .068), oasis=.06, near=.125); return w


def palm(w, pos, h, R, thick=.20):
    P = Vector(pos); bark = w.mat('palmbark', '#7a5840', .95, vary=.1); leaf = w.mat('palmleaf', '#4f7a4c', .85, vary=.25); a = R.random() * 6.28; lean = R.uniform(.05, .16) * h; top = P + Vector((lean * math.cos(a), lean * .5 * math.sin(a), h))
    pts = [P + Vector((lean * math.cos(a) * t * t, lean * .5 * math.sin(a) * t * t, h * t)) for t in [i / 7 for i in range(8)]]; w.tube(pts, thick, bark, taper=.62)
    n = 15
    for k in range(n):
        q = k * 2.399; up = .75 - 1.2 * k / n; L = h * .36 * R.uniform(.85, 1.1); v, f = [], []; d = Vector((math.cos(q), math.sin(q), 0)); sd = Vector((-d.y, d.x, 0)); m = 11
        for i in range(m):
            t = i / (m - 1); c = top + d * L * t + Vector((0, 0, L * (up * t - .95 * t * t))); half = L * .13 * math.sin(math.pi * min(1, t * .92 + .08)) * (1 if i % 2 else .55); v += [c - sd * half - Vector((0, 0, half * .55)), c + Vector((0, 0, .02)), c + sd * half - Vector((0, 0, half * .55))]
        for i in range(m - 1): f += [(i * 3, i * 3 + 1, i * 3 + 4, i * 3 + 3), (i * 3 + 1, i * 3 + 2, i * 3 + 5, i * 3 + 4)]
        w.mesh('frond', v, f, leaf, False, 'sway')
    for k in range(4): w.ball(top + Vector((.2 * math.cos(k * 1.6), .2 * math.sin(k * 1.6), -.25)), .15, bark, detail=1)


def tent(w, pos, turn, s, cloth, stripe):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)) * s; c = [w.mat('cloth' + q, q, .9, sss=.2) for q in (cloth, stripe)]; glow = w.mat('inside', '#ffb868', .8, emit='#ff9a48', strength=2.2); N = 16
    for part, prof in (('wall', [(2.5, 0), (2.35, 1.7)]), ('roof', [(2.6, 1.62), (1.5, 2.35), (.6, 3.2), (.06, 4.0)])):
        v, f, mi = [], [], []
        for r, z in prof: v += [at(r * math.cos(i * 2 * math.pi / N), r * math.sin(i * 2 * math.pi / N), z) for i in range(N)]
        for j in range(len(prof) - 1):
            for i in range(N):
                if part == 'wall' and i == 11: continue
                f.append((j * N + i, j * N + (i + 1) % N, (j + 1) * N + (i + 1) % N, (j + 1) * N + i)); mi.append(i % 2 if part == 'roof' else 0)
        o = w.mesh(part, v, f, None); [o.data.materials.append(q) for q in c]; o.data.polygons.foreach_set('material_index', mi); m = o.modifiers.new('s', 'SOLIDIFY'); m.thickness = .05
    w.lathe([(1.9, .05), (1.9, 1.6)], glow, P, 16, scale=s); w.tube([at(0, 0, 3.9), at(0, 0, 4.7)], .04 * s, w.mat('frame', '#4a3428', .8)); w.mesh('flag', [at(0, 0, 4.65), at(.7, 0, 4.5), at(0, 0, 4.3)], [(0, 1, 2)], c[1])
    w.light('POINT', at(-.6, -3.2, 1.3), '#ff9d4a', 90 * s * s, .3, warm=True)


def fire(w, pos, s, light):
    P = Vector(pos); st = w.mat('firestone', '#6a6468', .9, vary=.2); log = w.mat('firelog', '#4a2c20', .9); em = w.mat('emberglow', '#ff7a30', .8, emit='#ff5a18', strength=9)
    for i in range(11): a = i * .571; w.ball(P + Vector((.85 * s * math.cos(a), .85 * s * math.sin(a), .1 * s)), .24 * s, st, (1, 1, .8), 2, .4, False, i)
    for i in range(5): a = i * 1.257; w.tube([P + Vector((.6 * s * math.cos(a), .6 * s * math.sin(a), .08 * s)), P + Vector((.05 * math.cos(a), .05 * math.sin(a), .75 * s))], .085 * s, log)
    w.ball(P + Vector((0, 0, .12 * s)), .45 * s, em, (1, 1, .4), 2, .4); w.light('POINT', P + Vector((0, -.35 * s, 1.1 * s)), '#ff8a38', light, .35, warm=True); w.points.setdefault('fire', []).append((P + Vector((0, 0, .15 * s)), w.layer, s))
