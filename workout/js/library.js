'use strict';
/* ============================================================
   library.js — exercise gallery, exercise details, own exercises
   ============================================================ */
let GLIST = [], GSHOWN = 0, PICK = null;   // PICK = workout id while adding exercises to it
const PAGE = 36;
function fillSelect(sel, first, vals, lab = v => v) {
  const cur = sel.value;
  sel.innerHTML = `<option value="">${first}</option>` + vals.map(v => `<option value="${esc(v)}">${esc(lab(v))}</option>`).join('');
  sel.value = cur;
}
function initFilters() {
  fillSelect($('#fm'), 'All muscles', ANATOMY.ALL, m => ANATOMY.NAMES[m]);
  fillSelect($('#fe'), 'All equipment', [...new Set(allEx().map(e => e.e).filter(Boolean))].sort());
  fillSelect($('#fc'), 'All types', [...new Set(allEx().map(e => e.c))].sort());
}
function setFilters(o) { if ('m' in o) $('#fm').value = o.m; if ('q' in o) $('#q').value = o.q; if ('c' in o) $('#fc').value = o.c; }
function initLibrary() {
  initFilters();
  ['#q', '#fm', '#fe', '#fc', '#fp', '#fr', '#fmy', '#ffav'].forEach(s => $(s).addEventListener('input', () => RENDER.library(true)));
  $('#fToggle').onclick = () => { const m = $('#fMore'), open = m.hidden; m.hidden = !open; $('#fToggle').classList.toggle('pri', open); $('#fToggle').setAttribute('aria-expanded', open); };
  $('#mchips').addEventListener('click', e => { const c = e.target.closest('[data-mc]'); if (!c) return; $('#fm').value = c.dataset.mc; RENDER.library(true); });
  $('#grid').addEventListener('click', e => {
    const add = e.target.closest('[data-add]');
    if (add) {
      e.stopPropagation();
      const w = S.workouts.find(w => w.id === PICK); if (!w) return;
      const id = add.dataset.add, i = w.items.findIndex(x => x.ex === id);
      if (i >= 0) { w.items.splice(i, 1); add.textContent = '+ Add'; add.classList.add('pri'); }
      else { w.items.push(Object.assign({ex: id}, prescription(ex(id)))); add.textContent = '✓ Added'; add.classList.remove('pri'); Native.vibrate(); }
      save(); const pb = $('#pickCount'); if (pb) pb.textContent = w.items.length;
      return;
    }
    const c = e.target.closest('.card'); if (c) showExercise(c.dataset.ex);
  });
  new IntersectionObserver(es => { if (es[0].isIntersecting && VIEW === 'library' && GSHOWN < GLIST.length) RENDER.library(false); }, {rootMargin: '600px'}).observe($('#more'));
  $('#newCustom').onclick = () => customExercise();
}
RENDER.library = function renderLibrary(reset = true) {
  const pw = PICK && S.workouts.find(w => w.id === PICK);
  $('#pickBanner').innerHTML = pw ? `<div class="session-bar"><span class="grow">Adding to <b>${esc(pw.name)}</b> · <span id="pickCount">${pw.items.length}</span> exercises</span>
    <button class="btn pri sm" id="pickDone">Done</button></div>` : '';
  if (pw) $('#pickDone').onclick = () => { const id = PICK; PICK = null; go('train'); editWorkout(id); };
  if (reset !== false) {
    const cur = $('#fm').value;
    $('#mchips').innerHTML = [['', 'All']].concat(ANATOMY.ALL.map(m => [m, ANATOMY.NAMES[m]])).map(([m, n]) => `<button class="chip ${cur === m ? 'on' : ''}" data-mc="${m}">${esc(n)}</button>`).join('');
    const onc = $('#mchips .chip.on'); if (onc && cur) onc.scrollIntoView({block: 'nearest', inline: 'center'});
    const extra = ['#fe', '#fc'].filter(x => $(x).value).length + ($('#fmy').checked ? 1 : 0) + ($('#fr').checked ? 1 : 0) + ($('#fp').checked ? 0 : 1);
    $('#fToggle').textContent = 'Filters' + (extra ? ' · ' + extra : '');
    const q = $('#q').value.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const m = $('#fm').value, eq = $('#fe').value, c = $('#fc').value, po = $('#fp').checked, fr = $('#fr').checked, my = $('#fmy').checked, fav = $('#ffav').checked;
    const F = fatigue();
    GLIST = allEx().filter(e => {
      if (q.length) { const h = (e.n + ' ' + e.e + ' ' + e.p.join(' ') + ' ' + e.s.join(' ')).toLowerCase().replace(/_/g, ' '); if (!q.every(w => h.includes(w))) return false; }
      if (m && !(e.p.includes(m) || (!po && e.s.includes(m)))) return false;
      if (eq && e.e !== eq) return false;
      if (c && e.c !== c) return false;
      if (my && !canUse(e)) return false;
      if (fav && !S.favs.includes(e.id)) return false;
      if (fr && e.p.some(x => F[x] >= 45)) return false;
      return true;
    }).sort((a, b) => (b.custom ? 1 : 0) - (a.custom ? 1 : 0) || (S.favs.includes(b.id) ? 1 : 0) - (S.favs.includes(a.id) ? 1 : 0) || popRank(a) - popRank(b) || (b.im ? 1 : 0) - (a.im ? 1 : 0) || a.n.localeCompare(b.n));
    GSHOWN = 0; $('#grid').innerHTML = '';
    $('#gcount').textContent = GLIST.length + ' found';
  }
  const F = fatigue(), chunk = GLIST.slice(GSHOWN, GSHOWN + PAGE), inPick = pw ? new Set(pw.items.map(i => i.ex)) : null;
  GSHOWN += chunk.length;
  $('#grid').insertAdjacentHTML('beforeend', chunk.map(e => {
    const r = readiness(e.p, F), st = status(100 - r), a = img(e, 0), b = e.custom ? '' : img(e, 1);
    return `<div class="card" data-ex="${esc(e.id)}">
      <div class="ph">${a ? `<img src="${a}" loading="lazy" alt="">${b ? `<img class="b" src="${b}" loading="lazy" alt="">` : ''}` : '<div class="noimg">NO PHOTO</div>'}</div>
      <span class="fresh-pill" style="color:${st.c}"><i style="background:${st.c}"></i>${r}%</span>
      ${pw ? `<button class="btn sm ${inPick.has(e.id) ? '' : 'pri'} add" data-add="${esc(e.id)}">${inPick.has(e.id) ? '✓ Added' : '+ Add'}</button>` : S.favs.includes(e.id) ? '<span class="fav">★</span>' : ''}
      <div class="cap"><b>${esc(e.n)}</b><span class="tag tp">${ANATOMY.NAMES[e.p[0]] || ''}</span><span class="tag te">${esc(e.e || 'none')}</span>${e.custom ? '<span class="tag ts">yours</span>' : ''}</div></div>`;
  }).join(''));
  $('#more').textContent = GSHOWN < GLIST.length ? 'Scroll for more…' : (GLIST.length ? '' : 'No exercises match. Clear a filter.');
};

