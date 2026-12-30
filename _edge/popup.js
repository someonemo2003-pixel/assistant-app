const $ = id => document.getElementById(id);
/** An element with text (titles come from web pages, so never as HTML). */
function el(tag, cls, ...kids) { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...kids.filter(k => k !== null && k !== undefined)); return e; }
async function show() {
  const s = await chrome.storage.local.get(['code', 'name', 'lastOk', 'lastError']);
  // Not over what's being typed.
  if (!$('setup').contains(document.activeElement)) { $('code').value = s.code || ''; $('name').value = s.name || ''; }
  const fresh = s.lastOk && Date.now() - s.lastOk < 90000 && !s.lastError;
  $('state').className = !s.code ? '' : fresh ? 'ok' : 'bad';
  $('state').textContent = !s.code ? 'لسه مش متربط' : fresh ? 'متوصل بنوفا' : s.lastError || 'مستني نوفا';
  $('watch').hidden = !s.code;
  if (!s.code) $('setup').open = true;
}
$('save').onclick = async () => {
  await chrome.storage.local.set({ code: $('code').value.trim().toUpperCase(), name: $('name').value.trim(), lastError: '' });
  await chrome.runtime.sendMessage({ type: 'restart' }).catch(() => {});
  $('state').textContent = 'بيتربط…';
  setTimeout(() => { show(); showWatch(); }, 2500);
};
show();

// ----- protection summary, blocked channels, "block this channel" -----
async function showProtection() {
  const s = await chrome.storage.local.get(['stats', 'channels']);
  const st = s.stats || {};
  $('protect').replaceChildren(...['الإباحية: مقفولة دايمًا (' + (+st.adult || 0) + ' مرة)', 'فيسبوك وانستجرام وتيك توك: مقفولين (' + (+st.social || 0) + ')',
    'شورتس يوتيوب: مقفولة (' + (+st.shorts || 0) + ')', 'تابات فاضية اتقفلت: ' + (+st.emptyClosed || 0)].map(x => el('div', '', x)));
  const ch = s.channels || [];
  $('channels').textContent = ch.length ? ch.map(c => c.name || ('@' + c.handle) || c.id).join('، ') : 'مفيش';
}

async function setupYouTube() {
  const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  if (!tab || !/^https?:\/\/([^/]*\.)?youtube\.com\//.test(tab.url || '')) return;
  $('yt').hidden = false;
  $('blockChannel').onclick = async () => {
    // The page as it is now: the user may have moved to another video since the popup opened.
    const now = await chrome.tabs.get(tab.id).catch(() => tab);
    $('chMsg').textContent = 'بشوف دي قناة مين…';
    const ch = await ask({ type: 'owner', url: now.url || tab.url });
    if (!ch || !(ch.handle || ch.id)) { $('chMsg').textContent = 'مش عارف قناة مين دي. افتح فيديو أو صفحة القناة وجرّب تاني.'; return; }
    $('chMsg').textContent = '';
    const label = ch.name || ('@' + ch.handle) || ch.id;
    if (!confirm('تحظر «' + label + '»؟ الحظر ده مالوش إلغاء من هنا.')) return;
    const r = await chrome.runtime.sendMessage({ type: 'addChannel', channel: ch });
    $('chMsg').textContent = r && r.error ? r.error : '✅ اتحظرت: ' + label;
    chrome.tabs.reload(tab.id);
    showProtection();
  };
}

showProtection();
setupYouTube();

// ----- update: one tap, Nova builds and installs the new version -----
function newer(a, b) {
  const x = String(a || '').split('.').map(Number), y = String(b || '').split('.').map(Number);
  for (let i = 0; i < Math.max(x.length, y.length); i++) { if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0); }
  return false;
}
async function showUpdate() {
  const have = chrome.runtime.getManifest().version;
  $('updMsg').textContent = 'النسخة ' + have + '. بدوّر على تحديث…';
  const r = await chrome.runtime.sendMessage({ type: 'checkUpdate' }).catch(() => null);
  const latest = r && r.latest;
  if (!r || r.error) { $('updMsg').textContent = 'النسخة ' + have + ' (نوفا مش متوصل، مش عارف أدوّر على تحديث)'; return; }
  if (latest && newer(latest, have)) {
    $('updMsg').textContent = 'النسخة ' + have + '، وفيه نسخة جديدة ' + latest;
    $('updBtn').hidden = false;
  } else $('updMsg').textContent = 'النسخة ' + have + '، ودي آخر نسخة';
}
$('updBtn').onclick = async () => {
  $('updBtn').disabled = true;
  $('updMsg').textContent = 'نوفا بيجهّز النسخة الجديدة… هيفتح وتشوفه بيركّبها، سيبه يكمل.';
  const r = await chrome.runtime.sendMessage({ type: 'update' }).catch(() => null);
  if (!r || !r.ok) { $('updBtn').disabled = false; $('updMsg').textContent = 'مقدرتش أكلم نوفا: ' + ((r && r.error) || 'افتح نوفا وجرّب تاني'); }
};
showUpdate();

