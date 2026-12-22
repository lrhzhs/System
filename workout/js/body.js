'use strict';
/* ============================================================
   body.js — interactive anatomy: recovery, weekly volume, muscle panel
   ============================================================ */
let SEL = null, BODY_MODE = 'rec';
const volCol = n => n >= 20 ? '#b48cff' : n >= 10 ? '#2ecc71' : n >= 5 ? '#ffd166' : n > 0 ? '#ff9f43' : '#16305a';
function initBody() {
  $('#bigBody').innerHTML = ANATOMY.svg();
  $('#bigBody').addEventListener('click', e => {
    const m = e.target.closest('.mus'); if (!m) return;
    SEL = m.dataset.m; RENDER.body(); Native.vibrate();
    if (window.innerWidth < 820) $('#musclePanel').scrollIntoView({behavior: 'smooth', block: 'start'});
  });
  $$('#bodyMode button').forEach(b => b.onclick = () => { BODY_MODE = b.dataset.m; $$('#bodyMode button').forEach(x => x.classList.toggle('on', x === b)); RENDER.body(); });
}
RENDER.body = function renderBody() {
  const F = fatigue(), W = weekSets();
  $('#clock').textContent = new Date().toLocaleString([], {weekday: 'short', hour: '2-digit', minute: '2-digit'});
  $$('#bigBody .mus').forEach(el => {
    const m = el.dataset.m;
    el.style.fill = BODY_MODE === 'rec' ? fcol(F[m]) : BODY_MODE === 'vol' ? volCol(W[m] || 0) : (m === SEL ? '#5eb8ff' : '');
    el.classList.toggle('sel', m === SEL);
  });
  $('#legend').innerHTML = BODY_MODE === 'rec' ? '<span>READY</span><div class="bar"></div><span>EXHAUSTED</span>'
    : BODY_MODE === 'vol' ? ['0', '1–4', '5–9', '10–19', '20+'].map((t, i) => `<span class="dot" style="background:${volCol([0, 1, 5, 10, 20][i])}"></span><span>${t}</span>`).join('') + '<span class="grow"></span><span>SETS / 7 DAYS</span>' : '';
  const val = m => BODY_MODE === 'vol' ? (W[m] || 0) : F[m];
  $('#mlist').innerHTML = ANATOMY.ALL.slice().sort((a, b) => val(b) - val(a)).map(m => {
    const c = BODY_MODE === 'vol' ? volCol(W[m] || 0) : fcol(F[m]);
    return `<div class="mrow" data-m="${m}"><span class="dot" style="background:${c};color:${c}"></span><span class="grow">${ANATOMY.NAMES[m]}</span>
      <span class="mono sm" style="color:${c}">${BODY_MODE === 'vol' ? round(W[m] || 0, 1) + ' sets' : Math.round(F[m]) + '%'}</span></div>`;
  }).join('');
  $$('#mlist .mrow').forEach(r => r.onclick = () => { SEL = r.dataset.m; RENDER.body(); $('#musclePanel').scrollIntoView({behavior: 'smooth', block: 'start'}); });
  renderMusclePanel(F, W);
};
function exercisesFor(m, limit) {
  const rank = e => popRank(e) + (e.custom ? -200 : 0) + (e.c === 'strength' ? 0 : 2) + (e.l === 'e' ? 1 : 0) + (e.im ? 0 : 3) + (canUse(e) ? 0 : 5);
  return allEx().filter(e => e.p.includes(m)).sort((a, b) => rank(a) - rank(b) || a.n.localeCompare(b.n)).slice(0, limit);
}
function renderMusclePanel(F, W) {
  const P = $('#musclePanel');
  if (!SEL) {
    const ready = ANATOMY.ALL.filter(m => F[m] < 15), tired = ANATOMY.ALL.filter(m => F[m] >= 45);
    const low = ANATOMY.ALL.filter(m => (W[m] || 0) < 5 && m !== 'neck');
    const ws = S.workouts.map(w => ({w, r: readiness(workoutMuscles(w).p, F)})).sort((a, b) => b.r - a.r);
    P.innerHTML = `<div class="ttl">Overview</div>
      <div class="sm" style="margin-bottom:8px"><b style="color:#2ecc71">${ready.length}</b> of ${ANATOMY.ALL.length} muscle groups are ready.
      ${tired.length ? `Let these recover: <span style="color:#ff9f43">${tired.map(m => ANATOMY.NAMES[m]).join(', ')}</span>.` : 'Nothing needs rest.'}</div>
      ${low.length ? `<div class="sm dim">Under 5 sets this week: ${low.map(m => ANATOMY.NAMES[m]).join(', ')}.</div>` : ''}
      ${ws.length ? `<div class="dim sm mono mt" style="letter-spacing:.14em">BEST WORKOUT RIGHT NOW</div>` + ws.slice(0, 3).map(({w, r}) => `<div class="exline"><span class="nm">${esc(w.name)}</span>
        <span class="ready" style="color:${fcol(100 - r)}">${r}% READY</span><button class="btn sm" data-start="${w.id}" ${S.active ? 'disabled' : ''}>Start</button></div>`).join('') : ''}
      <button class="btn pri mt" id="bodyGen" style="width:100%">Generate a workout for fresh muscles</button>`;
    $$('[data-start]', P).forEach(b => b.onclick = () => startSession(b.dataset.start));
    $('#bodyGen').onclick = () => openGenerator('auto');
    return;
  }
  const m = SEL, f = F[m], st = status(f), w = W[m] || 0, list = exercisesFor(m, 8);
  const inW = S.workouts.filter(x => x.items.some(it => { const e = ex(it.ex); return e && (e.p.includes(m) || e.s.includes(m)); }));
  const last = allSets().filter(x => { const e = ex(x.ex); return e && (e.p.includes(m) || e.s.includes(m)); }).pop();
  P.innerHTML = `<div class="row" style="margin-bottom:6px"><div class="ttl grow" style="margin:0">${ANATOMY.NAMES[m]}</div><button class="ib" id="clrSel" aria-label="Close">✕</button></div>
    <div class="row"><span class="status" style="color:${st.c}">${st.t}</span><span class="grow"></span><span class="mono">${Math.round(f)}% fatigue</span></div>
    <div class="meter" style="margin:6px 0"><i style="width:${Math.max(2, f)}%;background:${fcol(f)}"></i></div>
    <div class="sm dim">${f < 15 ? 'Recovered — good to train.' : `Fully recovered in <b style="color:#fff">${fmtH(hoursLeft(m, f))}</b>.`}
      ${last ? ` Last trained ${fmtH((Date.now() - last.t) / H)} ago.` : ' Not trained yet.'}</div>
    <div class="row sm mt"><span class="grow">Sets in the last 7 days</span><span class="mono" style="color:${volCol(w)}">${round(w, 1)}</span><span class="dim">target 10–20</span></div>
    <div class="meter" style="margin:4px 0"><i style="width:${clamp(w / 20 * 100, 2, 100)}%;background:${volCol(w)}"></i></div>
    <div class="row mt"><div class="dim sm mono grow" style="letter-spacing:.14em">EXERCISES</div>
      <button class="btn sm pri" id="seeAll">All ${allEx().filter(e => e.p.includes(m)).length} →</button></div>
    <div>${list.map(e => `<div class="exline" data-ex="${esc(e.id)}" style="cursor:pointer">${thumb(e)}
      <span class="nm">${esc(e.n)}<br><span class="dim sm">${esc(e.e || '—')} · ${LEVEL[e.l] || ''}${canUse(e) ? '' : ' · not in your equipment'}</span></span></div>`).join('')}</div>
    ${inW.length ? `<div class="dim sm mono mt" style="letter-spacing:.14em">IN YOUR WORKOUTS</div>` + inW.map(x => `<div class="exline"><span class="nm">${esc(x.name)}</span><button class="btn sm" data-start="${x.id}" ${S.active ? 'disabled' : ''}>Start</button></div>`).join('') : ''}`;
  $('#clrSel').onclick = () => { SEL = null; RENDER.body(); };
  $('#seeAll').onclick = () => { setFilters({m, q: ''}); go('library'); };
  $$('[data-ex]', P).forEach(r => r.onclick = () => showExercise(r.dataset.ex));
  $$('[data-start]', P).forEach(b => b.onclick = () => startSession(b.dataset.start));
}
