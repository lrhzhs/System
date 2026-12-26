'use strict';
/* ============================================================
   main.js — start-up, global events, timers
   ============================================================ */
$$('nav.tabs button').forEach(b => b.onclick = () => { if (b.dataset.v !== 'library') PICK = null; go(b.dataset.v); });
$('#gearBtn').onclick = () => openSettings();
$('#lvChip').onclick = () => { PTAB = 'awards'; go('progress'); };
document.addEventListener('pointerdown', () => Native.unlock(), {once: true});
/* a bundled photo that is missing falls back to the original on GitHub */
document.addEventListener('error', e => {
  const t = e.target;
  if (t.tagName === 'IMG' && t.getAttribute('src')?.startsWith(IMG) && !t.dataset.fb) { t.dataset.fb = 1; t.src = IMG_REMOTE + t.getAttribute('src').slice(IMG.length); }
}, true);

function seed() {
  if (S.seeded) return;
  const mk = (name, ids) => ({id: uid(), name, created: Date.now(), items: ids.filter(id => EXM[id]).map(id => Object.assign({ex: id}, prescription(EXM[id])))});
  S.workouts.push(
    mk('Push · chest, shoulders, triceps', ['Barbell_Bench_Press_-_Medium_Grip', 'Dumbbell_Shoulder_Press', 'Incline_Dumbbell_Press', 'Side_Lateral_Raise', 'Triceps_Pushdown']),
    mk('Pull · back, biceps', ['Pullups', 'Bent_Over_Barbell_Row', 'Wide-Grip_Lat_Pulldown', 'Barbell_Shrug', 'Barbell_Curl']),
    mk('Legs · quads, hamstrings, glutes', ['Barbell_Squat', 'Romanian_Deadlift', 'Leg_Press', 'Lying_Leg_Curls', 'Barbell_Hip_Thrust', 'Standing_Calf_Raises']),
    mk('Core', ['Plank', 'Crunches', 'Hanging_Leg_Raise', 'Russian_Twist']));
  S.seeded = true; save();
}

/* Android back button: dialog → library pick mode → Home → leave app */
if (PL.App) PL.App.addListener('backButton', () => {
  if (modalOpen()) closeModal();
  else if (PICK) { PICK = null; go('train'); }
  else if (VIEW !== 'home') go('home');
  else PL.App.minimizeApp();
});
/* coming back to the app: refresh colours, quests and timers */
if (PL.App) PL.App.addListener('resume', () => { REV++; render(); FF.sync(); });
document.addEventListener('visibilitychange', () => { if (!document.hidden) { REV++; if (!modalOpen()) render(); if (S.active) Native.keepAwake(true); FF.sync(); } });
setInterval(() => { if (!document.hidden) FF.sync(); }, 5 * 60e3);

setInterval(tick, 500);
setInterval(() => { REV++; if (!modalOpen() && ['home', 'body'].includes(VIEW) && !document.activeElement.matches('input,textarea,select')) render(); }, 60e3);

fetch('exercises.json').then(r => r.json()).then(d => {
  EX = d; EX.forEach(e => EXM[e.id] = e);
  seed(); initBody(); initLibrary();
  if (S.active) Native.keepAwake(true);
  REV++; go(S.active ? 'train' : 'home');
  if (!S.profile.onboarded) openOnboarding();
  Native.scheduleReminders();
  FF.sync();
}).catch(err => { console.error(err); $('#v-home').innerHTML = '<div class="empty">Could not load the exercise library. Check your connection and reload.</div>'; });

if (!NATIVE && 'serviceWorker' in navigator && location.protocol !== 'file:') navigator.serviceWorker.register('sw.js').catch(() => {});
