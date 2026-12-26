'use strict';
/* ============================================================
   ui.js — navigation, dialogs, shared widgets, charts
   ============================================================ */
function toast(t) { const el = $('#toast'); el.textContent = t; el.classList.add('on'); clearTimeout(toast.h); toast.h = setTimeout(() => el.classList.remove('on'), 2400); }
let VIEW = 'home';
const RENDER = {};      // view name -> render function (filled by each view file)
function go(v, keepScroll) {
  VIEW = v;
  $$('nav.tabs button').forEach(b => b.classList.toggle('on', b.dataset.v === v));
  $$('.view').forEach(s => s.classList.toggle('on', s.id === 'v-' + v));
  render();
  if (!keepScroll) window.scrollTo({top: 0});
}
const TITLES = {home: 'Home', body: 'Body', train: 'Train', library: 'Library', progress: 'Progress'};
function renderAppbar() {
  $('#pageTitle').textContent = S.active && VIEW === 'train' ? 'Session' : TITLES[VIEW];
  const x = xpInfo();
  $('#lvChip').innerHTML = `${rankBadge(x.rank, 30)}<span><span class="t">LV ${x.level}</span><span class="xp"><i style="width:${x.into / x.need * 100}%"></i></span></span>`;
}
function render() {
  renderAppbar();
  renderSessionBar();
  if (RENDER[VIEW]) RENDER[VIEW]();
  checkMilestones();
}
function openModal(html) { $('#mbox').innerHTML = html; $('#modal').classList.add('on'); $('#modal').scrollTop = 0; document.body.style.overflow = 'hidden'; }
function closeModal() {
  $('#modal').classList.remove('on'); document.body.style.overflow = '';
  clearInterval(openModal.anim); if (openModal.onClose) { const f = openModal.onClose; openModal.onClose = null; f(); }
}
const modalOpen = () => $('#modal').classList.contains('on');
const mhead = t => `<div class="mhead"><h2>${t}</h2><button class="ib" data-close aria-label="Close">✕</button></div>`;
document.addEventListener('click', e => { if (e.target.closest('[data-close]')) closeModal(); });
$('#modal').addEventListener('click', e => { if (e.target.id === 'modal') closeModal(); });
document.addEventListener('keydown', e => { if (e.key === 'Escape' && modalOpen()) closeModal(); });

/* level-up / achievements */
function checkMilestones() {
  const x = xpInfo();
  if (x.level > (S.lastLevel || 1)) {
    S.lastLevel = x.level; save();
    const el = $('#levelup');
    el.innerHTML = `<div class="a">LEVEL UP</div><div class="b">LV ${x.level}</div><div class="c">RANK ${x.rank}</div>`;
    el.classList.remove('on'); void el.offsetWidth; el.classList.add('on');
    Native.vibrate('done'); Native.beep(660, 120, 1); setTimeout(() => Native.beep(990, 200, 1), 160);
  } else if (x.level < (S.lastLevel || 1)) { S.lastLevel = x.level; save(); }
  const on = achievements().filter(a => a.on).map(a => a.id);
  if (S.seenAch === null) { S.seenAch = on; save(); return; }
  const fresh = on.filter(id => !S.seenAch.includes(id));
  if (fresh.length) {
    S.seenAch = on; save();
    const a = achievements().find(a => a.id === fresh[0]);
    setTimeout(() => toast(`ACHIEVEMENT · ${a.icon} ${a.name.toUpperCase()} · +100 XP`), 600);
  }
}

/* anatomy helpers */
function paintTargets(root, p, s) {
  $$('.mus', root).forEach(el => { const m = el.dataset.m; el.style.fill = p.includes(m) ? '#ff4d4d' : s.includes(m) ? '#ffd166' : ''; });
}
function miniMap(p, s) { const d = document.createElement('div'); d.innerHTML = ANATOMY.svg({mini: true}); paintTargets(d, p, s); return d.innerHTML; }
function heatMap(el, F) { el.innerHTML = ANATOMY.svg(); $$('.mus', el).forEach(m => m.style.fill = fcol(F[m.dataset.m])); }
const tags = e => e.p.map(m => `<span class="tag tp">${ANATOMY.NAMES[m]}</span>`).join('') + e.s.map(m => `<span class="tag ts">${ANATOMY.NAMES[m]}</span>`).join('');
const thumb = (e, cls = '') => img(e) ? `<img class="${cls}" src="${img(e)}" loading="lazy" alt="">` : `<span class="thumb ${cls}"></span>`;
const unit = () => S.settings.unit;

