const $ = id => document.getElementById(id);
async function show() {
  const s = await chrome.storage.local.get(['code', 'name', 'lastOk', 'lastError']);
  $('code').value = s.code || '';
  $('name').value = s.name || '';
  const fresh = s.lastOk && Date.now() - s.lastOk < 90000;
  $('state').innerHTML = !s.code ? 'لسه مش متربط.' : fresh && !s.lastError
    ? '<span class="ok">✅ متوصل بنوفا</span>' : '<span class="bad">⚠️ ' + (s.lastError || 'مستني نوفا… افتح نوفا') + '</span>';
}
$('save').onclick = async () => {
  await chrome.storage.local.set({ code: $('code').value.trim().toUpperCase(), name: $('name').value.trim(), lastError: '' });
  await chrome.runtime.sendMessage({ type: 'restart' }).catch(() => {});
  $('state').textContent = 'بيتربط…';
  setTimeout(show, 2500);
};
show();

// ----- protection summary, blocked channels, "block this channel" -----
async function showProtection() {
  const s = await chrome.storage.local.get(['stats', 'channels']);
  const st = s.stats || {};
  $('protect').innerHTML = '🛡️ الإباحية: مقفولة دايمًا (' + (st.adult || 0) + ' مرة)<br>' +
    '📵 فيسبوك وانستجرام وتيك توك: مقفولين (' + (st.social || 0) + ')<br>' +
    '⏸️ شورتس يوتيوب: مقفولة (' + (st.shorts || 0) + ')<br>' +
    '🧹 تابات فاضية اتقفلت: ' + (st.emptyClosed || 0);
  const ch = s.channels || [];
  $('channels').textContent = ch.length ? ch.map(c => c.name || ('@' + c.handle) || c.id).join('، ') : 'مفيش';
}

async function setupYouTube() {
  const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  if (!tab || !/^https?:\/\/([^/]*\.)?youtube\.com\//.test(tab.url || '')) return;
  $('yt').style.display = 'block';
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
  $('updMsg').textContent = 'النسخة ' + have + ' — بدوّر على تحديث…';
  const r = await chrome.runtime.sendMessage({ type: 'checkUpdate' }).catch(() => null);
  const latest = r && r.latest;
  if (!r || r.error) { $('updMsg').textContent = 'النسخة ' + have + ' (نوفا مش متوصل، مش عارف أدوّر على تحديث)'; return; }
  if (latest && newer(latest, have)) {
    $('updMsg').innerHTML = 'النسخة ' + have + ' — <b>فيه نسخة جديدة ' + latest + '</b>';
    $('updBtn').style.display = 'block';
  } else $('updMsg').textContent = 'النسخة ' + have + ' ✅ دي آخر نسخة';
}
$('updBtn').onclick = async () => {
  $('updBtn').disabled = true;
  $('updMsg').textContent = 'نوفا بيجهّز النسخة الجديدة… هيفتح وتشوفه بيركّبها، سيبه يكمل.';
  const r = await chrome.runtime.sendMessage({ type: 'update' }).catch(() => null);
  if (!r || !r.ok) { $('updBtn').disabled = false; $('updMsg').textContent = 'مقدرتش أكلم نوفا: ' + ((r && r.error) || 'افتح نوفا وجرّب تاني'); }
};
showUpdate();
