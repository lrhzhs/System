// MusicCore logo: a glossy music note whose flag is a leaf, standing on a
// small floating forest island. Everything loops every PERIOD seconds, so
// any frame t and t + PERIOD look the same.
import * as THREE from 'three';
import { RoomEnvironment } from '../node_modules/three/examples/jsm/environments/RoomEnvironment.js';
import { EffectComposer } from '../node_modules/three/examples/jsm/postprocessing/EffectComposer.js';
import { RenderPass } from '../node_modules/three/examples/jsm/postprocessing/RenderPass.js';
import { UnrealBloomPass } from '../node_modules/three/examples/jsm/postprocessing/UnrealBloomPass.js';
import { OutputPass } from '../node_modules/three/examples/jsm/postprocessing/OutputPass.js';

const q = new URLSearchParams(location.search);
const MODE = q.get('mode') || 'logo'; // logo (with wordmark) | icon | scene
const CAPTURE = q.has('capture');
const PERIOD = 6;
const TAU = Math.PI * 2;

if (MODE !== 'logo') document.body.classList.add('noword');

// Deterministic random numbers, so every render is the same.
let seed = 7;
const rnd = () => ((seed = (seed * 16807) % 2147483647) - 1) / 2147483646;
const between = (a, b) => a + (b - a) * rnd();

const stage = document.getElementById('stage');
const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true, alpha: false });
renderer.setPixelRatio(Number(q.get('dpr')) || Math.min(2, devicePixelRatio));
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.05;
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
stage.prepend(renderer.domElement);

const scene = new THREE.Scene();
const pmrem = new THREE.PMREMGenerator(renderer);
const envMap = pmrem.fromScene(new RoomEnvironment(), 0.04).texture; // only the note reflects it
scene.fog = new THREE.Fog('#072a1f', 15, 26);

// ---------- background: deep forest night, lighter where the moon is ----------
function gradientTexture() {
  const c = document.createElement('canvas');
  c.width = c.height = 512;
  const g = c.getContext('2d');
  const r = g.createRadialGradient(256, 190, 10, 256, 260, 400);
  r.addColorStop(0, '#2a6e52');
  r.addColorStop(0.35, '#145040');
  r.addColorStop(0.75, '#0a2c20');
  r.addColorStop(1, '#03100b');
  g.fillStyle = r;
  g.fillRect(0, 0, 512, 512);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}
scene.background = gradientTexture();

function glowTexture(inner, outer = 'rgba(0,0,0,0)') {
  const c = document.createElement('canvas');
  c.width = c.height = 128;
  const g = c.getContext('2d');
  const r = g.createRadialGradient(64, 64, 0, 64, 64, 64);
  r.addColorStop(0, inner);
  r.addColorStop(0.25, inner.replace(/[\d.]+\)$/, '0.55)'));
  r.addColorStop(1, outer);
  g.fillStyle = r;
  g.fillRect(0, 0, 128, 128);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

// ---------- lights ----------
scene.add(new THREE.HemisphereLight('#a8f0d4', '#5a3d26', 1.6));
const key = new THREE.DirectionalLight('#fff1d6', 3.2);
key.position.set(-4, 8, 6);
key.castShadow = true;
key.shadow.mapSize.set(2048, 2048);
key.shadow.camera.left = -4; key.shadow.camera.right = 4;
key.shadow.camera.top = 5; key.shadow.camera.bottom = -3;
key.shadow.bias = -0.0005;
key.shadow.radius = 4;
scene.add(key);
const rim = new THREE.DirectionalLight('#7fffd0', 2.6);
rim.position.set(3, 4, -6);
scene.add(rim);
const under = new THREE.DirectionalLight('#e0a46a', 1.6);
under.position.set(-1, -5, 5);
scene.add(under);
const noteLight = new THREE.PointLight('#6ff0b4', 6, 6, 2);
scene.add(noteLight);

