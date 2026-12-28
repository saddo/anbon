import {enqueue, flush, conf} from './common.js';
chrome.runtime.onInstalled.addListener(async () => {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create({id: 'link', title: '이 링크를 안본것에 저장', contexts: ['link']});
    chrome.contextMenus.create({id: 'page', title: '이 페이지를 안본것에 저장', contexts: ['page', 'selection', 'image']});
  });
  chrome.alarms.create('retry', {periodInMinutes: 5});
  if (!await conf()) chrome.runtime.openOptionsPage();
});
chrome.runtime.onStartup.addListener(() => { chrome.alarms.create('retry', {periodInMinutes: 5}); flush(); });
chrome.alarms.onAlarm.addListener(() => flush());
chrome.contextMenus.onClicked.addListener(async (info, tab) => {
  const link = info.menuItemId === 'link';
  const ok = await enqueue(link ? info.linkUrl : info.pageUrl, link ? (info.selectionText || '') : tab?.title);
  const id = tab?.id;
  if (!ok) return chrome.action.setBadgeText({text: '✕', tabId: id});
  await chrome.action.setBadgeText({text: '✓', tabId: id});
  setTimeout(() => chrome.action.setBadgeText({text: '', tabId: id}).catch(() => {}), 2500);
  await flush();
});
chrome.runtime.onMessage.addListener((m, _s, reply) => { if (m === 'flush') { flush().then(reply); return true; } });
