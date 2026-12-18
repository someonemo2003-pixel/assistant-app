function done(result, ok) {
  var r = String(result);
  return /^(error|permission|failed)/i.test(r) ? r : ok;
}

function flash(args) {
  var on = String(args.on) === 'true';
  return done(nova.tool.call('flashlight', { on: on ? 'true' : 'false' }), on ? 'نوّرت الكشاف 🔦' : 'طفيت الكشاف');
}

function volume(args) {
  var p = Math.max(0, Math.min(100, parseInt(args.percent, 10) || 0));
  return done(nova.tool.call('set_volume', { stream: 'media', percent: p }), p === 0 ? 'كتمت الصوت' : 'خليت الصوت ' + p + '%');
}

function brightness(args) {
  var p = Math.max(0, Math.min(100, parseInt(args.percent, 10) || 50));
  return done(nova.tool.call('set_brightness', { percent: Math.max(1, p) }), 'خليت الإضاءة ' + p + '%');
}
