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
  const r = await api('/hello', { name: s.name || email || 'Edge', email, version: chrome.runtime.getManifest().version });
  if (r && r.latest) await chrome.storage.local.set({ latest: r.latest });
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
    const stats = (await chrome.storage.local.get(['stats'])).stats || {};
    await api('/report', { tabs: tabs.slice(0, 80).map(slimTab), active: a ? slimTab(a) : null, version: chrome.runtime.getManifest().version, stats });
    sendVisits();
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


// ---------- what happens in the browser (for Nova and the diagnosis) ----------

const errors = [];
function logError(where, e) {
  errors.push({ at: Date.now(), where, error: String(e && e.message || e).slice(0, 200) });
  if (errors.length > 50) errors.shift();
}

/** YouTube videos the user watched (newest 400): Nova learns from them what to suggest. */
async function saveWatched(v) {
  const list = (await chrome.storage.local.get(['watchlog'])).watchlog || [];
  const i = list.findIndex(x => x.id === v.id && Math.abs((x.at || 0) - (v.at || 0)) < 6 * 3600000);
  const rec = { id: String(v.id).slice(0, 20), title: String(v.title || '').slice(0, 200), channel: String(v.channel || '').slice(0, 100),
    handle: String(v.handle || '').slice(0, 60), channelId: String(v.channelId || '').slice(0, 40), duration: +v.duration || 0,
    watched: +v.watched || 0, at: +v.at || Date.now(), updated: Date.now(), own: !!v.own };
  if (i >= 0) { rec.watched = Math.max(rec.watched, list[i].watched || 0); list[i] = rec; } else list.push(rec);
  await chrome.storage.local.set({ watchlog: list.slice(-400) });
}

/** Reads a signed-in YouTube page (the user's own cookies) and returns its ytInitialData. */
async function ytData(path) {
  const r = await fetch('https://www.youtube.com' + path + (path.includes('?') ? '&' : '?') + 'hl=ar&gl=EG', {
    credentials: 'include', headers: { 'Accept-Language': 'ar,en;q=0.8' } });
  const html = await r.text();
  const m = /var ytInitialData = (\{.*?\});<\/script>/s.exec(html) || /window\["ytInitialData"\] = (\{.*?\});/s.exec(html);
  if (!m) return { signedIn: false, data: null };
  const signedIn = !/"LOGGED_IN":false/.test(html) && !/accounts\.google\.com\/ServiceLogin/.test(html.slice(0, 200000));
  return { signedIn, data: JSON.parse(m[1]) };
}

function ytText(t) { return t ? (t.simpleText || (t.runs || []).map(x => x.text).join('') || t.content || '') : ''; }

function ytWalk(o, fn, depth) {
  if (!o || typeof o !== 'object' || (depth || 0) > 40) return;
  fn(o);
  for (const k in o) if (o[k] && typeof o[k] === 'object') ytWalk(o[k], fn, (depth || 0) + 1);
}

/** The channels the user is subscribed to. */
async function ytSubscriptions() {
  const { signedIn, data } = await ytData('/feed/channels');
  if (!data) return { error: 'YouTube page not readable', signedIn };
  const out = [], seen = {};
  ytWalk(data, o => {
    const c = o.channelRenderer || o.gridChannelRenderer;
    if (c && c.channelId && !seen[c.channelId]) {
      seen[c.channelId] = 1;
      const url = (((c.navigationEndpoint || {}).browseEndpoint || {}).canonicalBaseUrl || '');
      out.push({ id: c.channelId, name: ytText(c.title), handle: url.replace(/^\/@/, '').replace(/^\/.*/, ''), videos: ytText(c.videoCountText), subs: ytText(c.subscriberCountText) });
    }
  });
  if (!out.length && !signedIn) return { error: 'Not signed in to YouTube in Edge', signedIn: false };
  await chrome.storage.local.set({ subs: out, subsAt: Date.now() });
  return { channels: out, signedIn: true };
}

