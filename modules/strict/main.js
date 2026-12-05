// The strict mode: Nova's own lock (native), set up and scheduled from here.

function setting(k, d) { var v = nova.settings.get(k); return v === null || v === undefined || v === '' ? d : v; }
function list(v) { if (typeof v === 'string') { try { v = JSON.parse(v); } catch (e) { v = v ? [v] : []; } } return v || []; }
function label(m) {
  var L = { 15: 'ربع ساعة', 30: 'نص ساعة', 60: 'ساعة', 90: 'ساعة ونص', 120: 'ساعتين', 180: '3 ساعات', 240: '4 ساعات' };
  return L[m] || (m >= 60 && m % 60 === 0 ? (m / 60) + ' ساعات' : m + ' دقيقة');
}
function hm(t) { var x = /^(\d{1,2})[:.](\d{2})/.exec(String(t || '')); return x ? +x[1] * 60 + +x[2] : null; }
function clock(ms) { var d = new Date(ms); var h = d.getHours(), m = d.getMinutes(); return (h % 12 || 12) + ':' + (m < 10 ? '0' : '') + m + (h < 12 ? ' ص' : ' م'); }

/** Keeps the native lock's allowed apps in step with the settings (only when they change). */
function sessions() {
  return list(setting('sessions', [])).filter(function (x) { return hm(x.at) !== null; })
    .map(function (x) { return { at: x.at, minutes: +x.minutes || 60, days: list(x.days).map(Number) }; });
}

function sync() {
  var cfg = JSON.stringify([setting('whatsapp', true) !== false, setting('telegram', true) !== false, setting('quran', true) !== false, setting('docs', true) !== false, list(setting('extra', [])), sessions()]);
  if (nova.storage.get('cfg') === cfg) return null;
  var r = nova.strict.configure({ whatsapp: setting('whatsapp', true) !== false, telegram: setting('telegram', true) !== false,
    quran: setting('quran', true) !== false, docs: setting('docs', true) !== false,
    extra: list(setting('extra', [])), sessions: sessions() });
  nova.storage.set('cfg', cfg);
  if (r && r.not_found && r.not_found.length) nova.notify('الوضع الحازم', 'مش لاقي التطبيقات دي: ' + r.not_found.join('، '));
  return r;
}

function startTool(a) {
  var m = Math.round(+a.minutes || 0);
  if (m < 1 || m > 480) return 'Error: minutes must be 1-480';
  sync();
  var r = nova.strict.start(m);
  if (!r || r.error) return 'Error: ' + ((r && r.error) || 'could not start');
  return 'الوضع الحازم شغال لحد ' + clock(r.until) + ' (' + label(r.left_minutes) + '). مفيش غير المكالمات' +
    (r.whatsapp ? ' والواتساب' : '') + (r.telegram ? ' والتليجرام' : '') + '.';
}

function statusTool() {
  sync();
  var s = nova.strict.status() || {};
  return JSON.stringify({ active: !!s.active, left_minutes: s.left_minutes || 0, until: s.active ? clock(s.until) : '',
    allowed: ['calls'].concat(s.whatsapp ? ['whatsapp'] : [], s.telegram ? ['telegram'] : [], s.extra || []),
    sessions: list(setting('sessions', [])).map(function (x) { return x.at + ' — ' + label(+x.minutes || 60); }) });
}

/** Keeps the native lock in step with the settings (the daily sessions run on exact alarms in Nova). */
function tick() { sync(); }

function statusText() {
  sync();
  var s = nova.strict.status() || {};
  var lines = [];
  lines.push(s.active ? '🔒 شغال — فاضل ' + label(s.left_minutes) + ' (لحد ' + clock(s.until) + ')' : '🔓 مش شغال');
  var allowed = ['المكالمات'].concat(s.whatsapp ? ['الواتساب'] : [], s.telegram ? ['التليجرام'] : []);
  if (setting('quran', true) !== false) allowed.push('القرآن');
  if (setting('docs', true) !== false) allowed.push('Honor Docs');
  var others = (s.extra || []).length - (setting('quran', true) !== false ? 1 : 0) - (setting('docs', true) !== false ? 1 : 0);
  if (others > 0) allowed.push(others + ' تطبيق تاني');
  lines.push('المسموح: ' + allowed.join('، '));
  var ses = list(setting('sessions', []));
  if (ses.length) lines.push('مواعيد ثابتة: ' + ses.map(function (x) { return x.at + ' (' + label(+x.minutes || 60) + ')'; }).join('، '));
  lines.push('تشغّله من زرار + في الشات، أو قول لنوفا «الوضع الحازم ساعة».');
  return lines.join('\n');
}
