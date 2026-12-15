const CACHE_NAME = 'familyrecipes-pwa-v1.3.4';
const STATIC_ASSETS = [
  '/app/',
  '/app/index.html',
  '/app/style.css',
  '/app/api.js',
  '/app/qr.js',
  '/app/drawer_pages.js',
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

// ==================== Web Push 离线锁屏系统通知（支持 iOS 16.4+ 主屏幕模式 & 桌面/安卓浏览器） ====================
self.addEventListener('push', event => {
  let payload = { title: '家肴', body: '收到一条新的家庭动态', url: '/app/' };
  if (event.data) {
    try {
      payload = { ...payload, ...event.data.json() };
    } catch {
      payload.body = event.data.text() || payload.body;
    }
  }
  event.waitUntil(
    self.registration.showNotification(payload.title || '家肴', {
      body: payload.body || '',
      icon: '/app-logo.png',
      badge: '/app-logo.png',
      tag: payload.groupId ? `fr-group-${payload.groupId}` : 'fr-push',
      renotify: true,
      data: { url: payload.url || '/app/', groupId: payload.groupId || null }
    })
  );
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const targetUrl = event.notification.data?.url || '/app/';
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(clientList => {
      for (const client of clientList) {
        if (client.url.includes('/app') && 'focus' in client) {
          client.navigate(targetUrl).catch(() => {});
          return client.focus();
        }
      }
      return self.clients.openWindow(targetUrl);
    })
  );
});