/** New videos from subscribed channels (the user's subscriptions feed). */
async function ytSubFeed() {
  const { signedIn, data } = await ytData('/feed/subscriptions');
  if (!data) return { error: 'YouTube page not readable', signedIn };
  const out = [], seen = {};
  ytWalk(data, o => {
    const v = o.videoRenderer || o.gridVideoRenderer;
    if (v && v.videoId && !seen[v.videoId]) {
      seen[v.videoId] = 1;
      const owner = ((v.ownerText || v.shortBylineText || {}).runs || [])[0] || {};
      const be = ((owner.navigationEndpoint || {}).browseEndpoint) || {};
      const len = ytText(v.lengthText) || ytText(((v.thumbnailOverlays || []).map(x => x.thumbnailOverlayTimeStatusRenderer).filter(Boolean)[0] || {}).text);
      out.push({ id: v.videoId, title: ytText(v.title), channel: owner.text || '', channelId: be.browseId || '', length: len,
        age: ytText(v.publishedTimeText), views: ytText(v.viewCountText) });
    }
    const l = o.lockupViewModel;
    if (l && l.contentId && l.contentType === 'LOCKUP_CONTENT_TYPE_VIDEO' && !seen[l.contentId]) {
      seen[l.contentId] = 1;
      const md = (((l.metadata || {}).lockupMetadataViewModel) || {});
      const rows = ((((md.metadata || {}).contentMetadataViewModel) || {}).metadataRows || []).map(r => (r.metadataParts || []).map(p => ytText(p.text)).join(' · '));
      let len = '';
      ytWalk(l.contentImage, x => { if (!len && x.thumbnailBadgeViewModel) len = x.thumbnailBadgeViewModel.text || ''; });
      out.push({ id: l.contentId, title: ytText(md.title), channel: (rows[0] || '').split(' · ')[0], channelId: '', length: len, age: rows[1] || '', views: '' });
    }
  });
  return { videos: out.slice(0, 60), signedIn };
}

/** One of the user's own playlists (private, watch later, liked), read signed in. Nova asks for it by id. */
async function ytPlaylist(id) {
  if (!/^[\w-]{2,64}$/.test(id)) return { error: 'bad id' };
  const { signedIn, data } = await ytData('/playlist?list=' + id);
  if (!data) return { error: 'YouTube page not readable', signedIn };
  const out = [], seen = {};
  let more = false;
  ytWalk(data.contents, o => {
    const v = o.playlistVideoRenderer, l = o.lockupViewModel;
    if (o.continuationItemRenderer || o.continuationItemViewModel) more = true;
    if (v && v.videoId && !seen[v.videoId]) {
      seen[v.videoId] = 1;
      out.push({ id: v.videoId, title: ytText(v.title), channel: ytText(v.shortBylineText), length: ytText(v.lengthText) });
    } else if (l && l.contentId && l.contentType === 'LOCKUP_CONTENT_TYPE_VIDEO' && !seen[l.contentId]) {
      seen[l.contentId] = 1;
      const md = ((l.metadata || {}).lockupMetadataViewModel) || {};
      const row = ((((md.metadata || {}).contentMetadataViewModel) || {}).metadataRows || [])[0] || {};
      let len = '';
      ytWalk(l.contentImage, x => { if (!len && x.thumbnailBadgeViewModel) len = x.thumbnailBadgeViewModel.text || ''; });
      out.push({ id: l.contentId, title: ytText(md.title), channel: ytText(((row.metadataParts || [])[0] || {}).text), length: len });
    }
  });
  if (!out.length) return { error: signedIn ? 'empty or missing' : 'Not signed in to YouTube in Edge', gone: signedIn, videos: [] };
  return { title: (((data.metadata || {}).playlistMetadataRenderer) || {}).title || '', videos: out.slice(0, 200), more, signedIn };
}

// ---------- whose video or channel page this is ----------
// YouTube changes pages without loading them again, and on phones the page keeps naming the channel of the first video
// that was opened. So the channel is asked for by the video's own id, never read from what's on the page.

