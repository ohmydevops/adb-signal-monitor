// Cache only the interface. Never replay phone data or network requests.
const cacheName = 'signal-shell-v1'
const assets = ['/', '/icon-192.png', '/icon-512.png', '/manifest.webmanifest']
self.addEventListener('install', event => event.waitUntil(
  caches.open(cacheName).then(cache => cache.addAll(assets)).then(() => self.skipWaiting())
))
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))
self.addEventListener('fetch', event => {
  const url = new URL(event.request.url)
  if (event.request.method !== 'GET' || url.origin !== self.location.origin ||
      !assets.includes(url.pathname) || url.search) return
  event.respondWith((async () => {
    const cache = await caches.open(cacheName)
    try {
      const response = await fetch(event.request)
      if (response.ok) await cache.put(event.request, response.clone()).catch(() => {})
      return response
    } catch {
      return await cache.match(event.request) || Response.error()
    }
  })())
})