// ---------- the floating island ----------
const world = new THREE.Group();
scene.add(world);

const island = new THREE.Group();
world.add(island);

function jitter(geo, amount, keepTop) {
  const p = geo.attributes.position;
  for (let i = 0; i < p.count; i++) {
    const y = p.getY(i);
    if (keepTop && y > keepTop) continue;
    p.setXYZ(i, p.getX(i) + between(-amount, amount), y + between(-amount, amount) * 0.6, p.getZ(i) + between(-amount, amount));
  }
  geo.computeVertexNormals();
  return geo;
}

const flat = (color, extra = {}) => new THREE.MeshStandardMaterial({ color, flatShading: true, roughness: 0.85, ...extra });

const grass = new THREE.Mesh(new THREE.CylinderGeometry(2.55, 2.45, 0.32, 30, 1), flat('#2f8c3f'));
grass.position.y = -0.16;
grass.receiveShadow = true;
island.add(grass);

const soilBand = new THREE.Mesh(jitter(new THREE.CylinderGeometry(2.46, 2.25, 0.45, 18, 1), 0.04, 0.2), flat('#7a4e2e'));
soilBand.position.y = -0.52;
island.add(soilBand);

const rock = new THREE.Mesh(jitter(new THREE.ConeGeometry(2.25, 1.8, 14, 4), 0.11, 0.85), flat('#5b3f2b'));
rock.rotation.x = Math.PI;
rock.position.y = -1.65;
island.add(rock);

// a few roots hanging below
for (let i = 0; i < 7; i++) {
  const a = between(0, TAU), r = between(0.5, 1.7);
  const len = between(0.4, 1.0);
  const root = new THREE.Mesh(new THREE.CylinderGeometry(0.035, 0.01, len, 5), flat('#3a2719'));
  root.position.set(Math.sin(a) * r * 0.7, -0.95 - (1.7 - r) * 0.5 - len / 2, Math.cos(a) * r * 0.7);
  root.rotation.z = between(-0.3, 0.3);
  island.add(root);
}

// ---------- trees ----------
const greens = ['#0f4a2b', '#13573a', '#0c4026', '#17603d', '#105032'];
const trees = [];
function pine(height) {
  const g = new THREE.Group();
  const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.05, 0.08, height * 0.3, 6), flat('#5b3a22'));
  trunk.position.y = height * 0.15;
  trunk.castShadow = true;
  g.add(trunk);
  const color = greens[Math.floor(rnd() * greens.length)];
  const mat = flat(color);
  const layers = 3;
  for (let i = 0; i < layers; i++) {
    const r = height * (0.34 - i * 0.075);
    const h = height * (0.42 - i * 0.05);
    const cone = new THREE.Mesh(new THREE.ConeGeometry(r, h, 7), mat);
    cone.position.y = height * 0.26 + i * height * 0.21 + h / 2;
    cone.rotation.y = between(0, TAU);
    cone.castShadow = true;
    cone.receiveShadow = true;
    g.add(cone);
  }
  return g;
}

function placeTree(angle, radius, height) {
  const t = pine(height);
  t.position.set(Math.sin(angle) * radius, 0, Math.cos(angle) * radius);
  t.userData.phase = between(0, TAU);
  t.userData.amp = between(0.02, 0.045);
  island.add(t);
  trees.push(t);
}
// back row: tall; the front opening stays free for the note
for (let i = 0; i < 13; i++) {
  const a = (i / 12) * (TAU * 0.62) + TAU * 0.19;
  const back = Math.cos(a - Math.PI) * 0.5 + 0.5; // 1 at the back
  placeTree(a + between(-0.08, 0.08), between(1.85, 2.15), 1.2 + back * 1.1 + between(-0.15, 0.15));
}
for (let i = 0; i < 8; i++) {
  const a = (i / 7) * (TAU * 0.5) + TAU * 0.25;
  const back = Math.cos(a - Math.PI) * 0.5 + 0.5;
  placeTree(a + between(-0.1, 0.1), between(1.15, 1.45), 0.9 + back * 0.8 + between(-0.1, 0.1));
}