const owners = new Map();
function handleOf(path) { const m = /^\/@([^/?#]+)/.exec(path || ''); if (!m) return ''; try { return decodeURIComponent(m[1]); } catch (e) { return m[1]; } }
async function ytPublic(url) {
  const r = await fetch(url, { credentials: 'omit', signal: AbortSignal.timeout(8000) });
  return r.ok ? await r.text() : '';
}
/** YouTube's small public card for a video; its whole page only when there's no card (embedding is off). */
async function readOwner(v) {
  try {
    const j = JSON.parse(await ytPublic('https://www.youtube.com/oembed?format=json&url=' + encodeURIComponent('https://www.youtube.com/watch?v=' + v)) || '{}');
    const path = j.author_url ? new URL(j.author_url).pathname : '', id = (/^\/channel\/(UC[\w-]{22})/.exec(path) || [])[1] || '';
    if (handleOf(path) || id) return { handle: handleOf(path), id, name: String(j.author_name || '').trim() };
  } catch (e) { /* the page, then */ }
  const html = await ytPublic('https://www.youtube.com/watch?v=' + v);
  const field = k => { const m = new RegExp('"' + k + '":("(?:[^"\\\\]|\\\\.)*")').exec(html); try { return m ? JSON.parse(m[1]) : ''; } catch (e) { return ''; } };
  const url = field('ownerProfileUrl'), id = field('externalChannelId');
  const ch = { handle: url ? handleOf(new URL(url).pathname) : '', id: /^UC[\w-]{22}$/.test(id) ? id : '', name: field('ownerChannelName').trim() };
  return ch.handle || ch.id ? ch : null;
}
/** The channel of a video, asked once. null = not known now. */
function ownerOf(v) {
  if (!/^[\w-]{11}$/.test(v || '')) return Promise.resolve(null);
  if (!owners.has(v)) {
    if (owners.size > 300) owners.delete(owners.keys().next().value);
    const p = readOwner(v).catch(() => null).then(ch => { if (!ch) owners.delete(v); return ch; });
    owners.set(v, p);
  }
  return owners.get(v);
}
/** The channel of a YouTube address: the video's owner, or the channel page itself with its real name. */
async function channelOf(url) {
  const u = new URL(url);
  if (u.pathname === '/watch') return await ownerOf(u.searchParams.get('v'));
  const handle = handleOf(u.pathname), id = (/^\/channel\/(UC[\w-]{22})/.exec(u.pathname) || [])[1] || '';
  if (!handle && !id) return null;
  const html = await ytPublic('https://www.youtube.com/' + (id ? 'channel/' + id : '@' + encodeURIComponent(handle))).catch(() => '');
  const m = /<meta property="og:title" content="([^"]*)"/.exec(html), uc = /<meta itemprop="identifier" content="(UC[\w-]{22})"/.exec(html);
  const name = m ? m[1].replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&').trim() : '';
  return { handle, id: id || (uc ? uc[1] : ''), name };
}

// ---------- «أتفرج على إيه»: links sent to Nova from the popup ----------
// A link waits here until Nova takes it: straight away when Nova is running, else when it next asks (watch_queue).

const WATCH_MAX = 100;
let watchLine = Promise.resolve();
/** Changes to the waiting links, one after another. */
function watchChange(fn) {
  const r = watchLine.then(async () => {
    const q = (await chrome.storage.local.get(['watchQueue'])).watchQueue || [];
    const out = await fn(q);
    const old = Date.now() - 864e5;
    // A link Nova hasn't taken yet is never dropped to make room.
    const others = new Set(q.filter(x => x.state !== 'queued' && (x.state !== 'done' || x.at > old)).slice(-60));
    await chrome.storage.local.set({ watchQueue: q.filter(x => x.state === 'queued' || others.has(x)) });
    return out;
  });
  watchLine = r.catch(() => {});
  return r;
}

async function watchAdd(m) {
  const link = String(m.link || '').trim().slice(0, 2000);
  if (!/^https?:\/\/|youtu/i.test(link)) return { error: 'ده مش لينك' };
  const item = { id: 'w' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6), link, title: String(m.title || link).slice(0, 150),
    list: String(m.list || ''), new_list: String(m.new_list || '').slice(0, 60), fav: !!m.fav, at: Date.now(), state: 'queued',
    profile: (await chrome.storage.local.get(['profile'])).profile || '' };
  const full = await watchChange(q => { if (q.filter(x => x.state === 'queued').length >= WATCH_MAX) return true; q.push(item); });
  if (full) return { error: 'فيه ' + WATCH_MAX + ' لينك مستنيين نوفا. افتح نوفا يستلمهم، وبعدها ابعت ده.' };
  soon = 0;
  watchFlush(); // the popup doesn't wait for it: it follows the link in watchQueue
  return { ok: true };
}

