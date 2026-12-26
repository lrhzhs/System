'use strict';
/* ============================================================
   train.js — workouts, weekly plan, generator, live session, timers
   ============================================================ */
function newWorkout(name) { const w = {id: uid(), name, items: [], created: Date.now()}; S.workouts.push(w); save(); return w; }

RENDER.train = function renderTrain() {
  if (S.active) return renderActive();
  const F = fatigue(), k = todayKey(), ws = weekStart();
  const days = [1, 2, 3, 4, 5, 6, 0];
  const doneDays = new Set(S.sessions.filter(s => s.start >= ws).map(s => new Date(s.start).getDay()));
  $('#v-train').innerHTML = `
    <div class="panel pad hud"><div class="ttl">This week <span class="ct">${doneDays.size} done</span></div>
      <div class="week">${days.map(d => { const w = S.workouts.find(x => x.id === S.schedule[d]);
        return `<div class="day ${new Date().getDay() === d ? 'today' : ''} ${doneDays.has(d) ? 'done' : ''}" data-day="${d}"><span class="dn">${DOW[d]}${doneDays.has(d) ? ' ✓' : ''}</span><span class="dw">${w ? esc(w.name.replace(/ body/i, '')) : '<span class="dim">rest</span>'}</span></div>`; }).join('')}</div>
      <div class="dim sm" style="margin-top:8px">Tap a day to plan it. Home and reminders follow this plan.</div></div>
    <div class="actions mt">
      <button class="btn pri" id="genBtn">⚡ Generate</button><button class="btn" id="quickStart">▶ Free session</button>
      <button class="btn" id="newWorkout">＋ New workout</button><button class="btn" id="timerBtn">⏱ Interval timer</button>
    </div>
    <div class="row" style="margin-top:8px"><button class="btn sm ghost" id="toolsBtn">🧮 1RM &amp; plate calculator</button><span class="grow"></span><button class="btn sm ghost" id="progBtn">Build a program</button></div>
    <div class="ttl mt">Your workouts <span class="ct">${S.workouts.length}</span></div>
    <div class="wcards">${S.workouts.length ? S.workouts.map(w => {
      const {p, s} = workoutMuscles(w), r = readiness(p, F), lastS = S.sessions.filter(x => x.wid === w.id).pop();
      const dayNames = Object.keys(S.schedule).filter(d => S.schedule[d] === w.id).map(d => DOW[d]).join(' · ');
      const rc = fcol(100 - r);
      return `<div class="panel pad wcard"><span class="rdy" style="background:${rc};box-shadow:0 0 10px ${rc}"></span>${miniMap(p, s)}<div class="grow" style="min-width:0">
        <div class="row" style="flex-wrap:nowrap;align-items:flex-start"><h3 class="grow">${esc(w.name)}</h3><span class="pill" style="color:${rc}">${r}%</span></div>
        <div class="meta">${w.items.length} exercises · ${w.items.reduce((a, i) => a + (+i.sets || 0), 0)} sets${dayNames ? ' · ' + dayNames : ''}${lastS ? ' · last ' + fmtDate(lastS.start) : ''}</div>
        <div>${p.slice(0, 4).map(m => `<span class="tag tp">${ANATOMY.NAMES[m]}</span>`).join('')}${p.length > 4 ? `<span class="tag te">+${p.length - 4}</span>` : ''}</div>
        ${r < 60 ? `<div class="sm" style="color:${rc};margin-top:6px">Muscles still recovering</div>` : ''}
        <div class="row mt" style="gap:6px"><button class="btn pri sm" data-start="${w.id}" ${w.items.length ? '' : 'disabled'}>▶ Start</button>
          <button class="btn sm" data-edit="${w.id}">Edit</button><button class="btn sm ghost" data-addex="${w.id}">＋ Exercises</button></div></div></div>`;
    }).join('') : `<div class="empty">No workouts yet. Tap <b>⚡ Generate</b> or <b>+ New workout</b>.</div>`}</div>
`;
  $$('[data-day]').forEach(el => el.onclick = () => planDay(+el.dataset.day));
  $('#genBtn').onclick = () => openGenerator();
  $('#newWorkout').onclick = () => askNumber('Workout name', 'Upper body', n => editWorkout(newWorkout(n || 'Workout').id), {text: true});
  $('#quickStart').onclick = () => startSession(null, []);
  $('#timerBtn').onclick = openTimer;
  $('#toolsBtn').onclick = openTools;
  $('#progBtn').onclick = () => programDialog();
  $$('[data-start]', $('#v-train')).forEach(b => b.onclick = () => startSession(b.dataset.start));
  $$('[data-edit]').forEach(b => b.onclick = () => editWorkout(b.dataset.edit));
  $$('[data-addex]').forEach(b => b.onclick = () => { PICK = b.dataset.addex; go('library'); });
};

