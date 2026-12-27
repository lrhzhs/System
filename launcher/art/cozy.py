"""Snow cabin, campfire, rainy window, lantern festival, cherry blossom."""
from parts import *
from lake import cabin, lamp, boat
from village import house, snowed, snowman, SNOWY
from magic import fern, bumpy
from nature import fire, small_lamp


def cabin_in_snow():
    """One warm cabin in the mountains, everything else is quiet."""
    w = World('#3f4f94', 42, 400, .86, seed=31); R = w.rnd
    w.ambient([(-1, '#1c2450'), (-.02, '#6a70b8'), (.05, '#9a86c8'), (.16, '#5a58a8'), (.4, '#262c6c'), (1, '#0d1238')], .62)
    w.camera((0, -34, 8.0), (0, 40, 12.4), 47); sn = w.mat('snow', SNOWY, .85, sss=.15); bark = w.mat('bark', '#3a2a26', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#8f9ad0', .9, custom=rocky('#5f6aa8', '#eef2ff', 6, 24)), 240, 580, 96, -26, 505, .52)
    w.layer = 'hills'; hill = lambda x, y: 0 + 28 * max(0, min(1, (y - 135) / 95)) * (.34 + .45 * abs(x - 8) / 85 + .35 * (fbm(x + 70, y, .018) + .4)); w.terrain('hill', -170, 170, 128, 262, 80, 40, hill, sn); place_many(w, snowed(w, 3, '_far', '#33467a', 5), scatter(w, 760, -125, 125, 138, 248), hill, (7, 13), .4)
    w.layer = 'yard'; pn = snowed(w, 5, '', '#2a5058', 7)
    def yard(x, y): path = math.exp(-((x - 3.6 * math.sin((y + 6) * .075) - 1.2) / 1.5) ** 2) if y < 42 else 0; return 1.2 + 6.2 * math.exp(-((x - 5) / 17) ** 2 - ((y - 56) / 19) ** 2) + 3.5 * min(1.3, max(0, (abs(x - 1) - 9) / 16)) + .7 * fbm(x, y, .09) - .4 * path - 8 * max(0, (y - 84) / 14)
    w.terrain('yard', -50, 50, -24, 100, 170, 170, yard, sn, True); cabin(w, (4.6, 49, yard(4.6, 49) + .15), -.30, 1.22, True)
    for x, y, s in ((-6.5, 55, 13), (-9.5, 50, 15), (-12.5, 56, 17), (12.5, 55, 15), (15.5, 50, 17), (18, 56, 19), (10.4, 60, 12), (-3.4, 61, 11), (-15, 46, 13), (14.4, 40, 10), (-12, 36, 8), (.8, 62, 14), (20, 45, 14), (-18, 58, 18), (6, 64, 15)): w.place(R.choice(pn), (x, y, yard(x, y) - .3), s, None)
    for i, y in enumerate((8, 16, 24, 32, 39.5)): x = 3.6 * math.sin((y + 6) * .075) + 1.2 + (-2.0 if i % 2 else 2.0); small_lamp(w, (x, y, yard(x, y)), 1.05, 70)
    snowman(w, (-4.2, 38, yard(-4.2, 38)), .3, 1.1); wood = w.mat('fence', '#6a4a3a', .85, vary=.2)
    for i in range(12): # wood pile beside the cabin, a sledge in front
        w.tube([(10.4 + .42 * (i % 4) + .2 * (i // 4), 44.0, yard(11, 44) + .25 + .36 * (i // 4)), (10.4 + .42 * (i % 4) + .2 * (i // 4), 45.6, yard(11, 44) + .25 + .36 * (i // 4))], .2, wood)
    z = yard(-1.6, 30); red = w.mat('sledge', '#a83c34', .6)
    for sd in (-.35, .35): w.tube([(-2.9, 30 + sd, z + .55), (-2.7, 30 + sd, z + .1), (-1.0, 30.3 + sd, z + .1)], .05, red)
    for i in range(4): w.box((-1.9, 29.72 + .2 * i, z + .36), (1.5, .14, .06), wood, (0, 0, .17), .01)
    w.layer = 'near'; front = lambda x, y: -.6 + 4.2 * max(0, 1 - math.hypot((x + 6) / 6, (y + 14.5) / 7)) ** .75 + 3.6 * max(0, 1 - math.hypot((x - 6.2) / 4.8, (y + 15.5) / 5.5)) ** .75; w.terrain('front', -16, 16, -22, -6, 80, 40, front, sn, True)
    for x, y, s in ((-5.6, -13, 9.5), (-7.5, -10.5, 13), (6.9, -13, 7)): w.place(R.choice(snowed(w, 3, '_near', '#1f3a48', 8)), (x, y, front(x, y) - .3), s)
    w.light('SUN', (0, 0, 50), '#b4c0ff', 1.15, .06, aim=(36, 46, 4)); w.light('SUN', (0, 0, 50), '#c8a0ff', .35, .5, aim=(-40, 10, 20))
    w.sky = dict(moon=(.86, .105), stars=1.1); w.mist = '#c4c8ff'; w.mists = [(0, .52, .08, 7, .35), (1, .55, .07, 10, .35)]; w.fx = dict(snow=.9); w.dark = ('far', 'hills', 'near'); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.024, yard=.062, near=.125); return w


def campfire():
    """Tent and campfire at the edge of the forest, mountains and stars behind."""
    w = World('#2f5070', 40, 380, .86, seed=32); R = w.rnd
    w.ambient([(-1, '#0c141c'), (-.02, '#3f6480'), (.05, '#5f8494'), (.16, '#335a78'), (.45, '#162c50'), (1, '#0a1632')], 1.0)
    w.camera((0, -30, 6.6), (0, 40, 11.6), 47); bark = w.mat('bark', '#3a2a24', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#5a7a94', .9, custom=rocky('#4a6a86', '#d8e6f2', 14, 34)), 240, 580, 88, 20, 640, .52)
    w.layer = 'hills'; hill = lambda x, y: -1 + 24 * max(0, min(1, (y - 120) / 95)) * (.34 + .5 * abs(x + 10) / 85 + .35 * (fbm(x + 70, y, .018) + .4)); w.terrain('hill', -170, 170, 112, 250, 80, 40, hill, w.mat('slope', '#284a50', 1)); place_many(w, w.pine_meshes(3, w.mat('leaf_far', '#24485a', .95, vary=.25), bark, 5), scatter(w, 880, -120, 120, 120, 240), hill, (7, 13), .4)
    w.layer = 'water'; water(w, '#0c2030', y1=135, bump=.05)
    w.layer = 'camp'
    def camp(x, y): return 1.0 + .35 * fbm(x, y, .16) + 1.8 * min(1.2, max(0, (abs(x + .3) - 7) / 9)) - 5.5 * max(0, (y - 30) / 12) ** 1.5 * (1 if abs(x + 1) < 40 else 0) * min(1, max(0.12, 1 - max(0, abs(x) - 7) / 9)) - 4 * max(0, (y - 52) / 10)
    w.terrain('camp', -40, 40, -24, 66, 150, 150, camp, w.mat('grass', '#3f5a40', 1), True); leaf = w.mat('leaf', '#27503f', .9, vary=.28); pn = w.pine_meshes(5, leaf, bark, 7)
    for x, y, s in ((-9.6, 28, 15), (-12.6, 23, 17), (-7.8, 34, 12), (10.4, 29, 16), (13.4, 24, 18), (8.6, 35, 12), (-15, 32, 19), (16, 33, 20), (12, 38, 15), (-11.5, 39, 15), (-16, 18, 15), (17, 16, 15)): w.place(R.choice(pn), (x, y, camp(x, y) - .4), s, None)
    ridge_tent(w, (4.7, 21, camp(4.7, 21)), -.45, 1.15); fire(w, (-.9, 12.5, camp(-.9, 12.5)), 1.15, 1300); seat = w.mat('seat', '#6a4a38', .9)
    for a, b in (((-4.3, 12.0), (-3.0, 15.0)), ((1.3, 8.8), (3.5, 10.6))): w.tube([(*a, camp(*a) + .3), (*b, camp(*b) + .3)], .38, seat); [w.ball((*p, camp(*p) + .3), .385, w.mat('cut', '#c49a6a', .9), (.3, .3, 1), 2) for p in ()]
    # tripod with kettle, lantern, backpack, guitar on the log
    c = Vector((-.9, 12.5, camp(-.9, 12.5))); iron = w.mat('iron', '#2a2c34', .5, metallic=.6)
    for i in range(3): a = .5 + i * 2.094; w.tube([c + Vector((1.15 * math.cos(a), 1.15 * math.sin(a), 0)), c + Vector((0, 0, 2.5))], .035, seat)
    w.tube([c + Vector((0, 0, 2.45)), c + Vector((0, 0, 1.75))], .015, iron); w.lathe([(.05, 1.72), (.26, 1.66), (.33, 1.42), (.28, 1.22), (0, 1.2)], iron, c, 16); w.points['steam'] = [(c + Vector((.1, 0, 1.75)), w.layer, .28)]
    small_lamp(w, (7.4, 16.4, camp(7.4, 16.4)), .75, 60); bp = Vector((2.6, 18.4, camp(2.6, 18.4))); pack = w.mat('pack', '#3f6f7a', .85); w.ball(bp + Vector((0, 0, .5)), .5, pack, (.85, .62, 1.05), 3); w.ball(bp + Vector((0, -.28, .38)), .3, w.mat('pack2', '#c98a4a', .85), (1, .5, .8), 3); w.tube([bp + Vector((-.45, 0, 1.05)), bp + Vector((.45, 0, 1.05))], .14, w.mat('roll', '#b85a48', .9))
    g = Vector((-3.6, 12.4, camp(-3.6, 12.4) + .7)); body = w.mat('guitar', '#c4813e', .4, coat=.4); o = w.ball(g + Vector((0, -.25, .1)), .34, body, (1, .28, 1), 3); w.ball(g + Vector((.1, -.18, .5)), .26, body, (1, .32, 1), 3); w.ball(g + Vector((.06, -.36, .34)), .09, iron, (1, .3, 1), 2); w.box(g + Vector((.27, -.1, 1.15)), (.09, .06, 1.2), w.mat('neck', '#4a2c20', .5), (0, .2, 0), .01)
    tuft = [tuft_mesh(w.mat('tuft', '#547a4c', 1, vary=.3), seed=i) for i in range(3)]; place_many(w, tuft, scatter(w, 1100, -13, 13, -16, 34), camp, (.35, .85), .05, ok=lambda x, y: math.hypot(x + .9, y - 12.5) > 2.6); rocks(w, [(x, y, camp(x, y)) for x, y in scatter(w, 26, -9, 9, -4, 30) if math.hypot(x + .9, y - 12.5) > 3.5], (.2, .7), w.mat('stone', '#6d7480', .9, vary=.2))
    w.layer = 'near'; front = lambda x, y: -1 + 3.4 * max(0, 1 - math.hypot((x + 5.4) / 5, (y + 11) / 6)) ** .7 + 3.0 * max(0, 1 - math.hypot((x - 5.6) / 4, (y + 12) / 5)) ** .7; w.terrain('front', -14, 14, -18, -3, 80, 40, front, w.mat('ground', '#16262a', 1), True); nl = w.mat('leaf_near', '#132c2c', .95, vary=.2)
    for x, y, s in ((-5.4, -9, 11), (-7.3, -7, 14), (6.4, -9, 8)): w.place(R.choice(w.pine_meshes(3, nl, bark, 8)), (x, y, front(x, y) - .3), s)
    fern(w, R, front, scatter(w, 60, -7, 7, -14, -7), lambda x, y: front(x, y) > 0, (.6, 1.2), nl); w.light('SUN', (0, 0, 50), '#a8c8ff', 1.8, .1, aim=(30, 46, -10))
    w.skyglow = lambda a, b: milky_way(a, b, .9, .22, .8, 12, .52); w.sky = dict(stars=1.0); w.mist = '#a8ccd8'; w.mists = [(1, .565, .06, 8, .4)]; w.fx = dict(fireflies=.7); w.dark = ('far', 'hills'); w.soft = ('near',); w.moves = dict(near='sway'); w.depth = dict(far=.012, hills=.024, water=(.024, .125), camp=.068, near=.125); return w


def ridge_tent(w, pos, turn, s):
    P = Vector(pos); M = Euler((0, 0, turn)).to_matrix(); at = lambda x, y, z: P + M @ Vector((x, y, z)) * s
    def shine(n, l, b): b.inputs['Emission Color'].default_value = srgb('#ff9a48'); b.inputs['Emission Strength'].default_value = .55; w.warm.append((b.inputs['Emission Strength'], 'default_value', .55))
    cloth = w.mat('tentcloth', '#d88a3c', .85, custom=shine); inside = w.mat('inside', '#ffb868', .8, emit='#ff9a48', strength=2.6); rope = w.mat('rope', '#d8ccb4', .9); H, B, L = 2.5, 1.75, 4.4
    for sd in (-1, 1): # sides sag a little
        v, f = [], []
        for i in range(7):
            for j in range(9): t = i / 6; q = j / 8; v.append(at(sd * (B * t + .16 * math.sin(math.pi * t) * -1), L * (q - .5), H * (1 - t) + .0 - .10 * math.sin(math.pi * q)))
        for i in range(6):
            for j in range(8): a = i * 9 + j; f.append((a, a + 1, a + 10, a + 9))
        o = w.mesh('side', v, f, cloth, True); m = o.modifiers.new('s', 'SOLIDIFY'); m.thickness = .04
        w.mesh('flap', [at(0, -L / 2, H - .05), at(sd * B, -L / 2, .02), at(sd * B * .80, -L / 2 - .75, .02), at(sd * .28, -L / 2 - .1, H * .55)], [(0, 1, 2, 3)], cloth); w.tube([at(sd * B * .98, -L / 2, .1), at(sd * (B + 1.1), -L / 2 - .5, 0)], .02, rope)
    w.mesh('back', [at(-B, L / 2 - .1, 0), at(B, L / 2 - .1, 0), at(0, L / 2 - .1, H)], [(0, 1, 2)], inside); w.mesh('floor', [at(-B, -L / 2, .04), at(B, -L / 2, .04), at(B, L / 2, .04), at(-B, L / 2, .04)], [(0, 1, 2, 3)], w.mat('mat', '#8a4a3c', .9)); w.tube([at(0, -L / 2 - .02, 0), at(0, -L / 2 - .02, H + .15)], .04 * s, rope)
    w.light('POINT', at(0, -.2, 1.5), '#ffa050', 120 * s * s, .3, warm=True); w.light('POINT', at(0, -L / 2 - 1.4, .9), '#ff9d4a', 60 * s * s, .3, warm=True)


def sakura():
    """A Japanese garden in spring, all lanterns lit."""
    w = World('#c89ac0', 36, 380, .86, seed=33); R = w.rnd
    w.ambient([(-1, '#3a3458'), (-.02, '#e0a4b8'), (.05, '#ffc4b4'), (.16, '#d8a0c8'), (.42, '#8a80c4'), (1, '#40488c')], .74)
    w.camera((0, -34, 7.8), (0, 40, 11.8), 47); bark = w.mat('bark', '#5a3c38', .9)
    w.layer = 'far'
    def fuji(x, y): d = math.hypot(x + 26, (y - 430) * .8) / 175; return -4 + 88 * max(0, 1 - d) ** 1.75 * (1 + .05 * noise.noise(Vector((math.atan2(y - 430, x + 26) * 7, d * 3, 0)))) - (2.5 if d < .06 else 0)
    w.terrain('fuji', -300, 300, 250, 610, 170, 100, fuji, w.mat('fuji', '#7f7ab4', .9, custom=rocky('#7f7ab4', '#fff2f4', 40, 56)), True)
    w.layer = 'hills'; hill = lambda x, y: -1 + 18 * max(0, min(1, (y - 130) / 80)) * (.3 + .6 * abs(x - 4) / 80 + .35 * (fbm(x + 20, y, .018) + .4)); w.terrain('hill', -170, 170, 122, 246, 80, 40, hill, w.mat('slope', '#7f8f88', 1))
    pk = [w.mat('far' + c, c, .95, vary=.12) for c in ('#e8a4bc', '#f0bccb', '#7f9a88')]; place_many(w, [m for q in pk for m in leafy_meshes(w, 2, q, bark, 7, .23, .22, .5)], scatter(w, 560, -110, 110, 130, 236), hill, (6, 11), .4)
    w.layer = 'water'; water(w, '#24384c', y1=140, bump=.06); trees = [m for c in ('#f2a8c0', '#f8c4d2', '#ea92b0') for m in leafy_meshes(w, 2, w.mat('bloom' + c, c, .85, vary=.10, sss=.2), bark, 17, .145, .33, .5)]
    w.layer = 'garden'; grass = w.mat('grass', '#7a9468', 1)
    def land(x, y): k = max(1 - math.hypot((x - 15) / 11.5, (y - 44) / 30), 1 - math.hypot((x + 15) / 10.5, (y - 34) / 30), .8 * (1 - math.hypot((x - 2) / 34, (y - 92) / 30))); return -1.2 + 4.3 * max(-.2, k) ** .5 + .35 * fbm(x, y, .14) if k > 0 else -1.2
    w.terrain('land', -60, 60, -4, 126, 180, 180, land, grass, True); pagoda(w, (6.4, 80, land(6.4, 80)), .35, 1.22, 3)
    arch_bridge(w, (-7.6, 37, land(-7.6, 37) + .1), (7.4, 41, land(7.4, 41) + .1), 2.3, 2.3, w.mat('deck', '#a8402f', .7), w.mat('rail', '#c43c30', .55), 1.05)
    for x, y, s in ((-9.8, 44, 11), (-11, 31, 10.5), (11.4, 47, 12), (12.6, 33, 11), (-13, 56, 12), (14, 60, 12), (-5, 78, 9), (17, 44, 13), (-17, 40, 13), (15.5, 82, 10), (-10, 88, 10), (0, 96, 9), (-2.4, 88, 8)): w.place(R.choice(trees), (x, y, land(x, y) - .3), s, None)
    for x, y, s in ((-7.4, 28, 1.15), (7.5, 30, 1.15), (-6.6, 20, 1.0), (9.0, 22, 1.0), (3.2, 68, 1.3)): stone_lantern(w, (x, y, land(x, y) - .05), s, 90)
    rocks(w, [(x, y, .02) for x, y in scatter(w, 900, -24, 24, 2, 66) if -.35 < land(x, y) < .25], (.25, .75), w.mat('stone', '#8a8794', .9, vary=.2)); fall = w.mat('petal', '#f8c4d2', .8)
    for x, y in scatter(w, 900, -18, 18, 6, 60):
        z = land(x, y); w.ball((x, y, max(z, .01) + .02), R.uniform(.07, .13), fall, (1, .7, .15), 1) if z > .3 or R.random() < .25 else None
    lily = w.mat('lily', '#5f9a70', .6)
    for x, y in ((-1.6, 14, ), (-.6, 15.4), (2.4, 20), (3.2, 18.6), (-2.6, 24), (1.2, 9)): w.lathe([(0, .03), (.5, .03)], lily, (x, y, .02), 16); w.ball((x + .1, y, .14), .14, w.mats['bloom#f2a8c0'], (1, 1, .8), 1)
    w.layer = 'near'; nb = w.mat('bark_front', '#3a2830', .95, custom=bumpy); nl = [w.mat('nbloom' + c, c, .85, vary=.1, sss=.2) for c in ('#d88aa8', '#e8a4bc')]; q = random.Random(4)
    for pts, r in (([(-7, -11, 13.2), (-4.6, -11, 13.9), (-2.6, -11.4, 13.4), (-.8, -11.6, 13.7)], .20), ([(-4.4, -11, 13.8), (-3.2, -11, 14.9), (-1.8, -11, 15.4)], .12), ([(-5.4, -11, 13.7), (-4.4, -11, 12.4), (-3.4, -11.2, 11.7)], .10)):
        w.tube(pts, r, nb, taper=.3)
        for i in range(24):
            t = q.uniform(.15, 1) * (len(pts) - 1); a, b = Vector(pts[int(min(t, len(pts) - 2))]), Vector(pts[int(min(t, len(pts) - 2)) + 1]); c = a.lerp(b, t - int(min(t, len(pts) - 2))); w.ball(c + Vector((q.uniform(-.35, .35), q.uniform(-.4, .4), q.uniform(-.3, .35))), q.uniform(.14, .34), nl[i % 2], (1, 1, .8), 2, .5, False, i)
    front = lambda x, y: -1 + 3.4 * max(0, 1 - math.hypot((x + 6) / 5.2, (y + 14.5) / 6)) ** .7 + 3.0 * max(0, 1 - math.hypot((x - 6.2) / 4, (y + 15.5) / 5)) ** .7; w.terrain('front', -14, 14, -21, -7, 80, 40, front, w.mat('ground', '#40504a', 1), True); fern(w, R, front, scatter(w, 60, -7, 7, -18, -10), lambda x, y: front(x, y) > 0, (.6, 1.1), w.mat('fernn', '#3d5f50', .95, vary=.2))
    w.light('SUN', (0, 0, 50), '#ffc4a4', 2.0, .06, aim=(70, 10, -20)); w.light('SUN', (0, 0, 50), '#b4a8ff', .6, .5, aim=(-20, 60, -40))
    w.sky = dict(sun=[.86, .30, .042, '#fff0e4']); w.mist = '#ffdce4'; w.mists = [(0, .53, .08, 7, .4), (1, .565, .06, 10, .4)]; w.fx = dict(petals=1.0); w.dark = ('far', 'hills', 'near'); w.moves = {}; w.depth = dict(far=.012, hills=.024, water=(.024, .125), garden=.056, near=.125); return w


def lanterns():
    """Lantern festival on the lake."""
    w = World('#54407c', 40, 380, .86, seed=34); R = w.rnd
    w.ambient([(-1, '#140f2c'), (-.02, '#7a5490'), (.05, '#c07890'), (.15, '#7a5a9c'), (.4, '#33306c'), (1, '#110f34')], .74)
    w.camera((0, -34, 7.8), (0, 40, 12.6), 47); bark = w.mat('bark', '#33262e', .9)
    w.layer = 'far'; mountains(w, w.mat('peak', '#5f5490', .95), peak_x=-24, seed=720, height=78)
    w.layer = 'hills'; hill = lambda x, y: -1 + 22 * max(0, min(1, (y - 140) / 85)) * (.34 + .5 * abs(x - 2) / 85 + .35 * (fbm(x + 50, y, .018) + .4)); w.terrain('hill', -170, 170, 134, 256, 80, 40, hill, w.mat('slope', '#3a3560', 1)); place_many(w, w.pine_meshes(2, w.mat('leaf_far', '#37345f', .95, vary=.2), bark, 5) + leafy_meshes(w, 2, w.mat('leaf_far2', '#4a3a6c', .95, vary=.2), bark, 7, .23, .22, .5), scatter(w, 760, -120, 120, 142, 246), hill, (6, 12), .4)
    for i in range(46): x = R.uniform(-60, 60); w.ball((x, 139, R.uniform(.6, 3.2)), .30, w.mat('town', '#ffc878', .5, emit='#ffb050', strength=9), detail=1)
    w.layer = 'water'; water(w, '#140f2e', y1=150, bump=.08); paper = w.mat('paper', '#ffd8a0', .8, emit='#ff9a3c', strength=2.4, sss=.2); base = w.mat('raft', '#5a3a30', .9)
    w.layer = 'island'
    def land(x, y): k = max(1 - math.hypot((x - 9.5) / 13.5, (y - 56) / 15), 1 - math.hypot((x + 21) / 11, (y - 66) / 14)); return -1.3 + 4.2 * max(-.2, k) ** .55 + .3 * fbm(x, y, .14) if k > 0 else -1.3
    w.terrain('land', -50, 50, 36, 86, 130, 80, land, w.mat('grass', '#4f5a5c', 1), True); pagoda(w, (8.4, 58, land(8.4, 58)), -.35, 1.12, 4, '#a83c40', '#2a2844', 150)
    for x, y, s in ((15.5, 58, 10), (17.6, 53, 11), (1.6, 63, 8), (14, 65, 12), (-19, 64, 11), (-16.4, 67, 9), (-22, 61, 12), (20, 60, 13)): w.place(R.choice(leafy_meshes(w, 3, w.mat('leaf', '#8a4a6c', .9, vary=.2), bark, 13, .155, .28)), (x, y, land(x, y) - .3), s, None)
    for x, y in ((1.4, 49.4), (5.0, 46.4), (12.6, 47), (16, 48.6)): stone_lantern(w, (x, y, land(x, y) - .05), 1.15, 90)
    for i in range(9): w.box((2.2 - .45 * i, 46.6 - i * .55, .75), (2.0, .55, .12), w.mat('plank', '#7a5a42', .8, vary=.2), (0, 0, -.68), .02)
    rocks(w, [(9.5 + 13 * math.cos(a), 56 + 14.4 * math.sin(a), .03) for a in [R.uniform(3, 6.4) for _ in range(44)]], (.3, .9), w.mat('stone', '#6f6a84', .9, vary=.2))
    w.layer = 'floating'; spots = [(-5.4, 34), (-2.4, 41), (-7.6, 47), (1.4, 31), (-1.2, 23), (4.8, 26), (-5.0, 19), (2.6, 13.5), (-2.6, 9), (6.4, 34), (-3.8, 54), (-9, 58), (5.2, 6.5), (-.4, 1.5), (-4.6, 2.5)]
    for i, (x, y) in enumerate(spots):
        a = R.random() * 3; w.box((x, y, .1), (1.15, 1.15, .14), base, (0, 0, a), .03); w.box((x, y, .72), (.82, .82, 1.05), paper, (0, 0, a), .06); w.light('POINT', (x, y - .75, .7), '#ff9a3c', 26, .25, warm=True); w.points.setdefault('halos', []).append((Vector((x, y, .75)), w.layer, .75))
    boat(w, (-1.6, 16.5, 0), .5); b = Vector((-1.6, 16.5, 0)); w.tube([b + Vector((1.5, .8, .4)), b + Vector((1.7, .9, 2.3)), b + Vector((1.2, .65, 2.5))], .04, bark); w.ball(b + Vector((1.2, .65, 2.15)), .28, paper, (1, 1, 1.2), 2); w.light('POINT', b + Vector((1.0, .1, 1.8)), '#ff9a3c', 70, .2, warm=True); w.points['halos'].append((b + Vector((1.2, .65, 2.15)), w.layer, .8))
    w.layer = 'near'; front = lambda x, y: -1.2 + 3.6 * max(0, 1 - math.hypot((x + 6) / 5.6, (y + 14) / 6.5)) ** .7 + 3.0 * max(0, 1 - math.hypot((x - 6.4) / 4.2, (y + 15) / 5.2)) ** .7; w.terrain('front', -14, 14, -21, -6, 80, 40, front, w.mat('ground', '#1c1a30', 1), True)
    place_many(w, [tuft_mesh(w.mat('reed', '#2c2c48', .95, vary=.25), 13, 1.7, .5, .024, i) for i in range(3)], scatter(w, 330, -8, 8, -18, -9), front, (.7, 1.4), .05, 'sway', ok=lambda x, y: front(x, y) > -.4)
    w.light('SUN', (0, 0, 50), '#c0a8ff', .9, .1, aim=(40, 40, -8)); w.light('SUN', (0, 0, 50), '#ff9ab0', .5, .4, aim=(-30, -40, -14))
    w.sky = dict(stars=.9); w.mist = '#d8a8d0'; w.mists = [(1, .575, .06, 8, .38)]; w.fx = dict(lanterns=1.0); w.dark = ('far', 'near'); w.moves = dict(near='sway', floating='float'); w.depth = dict(far=.012, hills=.024, water=(.024, .125), island=.046, floating=(.044, .125), near=.125); return w


def window():
    """Inside, dry and warm; rain on the glass."""
    w = World('#33465c', 30, 170, .8, seed=35); R = w.rnd
    w.ambient([(-1, '#141c28'), (-.02, '#50687e'), (.06, '#6a8094'), (.2, '#40566e'), (.5, '#233448'), (1, '#141f30')], .55)
    w.camera((0, -4.2, 1.62), (0, 4, 1.72), 47); bark = w.mat('bark', '#3a2a26', .9); w.icicles = False; w.mat('snow', '#54404a', .85)
    w.layer = 'outside'; road = lambda x, y: -3.2 + .035 * y + .3 * fbm(x, y, .06); w.terrain('road', -70, 70, 6, 160, 60, 60, road, w.mat('wet', '#2c3a48', .25)); 
    for i, (x, y, t) in enumerate(((-7, 26, .3), (6.6, 24, -.35), (-1.2, 42, .1), (14, 40, -.3), (-15, 40, .3), (6, 58, 0), (-8, 60, .1), (18, 62, -.2), (-20, 64, .2))): house(w, (x, y, road(x, y)), t, 1.15, ['#8a5a48', '#5f7088', '#a08058', '#7a5a70'][i % 4], seed=60 + i, lights=120)
    pf = w.pine_meshes(3, w.mat('leaf', '#2c4a48', .9, vary=.25), bark, 6)
    for x, y in scatter(w, 60, -34, 34, 34, 110): w.place(R.choice(pf), (x, y, road(x, y) - .3), R.uniform(6, 13), None)
    for x, y in ((-2.6, 15), (3.4, 17), (-3.6, 27), (3.0, 31), (-2.8, 40), (2.2, 48), (.8, 70)): z = road(x, y); w.tube([(x, y, z), (x, y, z + 4.2)], .07, w.mat('pole', '#22262e', .6)); w.ball((x, y, z + 4.4), .30, w.mat('lampglow', '#ffd9a0', .4, emit='#ffb050', strength=20), detail=2); w.light('POINT', (x, y - .7, z + 4), '#ff9d4a', 170, .3, warm=True)
    w.layer = 'room'; wood = w.mat('frame', '#7a5238', .55, vary=.06, coat=.25); wall = w.mat('wall', '#6a5048', .95); cloth = w.mat('curtain', '#a8584a', .95)
    W, B, T = 1.02, .72, 3.02 # opening: half width, bottom, top
    for x in (-1, 1): w.box((x * (W + 1.0), 0, 1.7), (2.0, .3, 5), wall); w.box((x * W, -.12, (B + T) / 2), (.14, .18, T - B + .14), wood, bevel=.02)
    w.box((0, 0, B - 1.6), (4.6, .3, 3.0), wall); w.box((0, 0, T + 1.1), (4.6, .3, 2.0), wall); w.box((0, -.12, T), (2 * W + .14, .18, .14), wood, bevel=.02); w.box((0, -.10, B), (2 * W + .14, .18, .12), wood, bevel=.02); w.box((.0, -.08, (B + T) / 2), (.07, .1, T - B), wood, bevel=.015); w.box((0, -.08, B + (T - B) * .66), (2 * W, .1, .06), wood, bevel=.015)
    for sd in (-1, 1): # curtains with folds, gathered at the side
        v, f = [], []; NX, NZ = 40, 26
        for j in range(NZ + 1):
            q = j / NZ; z = T + .28 - (T + .28 - .55) * q; wide = .46 - .20 * math.exp(-((q - .62) / .16) ** 2)
            for i in range(NX + 1): u = i / NX; v.append((sd * (W + .24 - wide * u), -.30 + .055 * math.sin(u * 27 + q * 1.5) * (.6 + .5 * q), z))
        for j in range(NZ):
            for i in range(NX): a = j * (NX + 1) + i; f.append((a, a + 1, a + NX + 2, a + NX + 1))
        w.mesh('curtain', v, f, cloth, True); w.tube([(sd * (W + .24), -.33, 1.05), (sd * (W + .1), -.42, 1.02), (sd * (W - .05), -.3, 1.06)], .025, w.mat('band', '#e0b060', .7))
    w.tube([(-1.6, -.3, T + .3), (1.6, -.3, T + .3)], .028, w.mat('rod', '#3a2a24', .5, metallic=.4))
    for i in range(15): # string of little lamps along the top
        x = -1.0 + i * .143; z = T - .10 - .16 * (1 - ((i % 7.0) - 3.5) ** 2 / 12.25); w.ball((x, -.26, z), .022, w.mat('bulb', '#ffd9a0', .3, emit='#ffb050', strength=14), (1, 1, 1.4), 1); w.points.setdefault('halos', []).append((Vector((x, -.26, z)), w.layer, .055)) if i % 2 == 0 else None
    w.light('POINT', (0, -.9, T - .3), '#ff9d4a', 9, .3, warm=True)
    w.layer = 'sill'; top = w.mat('sill', '#8a5f40', .45, vary=.05, coat=.3); w.box((0, -.62, B - .10), (3.2, 1.05, .10), top, bevel=.02); w.box((0, -1.1, B - .62), (3.2, .1, 1.0), w.mat('panel', '#5c4238', .8)); z = B - .05
    candle(w, (-.55, -.62, z), .30, .062); candle(w, (-.40, -.80, z), .19, .058); candle(w, (-.62, -.86, z), .12, .056)
    mug(w, (.10, -.90, z), .100); books(w, (.60, -.66, z)); cat(w, (.60, -.70, z + .275), .92); plant(w, (-.12, -.42, z), .15)
    w.light('AREA', (0, -3.6, 3.6), '#ffb888', 26, 2.4, aim=(0, -.3, 1.2)); w.light('SUN', (0, 0, 50), '#9fc0e8', .5, .5, aim=(6, 30, -20))
    w.sky = {}; w.mist = '#a8bccc'; w.fx = dict(glass=1.0); w.blur = dict(outside=11); w.moves = {}; w.depth = dict(outside=.020, room=.062, sill=.095); return w


def candle(w, pos, h, r):
    P = Vector(pos); wax = w.mat('wax', '#f6e4c8', .5, sss=.5, emit='#ff9a48', strength=.35); w.lathe([(0, 0), (r * 1.5, 0), (r * 1.7, .012), (r * 1.5, .016)], w.mat('plate', '#c49a5a', .35, metallic=.7), P, 24); w.lathe([(r, .01), (r, h), (r * .8, h + .004), (r * .55, h - .012), (0, h - .014)], wax, P, 24); w.tube([P + Vector((0, 0, h - .01)), P + Vector((0, 0, h + .03))], .004, w.mat('wick', '#2a2020', .9))
    w.ball(P + Vector((0, 0, h + .062)), .017, w.mat('flame', '#fff0c0', .4, emit='#ffc060', strength=26), (1, 1, 2.4), 2); w.light('POINT', P + Vector((0, -.05, h + .1)), '#ff9a48', 5.5, .03, warm=True); w.points.setdefault('halos', []).append((P + Vector((0, 0, h + .06)), w.layer, .13))


def mug(w, pos, r):
    P = Vector(pos); c = w.mat('mug', '#4f7f8a', .35, coat=.5); w.lathe([(0, 0), (r * .85, 0), (r, .02), (r, r * 2.1), (r * .9, r * 2.12), (r * .88, r * 1.8), (0, r * 1.8)], c, P, 32); w.lathe([(0, r * 1.85), (r * .89, r * 1.85)], w.mat('cocoa', '#5a3424', .3), P, 24)
    w.tube([P + Vector((r * .95, 0, r * 1.7)), P + Vector((r * 1.75, -.01, r * 1.6)), P + Vector((r * 1.7, -.01, r * .7)), P + Vector((r * .95, 0, r * .5))], r * .13, c)
    for i in range(4): w.box(P + Vector((r * .4 * math.cos(i * 1.7), r * .4 * math.sin(i * 1.7), r * 1.93)), (r * .4, r * .38, r * .28), w.mat('marsh', '#fbf2e8', .8, sss=.3), (.2 * i, .1, i), r * .08)
    w.points['steam'] = [(P + Vector((0, 0, r * 2.2)), w.layer, .115)]


def books(w, pos):
    P = Vector(pos); z = 0
    for i, (c, h, a) in enumerate((('#7a3c40', .085, .05), ('#3f5f78', .07, -.08), ('#b8863c', .075, .1))): w.box(P + Vector((0, 0, z + h / 2)), (.62 - .03 * i, .44, h), w.mat('book' + c, c, .7), (0, 0, a), .01); w.box(P + Vector((.01, -.012, z + h / 2)), (.60 - .03 * i, .435, h * .72), w.mat('pages', '#efe4d0', .9), (0, 0, a)); z += h + .003


def cat(w, pos, s):
    """Asleep, rolled up."""
    P = Vector(pos); fur = w.mat('catfur', '#d98a44', .95, sss=.15); pale = w.mat('catpale', '#f6e4cc', .95); dark = w.mat('catdark', '#a85c28', .95); at = lambda x, y, z: P + Vector((x, y, z)) * s; b = lambda c, r, sc, m=fur: w.ball(at(*c), r * s, m, sc, 3)
    b((.05, .03, .13), .21, (1.25, .88, .74)); b((.17, .02, .14), .16, (1, .95, .85)); b((-.17, -.09, .105), .108, (1.12, 1, .88)); b((-.205, -.185, .078), .042, (1.3, .8, .8), pale)
    for x in (-.245, -.12): o = w.lathe([(.042, 0), (0, .075)], fur, at(x, -.07, .175), 8, scale=s)
    w.tube([at(.28, .0, .06), at(.27, -.17, .045), at(.05, -.235, .04), at(-.10, -.215, .04)], .036 * s, fur, taper=.7); b((-.10, -.215, .04), .034, (1.4, 1, 1), pale); b((-.03, -.17, .035), .04, (1.6, .9, .8), pale)
    for i in range(5): o = b((.0 + .062 * i, .0, .245 - .012 * abs(i - 2)), .05, (.32, 2.0, .62), dark)
    for x in (-.235, -.165): w.tube([at(x - .016, -.197, .112), at(x, -.202, .105), at(x + .016, -.197, .112)], .0035 * s, w.mat('eye', '#4a2c1c', .8))
    b((-.205, -.222, .088), .009, (1.2, .8, .8), w.mat('nose', '#c86a60', .6))


def plant(w, pos, s):
    P = Vector(pos); w.lathe([(0, 0), (s * .55, 0), (s * .75, s * 1.0), (s * .82, s * 1.0), (s * .82, s * 1.15), (s * .68, s * 1.15), (0, s * 1.05)], w.mat('pot', '#c0704c', .85), P, 24); leaf = w.mat('plantleaf', '#4f8a5c', .6, vary=.2); r = random.Random(4)
    for i in range(20):
        a = i * 2.4; L = s * r.uniform(1.4, 2.7); up = r.uniform(.45, 1.25); d = Vector((math.cos(a), math.sin(a), 0)); sd = Vector((-d.y, d.x, 0)); v, f = [], []; o = P + Vector((0, 0, s * 1.05))
        for j in range(8): t = j / 7; c = o + d * L * .75 * t + Vector((0, 0, L * (up * t * 1.3 - .95 * t * t))); half = L * .15 * math.sin(math.pi * min(1, t * .9 + .1)); v += [c - sd * half, c + sd * half]
        for j in range(7): f.append((j * 2, j * 2 + 1, j * 2 + 3, j * 2 + 2))
        w.mesh('leaf', v, f, leaf, True)
