'use strict';
/* ============================================================
   core.js — data, storage, models (no DOM rendering here)
   ============================================================ */
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const round = (v, d = 0) => { const p = 10 ** d; return Math.round(v * p) / p; };
const H = 3600e3, DAY = 24 * H;
const pad2 = n => String(n).padStart(2, '0');
const dkey = (t = Date.now()) => { const d = new Date(t); return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()); };
const todayKey = () => dkey();
const dparse = k => { const [y, m, d] = k.split('-').map(Number); return new Date(y, m - 1, d).getTime(); };
const addDays = (k, n) => { const d = new Date(dparse(k)); d.setDate(d.getDate() + n); return dkey(d); };
const weekStart = (t = Date.now()) => { const d = new Date(t); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - ((d.getDay() + 6) % 7)); return d.getTime(); };
const DOW = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
const fmtDate = (t, o = {day: 'numeric', month: 'short'}) => new Date(t).toLocaleDateString([], o);
function fmtH(h) {
  if (h <= 0) return 'now';
  if (h < 1) return Math.ceil(h * 60) + ' min';
  if (h < 36) return Math.round(h) + ' h';
  return (h / 24).toFixed(1) + ' days';
}
const fmtNum = n => Math.round(n).toLocaleString();
const ago = t => { const h = (Date.now() - t) / H; return h < 1 / 60 ? 'just now' : fmtH(h) + ' ago'; };
const LEVEL = {b: 'beginner', i: 'intermediate', e: 'expert'};

/* ---------------- exercise library ---------------- */
const IMG = 'img/';
const IMG_REMOTE = 'https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/';
let EX = [], EXM = {};
const POPULAR = new Map(('Barbell_Bench_Press_-_Medium_Grip Incline_Dumbbell_Press Dumbbell_Bench_Press Pushups Dips_-_Chest_Version Dumbbell_Flyes Cable_Crossover Butterfly Barbell_Incline_Bench_Press_-_Medium_Grip Pullups Chin-Up Wide-Grip_Lat_Pulldown Close-Grip_Front_Lat_Pulldown Bent_Over_Barbell_Row One-Arm_Dumbbell_Row Seated_Cable_Rows T-Bar_Row_with_Handle Barbell_Deadlift Romanian_Deadlift Hyperextensions_Back_Extensions Good_Morning Barbell_Squat Front_Barbell_Squat Leg_Press Leg_Extensions Dumbbell_Lunges Barbell_Walking_Lunge Goblet_Squat Bodyweight_Squat Lying_Leg_Curls Seated_Leg_Curl Barbell_Hip_Thrust Barbell_Glute_Bridge Butt_Lift_Bridge Glute_Kickback Standing_Calf_Raises Seated_Calf_Raise Dumbbell_Shoulder_Press Barbell_Shoulder_Press Standing_Military_Press Arnold_Dumbbell_Press Side_Lateral_Raise Front_Dumbbell_Raise Face_Pull Reverse_Flyes Upright_Barbell_Row Barbell_Shrug Dumbbell_Shrug Barbell_Curl Dumbbell_Bicep_Curl Hammer_Curls Preacher_Curl Concentration_Curls Triceps_Pushdown Triceps_Pushdown_-_Rope_Attachment Close-Grip_Barbell_Bench_Press EZ-Bar_Skullcrusher Dips_-_Triceps_Version Standing_Dumbbell_Triceps_Extension Bench_Dips Plank Crunches Hanging_Leg_Raise Russian_Twist Cable_Crunch Ab_Roller Mountain_Climbers Side_Bridge Palms-Up_Barbell_Wrist_Curl_Over_A_Bench Palms-Down_Wrist_Curl_Over_A_Bench Farmers_Walk Thigh_Adductor Cable_Hip_Adduction Thigh_Abductor Band_Hip_Adductions Lying_Face_Down_Plate_Neck_Resistance Isometric_Neck_Exercise_-_Front_And_Back Isometric_Neck_Exercise_-_Sides Running_Treadmill Bicycling_Stationary Rowing_Stationary Jogging_Treadmill Elliptical_Trainer Rope_Jumping Stairmaster Walking_Treadmill Bicycling Trail_Running_Walking').split(' ').map((id, i) => [id, i]));
const popRank = e => POPULAR.has(e.id) ? -100 + POPULAR.get(e.id) / 100 : 0;
const allEx = () => EX.concat(S.custom);
const ex = id => EXM[id] || S.custom.find(c => c.id === id);
function img(e, n = 0) {
  if (!e) return '';
  if (e.custom) return e.img || '';
  return e.im ? IMG + e.id + '/' + n + '.jpg' : '';
}
/* how a set of this exercise is measured */
function kindOf(e) {
  if (!e) return 'reps';
  if (e.c === 'cardio') return 'cardio';                       // minutes + km
  if (e.c === 'stretching' || (e.f === 'st' && (e.e === 'body only' || !e.e))) return 'time';   // seconds
  return 'reps';
}
const KIND_COLS = {reps: ['REPS', 'W'], time: ['SEC', 'W'], cardio: ['MIN', 'KM']};

