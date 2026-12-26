'use strict';
/* ============================================================
   progress.js — overview, records, body & photos, history, awards
   ============================================================ */
let PTAB = 'overview';
RENDER.progress = function renderProgress() {
  const tabs = [['overview', 'OVERVIEW'], ['records', 'RECORDS'], ['body', 'BODY'], ['history', 'HISTORY'], ['awards', 'AWARDS']];
  $('#v-progress').innerHTML = `<div class="subtabs">${tabs.map(([k, n]) => `<button data-pt="${k}" class="${PTAB === k ? 'on' : ''}">${n}</button>`).join('')}</div><div id="ptBody"></div>`;
  $$('[data-pt]').forEach(b => b.onclick = () => { PTAB = b.dataset.pt; RENDER.progress(); });
  const on = $('[data-pt].on'); if (on) on.scrollIntoView({block: 'nearest', inline: 'nearest'});
  ({overview: pOverview, records: pRecords, body: pBody, history: pHistory, awards: pAwards})[PTAB]($('#ptBody'));
};

function pOverview(el) {
  const now = Date.now(), m0 = new Date(); m0.setDate(1); m0.setHours(0, 0, 0, 0);
  const month = S.sessions.filter(s => s.start >= m0.getTime());
  const prsM = month.reduce((a, s) => a + s.sets.filter(x => x.pr).length, 0);
  const avgMin = month.length ? Math.round(month.reduce((a, s) => a + ((s.end || s.start) - s.start), 0) / month.length / 60e3) : 0;
  const R = records(), top = Object.entries(R).filter(([id, r]) => r.hist.length > 0 && ex(id)).sort((a, b) => b[1].n - a[1].n).slice(0, 25);
  el.innerHTML = `<div class="stats">${[[month.length, 'SESSIONS · MONTH'], [fmtNum(month.reduce((a, s) => a + sessVolume(s), 0)), unit().toUpperCase() + ' · MONTH'], [prsM, 'RECORDS · MONTH'], [avgMin, 'AVG MINUTES']]
      .map(([v, k]) => `<div class="panel stat"><div class="v">${v}</div><div class="k">${k}</div></div>`).join('')}</div>
    <div class="body-grid"><div class="col">
      <div class="panel pad"><div class="ttl">Training calendar · 20 weeks</div><div class="cal" id="cal"></div>
        <div class="legend"><span>LESS</span><i class="dot" style="background:rgba(255,255,255,.08)"></i><i class="dot" style="background:rgba(94,184,255,.35)"></i><i class="dot" style="background:rgba(94,184,255,.6)"></i><i class="dot" style="background:#7fc2ff"></i><span>MORE</span></div></div>
      <div class="panel pad"><div class="ttl">Weekly volume · ${unit()}</div><div id="volChart"></div></div>
      <div class="panel pad"><div class="ttl">Exercise progress</div>
        ${top.length ? `<select class="f" id="exSel" style="width:100%">${top.map(([id]) => `<option value="${esc(id)}">${esc(ex(id).n)}</option>`).join('')}</select><div id="exProg" class="mt"></div>
          <div class="dim sm">Best estimated 1RM per session (Epley). For holds and cardio: longest duration.</div>` : '<div class="empty">Log a few sessions to see your strength curve.</div>'}</div>
    </div><div class="col">
      <div class="panel pad"><div class="ttl">Muscle balance · last 7 days</div><div class="bars" id="bal"></div></div>
      <div class="panel pad"><div class="ttl">XP · last 14 days</div><div id="xpChart"></div></div>
    </div></div>`;
  // calendar heatmap
  const per = {}; S.sessions.forEach(s => { const k = dkey(s.start); per[k] = (per[k] || 0) + s.sets.filter(x => !x.warm).length; });
  const start = weekStart(now) - 19 * 7 * DAY, cells = [];
  for (let t = start; t < weekStart(now) + 7 * DAY; t += DAY) {
    const k = dkey(t + 2 * H), n = per[k] || 0;
    cells.push(`<i class="${n ? n < 10 ? 'l1' : n < 20 ? 'l2' : 'l3' : ''} ${k === todayKey() ? 'now' : ''}" title="${fmtDate(t + 2 * H)}: ${n} sets"></i>`);
  }
  $('#cal').innerHTML = cells.join('');
  // weekly volume
  const vb = []; for (let i = 11; i >= 0; i--) { const a = weekStart(now) - i * 7 * DAY, b = a + 7 * DAY; vb.push({label: fmtDate(a, {day: 'numeric', month: 'numeric'}), v: S.sessions.filter(s => s.start >= a && s.start < b).reduce((x, s) => x + sessVolume(s), 0), hi: i === 0}); }
  chart($('#volChart'), () => barChart($('#volChart'), vb));
  // exercise progress
  if (top.length) { const draw = () => { const r = R[$('#exSel').value]; const e = $('#exProg'); chart(e, () => lineChart(e, r.hist, {h: 170, empty: 'Needs two sessions.'})); }; $('#exSel').onchange = draw; draw(); }
  // balance
  const W = weekSets();
  $('#bal').innerHTML = ANATOMY.ALL.slice().sort((a, b) => (W[b] || 0) - (W[a] || 0)).map(m => `<div class="b"><span>${ANATOMY.NAMES[m]}</span>
    <div class="meter" style="position:relative"><i style="width:${clamp((W[m] || 0) / 25 * 100, 0, 100)}%;background:${volCol(W[m] || 0)}"></i></div><span class="mono">${round(W[m] || 0, 1)}</span></div>`).join('')
    + '<div class="dim sm mt">10–20 hard sets per muscle per week is a common target for growth. Secondary muscles count as half.</div>';
  const xb = [], by = xpInfo().byDay; for (let i = 13; i >= 0; i--) { const k = addDays(todayKey(), -i); xb.push({label: k.slice(8), v: by[k] || 0, hi: !i}); }
  chart($('#xpChart'), () => barChart($('#xpChart'), xb, {h: 120}));
}

