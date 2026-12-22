'use strict';
/* ============================================================
   settings.js — settings dialog and first-run onboarding
   ============================================================ */
const GOALS = [['muscle', 'Build muscle', 'More size: 8–12 reps, moderate weight'], ['strength', 'Get stronger', 'Heavy compound lifts, 3–6 reps'],
  ['fat', 'Lose fat', 'Keep muscle, calorie deficit, higher reps'], ['fit', 'Stay fit & healthy', 'Balanced training, maintenance calories']];
const EXPS = [['b', 'Beginner', 'Less than a year of regular training'], ['i', 'Intermediate', '1–3 years'], ['e', 'Advanced', '3+ years, comfortable with heavy barbell work']];
const EQ_PRESETS = {gym: ['Full gym', EQUIPMENT], home: ['Home: dumbbells + bands', ['body only', 'dumbbell', 'bands', 'exercise ball', 'foam roll', 'other']], bw: ['Bodyweight only', ['body only', 'other']]};

function openSettings(tab = 'profile') {
  const p = S.profile, st = S.settings, g = goals();
  const tabs = [['profile', 'PROFILE'], ['training', 'TRAINING'], ['fuel', 'TARGETS'], ['quests', 'QUESTS'], ['links', '🌲 LINKS'], ['data', 'DATA']];
  openModal(`${mhead('⚙ Settings')}<div class="subtabs">${tabs.map(([k, n]) => `<button data-st="${k}" class="${k === tab ? 'on' : ''}">${n}</button>`).join('')}</div><div id="stBody"></div>`);
  $$('[data-st]').forEach(b => b.onclick = () => openSettings(b.dataset.st));
  const B = $('#stBody');
  const bind = (sel, fn) => $$(sel, B).forEach(el => el.addEventListener('change', () => { fn(el); save(); }));
  if (tab === 'profile') {
    B.innerHTML = `<div class="formgrid"><label>Name<input class="f" id="pn" value="${esc(p.name)}" placeholder="Hunter"></label>
        <label>Sex (for calorie maths)<select class="f" id="psx"><option value="">—</option><option value="m" ${p.sex === 'm' ? 'selected' : ''}>male</option><option value="f" ${p.sex === 'f' ? 'selected' : ''}>female</option></select></label>
        <label>Birth year<input class="f" id="pby" type="number" value="${esc(p.born)}" placeholder="1998"></label><label>Height (cm)<input class="f" id="pht" type="number" value="${esc(p.height)}" placeholder="178"></label></div>
      <div class="dim sm mono mt" style="letter-spacing:.14em">GOAL</div>${GOALS.map(([k, n, d]) => `<label class="opt ${p.goal === k ? 'on' : ''}" data-goal="${k}"><b>${n}</b><span>${d}</span></label>`).join('')}
      <div class="dim sm mono mt" style="letter-spacing:.14em">EXPERIENCE</div>${EXPS.map(([k, n, d]) => `<label class="opt ${p.exp === k ? 'on' : ''}" data-exp="${k}"><b>${n}</b><span>${d}</span></label>`).join('')}
      <label class="mt" style="display:block">Training days per week: <b id="pdv">${p.days}</b><input type="range" id="pd" min="1" max="6" value="${p.days}" style="width:100%;accent-color:var(--cy)"></label>
      <div class="dim sm mono mt" style="letter-spacing:.14em">EQUIPMENT YOU HAVE</div>
      <div class="chips mt">${Object.entries(EQ_PRESETS).map(([k, [n]]) => `<button class="btn sm" data-eqp="${k}">${n}</button>`).join('')}</div>
      <div class="chips">${EQUIPMENT.map(q => `<label class="chip"><input type="checkbox" data-eq="${q}" ${p.equipment.includes(q) ? 'checked' : ''}> ${q}</label>`).join('')}</div>`;
    $('#pn', B).onchange = e => { p.name = e.target.value.trim(); save(); render(); };
    bind('#psx', e => p.sex = e.value); bind('#pby', e => p.born = e.value); bind('#pht', e => p.height = e.value);
    $$('[data-goal]', B).forEach(o => o.onclick = () => { p.goal = o.dataset.goal; save(); openSettings('profile'); });
    $$('[data-exp]', B).forEach(o => o.onclick = () => { p.exp = o.dataset.exp; save(); openSettings('profile'); });
    $('#pd', B).oninput = e => $('#pdv').textContent = e.target.value; bind('#pd', e => p.days = +e.value);
    $$('[data-eqp]', B).forEach(b => b.onclick = () => { p.equipment = EQ_PRESETS[b.dataset.eqp][1].slice(); save(); openSettings('profile'); });
    bind('[data-eq]', () => { p.equipment = $$('[data-eq]', B).filter(c => c.checked).map(c => c.dataset.eq); });
  } else if (tab === 'training') {
    B.innerHTML = `<div class="row"><span class="grow">Weight unit</span><div class="seg" id="unitSeg">${['kg', 'lb'].map(u => `<button data-u="${u}" class="${st.unit === u ? 'on' : ''}">${u.toUpperCase()}</button>`).join('')}</div></div>
      <div class="row mt"><span class="grow">Barbell weight</span><input class="f" id="sbar" type="number" value="${st.bar}" style="width:90px"></div>
      <div class="row mt"><span class="grow">Default rest between sets</span><select class="f" id="srest">${[45, 60, 75, 90, 120, 150, 180, 240].map(r => `<option value="${r}" ${st.rest === r ? 'selected' : ''}>${r} s</option>`).join('')}</select></div>
      <div class="row mt"><span class="grow">Recovery speed<br><span class="dim sm">Slower if you sleep little, are older or new to training</span></span>
        <select class="f" id="srec">${[[.75, 'Slower'], [1, 'Normal'], [1.3, 'Faster']].map(([v, n]) => `<option value="${v}" ${+st.rec === v ? 'selected' : ''}>${n}</option>`).join('')}</select></div>
      <div class="chips mt"><label class="chip"><input type="checkbox" id="ssnd" ${st.sound ? 'checked' : ''}> Sounds</label><label class="chip"><input type="checkbox" id="svib" ${st.vibrate ? 'checked' : ''}> Vibration</label>
        <label class="chip"><input type="checkbox" id="sawk" ${st.awake ? 'checked' : ''}> Keep screen on during workouts</label></div>
      <div class="ttl mt">Reminders</div>
      ${NATIVE ? `<label class="chip"><input type="checkbox" id="ron" ${st.remind.on ? 'checked' : ''}> Daily training reminder</label>
        <div class="row mt"><span class="grow">Time</span><input class="f" id="rtime" type="time" value="${st.remind.time}"></div>
        <div class="chips mt">${[1, 2, 3, 4, 5, 6, 0].map(d => `<label class="chip"><input type="checkbox" data-rd="${d}" ${st.remind.days.includes(d) ? 'checked' : ''}> ${DOW[d]}</label>`).join('')}</div>
        <button class="btn sm" id="rFromPlan">Use my planned training days</button>`
        : '<div class="dim sm">Reminders and the rest-timer notification work in the Android app.</div>'}`;
    $$('#unitSeg button', B).forEach(b => b.onclick = () => { st.unit = b.dataset.u; st.bar = st.unit === 'lb' ? 45 : 20; save(); openSettings('training'); });
    bind('#sbar', e => st.bar = +e.value || 0); bind('#srest', e => st.rest = +e.value); bind('#srec', e => st.rec = +e.value);
    bind('#ssnd', e => st.sound = e.checked); bind('#svib', e => st.vibrate = e.checked); bind('#sawk', e => st.awake = e.checked);
    if (NATIVE) {
      const resched = async () => { save(); const ok = await Native.scheduleReminders(); toast(st.remind.on ? (ok ? 'REMINDERS SET' : 'ALLOW NOTIFICATIONS IN ANDROID SETTINGS') : 'REMINDERS OFF'); };
      $('#ron', B).onchange = e => { st.remind.on = e.target.checked; resched(); };
      $('#rtime', B).onchange = e => { st.remind.time = e.target.value || '18:00'; resched(); };
      $$('[data-rd]', B).forEach(c => c.onchange = () => { st.remind.days = $$('[data-rd]', B).filter(x => x.checked).map(x => +x.dataset.rd); resched(); });
      $('#rFromPlan', B).onclick = () => { st.remind.days = Object.keys(S.schedule).filter(d => S.schedule[d]).map(Number); st.remind.on = true; resched(); openSettings('training'); };
    }
  } else if (tab === 'fuel') {
    B.innerHTML = `<div class="sm dim">Calculated from your latest bodyweight, height, age, sex, training days and goal. Type your own number to override; empty = automatic.</div>
      <div class="formgrid mt"><label>Calories / day (auto ${g.auto.kcal || '—'})<input class="f" id="gk" type="number" value="${S.goals.kcal || ''}" placeholder="${g.kcal}"></label>
        <label>Protein g / day (auto ${g.auto.prot || '—'})<input class="f" id="gp" type="number" value="${S.goals.prot || ''}" placeholder="${g.prot}"></label>
        <label>Water ml / day (auto ${g.auto.water || '—'})<input class="f" id="gw" type="number" value="${S.goals.water || ''}" placeholder="${g.water}"></label></div>
      ${!latestWeight() ? '<div class="sm mt" style="color:var(--gold)">Log your bodyweight on Home to get personal targets.</div>' : ''}`;
    bind('#gk', e => S.goals.kcal = +e.value || 0); bind('#gp', e => S.goals.prot = +e.value || 0); bind('#gw', e => S.goals.water = +e.value || 0);
  } else if (tab === 'links') {
    renderForestSettings(B);
  } else if (tab === 'quests') {
    const draw = () => {
      B.innerHTML = `<div class="sm dim">Built-in quests (training, water, protein, bodyweight, check-in) complete themselves. Add your own daily habits here — you tick them on Home.</div>
        ${S.myQuests.map(q => `<div class="row" style="padding:6px 0;border-bottom:1px solid var(--line2)"><span class="grow">${esc(q.n)}</span><span class="qx mono" style="color:var(--gold)">+${q.xp} XP</span><button class="ib" data-delq="${q.id}" aria-label="Delete">✕</button></div>`).join('')}
        <div class="row mt"><input class="f grow" id="nq" placeholder="e.g. 100 push-ups, no sugar, 10 min stretching"><select class="f" id="nqx">${[5, 10, 15, 20, 30].map(x => `<option ${x === 15 ? 'selected' : ''}>${x}</option>`).join('')}</select><button class="btn pri" id="nqAdd">Add</button></div>
        <div class="chips mt">${['100 push-ups', '10 min stretching', 'No sugar today', 'Walk 8,000 steps', 'Sleep before 23:00', '5 min cold shower'].map(t => `<button class="btn sm" data-sug="${t}">+ ${t}</button>`).join('')}</div>`;
      $$('[data-delq]', B).forEach(b => b.onclick = () => { S.myQuests = S.myQuests.filter(q => q.id !== b.dataset.delq); save(); draw(); render(); });
      const add = (n, xp) => { if (!n) return; S.myQuests.push({id: 'q_' + uid(), n, xp}); save(); draw(); render(); };
      $('#nqAdd', B).onclick = () => add($('#nq').value.trim(), +$('#nqx').value);
      $$('[data-sug]', B).forEach(b => b.onclick = () => add(b.dataset.sug, 15));
    };
    draw();
  } else {
    B.innerHTML = `<div class="sm dim">Everything is stored on this device. Make a backup now and then — and before uninstalling the app.</div>
      <div class="row mt"><button class="btn pri" id="expJ">Export backup (JSON)</button><button class="btn" id="expC">Export sets (CSV)</button></div>
      <div class="row mt"><label class="btn" style="display:inline-flex;align-items:center">Import backup<input type="file" id="impF" accept=".json,application/json" hidden></label></div>
      <div class="row mt"><button class="btn sm" id="reOnb">Run setup again</button><button class="btn sm warn" id="resetAll">Reset everything</button></div>
      <div class="dim sm mt">Exercise photos and instructions: <a href="https://github.com/yuhonas/free-exercise-db" target="_blank" rel="noopener">free-exercise-db</a> (public domain). Progress photos are not included in backups.</div>
      <div class="dim sm mono mt">THE SYSTEM — Training v2.1 · ${EX.length} exercises · ${S.sessions.length} sessions</div>`;
    $('#expJ', B).onclick = () => Native.shareFile('training-backup-' + todayKey() + '.json', JSON.stringify(S, null, 1)).catch(e => { if (!/cancel/i.test(e && e.message)) toast('EXPORT FAILED'); });
    $('#expC', B).onclick = () => {
      const rows = [['date', 'session', 'exercise', 'set_type', 'reps_or_time', 'weight_or_km', 'unit', 'rpe', 'record']];
      S.sessions.forEach(s => s.sets.forEach(x => rows.push([new Date(x.t || s.start).toISOString(), s.name, ex(x.ex)?.n || x.ex, x.warm ? 'warm-up' : 'working', x.reps, x.w, st.unit, x.rpe, x.pr ? 1 : 0])));
      const csv = rows.map(r => r.map(v => /[",\n]/.test(String(v)) ? '"' + String(v).replace(/"/g, '""') + '"' : v).join(',')).join('\n');
      Native.shareFile('training-sets-' + todayKey() + '.csv', csv, 'text/csv').catch(() => {});
    };
    $('#impF', B).onchange = ev => {
      const f = ev.target.files[0]; if (!f) return;
      f.text().then(t => { const d = JSON.parse(t); if (!d.workouts || !d.sessions) throw 0;
        askConfirm('Replace everything on this device with the backup?', () => { S = migrate(d); save(); initFilters(); render(); toast('BACKUP LOADED'); }, 'Replace');
      }).catch(() => toast('NOT A VALID BACKUP'));
    };
    $('#reOnb', B).onclick = () => openOnboarding();
    $('#resetAll', B).onclick = () => askConfirm('Delete all workouts, sessions, body data and your own exercises? This cannot be undone.', () => {
      S = blank(); S.seeded = true; save(); initFilters(); render(); openOnboarding();
    }, 'Delete everything');
  }
  openModal.onClose = () => render();
}

/* ---------------- first run ---------------- */
function openOnboarding() {
  const p = S.profile, d = {name: p.name, goal: p.goal, exp: p.exp, days: p.days || 4, eq: 'gym', weight: latestWeight() || '', sex: p.sex, born: p.born, height: p.height};
  let step = 0;
  const hasData = S.sessions.length > 0;
  const steps = [
    () => `<div class="sys-word" style="text-align:center">[ THE SYSTEM HAS CHOSEN YOU ]</div>
      <h2 style="text-align:center;color:#fff;letter-spacing:.08em">Welcome, Hunter.</h2>
      <div class="sm" style="text-align:center">Answer four questions. The System builds your program, your targets and your daily quests.</div>
      <label class="mt" style="display:block">What should we call you?<input class="f" id="obName" value="${esc(d.name)}" placeholder="Your name" style="width:100%;margin-top:4px"></label>`,
    () => `<div class="ttl">Your goal</div>${GOALS.map(([k, n, x]) => `<label class="opt ${d.goal === k ? 'on' : ''}" data-v="${k}"><b>${n}</b><span>${x}</span></label>`).join('')}`,
    () => `<div class="ttl">Your body</div><div class="formgrid">
        <label>Bodyweight (${unit()})<input class="f" id="obW" type="number" inputmode="decimal" value="${d.weight}"></label><label>Height (cm)<input class="f" id="obH" type="number" value="${esc(d.height)}"></label>
        <label>Birth year<input class="f" id="obB" type="number" value="${esc(d.born)}" placeholder="1998"></label>
        <label>Sex<select class="f" id="obS"><option value="">—</option><option value="m" ${d.sex === 'm' ? 'selected' : ''}>male</option><option value="f" ${d.sex === 'f' ? 'selected' : ''}>female</option></select></label></div>
      <div class="dim sm mt">Used for calorie, protein and water targets and strength ratios. Optional.</div>`,
    () => `<div class="ttl">Experience</div>${EXPS.map(([k, n, x]) => `<label class="opt ${d.exp === k ? 'on' : ''}" data-v="${k}"><b>${n}</b><span>${x}</span></label>`).join('')}`,
    () => `<div class="ttl">Your training</div>
      <label style="display:block">Days per week: <b id="obDv">${d.days}</b><input type="range" id="obD" min="1" max="6" value="${d.days}" style="width:100%;accent-color:var(--cy)"></label>
      <div class="dim sm mono mt" style="letter-spacing:.14em">WHERE DO YOU TRAIN?</div>
      ${Object.entries(EQ_PRESETS).map(([k, [n]]) => `<label class="opt ${d.eq === k ? 'on' : ''}" data-v="${k}"><b>${n}</b></label>`).join('')}
      ${hasData ? '<label class="chip mt"><input type="checkbox" id="obKeep" checked> Keep my current workouts and also add the new program</label>' : ''}`,
  ];
  const draw = () => {
    openModal(`<div class="steps-ob">${steps.map((_, i) => `<i class="${i <= step ? 'on' : ''}"></i>`).join('')}</div>${steps[step]()}
      <div class="row mt">${step ? '<button class="btn" id="obBack">Back</button>' : '<button class="btn" id="obSkip">Skip</button>'}<span class="grow"></span>
        <button class="btn pri" id="obNext">${step === steps.length - 1 ? 'Build my program' : 'Next'}</button></div>`);
    $$('.opt[data-v]').forEach(o => o.onclick = () => { const key = step === 1 ? 'goal' : step === 3 ? 'exp' : 'eq'; d[key] = o.dataset.v; draw(); });
    const dr = $('#obD'); if (dr) dr.oninput = e => { d.days = +e.target.value; $('#obDv').textContent = d.days; };
    const grab = () => {
      if (step === 0) d.name = $('#obName').value.trim();
      if (step === 2) { d.weight = +$('#obW').value || ''; d.height = $('#obH').value; d.born = $('#obB').value; d.sex = $('#obS').value; }
    };
    if ($('#obBack')) $('#obBack').onclick = () => { grab(); step--; draw(); };
    if ($('#obSkip')) $('#obSkip').onclick = () => { p.onboarded = true; save(); closeModal(); };
    $('#obNext').onclick = () => {
      grab();
      if (step < steps.length - 1) { step++; return draw(); }
      const keep = $('#obKeep') ? $('#obKeep').checked : false;
      Object.assign(p, {name: d.name, goal: d.goal, exp: d.exp, days: d.days, sex: d.sex, born: d.born, height: d.height, equipment: EQ_PRESETS[d.eq][1].slice(), onboarded: true});
      if (d.weight) { const k = todayKey(), e = S.body.find(b => b.d === k); if (e) e.w = d.weight; else S.body.push({d: k, w: d.weight}); }
      const pr = buildProgram(d.days);
      if (!keep) S.workouts = S.workouts.filter(w => !w.program && S.sessions.some(s => s.wid === w.id));
      else S.workouts = S.workouts.filter(w => !w.program);
      S.workouts.push(...pr.workouts); S.schedule = pr.schedule; save();
      closeModal(); go('home');
      const el = $('#levelup'); el.innerHTML = `<div class="a">PROGRAM GENERATED</div><div class="b" style="font-size:40px">${pr.workouts.length} WORKOUTS</div><div class="c">WELCOME, ${esc((d.name || "HUNTER").toUpperCase())}</div>`;
      el.classList.remove('on'); void el.offsetWidth; el.classList.add('on'); Native.vibrate('done');
    };
  };
  draw();
}
