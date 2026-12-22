'use strict';
/* ============================================================
   forest.js — link with FocusForest.
   FocusForest syncs to Nextcloud (WebDAV) as focusforest-sync.json and writes the
   running timer to focusforest-session.json. Training only READS those files:
   finished focus rounds on sport tasks become training sessions here.
   ============================================================ */
/* the same rule FocusForest uses for its STR (strength) attribute */
const FF_SPORT = /sport|gym|fitness|lauf|jogg|training|workout|liegest|yoga|schwimm|fahrrad|radfahr|fußball|fussball|walk|spazier|kraft|muskel|wandern|tennis|boxen|run\b|bike/i;
/* task words → a cardio exercise logged with the real minutes */
const FF_CARDIO = [[/lauf|jogg|run\b|running/i, 'Running_Treadmill'], [/fahrrad|radfahr|bike|cycling|rad\b/i, 'Bicycling'],
  [/walk|spazier|wandern|hike/i, 'Trail_Running_Walking'], [/rudern|rowing/i, 'Rowing_Stationary'], [/seil|rope/i, 'Rope_Jumping'],
  [/boxen|boxing/i, 'Shadow_Boxing'], [/stepper|stair/i, 'Stairmaster']];
const FF_MIN_MS = 5 * 60e3;

const FF = {
  busy: false, live: null,
  ready() { const c = S.ff; return c.on && c.url && c.user && c.pass; },
  url(name) { const c = S.ff; return c.url.trim().replace(/\/+$/, '') + '/remote.php/dav/files/' + encodeURIComponent(c.user.trim()) + '/' + name; },
  auth() { const b = new TextEncoder().encode(S.ff.user.trim() + ':' + S.ff.pass); let s = ''; for (const x of b) s += String.fromCharCode(x); return 'Basic ' + btoa(s); },
  /* the Android app uses native HTTP (no CORS); a browser needs CORS on the server */
  async get(name) {
    const url = this.url(name) + '?t=' + Date.now(), headers = {Authorization: this.auth()};
    if (NATIVE && CAP && CAP.CapacitorHttp) {
      const r = await CAP.CapacitorHttp.request({method: 'GET', url, headers, responseType: 'text', connectTimeout: 15000, readTimeout: 30000});
      return {status: r.status, body: typeof r.data === 'string' ? r.data : JSON.stringify(r.data)};
    }
    const r = await fetch(url, {headers, cache: 'no-store'});
    return {status: r.status, body: await r.text()};
  },
  words() { return (S.ff.words || '').split(',').map(s => s.trim().toLowerCase()).filter(Boolean); },
  isWorkout(title) { const t = String(title || ''); return FF_SPORT.test(t) || this.words().some(w => t.toLowerCase().includes(w)); },
  norm: s => String(s || '').toLowerCase().replace(/#\S+/g, '').replace(/[^a-z0-9äöüß]+/g, ' ').trim(),
  /* which Training workout does a FocusForest task stand for? */
  matchWorkout(title, start) {
    const t = this.norm(title);
    const byName = t.length >= 3 && S.workouts.find(w => { const n = this.norm(w.name); return n.length >= 3 && (t.includes(n) || n.includes(t)); });
    if (byName) return byName;
    const planned = scheduledFor(dkey(start));
    return planned && !FF_CARDIO.some(([re]) => re.test(title)) ? planned : null;
  },
  makeSession(x, title, start, end) {
    const s = {id: 'ff_' + x.id, wid: null, name: title || 'Workout', start, end, sets: [], source: 'focusforest', ff: {id: x.id, ms: x.ms, task: title}};
    const cardio = FF_CARDIO.find(([re]) => re.test(title));
    if (cardio && EXM[cardio[1]]) {
      s.sets.push({id: uid(), ex: cardio[1], reps: Math.round(x.ms / 60e3), w: '', rpe: 7, done: true, t: end, warm: false});
      return s;
    }
    const w = this.matchWorkout(title, start);
    if (!w || !w.items.length) return s;
    s.wid = w.id; s.name = w.name; s.est = true;
    const total = w.items.reduce((a, it) => a + (+it.sets || 1), 0); let i = 0;
    w.items.forEach(it => {
      const e = ex(it.ex); if (!e) return;
      const last = lastPerformance(it.ex, start), k = kindOf(e);
      for (let j = 0; j < (k === 'cardio' ? 1 : +it.sets || 1); j++) {
        const l = last && last.sets[Math.min(j, last.sets.length - 1)];
        s.sets.push({id: uid(), ex: it.ex, reps: l ? l.reps : it.reps, w: l ? l.w : '', rpe: 8, done: true, warm: false, est: true,
          t: Math.round(start + (end - start) * (++i / (total + 1)))});
      }
    });
    return s;
  },
  importFrom(d) {
    const c = S.ff, tasks = new Map((d.tasks || []).map(t => [t.id, t])), seen = c.imported;
    let added = 0, linked = 0;
    (d.log || []).forEach(x => {
      if (!x || !x.id || x.id === 'live' || seen[x.id] !== undefined) return;
      if ((x.kind && x.kind !== 'focus') || !(x.ms >= FF_MIN_MS) || !x.start || x.start < (c.since || 0)) return;
      const t = tasks.get(x.taskId), title = t ? t.title : '';
      if (!this.isWorkout(title)) return;
      const start = x.start, end = x.start + x.ms;
      if (S.active && S.active.start < end) return;            // still training here: link once that session is finished
      const same = S.sessions.find(s => s.source !== 'focusforest' && s.start < end + 10 * 60e3 && (s.end || s.start) > start - 10 * 60e3);
      if (same) { same.ff = {id: x.id, ms: x.ms, task: title}; seen[x.id] = same.id; linked++; return; }
      const s = this.makeSession(x, title, start, end);
      S.sessions.push(s); seen[x.id] = s.id; added++;
    });
    if (added) S.sessions.sort((a, b) => a.start - b.start);
    return {added, linked};
  },
  async sync(manual) {
    if (!this.ready() || this.busy) return;
    const c = S.ff; this.busy = true;
    try {
      const r = await this.get('focusforest-sync.json');
      if (r.status === 401) throw new Error('Login failed — check the user name and app password');
      if (r.status === 404) throw new Error('No focusforest-sync.json found — turn on Nextcloud sync in FocusForest');
      if (r.status < 200 || r.status >= 300) throw new Error('Server error ' + r.status);
      let data; try { data = JSON.parse(r.body); } catch (e) { throw new Error('The sync file is being written — try again in a moment'); }
      const {added, linked} = this.importFrom(data);
      c.last = Date.now(); c.err = ''; save();
      if (added) { toast(`🌲 ${added} WORKOUT${added > 1 ? 'S' : ''} FROM FOCUSFOREST`); Native.vibrate('done'); }
      else if (manual) toast(linked ? `🌲 LINKED ${linked} SESSION${linked > 1 ? 'S' : ''}` : '🌲 UP TO DATE');
      try { const l = await this.get('focusforest-session.json'); this.live = l.status === 200 ? JSON.parse(l.body) : null; } catch (e) { this.live = null; }
    } catch (e) {
      c.err = String(e && e.message || e); save();
      if (/Failed to fetch|NetworkError|Load failed/i.test(c.err) && !NATIVE) c.err = 'The browser blocked the request (CORS). The link works in the Android app.';
      if (manual) toast('FOCUSFOREST: ' + c.err.toUpperCase());
    } finally {
      this.busy = false;
      if (!modalOpen() && ['home', 'progress', 'train'].includes(VIEW) && !document.activeElement.matches('input,textarea,select')) render();
    }
  },
  /* a FocusForest workout timer that is running right now */
  running() {
    const l = this.live;
    if (!this.ready() || !l || l.state !== 'running' || l.mode === 'break' || !this.isWorkout(l.task)) return null;
    const ms = (l.pausedAt || Date.now()) - l.startedAt - (l.pausedTotal || 0);
    if (ms < 0 || ms > 6 * H) return null;
    return {task: l.task, startedAt: l.startedAt, ms, paused: !!l.pausedAt, device: l.name || l.device};
  },
};

/* Settings → Links */
function renderForestSettings(B) {
  const c = S.ff, n = Object.values(c.imported).length;
  B.innerHTML = `<div class="sm">🌲 <b>FocusForest</b> — finished focus rounds on sport tasks (gym, training, workout, running, yoga …, the same rule FocusForest uses for STR) show up here as training sessions with their real time.</div>
    <div class="dim sm mt">Uses FocusForest's Nextcloud sync: enter the same server, user and <b>app password</b> as in FocusForest → Settings → Data & Sync. Training only reads the files and never changes your FocusForest data.</div>
    <div class="formgrid mt"><label style="grid-column:1/-1">Nextcloud address<input class="f" id="ffUrl" value="${esc(c.url)}" placeholder="https://cloud.example.com" autocomplete="off"></label>
      <label>User<input class="f" id="ffUser" value="${esc(c.user)}" autocomplete="off"></label>
      <label>App password<input class="f" id="ffPass" type="password" value="${esc(c.pass)}" autocomplete="new-password"></label>
      <label style="grid-column:1/-1">Extra words that mean “workout” (comma-separated, optional)<input class="f" id="ffWords" value="${esc(c.words)}" placeholder="e.g. push, beine, rücken"></label>
      <label style="grid-column:1/-1">Import from<select class="f" id="ffSince">${[['now', 'Now on (only new workouts)'], ['30', 'The last 30 days'], ['all', 'All history']].map(([v, l]) => `<option value="${v}">${l}</option>`).join('')}</select></label></div>
    <div class="row mt">${c.on ? '<button class="btn pri" id="ffSync">Sync now</button><button class="btn warn sm" id="ffOff">Disconnect</button>' : '<button class="btn pri" id="ffOn">Connect</button>'}</div>
    <div class="sm mt" id="ffStatus">${c.on ? `${c.err ? `<span class="down">⚠ ${esc(c.err)}</span>` : `<span class="up">● Linked</span>`} · ${c.last ? 'last sync ' + ago(c.last) : 'not synced yet'} · ${n} round${n === 1 ? '' : 's'} imported or linked` : '<span class="dim">Not linked.</span>'}</div>
    <details class="box2"><summary>HOW IT WORKS</summary><div class="sm">
      · Rounds of 5 minutes or more on a sport task are imported when Training opens and every 5 minutes while it is open.<br>
      · If the task name matches one of your workouts (e.g. FocusForest task “Push A”), or a workout is planned that day, its exercises are filled in from your last numbers and marked <i>estimated</i>: they count for recovery, XP and streaks, but not for records or next targets until you correct them in Progress → History.<br>
      · Running, cycling, walking, rowing … become a cardio entry with the real minutes.<br>
      · If you also logged the workout here at the same time, the two are linked instead of counted twice.<br>
      · A workout timer running in FocusForest appears on Home with a button to log your sets.</div></details>`;
  if (c.on) $('#ffSince', B).closest('label').style.display = 'none';
  const grab = () => { c.url = $('#ffUrl', B).value.trim(); c.user = $('#ffUser', B).value.trim(); c.pass = $('#ffPass', B).value; c.words = $('#ffWords', B).value.trim(); save(); };
  ['#ffUrl', '#ffUser', '#ffPass', '#ffWords'].forEach(s => $(s, B).onchange = grab);
  const run = async () => { $('#ffStatus', B).textContent = 'Syncing…'; await FF.sync(true); if (modalOpen() && $('#ffStatus')) renderForestSettings(B); };
  if ($('#ffOn', B)) $('#ffOn', B).onclick = () => {
    grab(); if (!/^https?:\/\//.test(c.url) || !c.user || !c.pass) return toast('ENTER ADDRESS, USER AND APP PASSWORD');
    const v = $('#ffSince', B).value; c.since = v === 'all' ? 0 : v === '30' ? Date.now() - 30 * DAY : Date.now(); c.on = true; c.imported = {}; save(); run();
  };
  if ($('#ffSync', B)) $('#ffSync', B).onclick = () => { grab(); run(); };
  if ($('#ffOff', B)) $('#ffOff', B).onclick = () => askConfirm('Disconnect FocusForest? Sessions already imported stay.', () => { c.on = false; c.err = ''; FF.live = null; save(); openSettings('links'); }, 'Disconnect');
}
