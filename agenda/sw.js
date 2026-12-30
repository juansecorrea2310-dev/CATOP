// La Agenda de Obra se movió a /agenda/ (fuera de CaTop). Este programa de fondo se elimina solo.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('agenda-')).map(k => caches.delete(k)))).then(() => self.registration.unregister())); });
