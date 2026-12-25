var CODES = {
  0: 'صافي', 1: 'صافي غالبًا', 2: 'غيوم خفيفة', 3: 'غايم', 45: 'شبورة', 48: 'شبورة',
  51: 'رذاذ خفيف', 53: 'رذاذ', 55: 'رذاذ تقيل', 61: 'مطر خفيف', 63: 'مطر', 65: 'مطر تقيل',
  71: 'تلج خفيف', 73: 'تلج', 75: 'تلج تقيل', 80: 'زخات مطر', 81: 'زخات مطر', 82: 'زخات قوية',
  95: 'عواصف رعدية', 96: 'عواصف ورعد', 99: 'عواصف ورعد'
};
var DAYS = ['الحد', 'الاتنين', 'التلات', 'الأربع', 'الخميس', 'الجمعة', 'السبت'];

function place(city) {
  if (city) {
    var g = nova.http.json('https://geocoding-api.open-meteo.com/v1/search?count=1&language=ar&name=' + encodeURIComponent(city));
    if (!g.results || !g.results.length) throw new Error('مش لاقي مدينة اسمها ' + city);
    return { lat: g.results[0].latitude, lng: g.results[0].longitude, name: g.results[0].name };
  }
  var loc = nova.tool.call('get_location', {});
  var m = /lat=([-\d.]+), lng=([-\d.]+)/.exec(String(loc));
  if (!m) throw new Error('مش عارف مكانك: شغّل الموقع أو قول اسم المدينة.');
  return { lat: parseFloat(m[1]), lng: parseFloat(m[2]), name: 'مكانك' };
}

function weather(args) {
  var p = place(String(args.city || '').trim());
  var days = Math.max(1, Math.min(7, parseInt(args.days, 10) || 3));
  var w = nova.http.json('https://api.open-meteo.com/v1/forecast?latitude=' + p.lat + '&longitude=' + p.lng +
    '&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m' +
    '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=' + days);
  var c = w.current;
  var out = p.name + ' دلوقتي: ' + Math.round(c.temperature_2m) + '° (بيتحس ' + Math.round(c.apparent_temperature) + '°)، ' +
    (CODES[c.weather_code] || '') + '، رياح ' + Math.round(c.wind_speed_10m) + ' كم/س';
  for (var i = 0; i < w.daily.time.length; i++) {
    var d = new Date(w.daily.time[i] + 'T12:00:00');
    var rain = w.daily.precipitation_probability_max[i];
    out += '\n' + (i === 0 ? 'النهارده' : DAYS[d.getDay()]) + ': ' + Math.round(w.daily.temperature_2m_min[i]) + '°–' +
      Math.round(w.daily.temperature_2m_max[i]) + '°، ' + (CODES[w.daily.weather_code[i]] || '') +
      (rain >= 30 ? '، احتمال مطر ' + rain + '%' : '');
  }
  return out;
}