/* ---------------- state ---------------- */
const KEY = 'system_training_v1';
const EQUIPMENT = ['body only', 'dumbbell', 'barbell', 'kettlebells', 'cable', 'machine', 'bands', 'e-z curl bar', 'medicine ball', 'exercise ball', 'foam roll', 'other'];
function blank() {
  return {
    v: 2, workouts: [], sessions: [], custom: [], active: null, seeded: false,
    settings: {unit: 'kg', rec: 1, rest: 90, sound: true, vibrate: true, awake: true,
      remind: {on: false, time: '18:00', days: [1, 3, 5]}, bar: 20},
    profile: {name: '', sex: '', born: '', height: '', goal: 'muscle', exp: 'i', days: 4,
      equipment: EQUIPMENT.slice(), onboarded: false},
    goals: {kcal: 0, prot: 0, water: 0},           // 0 = calculated automatically
    schedule: {},                                  // weekday (0=Sun) -> workout id
    body: [],                                      // {d, w, fat, waist, chest, arm, thigh, hips}
    food: {},                                      // date -> {water ml, items:[{id,n,kcal,p,t}]}
    foods: [{id: 'f1', n: 'Protein shake', kcal: 120, p: 25}, {id: 'f2', n: 'Chicken breast 200 g', kcal: 330, p: 62},
            {id: 'f3', n: 'Greek yogurt 250 g', kcal: 230, p: 25}, {id: 'f4', n: '3 eggs', kcal: 220, p: 19}],
    checkins: {},                                  // date -> {sleep, energy, sore}
    quests: {},                                    // date -> [custom quest ids done]
    myQuests: [{id: 'q_walk', n: 'Walk 8,000 steps', xp: 15}],
    favs: [], photos: [], seenAch: [], lastLevel: 1,
    ff: {on: false, url: '', user: '', pass: '', words: '', since: 0, imported: {}, last: 0, err: ''},   // FocusForest link
  };
}
function migrate(s) {
  const b = blank();
  if (!s || !s.workouts) return b;
  const out = Object.assign(b, s);
  out.settings = Object.assign(b.settings, s.settings || {});
  out.settings.remind = Object.assign(blank().settings.remind, (s.settings || {}).remind || {});
  out.profile = Object.assign(b.profile, s.profile || {});
  out.goals = Object.assign(b.goals, s.goals || {});
  out.ff = Object.assign(b.ff, s.ff || {});
  if (!s.v) {            // v1 → v2: existing users keep everything; mark sets as working sets
    out.sessions.forEach(x => x.sets.forEach(st => { if (st.warm === undefined) st.warm = false; }));
    out.seenAch = null;  // award silently on first run instead of a burst of toasts
  }
  out.v = 2;
  return out;
}
function load() {
  try { return migrate(JSON.parse(localStorage.getItem(KEY))); } catch (e) { return blank(); }
}
let S = load();
let REV = 0;
function save() {
  REV++;
  try { localStorage.setItem(KEY, JSON.stringify(S)); }
  catch (e) { console.error(e); if (typeof toast === 'function') toast('STORAGE FULL — EXPORT A BACKUP'); }
}
/* memoise expensive derived data per state revision */
function memo(fn) { let r = -1, v; return () => { if (r !== REV) { v = fn(); r = REV; } return v; }; }

/* ---------------- sets & sessions ---------------- */
function allSets(withActive = true) {
  const out = [];
  S.sessions.forEach(s => s.sets.forEach(x => { if (x.done) out.push(x); }));
  if (withActive && S.active) S.active.sets.forEach(x => { if (x.done) out.push(x); });
  return out.sort((a, b) => a.t - b.t);
}
const sessionsOn = k => S.sessions.filter(s => dkey(s.start) === k);
function setVolume(x) { const e = ex(x.ex); return kindOf(e) === 'reps' && !x.warm ? (+x.reps || 0) * (+x.w || 0) : 0; }
const sessVolume = s => s.sets.reduce((a, x) => a + setVolume(x), 0);
function e1rm(x) {
  const r = +x.reps || 0, w = +x.w || 0;
  if (!r || !w || x.warm) return 0;
  return r === 1 ? w : w * (1 + Math.min(r, 12) / 30);
}

/* ---------------- recovery model ----------------
   Every finished set adds fatigue: primary muscles get the full load, secondary half.
   load = 13 % × effort(RPE) × reps factor × weight factor × type factor.
   Fatigue drops linearly; a muscle clears 100 % in REC_HOURS ÷ recovery speed. */
