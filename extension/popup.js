import {enqueue, conf, cleanTags} from './common.js';
const $ = id => document.getElementById(id);
const [tab] = await chrome.tabs.query({active: true, currentWindow: true});
const {recent = []} = await chrome.storage.local.get('recent');
const say = r => $('st').textContent = r?.ok ? '저장했습니다 ✓' : r?.error === 'auth' ? '비밀키가 맞지 않습니다. 설정을 확인하세요.' : '보관했습니다. 연결되면 자동으로 보냅니다.';
async function save(tags) {
  const ok = await enqueue(tab.url || '', tab.title, tags);
  if (!ok) { $('st').textContent = '이 페이지는 저장할 수 없습니다.'; $('f').hidden = true; return; }
  say(await chrome.runtime.sendMessage('flush'));
}
const picked = new Set();
async function tagIt(list) {
  list = cleanTags(list); if (!list.length) return;
  list.forEach(t => picked.add(t));
  $('st').textContent = '태그 저장 중…';
  await chrome.storage.local.set({recent: [...new Set([...list, ...recent])].slice(0, 8)});
  await save([...picked]);
}
$('ti').textContent = tab.title || '';
$('f').onsubmit = async e => { e.preventDefault(); await tagIt($('tag').value.split(/[,#]/)); if ($('st').textContent.includes('✓')) setTimeout(() => close(), 700); };
for (const t of recent) { const b = document.createElement('button'); b.type = 'button'; b.textContent = '#' + t; b.onclick = () => { b.disabled = true; tagIt([t]); }; $('rec').append(b); }
if (await conf()) { $('tag').focus(); await save([]); } else { $('st').textContent = '먼저 연결 설정이 필요합니다.'; chrome.runtime.openOptionsPage(); }