function showExercise(id) {
  const e = ex(id); if (!e) return;
  const F = fatigue(), R = records()[id], u = unit(), k = kindOf(e);
  const a = img(e, 0), b = e.custom ? '' : img(e, 1), fav = S.favs.includes(id);
  const hist = []; S.sessions.slice().reverse().forEach(s => { const xs = s.sets.filter(x => x.ex === id && x.done && !x.warm); if (xs.length && hist.length < 6) hist.push({t: s.start, xs}); });
  const fmtSet = x => k === 'cardio' ? `${x.reps} min${+x.w ? ' · ' + x.w + ' km' : ''}` : k === 'time' ? `${x.reps} s${+x.w ? ' @ ' + x.w + u : ''}` : `${x.reps}×${+x.w || 0}${u}`;
  openModal(`<div class="mhead"><h2>${esc(e.n)}</h2><button class="ib" id="favBtn" title="Favourite" style="color:${fav ? 'var(--gold)' : ''}">${fav ? '★' : '☆'}</button><button class="ib" data-close aria-label="Close">✕</button></div>
    <div class="two">
      <div><div class="ph" id="anim">${a ? `<img src="${a}" alt="">${b ? `<img class="b" src="${b}" alt="">` : ''}` : '<div class="noimg">NO PHOTO</div>'}</div>
        <div class="mt">${tags(e)}<span class="tag te">${esc(e.e || 'none')}</span><span class="tag te">${esc(e.c)}</span><span class="tag te">${LEVEL[e.l] || ''}</span>${e.m ? `<span class="tag te">${e.m === 'c' ? 'compound' : 'isolation'}</span>` : ''}</div>
        ${e.i && e.i.length ? `<ol class="steps mt">${e.i.map(s => `<li>${esc(s)}</li>`).join('')}</ol>` : ''}
        ${R ? `<div class="ttl mt">Your progress</div><div id="exChart"></div>
          <div class="kpis">${k === 'reps' ? `<div class="kpi"><div class="v">${round(R.e1rm, 1)}</div><div class="k">EST. 1RM ${u.toUpperCase()}</div></div>
            <div class="kpi"><div class="v">${R.w}<span class="sm dim">×${R.wReps}</span></div><div class="k">HEAVIEST</div></div>`
            : k === 'cardio' ? `<div class="kpi"><div class="v">${R.dur}</div><div class="k">LONGEST MIN</div></div><div class="kpi"><div class="v">${R.dist}</div><div class="k">FURTHEST KM</div></div>`
            : `<div class="kpi"><div class="v">${R.reps}</div><div class="k">LONGEST SEC</div></div><div class="kpi"><div class="v">—</div><div class="k"></div></div>`}
            <div class="kpi"><div class="v">${R.n}</div><div class="k">SETS LOGGED</div></div></div>
          ${hist.map(h => `<div class="sm" style="margin-top:6px"><span class="dim">${fmtDate(h.t, {weekday: 'short', day: 'numeric', month: 'short'})}</span> — ${h.xs.map(x => fmtSet(x) + (x.pr ? ' ★' : '')).join(' · ')}</div>`).join('')}` : ''}
      </div>
      <div>
        <div class="dim sm mono" style="letter-spacing:.14em">WORKED MUSCLES · NOW</div>
        <div id="exMap"></div>
        ${e.p.concat(e.s).map(m => { const st = status(F[m]); return `<div class="row sm" style="flex-wrap:nowrap"><span class="dot" style="background:${fcol(F[m])}"></span><span class="grow">${ANATOMY.NAMES[m]}</span><span style="color:${st.c}">${st.t}</span></div>`; }).join('')}
        <div class="mt">
          <select class="f" id="addTo" style="width:100%">${S.workouts.map(w => `<option value="${w.id}">Add to: ${esc(w.name)}</option>`).join('')}<option value="__new">Add to: + new workout…</option></select>
          <div class="row mt"><button class="btn pri grow" id="addBtn">Add</button><button class="btn grow" id="logBtn">${S.active ? 'Add to session' : 'Train now'}</button></div>
          ${e.custom ? `<button class="btn sm warn mt" id="delCustom">Delete my exercise</button>` : ''}
        </div>
        ${alternatives(id, 5).length ? `<div class="dim sm mono mt" style="letter-spacing:.14em">ALTERNATIVES</div>` + alternatives(id, 5).map(o => `<div class="exline" data-alt="${esc(o.id)}" style="cursor:pointer">${thumb(o)}<span class="nm">${esc(o.n)}<br><span class="dim sm">${esc(o.e || '—')}</span></span></div>`).join('') : ''}
      </div></div>`);
  const mp = $('#exMap'); mp.innerHTML = ANATOMY.svg(); paintTargets(mp, e.p, e.s);
  if (R && R.hist.length) { const el = $('#exChart'); chart(el, () => lineChart(el, R.hist, {h: 140, empty: 'Log this exercise twice to see a trend.'})); }
  if (b) { let on = false; openModal.anim = setInterval(() => { on = !on; const i = $('#anim .b'); if (i) i.style.opacity = on ? 1 : 0; }, 1000); }
  $('#favBtn').onclick = () => { const i = S.favs.indexOf(id); if (i >= 0) S.favs.splice(i, 1); else S.favs.push(id); save(); Native.vibrate(); showExercise(id); };
  $$('[data-alt]').forEach(r => r.onclick = () => showExercise(r.dataset.alt));
  $('#addBtn').onclick = () => {
    const wid = $('#addTo').value;
    const put = w => {
      if (w.items.some(i => i.ex === id)) return toast('ALREADY IN ' + w.name.toUpperCase());
      w.items.push(Object.assign({ex: id}, prescription(e))); save(); toast('ADDED TO ' + w.name.toUpperCase());
    };
    if (wid === '__new') askNumber('Name of the new workout', 'New workout', n => { put(newWorkout(n || 'New workout')); showExercise(id); }, {text: true});
    else put(S.workouts.find(w => w.id === wid));
  };
  $('#logBtn').onclick = () => { closeModal(); if (!S.active) startSession(null, [id]); else { addToSession(id); go('train'); } };
  if (e.custom) $('#delCustom').onclick = () => askConfirm('Delete this exercise? It will also leave your workouts.', () => {
    S.custom = S.custom.filter(c => c.id !== id); S.workouts.forEach(w => w.items = w.items.filter(i => i.ex !== id));
    save(); initFilters(); render();
  }, 'Delete');
}