// bushes and two mushrooms near the front edge
const bushMat = flat('#237a3a');
for (const [a, r, s] of [[0.75, 2.0, 0.32], [-0.8, 1.95, 0.28], [0.45, 2.2, 0.2], [-0.5, 2.25, 0.22], [1.2, 1.4, 0.25], [-1.25, 1.35, 0.24]]) {
  const b = new THREE.Mesh(new THREE.IcosahedronGeometry(s, 0), bushMat);
  b.position.set(Math.sin(a) * r, s * 0.6, Math.cos(a) * r);
  b.castShadow = true;
  island.add(b);
}
function mushroom(a, r, s) {
  const m = new THREE.Group();
  const stalk = new THREE.Mesh(new THREE.CylinderGeometry(0.05 * s, 0.07 * s, 0.22 * s, 8), flat('#f3ead8'));
  stalk.position.y = 0.11 * s;
  const cap = new THREE.Mesh(new THREE.SphereGeometry(0.16 * s, 12, 8, 0, TAU, 0, Math.PI / 2), flat('#e0413a', { roughness: 0.5 }));
  cap.position.y = 0.2 * s;
  m.add(stalk, cap);
  for (let i = 0; i < 4; i++) {
    const dot = new THREE.Mesh(new THREE.SphereGeometry(0.025 * s, 6, 4), flat('#fff6e6'));
    const da = i * 1.7, dr = 0.09 * s;
    dot.position.set(Math.sin(da) * dr, 0.2 * s + Math.sqrt(Math.max(0, (0.16 * s) ** 2 - dr * dr)) - 0.004, Math.cos(da) * dr);
    m.add(dot);
  }
  m.position.set(Math.sin(a) * r, 0, Math.cos(a) * r);
  m.traverse((o) => (o.castShadow = true));
  island.add(m);
}
mushroom(0.95, 1.75, 1.3);
mushroom(1.12, 1.95, 0.9);
mushroom(-1.05, 1.9, 1.0);

// round leafy trees between the pines, one in autumn gold
function leafy(angle, radius, height, color) {
  const g = new THREE.Group();
  const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.05, 0.08, height * 0.5, 6), flat('#6b4429'));
  trunk.position.y = height * 0.25;
  const crown = new THREE.Mesh(jitter(new THREE.IcosahedronGeometry(height * 0.32, 1), height * 0.03), flat(color));
  crown.position.y = height * 0.62;
  crown.scale.y = 1.12;
  g.add(trunk, crown);
  g.traverse((o) => { o.castShadow = true; o.receiveShadow = true; });
  g.position.set(Math.sin(angle) * radius, 0, Math.cos(angle) * radius);
  g.userData.phase = between(0, TAU);
  g.userData.amp = between(0.015, 0.03);
  island.add(g);
  trees.push(g);
}
leafy(1.55, 1.75, 1.25, '#2e8b47');
leafy(-1.6, 1.7, 1.15, '#d9a23a');
leafy(2.35, 1.0, 1.35, '#3a9a50');
leafy(-2.3, 1.05, 1.3, '#2a7f43');

// rocks on the rim
for (const [a, r, s] of [[0.28, 2.3, 0.16], [-0.25, 2.32, 0.12], [-1.05, 2.25, 0.2], [1.35, 2.2, 0.14]]) {
  const rk = new THREE.Mesh(new THREE.DodecahedronGeometry(s, 0), flat('#8b8f86'));
  rk.position.set(Math.sin(a) * r, s * 0.45, Math.cos(a) * r);
  rk.rotation.set(between(0, 3), between(0, 3), 0);
  rk.castShadow = true;
  island.add(rk);
}

