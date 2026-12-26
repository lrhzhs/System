'use strict';
/* ============================================================
   home.js — hunter card, today's plan, readiness, quests, fuel
   ============================================================ */
RENDER.home = function renderHome() {
  const x = xpInfo(), k = todayKey(), g = goals(), f = dayFood(k), F = fatigue();
  const p = S.profile, ws = weekStart(), weekN = S.sessions.filter(s => s.start >= ws).length;
  const plan = scheduledFor(k), doneToday = sessionsOn(k);
  const ready = dayReadiness(), c = S.checkins[k];
  const q = questsFor(k), qDone = q.filter(z => z.done).length;
  const bw = latestWeight(), lastBw = S.body.filter(b => b.w).sort((a, b) => a.d < b.d ? -1 : 1);
  const bwToday = S.body.find(b => b.d === k && b.w);
  const trend = lastBw.length > 1 ? +lastBw[lastBw.length - 1].w - +lastBw[Math.max(0, lastBw.length - 8)].w : 0;
  const fresh = ANATOMY.ALL.filter(m => F[m] < 15).length;
  const ffRun = FF.running();
  const hour = new Date().getHours(), hi = hour < 5 ? 'Late night' : hour < 12 ? 'Good morning' : hour < 18 ? 'Good afternoon' : 'Good evening';

  const nextR = RANKS[RANKS.findIndex(r => r[0] === x.rank) + 1];
  const kcalCol = f.kcal > g.kcal * 1.1 ? '#ff5468' : '#2fd583';
  $('#v-home').innerHTML = `<div class="home-grid"><div class="col">
    <div class="panel pad hud hero-card">
      <div class="hunter">${rankBadge(x.rank, 84)}
        <div class="grow" style="min-width:0"><div class="dim sm">${hi}${p.name ? ',' : ''}</div><h2>${esc(p.name || 'Hunter')}</h2>
          <div class="lvl">LV ${x.level} · RANK ${x.rank}${nextR ? ` <span class="dim">→ ${nextR[0]} at LV ${nextR[1]}</span>` : ''}</div>
          <div class="xpbar"><i style="width:${x.into / x.need * 100}%"></i></div>
          <div class="dim sm mono">${fmtNum(x.into)} / ${fmtNum(x.need)} XP · total ${fmtNum(x.xp)}</div></div></div>
      <div class="kpis"><div class="kpi"><div class="v">${weekN}<span class="dim" style="font-size:15px">/${p.days || 3}</span></div><div class="k">This week</div></div>
        <div class="kpi"><div class="v">${weekStreak()}<span style="font-size:17px"> 🔥</span></div><div class="k">Week streak</div></div>
        <div class="kpi"><div class="v">${dayStreak()}<span style="font-size:17px"> ⚡</span></div><div class="k">Day streak</div></div></div>
    </div>

    <div class="panel pad today-card">
      <div class="ttl">Today <span class="ct">${new Date().toLocaleDateString([], {weekday: 'long', day: 'numeric', month: 'short'})}</span></div>
      <div class="ringwrap">${ring(ready, ready + '%', 'READY')}
        <div class="grow" style="min-width:0">
          ${S.active ? `<h3>Session running</h3><div class="sm dim">${esc(S.active.name)}</div><button class="btn pri mt" onclick="go('train')">Continue</button>`
          : doneToday.length ? `<h3>Done for today ✓</h3><div class="sm dim">${doneToday.map(s => esc(s.name)).join(', ')} · ${doneToday.reduce((a, s) => a + s.sets.filter(z => !z.warm).length, 0)} sets</div>
              <div class="sm" style="margin-top:6px">Recover: eat, drink, sleep. ${fresh} of 17 muscles are ready.</div>`
          : plan ? `<div class="dim sm">Planned</div><h3>${esc(plan.name)}</h3><div class="sm dim">${plan.items.length} exercises · ${readiness(workoutMuscles(plan).p, F)}% of its muscles ready</div>
              <div class="row mt"><button class="btn pri" id="hStart">▶ Start</button><button class="btn" id="hGen">Something else</button></div>`
          : `<h3>${Object.keys(S.schedule).some(d => S.schedule[d]) ? 'Rest day' : 'Free day'}</h3><div class="sm dim">${fresh} of 17 muscle groups are ready${ready < 50 ? ' — take it easy.' : '.'}</div>
              <div class="row mt"><button class="btn pri" id="hGen">⚡ Generate workout</button></div>`}
        </div></div>
      ${ffRun ? `<div class="ff-live"><span class="pulse"></span>
          <div class="grow" style="min-width:0"><b>🌲 ${esc(ffRun.task)}</b><div class="sm dim">Running in FocusForest${ffRun.paused ? ' · paused' : ''} · <span class="mono" style="color:#fff">${Math.floor(ffRun.ms / 60e3)} min</span></div></div>
          ${S.active ? '' : '<button class="btn sm pri" id="ffLog">Log sets</button>'}</div>` : ''}
      ${S.ff.on ? `<div class="sm dim mt">🌲 FocusForest ${S.ff.err ? `<span class="down">⚠ ${esc(S.ff.err)}</span>` : `linked · synced ${S.ff.last ? ago(S.ff.last) : '…'}`}</div>` : ''}
      ${c ? `<div class="sm dim mt">Slept ${c.sleep} h · energy ${c.energy}/5 · soreness ${c.sore}/5 · <a href="#" id="redoCheck">edit</a></div>`
        : `<details class="box2 checkin" open><summary>DAILY CHECK-IN</summary>
          <label>Sleep last night: <b id="slv">7.5</b> h</label><input type="range" id="sl" min="3" max="11" step=".5" value="7.5">
          <label>Energy: <b id="env">3</b>/5</label><input type="range" id="en" min="1" max="5" value="3">
          <label>Soreness: <b id="sov">2</b>/5</label><input type="range" id="so" min="1" max="5" value="2">
          <button class="btn pri block mt" id="saveCheck">Save check-in · +10 XP</button></details>`}
    </div>

    <div class="panel pad"><div class="ttl">Recovery <span class="ct">${fresh}/17 ready</span></div>
      <div class="row" style="align-items:center;flex-wrap:nowrap"><div id="homeMap" style="width:48%;max-width:230px;cursor:pointer" onclick="go('body')"></div>
      <div class="grow sm">${ANATOMY.ALL.slice().sort((a, b) => F[b] - F[a]).slice(0, 6).map(m => `<div class="row" style="gap:7px;margin:5px 0;flex-wrap:nowrap"><span class="dot" style="background:${fcol(F[m])};box-shadow:0 0 6px ${fcol(F[m])}"></span><span class="grow">${ANATOMY.NAMES[m]}</span><span class="mono" style="color:${status(F[m]).c}">${Math.round(F[m])}%</span></div>`).join('')}
      <button class="btn sm mt" onclick="go('body')">Body map →</button></div></div></div>
  </div>

  <div class="col">
    <div class="panel pad">
      <div class="qhead">${ring(qDone / q.length * 100, qDone + '/' + q.length, '', '#8b6cff', {w: 10, fs: 27})}
        <div class="grow"><div class="ttl" style="margin:0">Daily quests</div><div class="sm dim">${qDone === q.length ? 'All done — bonus earned.' : `Finish all ${q.length} for a +50 XP bonus.`}</div></div></div>
      ${q.map(z => `<div class="quest ${z.done ? 'done' : ''}" data-q="${z.id}"><div class="qbox" ${z.manual ? 'data-tick' : ''}>✓</div>
        <div class="grow" style="min-width:0"><div class="qn">${esc(z.n)}</div>${z.prog !== undefined && !z.done ? `<div class="qbar"><i style="width:${clamp(z.prog * 100, 0, 100)}%"></i></div>` : ''}</div>
        <span class="qx">+${z.xp} XP</span></div>`).join('')}
      ${qDone === q.length ? '<div class="allq">✦ ALL QUESTS COMPLETE · +50 XP ✦</div>' : ''}
    </div>

    <div class="panel pad"><div class="ttl">Fuel</div>
      <div class="fuel">
        <div>${ring(f.water / g.water * 100, '', '', '#4da3ff', {icon: '💧'})}<div class="fv">${round(f.water / 1000, 2)}<span class="dim"> / ${round(g.water / 1000, 1)} L</span></div><div class="fl">Water</div></div>
        <div>${ring(f.prot / g.prot * 100, '', '', '#ff9f43', {icon: '🥩'})}<div class="fv">${round(f.prot)}<span class="dim"> / ${g.prot} g</span></div><div class="fl">Protein</div></div>
        <div>${ring(f.kcal / g.kcal * 100, '', '', kcalCol, {icon: '🔥'})}<div class="fv">${fmtNum(f.kcal)}<span class="dim"> / ${fmtNum(g.kcal)}</span></div><div class="fl">Calories</div></div>
      </div>
      <div class="quick"><div class="scrollx"><button class="btn sm" data-water="250">💧 +250 ml</button><button class="btn sm" data-water="500">💧 +500 ml</button><button class="btn sm ghost" data-water="-250">−250</button></div>
        <div class="scrollx" style="margin-top:6px">${S.foods.map(fd => `<button class="btn sm" data-food="${fd.id}" title="${fd.kcal} kcal · ${fd.p} g protein">+ ${esc(fd.n)}</button>`).join('')}
          <button class="btn sm pri" id="addFood">+ Custom</button></div></div>
      ${f.items.length ? `<details class="box2"><summary>TODAY'S FOOD · ${f.items.length}</summary>${f.items.map(it => `<div class="row sm" style="padding:5px 0;flex-wrap:nowrap">
        <span class="grow">${esc(it.n)}</span><span class="mono dim">${it.kcal} kcal · ${it.p} g</span><button class="ib" data-delfood="${it.id}" aria-label="Remove">✕</button></div>`).join('')}</details>` : ''}
    </div>

    <div class="panel pad"><div class="ttl">Bodyweight ${bw ? `<span class="ct ${trend < 0 ? 'down' : trend > 0 ? 'up' : ''}">${trend > 0 ? '▲' : trend < 0 ? '▼' : '='} ${Math.abs(round(trend, 1))} ${unit()} / week</span>` : ''}</div>
      <div class="row" style="flex-wrap:nowrap"><input class="f grow" id="bwIn" type="number" inputmode="decimal" step="0.1" placeholder="${bw || 'e.g. 80'}" value="${bwToday ? bwToday.w : ''}"><span class="dim">${unit()}</span>
        <button class="btn pri" id="bwSave">${bwToday ? 'Update' : 'Log'}</button></div>
      <div id="bwMini" class="mt"></div>
    </div>
  </div></div>`;

  heatMap($('#homeMap'), F);
  const pts = lastBw.filter(b => dparse(b.d) > Date.now() - 60 * DAY).map(b => ({t: dparse(b.d), v: +b.w}));
  if (pts.length > 1) chart($('#bwMini'), () => lineChart($('#bwMini'), pts, {h: 110}));

  // events
  const hs = $('#hStart'); if (hs) hs.onclick = () => startSession(plan.id);
  const hg = $('#hGen'); if (hg) hg.onclick = () => openGenerator();
  const fl = $('#ffLog'); if (fl) fl.onclick = () => {   // log sets for the workout that runs in FocusForest
    const w = FF.matchWorkout(ffRun.task, ffRun.startedAt);
    startSession(w ? w.id : null, []); if (S.active) { S.active.start = ffRun.startedAt; if (!w) S.active.name = ffRun.task; save(); render(); }
  };
  if (!c) {
    [['sl', 'slv'], ['en', 'env'], ['so', 'sov']].forEach(([a, b]) => $('#' + a).oninput = e => $('#' + b).textContent = e.target.value);
    $('#saveCheck').onclick = () => { S.checkins[k] = {sleep: +$('#sl').value, energy: +$('#en').value, sore: +$('#so').value}; save(); Native.vibrate(); toast('CHECK-IN SAVED · +10 XP'); render(); };
  } else $('#redoCheck').onclick = e => { e.preventDefault(); delete S.checkins[k]; save(); render(); };
  $$('[data-tick]').forEach(b => b.onclick = () => {
    const id = b.closest('[data-q]').dataset.q, list = S.quests[k] = S.quests[k] || [];
    const i = list.indexOf(id); if (i >= 0) list.splice(i, 1); else { list.push(id); Native.vibrate('done'); }
    save(); render();
  });
  $$('[data-water]').forEach(b => b.onclick = () => {
    const d = foodDay(k), was = d.water >= g.water; d.water = Math.max(0, (d.water || 0) + +b.dataset.water); save(); Native.vibrate();
    if (!was && d.water >= g.water) toast('WATER QUEST COMPLETE · +20 XP'); render();
  });
  $$('[data-food]').forEach(b => b.onclick = () => { const fd = S.foods.find(x => x.id === b.dataset.food); logFood(fd.n, fd.kcal, fd.p); });
  $$('[data-delfood]').forEach(b => b.onclick = () => { const d = foodDay(k); d.items = d.items.filter(x => x.id !== b.dataset.delfood); save(); render(); });
  $('#addFood').onclick = customFood;
  $('#bwSave').onclick = () => {
    const v = +$('#bwIn').value; if (!v) return toast('ENTER YOUR WEIGHT');
    const e = S.body.find(b => b.d === k); if (e) e.w = v; else S.body.push({d: k, w: v});
    save(); Native.vibrate(); toast('BODYWEIGHT LOGGED'); render();
  };
};

function logFood(n, kcal, p) {
  const g = goals(), d = foodDay(), before = dayFood().prot;
  d.items.push({id: uid(), n, kcal: +kcal || 0, p: +p || 0, t: Date.now()}); save(); Native.vibrate();
  toast(before < g.prot && dayFood().prot >= g.prot ? 'PROTEIN QUEST COMPLETE · +20 XP' : `+ ${n}`); render();
}
function customFood() {
  openModal(`${mhead('Add food')}
    <input class="f" id="fn" placeholder="What did you eat?" style="width:100%">
    <div class="formgrid mt"><label>Calories (kcal)<input class="f" id="fk" type="number" inputmode="numeric"></label>
      <label>Protein (g)<input class="f" id="fpr" type="number" inputmode="decimal"></label></div>
    <label class="chip mt"><input type="checkbox" id="fsave"> Save as a quick button</label>
    <div class="row mt"><span class="grow"></span><button class="btn" data-close>Cancel</button><button class="btn pri" id="fok">Add</button></div>
    ${S.foods.length ? `<details class="box2"><summary>QUICK BUTTONS</summary>${S.foods.map(fd => `<div class="row sm" style="padding:4px 0"><span class="grow">${esc(fd.n)} · ${fd.kcal} kcal · ${fd.p} g</span><button class="ib" data-delq="${fd.id}">✕</button></div>`).join('')}</details>` : ''}`);
  $('#fn').focus();
  $('#fok').onclick = () => {
    const n = $('#fn').value.trim() || 'Food', kcal = +$('#fk').value || 0, p = +$('#fpr').value || 0;
    if (!kcal && !p) return toast('ENTER CALORIES OR PROTEIN');
    if ($('#fsave').checked) S.foods.push({id: uid(), n, kcal, p});
    closeModal(); logFood(n, kcal, p);
  };
  $$('[data-delq]').forEach(b => b.onclick = () => { S.foods = S.foods.filter(x => x.id !== b.dataset.delq); save(); b.closest('.row').remove(); render(); });
}

function rankBadge(r, size = 74) {
  const id = 'rk' + (++GID);
  return `<svg class="rank rank-${r}" width="${size}" height="${size}" viewBox="0 0 100 100" aria-label="Rank ${r}">
    <defs><linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="rgba(40,60,120,.9)"/><stop offset="1" stop-color="rgba(8,14,34,.95)"/></linearGradient></defs>
    <polygon points="50,3 93,26 93,74 50,97 7,74 7,26" fill="url(#${id})" stroke="currentColor" stroke-width="3.5" style="filter:drop-shadow(0 0 7px currentColor)"/>
    <polygon points="50,14 83,32 83,68 50,86 17,68 17,32" fill="none" stroke="currentColor" stroke-width="1" opacity=".45"/>
    <text x="50" y="52" text-anchor="middle" dominant-baseline="central" fill="currentColor" font-size="48" font-weight="700" font-family="Rajdhani,sans-serif">${r}</text></svg>`;
}
