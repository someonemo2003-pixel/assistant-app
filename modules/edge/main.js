// Nova ↔ Edge Canary on this phone, through the "Nova for Edge" extension (one per Edge profile).

function out(r, fallback) {
  if (r && r.error) return 'Error: ' + r.error;
  return JSON.stringify(r === undefined || r === null ? fallback : r);
}

function profileOf(a) {
  return (a && a.profile) || (nova.settings ? String(nova.settings.get('default_profile') || '') : '');
}

function run(cmd, args, a, timeout) {
  return nova.browser.run(cmd, args || {}, profileOf(a), timeout);
}

function pairCode() {
  var c = nova.browser.code(false);
  return 'Tell the user: كود ربط Edge هو ' + c.code + ' — اكتبه في إضافة Nova في كل بروفايل في Edge Canary.';
}

function tabArg(a) {
  var o = {};
  var id = parseInt(a.tab_id, 10);
  if (id > 0) o.tabId = id;
  return o;
}

function yes(v) { return /^(y|yes|true|1|اه|أيوه|ايوه|نعم)$/i.test(String(v || '').trim()); }

function profiles() {
  var list = nova.browser.profiles() || [];
  if (!list.length) return 'No Edge profile is linked yet. ' + howTo();
  return JSON.stringify(list);
}

function tabs(a) { return out(nova.browser.tabs(profileOf(a))); }

function readPage(a) {
  var args = tabArg(a);
  var n = parseInt(a.max_chars, 10);
  if (n > 0) args.max = n;
  return out(run('read', args, a, 25000));
}

function open(a) {
  var args = { url: String(a.what || '').trim() };
  if (yes(a.same_tab)) args.newTab = false;
  return out(run('open', args, a));
}

function switchTab(a) { return out(run('activate', tabArg(a), a)); }

function closeTabs(a) {
  var ids = String(a.tab_ids || '').match(/\d+/g) || [];
  return out(run('close', { tabIds: ids.map(Number) }, a));
}

function click(a) {
  var args = tabArg(a);
  if (a.selector) args.selector = String(a.selector); else args.text = String(a.text || '');
  if (!args.selector && !args.text) return 'Error: say what to click (its text).';
  return out(run('click', args, a));
}

function fill(a) {
  var args = tabArg(a);
  args.value = String(a.value || '');
  if (a.selector) args.selector = String(a.selector); else args.label = String(a.field || '');
  if (yes(a.submit)) args.submit = true;
  return out(run('fill', args, a));
}

function pageAction(a) {
  var act = String(a.action || '').trim().toLowerCase();
  if (act === 'back' || act === 'reload') return out(run(act, tabArg(a), a));
  var args = tabArg(a);
  args.direction = act || 'down';
  return out(run('scroll', args, a));
}

function history(a) {
  return out(run('history', { query: String(a.query || ''), days: parseInt(a.days, 10) || 30, max: 30 }, a));
}

function bookmarks(a) { return out(run('bookmarks', { query: String(a.query || ''), max: 40 }, a)); }

function newCode() {
  var c = nova.browser.code(true);
  return 'New pairing code: ' + c.code + ' — the user must type it in the Nova extension in every Edge profile.';
}

function howTo() {
  var c = nova.browser.code(false);
  return 'The user installs the "Nova for Edge" extension in Edge Canary, then opens it and types the pairing code ' + c.code + '.';
}

function statusText() {
  var c = nova.browser.code(false);
  var list = nova.browser.profiles() || [];
  var lines = [];
  var on = list.filter(function (p) { return p.online; });
  lines.push(on.length ? '✅ Edge متوصل (' + on.length + ' بروفايل)' : (list.length ? '⏸️ Edge مش مفتوح دلوقتي' : '🔗 لسه مفيش بروفايل متربط'));
  lines.push('كود الربط: ' + c.code);
  list.forEach(function (p) {
    lines.push((p.online ? '🟢 ' : '⚪ ') + p.name + (p.email && p.email !== p.name ? ' (' + p.email + ')' : '') + ' — ' + p.tabs + ' تاب');
  });
  if (!list.length) lines.push('افتح الإضافة في كل بروفايل في Edge واكتب الكود ده.');
  return lines.join('\n');
}

function diagnosis() {
  if (!nova.browser.diagnose) return 'Error: needs Nova 5.9 or newer.';
  var r = nova.browser.diagnose();
  if (!r || !r.file || /^Error/.test(r.file)) return 'Error: ' + (r && r.file || 'no file');
  // Newer Nova keeps the file inside the app and shows it in the chat (FILE: line); older ones saved it in Downloads.
  if (r.file.charAt(0) === '/') {
    return 'Diagnosis file saved.\nFILE:' + r.file + '\nTell the user (Arabic): ملف تشخيص Edge جاهز تحت، متحفظ جوه نوفا بس. دوس «شارك» وابعته لـ Claude يحلله.';
  }
  return 'Diagnosis file saved: ' + r.file + '. Tell the user (Arabic): الملف اتحفظ في التنزيلات باسم ' + r.file.replace('Download/', '') +
    '، ابعته لـ Claude عشان يحلله.';
}

function visits(a) {
  if (!nova.browser.visits) return 'Error: needs Nova 5.9 or newer.';
  var list = nova.browser.visits(String(a.query || ''), parseInt(a.hours, 10) || 24, parseInt(a.limit, 10) || 50) || [];
  if (!list.length) return 'No pages in that time.';
  return JSON.stringify(list.map(function (v) {
    var d = new Date(v.at);
    return { time: d.getHours() + ':' + (d.getMinutes() < 10 ? '0' : '') + d.getMinutes(), day: d.getDate() + '/' + (d.getMonth() + 1), title: v.title, url: v.url, profile: v.profile };
  }));
}

function blockChannel(a) {
  var handle = String(a.handle || '').trim().replace(/^@/, '');
  var name = String(a.name || '').trim();
  if (!handle && !name) return 'Error: which channel? (@handle or exact name)';
  return out(run('block_channel', { handle: handle, name: name }, a));
}

function blockedChannels(a) { return out(run('channels', {}, a)); }

function blockSite(a) {
  var site = String(a.site || '').trim();
  if (!site) return 'Error: which site? (chess.com, or a word like chess)';
  return out(run('block_site', { site: site }, a));
}

function blockedSites(a) { return out(run('sites', {}, a)); }
