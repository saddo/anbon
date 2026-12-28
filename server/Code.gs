/**
 * 안본것 - 읽을거리 저장 서버 (구글 시트 + Apps Script)
 * 처음 한 번: 함수 목록에서 setup 을 골라 실행 → 권한 허용 → 실행 로그에 나온 비밀키를 보관
 * 그다음: 배포 > 새 배포 > 웹 앱 (실행: 나 / 액세스: 모든 사용자)
 */
var SHEET = '읽을거리';
var HEAD = ['상태', '제목', '태그', '메모', '주소', '출처', '저장일시', '본일시', '삭제', 'id', 'updated', 'rev', 'data'];
var C = {STATE: 1, TITLE: 2, TAGS: 3, NOTE: 4, ID: 10, UPDATED: 11, REV: 12, DATA: 13};

function onOpen() {
  SpreadsheetApp.getUi().createMenu('안본것').addItem('비밀키 보기', 'showKey').addToUi();
}

function setup() {
  var p = PropertiesService.getScriptProperties();
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  p.setProperty('SSID', ss.getId());
  if (!p.getProperty('TOKEN')) p.setProperty('TOKEN', (Utilities.getUuid() + Utilities.getUuid()).replace(/-/g, ''));
  if (!p.getProperty('EPOCH')) p.setProperty('EPOCH', Utilities.getUuid());
  if (!p.getProperty('REV')) p.setProperty('REV', '0');
  var sh = ss.getSheetByName(SHEET);
  if (!sh) {
    sh = ss.insertSheet(SHEET);
    sh.getRange(1, 1, 1, HEAD.length).setValues([HEAD]).setFontWeight('bold');
    sh.setFrozenRows(1);
    sh.getRange(1, 1, sh.getMaxRows(), HEAD.length).setNumberFormat('@');
    sh.setColumnWidth(C.TITLE, 360);
    sh.hideColumns(C.ID, HEAD.length - C.ID + 1);
  }
  Logger.log('비밀키: ' + p.getProperty('TOKEN'));
}

function showKey() {
  var t = PropertiesService.getScriptProperties().getProperty('TOKEN');
  SpreadsheetApp.getUi().alert(t ? '비밀키 (남에게 알려 주지 마세요)\n\n' + t : '먼저 setup 을 실행해 주세요.');
}

/** 비밀키가 새어 나갔을 때 실행. 모든 기기에서 새 키로 다시 연결해야 한다. */
function resetKey() {
  PropertiesService.getScriptProperties().deleteProperty('TOKEN');
  setup();
}

function doGet() { return json_({ok: true, app: 'anbon'}); }

function doPost(e) {
  try {
    var req = JSON.parse(e.postData.contents);
    var p = PropertiesService.getScriptProperties();
    var token = p.getProperty('TOKEN');
    if (!token || String(req.token) !== token) return json_({ok: false, error: 'auth'});
    return json_(sync_(req, p));
  } catch (err) {
    return json_({ok: false, error: String(err && err.message || err)});
  }
}

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

/**
 * req: {epoch, since, items:[...], pull:false 이면 목록을 돌려주지 않음(확장용)}
 * 같은 항목은 updated 가 나중인 쪽을 따른다. add 항목은 태그·메모를 합친다.
 */
function sync_(req, p) {
  var epoch = p.getProperty('EPOCH');
  var since = req.epoch === epoch ? Number(req.since) || 0 : 0;
  var incoming = (req.items || []).slice(0, 500).map(clean_).filter(Boolean);
  if (!incoming.length && since > 0 && since === Number(p.getProperty('REV'))) {
    return {ok: true, epoch: epoch, rev: since, items: []};
  }
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  var out;
  try {
    out = merge_(incoming, epoch, since, p, req.pull !== false);
  } finally {
    lock.releaseLock();
  }
  var need = incoming.filter(function (i) { return i.url && !i.title && !i.deleted; }).slice(0, 5);
  if (need.length) {
    var titles = fetchTitles_(need);
    var ids = Object.keys(titles);
    if (ids.length) {
      lock.waitLock(20000);
      try {
        var t = applyTitles_(titles, p);
        out.rev = t.rev;
        if (req.pull !== false) {
          var by = {};
          out.items.concat(t.items).forEach(function (i) { by[i.id] = i; });
          out.items = Object.keys(by).map(function (k) { return by[k]; });
        }
      } finally {
        lock.releaseLock();
      }
    }
  }
  return out;
}