/** What Nova said about one link. An answer in Arabic is for the user; anything else (closed, an older Nova) keeps it waiting. */
function watchAnswer(x, r) {
  if (r.ok) { x.state = 'done'; x.added = r.added !== false; x.waiting = !!r.waiting || r.state === 'waiting'; x.title = r.title || (r.item && !x.waiting && r.item.title) || x.title; x.error = ''; }
  else if (/[\u0621-\u064A]/.test(r.error || '')) { x.state = 'failed'; x.error = String(r.error).slice(0, 200); }
}

let watchBusy = false;
async function watchFlush() {
  if (watchBusy) return;
  watchBusy = true;
  const tried = {};
  let taken = 0;
  /** Not taken now: it waits, and the popup says so. */
  const later = id => watchChange(list => { const y = list.find(z => z.id === id); if (y && y.state === 'queued') y.tried = Date.now(); });
  let now = '';
  try {
    for (;;) {
      const q = (await chrome.storage.local.get(['watchQueue'])).watchQueue || [];
      const x = q.find(y => y.state === 'queued' && !tried[y.id]);
      if (!x) break;
      tried[x.id] = 1;
      now = x.id;
      const r = await api('/watch', { fn: 'page_add', args: { link: x.link, list: x.list, new_list: x.new_list, fav: x.fav, profile: x.profile } });
      if (!r || !r.ok && !/[\u0621-\u064A]/.test(r.error || '')) { await later(x.id); retrySoon(); continue; }
      await watchChange(list => { const y = list.find(z => z.id === x.id); if (y) watchAnswer(y, r); });
      taken++;
    }
  } catch (e) { await later(now); retrySoon(); /* Nova isn't running: they stay */ }
  finally { watchBusy = false; }
  if (taken) await freshState();
}
async function freshState() {
  try {
    const r = await api('/watch', { fn: 'page_edge', args: {} });
    if (r && r.ok) await chrome.storage.local.set({ watchState: r });
  } catch (e) { /* the saved one stays */ }
}
/** Links are waiting and Nova didn't answer: try again soon (a few times), not only at the next alarm. */
let soon = 0, soonTimer = null;
async function retrySoon() {
  const q = (await chrome.storage.local.get(['watchQueue'])).watchQueue || [];
  if (soonTimer || soon >= 10 || !q.some(x => x.state === 'queued')) return;
  soon++;
  // If the browser stops this worker before then, the half-minute alarm does it.
  soonTimer = setTimeout(() => { soonTimer = null; if (running) watchFlush(); else loop(); }, 5000);
}

/** Fresh lists and suggestions if Nova answers; else the last ones it gave. */
async function watchState() {
  watchFlush();
  await freshState();
  const s = await chrome.storage.local.get(['watchState', 'watchQueue', 'code']);
  return { state: s.watchState || null, queue: s.watchQueue || [], paired: !!s.code };
}

async function bump(key, n) {
  const s = (await chrome.storage.local.get(['stats'])).stats || {};
  s[key] = (s[key] || 0) + (n || 1);
  await chrome.storage.local.set({ stats: s });
}

