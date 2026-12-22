'use strict';
/* ============================================================
   native.js — phone features. Inside the Android app the Capacitor
   plugins are used; in a browser it falls back to web APIs or does nothing.
   ============================================================ */
const NATIVE = !!(window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform());
const CAP = window.capacitorExports;
const PL = {};
if (NATIVE && CAP && CAP.registerPlugin) {
  ['App', 'Haptics', 'LocalNotifications', 'KeepAwake', 'Filesystem', 'Share'].forEach(n => { PL[n] = CAP.registerPlugin(n); });
}
const Native = {
  _ctx: null, _lock: null, _perm: null,
  vibrate(kind = 'light') {
    if (!S.settings.vibrate) return;
    if (PL.Haptics) {
      if (kind === 'done') PL.Haptics.notification({type: 'SUCCESS'}).catch(() => {});
      else PL.Haptics.impact({style: kind === 'heavy' ? 'HEAVY' : kind === 'medium' ? 'MEDIUM' : 'LIGHT'}).catch(() => {});
    } else if (navigator.vibrate) navigator.vibrate(kind === 'heavy' ? [180, 80, 180] : kind === 'done' ? [60, 50, 120] : 25);
  },
  /* WebAudio must be unlocked by a tap; main.js calls unlock() on the first click */
  unlock() {
    if (this._ctx) return;
    try { this._ctx = new (window.AudioContext || window.webkitAudioContext)(); } catch (e) {}
  },
  beep(freq = 880, ms = 160, times = 1) {
    if (!S.settings.sound || !this._ctx) return;
    const c = this._ctx; if (c.state === 'suspended') c.resume();
    for (let i = 0; i < times; i++) {
      const o = c.createOscillator(), g = c.createGain(), t0 = c.currentTime + i * (ms + 90) / 1000;
      o.type = 'square'; o.frequency.value = freq; o.connect(g); g.connect(c.destination);
      g.gain.setValueAtTime(.0001, t0); g.gain.exponentialRampToValueAtTime(.18, t0 + .01);
      g.gain.exponentialRampToValueAtTime(.0001, t0 + ms / 1000); o.start(t0); o.stop(t0 + ms / 1000 + .02);
    }
  },
  async keepAwake(on) {
    if (on && !S.settings.awake) return;
    try {
      if (PL.KeepAwake) { await (on ? PL.KeepAwake.keepAwake() : PL.KeepAwake.allowSleep()); return; }
      if (on && 'wakeLock' in navigator && !this._lock) { this._lock = await navigator.wakeLock.request('screen'); this._lock.addEventListener('release', () => this._lock = null); }
      if (!on && this._lock) { await this._lock.release(); this._lock = null; }
    } catch (e) {}
  },
  async notifyPerm() {
    if (!PL.LocalNotifications) return false;
    if (this._perm) return true;
    try {
      let p = await PL.LocalNotifications.checkPermissions();
      if (p.display !== 'granted') p = await PL.LocalNotifications.requestPermissions();
      this._perm = p.display === 'granted'; return this._perm;
    } catch (e) { return false; }
  },
  async notifyAt(id, when, title, body) {
    if (!(await this.notifyPerm())) return;
    try { await PL.LocalNotifications.schedule({notifications: [{id, title, body, schedule: {at: new Date(when), allowWhileIdle: true}}]}); } catch (e) {}
  },
  cancel(id) { if (PL.LocalNotifications) PL.LocalNotifications.cancel({notifications: [{id}]}).catch(() => {}); },
  /* daily training reminders: ids 100–106, one per weekday */
  async scheduleReminders() {
    if (!PL.LocalNotifications) return false;
    try { await PL.LocalNotifications.cancel({notifications: [0, 1, 2, 3, 4, 5, 6].map(d => ({id: 100 + d}))}); } catch (e) {}
    const r = S.settings.remind;
    if (!r.on) return true;
    if (!(await this.notifyPerm())) return false;
    const [hour, minute] = r.time.split(':').map(Number);
    const n = r.days.map(d => {
      const w = S.schedule[d] && S.workouts.find(x => x.id === S.schedule[d]);
      return {id: 100 + d, title: 'THE SYSTEM — Daily quest', body: w ? `Today: ${w.name}. Your muscles are waiting.` : 'Train, hydrate, log your day. Level up.',
        schedule: {on: {weekday: d + 1, hour, minute}, allowWhileIdle: true}};
    });
    try { await PL.LocalNotifications.schedule({notifications: n}); return true; } catch (e) { return false; }
  },
  async shareFile(name, data, mime = 'application/json') {
    if (PL.Filesystem && PL.Share) {
      const r = await PL.Filesystem.writeFile({path: name, data, directory: 'CACHE', encoding: 'utf8'});
      await PL.Share.share({title: name, files: [r.uri]});
      return;
    }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([data], {type: mime})); a.download = name; a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
  },
};