function sheet_() {
  var id = PropertiesService.getScriptProperties().getProperty('SSID');
  var sh = SpreadsheetApp.openById(id).getSheetByName(SHEET);
  if (!sh) throw new Error('시트 "' + SHEET + '"가 없습니다. setup 을 실행하세요.');
  return sh;
}

function load_(sh) {
  var n = sh.getLastRow() - 1;
  var rows = n > 0 ? sh.getRange(2, C.DATA, n, 1).getValues() : [];
  var map = {};
  rows.forEach(function (r, i) {
    try { var o = JSON.parse(r[0]); map[o.id] = {row: i + 2, item: o}; } catch (err) { /* 손상된 줄은 건너뜀 */ }
  });
  return {map: map, count: rows.length};
}

function merge_(incoming, epoch, since, p, pull) {
  var rev = Number(p.getProperty('REV')) || 0;
  var sh = sheet_();
  var db = load_(sh), map = db.map;
  var changed = {}, answer = {};
  incoming.forEach(function (n) {
    var cur = map[n.id] && map[n.id].item;
    var add = n.add;
    delete n.add;
    if (cur && add) {
      if (!cur.deleted) {
        n.tags = union_(cur.tags, n.tags);
        n.note = n.note || cur.note;
        n.title = n.title || cur.title;
      }
      n.updated = Math.max(n.updated, cur.updated + 1);
    } else if (cur && cur.updated >= n.updated) {
      answer[n.id] = true; // 서버 쪽이 최신이니 서버 내용을 돌려준다
      return;
    }
    n.rev = ++rev;
    if (map[n.id]) map[n.id].item = n; else map[n.id] = {row: 0, item: n};
    changed[n.id] = true;
  });
  save_(sh, map, Object.keys(changed), db.count);
  p.setProperty('REV', String(rev));
  var items = !pull ? [] : Object.keys(map).map(function (k) { return map[k].item; })
    .filter(function (i) { return i.rev > since || answer[i.id]; });
  return {ok: true, epoch: epoch, rev: rev, items: items};
}

function save_(sh, map, ids, count) {
  var fresh = ids.filter(function (id) { return !map[id].row; });
  var old = ids.filter(function (id) { return map[id].row; });
  old.forEach(function (id) {
    sh.getRange(map[id].row, 1, 1, HEAD.length).setValues([row_(map[id].item)]);
  });
  if (fresh.length) {
    var start = count + 2;
    var need = start + fresh.length - 1 - sh.getMaxRows();
    if (need > 0) sh.insertRowsAfter(sh.getMaxRows(), need + 100);
    sh.getRange(start, 1, fresh.length, HEAD.length).setNumberFormat('@')
      .setValues(fresh.map(function (id) { return row_(map[id].item); }));
  }
}

function row_(i) {
  return [i.read ? '봄' : '안봄', txt_(i.title), txt_(i.tags.join(', ')), txt_(i.note), txt_(i.url), txt_(i.source),
    day_(i.created), i.read ? day_(i.readAt) : '', i.deleted ? '삭제됨' : '', i.id, String(i.updated), String(i.rev), JSON.stringify(i)];
}