/* own exercise: name, type, muscles picked on the body, optional photo */
function customExercise() {
  const sel = {};
  openModal(`${mhead('Your own exercise')}
    <div class="two"><div>
      <input class="f" id="cn" placeholder="Name, e.g. Landmine press" style="width:100%">
      <div class="row mt"><select class="f grow" id="ce">${EQUIPMENT.map(q => `<option>${q}</option>`).join('')}</select>
        <select class="f grow" id="cc"><option value="strength">strength (reps)</option><option value="cardio">cardio (min/km)</option><option value="stretching">stretch / hold (sec)</option></select></div>
      <div class="row mt"><select class="f grow" id="cl"><option value="b">beginner</option><option value="i" selected>intermediate</option><option value="e">expert</option></select>
        <select class="f grow" id="cm"><option value="c">compound</option><option value="i">isolation</option></select></div>
      <label class="btn sm mt" style="display:inline-flex;align-items:center">Upload photo<input type="file" id="cimg" accept="image/*" hidden></label>
      <div class="ph mt" id="cph" style="display:none"><img alt=""></div>
      <textarea class="f mt" id="ci" rows="4" style="width:100%" placeholder="How to do it (one step per line, optional)"></textarea>
    </div><div>
      <div class="dim sm">Tap a muscle once = <span style="color:#ff4d4d">primary</span>, twice = <span style="color:#ffd166">secondary</span>, three times = off.</div>
      <div id="cmap" class="interactive"></div>
      <button class="btn pri mt" id="csave" style="width:100%">Save exercise</button>
    </div></div>`);
  const map = $('#cmap'); map.innerHTML = ANATOMY.svg();
  const paint = () => paintTargets(map, Object.keys(sel).filter(k => sel[k] === 'p'), Object.keys(sel).filter(k => sel[k] === 's'));
  map.onclick = e => { const m = e.target.closest('.mus'); if (!m) return; const k = m.dataset.m; sel[k] = !sel[k] ? 'p' : sel[k] === 'p' ? 's' : undefined; if (!sel[k]) delete sel[k]; paint(); };
  let photo = '';
  $('#cimg').onchange = ev => resizeImage(ev.target.files[0], 640, .8).then(d => { photo = d; $('#cph').style.display = 'block'; $('#cph img').src = d; });
  $('#csave').onclick = () => {
    const n = $('#cn').value.trim(), p = Object.keys(sel).filter(k => sel[k] === 'p');
    if (!n) return toast('GIVE IT A NAME'); if (!p.length) return toast('PICK AT LEAST ONE MUSCLE');
    S.custom.push({id: 'c_' + uid(), custom: true, n, e: $('#ce').value, l: $('#cl').value, c: $('#cc').value, m: $('#cm').value, f: '', p,
      s: Object.keys(sel).filter(k => sel[k] === 's'), i: $('#ci').value.split('\n').map(s => s.trim()).filter(Boolean), img: photo, im: photo ? 1 : 0});
    save(); closeModal(); initFilters(); RENDER.library(true); toast('EXERCISE SAVED');
  };
}
function resizeImage(file, max, q) {
  return new Promise((res, rej) => {
    if (!file) return rej();
    const im = new Image(); im.onload = () => {
      const c = document.createElement('canvas'), sc = Math.min(1, max / Math.max(im.width, im.height));
      c.width = Math.round(im.width * sc); c.height = Math.round(im.height * sc);
      c.getContext('2d').drawImage(im, 0, 0, c.width, c.height); URL.revokeObjectURL(im.src); res(c.toDataURL('image/jpeg', q));
    }; im.onerror = rej; im.src = URL.createObjectURL(file);
  });
}