const REC_HOURS = {quadriceps: 72, hamstrings: 72, glutes: 60, lower_back: 72, lats: 60, middle_back: 54, chest: 60,
  traps: 48, shoulders: 48, adductors: 48, abductors: 48, triceps: 40, biceps: 36, forearms: 30, calves: 30, abdominals: 30, neck: 30};
const rate = m => 100 / (REC_HOURS[m] || 48) * (S.settings.rec || 1);
function setLoad(x, e, best) {
  const effort = (clamp(+x.rpe || 8, 5, 10) - 4) / 4;
  const k = kindOf(e);
  let reps;
  if (k === 'cardio') reps = clamp(Math.sqrt((+x.reps || 20) / 20), .4, 1.6) * .6;
  else if (k === 'time') reps = clamp(Math.sqrt((+x.reps || 30) / 30 * 8 / 10), .4, 1.6);
  else reps = clamp(Math.sqrt((+x.reps || 8) / 10), .4, 1.6);
  let wf = 1;
  if (k === 'reps' && +x.w > 0 && best > 0) wf = .8 + .25 * Math.min(1.2, x.w / best);
  const cat = e.c === 'stretching' ? .2 : 1;
  return 13 * effort * reps * wf * cat * (x.warm ? .3 : 1);
}
function fatigueAt(now = Date.now()) {
  const F = {}, T = {}, best = {};
  allSets().forEach(x => {
    const e = ex(x.ex); if (!e) return;
    const L = setLoad(x, e, best[x.ex] || 0);
    if (+x.w > 0 && !x.warm) best[x.ex] = Math.max(best[x.ex] || 0, +x.w);
    if (now - x.t > 14 * DAY) return;
    const hit = (m, k) => { const f = F[m] || 0, dt = (x.t - (T[m] || x.t)) / H; F[m] = Math.max(0, f - rate(m) * dt) + L * k; T[m] = x.t; };
    e.p.forEach(m => hit(m, 1)); e.s.forEach(m => hit(m, .5));
  });
  const out = {};
  ANATOMY.ALL.forEach(m => { out[m] = F[m] ? Math.min(100, Math.max(0, F[m] - rate(m) * (now - T[m]) / H)) : 0; });
  return out;
}
const fatigue = memo(() => fatigueAt());
function status(f) {
  if (f < 15) return {t: 'Ready', c: '#2ecc71'};
  if (f < 45) return {t: 'Recovering', c: '#c8e64c'};
  if (f < 75) return {t: 'Tired', c: '#ff9f43'};
  return {t: 'Exhausted · rest', c: '#ff4d4d'};
}
const hoursLeft = (m, f) => f < 15 ? 0 : (f - 15) / rate(m);
const STOPS = [[0, [46, 204, 113]], [25, [200, 230, 76]], [50, [255, 209, 102]], [75, [255, 159, 67]], [100, [255, 77, 77]]];
function fcol(f) {
  f = clamp(f, 0, 100);
  for (let i = 1; i < STOPS.length; i++) if (f <= STOPS[i][0]) {
    const [a, ca] = STOPS[i - 1], [b, cb] = STOPS[i], t = (f - a) / (b - a);
    return `rgb(${ca.map((c, k) => Math.round(c + (cb[k] - c) * t))})`;
  }
  return 'rgb(255,77,77)';
}
const readiness = (muscles, F = fatigue()) => muscles.length ? Math.round(muscles.reduce((a, m) => a + (100 - F[m]), 0) / muscles.length) : 100;
/* overall readiness: big muscle groups + today's check-in */
function dayReadiness() {
  const big = ['quadriceps', 'hamstrings', 'glutes', 'chest', 'lats', 'middle_back', 'shoulders', 'lower_back'];
  let r = readiness(big);
  const c = S.checkins[todayKey()];
  if (c) {
    r += c.sleep < 6 ? -15 : c.sleep < 7 ? -6 : c.sleep >= 8 ? 4 : 0;
    r += (c.energy - 3) * 5 - (c.sore - 1) * 4;
  }
  return clamp(Math.round(r), 0, 100);
}
/* sets per muscle in the last 7 days (secondary = ½) */
function weekSets(now = Date.now()) {
  const c = {};
  allSets().forEach(x => {
    if (now - x.t > 7 * DAY || x.warm) return;
    const e = ex(x.ex); if (!e || kindOf(e) === 'cardio' || e.c === 'stretching') return;
    e.p.forEach(m => c[m] = (c[m] || 0) + 1); e.s.forEach(m => c[m] = (c[m] || 0) + .5);
  });
  return c;
}

