const CACHE_NAME = 'familyrecipes-pwa-v1.3.0';
const STATIC_ASSETS = [
  '/app/',
  '/app/index.html',
  '/app/style.css',
  '/app/api.js',
  '/app/recipes.js',
  '/app/stock.js',
  '/app/meals.js',
  '/app/chat_profile.js',
  '/app/main.js',
  '/app/manifest.webmanifest',
  '/app-logo.png',
  '/app/assets/bg_scene_chill.webp',
  '/app/assets/bg_scene_freeze.webp',
  '/app/assets/bg_scene_pantry.webp'
];

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then(cache => cache.addAll(STATIC_ASSETS))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys().then(keys =>
      Promise.all(keys.filter(k => k !== CACHE_NAME).map(k => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/ws/')) return;

  // 图片与插画资源：缓存优先，极速加载
  if (url.pathname.endsWith('.webp') || url.pathname.endsWith('.png')) {
    event.respondWith(
      caches.match(req).then(hit => hit || fetch(req).then(res => {
        if (res.ok) {
          const clone = res.clone();
          caches.open(CACHE_NAME).then(c => c.put(req, clone));
        }
        return res;
      }))
    );
    return;
  }

  // HTML / JS / CSS：网络优先，发版后秒级更新，断网时退回缓存兜底
  event.respondWith(
    fetch(req).then(res => {
      if (res.ok) {
        const clone = res.clone();
        caches.open(CACHE_NAME).then(c => c.put(req, clone));
      }
      return res;
    }).catch(() => caches.match(req).then(hit => hit || caches.match('/app/index.html')))
  );
});
