// Eating, simple: every evening two questions answered with one tap — how many meals, and how full.

var FULL = { light: 'خفيف', full: 'شبعت', heavy: 'زيادة' };
var DOT = { light: '🟢', full: '🟡', heavy: '🔴' };

function pad(n) { return (n < 10 ? '0' : '') + n; }
function dayKey(t) { var d = new Date(t || nova.now()); return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
function days() { return nova.storage.get('days') || {}; }

function save(key, patch) {
  var all = days();
  var d = all[key] || {};
  for (var k in patch) d[k] = patch[k];
  all[key] = d;
  var keys = Object.keys(all).sort();
  while (keys.length > 400) delete all[keys.shift()];
  nova.storage.set('days', all);
  return d;
}

/** The day being answered: before 5 AM it's still yesterday. */
function answerDay() { var h = new Date(nova.now()).getHours(); return dayKey(nova.now() - (h < 5 ? 86400000 : 0)); }

function askFullness() {
  nova.notify('🍽️ وبطنك النهارده كانت…', 'دوسة واحدة', {
    tag: 'q2', page: true,
    actions: [{ label: 'خفيف', fn: 'full', value: 'light' }, { label: 'شبعت', fn: 'full', value: 'full' }, { label: 'زيادة', fn: 'full', value: 'heavy' }]
  });
}

function act_meals(a) {
  save(answerDay(), { meals: a.value, at: nova.now() });
  askFullness();
}

function act_full(a) {
  if (!FULL[a.value]) return;
  save(answerDay(), { fullness: a.value, at: nova.now() });
}

function tick() {
  if (nova.settings.get('ask') === false) return;
  var t = String(nova.settings.get('time') || '22:00').split(':');
  var now = new Date(nova.now());
  var mins = now.getHours() * 60 + now.getMinutes();
  var at = (parseInt(t[0], 10) || 22) * 60 + (parseInt(t[1], 10) || 0);
  if (mins < at) return;
  var key = dayKey();
  var d = days()[key] || {};
  if (d.asked || d.meals) return;
  save(key, { asked: nova.now() });
  nova.notify('🍽️ أكلت كام وجبة النهارده؟', 'دوس على الرقم، أو افتح الصفحة لو أكتر', {
    tag: 'q1', page: true,
    actions: [{ label: '1', fn: 'meals', value: '1' }, { label: '2', fn: 'meals', value: '2' }, { label: '3', fn: 'meals', value: '3' }]
  });
}

function checkinTool(a) {
  var p = {};
  if (a.meals) p.meals = String(parseInt(a.meals, 10) || a.meals);
  if (FULL[a.fullness]) p.fullness = a.fullness;
  if (!p.meals && !p.fullness) return 'Nothing to log: ask how many meals and how full (light / full / heavy).';
  var d = save(answerDay(), p);
  return 'Logged today: ' + (d.meals || '?') + ' meals, ' + (FULL[d.fullness] || 'fullness not said') + '. One kind line.';
}

function last(n) {
  var all = days(), out = [];
  for (var i = n - 1; i >= 0; i--) {
    var k = dayKey(nova.now() - i * 86400000), d = all[k] || {};
    out.push({ day: k, meals: d.meals || null, fullness: d.fullness || null });
  }
  return out;
}

function weekTool() { return JSON.stringify(last(7)); }

function statusText() {
  var w = last(7), heavy = 0, answered = 0;
  w.forEach(function (d) { if (d.fullness) answered++; if (d.fullness === 'heavy') heavy++; });
  return 'آخر 7 أيام: جاوبت ' + answered + ' · زيادة ' + heavy + ' مرات';
}

// ---------- page ----------

function page_data() {
  var list = last(28);
  var today = days()[answerDay()] || {};
  var w = list.slice(-7), cnt = { light: 0, full: 0, heavy: 0 }, meals = 0, md = 0;
  w.forEach(function (d) { if (d.fullness) cnt[d.fullness]++; if (d.meals) { meals += parseInt(d.meals, 10) || 0; md++; } });
  return {
    today: { meals: today.meals || null, fullness: today.fullness || null },
    days: list.map(function (d) { return { day: d.day.substring(5), meals: d.meals, fullness: d.fullness, dot: DOT[d.fullness] || '' }; }),
    week: { light: cnt.light, full: cnt.full, heavy: cnt.heavy, avgMeals: md ? Math.round(meals / md * 10) / 10 : null }
  };
}

function page_meals(a) { save(answerDay(), { meals: String(a.value) }); return page_data(); }
function page_full(a) { if (FULL[a.value]) save(answerDay(), { fullness: a.value }); return page_data(); }
