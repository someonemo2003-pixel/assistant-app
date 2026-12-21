// Eating, simple: every evening two questions answered with one tap — how many meals, and how full.
// Nothing here may ever show "undefined", "null" or "NaN": every value read from storage or the phone
// goes through meals()/fullness()/nights() first, and the page gets ready-to-print text.

var FULL = { light: 'خفيف', full: 'شبعت', heavy: 'زيادة' };
var DOT = { light: '🟢', full: '🟡', heavy: '🔴' };
var NONE = '—';                    // a number we don't have yet
var NO_DATA = 'لسه مفيش بيانات';   // a whole section with nothing in it yet

function pad(n) { return (n < 10 ? '0' : '') + n; }
function dayKey(t) { var d = new Date(t || nova.now()); return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }

/** The saved days, or {} when the key is missing, empty or not an object (old or broken data must still open). */
function days() {
  var all = null;
  try { all = nova.storage.get('days'); } catch (e) { all = null; }
  return all && typeof all === 'object' && !(all instanceof Array) ? all : {};
}

/** Meals as a whole number (0–20), or -1 when not logged. Old saves kept it as text ("2"); a few kept "undefined". */
function meals(v) {
  if (v === null || v === undefined || v === '') return -1;
  var n = parseInt(v, 10);
  return isFinite(n) && n >= 0 && n <= 20 ? n : -1;
}
/** light | full | heavy, or '' when not answered. */
function fullness(v) { return FULL.hasOwnProperty(v) ? v : ''; }
/** A day as read from storage, cleaned. */
function day(d) { d = d && typeof d === 'object' ? d : {}; return { meals: meals(d.meals), fullness: fullness(d.fullness) }; }
function round1(x) { return Math.round(x * 10) / 10; }

function save(key, patch) {
  var all = days();
  var d = all[key] && typeof all[key] === 'object' ? all[key] : {};
  for (var k in patch) d[k] = patch[k];
  all[key] = d;
  var keys = Object.keys(all).sort();
  while (keys.length > 400) delete all[keys.shift()];
  nova.storage.set('days', all);
  return day(d);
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
  var n = meals(a && a.value);
  if (n < 0) return;
  save(answerDay(), { meals: String(n), at: nova.now() });
  askFullness();
}

function act_full(a) {
  var f = fullness(a && a.value);
  if (!f) return;
  save(answerDay(), { fullness: f, at: nova.now() });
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
  if (d.asked || meals(d.meals) >= 0) return;
  save(key, { asked: nova.now() });
  nova.notify('🍽️ أكلت كام وجبة النهارده؟', 'دوس على الرقم، أو افتح الصفحة لو أكتر', {
    tag: 'q1', page: true,
    actions: [{ label: '1', fn: 'meals', value: '1' }, { label: '2', fn: 'meals', value: '2' }, { label: '3', fn: 'meals', value: '3' }]
  });
}

function checkinTool(a) {
  a = a || {};
  var p = {}, n = meals(a.meals), f = fullness(a.fullness);
  if (n >= 0) p.meals = String(n);
  if (f) p.fullness = f;
  if (!p.meals && !p.fullness) return 'Nothing to log: ask how many meals and how full (light / full / heavy).';
  var d = save(answerDay(), p);
  return 'Logged today: ' + (d.meals >= 0 ? d.meals + ' meals' : 'meals not said') + ', ' +
    (d.fullness ? FULL[d.fullness] : 'fullness not said') + '. One kind line.';
}

/** The last n days, oldest first, each cleaned (missing = -1 meals / '' fullness). */
function last(n) {
  var all = days(), out = [];
  for (var i = n - 1; i >= 0; i--) {
    var k = dayKey(nova.now() - i * 86400000), d = day(all[k]);
    d.day = k;
    out.push(d);
  }
  return out;
}

/** Nights from the phone (last unlock at night → first unlock in the morning), keyed by the morning's day.
 *  No usage access, nothing recorded yet or a broken entry → that night just isn't there. */
function nights() {
  var n;
  try { n = nova.phone.nights(); } catch (e) { return {}; }
  if (!n || !(n instanceof Array)) return {};
  var out = {};
  n.forEach(function (x) {
    if (!x) return;
    var s = Number(x.start), e = Number(x.end);
    if (!isFinite(s) || !isFinite(e) || s <= 0 || e <= s || e - s > 86400000) return;
    out[dayKey(e)] = { start: s, end: e, h: round1((e - s) / 3600000) };
  });
  return out;
}

function clock(t) { var d = new Date(t); return pad(d.getHours()) + ':' + pad(d.getMinutes()); }

function weekTool() {
  var n = nights();
  var w = last(7).map(function (d) {
    var o = { day: d.day }, s = n[d.day];
    if (d.meals >= 0) o.meals = d.meals;
    if (d.fullness) o.fullness = d.fullness;
    if (s) o.sleep_hours = s.h;
    return o;
  });
  return 'Last 7 days, oldest first (a missing field was not logged): ' + JSON.stringify(w);
}

function statusText() {
  var w = last(7), heavy = 0, answered = 0;
  w.forEach(function (d) { if (d.fullness) answered++; if (d.fullness === 'heavy') heavy++; });
  if (!answered) return 'آخر 7 أيام: ' + NO_DATA;
  return 'آخر 7 أيام: جاوبت ' + answered + ' · زيادة ' + heavy + ' مرات';
}

// ---------- page ----------
// Everything the page prints is already text here: '' or NONE when missing, never null.

function page_data() {
  var list = last(28);
  var today = day(days()[answerDay()]);

  // Eating, last 7 days. The average counts only the days with meals logged.
  var count = { light: 0, full: 0, heavy: 0 }, mealSum = 0, mealDays = 0;
  list.slice(-7).forEach(function (d) {
    if (d.fullness) count[d.fullness]++;
    if (d.meals >= 0) { mealSum += d.meals; mealDays++; }
  });

  // Sleep, last 14 nights for the bars; the average counts only the last 7 nights that were recorded.
  var n = nights(), bars = [], sleepSum = 0, sleepNights = 0;
  for (var i = 13; i >= 0; i--) {
    var k = dayKey(nova.now() - i * 86400000), x = n[k];
    bars.push({ day: k.substring(5), h: x ? x.h : 0 });
    if (x && i < 7) { sleepSum += x.h; sleepNights++; }
  }
  var lastNight = n[dayKey()];

  return {
    sleep: {
      last: lastNight ? { h: String(lastNight.h), from: clock(lastNight.start), to: clock(lastNight.end) } : false,
      nights: bars,
      avg: sleepNights ? String(round1(sleepSum / sleepNights)) : '',
      empty: 'لسه مفيش ليلة متسجلة.'
    },
    today: { meals: today.meals >= 0 ? String(today.meals) : '', fullness: today.fullness },
    days: list.map(function (d) {
      return { day: d.day.substring(5), meals: d.meals >= 0 ? String(d.meals) : '', fullness: d.fullness, dot: DOT[d.fullness] || '' };
    }),
    week: {
      light: count.light, full: count.full, heavy: count.heavy,
      avgMeals: mealDays ? String(round1(mealSum / mealDays)) : NONE
    }
  };
}

function page_meals(a) { var n = meals(a && a.value); if (n >= 0) save(answerDay(), { meals: String(n) }); return page_data(); }
function page_full(a) { var f = fullness(a && a.value); if (f) save(answerDay(), { fullness: f }); return page_data(); }