function pRecords(el) {
  const R = records(), u = unit();
  const list = Object.entries(R).filter(([id]) => ex(id)).sort((a, b) => b[1].last - a[1].last);
  el.innerHTML = `<div class="panel pad"><div class="ttl">Personal records · ${list.length} exercises</div>
    <input class="f" id="recQ" placeholder="Filter…" style="width:100%;margin-bottom:6px">
    <div id="recList">${list.map(([id, r]) => { const e = ex(id), k = kindOf(e);
      return `<div class="rec" data-ex="${esc(id)}" data-n="${esc(e.n.toLowerCase())}">${thumb(e)}<div class="grow" style="min-width:0"><b style="font-size:14px">${esc(e.n)}</b>
        <div class="dim sm">${r.n} sets · last ${fmtDate(r.last)}${k === 'reps' && r.w ? ` · heaviest ${r.w} × ${r.wReps}` : ''}</div></div>
        <div class="big">${k === 'reps' ? (r.e1rm ? round(r.e1rm, 1) + `<span class="dim sm"> ${u}</span><div class="dim sm" style="font-size:10px">EST. 1RM</div>` : r.reps + '<div class="dim sm" style="font-size:10px">MAX REPS</div>')
          : k === 'cardio' ? r.dur + '<span class="dim sm"> min</span>' : r.reps + '<span class="dim sm"> s</span>'}</div></div>`; }).join('') || '<div class="empty">No records yet. Every finished set counts.</div>'}</div></div>`;
  $('#recQ').oninput = e => { const q = e.target.value.toLowerCase(); $$('#recList .rec').forEach(r => r.style.display = r.dataset.n.includes(q) ? '' : 'none'); };
  $$('#recList [data-ex]').forEach(r => r.onclick = () => showExercise(r.dataset.ex));
}

