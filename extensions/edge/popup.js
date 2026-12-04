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
