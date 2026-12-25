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
    let ch = null;
    try { ch = await chrome.tabs.sendMessage(tab.id, { type: 'channel' }); } catch (e) { /* page not ready */ }
    if (!ch || !(ch.handle || ch.id || ch.name)) { $('chMsg').textContent = 'افتح فيديو أو صفحة القناة الأول.'; return; }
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
  const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  if (tab && /^https?:/.test(tab.url || '')) page = { link: tab.url, title: (tab.title || tab.url).replace(/^\(\d+\)\s*/, '').replace(/ - YouTube$/, '') };
  if (page) { $('tabTitle').textContent = page.title; $('tabHost').textContent = new URL(page.link).hostname.replace(/^www\./, ''); }
  else otherLink();
  const saved = (await chrome.storage.local.get(['watchState', 'watchQueue']));
  paintLists(saved.watchState); paintPicks(saved.watchState); paintSent(saved.watchQueue || []);
  showWatch();
}
/** Nova's answer when it's running, else what it said last time. */
async function showWatch() {
  const r = await ask({ type: 'watchState' });
  if (r) { paintLists(r.state); paintPicks(r.state); paintSent(r.queue); }
  show();
}
function otherLink() { page = null; $('tabTitle').textContent = 'الصق اللينك'; $('tabHost').textContent = ''; $('link').hidden = false; $('other').hidden = true; }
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
    const say = x.state === 'queued' ? 'مستني نوفا. هيتبعت لوحده أول ما تفتحه.' : x.state === 'failed' ? x.error : x.waiting ? 'اتحفظ، ولسه بيتقري' : x.added ? 'اتحفظ في نوفا' : 'محفوظ عندك من قبل كده';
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
  $('send').disabled = false; $('send').textContent = 'احفظ في نوفا';
  if (r && r.error) { $('sent').replaceChildren(el('p', 'bad small', r.error)); return; }
  $('link').value = ''; $('newList').value = '';
  if (l === '+') $('list').value = '';
  showWatch();
};
setupWatch();