/* ---------------- body: weight, measurements, photos ---------------- */
const MEAS = [['w', 'Weight', () => unit()], ['fat', 'Body fat', () => '%'], ['waist', 'Waist', () => 'cm'], ['chest', 'Chest', () => 'cm'], ['arm', 'Arm', () => 'cm'], ['thigh', 'Thigh', () => 'cm'], ['hips', 'Hips', () => 'cm']];
function pBody(el) {
  const rows = S.body.slice().sort((a, b) => a.d < b.d ? -1 : 1);
  const first = k => rows.find(r => r[k]), last = k => rows.slice().reverse().find(r => r[k]);
  const wpts = rows.filter(r => r.w).map(r => ({t: dparse(r.d), v: +r.w}));
  const avg = wpts.map((p, i) => { const win = wpts.filter(q => q.t <= p.t && q.t > p.t - 7 * DAY); return {t: p.t, v: win.reduce((a, q) => a + q.v, 0) / win.length}; });
  el.innerHTML = `<div class="body-grid"><div class="col">
      <div class="panel pad"><div class="ttl">Bodyweight</div><div id="bwChart"></div><div class="dim sm">Dashed line = 7-day average (smooths out water swings).</div></div>
      <div class="panel pad"><div class="ttl">Measurements</div>
        <table class="mtable"><tr><th></th><th>START</th><th>NOW</th><th>CHANGE</th></tr>
        ${MEAS.map(([k, n, u]) => { const a = first(k), b = last(k); if (!a) return ''; const d = round(b[k] - a[k], 1);
          return `<tr><td>${n}</td><td>${a[k]} ${u()}</td><td>${b[k]} ${u()}</td><td class="${d < 0 ? 'down' : d > 0 ? 'up' : ''}">${d > 0 ? '+' : ''}${d}</td></tr>`; }).join('') || '<tr><td colspan="4" class="dim">Nothing logged yet.</td></tr>'}</table>
        <button class="btn pri mt" id="measAdd">+ Log measurements</button></div>
    </div><div class="col">
      <div class="panel pad"><div class="ttl">Progress photos</div>
        <div class="row" style="margin-bottom:8px"><label class="btn pri sm" style="display:inline-flex;align-items:center">+ Add photo<input type="file" id="phIn" accept="image/*" hidden></label>
          <button class="btn sm" id="phCmp">Compare 2</button><span class="dim sm">Stored only on this device.</span></div>
        <div class="photos" id="phGrid"></div></div>
      <div class="panel pad"><div class="ttl">Log</div><div id="bodyLog">${rows.slice().reverse().slice(0, 30).map(r => `<div class="row sm" style="padding:4px 0;border-bottom:1px solid var(--line2)">
        <span class="mono dim">${fmtDate(dparse(r.d), {day: 'numeric', month: 'short', year: '2-digit'})}</span><span class="grow">${MEAS.filter(([k]) => r[k]).map(([k, n, u]) => `${n.toLowerCase()} ${r[k]}${u()}`).join(' · ')}</span>
        <button class="ib" data-delb="${r.d}" aria-label="Delete">✕</button></div>`).join('') || '<div class="dim sm">Empty.</div>'}</div></div>
    </div></div>`;
  const bc = $('#bwChart'); chart(bc, () => lineChart(bc, wpts, {avg, empty: 'Log your weight on the Home screen.'}));
  $('#measAdd').onclick = measDialog;
  $$('[data-delb]').forEach(b => b.onclick = () => askConfirm('Delete this entry?', () => { S.body = S.body.filter(r => r.d !== b.dataset.delb); save(); render(); }, 'Delete'));
  $('#phIn').onchange = ev => resizeImage(ev.target.files[0], 1000, .8).then(async d => { const id = uid(); await Photos.put(id, d); S.photos.push({id, d: todayKey()}); save(); toast('PHOTO SAVED'); render(); }).catch(() => toast('COULD NOT READ PHOTO'));
  let sel = [];
  const grid = $('#phGrid');
  grid.innerHTML = S.photos.slice().reverse().map(p => `<div class="ph2" data-ph="${p.id}"><img alt=""><span>${fmtDate(dparse(p.d), {day: 'numeric', month: 'short', year: '2-digit'})}</span></div>`).join('') || '<div class="dim sm">No photos yet. Same light, same pose, every 2–4 weeks.</div>';
  $$('[data-ph]', grid).forEach(async el2 => { const d = await Photos.get(el2.dataset.ph); if (d) el2.querySelector('img').src = d; });
  $$('[data-ph]', grid).forEach(el2 => el2.onclick = () => {
    if ($('#phCmp').classList.contains('pri')) { const id = el2.dataset.ph; sel = sel.includes(id) ? sel.filter(x => x !== id) : sel.concat(id).slice(-2); $$('[data-ph]', grid).forEach(x => x.classList.toggle('sel', sel.includes(x.dataset.ph)));
      if (sel.length === 2) comparePhotos(sel); return; }
    viewPhoto(el2.dataset.ph);
  });
  $('#phCmp').onclick = () => { $('#phCmp').classList.toggle('pri'); sel = []; $$('[data-ph]', grid).forEach(x => x.classList.remove('sel')); if ($('#phCmp').classList.contains('pri')) toast('TAP TWO PHOTOS'); };
}
function measDialog() {
  const k = todayKey(), cur = S.body.find(b => b.d === k) || {};
  openModal(`${mhead('Measurements')}<div class="formgrid">
    <label>Date<input class="f" id="md" type="date" value="${k}"></label>
    ${MEAS.map(([key, n, u]) => `<label>${n} (${u()})<input class="f" data-m="${key}" type="number" inputmode="decimal" step="0.1" value="${cur[key] || ''}"></label>`).join('')}</div>
    <div class="dim sm mt">Measure in the morning, relaxed, same spot each time. Leave fields empty that you don't track.</div>
    <div class="row mt"><span class="grow"></span><button class="btn" data-close>Cancel</button><button class="btn pri" id="mOk">Save</button></div>`);
  $('#mOk').onclick = () => {
    const d = $('#md').value || k; let e = S.body.find(b => b.d === d); if (!e) { e = {d}; S.body.push(e); }
    $$('[data-m]').forEach(i => { if (i.value !== '') e[i.dataset.m] = +i.value; });
    save(); closeModal(); toast('SAVED'); render();
  };
}
async function viewPhoto(id) {
  const p = S.photos.find(x => x.id === id), d = await Photos.get(id);
  openModal(`${mhead(fmtDate(dparse(p.d), {day: 'numeric', month: 'long', year: 'numeric'}))}<img src="${d}" style="width:100%" alt="">
    <div class="row mt"><span class="grow"></span><button class="btn warn sm" id="phDel">Delete photo</button></div>`);
  $('#phDel').onclick = () => askConfirm('Delete this photo for good?', async () => { await Photos.del(id); S.photos = S.photos.filter(x => x.id !== id); save(); render(); }, 'Delete');
}
async function comparePhotos(ids) {
  const ps = ids.map(id => S.photos.find(x => x.id === id)).sort((a, b) => a.d < b.d ? -1 : 1);
  const ds = await Promise.all(ps.map(p => Photos.get(p.id)));
  const days = Math.round((dparse(ps[1].d) - dparse(ps[0].d)) / DAY);
  openModal(`${mhead('Before · after')}<div class="cmp">${ps.map((p, i) => `<div><img src="${ds[i]}" alt=""><div class="mono sm dim">${fmtDate(dparse(p.d), {day: 'numeric', month: 'short', year: 'numeric'})}</div></div>`).join('')}</div>
    <div class="mono mt" style="text-align:center;color:var(--gold)">${days} DAYS APART</div>`);
}
/* photos live in IndexedDB (too big for localStorage) */
const Photos = {
  _db: null,
  open() { return this._db || (this._db = new Promise((res, rej) => { const r = indexedDB.open('training', 1); r.onupgradeneeded = () => r.result.createObjectStore('photos'); r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); })); },
  async tx(mode, fn) { const db = await this.open(); return new Promise((res, rej) => { const t = db.transaction('photos', mode), st = t.objectStore('photos'), q = fn(st); t.oncomplete = () => res(q && q.result); t.onerror = () => rej(t.error); }); },
  put(id, data) { return this.tx('readwrite', s => s.put(data, id)); },
  get(id) { return this.tx('readonly', s => s.get(id)); },
  del(id) { return this.tx('readwrite', s => s.delete(id)); },
};

