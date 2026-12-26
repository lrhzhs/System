/* THE SYSTEM — Training: offline shell + cache of exercise photos you have viewed */
const CACHE = 'training-v5';
const IMGS = 'training-img-v1';
const ASSETS = ['./', './index.html', './app.css', './capacitor.js', './anatomy.js', './exercises.json', './manifest.webmanifest',
                './js/core.js', './js/native.js', './js/ui.js', './js/home.js', './js/body.js', './js/library.js',
                './js/train.js', './js/progress.js', './js/settings.js', './js/forest.js', './js/main.js',
                './fonts/rajdhani-500.woff2', './fonts/rajdhani-600.woff2', './fonts/rajdhani-700.woff2', './fonts/inter-var.woff2',
                './icon-192.png', './icon-512.png', './icon-maskable.png', './apple-touch-icon.png'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(ASSETS)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys()
    .then(ks => Promise.all(ks.filter(k => k !== CACHE && k !== IMGS).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET') return;
  const url = new URL(e.request.url);
  if (url.hostname === 'raw.githubusercontent.com' && url.pathname.includes('/free-exercise-db/')) {
    // photos never change: cache first
    e.respondWith(caches.open(IMGS).then(c => c.match(e.request).then(hit => hit ||
      fetch(e.request).then(r => { if (r.ok || r.type === 'opaque') c.put(e.request, r.clone()); return r; }))));
    return;
  }
  if (url.origin !== location.origin) return;
  e.respondWith(
    fetch(e.request)
      .then(r => { if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); } return r; })
      .catch(() => caches.match(e.request).then(r => r || caches.match('./index.html')))
  );
});