/* ---------------- records & progression ---------------- */
const records = memo(() => {
  const R = {};
  allSets(false).forEach(x => {
    const e = ex(x.ex); if (!e || x.warm || x.est) return;
    const r = R[x.ex] = R[x.ex] || {e1rm: 0, w: 0, wReps: 0, reps: 0, dist: 0, dur: 0, n: 0, last: 0, hist: []};
    r.n++; r.last = Math.max(r.last, x.t);
    const k = kindOf(e);
    if (k === 'cardio') { r.dur = Math.max(r.dur, +x.reps || 0); r.dist = Math.max(r.dist, +x.w || 0); }
    else if (k === 'time') r.reps = Math.max(r.reps, +x.reps || 0);
    else {
      const v = e1rm(x);
      if (v > r.e1rm) { r.e1rm = v; r.e1rmT = x.t; r.e1rmSet = {reps: x.reps, w: x.w}; }
      if (+x.w > r.w || (+x.w === r.w && +x.reps > r.wReps)) { r.w = +x.w; r.wReps = +x.reps; r.wT = x.t; }
      r.reps = Math.max(r.reps, +x.reps || 0);
    }
  });
  // per-session best e1RM for charts
  S.sessions.forEach(s => {
    const best = {};
    s.sets.forEach(x => { if (!x.done || x.warm || x.est) return; const e = ex(x.ex); if (!e) return;
      const k = kindOf(e), v = k === 'reps' ? (e1rm(x) || +x.reps || 0) : k === 'time' ? +x.reps || 0 : +x.w || +x.reps || 0;
      best[x.ex] = Math.max(best[x.ex] || 0, v); });
    Object.entries(best).forEach(([id, v]) => R[id] && R[id].hist.push({t: s.start, v}));
  });
  return R;
});
/* is this freshly-ticked set a personal record? compares with everything before it */
function checkPR(x) {
  const e = ex(x.ex); if (!e || x.warm || x.est) return null;
  const k = kindOf(e);
  let prev = {e1rm: 0, w: 0, reps: 0, n: 0};
  allSets().forEach(o => {
    if (o.ex !== x.ex || o === x || o.warm || o.est || o.t > x.t) return;
    prev.n++; prev.e1rm = Math.max(prev.e1rm, e1rm(o)); prev.w = Math.max(prev.w, +o.w || 0); prev.reps = Math.max(prev.reps, +o.reps || 0);
  });
  if (!prev.n) return null;                        // first time: baseline, not a record
  if (k === 'reps' && +x.w > 0) {
    if (+x.w > prev.w) return 'Heaviest weight';
    if (e1rm(x) > prev.e1rm + .01) return 'Best estimated 1RM';
  } else if (+x.reps > prev.reps) return k === 'time' ? 'Longest hold' : k === 'cardio' ? 'Longest session' : 'Most reps';
  return null;
}
/* re-flag every record in one pass (after editing history) */
function recomputePRs() {
  const best = {};
  allSets(false).forEach(x => {
    const e = ex(x.ex); x.pr = false; if (!e || x.warm || x.est) return;
    const k = kindOf(e), b = best[x.ex];
    if (b) {
      if (k === 'reps' && +x.w > 0) x.pr = +x.w > b.w || e1rm(x) > b.e1rm + .01;
      else x.pr = +x.reps > b.reps;
    }
    const n = best[x.ex] = b || {w: 0, e1rm: 0, reps: 0};
    n.w = Math.max(n.w, +x.w || 0); n.e1rm = Math.max(n.e1rm, e1rm(x)); n.reps = Math.max(n.reps, +x.reps || 0);
  });
  save();
}
function lastPerformance(id, beforeT = Infinity) {
  for (let i = S.sessions.length - 1; i >= 0; i--) {
    const s = S.sessions[i]; if (s.start >= beforeT) continue;
    const xs = s.sets.filter(x => x.ex === id && x.done && !x.warm && !x.est);
    if (xs.length) return {t: s.start, sets: xs};
  }
  return null;
}
function increment(e) {
  const lb = S.settings.unit === 'lb';
  if (e.e === 'dumbbell' || e.e === 'kettlebells') return lb ? 5 : 2;
  return lb ? 5 : 2.5;
}
/* progressive overload: what to do next time */
function suggestion(id, plannedReps) {
  const e = ex(id), last = lastPerformance(id);
  if (!e || !last || kindOf(e) !== 'reps') return null;
  const ws = last.sets, top = Math.max(...ws.map(x => +x.w || 0));
  const target = plannedReps || Math.max(...ws.map(x => +x.reps || 0));
  const allHit = ws.every(x => (+x.reps || 0) >= target);
  const avgRpe = ws.reduce((a, x) => a + (+x.rpe || 8), 0) / ws.length;
  if (!top) return allHit && avgRpe <= 8.5 ? {w: 0, reps: target + 1, why: '+1 rep'} : {w: 0, reps: target, why: 'repeat'};
  if (allHit && avgRpe <= 8.5) return {w: round(top + increment(e), 2), reps: target, why: '+' + increment(e) + ' ' + S.settings.unit};
  if (avgRpe >= 9.5 && !allHit) return {w: top, reps: target, why: 'hold weight'};
  return {w: top, reps: target, why: 'beat last time'};
}
function warmups(e, workW) {
  if (!workW || kindOf(e) !== 'reps') return [];
  const bar = e.e === 'barbell' ? S.settings.bar : 0, step = increment(e);
  return [[.4, 8], [.6, 5], [.8, 3]].map(([p, r]) => ({w: Math.max(bar, round(workW * p / step) * step), reps: r}))
    .filter((x, i, a) => x.w < workW && (!i || x.w > a[i - 1].w));
}
function plates(total, bar = S.settings.bar) {
  const kinds = S.settings.unit === 'lb' ? [45, 35, 25, 10, 5, 2.5] : [25, 20, 15, 10, 5, 2.5, 1.25];
  let side = (total - bar) / 2; const out = [];
  if (side < 0) return null;
  kinds.forEach(p => { while (side >= p - 1e-9) { out.push(p); side -= p; } });
  return {plates: out, left: round(side * 2, 2)};
}