// little flowers and grass tufts in the clearing
const petals = ['#fff4d6', '#ffd65c', '#ff9ec7', '#c9b6ff'];
const tuftMat = flat('#46a852');
for (let i = 0; i < 26; i++) {
  const a = between(-1.1, 1.1), r = between(0.9, 2.3);
  const x = Math.sin(a) * r, z = Math.cos(a) * r;
  if (i % 2) {
    const fl = new THREE.Group();
    const st = new THREE.Mesh(new THREE.CylinderGeometry(0.008, 0.008, 0.12, 4), tuftMat);
    st.position.y = 0.06;
    const bl = new THREE.Mesh(new THREE.IcosahedronGeometry(0.035, 0), flat(petals[i % petals.length], { emissive: petals[i % petals.length], emissiveIntensity: 0.25 }));
    bl.position.y = 0.13;
    fl.add(st, bl);
    fl.position.set(x, 0, z);
    island.add(fl);
  } else {
    const tf = new THREE.Mesh(new THREE.ConeGeometry(0.05, 0.16, 4), tuftMat);
    tf.position.set(x, 0.08, z);
    tf.rotation.z = between(-0.3, 0.3);
    island.add(tf);
  }
}

// ---------- the note ----------
const noteMat = new THREE.MeshPhysicalMaterial({
  color: '#10c472', emissive: '#065c34', emissiveIntensity: 0.7,
  roughness: 0.2, metalness: 0.1, clearcoat: 1, clearcoatRoughness: 0.06, envMap, envMapIntensity: 0.32,
});
const veinMat = new THREE.MeshPhysicalMaterial({ color: '#c9ffe6', emissive: '#6ff0b4', emissiveIntensity: 0.6, roughness: 0.3, clearcoat: 1, envMap });

const extrude = { depth: 0.34, bevelEnabled: true, bevelThickness: 0.09, bevelSize: 0.065, bevelSegments: 6, curveSegments: 64 };

const head = new THREE.Shape();
head.absellipse(0, 0, 0.66, 0.47, 0, TAU, false, 0.42);

const stem = new THREE.Shape();
stem.moveTo(0.46, 0.12);
stem.lineTo(0.66, 0.2);
stem.lineTo(0.66, 3.02);
stem.lineTo(0.46, 3.02);
stem.closePath();

// the flag is a leaf
const leaf = new THREE.Shape();
leaf.moveTo(0.5, 3.02);
leaf.bezierCurveTo(1.3, 3.15, 2.05, 2.55, 1.95, 1.45);
leaf.bezierCurveTo(1.6, 2.0, 1.15, 2.2, 0.6, 2.3);
leaf.closePath();

const note = new THREE.Group();
for (const shape of [head, stem, leaf]) {
  const geo = new THREE.ExtrudeGeometry(shape, extrude);
  geo.translate(0, 0, -extrude.depth / 2);
  const m = new THREE.Mesh(geo, noteMat);
  m.castShadow = true;
  note.add(m);
}
// leaf midrib and side veins, raised on both faces
const rib = new THREE.CatmullRomCurve3([
  new THREE.Vector3(0.62, 2.85, 0), new THREE.Vector3(1.2, 2.65, 0), new THREE.Vector3(1.62, 2.2, 0), new THREE.Vector3(1.9, 1.55, 0),
]);
for (const z of [extrude.depth / 2 + extrude.bevelThickness, -extrude.depth / 2 - extrude.bevelThickness]) {
  const mid = new THREE.Mesh(new THREE.TubeGeometry(rib, 40, 0.028, 8), veinMat);
  mid.position.z = z;
  note.add(mid);
  for (const [t, dir] of [[0.25, 1], [0.45, 1], [0.65, 1], [0.3, -1], [0.52, -1], [0.72, -1]]) {
    const p = rib.getPoint(t);
    const tan = rib.getTangent(t);
    const n = new THREE.Vector3(-tan.y, tan.x, 0).multiplyScalar(dir);
    const out = p.clone().add(tan.clone().multiplyScalar(0.18)).add(n.multiplyScalar(0.2 - t * 0.12));
    const v = new THREE.Mesh(new THREE.TubeGeometry(new THREE.LineCurve3(p, out), 4, 0.016, 6), veinMat);
    v.position.z = z;
    note.add(v);
  }
}
// center the note around its own vertical axis
note.children.forEach((c) => c.position.x -= 0.62);
const noteHolder = new THREE.Group();
noteHolder.add(note);
noteHolder.position.set(0, 0.95, 0.55);
noteHolder.scale.setScalar(0.95);
island.add(noteHolder);

