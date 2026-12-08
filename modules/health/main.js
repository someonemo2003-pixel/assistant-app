// Food & weight, gently: log what was eaten (approximate kcal), weight once a week, one small step at a time.
// No bans, no guilt, no calorie number from Nova itself (only a doctor's, from the settings).

var STEPS = [
  'الأسبوع ده سجّل أكلك بس، من غير ما تغيّر أي حاجة. عايزين نعرف نقطة البداية.',
  'قلّل المشروبات المسكّرة والعصاير والكانز. المية والشاي من غير سكر كتير أحسن.',
  'خلي فيه خضار أو سلطة في وجبة واحدة على الأقل كل يوم.',
  'قلّل العيش أو الرز شوية في وجبة واحدة بس، مش كل الوجبات.',
  'كُل ببطء، واشرب كوباية مية قبل الأكل.',
  'خلي العشا بدري شوية وأخف.',
  'السناكس: فاكهة أو زبادي أغلب الوقت، والحلو مسموح بس بكمية أصغر.',
  'كمّل على كل اللي فات، وخد بالك من الأكل وإنت متضايق أو زهقان.'
];

function pad(n) { return (n < 10 ? '0' : '') + n; }
function dayKey(t) { var d = new Date(t || nova.now()); return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
function meals() { return nova.storage.get('meals') || {}; }
function weights() { return nova.storage.get('weights') || []; }
function sum(list) { var s = 0; (list || []).forEach(function (m) { s += m.kcal || 0; }); return Math.round(s); }
function target() { var t = parseInt(nova.settings.get('target'), 10); return t > 0 ? t : 0; }

function stage() {
  var s = nova.storage.get('stage');
  if (!s) { s = { i: 0, since: nova.now() }; nova.storage.set('stage', s); }
  return s;
}

/** Items from the AI when the caller didn't give any. */
function estimate(text) {
  var out = nova.ai.ask(
    'قدّر السعرات الحرارية لكل صنف في الوجبة دي، بأحجام البيت المصري العادية. رد بـ JSON بس، مصفوفة من ' +
    '{"name": "...", "kcal": رقم}. الوجبة: ' + text, { json: true });
  var s = String(out || '');
  var a = s.indexOf('['), b = s.lastIndexOf(']');
  if (a < 0 || b <= a) return [];
  try { return JSON.parse(s.substring(a, b + 1)); } catch (e) { return []; }
}

function addMeal(text, items, meal) {
  if (typeof items === 'string') { try { items = JSON.parse(items); } catch (e) { items = null; } }
  if (!items || !items.length) items = estimate(text);
  items = (items || []).map(function (x) { return { name: String(x.name || ''), kcal: Math.max(0, Math.round(+x.kcal || 0)) }; });
  var all = meals();
  var k = dayKey();
  var e = { t: nova.now(), text: String(text), meal: meal || '', items: items, kcal: sum(items) };
  (all[k] = all[k] || []).push(e);
  // Keep 120 days.
  var keys = Object.keys(all).sort();
  while (keys.length > 120) delete all[keys.shift()];
  nova.storage.set('meals', all);
  return { entry: e, today: sum(all[k]) };
}

function addWeight(kg) {
  kg = Math.round(parseFloat(String(kg).replace(',', '.')) * 10) / 10;
  if (!(kg > 25 && kg < 350)) return { error: 'رقم الوزن مش مظبوط' };
  var w = weights();
  var prev = w.length ? w[w.length - 1] : null;
  w.push({ t: nova.now(), kg: kg });
  if (w.length > 400) w = w.slice(w.length - 400);
  nova.storage.set('weights', w);
  return { kg: kg, prev: prev ? prev.kg : null, first: w[0].kg };
}

// ---------- tools ----------

function logTool(a) {
  var r = addMeal(a.text, a.items, a.meal);
  var t = target();
  return 'Logged "' + r.entry.text + '" ≈ ' + r.entry.kcal + ' kcal. Today so far ≈ ' + r.today + ' kcal' +
    (t ? ' (doctor\'s number: ' + t + ')' : '') + '. Confirm in one short friendly line, no judging.';
}

function weightTool(a) {
  var r = addWeight(a.kg);
  if (r.error) return r.error;
  var d = r.prev == null ? null : Math.round((r.kg - r.prev) * 10) / 10;
  var total = Math.round((r.kg - r.first) * 10) / 10;
  return 'Weight ' + r.kg + ' kg logged.' + (d == null ? ' First one.' : ' Change since last: ' + d + ' kg; since the start: ' + total + ' kg.') +
    ' Reply kindly in one line; a week up is normal, the trend over weeks is what matters.';
}

function todayTool() {
  var list = meals()[dayKey()] || [];
  var s = stage();
  return JSON.stringify({ meals: list.map(function (m) { return m.text + ' ≈ ' + m.kcal; }), total: sum(list), doctor_target: target() || null,
    current_step: STEPS[Math.min(s.i, STEPS.length - 1)] });
}

function weekTool() {
  var all = meals(), days = [];
  for (var i = 6; i >= 0; i--) { var k = dayKey(nova.now() - i * 86400000); days.push({ day: k, kcal: sum(all[k]), meals: (all[k] || []).length }); }
  var w = weights().slice(-6).map(function (x) { return { day: dayKey(x.t), kg: x.kg }; });
  return JSON.stringify({ days: days, weights: w, doctor_target: target() || null });
}

function undoTool() {
  var all = meals(), k = dayKey();
  if (!all[k] || !all[k].length) return 'Nothing logged today.';
  var e = all[k].pop();
  nova.storage.set('meals', all);
  return 'Removed "' + e.text + '".';
}

// ---------- schedules ----------

function evening() {
  if (nova.settings.get('evening') === false) return;
  var list = meals()[dayKey()] || [];
  if (!list.length) return;
  nova.notify('🍎 أكل النهارده', list.length + ' وجبات، حوالي ' + sum(list) + ' سعر. تصبح على خير 🌙');
}

function weighReminder() {
  if (nova.settings.get('weekly_weight') === false) return;
  if (new Date(nova.now()).getDay() !== 5) return; // Friday
  var w = weights();
  if (w.length && nova.now() - w[w.length - 1].t < 6 * 86400000) return;
  nova.notify('⚖️ الوزن الأسبوعي', 'وزنك النهارده كام؟ قولّه لنوفا أو سجّله في صفحة الأكل والوزن.');
}

function statusText() {
  var list = meals()[dayKey()] || [];
  var w = weights();
  var s = stage();
  return 'النهارده: ' + list.length + ' وجبات · حوالي ' + sum(list) + ' سعر' +
    (w.length ? '\nآخر وزن: ' + w[w.length - 1].kg + ' كجم' : '') +
    '\nالخطوة ' + (Math.min(s.i, STEPS.length - 1) + 1) + ' من ' + STEPS.length;
}

// ---------- the page ----------

function page_data() {
  var all = meals(), days = [];
  for (var i = 13; i >= 0; i--) { var k = dayKey(nova.now() - i * 86400000); days.push({ day: k.substring(5), kcal: sum(all[k]) }); }
  var s = stage();
  var weekDone = nova.now() - s.since >= 7 * 86400000;
  return {
    today: (all[dayKey()] || []).map(function (m, idx) { return { idx: idx, text: m.text, kcal: m.kcal, t: m.t }; }),
    total: sum(all[dayKey()]),
    target: target(),
    days: days,
    weights: weights().slice(-60).map(function (x) { return { day: dayKey(x.t).substring(5), kg: x.kg }; }),
    step: { n: Math.min(s.i, STEPS.length - 1) + 1, of: STEPS.length, text: STEPS[Math.min(s.i, STEPS.length - 1)],
      canNext: weekDone && s.i < STEPS.length - 1, daysLeft: Math.max(0, 7 - Math.floor((nova.now() - s.since) / 86400000)) }
  };
}

function page_add(a) {
  if (!a || !String(a.text || '').trim()) return { error: 'اكتب أكلت إيه' };
  addMeal(String(a.text).trim(), null, '');
  return page_data();
}

function page_delete(a) {
  var all = meals(), k = dayKey();
  if (all[k] && all[k][a.idx]) { all[k].splice(a.idx, 1); nova.storage.set('meals', all); }
  return page_data();
}

function page_weight(a) {
  var r = addWeight(a.kg);
  if (r.error) return r;
  return page_data();
}

function page_next() {
  var s = stage();
  if (nova.now() - s.since >= 7 * 86400000 && s.i < STEPS.length - 1) { s.i++; s.since = nova.now(); nova.storage.set('stage', s); }
  return page_data();
}