function planDay(d) {
  openModal(`${mhead(['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'][d])}
    <label class="opt ${!S.schedule[d] ? 'on' : ''}" data-w=""><b>Rest day</b><span>Recover. Quest: stretch or light cardio.</span></label>
    ${S.workouts.map(w => `<label class="opt ${S.schedule[d] === w.id ? 'on' : ''}" data-w="${w.id}"><b>${esc(w.name)}</b><span>${w.items.length} exercises</span></label>`).join('')}`);
  $$('.opt[data-w]').forEach(o => o.onclick = () => {
    if (o.dataset.w) S.schedule[d] = o.dataset.w; else delete S.schedule[d];
    save(); closeModal(); Native.scheduleReminders(); render();
  });
}
function programDialog() {
  openModal(`${mhead('Build a program')}
    <div class="sm">Creates a ${S.profile.days || 3}-day program for your goal (<b>${S.profile.goal}</b>), level and equipment, and puts it in your week. Change the inputs in ⚙ Settings → Profile.</div>
    <label class="chip mt"><input type="checkbox" id="pgKeep" checked> Keep my existing workouts</label>
    <div class="row mt"><span class="grow"></span><button class="btn" data-close>Cancel</button><button class="btn pri" id="pgGo">Build program</button></div>`);
  $('#pgGo').onclick = () => {
    const keep = $('#pgKeep').checked, pr = buildProgram();
    if (!keep) S.workouts = S.workouts.filter(w => S.sessions.some(s => s.wid === w.id) && !w.program);
    else S.workouts = S.workouts.filter(w => !w.program);
    S.workouts.push(...pr.workouts); S.schedule = pr.schedule; save(); closeModal(); Native.scheduleReminders();
    toast('PROGRAM READY · ' + pr.workouts.length + ' WORKOUTS'); render();
  };
}

/* ---------------- generator ---------------- */
function openGenerator(focus = 'auto', minutes = 60) {
  let seed = Math.random(), w = genWorkout({focus, minutes, seed});
  const draw = () => {
    const {p, s} = workoutMuscles(w);
    openModal(`${mhead('⚡ Generate workout')}
      <div class="formgrid"><label>Focus<select class="f" id="gFocus">${Object.entries(FOCUS_NAMES).map(([k, n]) => `<option value="${k}" ${k === focus ? 'selected' : ''}>${n}</option>`).join('')}</select></label>
        <label>Duration<select class="f" id="gMin">${[20, 30, 45, 60, 75, 90].map(m => `<option ${m === minutes ? 'selected' : ''} value="${m}">${m} min</option>`).join('')}</select></label></div>
      <div class="two mt"><div>
        <div class="dim sm mono" style="letter-spacing:.14em">${esc(w.name).toUpperCase()}</div>
        ${w.items.length ? w.items.map((it, i) => { const e = ex(it.ex); return `<div class="exline">${thumb(e)}<span class="nm">${esc(e.n)}<br><span class="dim sm">${it.sets} × ${it.reps} · ${e.p.map(m => ANATOMY.NAMES[m]).join(', ')}</span></span>
          <button class="ib" data-swap="${i}" title="Swap">⇄</button></div>`; }).join('') : '<div class="empty">Nothing fits — your muscles may need rest, or allow more equipment in Settings.</div>'}
        <div class="dim sm mt">Uses your equipment (${(S.profile.equipment || []).length} types), level and goal. Muscles that are tired are skipped.</div>
      </div><div><div id="gMap"></div></div></div>
      <div class="row mt"><button class="btn" id="gAgain">↻ Shuffle</button><span class="grow"></span><button class="btn" id="gSave">Save</button><button class="btn pri" id="gStart" ${w.items.length ? '' : 'disabled'}>Start now</button></div>`);
    const mp = $('#gMap'); mp.innerHTML = ANATOMY.svg(); paintTargets(mp, p, s);
    const regen = () => { focus = $('#gFocus').value; minutes = +$('#gMin').value; seed = Math.random(); w = genWorkout({focus, minutes, seed}); draw(); };
    $('#gFocus').onchange = regen; $('#gMin').onchange = regen; $('#gAgain').onclick = regen;
    $$('[data-swap]').forEach(b => b.onclick = () => {
      const i = +b.dataset.swap, alts = alternatives(w.items[i].ex, 12).filter(a => !w.items.some(x => x.ex === a.id));
      if (alts.length) { w.items[i] = Object.assign({ex: alts[Math.floor(Math.random() * Math.min(5, alts.length))].id}, prescription(ex(alts[0].id))); draw(); }
    });
    $('#gSave').onclick = () => { S.workouts.push(w); save(); closeModal(); toast('WORKOUT SAVED'); go('train'); };
    $('#gStart').onclick = () => { S.workouts.push(w); save(); closeModal(); startSession(w.id); };
  };
  draw();
}