/* ---------------- nutrition targets ---------------- */
function latestWeight() {
  const b = S.body.filter(x => x.w).sort((a, b) => a.d < b.d ? -1 : 1);
  return b.length ? +b[b.length - 1].w : 0;
}
function goals() {
  const p = S.profile, unit = S.settings.unit;
  let kg = latestWeight(); if (unit === 'lb') kg *= .4536;
  const age = p.born ? new Date().getFullYear() - +p.born : 30;
  const h = +p.height || 175;
  let kcal = 0, prot = 0, water = 0;
  if (kg) {
    const bmr = 10 * kg + 6.25 * h - 5 * age + (p.sex === 'm' ? 5 : p.sex === 'f' ? -161 : -78);
    kcal = Math.round((bmr * (1.3 + .05 * clamp(+p.days || 3, 0, 7)) + ({fat: -450, muscle: 250, strength: 150}[p.goal] || 0)) / 10) * 10;
    prot = Math.round(kg * ({fat: 2.2, muscle: 2, strength: 2, fit: 1.6}[p.goal] || 1.8) / 5) * 5;
    water = Math.round(kg * 35 / 250) * 250;
  }
  return {kcal: +S.goals.kcal || kcal || 2400, prot: +S.goals.prot || prot || 140, water: +S.goals.water || water || 2500,
    auto: {kcal, prot, water}};
}
function dayFood(k = todayKey()) {
  const f = S.food[k] || {water: 0, items: []};
  return {water: f.water || 0, items: f.items || [], kcal: (f.items || []).reduce((a, x) => a + (+x.kcal || 0), 0),
    prot: (f.items || []).reduce((a, x) => a + (+x.p || 0), 0)};
}
function foodDay(k = todayKey()) { return S.food[k] = S.food[k] || {water: 0, items: []}; }

/* ---------------- quests, XP, levels ---------------- */
function scheduledFor(k) { const w = S.schedule[new Date(dparse(k)).getDay()]; return w && S.workouts.find(x => x.id === w); }
function questsFor(k) {
  const g = goals(), f = dayFood(k), sess = sessionsOn(k);
  const rest = !scheduledFor(k) && Object.keys(S.schedule).some(d => S.schedule[d]);
  const mobility = sess.some(s => s.sets.some(x => { const e = ex(x.ex); return e && (e.c === 'stretching' || e.c === 'cardio'); }));
  const q = [
    rest ? {id: 'recover', n: 'Active recovery: stretch or light cardio', xp: 30, done: mobility || sess.length > 0, auto: true}
         : {id: 'train', n: 'Complete a training session', xp: 60, done: sess.length > 0, auto: true},
    {id: 'water', n: `Drink ${round(g.water / 1000, 1)} L of water`, xp: 20, done: f.water >= g.water, prog: f.water / g.water, auto: true},
    {id: 'prot', n: `Eat ${g.prot} g of protein`, xp: 20, done: f.prot >= g.prot, prog: f.prot / g.prot, auto: true},
    {id: 'weigh', n: 'Log your bodyweight', xp: 10, done: S.body.some(b => b.d === k && b.w), auto: true},
    {id: 'checkin', n: 'Daily check-in (sleep, energy)', xp: 10, done: !!S.checkins[k], auto: true},
  ];
  const mine = S.quests[k] || [];
  S.myQuests.forEach(m => q.push({id: m.id, n: m.n, xp: +m.xp || 10, done: mine.includes(m.id), manual: true}));
  return q;
}
const RANKS = [['E', 1], ['D', 10], ['C', 20], ['B', 35], ['A', 50], ['S', 70]];
const xpNeed = L => Math.round(60 * L ** 1.25);         // XP from level L to L+1
function levelOf(xp) {
  let L = 1, left = xp;
  while (left >= xpNeed(L)) { left -= xpNeed(L); L++; }
  return {level: L, into: left, need: xpNeed(L), rank: RANKS.filter(r => L >= r[1]).pop()[0]};
}
const xpInfo = memo(() => {
  let xp = 0; const days = new Set(), byDay = {};
  const add = (k, v) => { xp += v; byDay[k] = (byDay[k] || 0) + v; };
  S.sessions.forEach(s => {
    const k = dkey(s.start); days.add(k);
    add(k, 50);
    s.sets.forEach(x => { if (x.done) add(k, x.warm ? 2 : Math.round(10 * (clamp(+x.rpe || 8, 5, 10) - 4) / 4) + (x.pr ? 25 : 0)); });
  });
  Object.keys(S.food).forEach(k => days.add(k)); Object.keys(S.checkins).forEach(k => days.add(k));
  Object.keys(S.quests).forEach(k => days.add(k)); S.body.forEach(b => days.add(b.d));
  let perfect = 0;
  days.forEach(k => {
    const q = questsFor(k), d = q.filter(x => x.done);
    d.forEach(x => add(k, x.xp));
    if (d.length === q.length && k <= todayKey()) { add(k, 50); perfect++; }
  });
  const ach = achievements().filter(a => a.on).length; xp += ach * 100;
  return Object.assign(levelOf(xp), {xp, byDay, perfect});
});