/** = + - @ 로 시작하는 제목이 수식으로 실행되지 않게 한다 */
function txt_(s) { return /^[=+\-@']/.test(s || '') ? "'" + s : (s || ''); }
function day_(t) { return t ? Utilities.formatDate(new Date(t), 'Asia/Seoul', 'yyyy-MM-dd HH:mm') : ''; }

function clean_(i) {
  if (!i || !/^[a-z0-9]{6,40}$/.test(String(i.id))) return null;
  var now = Date.now();
  function s(v, n) { return String(v == null ? '' : v).slice(0, n); }
  function t(v) { v = Number(v) || 0; return Math.min(Math.max(v, 0), now + 60000); }
  var url = s(i.url, 4000);
  var o = {
    id: String(i.id), url: /^https?:\/\//i.test(url) ? url : '', title: s(i.title, 500).trim(), note: s(i.note, 5000),
    tags: union_([], i.tags), source: s(i.source, 40), created: t(i.created) || now, updated: t(i.updated) || now,
    read: !!i.read, readAt: i.read ? t(i.readAt) || now : 0, share: 'me', deleted: !!i.deleted
  };
  if (i.add) o.add = true;
  return o;
}

function union_(a, b) {
  var out = [];
  (a || []).concat(Array.isArray(b) ? b : []).forEach(function (x) {
    x = String(x).replace(/^#+/, '').replace(/[\s,]+/g, '_').slice(0, 30);
    if (x && out.indexOf(x) < 0 && out.length < 20) out.push(x);
  });
  return out;
}

/** 제목 없이 주소만 온 링크의 제목을 가져온다. 실패하면 비워 둔다. */
function fetchTitles_(items) {
  var got = {};
  items.forEach(function (i) {
    try {
      var r = UrlFetchApp.fetch(i.url, {muteHttpExceptions: true, followRedirects: true, headers: {'User-Agent': 'Mozilla/5.0 (compatible; anbon/1.0)'}});
      if (r.getResponseCode() >= 400) return;
      var h = r.getHeaders(), type = String(h['Content-Type'] || h['content-type'] || '');
      if (type && !/html/i.test(type)) return;
      var html = r.getContentText('UTF-8');
      var cs = (type + ' ' + html.slice(0, 3000)).match(/charset=["']?([\w-]+)/i);
      if (cs && !/utf-?8/i.test(cs[1])) html = r.getContentText(cs[1]);
      var title = title_(html);
      if (title) got[i.id] = title;
    } catch (err) { /* 접속을 막은 사이트 */ }
  });
  return got;
}

function title_(html) {
  var metas = html.match(/<meta\b[^>]*>/gi) || [], raw = '';
  for (var k = 0; k < metas.length && !raw; k++) {
    if (/(property|name)\s*=\s*["']og:title["']/i.test(metas[k])) {
      var m = metas[k].match(/content\s*=\s*"([^"]*)"/i) || metas[k].match(/content\s*=\s*'([^']*)'/i);
      raw = m ? m[1] : '';
    }
  }
  if (!raw) { var t = html.match(/<title\b[^>]*>([\s\S]*?)<\/title>/i); raw = t ? t[1] : ''; }
  return raw.replace(/&#x([0-9a-f]+);/gi, function (_, x) { return String.fromCodePoint(parseInt(x, 16)); })
    .replace(/&#(\d+);/g, function (_, x) { return String.fromCodePoint(Number(x)); })
    .replace(/&quot;/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&')
    .replace(/\s+/g, ' ').trim().slice(0, 300);
}

function applyTitles_(titles, p) {
  var sh = sheet_(), db = load_(sh), rev = Number(p.getProperty('REV')) || 0, ids = [];
  Object.keys(titles).forEach(function (id) {
    var e = db.map[id];
    if (!e || e.item.title || e.item.deleted) return;
    e.item.title = titles[id];
    e.item.updated += 1;
    e.item.rev = ++rev;
    ids.push(id);
  });
  save_(sh, db.map, ids, db.count);
  p.setProperty('REV', String(rev));
  return {rev: rev, items: ids.map(function (id) { return db.map[id].item; })};
}

/** 시트에서 상태·제목·태그·메모를 직접 고치면 폰과 PC에도 반영한다 */
function onEdit(e) {
  var r = e.range, sh = r.getSheet();
  if (sh.getName() !== SHEET || r.getColumn() > C.NOTE || r.getLastRow() < 2) return;
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var p = PropertiesService.getScriptProperties(), rev = Number(p.getProperty('REV')) || 0;
    for (var row = Math.max(2, r.getRow()); row <= r.getLastRow(); row++) {
      var item;
      try { item = JSON.parse(sh.getRange(row, C.DATA).getValue()); } catch (err) { continue; }
      var v = sh.getRange(row, 1, 1, C.NOTE).getDisplayValues()[0];
      var read = v[0].trim() === '봄';
      if (read && !item.read) item.readAt = Date.now();
      if (!read) item.readAt = 0;
      item.read = read;
      item.title = v[1].slice(0, 500);
      item.tags = union_([], v[2].split(/[,#]/).map(function (x) { return x.trim(); }));
      item.note = v[3].slice(0, 5000);
      item.updated = Math.max(Date.now(), item.updated + 1);
      item.rev = ++rev;
      sh.getRange(row, 1, 1, HEAD.length).setValues([row_(item)]);
    }
    p.setProperty('REV', String(rev));
  } finally {
    lock.releaseLock();
  }
}