/* ---------------- workout editor ---------------- */
function editWorkout(id) {
  const w = S.workouts.find(w => w.id === id); if (!w) return;
  const draw = () => {
    const {p, s} = workoutMuscles(w);
    openModal(`<div class="mhead"><input class="f grow" id="wn" value="${esc(w.name)}" style="font-size:17px"><button class="ib" data-close aria-label="Close">✕</button></div>
      <div class="two"><div>
        <div class="dim sm mono" style="letter-spacing:.14em">EXERCISES · SETS × REPS · REST</div>
        <div id="wit">${w.items.map((it, i) => { const e = ex(it.ex); return `<div class="exline">${thumb(e)}
          <span class="nm">${esc(e?.n || 'Missing exercise')}</span>
          <input class="f" type="number" min="1" value="${it.sets}" data-i="${i}" data-k="sets" aria-label="Sets">×
          <input class="f" type="number" min="1" value="${it.reps}" data-i="${i}" data-k="reps" aria-label="Reps">
          <select class="f" data-i="${i}" data-k="rest" style="width:70px;padding:5px" aria-label="Rest">${[0, 45, 60, 90, 120, 180, 240].map(r => `<option value="${r}" ${(+it.rest || 0) === r ? 'selected' : ''}>${r ? r + 's' : 'auto'}</option>`).join('')}</select>
          <button class="ib" data-up="${i}" title="Move up">↑</button><button class="ib" data-rm="${i}" title="Remove">✕</button></div>`; }).join('') || '<div class="empty">Empty — search below or browse the library.</div>'}</div>
        <input class="f mt" id="ws" placeholder="Search to add an exercise…" style="width:100%" autocomplete="off">
        <div class="results" id="wres" style="display:none"></div>
        <div class="row mt"><button class="btn" id="wbrowse">Browse library</button><span class="grow"></span><button class="btn sm" id="wdup">Duplicate</button><button class="btn warn sm" id="wdel">Delete</button></div>
      </div><div>
        <div class="dim sm mono" style="letter-spacing:.14em">MUSCLES THIS WORKOUT HITS</div>
        <div id="wmap"></div><div>${p.map(m => `<span class="tag tp">${ANATOMY.NAMES[m]}</span>`).join('')}${s.map(m => `<span class="tag ts">${ANATOMY.NAMES[m]}</span>`).join('')}</div>
        <button class="btn pri mt" style="width:100%" id="wsave">Save</button>
      </div></div>`);
    const mp = $('#wmap'); mp.innerHTML = ANATOMY.svg(); paintTargets(mp, p, s);
    $('#wn').oninput = e => { w.name = e.target.value || 'Workout'; save(); };
    $$('#wit [data-k]').forEach(inp => inp.onchange = () => { w.items[inp.dataset.i][inp.dataset.k] = Math.max(inp.dataset.k === 'rest' ? 0 : 1, +inp.value || 0); save(); });
    $$('[data-rm]').forEach(b => b.onclick = () => { w.items.splice(+b.dataset.rm, 1); save(); draw(); });
    $$('[data-up]').forEach(b => b.onclick = () => { const i = +b.dataset.up; if (i > 0) { [w.items[i - 1], w.items[i]] = [w.items[i], w.items[i - 1]]; save(); draw(); } });
    searchBox($('#ws'), $('#wres'), id => { w.items.push(Object.assign({ex: id}, prescription(ex(id)))); save(); draw(); $('#ws').focus(); });
    $('#wbrowse').onclick = () => { closeModal(); PICK = w.id; go('library'); };
    $('#wdup').onclick = () => { const c = JSON.parse(JSON.stringify(w)); c.id = uid(); c.name = w.name + ' (copy)'; delete c.program; S.workouts.push(c); save(); closeModal(); render(); toast('DUPLICATED'); };
    $('#wdel').onclick = () => askConfirm(`Delete "${esc(w.name)}"? Your logged history stays.`, () => {
      S.workouts = S.workouts.filter(x => x !== w); Object.keys(S.schedule).forEach(d => { if (S.schedule[d] === w.id) delete S.schedule[d]; }); save(); render();
    }, 'Delete');
    $('#wsave').onclick = () => { closeModal(); render(); toast('SAVED'); };
  };
  draw();
}
function searchBox(input, box, onPick) {
  input.oninput = () => {
    const q = input.value.trim().toLowerCase();
    if (q.length < 2) { box.style.display = 'none'; return; }
    const r = allEx().filter(e => (e.n + ' ' + e.p.join(' ') + ' ' + e.e).toLowerCase().replace(/_/g, ' ').includes(q)).sort((a, b) => popRank(a) - popRank(b)).slice(0, 30);
    box.style.display = 'block';
    box.innerHTML = r.map(e => `<div class="res" data-id="${esc(e.id)}">${thumb(e, 'thumb')}<span class="grow">${esc(e.n)}<br><span class="dim">${e.p.map(m => ANATOMY.NAMES[m]).join(', ')} · ${esc(e.e || '—')}</span></span>+</div>`).join('') || '<div class="res dim">Nothing found</div>';
    $$('.res[data-id]', box).forEach(el => el.onclick = () => onPick(el.dataset.id));
  };
}

