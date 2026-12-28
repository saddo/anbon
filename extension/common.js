// 웹앱 index.html 과 같은 규칙이어야 같은 링크가 한 항목으로 합쳐진다.
export function normUrl(s) {
  try {
    const u = new URL(s);
    if (!/^https?:$/.test(u.protocol)) return '';
    for (const k of [...u.searchParams.keys()]) if (/^(utm_\w+|fbclid|gclid|igsh|igshid)$/i.test(k)) u.searchParams.delete(k);
    if (/(^|\.)(youtube\.com|youtu\.be)$/.test(u.hostname)) u.searchParams.delete('si');
    if (/^#?(:~:.*)?$/.test(u.hash)) u.hash = '';
    return u.href;
  } catch { return ''; }
}
export async function idOf(url) {
  const b = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(url));
  return 'u' + [...new Uint8Array(b)].slice(0, 12).map(x => x.toString(16).padStart(2, '0')).join('');
}
export const okApi = u => /^https:\/\/script\.google\.com\/macros\/s\/[\w-]+\/exec$/.test(u);
export const cleanTags = a => [...new Set(a.map(x => String(x).trim().replace(/^#+/, '').replace(/[\s,]+/g, '_').slice(0, 30)).filter(Boolean))].slice(0, 20);
export const conf = async () => (await chrome.storage.local.get('conf')).conf || null;

/** 대기열에 먼저 넣고 보낸다. 실패하면 남겨 두었다가 다시 보낸다. */
export async function enqueue(raw, title, tags = [], note = '') {
  const url = normUrl(raw);
  if (!url) return false;
  const id = await idOf(url), now = Date.now();
  const item = {id, url, title: (title || '').slice(0, 500), note, tags: cleanTags(tags), source: 'PC 확장', created: now, updated: now, read: false, readAt: 0, share: 'me', deleted: false, add: true};
  await navigator.locks.request('q', async () => {
    const {queue = {}} = await chrome.storage.local.get('queue');
    if (queue[id]) item.tags = cleanTags([...queue[id].tags, ...item.tags]);
    queue[id] = item;
    await chrome.storage.local.set({queue});
  });
  return true;
}
export function flush() {
  return navigator.locks.request('send', async () => {
    const c = await conf();
    if (!c) return {ok: false, error: 'conf'};
    const {queue = {}} = await chrome.storage.local.get('queue');
    const items = Object.values(queue).slice(0, 200);
    if (!items.length) return {ok: true};
    let r;
    try {
      r = await fetch(c.url, {method: 'POST', headers: {'Content-Type': 'text/plain;charset=utf-8'}, body: JSON.stringify({token: c.token, pull: false, items}), signal: AbortSignal.timeout(60000)}).then(x => x.json());
    } catch { r = {ok: false, error: 'net'}; }
    if (r.ok) await navigator.locks.request('q', async () => {
      const {queue: q = {}} = await chrome.storage.local.get('queue');
      for (const i of items) if (q[i.id] && q[i.id].updated === i.updated) delete q[i.id];
      await chrome.storage.local.set({queue: q});
    });
    const left = Object.keys((await chrome.storage.local.get('queue')).queue || {}).length;
    await chrome.action.setBadgeText({text: left ? String(left) : ''});
    return r;
  });
}
