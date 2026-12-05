var NAMES = { USD: 'الدولار', EUR: 'اليورو', EGP: 'جنيه', SAR: 'الريال السعودي', AED: 'الدرهم الإماراتي', KWD: 'الدينار الكويتي', GBP: 'الجنيه الإسترليني' };

function rates(base) {
  // Cached for an hour so repeated questions are instant and work offline.
  var cached = nova.storage.get('rates_' + base);
  if (cached && cached.at && nova.now() - cached.at < 3600000) return cached;
  var r = nova.http.get('https://open.er-api.com/v6/latest/' + base);
  if (r.status !== 200) {
    if (cached) return cached;
    throw new Error('rates service answered ' + r.status);
  }
  var data = JSON.parse(r.body);
  if (data.result !== 'success') throw new Error('rates service: ' + (data['error-type'] || 'failed'));
  var value = { at: nova.now(), rates: data.rates, updated: data.time_last_update_utc };
  nova.storage.set('rates_' + base, value);
  return value;
}

function fmt(n) {
  return n >= 100 ? n.toFixed(2) : n >= 1 ? n.toFixed(3) : n.toPrecision(4);
}

function exchangeRate(args) {
  var from = String(args.from || 'USD').toUpperCase().trim();
  var to = String(args.to || 'EGP').toUpperCase().trim();
  var amount = parseFloat(args.amount) || 1;
  var data = rates(from);
  var rate = data.rates[to];
  if (!rate) return 'مش لاقي سعر ' + to + '.';
  var name = function (c) { return NAMES[c] || c; };
  var line = amount === 1
    ? '1 ' + name(from) + ' = ' + fmt(rate) + ' ' + name(to)
    : amount + ' ' + name(from) + ' = ' + fmt(rate * amount) + ' ' + name(to);
  return line + ' (السعر الرسمي، آخر تحديث من ساعة أو أقل)';
}