/* weekly streak: consecutive weeks (Mon–Sun) with at least 2 sessions; the current week counts once it qualifies */
function weekStreak() {
  const per = {};
  S.sessions.forEach(s => { const w = weekStart(s.start); per[w] = (per[w] || 0) + 1; });
  let n = 0, w = weekStart();
  if ((per[w] || 0) >= 2) n++;
  w -= 7 * DAY;
  while ((per[weekStart(w + DAY)] || 0) >= 2) { n++; w -= 7 * DAY; }
  return n;
}
function dayStreak() {   // days in a row with at least one quest done
  let n = 0, k = todayKey();
  if (!questsFor(k).some(q => q.done)) k = addDays(k, -1);
  while (questsFor(k).some(q => q.done)) { n++; k = addDays(k, -1); if (n > 2000) break; }
  return n;
}

/* ---------------- achievements ---------------- */
const ACH = [
  ['first', '⚔', 'First blood', 'Finish your first session', a => a.sessions >= 1],
  ['s10', '🗡', 'Regular', '10 sessions', a => a.sessions >= 10],
  ['s50', '🛡', 'Committed', '50 sessions', a => a.sessions >= 50],
  ['s100', '👑', 'Centurion', '100 sessions', a => a.sessions >= 100],
  ['s250', '🐉', 'Monarch', '250 sessions', a => a.sessions >= 250],
  ['set1k', '⛓', 'Thousand sets', '1,000 working sets', a => a.sets >= 1000],
  ['vol10', '🏋', '10 tonnes', 'Lift 10,000 kg in total', a => a.volKg >= 1e4],
  ['vol100', '🏗', '100 tonnes', 'Lift 100,000 kg in total', a => a.volKg >= 1e5],
  ['vol1m', '🌋', 'Mountain mover', 'Lift 1,000,000 kg in total', a => a.volKg >= 1e6],
  ['pr1', '⭐', 'Record breaker', 'Set a personal record', a => a.prs >= 1],
  ['pr25', '🌟', 'Always improving', '25 personal records', a => a.prs >= 25],
  ['pr100', '💫', 'Limit breaker', '100 personal records', a => a.prs >= 100],
  ['wk4', '🔥', 'On fire', '4-week training streak', a => a.streak >= 4],
  ['wk12', '☄', 'Unstoppable', '12-week training streak', a => a.streak >= 12],
  ['full', '◎', 'Complete body', 'Train all 17 muscle groups in 7 days', a => a.allMuscles],
  ['bw30', '⚖', 'Data driven', 'Log bodyweight on 30 days', a => a.bwDays >= 30],
  ['h2o', '💧', 'Hydrated', 'Hit your water goal 7 days', a => a.waterDays >= 7],
  ['perfect', '✦', 'Perfect day', 'Complete every daily quest', a => a.perfect >= 1],
  ['perfect30', '✧', 'The System approves', '30 perfect days', a => a.perfect >= 30],
  ['early', '🌅', 'Early bird', 'Start a session before 7:00', a => a.early],
  ['late', '🌙', 'Night hunter', 'Start a session after 22:00', a => a.late],
  ['bench1', '🦾', 'Bodyweight bench', 'Bench press 1RM ≥ bodyweight', a => a.ratio('Barbell_Bench_Press_-_Medium_Grip') >= 1],
  ['squat15', '🦵', 'Heavy legs', 'Squat 1RM ≥ 1.5 × bodyweight', a => a.ratio('Barbell_Squat') >= 1.5],
  ['dead2', '🏆', 'Deadlift double', 'Deadlift 1RM ≥ 2 × bodyweight', a => a.ratio('Barbell_Deadlift') >= 2],
  ['cardio', '🏃', 'Engine', '300 minutes of cardio', a => a.cardioMin >= 300],
  ['photo', '📸', 'Before & after', 'Take 2 progress photos', a => a.photos >= 2],
];
const achievements = memo(() => {
  const sets = allSets(false), lb = S.settings.unit === 'lb';
  let volKg = 0, prs = 0, cardioMin = 0;
  sets.forEach(x => { volKg += setVolume(x) * (lb ? .4536 : 1); if (x.pr) prs++; const e = ex(x.ex); if (e && kindOf(e) === 'cardio') cardioMin += +x.reps || 0; });
  const R = records(), bw = latestWeight();
  let allMuscles = false;
  S.sessions.forEach(s => {
    const seen = new Set();
    S.sessions.forEach(o => { if (o.start <= s.start && s.start - o.start < 7 * DAY) o.sets.forEach(x => { const e = ex(x.ex); if (e && x.done) e.p.concat(e.s).forEach(m => seen.add(m)); }); });
    if (seen.size >= 17) allMuscles = true;
  });
  let perfect = 0;
  const days = new Set([...Object.keys(S.food), ...Object.keys(S.checkins), ...S.sessions.map(s => dkey(s.start))]);
  days.forEach(k => { const q = questsFor(k); if (q.every(x => x.done)) perfect++; });
  const g = goals();
  const a = {
    sessions: S.sessions.length, sets: sets.filter(x => !x.warm).length, volKg, prs, cardioMin, streak: weekStreak(), allMuscles, perfect,
    bwDays: new Set(S.body.filter(b => b.w).map(b => b.d)).size,
    waterDays: Object.values(S.food).filter(f => (f.water || 0) >= g.water).length,
    early: S.sessions.some(s => new Date(s.start).getHours() < 7), late: S.sessions.some(s => new Date(s.start).getHours() >= 22),
    photos: S.photos.length,
    ratio: id => bw && R[id] ? R[id].e1rm / bw : 0,
  };
  return ACH.map(([id, icon, name, desc, test]) => ({id, icon, name, desc, on: !!test(a)}));
});