// soft mint glow behind/below the note
const glow = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTexture('rgba(111,240,180,0.9)'), blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, opacity: 0.2, fog: false }));
glow.scale.set(3.4, 3.4, 1);
glow.position.set(0, 1.9, -0.6);
island.add(glow);
const groundGlow = new THREE.Mesh(
  new THREE.CircleGeometry(1.2, 32),
  new THREE.MeshBasicMaterial({ map: glowTexture('rgba(111,240,180,0.9)'), blending: THREE.AdditiveBlending, transparent: true, depthWrite: false, opacity: 0.7, fog: false }),
);
groundGlow.rotation.x = -Math.PI / 2;
groundGlow.position.set(0, 0.01, 0.55);
island.add(groundGlow);

// moon glow in the sky
const moon = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTexture('rgba(220,255,240,0.9)'), blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, opacity: 0.2, fog: false }));
moon.scale.set(9, 9, 1);
moon.position.set(-3.5, 6.5, -9);
scene.add(moon);

// ---------- fireflies ----------
const flyTex = glowTexture('rgba(255,222,120,1)');
const flies = [];
for (let i = 0; i < 34; i++) {
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: flyTex, blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, fog: false }));
  const size = between(0.12, 0.26);
  s.scale.set(size, size, 1);
  s.userData = {
    a: between(0, TAU), r: between(1.2, 3.2), y: between(0.4, 3.6),
    k: 1 + Math.floor(rnd() * 2), ph: between(0, TAU), tw: 1 + Math.floor(rnd() * 3), dy: between(0.1, 0.35),
  };
  scene.add(s);
  flies.push(s);
}

// ---------- falling leaves ----------
const leafGeo = new THREE.ShapeGeometry((() => {
  const s = new THREE.Shape();
  s.moveTo(0, -0.12);
  s.quadraticCurveTo(0.09, 0, 0, 0.12);
  s.quadraticCurveTo(-0.09, 0, 0, -0.12);
  return s;
})());
const fallers = [];
for (let i = 0; i < 7; i++) {
  const m = new THREE.Mesh(leafGeo, new THREE.MeshStandardMaterial({ color: i % 3 ? '#7ccf4f' : '#e0b84a', side: THREE.DoubleSide, roughness: 0.7, transparent: true }));
  m.userData = { x: between(-2.6, 2.6), z: between(-0.5, 1.8), ph: i / 7 + between(0, 0.08), spin: between(0, TAU) };
  scene.add(m);
  fallers.push(m);
}

// ---------- the beat: rings that spread over the grass from the note ----------
const ripples = [];
for (let i = 0; i < 3; i++) {
  const r = new THREE.Mesh(
    new THREE.RingGeometry(0.92, 1.0, 72),
    new THREE.MeshBasicMaterial({ color: '#8cffc9', transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, fog: false, side: THREE.DoubleSide }),
  );
  r.rotation.x = -Math.PI / 2;
  r.position.set(0, 0.02, 0.55);
  r.userData.ph = i / 3;
  island.add(r);
  ripples.push(r);
}