/* ---------------- live session ---------------- */
function plannedSets(id, n, reps) {
  const e = ex(id), k = kindOf(e), sg = suggestion(id, reps), last = lastPerformance(id);
  const base = k === 'cardio' ? {reps: last ? last.sets[0].reps : 20, w: last ? last.sets[0].w : ''}
    : k === 'time' ? {reps: last ? last.sets[0].reps : reps || 30, w: last ? last.sets[0].w : ''}
    : {reps: sg ? sg.reps : reps, w: sg ? (sg.w || '') : ''};
  return Array.from({length: k === 'cardio' ? 1 : n}, () => ({id: uid(), ex: id, reps: base.reps, w: base.w, rpe: 8, done: false, t: 0, warm: false}));
}
function startSession(wid, exIds) {
  if (S.active) { toast('FINISH THE CURRENT SESSION FIRST'); go('train'); return; }
  const w = wid && S.workouts.find(w => w.id === wid);
  S.active = {id: uid(), wid: w ? w.id : null, name: w ? w.name : 'Free session', start: Date.now(), sets: [], order: [], notes: {}, rest: {}, restEnd: 0};
  if (w) w.items.forEach(it => { addToSession(it.ex, it.sets, it.reps, true); if (+it.rest) S.active.rest[it.ex] = +it.rest; });
  (exIds || []).forEach(id => addToSession(id, 3, 10, true));
  save(); Native.keepAwake(true); Native.vibrate('medium'); go('train'); toast('SESSION STARTED · GOOD LUCK');
}
function addToSession(id, n = 3, reps = 10, quiet) {
  const a = S.active; if (!a) return;
  if (!a.order.includes(id)) a.order.push(id);
  a.sets.push(...plannedSets(id, n, reps));
  save(); if (!quiet) { toast('ADDED'); render(); }
}
function renderSessionBar() {
  const a = S.active, el = $('#sessionBar');
  if (!a || VIEW === 'train') el.innerHTML = '';
  else el.innerHTML = `<div class="session-bar"><span class="timer" data-since="${a.start}"></span><span class="grow">${esc(a.name)} · ${a.sets.filter(s => s.done && !s.warm).length}/${a.sets.filter(s => !s.warm).length} sets</span>
    <button class="btn pri sm" onclick="go('train')">Open</button></div>`;
  renderRestBar(); tick();
}
function renderRestBar() {
  let rb = $('#restbar');
  const a = S.active;
  if (!a || !a.restEnd || Date.now() - a.restEnd > 6000) { if (rb) rb.remove(); return; }
  if (!rb) { rb = document.createElement('div'); rb.id = 'restbar'; rb.className = 'restbar'; document.body.appendChild(rb);
    rb.innerHTML = `<span class="t" id="restT"></span><span class="grow sm dim" id="restL">REST</span><button class="btn sm" data-rest="-15">−15</button><button class="btn sm" data-rest="15">+15</button><button class="btn sm pri" data-rest="0">Skip</button>`;
    $$('[data-rest]', rb).forEach(b => b.onclick = () => {
      const d = +b.dataset.rest; if (!d) { S.active.restEnd = 0; Native.cancel(7); } else { S.active.restEnd += d * 1000; scheduleRestNote(); }
      save(); renderRestBar(); tick();
    });
  }
}
function scheduleRestNote() { const a = S.active; if (!a || !a.restEnd) return; Native.cancel(7); if (NATIVE) Native.notifyAt(7, a.restEnd, 'Rest is over', 'Next set — let\'s go.'); }
function restFor(id) { const e = ex(id); return S.active.rest[id] || (e && e.m === 'c' && S.profile.goal === 'strength' ? Math.max(150, S.settings.rest) : S.settings.rest); }

