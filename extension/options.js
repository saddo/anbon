import {okApi, conf, flush} from './common.js';
const $ = id => document.getElementById(id);
if (await conf()) $('m').textContent = '이미 연결되어 있습니다. 새 링크를 넣으면 바뀝니다.';
$('f').onsubmit = async e => {
  e.preventDefault();
  let c; try { c = JSON.parse(atob($('l').value.split('#c=').pop().trim())); } catch {}
  if (!Array.isArray(c) || !okApi(c[0]) || !c[1]) { $('m').textContent = '연결 링크가 아닙니다. 웹앱에서 다시 복사해 주세요.'; return; }
  $('m').textContent = '확인하는 중…';
  try {
    const r = await fetch(c[0], {method: 'POST', headers: {'Content-Type': 'text/plain;charset=utf-8'}, body: JSON.stringify({token: c[1], pull: false, items: []})}).then(x => x.json());
    if (!r.ok) throw new Error(r.error === 'auth' ? '비밀키가 맞지 않습니다.' : r.error);
    await chrome.storage.local.set({conf: {url: c[0], token: c[1]}});
    $('l').value = ''; $('m').textContent = '연결했습니다. 이제 아이콘을 누르면 저장됩니다.'; flush();
  } catch (err) { $('m').textContent = '연결하지 못했습니다: ' + err.message; }
};