// ---------- small notes rising from the forest ----------
function miniNoteGeometry(beamed) {
  const shapes = [];
  const headAt = (x, y) => { const h = new THREE.Shape(); h.absellipse(x, y, 0.16, 0.115, 0, TAU, false, 0.42); return h; };
  const stemAt = (x, y, h) => { const s = new THREE.Shape(); s.moveTo(x, y); s.lineTo(x + 0.05, y); s.lineTo(x + 0.05, y + h); s.lineTo(x, y + h); s.closePath(); return s; };
  shapes.push(headAt(0, 0), stemAt(0.105, 0.02, 0.62));
  if (beamed) {
    shapes.push(headAt(0.48, 0.1), stemAt(0.585, 0.12, 0.52));
    const beam = new THREE.Shape();
    beam.moveTo(0.105, 0.64); beam.lineTo(0.635, 0.74); beam.lineTo(0.635, 0.64); beam.lineTo(0.105, 0.54); beam.closePath();
    shapes.push(beam);
  } else {
    const flag = new THREE.Shape();
    flag.moveTo(0.13, 0.64); flag.bezierCurveTo(0.38, 0.55, 0.44, 0.38, 0.36, 0.22); flag.bezierCurveTo(0.34, 0.36, 0.25, 0.44, 0.13, 0.46); flag.closePath();
    shapes.push(flag);
  }
  const g = new THREE.ExtrudeGeometry(shapes, { depth: 0.06, bevelEnabled: true, bevelThickness: 0.02, bevelSize: 0.015, bevelSegments: 2, curveSegments: 16 });
  g.center();
  return g;
}
const miniGeos = [miniNoteGeometry(false), miniNoteGeometry(true)];
const minis = [];
for (let i = 0; i < 6; i++) {
  const gold = i % 2 === 0;
  const m = new THREE.Mesh(miniGeos[i % 3 === 1 ? 1 : 0], new THREE.MeshStandardMaterial({
    color: gold ? '#ffd76a' : '#9dffd2', emissive: gold ? '#ffb92e' : '#3fe7a0', emissiveIntensity: 1.1, roughness: 0.35, metalness: 0.3, transparent: true,
  }));
  const side = i % 2 ? 1 : -1; // left and right of the big note, never in front of it
  m.userData = { a: side * between(1.0, 2.1), r: between(1.9, 2.6), ph: i / 6, s: between(0.5, 0.75), sway: between(0, TAU) };
  scene.add(m);
  minis.push(m);
}

// ---------- stars ----------
const starTex = glowTexture('rgba(235,255,245,1)');
const stars = [];
for (let i = 0; i < 70; i++) {
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: starTex, blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, fog: false }));
  const size = between(0.06, 0.16);
  s.scale.set(size, size, 1);
  const a = between(0, TAU);
  s.position.set(between(-9, 9), between(-1, 9), between(-12, -8));
  s.userData = { ph: a, k: 1 + Math.floor(rnd() * 3), base: between(0.25, 0.7) };
  scene.add(s);
  stars.push(s);
}

// ---------- camera ----------
const camera = new THREE.PerspectiveCamera(30, 1, 0.1, 60);
if (MODE === 'adaptive') {
  // Android adaptive icon: the launcher may crop up to a third, so keep the island in the middle
  camera.position.set(0, 2.4, 21.5);
  camera.lookAt(0, 0.98, 0);
} else if (MODE === 'icon') {
  camera.position.set(0, 2.4, 14.0);
  camera.lookAt(0, 0.98, 0);
} else if (MODE === 'logo') {
  camera.position.set(0, 2.6, 15.2);
  camera.lookAt(0, 0.55, 0);
} else {
  camera.position.set(0, 2.5, 14.2);
  camera.lookAt(0, 0.9, 0);
}

const composer = new EffectComposer(renderer);
composer.addPass(new RenderPass(scene, camera));
const bloom = new UnrealBloomPass(new THREE.Vector2(512, 512), 0.45, 0.5, 0.84);
composer.addPass(bloom);
composer.addPass(new OutputPass());

function resize() {
  const w = stage.clientWidth;
  renderer.setSize(w, w, false);
  composer.setPixelRatio(renderer.getPixelRatio());
  composer.setSize(w, w);
  camera.aspect = 1;
  camera.updateProjectionMatrix();
}
addEventListener('resize', resize);
resize();