let visitBuffer = [];
let lastVisit = { url: '', at: 0 };
async function logVisit(tab) {
  const url = tab.url || '';
  if (!/^https?:/.test(url)) return;
  if (url === lastVisit.url && Date.now() - lastVisit.at < 10000) return;
  lastVisit = { url, at: Date.now() };
  const v = { at: Date.now(), url: url.slice(0, 500), title: (tab.title || '').slice(0, 150), tabId: tab.id };
  visitBuffer.push(v);
  const s = (await chrome.storage.local.get(['visits'])).visits || [];
  s.push(v);
  await chrome.storage.local.set({ visits: s.slice(-500) });
  sendVisits();
}

let sendingVisits = false;
async function sendVisits() {
  if (sendingVisits || !visitBuffer.length) return;
  sendingVisits = true;
  const batch = visitBuffer.splice(0, visitBuffer.length);
  try { await api('/visits', { visits: batch }); }
  catch (e) { visitBuffer = batch.concat(visitBuffer).slice(-300); }
  finally { sendingVisits = false; }
}

/** New-tab pages nobody used for 2 minutes get closed (never the tab on screen, never the last tab). */
const emptySince = {};
function isEmptyTab(t) { return !t.url || t.url === 'about:blank' || /newtab|native:\/\/ntp/i.test(t.url); }
async function closeEmptyTabs() {
  const tabs = await chrome.tabs.query({});
  const now = Date.now();
  const doomed = [];
  for (const t of tabs) {
    if (!isEmptyTab(t) || t.active) { delete emptySince[t.id]; continue; }
    emptySince[t.id] = emptySince[t.id] || now;
    if (now - emptySince[t.id] >= 120000) doomed.push(t.id);
  }
  const keep = tabs.length - doomed.length;
  if (doomed.length && keep >= 1) {
    await chrome.tabs.remove(doomed).catch(e => logError('closeEmpty', e));
    doomed.forEach(id => delete emptySince[id]);
    bump('emptyClosed', doomed.length);
  }
}

/**
 * Sites blocked on every phone that has Nova (the owner's own list, copied exactly to his friends' phones).
 * Add a line here and every phone gets it with the next extension update.
 */
const FORCED_SITES = [{ word: 'chess' }];

