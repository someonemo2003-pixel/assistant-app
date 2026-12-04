// Nova for Edge: talks to Nova on this phone (127.0.0.1 only). Reports tabs, runs Nova's commands.
// Never reads password fields or cookies, and never types into a password field.
const NOVA = 'http://127.0.0.1:47613';
let running = false;
let reportTimer = null;

async function settings() {
  const s = await chrome.storage.local.get(['code', 'profile', 'name', 'lastOk', 'lastError']);
  if (!s.profile) {
    s.profile = 'p' + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
    await chrome.storage.local.set({ profile: s.profile });
  }
  return s;
}

async function api(path, body) {
  const s = await settings();
  if (!s.code) throw new Error('no code');
  const r = await fetch(NOVA + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(Object.assign({}, body || {}, { code: s.code, profile: s.profile }))
  });
  const j = await r.json();
  if (r.status === 401) { await setState(false, 'كود الربط غلط'); throw new Error('bad code'); }
  return j;
}

async function setState(ok, error) {
  await chrome.storage.local.set(ok ? { lastOk: Date.now(), lastError: '' } : { lastError: error || 'نوفا مش رادد' });
  try {
    await chrome.action.setBadgeText({ text: ok ? '' : '!' });
    await chrome.action.setBadgeBackgroundColor({ color: '#c0392b' });
  } catch (e) { /* not on every platform */ }
}

async function hello() {
  const s = await settings();
  let email = '';
  try { email = (await chrome.identity.getProfileUserInfo({ accountStatus: 'ANY' })).email || ''; } catch (e) { /* not supported */ }
  await api('/hello', { name: s.name || email || 'Edge', email });
}

async function activeTab() {
  const [t] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  return t || (await chrome.tabs.query({ active: true }))[0];
}

function slimTab(t) { return { id: t.id, title: (t.title || '').slice(0, 150), url: (t.url || '').slice(0, 400), active: !!t.active }; }

async function report() {
  try {
    const tabs = await chrome.tabs.query({});
    const a = await activeTab();
    await api('/report', { tabs: tabs.slice(0, 80).map(slimTab), active: a ? slimTab(a) : null });
    await setState(true);
  } catch (e) { /* Nova not running */ }
}

function reportSoon() {
  clearTimeout(reportTimer);
  reportTimer = setTimeout(report, 800);
  loop();
}

async function tabOf(args) {
  if (args && args.tabId) return await chrome.tabs.get(Number(args.tabId));
  const t = await activeTab();
  if (!t) throw new Error('مفيش تاب مفتوح');
  return t;
}

async function inPage(tab, func, arg) {
  if (!/^https?:|^file:/.test(tab.url || '')) throw new Error('الصفحة دي من صفحات المتصفح نفسه، مينفعش أقراها أو أتحكم فيها');
  const [r] = await chrome.scripting.executeScript({ target: { tabId: tab.id }, func, args: [arg || {}] });
  return r && r.result;
}

// ----- functions that run inside the page -----

function pageRead(a) {
  const max = Math.min(a.max || 12000, 40000);
  const text = (document.body ? document.body.innerText : '').replace(/\n{3,}/g, '\n\n').slice(0, max);
  const links = Array.from(document.querySelectorAll('a[href]')).filter(x => x.innerText.trim()).slice(0, 40)
    .map(x => ({ text: x.innerText.trim().slice(0, 80), href: x.href }));
  const fields = Array.from(document.querySelectorAll('input,textarea,select')).filter(x => x.type !== 'hidden' && x.type !== 'password')
    .slice(0, 30).map(x => {
      const lab = (x.labels && x.labels[0] && x.labels[0].innerText) || x.getAttribute('aria-label') || x.placeholder || x.name || x.id || '';
      return { label: lab.trim().slice(0, 60), type: x.type || x.tagName.toLowerCase(), name: x.name || '', id: x.id || '' };
    });
  const buttons = Array.from(document.querySelectorAll('button,[role=button],input[type=submit]')).slice(0, 30)
    .map(x => (x.innerText || x.value || x.getAttribute('aria-label') || '').trim().slice(0, 60)).filter(Boolean);
  return { title: document.title, url: location.href, text, links, fields, buttons, hasPasswordField: !!document.querySelector('input[type=password]') };
}

function pageClick(a) {
  // (runs alone inside the page: no helpers from outside)
  const want = String(a.text || '').trim().toLowerCase();
  const label = x => (x.innerText || x.value || x.getAttribute('aria-label') || x.title || '').trim();
  let el = null;
  if (a.selector) el = document.querySelector(a.selector);
  else {
    const pool = Array.from(document.querySelectorAll('a,button,[role=button],[role=link],[role=tab],[role=menuitem],[role=option],input[type=submit],input[type=button],label,summary'))
      .filter(x => x.offsetParent !== null || x.getClientRects().length);
    el = pool.find(x => label(x).toLowerCase() === want) || pool.find(x => label(x).toLowerCase().includes(want));
  }
  if (!el) return { error: 'ملقتش حاجة اسمها "' + (a.text || a.selector) + '" في الصفحة' };
  el.scrollIntoView({ block: 'center' });
  el.click();
  return { clicked: label(el).slice(0, 80) || el.tagName };
}

