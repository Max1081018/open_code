/* OpenStream service worker.
 * - App shell: every built JS/CSS chunk (except the large player engines) is
 *   precached at install, so the app opens instantly and fully offline.
 * - Artwork (TMDB, Internet Archive thumbnails, cover art): cache-first with a
 *   bounded LRU, so revisits cost no data.
 * - Media, manifests and API responses are never cached here: video is far too
 *   large, and API data has its own TTL cache in IndexedDB.
 */
const VERSION = '__VERSION__';
const SHELL = `os-shell-${VERSION}`;
const ART = 'os-art-v1';
const ART_MAX = 400;
const PRECACHE = __PRECACHE__;
const LAZY_ENGINES = /\/assets\/(hls|dash|supabase)-/;

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(SHELL).then((c) => c.addAll(['./', './index.html', ...PRECACHE])).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches
      .keys()
      .then((ks) => Promise.all(ks.filter((k) => k.startsWith('os-shell-') && k !== SHELL).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

const isArt = (u) =>
  (u.hostname === 'image.tmdb.org' || (u.hostname === 'archive.org' && u.pathname.startsWith('/services/img/')) || u.hostname.endsWith('coverartarchive.org') || u.hostname.endsWith('archive.org') && /\/(thumbs|__ia_thumb)/.test(u.pathname));

async function trimArt() {
  const c = await caches.open(ART);
  const keys = await c.keys();
  for (let i = 0; i < keys.length - ART_MAX; i++) await c.delete(keys[i]);
}

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin === location.origin) {
    if (req.mode === 'navigate') {
      // Network first so updates arrive; cached shell when offline.
      e.respondWith(fetch(req).catch(() => caches.match('./index.html', { ignoreVary: true })));
      return;
    }
    if (url.pathname.includes('/assets/') || url.pathname.includes('/icons/')) {
      // Hashed assets never change: cache-first. Player engines are cached on first use.
      e.respondWith(
        caches.match(req, { ignoreVary: true }).then(
          (hit) =>
            hit ||
            fetch(req).then((res) => {
              if (res.ok && (LAZY_ENGINES.test(url.pathname) || url.pathname.includes('/icons/'))) {
                const copy = res.clone();
                caches.open(SHELL).then((c) => c.put(req, copy));
              }
              return res;
            }),
        ),
      );
    }
    return;
  }
  if (req.destination === 'image' && isArt(url)) {
    e.respondWith(
      caches.open(ART).then(async (c) => {
        const hit = await c.match(req);
        if (hit) return hit;
        try {
          const res = await fetch(req);
          // Opaque (no-cors) image responses are fine to store and replay for <img>.
          if (res.ok || res.type === 'opaque') {
            c.put(req, res.clone()).then(trimArt);
          }
          return res;
        } catch (err) {
          return hit || Response.error();
        }
      }),
    );
  }
});