function renderActive() {
  const a = S.active, u = unit(), F = fatigue();
  const box = $('#v-train');
  const work = a.sets.filter(x => !x.warm), wdone = work.filter(x => x.done).length;
  const nowId = a.order.find(id => a.sets.some(x => x.ex === id && !x.done));
  box.innerHTML = `<div class="session-bar"><div class="grow" style="min-width:0"><span class="timer" data-since="${a.start}"></span><div class="sm dim" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.name)} · ${wdone}/${work.length} sets</div></div>
      <button class="btn sm warn" id="sCancel">Discard</button><button class="btn pri sm" id="sFinish">✓ Finish</button>
      <span class="sprog"><i style="width:${work.length ? wdone / work.length * 100 : 0}%"></i></span></div>
    <div class="body-grid" style="margin-bottom:16px"><div>
      ${a.order.map(id => {
        const e = ex(id), k = kindOf(e), sets = a.sets.filter(s => s.ex === id), last = lastPerformance(id, a.start);
        const plannedReps = (S.workouts.find(w => w.id === a.wid)?.items.find(i => i.ex === id) || {}).reps;
        const sg = suggestion(id, plannedReps), cols = KIND_COLS[k];
        let wn = 0;
        const allDone = sets.length && sets.every(x => x.done), isNow = id === nowId;
        if (allDone && !(a.open || {})[id]) {   // finished: one line with what was done
          const ws = sets.filter(x => !x.warm), same = ws.every(x => x.reps === ws[0].reps && x.w === ws[0].w);
          const sum = k === 'reps' ? (same && ws.length ? `${ws.length} × ${ws[0].reps}${+ws[0].w ? ' @ ' + ws[0].w + ' ' + u : ''}` : ws.map(x => `${x.reps}×${+x.w || 0}`).join(', '))
            : ws.map(x => x.reps + (k === 'cardio' ? ' min' : ' s')).join(', ');
          return `<div class="panel sx folded complete" data-card="${esc(id)}" data-unfold="${esc(id)}"><div class="sx-head">${img(e) ? `<img src="${img(e)}" alt="">` : ''}
            <div class="grow" style="min-width:0"><b>${esc(e?.n || '?')}</b><div class="sum">✓ ${sum}${ws.some(x => x.pr) ? ' · ★ record' : ''}</div></div><span class="dim">▾</span></div></div>`;
        }
        return `<div class="panel pad sx ${allDone ? 'complete' : ''} ${isNow ? 'now' : ''}" data-card="${esc(id)}">
        <div class="sx-head">${img(e) ? `<img src="${img(e)}" alt="">` : ''}<div class="grow" style="min-width:0"><b data-info="${esc(id)}">${esc(e?.n || '?')}</b>${isNow ? '<span class="nowtag">NOW</span>' : ''}<br>
          ${(e?.p || []).map(m => `<span class="tag tp">${ANATOMY.NAMES[m]}</span>`).join('')}
          ${last ? `<div class="prev">Last: ${last.sets.map(x => k === 'reps' ? `${x.reps}×${+x.w || 0}` : `${x.reps}${k === 'cardio' ? ' min' : ' s'}`).join(', ')}${k === 'reps' ? ' ' + u : ''}</div>` : '<div class="prev">First time — find a weight you can do with good form.</div>'}
          ${sg && sg.w ? `<span class="sugg">🎯 ${sg.w} ${u} × ${sg.reps} · ${sg.why}</span>` : sg ? `<span class="sugg">🎯 ${sg.reps} reps · ${sg.why}</span>` : ''}</div>
          <button class="ib" data-rmex="${esc(id)}" title="Remove from session">✕</button></div>
        <table class="sets"><tr><th>SET</th><th>${cols[0]}</th><th>${cols[1] === 'W' ? u.toUpperCase() : cols[1]}</th><th>RPE</th><th></th></tr>
        ${sets.map(s => { if (!s.warm) wn++; return `<tr class="${s.done ? 'done' : ''} ${s.warm ? 'warm' : ''}"><td class="mono">${s.warm ? 'W' : wn}${s.pr ? '<span class="prtag">PR</span>' : ''}</td>
          <td><input class="f" type="number" inputmode="numeric" min="0" value="${s.reps}" data-s="${s.id}" data-k="reps"></td>
          <td><input class="f" type="number" inputmode="decimal" min="0" step="0.5" value="${s.w}" data-s="${s.id}" data-k="w" placeholder="0"></td>
          <td><select class="f" data-s="${s.id}" data-k="rpe">${[6, 7, 8, 9, 10].map(r => `<option ${+s.rpe === r ? 'selected' : ''}>${r}</option>`).join('')}</select></td>
          <td><button class="chk ${s.done ? 'on' : ''}" data-done="${s.id}" aria-label="Done">✓</button></td></tr>`; }).join('')}</table>
        <div class="sx-tools"><button class="btn sm" data-more="${esc(id)}">+ Set</button>
          ${k === 'reps' ? `<button class="btn sm ghost" data-warm="${esc(id)}">+ Warm-up</button>` : ''}
          <button class="btn sm ghost" data-swapx="${esc(id)}">⇄ Swap</button>
          ${k === 'reps' && e.e === 'barbell' ? `<button class="btn sm ghost" data-plates="${esc(id)}">Plates</button>` : ''}
          <button class="btn sm ghost" data-note="${esc(id)}">✎ Note</button></div>
        ${a.notes[id] !== undefined ? `<textarea class="f note-in" rows="2" data-notein="${esc(id)}" placeholder="Seat height, grip, how it felt…">${esc(a.notes[id])}</textarea>` : ''}
      </div>`; }).join('')}
      <div class="panel pad"><input class="f" id="sAdd" placeholder="+ Add an exercise to this session…" style="width:100%" autocomplete="off"><div class="results" id="sRes" style="display:none"></div></div>
    </div><div><div class="panel pad" style="position:sticky;top:70px">
      <div class="ttl">Live fatigue</div><div id="liveMap"></div>
      <div class="legend"><span>READY</span><div class="bar"></div><span>EXHAUSTED</span></div>
      <div class="dim sm" style="margin-top:6px">RPE = effort. 6 = could do 4 more reps · 8 = 2 left · 10 = nothing left. Tick ✓ after each set — the rest timer starts on its own.</div>
    </div></div></div>`;
  heatMap($('#liveMap'), F);
  const find = id => a.sets.find(s => s.id === id);
  $$('[data-s]', box).forEach(inp => inp.onchange = () => {
    const s = find(inp.dataset.s); s[inp.dataset.k] = inp.value === '' ? '' : +inp.value;
    // carry a changed weight/reps down to the following unfinished sets of the same exercise
    if (inp.dataset.k !== 'rpe' && !s.warm) a.sets.filter(o => o.ex === s.ex && !o.done && !o.warm && a.sets.indexOf(o) > a.sets.indexOf(s)).forEach(o => o[inp.dataset.k] = s[inp.dataset.k]);
    save(); if (s.done) { s.pr = !!checkPR(s); save(); } renderActive();
  });
  $$('[data-done]', box).forEach(b => b.onclick = () => toggleSet(find(b.dataset.done)));
  $$('[data-unfold]', box).forEach(c => c.onclick = () => { a.open = a.open || {}; a.open[c.dataset.unfold] = true; save(); renderActive(); });
  $$('[data-more]', box).forEach(b => b.onclick = () => {
    const id = b.dataset.more, prev = a.sets.filter(s => s.ex === id).pop();
    a.sets.splice(a.sets.lastIndexOf(prev) + 1, 0, {id: uid(), ex: id, reps: prev ? prev.reps : 10, w: prev ? prev.w : '', rpe: prev ? prev.rpe : 8, done: false, t: 0, warm: false});
    save(); renderActive();
  });
  $$('[data-warm]', box).forEach(b => b.onclick = () => {
    const id = b.dataset.warm, e = ex(id), first = a.sets.find(s => s.ex === id && !s.warm);
    const W = +(first && first.w) || (suggestion(id) || {}).w;
    if (!W) return toast('ENTER YOUR WORKING WEIGHT FIRST');
    a.sets = a.sets.filter(s => !(s.ex === id && s.warm && !s.done));
    const idx = a.sets.findIndex(s => s.ex === id && !s.warm);
    a.sets.splice(idx, 0, ...warmups(e, W).map(x => ({id: uid(), ex: id, reps: x.reps, w: x.w, rpe: 6, done: false, t: 0, warm: true})));
    save(); renderActive(); toast('WARM-UP SETS ADDED');
  });
  $$('[data-swapx]', box).forEach(b => b.onclick = () => swapDialog(b.dataset.swapx));
  $$('[data-plates]', box).forEach(b => b.onclick = () => { const s = a.sets.filter(x => x.ex === b.dataset.plates && !x.warm).find(x => !x.done) || a.sets.find(x => x.ex === b.dataset.plates); openTools('plates', +s.w || 60); });
  $$('[data-note]', box).forEach(b => b.onclick = () => { const id = b.dataset.note; if (a.notes[id] === undefined) a.notes[id] = ''; else if (!a.notes[id]) delete a.notes[id]; save(); renderActive(); });
  $$('[data-notein]', box).forEach(t => t.oninput = () => { a.notes[t.dataset.notein] = t.value; save(); });
  $$('[data-rmex]', box).forEach(b => b.onclick = () => askConfirm('Remove this exercise and its sets from the session?', () => {
    const id = b.dataset.rmex; a.order = a.order.filter(x => x !== id); a.sets = a.sets.filter(s => s.ex !== id); save(); renderActive();
  }, 'Remove'));
  $$('[data-info]', box).forEach(b => b.onclick = () => showExercise(b.dataset.info));
  searchBox($('#sAdd'), $('#sRes'), id => { addToSession(id, 3, 10, true); renderActive(); });
  $('#sCancel').onclick = () => askConfirm('Discard this session? Nothing from it will be saved.', () => { S.active = null; save(); Native.keepAwake(false); Native.cancel(7); render(); }, 'Discard');
  $('#sFinish').onclick = finishSession;
  renderRestBar(); tick();
}
function toggleSet(s) {
  const a = S.active;
  s.done = !s.done; s.t = s.done ? Date.now() : 0; s.pr = false;
  const finishedNow = s.done && a.sets.filter(x => x.ex === s.ex).every(x => x.done);
  if (!s.done && a.open) delete a.open[s.ex];
  if (s.done) {
    const pr = checkPR(s);
    if (pr) { s.pr = true; Native.vibrate('heavy'); Native.beep(880, 90, 2); toast('★ NEW RECORD · ' + pr.toUpperCase() + ' · +25 XP'); }
    else Native.vibrate('medium');
    const remaining = a.sets.some(o => !o.done && o !== s);
    if (remaining && !s.warm) { a.restEnd = Date.now() + restFor(s.ex) * 1000; scheduleRestNote(); }
    else if (s.warm) { a.restEnd = Date.now() + 45000; scheduleRestNote(); }
  }
  save(); renderActive();
  if (finishedNow) { const next = a.order.find(id => a.sets.some(x => x.ex === id && !x.done)); const el = next && $(`[data-card="${CSS.escape(next)}"]`);
    if (el) setTimeout(() => el.scrollIntoView({behavior: 'smooth', block: 'start'}), 250); }
}
function swapDialog(id) {
  const alts = alternatives(id, 12);
  openModal(`${mhead('Swap ' + esc(ex(id).n))}<div class="dim sm">Same main muscle, equipment you have. Unfinished sets move to the new exercise.</div>
    ${alts.map(o => `<div class="exline" data-to="${esc(o.id)}" style="cursor:pointer">${thumb(o)}<span class="nm">${esc(o.n)}<br><span class="dim sm">${esc(o.e || '—')} · ${LEVEL[o.l]}</span></span></div>`).join('') || '<div class="empty">No alternatives found.</div>'}`);
  $$('[data-to]').forEach(r => r.onclick = () => {
    const a = S.active, to = r.dataset.to, sg = suggestion(to);
    a.sets.forEach(s => { if (s.ex === id && !s.done) { s.ex = to; s.w = sg && sg.w ? sg.w : ''; if (s.warm) s.warm = false; } });
    const i = a.order.indexOf(id);
    if (a.sets.some(s => s.ex === id)) a.order.splice(i + 1, 0, to); else a.order[i] = to;
    a.order = [...new Set(a.order)]; save(); closeModal(); renderActive(); toast('SWAPPED');
  });
}
function finishSession() {
  const a = S.active; if (!a) return;
  const done = a.sets.filter(s => s.done);
  if (!done.length) return askConfirm('No sets are ticked ✓. Discard the session?', () => { S.active = null; save(); Native.keepAwake(false); render(); }, 'Discard');
  const before = xpInfo().xp;
  const sess = {id: a.id, wid: a.wid, name: a.name, start: a.start, end: Date.now(), sets: done, notes: Object.fromEntries(Object.entries(a.notes).filter(([, v]) => v))};
  S.sessions.push(sess); S.active = null; save();
  Native.keepAwake(false); Native.cancel(7); Native.vibrate('done');
  const gained = xpInfo().xp - before, prs = done.filter(s => s.pr), vol = sessVolume(sess);
  const p = [...new Set(done.flatMap(s => ex(s.ex)?.p || []))], sec = [...new Set(done.flatMap(s => ex(s.ex)?.s || []))].filter(m => !p.includes(m));
  openModal(`<div style="text-align:center"><div class="sys-word">[ QUEST COMPLETE ]</div><h2 style="margin:6px 0;color:#fff;letter-spacing:.1em">${esc(sess.name)}</h2>
    <div class="mono" style="color:var(--gold);font-size:22px;text-shadow:0 0 14px rgba(255,209,102,.5)">+${gained} XP</div></div>
    <div class="kpis"><div class="kpi"><div class="v">${Math.max(1, Math.round((sess.end - sess.start) / 60e3))}</div><div class="k">MINUTES</div></div>
      <div class="kpi"><div class="v">${done.filter(s => !s.warm).length}</div><div class="k">SETS</div></div>
      <div class="kpi"><div class="v">${vol >= 1000 ? round(vol / 1000, 1) + 'k' : fmtNum(vol)}</div><div class="k">${unit().toUpperCase()} LIFTED</div></div></div>
    ${prs.length ? `<div class="ttl mt">★ New records</div>${prs.map(s => `<div class="sm">${esc(ex(s.ex).n)} — ${s.reps} × ${s.w || 0} ${unit()}</div>`).join('')}` : ''}
    <div class="two mt"><div id="finMap"></div><div>
      <div class="dim sm mono" style="letter-spacing:.14em">HOW DID IT FEEL?</div>
      <div class="row mt" id="feel">${['😫', '😕', '🙂', '💪', '🔥'].map((f, i) => `<button class="btn sm" data-feel="${i + 1}" style="font-size:18px">${f}</button>`).join('')}</div>
      <textarea class="f mt" id="finNote" rows="3" style="width:100%" placeholder="Notes for next time (optional)"></textarea>
      <button class="btn pri mt" id="finOk" style="width:100%">Done</button></div></div>`);
  const mp = $('#finMap'); mp.innerHTML = ANATOMY.svg(); paintTargets(mp, p, sec);
  $$('[data-feel]').forEach(b => b.onclick = () => { sess.feel = +b.dataset.feel; $$('[data-feel]').forEach(x => x.classList.toggle('pri', x === b)); save(); });
  const close = () => { const n = $('#finNote'); if (n && n.value.trim()) { sess.note = n.value.trim(); save(); } };
  openModal.onClose = () => { close(); go('home'); };
  $('#finOk').onclick = () => closeModal();
}