/* ---------------- history (editable) ---------------- */
function pHistory(el) {
  const u = unit();
  el.innerHTML = `<div class="panel pad"><div class="ttl">Sessions · ${S.sessions.length}</div>${S.sessions.length ? S.sessions.slice().reverse().slice(0, 100).map(s => {
    const p = [...new Set(s.sets.flatMap(x => ex(x.ex)?.p || []))], sec = [...new Set(s.sets.flatMap(x => ex(x.ex)?.s || []))].filter(m => !p.includes(m));
    const prs = s.sets.filter(x => x.pr).length;
    return `<div class="hitem">${miniMap(p, sec)}<div class="grow" style="min-width:0">
      <h4>${esc(s.name)} ${s.feel ? ['😫', '😕', '🙂', '💪', '🔥'][s.feel - 1] : ''}${s.ff ? ' <span class="tag" style="background:rgba(46,204,113,.15);color:#6fd3a0">🌲 FocusForest</span>' : ''}</h4>
      <div class="sm dim">${new Date(s.start).toLocaleString([], {weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit'})}
        · ${Math.max(1, Math.round(((s.end || s.start) - s.start) / 60e3))} min · ${s.sets.filter(x => !x.warm).length} sets · ${fmtNum(sessVolume(s))} ${u}${prs ? ` · <span style="color:var(--gold)">${prs} ★</span>` : ''}</div>
      ${s.note ? `<div class="sm" style="margin-top:3px">“${esc(s.note)}”</div>` : ''}
      ${s.est ? '<div class="sm" style="color:var(--gold);margin-top:3px">Sets estimated from your plan — tap View / edit to enter what you really did.</div>' : ''}
      ${s.source === 'focusforest' && !s.sets.length ? `<div class="sm dim" style="margin-top:3px">Time only (“${esc(s.ff.task)}”). Add exercises with View / edit, or name the FocusForest task like one of your workouts.</div>` : ''}
      <div class="row mt"><button class="btn sm" data-edits="${s.id}">View / edit</button><button class="btn sm" data-again="${s.id}">Repeat</button></div></div></div>`;
  }).join('') : '<div class="empty">No sessions logged yet.</div>'}</div>`;
  $$('[data-edits]').forEach(b => b.onclick = () => editSession(b.dataset.edits));
  $$('[data-again]').forEach(b => b.onclick = () => {
    const s = S.sessions.find(x => x.id === b.dataset.again), w = s.wid && S.workouts.find(x => x.id === s.wid);
    if (w) return startSession(w.id);
    const ids = [...new Set(s.sets.map(x => x.ex))]; startSession(null, ids); if (S.active) { S.active.name = s.name; save(); }
  });
}
function editSession(id) {
  const s = S.sessions.find(x => x.id === id); if (!s) return;
  const u = unit(), byEx = []; s.sets.forEach(x => { let g = byEx.find(b => b.id === x.ex); if (!g) byEx.push(g = {id: x.ex, xs: []}); g.xs.push(x); });
  const start = new Date(s.start), local = `${start.getFullYear()}-${pad2(start.getMonth() + 1)}-${pad2(start.getDate())}T${pad2(start.getHours())}:${pad2(start.getMinutes())}`;
  openModal(`<div class="mhead"><input class="f grow" id="esn" value="${esc(s.name)}"><button class="ib" data-close aria-label="Close">✕</button></div>
    <div class="formgrid"><label>Started<input class="f" id="est" type="datetime-local" value="${local}"></label><label>Minutes<input class="f" id="esm" type="number" value="${Math.max(1, Math.round(((s.end || s.start) - s.start) / 60e3))}"></label></div>
    ${byEx.map(g => { const e = ex(g.id), k = kindOf(e), c = KIND_COLS[k]; return `<div class="mt"><b>${esc(e?.n || '?')}</b>${s.notes && s.notes[g.id] ? `<div class="dim sm">✎ ${esc(s.notes[g.id])}</div>` : ''}
      <table class="sets"><tr><th></th><th>${c[0]}</th><th>${c[1] === 'W' ? u.toUpperCase() : c[1]}</th><th>RPE</th><th></th></tr>
      ${g.xs.map(x => `<tr><td class="mono">${x.warm ? 'W' : ''}${x.pr ? '★' : ''}</td><td><input class="f" type="number" value="${x.reps}" data-x="${x.id}" data-k="reps"></td>
        <td><input class="f" type="number" step="0.5" value="${x.w}" data-x="${x.id}" data-k="w"></td>
        <td><select class="f" data-x="${x.id}" data-k="rpe">${[6, 7, 8, 9, 10].map(r => `<option ${+x.rpe === r ? 'selected' : ''}>${r}</option>`).join('')}</select></td>
        <td><button class="ib" data-delx="${x.id}" aria-label="Delete set">✕</button></td></tr>`).join('')}</table></div>`; }).join('')}
    <textarea class="f mt" id="esnote" rows="2" style="width:100%" placeholder="Session note">${esc(s.note || '')}</textarea>
    <div class="row mt"><button class="btn warn sm" id="esDel">Delete session</button><span class="grow"></span><button class="btn pri" id="esOk">Save</button></div>`);
  const fx = xid => s.sets.find(x => x.id === xid);
  $$('[data-x]').forEach(i => i.onchange = () => { fx(i.dataset.x)[i.dataset.k] = i.value === '' ? '' : +i.value; });
  $$('[data-delx]').forEach(b => b.onclick = () => { s.sets = s.sets.filter(x => x.id !== b.dataset.delx); b.closest('tr').remove(); });
  $('#esDel').onclick = () => askConfirm('Delete this session? Its fatigue and XP are removed too.', () => { S.sessions = S.sessions.filter(x => x !== s); save(); render(); }, 'Delete');
  $('#esOk').onclick = () => {
    const t = new Date($('#est').value).getTime();
    if (t && t !== s.start) { const d = t - s.start; s.start = t; s.sets.forEach(x => x.t += d); }
    s.end = s.start + Math.max(1, +$('#esm').value || 1) * 60e3; s.name = $('#esn').value || s.name; s.note = $('#esnote').value.trim();
    if (s.est) { s.sets.forEach(x => delete x.est); delete s.est; }   // the numbers are now confirmed
    S.sessions.sort((a, b) => a.start - b.start);
    // recompute record flags in time order
    recomputePRs();
    save(); closeModal(); toast('SESSION UPDATED'); render();
  };
}

/* ---------------- awards ---------------- */
function pAwards(el) {
  const x = xpInfo(), A = achievements(), got = A.filter(a => a.on).length;
  const medal = on => { const id = 'md' + (++GID); return `<svg viewBox="0 0 100 100"><defs><linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1">${on
    ? '<stop offset="0" stop-color="#ffe08a"/><stop offset=".55" stop-color="#c98a1a"/><stop offset="1" stop-color="#7a4d0a"/>'
    : '<stop offset="0" stop-color="#2a3a63"/><stop offset="1" stop-color="#121c38"/>'}</linearGradient></defs>
    <polygon points="50,4 91,27 91,73 50,96 9,73 9,27" fill="url(#${id})" stroke="${on ? '#ffe9a8' : 'rgba(120,170,255,.25)'}" stroke-width="2.5" ${on ? 'style="filter:drop-shadow(0 0 6px rgba(255,207,90,.55))"' : ''}/>
    <polygon points="50,15 81,33 81,67 50,85 19,67 19,33" fill="${on ? 'rgba(40,20,0,.35)' : 'rgba(0,0,0,.25)'}"/></svg>`; };
  el.innerHTML = `<div class="panel pad hud"><div class="ttl">Rank ladder <span class="ct">LV ${x.level}</span></div>
      <div class="ladder">${RANKS.map(([r, lv]) => `<div class="kpi ${r === x.rank ? 'cur' : ''}">${rankBadge(r, 40)}<div class="k">LV ${lv}+</div></div>`).join('')}</div>
      <div class="dim sm mt">XP: working set 5–15 (harder = more) · session 50 · record 25 · daily quests 10–60 · all quests in a day +50 · achievement 100.</div></div>
    <div class="panel pad mt"><div class="ttl">Achievements <span class="ct">${got} / ${A.length}</span></div>
      <div class="meter" style="margin:-4px 0 14px"><i style="width:${got / A.length * 100}%;background:linear-gradient(90deg,#c98a1a,#ffcf5a)"></i></div>
      <div class="ach">${A.slice().sort((a, b) => (b.on ? 1 : 0) - (a.on ? 1 : 0)).map(a => `<div class="badge ${a.on ? 'on' : ''}"><div class="medal">${medal(a.on)}<span class="bi">${a.on ? a.icon : a.icon}</span></div><b>${esc(a.name)}</b><span>${esc(a.desc)}</span></div>`).join('')}</div></div>`;
}