function pageFill(a) {
  const want = String(a.label || '').trim().toLowerCase();
  const all = Array.from(document.querySelectorAll('input,textarea,[contenteditable=true]')).filter(x => x.type !== 'hidden');
  const el = a.selector ? document.querySelector(a.selector) : all.find(x => {
    const lab = ((x.labels && x.labels[0] && x.labels[0].innerText) || x.getAttribute('aria-label') || x.placeholder || x.name || x.id || '').toLowerCase();
    return want && lab.includes(want);
  }) || (!want ? document.activeElement : null);
  if (!el) return { error: 'ملقتش خانة اسمها "' + (a.label || a.selector) + '"' };
  if (el.type === 'password' || /pass|كلمة السر|كلمة المرور/i.test(el.name + el.id + (el.placeholder || ''))) {
    return { error: 'دي خانة كلمة سر، نوفا مش بيكتب كلمات سر. المستخدم يكتبها بنفسه.' };
  }
  el.focus();
  if (el.isContentEditable) el.innerText = a.value;
  else {
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, a.value);
  }
  el.dispatchEvent(new Event('input', { bubbles: true }));
  el.dispatchEvent(new Event('change', { bubbles: true }));
  if (a.submit) {
    if (el.form && el.form.requestSubmit) el.form.requestSubmit();
    else el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
  }
  return { filled: true, submitted: !!a.submit };
}

function pageScroll(a) {
  const h = window.innerHeight * 0.85;
  window.scrollBy({ top: a.direction === 'up' ? -h : a.direction === 'top' ? -1e9 : a.direction === 'bottom' ? 1e9 : h });
  return { y: Math.round(window.scrollY), height: document.body.scrollHeight };
}

// ----- commands from Nova -----

async function exec(cmd, a) {
  a = a || {};
  switch (cmd) {
    case 'tabs': return { tabs: (await chrome.tabs.query({})).map(slimTab) };
    case 'open': {
      let url = String(a.url || a.query || '').trim();
      if (!/^[a-z]+:\/\//i.test(url)) url = /^[\w-]+(\.[\w-]+)+(\/\S*)?$/.test(url) ? 'https://' + url : 'https://www.bing.com/search?q=' + encodeURIComponent(url);
      const t = a.newTab === false ? await chrome.tabs.update((await activeTab()).id, { url, active: true }) : await chrome.tabs.create({ url, active: true });
      return { opened: url, tabId: t.id };
    }
    case 'activate': await chrome.tabs.update(Number(a.tabId), { active: true }); return { ok: true };
    case 'close': {
      const ids = [].concat(a.tabIds || a.tabId || []).map(Number).filter(Boolean);
      if (!ids.length) ids.push((await activeTab()).id);
      await chrome.tabs.remove(ids);
      return { closed: ids.length };
    }
    case 'reload': { const t = await tabOf(a); await chrome.tabs.reload(t.id); return { ok: true }; }
    case 'back': { const t = await tabOf(a); await chrome.tabs.goBack(t.id); return { ok: true }; }
    case 'read': { const t = await tabOf(a); return await inPage(t, pageRead, a); }
    case 'click': { const t = await tabOf(a); return await inPage(t, pageClick, a); }
    case 'fill': { const t = await tabOf(a); return await inPage(t, pageFill, a); }
    case 'scroll': { const t = await tabOf(a); return await inPage(t, pageScroll, a); }
    case 'history': {
      if (!chrome.history) return { error: 'Edge على الموبايل مش بيدي السجل للإضافات' };
      const items = await chrome.history.search({ text: String(a.query || ''), maxResults: Math.min(a.max || 25, 100), startTime: Date.now() - (a.days || 30) * 864e5 });
      return { items: items.map(h => ({ title: (h.title || '').slice(0, 120), url: (h.url || '').slice(0, 300), lastVisit: h.lastVisitTime, visits: h.visitCount })) };
    }
    case 'bookmarks': {
      if (!chrome.bookmarks) return { error: 'Edge على الموبايل مش بيدي المفضلة للإضافات' };
      const items = a.query ? await chrome.bookmarks.search(String(a.query)) : await chrome.bookmarks.getRecent(Math.min(a.max || 30, 100));
      return { items: items.filter(b => b.url).slice(0, 100).map(b => ({ title: b.title, url: b.url })) };
    }
    default: return { error: 'أمر مش معروف: ' + cmd };
  }
}

// Long-poll Nova for commands while the browser is alive.
async function loop() {
  if (running) return;
  running = true;
  try {
    await hello();
    await setState(true);
    report();
    for (;;) {
      const r = await api('/next', {});
      await setState(true);
      if (r && r.cmd) {
        let result;
        try { result = await exec(r.cmd, r.args); } catch (e) { result = { error: String(e && e.message || e) }; }
        await api('/result', { id: r.id, result });
        reportSoon();
      }
    }
  } catch (e) {
    if (String(e.message) !== 'bad code' && String(e.message) !== 'no code') await setState(false, 'نوفا مش رادد — افتح نوفا');
  } finally {
    running = false;
  }
}

chrome.runtime.onInstalled.addListener(() => { chrome.alarms.create('nova', { periodInMinutes: 0.5 }); loop(); });
chrome.runtime.onStartup.addListener(() => { chrome.alarms.create('nova', { periodInMinutes: 0.5 }); loop(); });
chrome.alarms.onAlarm.addListener(() => loop());
chrome.tabs.onUpdated.addListener((id, info) => { if (info.status === 'complete' || info.title) reportSoon(); });
chrome.tabs.onActivated.addListener(reportSoon);
chrome.tabs.onRemoved.addListener(reportSoon);
chrome.tabs.onCreated.addListener(reportSoon);
chrome.runtime.onMessage.addListener((m, _s, reply) => {
  if (m && m.type === 'restart') { running = false; loop(); reply({ ok: true }); }
  return false;
});
loop();
