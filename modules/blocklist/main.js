// The shared block list: every phone with Nova blocks exactly these (the owner's own list).
// To add something for everyone: add a line below and bump the version in manifest.json. No app update needed.

/** Apps: a package name (best, e.g. com.anghami) or the app's name as it shows on the phone/store. */
var APPS = [
  // social
  'com.facebook.katana', 'com.facebook.lite', 'com.instagram.android', 'com.instagram.lite', 'com.instagram.barcelona',
  'com.snapchat.android',
  // reels, short videos, live
  'com.zhiliaoapp.musically', 'com.ss.android.ugc.trill', 'com.zhiliaoapp.musically.go', 'com.ss.android.ugc.tiktok.lite',
  'video.like', 'video.like.lite', 'sg.bigo.live', 'sg.bigo.live.lite',
  // music
  'com.anghami', 'com.spotify.music', 'com.spotify.lite',
  // the rest of Mohamed's own list (copied from his phone, 8 Dec; Amazon Shopping taken out on 11 Dec)
  'com.igg.android.lordsmobile', 'com.twitter.android', 'com.yy.hiyo', 'com.cmcm.live',
  'com.mico', 'com.sgiggle.production', 'com.asiainno.uplive', 'com.deepvision.shortdrama', 'com.storymatrix.drama',
  'com.netshort.abroad',
  'BuzzCast', 'Chamet', 'Chingari', 'DramaShorts', 'DramaWave', 'FlexTV', 'FreeReels', 'GoodShort', 'Josh', 'Kalos TV',
  'Kumu', 'Kwai', 'Lemon8', 'Ligo', 'MeYo', 'MoboReels', 'Moj', 'My Drama', 'Playlet', 'Poppo Live', 'ReelShort',
  'ShortMax', 'ShortTV', 'Snack Video', 'Soulchill', 'StardustTV', 'StreamKar', 'TopShort', 'Triller', 'Tumile',
  'Vigo Video', 'Yalla Live', 'Zili', 'iDrama', 'Parallel Space',
  // Telegram apps other than the official one (they skip Nova's Telegram guard)
  'org.thunderdog.challegram', 'org.telegram.plus', 'nekox.messenger', 'tw.nekomimi.nekogram', 'com.exteragram.messenger',
  'org.forkgram.messenger', 'app.nicegram', 'uz.unnarsx.cherrygram', 'org.telegram.mdgram', 'com.radolyn.ayugram'
];

/** Websites in Edge: a domain (tiktok.com) blocks that site; a word (tiktok) blocks any site with it in its name. */
var SITES = [
  'facebook.com', 'fb.com', 'fb.watch', 'instagram.com', 'threads.net', 'threads.com', 'snapchat.com',
  'tiktok.com', 'likee.video', 'bigo.tv', 'kwai.com', 'reelshort.com',
  'anghami.com', 'spotify.com',
  // Telegram in the browser (t.me/s/… shows channel posts with their media)
  't.me', 'telegram.me', 'telegram.dog', 'web.telegram.org', 'tgstat.com', 'telemetr.io'
];

/** Taken off the list (22 Dec): a phone whose app still has them blocked must not send their sites to Edge again. */
var UNBLOCKED_SITES = ['chess.com', 'lichess.org'];

function apply() {
  var r = nova.block.apps(APPS) || {};
  if (r.error) nova.storage.set('last_error', { error: String(r.error) });
  // Every blocked app's website too (the ones blocked on this phone by hand included).
  var appSites = nova.block.sites() || [];
  var all = SITES.slice();
  (appSites.error ? [] : appSites).forEach(function (s) { if (all.indexOf(s) < 0 && UNBLOCKED_SITES.indexOf(s) < 0) all.push(s); });
  var sent = 0, pending = 0;
  var profiles = (nova.browser.profiles() || []).filter(function (p) { return p.online; });
  profiles.forEach(function (p) {
    var have = nova.browser.run('sites', {}, p.id, 15000) || {};
    if (have.error) { pending++; return; }
    var own = (have.sites || []).map(function (x) { return x.domain || x.word; });
    (have.forced || []).forEach(function (x) { own.push(x.domain || x.word); });
    all.forEach(function (s) {
      if (own.indexOf(s) >= 0) return;
      var x = nova.browser.run('block_site', { site: s }, p.id, 15000);
      if (x && !x.error) sent++; else pending++;
    });
  });
  nova.storage.set('last', { at: nova.now(), apps_added: (r.added || []).length, sites_added: sent, profiles: profiles.length, pending: pending });
  return r;
}

function listTool() {
  apply();
  return 'Tell the user (Arabic, short): قايمة الحظر المشتركة فيها ' + APPS.length + ' برنامج و' + SITES.length +
    ' موقع/كلمة، ومحظورين على كل موبايل عليه نوفا. البرامج: ' + APPS.join('، ') + '. المواقع: ' + SITES.join('، ') + '.';
}

function statusText() {
  var last = {};
  try { last = nova.storage.get('last') || {}; } catch (e) {}
  var lines = ['🚫 ' + APPS.length + ' برنامج و' + SITES.length + ' موقع محظورين على كل الموبايلات'];
  if (last.at) {
    var d = new Date(last.at);
    lines.push('آخر تطبيق: ' + d.getHours() + ':' + (d.getMinutes() < 10 ? '0' : '') + d.getMinutes() +
      (last.profiles ? '' : ' (Edge مش مفتوح، المواقع هتتضاف أول ما يتفتح)'));
  }
  return lines.join('\n');
}
