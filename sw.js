// 화면 파일을 기기에 보관해 인터넷 없이도 열리게 한다.
const CACHE = 'anbon-14', FILES = ['./index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES.map(f => new Request(f, {cache: 'reload'})))).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x !== CACHE).map(x => caches.delete(x)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin) return;
  if (e.request.mode === 'navigate' && !/\/(index\.html)?$/.test(u.pathname)) return; // 개인정보처리방침 같은 다른 페이지는 그대로 연다
  // 공유로 받은 링크(주소 뒤 내용)는 웹 호스팅 서버로 보내지 않는다
  const key = e.request.mode === 'navigate' ? './index.html' : e.request;
  e.respondWith((async () => {
    const c = await caches.open(CACHE), hit = await c.match(key);
    const net = fetch(key, {cache: 'no-cache'}).then(r => { if (r.ok) c.put(key, r.clone()); return r; });
    if (hit) { e.waitUntil(net.catch(() => {})); return hit; }
    return net;
  })());
});