/* ring gauge */
function ring(pct, label, sub, col = fcol(100 - pct), o = {}) {
  const r = 41, c = 2 * Math.PI * r, v = clamp(pct, 0, 100) / 100, w = o.w || 9;
  return `<svg class="ring" viewBox="0 0 100 100"><circle cx="50" cy="50" r="${r}" fill="none" stroke="rgba(255,255,255,.07)" stroke-width="${w}"/>
    <circle cx="50" cy="50" r="${r}" fill="none" stroke="${col}" stroke-width="${w}" stroke-linecap="round" stroke-dasharray="${Math.max(.01, c * v)} ${c}" transform="rotate(-90 50 50)" style="filter:drop-shadow(0 0 5px ${col})"/>
    ${o.icon ? `<text x="50" y="${sub ? 44 : 50}" text-anchor="middle" dominant-baseline="central" font-size="22">${o.icon}</text>` : `<text class="rv" x="50" y="${sub ? 49 : 52}" text-anchor="middle" dominant-baseline="central" fill="#fff" font-size="${o.fs || 25}">${label}</text>`}
    ${sub ? `<text x="50" y="${o.icon ? 68 : 70}" text-anchor="middle" fill="#8395b8" font-size="10" font-weight="700" letter-spacing="1.6">${sub}</text>` : ''}</svg>`;
}