/** All of the user's own blocks as network rules: YouTube channels and whole websites (or any site with a word in its name). */
async function rebuildDynamicRules() {
  const st = await chrome.storage.local.get(['channels', 'sites']);
  const own = st.sites || [];
  const channels = st.channels || [];
  const sites = FORCED_SITES.filter(f => !own.some(x => (f.word && x.word === f.word) || (f.domain && x.domain === f.domain))).concat(own);
  const rules = channels.map((b, i) => ({
    id: 1000 + i, priority: 3,
    action: { type: 'redirect', redirect: { extensionPath: '/blocked.html#channel' } },
    condition: { regexFilter: '^https?://(www\\.|m\\.)?youtube\\.com/' + (b.handle ? '@' + b.handle.replace(/[^\w.-]/g, '') : 'channel/' + String(b.id).replace(/[^\w-]/g, '')) + '([/?#]|$)', resourceTypes: ['main_frame'] }
  })).filter(r => !/\/(@|channel\/)\(/.test(r.condition.regexFilter));
  sites.forEach((x, i) => {
    const cond = x.word
      ? { regexFilter: '^https?://[^/]*' + x.word.replace(/[^a-z0-9-]/g, '') + '[^/]*(/|$)', isUrlFilterCaseSensitive: false, resourceTypes: ['main_frame', 'sub_frame'] }
      : { requestDomains: [x.domain], resourceTypes: ['main_frame', 'sub_frame'] };
    rules.push({ id: 5000 + i, priority: 3, action: { type: 'redirect', redirect: { extensionPath: '/blocked.html#site' } }, condition: cond });
  });
  const old = (await chrome.declarativeNetRequest.getDynamicRules()).map(r => r.id);
  await chrome.declarativeNetRequest.updateDynamicRules({ removeRuleIds: old, addRules: rules }).catch(e => logError('dynamicRules', e));
}

/** "احظر chess.com" or "احظر أي موقع فيه chess": for good (there's no unblock). */
async function addSite(input) {
  let t = String(input || '').trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').split(/[/?#\s]/)[0];
  if (!t || t.length < 3) return { error: 'اكتب الموقع (زي chess.com) أو كلمة في اسمه (زي chess)' };
  const entry = /\./.test(t) ? { domain: t.replace(/[^a-z0-9.-]/g, '') } : { word: t.replace(/[^a-z0-9-]/g, '') };
  const list = (await chrome.storage.local.get(['sites'])).sites || [];
  if (!list.some(x => (entry.domain && x.domain === entry.domain) || (entry.word && x.word === entry.word))) list.push({ ...entry, at: Date.now() });
  await chrome.storage.local.set({ sites: list.slice(0, 900) });
  await rebuildDynamicRules();
  return { blocked: entry.domain || ('any site with "' + entry.word + '"'), total: list.length };
}

async function addChannel(ch, why) {
  if (!ch || !(ch.handle || ch.id || ch.name)) return { error: 'مش عارف القناة' };
  const list = (await chrome.storage.local.get(['channels'])).channels || [];
  const same = b => (ch.handle && b.handle && b.handle.toLowerCase() === ch.handle.toLowerCase()) || (ch.id && b.id === ch.id) ||
    (!ch.handle && !ch.id && ch.name && b.name === ch.name);
  if (!list.some(same)) list.push({ handle: ch.handle || '', id: ch.id || '', name: ch.name || '', at: Date.now(), why: why || 'user' });
  await chrome.storage.local.set({ channels: list });
  await rebuildDynamicRules();
  return { blocked: ch.name || ch.handle || ch.id, total: list.length };
}

/** The channel of an AI-made video goes. If YouTube can't say now whose it is, the video waits here until it can (at every alarm). */
let aiLine = Promise.resolve();
function blockAi(ch, v) {
  aiLine = aiLine.then(async () => {
    const wait = (await chrome.storage.local.get(['aiWaiting'])).aiWaiting || [];
    if (ch) return await addChannel(ch, 'ai');
    if (/^[\w-]{11}$/.test(v || '') && !wait.some(x => x.v === v)) await chrome.storage.local.set({ aiWaiting: wait.concat({ v, at: Date.now() }).slice(-100) });
    return await blockWaiting();
  }).catch(e => logError('ai', e));
  return aiLine;
}
async function blockWaiting() {
  const wait = (await chrome.storage.local.get(['aiWaiting'])).aiWaiting || [], left = [];
  let last = null;
  for (const x of wait) {
    const ch = await ownerOf(x.v);
    if (ch) last = await addChannel(ch, 'ai');
    else if (Date.now() - x.at < 7 * 864e5) left.push(x); // a week without an answer: the video is gone
  }
  if (wait.length) await chrome.storage.local.set({ aiWaiting: left });
  return last || { waiting: left.length };
}

async function diagnosis() {
  const s = await chrome.storage.local.get(null);
  let dyn = [];
  try { dyn = await chrome.declarativeNetRequest.getDynamicRules(); } catch (e) { logError('diag', e); }
  let enabledSets = [];
  try { enabledSets = await chrome.declarativeNetRequest.getEnabledRulesets(); } catch (e) { logError('diag', e); }
  const tabs = await chrome.tabs.query({});
  return {
    extension: chrome.runtime.getManifest().version,
    browser: navigator.userAgent,
    profile: { id: s.profile, name: s.name || '' },
    connected: { lastOk: s.lastOk || 0, lastError: s.lastError || '' },
    apis: { history: !!chrome.history, bookmarks: !!chrome.bookmarks, scripting: !!chrome.scripting, dnr: !!chrome.declarativeNetRequest, identity: !!chrome.identity },
    protection: { rulesets: enabledSets, channelRules: dyn.length },
    stats: s.stats || {},
    channels: s.channels || [],
    tabs: { count: tabs.length, empty: tabs.filter(isEmptyTab).length },
    visits: (s.visits || []).slice(-200),
    errors
  };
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
    case 'diag': return await diagnosis();
    case 'block_channel': return await addChannel({ handle: String(a.handle || '').replace(/^@/, ''), id: String(a.id || ''), name: String(a.name || '') });
    case 'channels': return { channels: (await chrome.storage.local.get(['channels'])).channels || [] };
    case 'block_site': return await addSite(a.site);
    case 'sites': return { sites: (await chrome.storage.local.get(['sites'])).sites || [], forced: FORCED_SITES };
    case 'subscriptions': return await ytSubscriptions();
    case 'sub_feed': return await ytSubFeed();
    case 'playlist': return await ytPlaylist(String(a.id || ''));
    case 'watch_queue': return { items: ((await chrome.storage.local.get(['watchQueue'])).watchQueue || []).filter(x => x.state === 'queued') };
    case 'watch_state': {
      await watchChange(q => { (a.done || []).forEach(d => { const x = q.find(y => y.id === d.id); if (x) watchAnswer(x, d); }); });
      if (a.state && a.state.ok) await chrome.storage.local.set({ watchState: a.state });
      return { ok: true };
    }
    case 'watched': {
      const since = +a.since || 0;
      const list = ((await chrome.storage.local.get(['watchlog'])).watchlog || []).filter(x => (x.updated || x.at) > since);
      return { videos: list.slice(-200), now: Date.now() };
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
    soon = 0;
    for (;;) {
      watchFlush(); // anything still waiting goes now, not at Nova's next visit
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
    if (String(e.message) !== 'bad code' && String(e.message) !== 'no code') { await setState(false, 'نوفا مش رادد — افتح نوفا'); retrySoon(); }
  } finally {
    running = false;
  }
}

chrome.runtime.onInstalled.addListener(() => { chrome.alarms.create('nova', { periodInMinutes: 0.5 }); loop(); rebuildDynamicRules().catch(e => logError('rules', e)); });
chrome.runtime.onStartup.addListener(() => { chrome.alarms.create('nova', { periodInMinutes: 0.5 }); loop(); rebuildDynamicRules().catch(e => logError('rules', e)); });
chrome.alarms.onAlarm.addListener(() => { loop(); aiLine = aiLine.then(blockWaiting).catch(e => logError('ai', e)); closeEmptyTabs().catch(e => logError('alarm', e)); sendVisits(); });
chrome.tabs.onUpdated.addListener((id, info, tab) => {
  if (info.status === 'complete' || info.title) reportSoon();
  if (info.status === 'complete') logVisit(tab).catch(e => logError('visit', e));
});
chrome.tabs.onActivated.addListener(reportSoon);
chrome.tabs.onRemoved.addListener(reportSoon);
chrome.tabs.onCreated.addListener(reportSoon);
chrome.runtime.onMessage.addListener((m, _s, reply) => {
  // «حدّث» in the popup: Nova builds the new version and installs it (it opens its chat to show the steps).
  if (m && m.type === 'update') {
    api('/update', { version: chrome.runtime.getManifest().version }).then(r => reply(r || { ok: false })).catch(e => reply({ ok: false, error: String(e.message || e) }));
    return true;
  }
  if (m && m.type === 'checkUpdate') {
    hello().then(async () => reply({ latest: (await chrome.storage.local.get(['latest'])).latest || '', have: chrome.runtime.getManifest().version }))
      .catch(e => reply({ error: String(e.message || e) }));
    return true;
  }
  if (m && m.type === 'owner') { (m.v ? ownerOf(m.v) : channelOf(m.url)).then(reply).catch(() => reply(null)); return true; }
  if (m && m.type === 'watchState') { watchState().then(reply); return true; }
  if (m && m.type === 'watchAdd') { watchAdd(m).then(reply).catch(e => reply({ error: String(e.message || e) })); return true; }
  if (m && m.type === 'watchRetry') { watchChange(q => { const x = q.find(y => y.id === m.id); if (x) { x.state = 'queued'; x.tried = 0; } }).then(() => { watchFlush(); reply({ ok: true }); }); return true; }
  if (m && m.type === 'watchDrop') { watchChange(q => { const i = q.findIndex(y => y.id === m.id); if (i >= 0) q.splice(i, 1); }).then(() => reply({ ok: true })); return true; }
  if (m && m.type === 'watchOpen' && /^v:[\w-]{11}$/.test(m.id || '')) {
    chrome.tabs.create({ url: 'https://www.youtube.com/watch?v=' + m.id.slice(2), active: true }).catch(e => logError('watchOpen', e));
    api('/watch', { fn: 'page_open', args: { id: m.id } }).catch(() => {}).then(() => reply({ ok: true }));
    return true;
  }
  if (m && m.type === 'restart') { running = false; loop(); reply({ ok: true }); }
  if (m && m.type === 'blocked') {
    bump(m.why || 'other');
    // A porn site was stopped: tell Nova (it starts the strict mode for half an hour — the user asked for that).
    if (m.why === 'adult') api('/alert', { why: 'adult' }).catch(() => {});
  }
  if (m && m.type === 'watched' && m.video && m.video.id) { saveWatched(m.video).then(() => reply({ ok: true })); return true; }
  if (m && m.type === 'leave' && _s.tab) {
    bump(m.why || 'other');
    chrome.tabs.update(_s.tab.id, { url: chrome.runtime.getURL('blocked.html#' + (m.why || '')) }).catch(e => logError('leave', e));
  }
  if (m && m.type === 'addChannel') { addChannel(m.channel).then(reply); return true; }
  // A video that says (or shows) it's AI-made: its whole channel goes.
  if (m && m.type === 'aiChannel') { bump('ai'); blockAi(m.channel, m.v).then(reply); return true; }
  return false;
});
loop();


// ----- porn searches: Google / Bing / DuckDuckGo / YouTube … with porn words → blocked page (+ Nova's strict mode) -----
const ADULT_WORDS = new Set(['porn', 'porno', 'pornos', 'xxx', 'nsfw', 'hentai', 'nude', 'nudes', 'naked', 'milf', 'boobs', 'tits', 'pussy',
  'blowjob', 'camgirl', 'camgirls', 'rule34', 'sex', 'sexy', 'سكس', 'نيك', 'نياكه', 'بورن', 'اباحي', 'اباحيه', 'اباحيات',
  'عاري', 'عاريه', 'عاريات', 'زب', 'كس', 'شرموطه', 'سحاق', 'لحس']);
const ADULT_PIECES = ['pornhub', 'xvideo', 'xnxx', 'xhamster', 'onlyfans', 'brazzers', 'spankbang', 'redtube', 'youporn', 'chaturbate',
  'stripchat', 'sexvid', 'sex video', 'سكس', 'افلام سكس', 'فيديو سكس', 'اباحي', 'بورنو'];

function adultText(s) {
  const t = String(s || '').toLowerCase().replace(/[أإآ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه').replace(/[\u064B-\u0652\u0640]/g, '');
  if (!t.trim()) return false;
  if (ADULT_PIECES.some(p => t.includes(p))) return true;
  return t.split(/[^\p{L}\p{N}]+/u).some(w => ADULT_WORDS.has(w));
}

function searchQuery(url) {
  try {
    const u = new URL(url);
    if (!/^https?:$/.test(u.protocol)) return '';
    for (const k of ['q', 'p', 'text', 'search_query', 'query', 'k', 'wd']) { const v = u.searchParams.get(k); if (v) return v; }
    return '';
  } catch (e) { return ''; }
}

chrome.tabs.onUpdated.addListener((tabId, info) => {
  const url = info.url;
  if (!url || url.startsWith('chrome-extension:')) return;
  const q = searchQuery(url);
  if (q && adultText(q)) {
    chrome.tabs.update(tabId, { url: chrome.runtime.getURL('blocked.html#adult') }).catch(() => {});
    bump('adult');
    api('/alert', { why: 'adult' }).catch(() => {});
  }
});