// ---------- animation ----------
function renderAt(t) {
  const p = (t % PERIOD) / PERIOD; // 0..1, loops
  const w = TAU * p;

  world.rotation.y = 0.32 * Math.sin(w);
  world.position.y = 0.1 * Math.sin(w + 0.6);
  noteHolder.rotation.y = 0.42 * Math.sin(w + 0.35);
  noteHolder.position.y = 0.95 + 0.12 * Math.sin(2 * w);
  noteHolder.rotation.z = 0.035 * Math.sin(w + 1.2);
  const np = new THREE.Vector3();
  noteHolder.getWorldPosition(np);
  noteLight.position.set(np.x, np.y + 1.2, np.z + 1.2);
  noteLight.intensity = 3 + 1 * Math.sin(2 * w);
  glow.material.opacity = 0.18 + 0.06 * Math.sin(2 * w);

  for (const tr of trees) tr.rotation.z = tr.userData.amp * Math.sin(2 * w + tr.userData.phase);

  for (const f of flies) {
    const u = f.userData;
    const a = u.a + u.k * w * (u.k % 2 ? 1 : -1) * 0.5;
    f.position.set(Math.sin(a) * u.r + 0.25 * Math.sin(2 * w + u.ph), u.y + u.dy * Math.sin(u.k * w + u.ph), Math.cos(a) * u.r);
    f.material.opacity = 0.25 + 0.75 * Math.max(0, Math.sin(u.tw * w + u.ph)) ** 2;
  }

  for (const l of fallers) {
    const u = l.userData;
    const f = (p + u.ph) % 1; // 0 at top, 1 at the bottom
    l.position.set(u.x + 0.35 * Math.sin(TAU * f * 2 + u.spin), 4.6 - f * 5.2, u.z);
    l.rotation.set(TAU * f + u.spin, TAU * f * 2, 0.6 * Math.sin(TAU * f * 2));
    l.material.opacity = Math.min(1, f * 6, (1 - f) * 6);
  }

  // the beat: two pulses per loop, three rings spreading out
  const beat = Math.max(0, Math.cos(2 * w)) ** 6; // short swell on each beat
  noteMat.emissiveIntensity = 0.7 + 0.45 * beat;
  for (const r of ripples) {
    const f = (p * 2 + r.userData.ph) % 1;
    r.scale.setScalar(0.7 + f * 1.9);
    r.material.opacity = 0.55 * (1 - f) * Math.min(1, f * 8);
  }

  for (const m of minis) {
    const u = m.userData;
    const f = (p + u.ph) % 1; // 0 = starting in the trees, 1 = gone in the sky
    const a = u.a + 0.35 * Math.sin(TAU * f + u.sway);
    m.position.set(Math.sin(a) * u.r, 0.9 + f * 4.2, Math.cos(a) * u.r * 0.7 - 0.2);
    m.position.applyAxisAngle(new THREE.Vector3(0, 1, 0), world.rotation.y);
    m.scale.setScalar(u.s * (0.6 + 0.4 * Math.min(1, f * 4)));
    m.rotation.set(0, 0.6 * Math.sin(TAU * f + u.sway), 0.25 * Math.sin(TAU * f * 2 + u.sway));
    m.material.opacity = Math.min(1, f * 5, (1 - f) * 3);
  }

  for (const s of stars) s.material.opacity = s.userData.base * (0.55 + 0.45 * Math.sin(s.userData.k * w + s.userData.ph));

  composer.render();
}
window.renderAt = renderAt;
window.PERIOD = PERIOD;

if (CAPTURE) {
  renderAt(Number(q.get('t')) || 0);
  window.ready = true;
} else {
  const t0 = performance.now();
  renderer.setAnimationLoop(() => renderAt((performance.now() - t0) / 1000));
  window.ready = true;
}