// ----- «أتفرج على إيه»: this page or another link, straight to Nova -----
let page = null;
const ask = m => chrome.runtime.sendMessage(m).catch(() => null);

async function setupWatch() {
  const saved = await chrome.storage.local.get(['watchState', 'watchQueue']);
  paintLists(saved.watchState); paintPicks(saved.watchState); paintSent(saved.watchQueue || []);
  showWatch();
  const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  if (!tab || !/^https?:/.test(tab.url || '')) return otherLink();
  usePage(tab);
  // YouTube gives a page its name a moment after its address.
  chrome.tabs.onUpdated.addListener((id, info, t) => { if (id !== tab.id || !page || !(info.url || info.title)) return; if (/^https?:/.test(t.url || '')) usePage(t); else otherLink(); });
}
function usePage(tab) {
  const title = (tab.title || '').replace(/^\(\d+\)\s*/, '').replace(/ - YouTube$/, '');
  page = { link: tab.url, title: title && title !== 'YouTube' ? title : tab.url.replace(/^https?:\/\/(www\.|m\.)?/, '') };
  paintPage(page);
  paintKinds(tab);
}
// A sent link is followed here while Nova reads it.
chrome.storage.onChanged.addListener(c => {
  if (c.watchQueue) paintSent(c.watchQueue.newValue || []);
  if (c.watchState) { paintLists(c.watchState.newValue); paintPicks(c.watchState.newValue); }
});
function paintPage(p) { $('tabTitle').textContent = p.title; $('tabHost').textContent = p.host || new URL(p.link).hostname.replace(/^www\./, ''); }
/** What this YouTube page has to save: the video, its channel, the playlist it's playing in. Each one is a plain link to Nova. */
function pageKinds(url, title, ch) {
  const u = new URL(url), yt = 'https://www.youtube.com/', out = [];
  if (!/(^|\.)youtube\.com$/.test(u.hostname)) return out;
  const v = u.pathname === '/watch' && u.searchParams.get('v') || '', list = u.searchParams.get('list') || '';
  const video = /^[\w-]{11}$/.test(v), channelPage = /^\/(@|channel\/|c\/|user\/)/.test(u.pathname);
  if (video) out.push({ name: 'الفيديو', link: yt + 'watch?v=' + v, title });
  if (/^((PL|UU|OL|FL)[\w-]{8,60}|WL|LL)$/.test(list)) out.push({ name: 'القايمة', link: yt + 'playlist?list=' + list, title: video ? 'القايمة اللي الفيديو ده منها' : title });
  const ref = ch && (/^UC[\w-]{22}$/.test(ch.id || '') ? 'channel/' + ch.id : ch.handle ? '@' + encodeURIComponent(ch.handle) : '');
  if (video && ref) out.push({ name: 'القناة', link: yt + ref, title: ch.name || '@' + ch.handle });
  else if (channelPage) out.push({ name: 'القناة', link: url, title });
  return out;
}
let kindsOf = '', chosen = '';
/** The page's choices at once, then its channel when YouTube says whose video it is. */
async function paintKinds(tab) {
  if (tab.url !== kindsOf) { kindsOf = tab.url; chosen = ''; }
  if (!/^https?:\/\/([^/]*\.)?youtube\.com\//.test(tab.url)) { $('kinds').hidden = true; $('send').textContent = saveLabel = 'احفظ في نوفا'; return; }
  const title = page.title;
  paintChoices(tab.url, title, null);
  if (new URL(tab.url).pathname !== '/watch') return;
  const ch = await ask({ type: 'owner', url: tab.url });
  if (ch && page && kindsOf === tab.url) paintChoices(tab.url, title, ch); // else another link was chosen meanwhile
}
function paintChoices(url, title, ch) {
  const kinds = pageKinds(url, title, ch);
  if (!kinds.length) { $('kinds').hidden = true; $('send').textContent = saveLabel = 'احفظ في نوفا'; return; }
  const use = k => { page = { link: k.link, title: k.title, host: 'youtube.com' }; paintPage(page); saveLabel = 'احفظ ' + k.name + ' في نوفا'; if (!$('send').disabled) $('send').textContent = saveLabel; };
  const first = kinds.find(k => k.name === chosen) || kinds.find(k => k.name === 'القايمة') || kinds[0]; // a link inside a playlist has always meant the playlist
  $('kindRow').replaceChildren(...kinds.map(k => {
    const r = document.createElement('input'); r.type = 'radio'; r.name = 'kind'; r.checked = k === first; r.onchange = () => { chosen = k.name; use(k); };
    return el('label', '', r, k.name);
  }));
  $('kinds').hidden = kinds.length < 2;
  use(first);
}
let saveLabel = 'احفظ في نوفا';
/** Nova's answer when it's running, else what it said last time. */
async function showWatch() {
  const r = await ask({ type: 'watchState' });
  if (r) { paintLists(r.state); paintSent(r.queue); if (r.state) paintPicks(r.state); }
  show();
}
function otherLink() { page = null; $('kinds').hidden = true; $('send').textContent = saveLabel = 'احفظ في نوفا'; $('tabTitle').textContent = 'الصق اللينك'; $('tabHost').textContent = ''; $('link').hidden = false; $('other').hidden = true; }
$('other').onclick = () => { otherLink(); $('link').focus(); };

function paintLists(st) {
  const s = $('list'), was = s.value;
  s.replaceChildren(new Option('من غير قايمة', ''), ...((st && st.lists) || []).map(l => new Option(l.name + ' (' + l.count + ')', l.id)), new Option('قايمة جديدة…', '+'));
  if ([...s.options].some(o => o.value === was)) s.value = was;
  $('newList').hidden = s.value !== '+';
}
$('list').onchange = () => { $('newList').hidden = $('list').value !== '+'; if (!$('newList').hidden) $('newList').focus(); };

function paintPicks(st) {
  const items = (st && st.items) || [];
  $('picksTitle').hidden = !items.length;
  $('picks').replaceChildren(...items.map(v => {
    const pic = el('span', 'pic'), img = document.createElement('img');
    img.alt = ''; img.loading = 'lazy'; img.onerror = () => img.remove();
    if (/^[\w-]{11}$/.test(v.thumb || '')) { img.src = 'https://i.ytimg.com/vi/' + v.thumb + '/mqdefault.jpg'; pic.append(img); }
    if (v.length) pic.append(el('b', '', v.length));
    const b = el('button', 'pick', pic, el('div', '', el('span', 'title', v.title), el('span', 'muted', v.channel)));
    b.onclick = async () => { await ask({ type: 'watchOpen', id: v.id }); window.close(); };
    return b;
  }));
}

/** Where each sent link is: waiting for Nova, saved, already there, or refused (with why). */
function paintSent(queue) {
  const items = queue.filter(x => x.state !== 'done' || Date.now() - x.at < 10 * 60000).slice(-5).reverse();
  $('sent').replaceChildren(...items.map(x => {
    const say = x.state === 'queued' ? (x.tried ? 'مستني نوفا. هيتبعت لوحده أول ما تفتحه.' : 'بيتبعت لنوفا…') : x.state === 'failed' ? x.error : x.waiting ? 'اتحفظ، ولسه بيتقري' : x.added ? 'اتحفظ في نوفا' : 'محفوظ عندك من قبل كده';
    const row = el('div', 'sent', el('div', '', el('span', 'title', x.title), el('span', 'small ' + (x.state === 'failed' ? 'bad' : x.state === 'done' ? 'ok' : 'muted'), say)));
    const add = (label, type) => { const b = el('button', '', label); b.onclick = async () => { b.disabled = true; await ask({ type, id: x.id }); showWatch(); }; row.append(b); };
    if (x.state === 'failed') add('جرّب تاني', 'watchRetry');
    if (x.state !== 'done') add('شيله', 'watchDrop');
    return row;
  }));
}

$('send').onclick = async () => {
  const link = page ? page.link : $('link').value.trim(), l = $('list').value, name = $('newList').value.trim();
  if (!link) { $('link').focus(); return; }
  if (l === '+' && !name) { $('newList').focus(); return; }
  $('send').disabled = true; $('send').textContent = 'بيتبعت…';
  const r = await ask({ type: 'watchAdd', link, title: page ? page.title : link, list: l === '+' ? '' : l, new_list: l === '+' ? name : '', fav: $('fav').checked });
  $('send').disabled = false; $('send').textContent = saveLabel;
  if (r && r.error) { $('sent').replaceChildren(el('p', 'bad small', r.error)); return; }
  $('link').value = ''; $('newList').value = '';
  if (l === '+') $('list').value = '';
  showWatch();
};
setupWatch();