/* ---------------- timers & tools ---------------- */
let TIMER = null;
function openTimer() {
  const presets = {tabata: {work: 20, rest: 10, rounds: 8, n: 'Tabata'}, emom: {work: 60, rest: 0, rounds: 10, n: 'EMOM'}, hiit: {work: 40, rest: 20, rounds: 10, n: 'HIIT 40/20'}, custom: {work: 45, rest: 15, rounds: 6, n: 'Custom'}};
  let cfg = Object.assign({}, presets.tabata);
  const setup = () => {
    openModal(`${mhead('⏱ Interval timer')}
      <div class="chips">${Object.entries(presets).map(([k, p]) => `<button class="btn sm ${p.n === cfg.n ? 'pri' : ''}" data-pre="${k}">${p.n}</button>`).join('')}</div>
      <div class="formgrid"><label>Work (sec)<input class="f" id="tw" type="number" value="${cfg.work}"></label><label>Rest (sec)<input class="f" id="tr" type="number" value="${cfg.rest}"></label>
        <label>Rounds<input class="f" id="tn" type="number" value="${cfg.rounds}"></label><label>Total<input class="f" disabled value="${Math.round((cfg.work + cfg.rest) * cfg.rounds / 60 * 10) / 10} min"></label></div>
      <button class="btn pri mt" id="tGo" style="width:100%">Start</button>
      <div class="dim sm mt">Beeps on the last 3 seconds and at every switch. The screen stays on while it runs.</div>`);
    $$('[data-pre]').forEach(b => b.onclick = () => { cfg = Object.assign({}, presets[b.dataset.pre]); setup(); });
    $('#tGo').onclick = () => { cfg.work = +$('#tw').value || 20; cfg.rest = +$('#tr').value || 0; cfg.rounds = +$('#tn').value || 1; run(); };
  };
  const run = () => {
    const phases = [{p: 'prep', d: 10}]; for (let i = 0; i < cfg.rounds; i++) { phases.push({p: 'work', d: cfg.work, r: i + 1}); if (cfg.rest && i < cfg.rounds - 1) phases.push({p: 'rest', d: cfg.rest, r: i + 1}); }
    let idx = 0, end = Date.now() + phases[0].d * 1000, paused = 0, lastSec = -1;
    openModal(`${mhead(esc(cfg.n))}<div class="phase" id="tPh"></div><div class="bigtime" id="tT"></div><div class="mono center dim" id="tR" style="text-align:center;margin-top:8px"></div>
      <div class="row mt" style="justify-content:center"><button class="btn" id="tPause">Pause</button><button class="btn warn" data-close>Stop</button></div>`);
    Native.keepAwake(true);
    const step = () => {
      const now = paused || Date.now(); let left = Math.ceil((end - now) / 1000);
      if (left <= 0 && !paused) {
        idx++;
        if (idx >= phases.length) { Native.beep(660, 600, 1); Native.vibrate('done'); clearInterval(TIMER); $('#tPh').textContent = 'DONE'; $('#tPh').className = 'phase rest'; $('#tT').textContent = '✓'; return; }
        end = Date.now() + phases[idx].d * 1000; left = phases[idx].d; Native.beep(phases[idx].p === 'work' ? 990 : 520, 300, 1); Native.vibrate('heavy');
      } else if (left <= 3 && left !== lastSec && !paused) Native.beep(740, 90, 1);
      lastSec = left;
      const ph = phases[idx];
      $('#tPh').textContent = {prep: 'GET READY', work: 'WORK', rest: 'REST'}[ph.p]; $('#tPh').className = 'phase ' + ph.p;
      $('#tT').textContent = Math.floor(left / 60) + ':' + pad2(left % 60);
      $('#tR').textContent = ph.r ? `ROUND ${ph.r} / ${cfg.rounds}` : '';
    };
    clearInterval(TIMER); TIMER = setInterval(() => { if (!$('#tT')) return clearInterval(TIMER); step(); }, 200); step();
    $('#tPause').onclick = () => { if (paused) { end += Date.now() - paused; paused = 0; $('#tPause').textContent = 'Pause'; } else { paused = Date.now(); $('#tPause').textContent = 'Resume'; } };
    openModal.onClose = () => { clearInterval(TIMER); if (!S.active) Native.keepAwake(false); };
  };
  setup();
}
function openTools(tab = 'orm', val = 60) {
  const u = unit();
  openModal(`${mhead('🧮 Tools')}<div class="subtabs"><button data-t="orm" class="${tab === 'orm' ? 'on' : ''}">1RM CALCULATOR</button><button data-t="plates" class="${tab === 'plates' ? 'on' : ''}">PLATES</button></div><div id="toolBody"></div>`);
  $$('.subtabs [data-t]').forEach(b => b.onclick = () => openTools(b.dataset.t, val));
  const tb = $('#toolBody');
  if (tab === 'orm') {
    tb.innerHTML = `<div class="formgrid"><label>Weight (${u})<input class="f" id="ow" type="number" inputmode="decimal" value="${val}"></label><label>Reps<input class="f" id="or" type="number" inputmode="numeric" value="5"></label></div><div id="oOut" class="mt"></div>`;
    const calc = () => {
      const w = +$('#ow').value || 0, r = clamp(+$('#or').value || 1, 1, 15), one = r === 1 ? w : w * (1 + r / 30);
      $('#oOut').innerHTML = `<div class="kpi"><div class="v">${round(one, 1)} ${u}</div><div class="k">ESTIMATED 1RM (EPLEY)</div></div>
        <table class="mtable mt"><tr><th>% 1RM</th><th>${u}</th><th>≈ reps</th></tr>${[100, 95, 90, 85, 80, 75, 70, 65, 60].map(p => `<tr><td>${p}%</td><td>${round(one * p / 100 / increment({e: 'barbell'})) * increment({e: 'barbell'})}</td><td>${p === 100 ? 1 : Math.round(30 * (100 / p - 1))}</td></tr>`).join('')}</table>`;
    };
    $('#ow').oninput = calc; $('#or').oninput = calc; calc();
  } else {
    tb.innerHTML = `<div class="formgrid"><label>Total weight (${u})<input class="f" id="pw" type="number" inputmode="decimal" value="${val}"></label><label>Bar (${u})<input class="f" id="pb" type="number" value="${S.settings.bar}"></label></div><div id="pOut" class="mt"></div>`;
    const calc = () => {
      const r = plates(+$('#pw').value || 0, +$('#pb').value || 0);
      $('#pOut').innerHTML = !r ? '<div class="empty">Less than the bar.</div>' : `<div class="dim sm mono" style="letter-spacing:.14em">EACH SIDE</div>
        <div class="row mt" style="align-items:center;gap:3px;flex-wrap:nowrap;overflow-x:auto">${r.plates.length ? r.plates.map(p => `<span style="display:inline-flex;align-items:center;justify-content:center;width:${16 + p}px;height:${44 + p * 3}px;max-height:130px;background:${{25: '#ff4d4d', 20: '#5eb8ff', 15: '#ffd166', 10: '#2ecc71', 45: '#5eb8ff', 35: '#ffd166'}[p] || '#cfe3ff'};color:#04060e;font:600 11px var(--fm)">${p}</span>`).join('') : '<span class="dim">bar only</span>'}</div>
        <div class="mono mt">${r.plates.join(' + ') || '—'} ${r.left ? `<span class="down">(${r.left} ${u} can't be loaded)</span>` : ''}</div>`;
    };
    $('#pw').oninput = calc; $('#pb').oninput = calc; calc();
  }
}

function tick() {
  $$('.timer[data-since]').forEach(t => { const s = Math.floor((Date.now() - +t.dataset.since) / 1000);
    t.textContent = `${Math.floor(s / 3600) ? Math.floor(s / 3600) + ':' : ''}${pad2(Math.floor(s / 60) % 60)}:${pad2(s % 60)}`; });
  const a = S.active, rt = $('#restT');
  if (a && a.restEnd && rt) {
    const left = Math.ceil((a.restEnd - Date.now()) / 1000);
    if (left > 0) { rt.textContent = `${Math.floor(left / 60)}:${pad2(left % 60)}`; $('#restbar').classList.remove('over'); $('#restL').textContent = 'REST'; if (left <= 3 && left !== tick.last) Native.beep(740, 80, 1); }
    else {
      rt.textContent = 'GO'; $('#restbar').classList.add('over'); $('#restL').textContent = 'NEXT SET';
      if (!tick.rang || tick.rang !== a.restEnd) { tick.rang = a.restEnd; Native.beep(990, 260, 2); Native.vibrate('heavy'); }
      if (left < -6) renderRestBar();
    }
    tick.last = left;
  } else if (!a || !a.restEnd) { const rb = $('#restbar'); if (rb) rb.remove(); }
}
