// CaTop – funciona sin internet. Cambia VERSION cada vez que subas una versión nueva.
const VERSION = 'catop-limpia-2.79', TESELAS = 'catop-teselas';
const ARCHIVOS = ['./', './index.html', './xlsx.full.min.js', './manifest.webmanifest', './icon-192.png', './icon-512.png', './icon-maskable.png'];
self.addEventListener('install', e => { e.waitUntil(caches.open(VERSION).then(c => c.addAll(ARCHIVOS.map(u => new Request(u, { cache: 'reload' })))).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('catop-limpia-') && k !== VERSION).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', e => {
  const r = e.request; if (r.method !== 'GET') return;
  const u = new URL(r.url);
  if (u.origin === location.origin) {
    // la página: primero internet (para recibir versiones nuevas), si no hay, la guardada
    if (r.mode === 'navigate') { e.respondWith(fetch(r, { cache: 'no-cache' }).then(res => { const cp = res.clone(); caches.open(VERSION).then(c => c.put('./index.html', cp)); return res; }).catch(() => caches.match('./index.html'))); return; }
    e.respondWith(caches.match(r).then(m => m || fetch(r)));
  } else if (u.hostname === 'server.arcgisonline.com' || u.hostname === 'tile.openstreetmap.org') {
    // fondo del mapa: lo ya visto queda guardado para usarlo sin señal
    e.respondWith(caches.open(TESELAS).then(c => c.match(r).then(m => m || fetch(r).then(res => { if (res.ok) c.put(r, res.clone()); return res; }))));
  } else if (u.hostname.includes('fonts.g')) {
    e.respondWith(caches.open(VERSION).then(c => c.match(r).then(m => m || fetch(r).then(res => { c.put(r, res.clone()); return res; }).catch(() => m))));
  }
});
