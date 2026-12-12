// Service worker: web jde spustit i bez sítě (data jsou šifrovaně v IndexedDB, odemkne se heslem).
// assets/ mají hash v názvu → z cache; stránka a ostatní soubory → nejdřív síť, bez ní cache. API (v1/) nikdy.
const CACHE = 'accountant-shell'
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()))
self.addEventListener('fetch', (e) => {
  const req = e.request
  if (req.method !== 'GET') return
  const url = new URL(req.url)
  if (url.origin !== location.origin) return
  const scope = new URL(self.registration.scope).pathname
  const rel = url.pathname.startsWith(scope) ? url.pathname.slice(scope.length) : url.pathname
  if (rel.startsWith('v1/') || rel.startsWith('.well-known/')) return
  const key = req.mode === 'navigate' ? scope : req
  if (rel.startsWith('assets/')) {
    e.respondWith(caches.open(CACHE).then(async (c) => (await c.match(req)) ?? fetch(req).then((r) => { if (r.ok) c.put(req, r.clone()); return r })))
    return
  }
  e.respondWith(caches.open(CACHE).then(async (c) => {
    try {
      const r = await fetch(req)
      if (r.ok) c.put(key, r.clone())
      return r
    } catch (err) {
      const hit = await c.match(key)
      if (hit) return hit
      throw err
    }
  }))
})
