// Telegram shield rules. Nova (the app) holds the Telegram session and does what this file decides.
// To change the rules for every phone: edit here and bump the version in manifest.json. No app update needed.

/** Extra words (on top of Nova's built-in adult word list) that mark a channel/group/bot/pack as 18+. */
var EXTRA_WORDS = [
  'onlyfans', 'nsfw', 'xxx', '18+', '+18', 'nudes', 'leaks', 'hentai', 'سكس', 'نيك', 'محارم', 'افلام للكبار', 'للكبار فقط',
  'بنات ساخنة', 'ممنوع للاطفال', 'فضائح'
];

/** Bots: closed when they look adult. (Set to true to block every bot except ALLOWED_BOTS.) */
var BLOCK_ALL_BOTS = false;
var ALLOWED_BOTS = [];

function isAdult(text) {
  if (!text) return false;
  var t = String(text).toLowerCase();
  for (var i = 0; i < EXTRA_WORDS.length; i++) if (t.indexOf(EXTRA_WORDS[i]) >= 0) return true;
  return nova.adult.matches(text);
}

function chatIsBad(c) {
  if (!c || c.error) return false;
  if (c.kind === 'person') return false;
  if (c.sensitive || (c.restricted && c.restricted.length)) return true;
  if (isAdult(c.title) || isAdult(c.description)) return true;
  var names = c.usernames || [];
  for (var i = 0; i < names.length; i++) if (isAdult(names[i])) return true;
  if (c.kind === 'bot' && BLOCK_ALL_BOTS) {
    for (var j = 0; j < ALLOWED_BOTS.length; j++) if (String(c.title).toLowerCase().indexOf(ALLOWED_BOTS[j].toLowerCase()) >= 0) return false;
    return true;
  }
  return false;
}

function removeChat(c) {
  return c.kind === 'bot' ? nova.telegram.blockBot(c.id) : nova.telegram.leave(c.id);
}

function packsSweep(live) {
  var removed = [];
  var packs = nova.telegram.packs() || [];
  if (packs.error) return removed;
  packs.forEach(function (p) {
    if (isAdult(p.title) || isAdult(p.name)) {
      var r = nova.telegram.removePack(p.id) || {};
      if (r.ok) removed.push(p.title);
    }
  });
  if (live && removed.length) nova.adult.strict('telegram-stickers');
  return removed;
}

/** Live: something just happened on the account (any device). The weak moment → strict mode too. */
function onEvent(e) {
  if (typeof e === 'string') { try { e = JSON.parse(e); } catch (x) { e = {}; } }
  if (!e) return;
  if (e.type === 'chat' || e.type === 'marked') {
    var c = nova.telegram.chat(e.id);
    if (chatIsBad(c)) {
      var r = removeChat(c) || {};
      if (r.ok) nova.adult.strict('telegram-joined');
    }
  } else if (e.type === 'packs') {
    packsSweep(true);
  }
}

/** Every hour: the filter, every chat, every pack. */
function sweep() {
  nova.telegram.filterOn();
  var chats = nova.telegram.chats() || [];
  if (chats.error) return 'not ready';
  var left = [];
  var cache = nova.storage.get('checked') || {};
  var now = nova.now();
  chats.forEach(function (c) {
    if (c.kind === 'person') return;
    var bad = chatIsBad(c);
    // The description needs one more call: only for channels/groups not checked in the last 6 hours.
    if (!bad && (c.kind === 'channel' || c.kind === 'group') && !(cache[c.id] > now - 6 * 3600000)) {
      bad = chatIsBad(nova.telegram.chat(c.id));
      cache[c.id] = now;
    }
    if (bad) { var r = removeChat(c) || {}; if (r.ok) left.push(c.title); }
  });
  nova.storage.set('checked', cache);
  var packs = packsSweep(false);
  nova.telegram.report({ at: now, chats: chats.length, left: left, packs: packs, by: 'module' });
  return 'chats ' + chats.length + ', left ' + left.length + ', packs ' + packs.length;
}

function statusText() {
  var s = nova.telegram.status() || {};
  if (!s.linked) return 'مش مربوطة: ⚡ ← 🛡️ حماية تليجرام';
  var last = s.last || {};
  return '🛡️ شغالة' + (last.chats ? ' · آخر مراجعة: ' + last.chats + ' شات' : '') + ' · اتشال لحد دلوقتي: ' + (s.removed_total || 0);
}