/* ---------------- workout generator & programs ---------------- */
const FOCUS = {
  full: ['quadriceps', 'chest', 'lats', 'hamstrings', 'shoulders', 'middle_back', 'glutes', 'abdominals', 'biceps', 'triceps'],
  upper: ['chest', 'lats', 'shoulders', 'middle_back', 'biceps', 'triceps', 'traps'],
  lower: ['quadriceps', 'hamstrings', 'glutes', 'calves', 'abdominals', 'lower_back', 'adductors'],
  push: ['chest', 'shoulders', 'triceps', 'chest', 'shoulders'],
  pull: ['lats', 'middle_back', 'biceps', 'traps', 'lats', 'forearms'],
  legs: ['quadriceps', 'hamstrings', 'glutes', 'calves', 'quadriceps', 'adductors'],
  core: ['abdominals', 'abdominals', 'lower_back', 'abdominals', 'abdominals'],
};
const FOCUS_NAMES = {auto: 'Smart (freshest muscles)', full: 'Full body', upper: 'Upper body', lower: 'Lower body', push: 'Push', pull: 'Pull', legs: 'Legs', core: 'Core'};
const BIG = ['quadriceps', 'hamstrings', 'glutes', 'chest', 'lats', 'middle_back', 'lower_back'];
function canUse(e) {
  const eq = S.profile.equipment || EQUIPMENT;
  return e.custom || !e.e || e.e === 'body only' || eq.includes(e.e);
}
function levelOk(e) { const x = S.profile.exp || 'i'; return x === 'e' || e.l === 'b' || (x === 'i' && e.l === 'i') || POPULAR.has(e.id); }
function prescription(e) {
  const g = S.profile.goal, comp = e.m === 'c';
  if (kindOf(e) === 'time') return {sets: 3, reps: 30};
  return ({strength: comp ? [5, 5] : [3, 8], muscle: comp ? [4, 8] : [3, 12], fat: comp ? [3, 12] : [3, 15], fit: [3, 10]}[g] || [3, 10])
    .reduce((o, v, i) => (o[i ? 'reps' : 'sets'] = v, o), {});
}
function genWorkout({focus = 'auto', minutes = 60, variant = 0, seed = Math.random()} = {}) {
  const F = fatigue(), W = weekSets();
  let muscles, chosen = focus;
  if (focus === 'auto') {
    // pick the split whose muscles are most recovered and least trained this week
    const score = f => { const ms = [...new Set(FOCUS[f])].filter(m => ANATOMY.ALL.includes(m));
      return ms.reduce((a, m) => a + (100 - F[m]) * (1 + Math.max(0, 12 - (W[m] || 0)) / 24), 0) / ms.length * (f === 'full' ? 1.04 : 1); };
    const ranked = ['full', 'upper', 'lower', 'push', 'pull', 'legs'].map(f => ({f, s: score(f)})).sort((a, b) => b.s - a.s);
    const near = ranked.filter(x => x.s >= ranked[0].s - 4);          // equally good options → shuffle between them
    chosen = near[Math.floor(seed * near.length) % near.length].f;
    muscles = FOCUS[chosen].filter(m => ANATOMY.ALL.includes(m) && F[m] < 50);
  } else muscles = FOCUS[focus].filter(m => ANATOMY.ALL.includes(m));
  const n = clamp(Math.round(minutes / 9), 3, 9);
  const picked = [], used = new Set();
  let st = Math.floor(seed * 2 ** 32) >>> 0;   // mulberry32
  const rand = () => { st = (st + 0x6D2B79F5) >>> 0; let t = st; t = Math.imul(t ^ t >>> 15, t | 1); t ^= t + Math.imul(t ^ t >>> 7, t | 61); return ((t ^ t >>> 14) >>> 0) / 4294967296; };
  for (let i = 0; picked.length < n && i < n * 3; i++) {
    const m = muscles[i % Math.max(1, muscles.length)]; if (!m) break;
    const cands = allEx().filter(e => e.p.includes(m) && ['strength', 'powerlifting'].includes(e.c) && canUse(e) && levelOk(e) && (e.im || e.custom) && !used.has(e.id)
        && !(chosen === 'core' && e.e === 'barbell'))
      .map(e => ({e, s: popRank(e) + (e.m === 'c' && BIG.includes(m) ? -20 : 0) + (e.m === 'c' && picked.length < 2 ? -10 : 0)
        + (e.m === 'c' && picked.filter(x => x.m === 'c').length >= 3 ? 60 : 0) + rand() * 6}))
      .sort((a, b) => a.s - b.s);
    const c = cands[Math.min(cands.length - 1, variant)];
    if (c) { picked.push(c.e); used.add(c.e.id); }
  }
  picked.sort((a, b) => (a.m === 'c' ? 0 : 1) - (b.m === 'c' ? 0 : 1));
  const name = focus === 'auto' ? 'Smart · ' + FOCUS_NAMES[chosen] : FOCUS_NAMES[focus] + (variant ? ' B' : ' A');
  return {id: uid(), name, created: Date.now(), items: picked.map(e => Object.assign({ex: e.id}, prescription(e)))};
}
const SPLITS = {
  1: [['full', 0, [3]]], 2: [['full', 0, [1]], ['full', 1, [4]]],
  3: [['full', 0, [1]], ['full', 1, [3]], ['full', 2, [5]]],
  4: [['upper', 0, [1]], ['lower', 0, [2]], ['upper', 1, [4]], ['lower', 1, [5]]],
  5: [['push', 0, [1]], ['pull', 0, [2]], ['legs', 0, [3]], ['upper', 0, [5]], ['lower', 0, [6]]],
  6: [['push', 0, [1]], ['pull', 0, [2]], ['legs', 0, [3]], ['push', 1, [4]], ['pull', 1, [5]], ['legs', 1, [6]]],
};
function buildProgram(days = S.profile.days) {
  const plan = SPLITS[clamp(+days || 3, 1, 6)], ws = [], schedule = {};
  plan.forEach(([focus, variant, dows], i) => {
    const w = genWorkout({focus, minutes: 60, variant, seed: .37 + i * .11});
    w.name = FOCUS_NAMES[focus] + ' ' + 'ABC'[variant];
    w.program = true; ws.push(w); dows.forEach(d => schedule[d] = w.id);
  });
  return {workouts: ws, schedule};
}
const workoutMuscles = w => {
  const p = new Set(), s = new Set();
  w.items.forEach(it => { const e = ex(it.ex); if (!e) return; e.p.forEach(m => p.add(m)); e.s.forEach(m => s.add(m)); });
  p.forEach(m => s.delete(m));
  return {p: [...p], s: [...s]};
};
/* alternatives: same main muscle, usable equipment, popular first */
function alternatives(id, n = 8) {
  const e = ex(id); if (!e) return [];
  return allEx().filter(o => o.id !== id && o.p[0] === e.p[0] && o.c === e.c && canUse(o) && (o.im || o.custom))
    .sort((a, b) => popRank(a) - popRank(b) || (a.m === e.m ? -1 : 1)).slice(0, n);
}