let GID = 0;   // unique ids for SVG gradients (one inside a hidden view would not render elsewhere)
/* line chart: pts [{t, v}], drawn at the element's real width */
function lineChart(el, pts, o = {}) {
  const W = Math.max(260, el.clientWidth || 320), Hh = o.h || 170, L = 38, R = 10, T = 10, B = 22;
  if (pts.length < 1) { el.innerHTML = `<div class="empty sm">${o.empty || 'Not enough data yet.'}</div>`; return; }
  const xs = pts.map(p => p.t), ys = pts.map(p => p.v).concat(o.avg ? o.avg.map(p => p.v) : []);
  let x0 = Math.min(...xs), x1 = Math.max(...xs); if (x0 === x1) { x0 -= DAY; x1 += DAY; }
  let y0 = Math.min(...ys), y1 = Math.max(...ys); const padY = (y1 - y0) * .15 || Math.max(1, y1 * .05); y0 -= padY; y1 += padY;
  if (o.zero) y0 = Math.min(0, y0);
  const X = t => L + (t - x0) / (x1 - x0) * (W - L - R), Y = v => T + (1 - (v - y0) / (y1 - y0)) * (Hh - T - B);
  const path = arr => arr.map((p, i) => (i ? 'L' : 'M') + X(p.t).toFixed(1) + ',' + Y(p.v).toFixed(1)).join('');
  const id = 'c' + (++GID);
  let g = `<defs><linearGradient id="${id}a" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="rgba(110,120,255,.38)"/><stop offset="1" stop-color="rgba(77,163,255,0)"/></linearGradient>
    <linearGradient id="${id}l" gradientUnits="userSpaceOnUse" x1="${L}" y1="0" x2="${W - R}" y2="0"><stop offset="0" stop-color="#4da3ff"/><stop offset="1" stop-color="#8b6cff"/></linearGradient></defs>`;
  for (let i = 0; i <= 3; i++) { const v = y0 + (y1 - y0) * i / 3, y = Y(v); g += `<line class="ax" x1="${L}" x2="${W - R}" y1="${y}" y2="${y}"/><text class="lb" x="${L - 5}" y="${y + 3}" text-anchor="end">${round(v, v < 10 ? 1 : 0)}</text>`; }
  const ticks = W < 420 ? 3 : 5;
  for (let i = 0; i < ticks; i++) { const t = x0 + (x1 - x0) * i / (ticks - 1); g += `<text class="lb" x="${X(t)}" y="${Hh - 6}" text-anchor="${i === 0 ? 'start' : i === ticks - 1 ? 'end' : 'middle'}">${fmtDate(t)}</text>`; }
  if (pts.length > 1) g += `<path class="ar" fill="url(#${id}a)" d="${path(pts)}L${X(pts[pts.length - 1].t)},${Y(y0)}L${X(pts[0].t)},${Y(y0)}Z"/><path class="ln" stroke="url(#${id}l)" d="${path(pts)}"/>`;
  if (o.avg && o.avg.length > 1) g += `<path class="ln2" d="${path(o.avg)}"/>`;
  if (pts.length <= 40) pts.forEach(p => g += `<circle class="pt" cx="${X(p.t)}" cy="${Y(p.v)}" r="3"><title>${fmtDate(p.t)}: ${round(p.v, 1)}</title></circle>`);
  el.innerHTML = `<svg class="chart" width="${W}" height="${Hh}" viewBox="0 0 ${W} ${Hh}">${g}</svg>`;
}
/* bar chart: [{label, v, hi}] */
function barChart(el, bars, o = {}) {
  const W = Math.max(260, el.clientWidth || 320), Hh = o.h || 150, L = 34, B = 20, T = 8;
  const mx = Math.max(1, ...bars.map(b => b.v)), bw = (W - L - 6) / bars.length;
  const id = 'b' + (++GID);
  let g = '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8b6cff"/><stop offset="1" stop-color="#3b82f6"/></linearGradient></defs>';
  for (let i = 0; i <= 2; i++) { const v = mx * i / 2, y = T + (1 - i / 2) * (Hh - T - B); g += `<line class="ax" x1="${L}" x2="${W}" y1="${y}" y2="${y}"/><text class="lb" x="${L - 5}" y="${y + 3}" text-anchor="end">${v >= 1000 ? round(v / 1000, 1) + 'k' : round(v)}</text>`; }
  bars.forEach((b, i) => {
    const h = b.v / mx * (Hh - T - B), x = L + i * bw + bw * .15;
    g += `<rect class="bar ${b.hi ? 'hi' : ''}" fill="url(#${id})" x="${x}" y="${Hh - B - h}" width="${bw * .7}" height="${Math.max(0, h)}" rx="${Math.min(4, bw * .2)}"><title>${b.label}: ${fmtNum(b.v)}</title></rect>`;
    if (bars.length <= 8 || i % Math.ceil(bars.length / 6) === 0) g += `<text class="lb" x="${x + bw * .35}" y="${Hh - 6}" text-anchor="middle">${b.label}</text>`;
  });
  el.innerHTML = `<svg class="chart" width="${W}" height="${Hh}" viewBox="0 0 ${W} ${Hh}">${g}</svg>`;
}
/* re-draw charts when the layout width changes */
const CHARTS = new Set();
const chartRO = new ResizeObserver(() => { clearTimeout(chartRO.h); chartRO.h = setTimeout(() => CHARTS.forEach(f => f()), 150); });
function chart(el, draw) { const f = () => document.body.contains(el) ? draw() : CHARTS.delete(f); CHARTS.add(f); draw(); }
chartRO.observe(document.body);

/* simple in-app number prompt (works the same in the browser and the Android app) */
function askNumber(title, value, cb, o = {}) {
  openModal(`${mhead(esc(title))}<input class="f" id="askN" type="${o.text ? 'text' : 'number'}" inputmode="${o.text ? 'text' : 'decimal'}" value="${esc(value ?? '')}" style="width:100%" ${o.placeholder ? `placeholder="${esc(o.placeholder)}"` : ''}>
    <div class="row mt"><span class="grow"></span><button class="btn" data-close>Cancel</button><button class="btn pri" id="askOk">OK</button></div>`);
  const i = $('#askN'); i.focus(); i.select && i.select();
  const ok = () => { const v = i.value.trim(); if (v === '' && !o.allowEmpty) return; closeModal(); cb(o.text ? v : +v); };
  $('#askOk').onclick = ok; i.onkeydown = e => { if (e.key === 'Enter') ok(); };
}
function askConfirm(text, cb, yes = 'Yes') {
  openModal(`${mhead('Confirm')}<div>${text}</div><div class="row mt"><span class="grow"></span><button class="btn" data-close>Cancel</button><button class="btn warn" id="cfOk">${yes}</button></div>`);
  $('#cfOk').onclick = () => { closeModal(); cb(); };
}
