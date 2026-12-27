"""python sprites.py <out folder>: small things the app lets fly, fall and swim."""
import os, sys
import bpy
from parts import *
from render import setup


def fish(w, body, stripe, long=1.0):
    m = w.mat('b' + body, body, .45, coat=.3); s = w.mat('s' + stripe, stripe, .5); o = w.ball((0, 0, 0), 1, m, (1.05 * long, .42, .62), 4); o.data.materials.append(s)
    for p in o.data.polygons: p.material_index = 1 if (.12 < p.center.x < .34 or -.52 < p.center.x < -.34) else 0
    for v, k in (([(-.85, 0, 0), (-1.65, 0, .62), (-1.4, 0, 0), (-1.65, 0, -.62)], s), ([(.35, 0, .5), (-.1, 0, 1.0), (-.6, 0, .8), (-.55, 0, .35)], s), ([(.0, 0, -.5), (-.35, 0, -.95), (-.55, 0, -.4)], s), ([(.25, -.42, -.05), (-.25, -.62, -.38), (-.25, -.5, .1)], s)):
        q = w.mesh('fin', [(x * long, y, z) for x, y, z in v], [tuple(range(len(v)))], k); q.modifiers.new('s', 'SOLIDIFY').thickness = .05
    w.ball((.66 * long, -.27, .14), .13, w.mat('white', '#ffffff', .3), detail=3); w.ball((.70 * long, -.38, .14), .07, w.mat('pupil', '#101820', .2), detail=3)


def flat(w, outline, color, bend=.25, vein=None):
    n = len(outline); v = [(0, 0, 0)] + [(x, -bend * (x * x + .4 * z * z), z) for x, z in outline]; w.mesh('leaf', v, [(0, i + 1, (i + 1) % n + 1) for i in range(n)], w.mat('leaf' + color, color, .7, sss=.2), True)
    if vein: w.tube([(0, -.02, -.95), (0, -.03, .8)], .02, w.mat('vein' + vein, vein, .8))


def maple(w, c): flat(w, [(math.sin(a) * r, math.cos(a) * r) for i in range(20) for a, r in [(i * math.pi / 10, (1.0, .52, .78, .42)[i % 4] * (1 if i not in (9, 10, 11) else .55))]], c, .2, '#8a4a24')
def oval(w, c): flat(w, [(math.sin(i * math.pi / 12) * .42 * (1 - .25 * math.cos(i * math.pi / 12)), math.cos(i * math.pi / 12)) for i in range(24)], c, .35, '#8a5a24')
def petal(w, c): flat(w, [(math.sin(i * math.pi / 12) * .62 * (1 - .15 * math.cos(i * math.pi / 12)), math.cos(i * math.pi / 12) * (.9 if i else .62)) for i in range(24)], c, .4)


def lantern(w):
    p = w.mat('paper', '#ffcf90', .8, emit='#ff9a3c', strength=1.5, sss=.2); w.lathe([(.50, -.9), (.62, -.3), (.72, .35), (.62, .8), (.3, 1.0), (0, 1.03)], p, seg=32); w.lathe([(.52, -.9), (.48, -.98), (.5, -.9)], w.mat('rim', '#8a4a2c', .8), seg=32); w.ball((0, 0, -.72), .2, w.mat('flame', '#fff0c0', .4, emit='#ffd070', strength=9), detail=3)
    for i in range(6): a = i * math.pi / 3; w.tube([(r * 1.01 * math.cos(a), r * 1.01 * math.sin(a), z) for r, z in ((.50, -.9), (.62, -.3), (.72, .35), (.62, .8), (.3, 1.0))], .012, w.mat('rib', '#c8703c', .8))


THINGS = dict(fish1=(lambda w: fish(w, '#ff9a3c', '#fff4e4'), 200, 120), fish2=(lambda w: fish(w, '#4a8ae8', '#ffd84a'), 200, 120), fish3=(lambda w: fish(w, '#f06a8c', '#ffe0ea', 1.12), 210, 120),
              leaf1=(lambda w: maple(w, '#d8602c'), 96, 96), leaf2=(lambda w: oval(w, '#e8a83c'), 96, 96), leaf3=(lambda w: maple(w, '#b8402c'), 96, 96), petal1=(lambda w: petal(w, '#ffc4d6'), 72, 72), petal2=(lambda w: petal(w, '#f8a4c0'), 72, 72), lantern=(lantern, 150, 200))

if __name__ == '__main__':
    out = sys.argv[1]; os.makedirs(out, exist_ok=True); from PIL import Image
    for name, (make, x, y) in THINGS.items():
        w = World('#000000', 1e4, 2e4); make(w); w.ambient([(-1, '#8088a0'), (0, '#c8ccd8'), (1, '#ffffff')], .8); w.camera((0, -30, 0), (0, 0, 0), 5); setup(w, x * 2, y * 2, 48); s = w.scene
        c = w.cam.data; c.type = 'ORTHO'; c.ortho_scale = 2.25 * (1.0 if y >= x else 1.0); s.render.film_transparent = True; w.light('SUN', (0, 0, 9), '#fff4e0', 2.4, .2, aim=(3, 7, 2)); s.render.filepath = f'{out}/_t.png'; bpy.ops.render.render(write_still=True)
        Image.open(f'{out}/_t.png').convert('RGBA').resize((x, y), Image.LANCZOS).save(f'{out}/{name}.webp', quality=94, method=6); os.remove(f'{out}/_t.png')
