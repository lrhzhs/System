"""Building blocks for Cascade's 3D wallpapers (Blender as a Python module, `pip install bpy`)."""
import math, random
import bpy
from mathutils import Vector, noise, Euler


def srgb(hex_):
    c = [int(hex_[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    return tuple(x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c) + (1.0,)


class World:
    """One scene: every object belongs to a depth layer and, if it glows, to the warm lights."""

    def __init__(self, haze, haze_start, haze_end, haze_max=0.9, seed=1):
        bpy.ops.wm.read_factory_settings(use_empty=True)
        self.scene = bpy.context.scene
        self.haze = (srgb(haze), haze_start, haze_end, haze_max)
        self.rnd = random.Random(seed)
        noise.seed_set(seed)
        self.layers = {}      # name -> [objects]
        self.warm = []        # (socket or light, attribute, value): off in the base picture
        self.points = {}      # name -> world position, handed to the app (smoke, sparks, ...)
        self.kinds = {}       # object name -> 'sway' (moves in the wind) or 'water'
        self.mats = {}
        self.layer = None
        # What the app adds; see README.
        self.sky, self.mist, self.mists, self.fx, self.depth = {}, '#ffffff', [], {}, {}
        self.dark, self.soft, self.moves, self.blur, self.skyglow = (), (), {}, {}, None

    # ---- materials -----------------------------------------------------------------

    def mat(self, name, color, rough=0.8, vary=0.0, emit=None, strength=0.0, metallic=0.0, sss=0.0, warm=True, haze=True, custom=None, coat=0.0):
        if name in self.mats:
            return self.mats[name]
        m = bpy.data.materials.new(name)
        m.use_nodes = True
        n, l = m.node_tree.nodes, m.node_tree.links
        n.clear()
        out = n.new('ShaderNodeOutputMaterial')
        b = n.new('ShaderNodeBsdfPrincipled')
        b.inputs['Base Color'].default_value = srgb(color)
        b.inputs['Roughness'].default_value = rough
        b.inputs['Metallic'].default_value = metallic
        b.inputs['Subsurface Weight'].default_value = sss
        b.inputs['Coat Weight'].default_value = coat
        if sss:
            b.inputs['Subsurface Radius'].default_value = (0.5, 0.3, 0.2)
        if vary:
            info = n.new('ShaderNodeObjectInfo')
            hsv = n.new('ShaderNodeHueSaturation')
            hsv.inputs['Color'].default_value = srgb(color)
            for sock, amount in (('Value', vary), ('Hue', vary * 0.09)):
                r = n.new('ShaderNodeMapRange')
                mid = 1.0 if sock == 'Value' else 0.5
                r.inputs['To Min'].default_value = mid - amount
                r.inputs['To Max'].default_value = mid + amount
                l.new(info.outputs['Random'], r.inputs['Value'])
                l.new(r.outputs['Result'], hsv.inputs[sock])
            l.new(hsv.outputs['Color'], b.inputs['Base Color'])
        if emit:
            b.inputs['Emission Color'].default_value = srgb(emit)
            b.inputs['Emission Strength'].default_value = strength
            if warm:
                self.warm.append((b.inputs['Emission Strength'], 'default_value', strength))
        if custom:
            custom(n, l, b)
        shader = b.outputs['BSDF']
        if haze:
            color_, start, end, top = self.haze
            cam = n.new('ShaderNodeCameraData')
            r = n.new('ShaderNodeMapRange')
            r.interpolation_type = 'SMOOTHSTEP'
            r.inputs['From Min'].default_value, r.inputs['From Max'].default_value = start, end
            r.inputs['To Max'].default_value = top
            path = n.new('ShaderNodeLightPath')
            mul = n.new('ShaderNodeMath'); mul.operation = 'MULTIPLY'
            e = n.new('ShaderNodeEmission'); e.inputs['Color'].default_value = color_
            mix = n.new('ShaderNodeMixShader')
            l.new(cam.outputs['View Distance'], r.inputs['Value'])
            l.new(r.outputs['Result'], mul.inputs[0])
            l.new(path.outputs['Is Camera Ray'], mul.inputs[1])
            l.new(mul.outputs[0], mix.inputs[0])
            l.new(shader, mix.inputs[1]); l.new(e.outputs[0], mix.inputs[2])
            shader = mix.outputs[0]
        l.new(shader, out.inputs['Surface'])
        self.mats[name] = m
        return m

    # ---- objects -------------------------------------------------------------------

    def add(self, obj, mat=None, kind=None):
        if obj.name not in self.scene.collection.objects:
            self.scene.collection.objects.link(obj)
        if mat is not None:
            obj.data.materials.clear()
            obj.data.materials.append(mat)
        self.layers.setdefault(self.layer, []).append(obj)
        if kind:
            self.kinds[obj.name] = kind
        return obj

    def mesh(self, name, verts, faces, mat, smooth=False, kind=None):
        me = bpy.data.meshes.new(name)
        me.from_pydata([tuple(v) for v in verts], [], faces)
        me.update()
        if smooth:
            me.polygons.foreach_set('use_smooth', [True] * len(me.polygons))
        return self.add(bpy.data.objects.new(name, me), mat, kind)

    def box(self, center, size, mat, rot=(0, 0, 0), bevel=0.0, name='box'):
        x, y, z = (s / 2 for s in size)
        v = [(sx * x, sy * y, sz * z) for sx in (-1, 1) for sy in (-1, 1) for sz in (-1, 1)]
        f = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]
        o = self.mesh(name, v, f, mat)
        o.location, o.rotation_euler = center, rot
        if bevel:
            b = o.modifiers.new('b', 'BEVEL'); b.width = bevel; b.segments = 2
        return o

    def ball(self, center, radius, mat, scale=(1, 1, 1), detail=2, rough=0.0, smooth=True, seed=0, name='ball', kind=None):
        import bmesh
        bm = bmesh.new()
        bmesh.ops.create_icosphere(bm, subdivisions=detail, radius=1.0)
        if rough:
            off = Vector((seed * 7.3, seed * 3.1, seed * 5.7))
            for v in bm.verts:
                v.co *= 1 + rough * noise.noise(v.co * 1.6 + off)
        me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
        me.polygons.foreach_set('use_smooth', [smooth] * len(me.polygons))
        o = self.add(bpy.data.objects.new(name, me), mat, kind)
        o.location = center
        o.scale = [radius * s for s in scale]
        return o

    def lathe(self, profile, mat, center=(0, 0, 0), seg=24, name='lathe', smooth=True, kind=None, scale=1.0):
        """[(radius, z), ...] turned around the upright axis."""
        v, f = [], []
        for r, z in profile:
            v += [(r * math.cos(2 * math.pi * i / seg) * scale, r * math.sin(2 * math.pi * i / seg) * scale, z * scale) for i in range(seg)]
        for j in range(len(profile) - 1):
            for i in range(seg):
                a, b = j * seg + i, j * seg + (i + 1) % seg
                f.append((a, b, b + seg, a + seg))
        o = self.mesh(name, v, f, mat, smooth, kind)
        o.location = center
        return o

    def tube(self, points, radius, mat, name='tube', kind=None, taper=1.0):
        c = bpy.data.curves.new(name, 'CURVE'); c.dimensions = '3D'; c.bevel_depth = radius; c.bevel_resolution = 3; c.use_fill_caps = True
        s = c.splines.new('NURBS' if len(points) > 2 else 'POLY'); s.points.add(len(points) - 1)
        for i, p in enumerate(points):
            s.points[i].co = (*p, 1); s.points[i].radius = 1 + (taper - 1) * i / max(1, len(points) - 1)
        if len(points) > 2: s.use_endpoint_u = True; s.order_u = 3
        o = bpy.data.objects.new(name, c)
        return self.add(o, mat, kind)

    def terrain(self, name, x0, x1, y0, y1, nx, ny, height, mat, smooth=False, kind=None):
        v, f = [], []
        for j in range(ny + 1):
            for i in range(nx + 1):
                x, y = x0 + (x1 - x0) * i / nx, y0 + (y1 - y0) * j / ny
                v.append((x, y, height(x, y)))
        # Each layer is a picture of its own: what lies under the ground in front would show.
        low = min(q[2] for q in v) + .4 if name in ('front', 'dune') else -1e9
        for j in range(ny):
            for i in range(nx):
                a = j * (nx + 1) + i
                if max(v[k][2] for k in (a, a + 1, a + nx + 1, a + nx + 2)) > low: f.append((a, a + 1, a + nx + 2, a + nx + 1))
        return self.mesh(name, v, f, mat, smooth, kind)

    # ---- plants --------------------------------------------------------------------

    def pine_meshes(self, count, leaf, trunk, tiers=6, snow=None):
        """A few different pines to place many times. Height 1, foot at 0."""
        out = []
        for k in range(count):
            r = random.Random(100 + k)
            v, f, mi = [], [], []
            seg = 11
            n = tiers + r.randint(-1, 1)
            for t in range(n):
                q = t / n
                z0, z1 = 0.13 + 0.80 * q, 0.13 + 0.80 * q + 0.34 * (1 - 0.45 * q)
                rad = 0.23 * (1 - q) ** 0.85 + 0.03
                turn = r.random() * 6.28
                base = len(v)
                for i in range(seg * 2):
                    a = turn + math.pi * i / seg
                    tip = i % 2 == 0
                    rr = rad * ((1.0 + r.uniform(-.12, .14)) if tip else 0.62)
                    v.append((rr * math.cos(a), rr * math.sin(a), z0 - (0.045 if tip else 0.0) + r.uniform(-.008, .008)))
                v.append((0, 0, min(z1, 1.0)))
                top = len(v) - 1
                for i in range(seg * 2):
                    f.append((base + i, base + (i + 1) % (seg * 2), top)); mi.append(0)
                v.append((0, 0, z0 + 0.05)); under = len(v) - 1
                for i in range(seg * 2):
                    f.append((base + (i + 1) % (seg * 2), base + i, under)); mi.append(0)
            b = len(v)
            for z, rr in ((-0.05, 0.026), (0.3, 0.016)):
                v += [(rr * math.cos(i * 1.047), rr * math.sin(i * 1.047), z) for i in range(6)]
            for i in range(6):
                f.append((b + i, b + (i + 1) % 6, b + 6 + (i + 1) % 6, b + 6 + i)); mi.append(1)
            me = bpy.data.meshes.new(f'pine{k}')
            me.from_pydata(v, [], f); me.materials.append(leaf); me.materials.append(trunk)
            me.polygons.foreach_set('material_index', mi); me.update()
            out.append(me)
        return out

    def place(self, mesh, pos, size, kind='sway', turn=None, lean=0.03, name='pine'):
        o = bpy.data.objects.new(name, mesh)
        self.scene.collection.objects.link(o)
        o.location = pos
        o.scale = (size * self.rnd.uniform(.9, 1.15),) * 2 + (size,)
        o.rotation_euler = (self.rnd.uniform(-lean, lean), self.rnd.uniform(-lean, lean), self.rnd.random() * 6.28 if turn is None else turn)
        self.layers.setdefault(self.layer, []).append(o)
        if kind: self.kinds[o.name] = kind
        return o

    # ---- light and camera ----------------------------------------------------------

    def light(self, kind, pos, color, power, size=0.5, warm=False, aim=None, spread=None):
        d = bpy.data.lights.new('light', kind); d.color = srgb(color)[:3]; d.energy = power
        if kind == 'SUN': d.angle = size
        elif kind == 'AREA': d.size = size
        else: d.shadow_soft_size = size
        o = bpy.data.objects.new('light', d); self.scene.collection.objects.link(o); o.location = pos
        if aim is not None: o.rotation_euler = (Vector(aim) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
        if warm: self.warm.append((d, 'energy', power))
        o.visible_camera = False
        return o

    def ambient(self, stops, strength=1.0):
        """Sky: [(elevation -1..1, colour)], also what water and ice mirror."""
        w = bpy.data.worlds.new('w'); self.scene.world = w; w.use_nodes = True
        n, l = w.node_tree.nodes, w.node_tree.links
        geo = n.new('ShaderNodeTexCoord'); sep = n.new('ShaderNodeSeparateXYZ'); r = n.new('ShaderNodeMapRange')
        r.inputs['From Min'].default_value = -1
        ramp = n.new('ShaderNodeValToRGB'); ramp.color_ramp.interpolation = 'EASE'
        el = ramp.color_ramp.elements
        while len(el) > 1: el.remove(el[-1])
        for i, (z, c) in enumerate(stops):
            e = el[0] if i == 0 else el.new((z + 1) / 2)
            e.position = (z + 1) / 2; e.color = srgb(c)
        bg = n['Background'] if 'Background' in n else n.new('ShaderNodeBackground')
        l.new(geo.outputs['Generated'], sep.inputs[0]); l.new(sep.outputs['Z'], r.inputs['Value']); l.new(r.outputs['Result'], ramp.inputs[0]); l.new(ramp.outputs[0], bg.inputs[0])
        bg.inputs[1].default_value = strength

    def in_frame(self, u, v, distance):
        """World position that appears at (u, v) of the picture, 0..1 from the top left."""
        t = math.tan(self.cam.data.angle / 2)
        d = Vector(((u - .5) * 2 * t * 960 / 2080, (.5 - v) * 2 * t, -1)).normalized()
        return self.cam.location + self.cam.rotation_euler.to_matrix() @ d * distance

    def mirrored(self, u, v, color, strength, size=.035, distance=1500):
        """Sun or moon as water sees it; the app draws the one in the sky."""
        m = bpy.data.materials.new('mirrored'); m.use_nodes = True; n = m.node_tree.nodes; n.clear()
        e = n.new('ShaderNodeEmission'); e.inputs[0].default_value = srgb(color); e.inputs[1].default_value = strength
        m.node_tree.links.new(e.outputs[0], n.new('ShaderNodeOutputMaterial').inputs[0])
        import bmesh
        bm = bmesh.new(); bmesh.ops.create_icosphere(bm, subdivisions=3, radius=distance * size); me = bpy.data.meshes.new('m'); bm.to_mesh(me); bm.free(); me.materials.append(m)
        o = bpy.data.objects.new('mirrored', me); self.scene.collection.objects.link(o); o.location = self.in_frame(u, v, distance)
        o.visible_camera = o.visible_diffuse = o.visible_shadow = False

    def camera(self, pos, aim, fov):
        c = bpy.data.cameras.new('cam'); c.sensor_fit = 'VERTICAL'; c.angle = math.radians(fov); c.clip_end = 5000
        o = bpy.data.objects.new('cam', c); self.scene.collection.objects.link(o)
        o.location = pos; o.rotation_euler = (Vector(aim) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
        self.scene.camera = o
        self.cam = o


def fbm(x, y, f, octaves=4):
    return noise.fractal(Vector((x * f, y * f, 0.37)), 1.0, 2.0, octaves)


def ridged(x, y, f, octaves=5):
    return noise.ridged_multi_fractal(Vector((x * f, y * f, 1.7)), 1.0, 2.1, octaves, 1.0, 2.0)
