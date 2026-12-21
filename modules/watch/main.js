// Nova picks what to watch (instead of the user scrolling YouTube's suggestions).

function setting(k, d) { var v = nova.settings ? nova.settings.get(k) : null; return v === null || v === undefined || v === '' ? d : v; }
function safe(f, d) { try { var v = f(); return v === null || v === undefined ? d : v; } catch (e) { return d; } }
function today() { var d = new Date(nova.now()); return d.getFullYear() + '-' + (d.getMonth() + 1) + '-' + d.getDate(); }

/** YouTube search (videos only, by length) through its web API; [] if it fails. */
function search(q, minutes) {
  var params = minutes <= 10 ? 'EgQQARgB' : (minutes <= 20 ? 'EgQQARgD' : 'EgQQARgC'); // short (<4) / 4-20 / >20 min
  if (minutes > 4 && minutes <= 10) params = 'EgIQAQ%3D%3D';
  var body = { context: { client: { clientName: 'WEB', clientVersion: '2.20241201.00.00', hl: 'ar', gl: 'EG' } }, query: q, params: decodeURIComponent(params) };
  var r = safe(function () { return nova.http.post('https://www.youtube.com/youtubei/v1/search?prettyPrint=false', body, { 'Content-Type': 'application/json' }); }, null);
  var j = r && r.status === 200 ? safe(function () { return JSON.parse(r.body); }, null) : null;
  if (!j) { // Fallback: the normal results page, which carries the same data.
    var page = safe(function () { return nova.http.get('https://www.youtube.com/results?search_query=' + encodeURIComponent(q) + '&sp=' + params + '&hl=ar&gl=EG', { 'Accept-Language': 'ar,en' }); }, null);
    var m = page && page.status === 200 ? /var ytInitialData = (\{.*?\});<\/script>/.exec(page.body) : null;
    j = m ? safe(function () { return JSON.parse(m[1]); }, null) : null;
  }
  if (!j) return [];
  var out = [];
  (function walk(o, depth) {
    if (!o || typeof o !== 'object' || depth > 30 || out.length >= 25) return;
    if (o.videoRenderer) { var v = video(o.videoRenderer); if (v) out.push(v); return; }
    for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) walk(o[k], depth + 1);
  })(j, 0);
  return out;
}

function text(t) { return t ? (t.simpleText || (t.runs || []).map(function (x) { return x.text; }).join('')) : ''; }

function seconds(len) {
  var p = String(len || '').replace(/[٠-٩]/g, function (d) { return d.charCodeAt(0) - 1632; }).split(':').map(Number), s = 0;
  for (var i = 0; i < p.length; i++) s = s * 60 + (p[i] || 0);
  return s;
}

function video(v) {
  if (!v.videoId || (v.navigationEndpoint && v.navigationEndpoint.reelWatchEndpoint) ||
      (v.thumbnailOverlays || []).some(function (o) { return o.thumbnailOverlayTimeStatusRenderer && o.thumbnailOverlayTimeStatusRenderer.style === 'SHORTS'; })) return null;
  var len = text(v.lengthText);
  var owner = (v.ownerText && v.ownerText.runs && v.ownerText.runs[0]) || {};
  var nav = owner.navigationEndpoint && owner.navigationEndpoint.browseEndpoint || {};
  return {
    id: v.videoId, title: text(v.title), channel: owner.text || '', channelId: nav.browseId || '',
    handle: String(nav.canonicalBaseUrl || '').replace(/^\/@/, ''), length: len, secs: seconds(len),
    views: text(v.viewCountText), age: text(v.publishedTimeText), url: 'https://www.youtube.com/watch?v=' + v.videoId
  };
}

function blockedChannels() {
  var r = safe(function () { return nova.browser.run('channels', {}, '', 4000); }, null);
  var list = (r && r.channels) || safe(function () { return nova.storage.get('blocked_cache'); }, []) || [];
  if (r && r.channels) nova.storage.set('blocked_cache', r.channels);
  return list;
}

function norm(s) { return String(s || '').toLowerCase().replace(/^@/, '').trim(); }

function listOf(v) { if (typeof v === 'string') { try { v = JSON.parse(v); } catch (e) { v = v ? v.split(/[,،\n]/) : []; } } return (v || []).map(function (x) { return String(x).trim(); }).filter(Boolean); }
function likes() { return listOf(safe(function () { return nova.storage.get('likes'); }, [])); }
function dislikes() { return listOf(safe(function () { return nova.storage.get('dislikes'); }, [])); }
function isNight() { var h = new Date(nova.now()).getHours(); return setting('night', true) !== false && (h >= 19 || h < 4); }
function disliked(text) {
  var t = norm(text);
  return dislikes().some(function (d) { var w = norm(d).replace(/^(ال)/, ''); return w.length > 1 && t.indexOf(w) >= 0; });
}
var OLD_DEFAULT = ['برمجة وتطوير تطبيقات', 'هندسة مدنية وخرسانة', 'تلاوة قرآن', 'علوم ومعرفة عامة'];
/** The interests from the settings — no ready-made ones (the user teaches Nova from scratch). */
function interestsSetting() {
  var v = listOf(setting('interests', []));
  return JSON.stringify(v) === JSON.stringify(OLD_DEFAULT) ? [] : v;
}

var TARGET = 24, LOW = 18, STALE = 8 * 3600000;
var EMPTY = 'لسه بجهّزلك اختيارات، اسألني تاني كمان شوية.';
function stored(k, fallback) { return safe(function () { return nova.storage.get(k); }, fallback); }
function requestRefresh() { if (nova.refresh) safe(function () { return nova.refresh(); }, false); }
function lengthSetting() { return parseInt(setting('minutes', '20'), 10) || 20; }
function bucket(minutes) { return minutes <= 10 ? 10 : minutes <= 20 ? 20 : 45; }
function poolKey(minutes, night) { return 'pool_' + minutes + (night ? '_night' : '_day'); }
function tasteKey() {
  return JSON.stringify([interestsSetting(), likes(), dislikes(), setting('avoid', ''), stored('taste', {}).topics,
    stored('feedback', []).slice(-1), stored('excluded', []).slice(-1)]);
}

// Read the legacy stash in place until the first successful refill. Never reset a user's taste or history.
function pool(minutes, night) {
  var st = stored(poolKey(minutes, night), null);
  if (st && Array.isArray(st.picks)) return st;
  var old = stored('stash', {});
  return old.minutes === minutes && Array.isArray(old.picks) ? old : { picks: [] };
}

var artificial = /\bai[\s-]*(generated|made|animation|animated|voiceover|story|stories|movie|film|cartoon)\b|#ai(art|video|generated|animation|story)\b|made with (ai|sora|veo)|(?:بصوت|صوت|قصة|قصص|فيلم|رسوم|انيميشن|مصنوع|منشأ|مولد)[^.]{0,12}(?:بال)?ذكاء (?:الا?صطناعي|الصناعي)/i;
// One snapshot per pass, including for subfeed, old and AI-ranked picks. No bridge calls inside the filter.
function allowed(minutes, night) {
  var seen = Object.create(null), blocked = stored('blocked_cache', []), channels = [], rejected = [];
  stored('seen', []).forEach(function (id) { seen[id] = true; });
  var watched = stored('watched_ids', null);
  if (!watched) watched = stored('history', []).map(function (p) { return p.id; });
  watched.forEach(function (id) { seen[id] = true; });
  stored('excluded', []).forEach(function (e) {
    if (e.id) seen[e.id] = true;
    else if (e.title) rejected.push(norm(e.title));
    if (e.block_channel && e.channel) channels.push(norm(e.channel));
  });
  stored('feedback', []).forEach(function (f) { if (!f.liked && f.video) rejected.push(norm(f.video)); });
  var avoid = dislikes().concat(listOf(setting('avoid', ''))).map(function (x) { return norm(x).replace(/^ال/, ''); });
  return function (v) {
    if (!v || !v.id || !v.title || !v.channel || seen[v.id] || !v.length) return false;
    var secs = seconds(v.length), label = norm(v.title + ' ' + v.channel);
    if (secs < 120 || secs > minutes * 60 || v.isShort || /\/shorts\//.test(v.url) ||
        /#shorts?\b|#شورت|(?:^|\s)shorts\b/i.test(v.title) || artificial.test(label)) return false;
    if (night && /درس|دروس|كورس|محاضر[ةه]|تعليم|شرح منهج|مراجعة|tutorial|course|lesson|lecture|study with/i.test(label)) return false;
    if (rejected.indexOf(norm(v.title)) >= 0 || rejected.indexOf(norm(v.id)) >= 0 || rejected.indexOf(norm(v.url)) >= 0) return false;
    if (channels.indexOf(norm(v.channel)) >= 0 || avoid.some(function (w) { return w.length > 1 && label.indexOf(w) >= 0; })) return false;
    if (blocked.some(function (b) { return (b.handle && norm(b.handle) === norm(v.handle)) ||
        (b.id && b.id === v.channelId) || (b.name && norm(b.name) === norm(v.channel)); })) return false;
    v.url = 'https://www.youtube.com/watch?v=' + v.id;
    if (!v.why) v.why = v.topic ? 'من اختيارات ' + v.topic : 'من الفيديوهات المقترحة ليك';
    seen[v.id] = true;
    return true;
  };
}

function rank(cands, night) {
  var ex = stored('excluded', []);
  var fb = safe(function () { return nova.storage.get('feedback'); }, []) || [];
  var avoid = setting('avoid', '');
  var list = cands.slice(0, 30).map(function (v, i) { return (i + 1) + ') ' + v.title + ' — ' + v.channel + ' (' + v.length + ', ' + v.views + ', ' + v.age + ') [' + v.topic + ']'; }).join('\n');
  var answer = String(nova.ai.ask(
    (night ? 'It is NIGHT: they want to relax with something worthwhile — podcasts, storytelling, documentaries, history and civilizations, ' +
      'Dahih-style popular science. NO lessons, tutorials, courses, lectures or study material now.\n' : '') +
    (dislikes().length ? 'They are NOT interested in: ' + dislikes().join(', ') + ' — skip anything about these.\n' : '') +
    (likes().length ? 'They said they like: ' + likes().join(', ') + '.\n' : '') +
    'Rank up to 24 worthwhile videos for the user from this list: genuine value, good quality channels, ' +
    'nothing clickbait, gossip, pranks or brain-rot, and NOTHING made by AI (AI-generated pictures/animation, AI voice narration, faceless AI channels)' + (avoid ? ', and nothing like: ' + avoid : '') + '. Mix topics if you can.\n' +
    (function () {
      var cs = channelStats(30);
      if (!cs.length) return '';
      return 'What they actually watch (last 30 days, by channel): ' + cs.slice(0, 10).map(function (c) {
        return c.channel + ' (' + c.n + ' videos, finished ' + c.done + ', left early ' + c.left + ')'; }).join('; ') +
        '. Prefer channels and kinds they FINISH; avoid ones they leave early.\n';
    })() +
    (function () {
      var subs = safe(function () { return nova.storage.get('subs'); }, []) || [];
      return subs.length ? 'Channels they SUBSCRIBE to: ' + subs.slice(0, 40).map(function (c) { return c.name; }).join(', ') +
        '. New videos from these (marked "from a channel they subscribe to") are welcome when they are worthwhile.\n' : '';
    })() +
    (ex.length ? 'Videos they REJECTED, with their reasons (avoid anything similar):\n' + ex.slice(-20).map(function (e) { return '- ' + e.title + ' — ' + e.channel + (e.reason ? ' (' + e.reason + ')' : ''); }).join('\n') + '\n' : '') +
    (fb.length ? 'What they liked / disliked before:\n' + fb.slice(-15).map(function (f) { return (f.liked ? '+ ' : '- ') + f.video + (f.why ? ' (' + f.why + ')' : ''); }).join('\n') + '\n' : '') +
    '\nVIDEOS:\n' + list + '\n\nAnswer up to 24 lines, best first: number | one short reason in Egyptian Arabic why it is worth their time.',
    { fast: true, timeoutMs: 12000 }
  ) || '');
  var picks = [];
  answer.split('\n').forEach(function (line) {
    var m = /^\s*\D?(\d+)\D*?\|\s*(.+)$/.exec(line);
    if (m && !/^(null|undefined)$/i.test(m[2].trim()) && cands[+m[1] - 1] && picks.length < TARGET && !picks.some(function (p) { return p.id === cands[+m[1] - 1].id; })) {
      var v = cands[+m[1] - 1]; v.why = m[2].trim(); picks.push(v);
    }
  });
  return picks;
}

// Commit each successful batch before the next slow call. Recheck seen/exclusions after blocking I/O.
function savePool(job, items, ranked) {
  var list = items.filter(allowed(job.minutes, job.night)).slice(0, TARGET);
  if (!list.length) return;
  job.picks = list;
  job.rank = !ranked;
  nova.storage.set(job.key, { at: nova.now(), key: job.taste, picks: list, ranked: ranked });
}

function refill(scheduled) {
  var started = nova.now(), current = bucket(lengthSetting()), night = isNight(), key = tasteKey();
  var request = stored('wanted', {}), jobs = [], feed = stored('subfeed', []);
  var topics = interestsSetting().concat(likes(), stored('taste', {}).topics || []).filter(function (x) { return !disliked(x); });
  var lengths = [current].concat([10, 20, 45].filter(function (m) { return m !== current; }));
  if (request.minutes) lengths.sort(function (a,b) { return (b === request.minutes ? 1 : 0) - (a === request.minutes ? 1 : 0); });
  [night, !night].forEach(function (mood) {
    lengths.forEach(function (minutes) {
      var st = pool(minutes, mood), old = st.picks.filter(allowed(minutes, mood));
      var topic = mood === night && minutes === request.minutes ? request.topic : '';
      var fresh = st.key === key && nova.now() - st.at < STALE;
      var need = !fresh || old.length < LOW || !!topic || (scheduled !== true && old.length < TARGET);
      if (!need && st.ranked) return;
      var job = { minutes: minutes, night: mood, key: poolKey(minutes, mood), taste: key, topic: topic,
        picks: old, need: need, rank: fresh && !st.ranked };
      jobs.push(job);
      if (feed.length && need) {
        var subs = feed.filter(allowed(minutes, mood));
        subs.forEach(function (v) { v.topic = 'from a channel they subscribe to'; v.why = 'جديد من قناة بتتابعها'; });
        if (subs.length) savePool(job, subs.concat(old), false);
      }
    });
  });
  // Save unranked videos for the active bucket before starting any AI calls.
  var offset = Math.floor(Math.random() * Math.max(1, topics.length));
  for (var round = 0; round < 2; round++) {
    jobs.forEach(function (job, i) {
      if (!job.need || (round && job.picks.length >= TARGET) || nova.now() - started > 90000) return;
      var q = job.topic || topics[(offset + i + round) % topics.length] ||
        (round ? 'بودكاست قصص' : 'وثائقي تاريخ وعلوم');
      if (job.night && !job.topic) q += ' بودكاست قصص';
      var found = search(q, job.minutes).filter(allowed(job.minutes, job.night));
      if (!found.length) return;
      found.forEach(function (v) { v.topic = q; v.why = 'من اختيارات ' + q; });
      savePool(job, job.picks.filter(function (v) { return v.topic === 'from a channel they subscribe to'; }).slice(0, 6)
        .concat(found, job.picks), false);
      if (job.topic && stored('wanted', {}).topic === job.topic) nova.storage.set('wanted', null);
    });
    if (!round && scheduled === true) safe(notifyDaily, null);
  }
  // A failed refresh leaves the old timestamp and picks intact. Retry ranking on a later tick.
  for (var i = 0; i < jobs.length && nova.now() - started < 125000; i++) {
    var job = jobs[i];
    if (!job.rank || !job.picks.length) continue;
    var ordered = safe(function () { return rank(job.picks, job.night); }, []);
    if (ordered.length) savePool(job, ordered.concat(job.picks), true);
    else break;
  }
}

function take(list) {
  nova.storage.set('seen', stored('seen', []).concat(list.map(function (p) { return p.id; })));
  nova.storage.set('last', { at: nova.now(), picks: list });
}

function cards(list) {
  return list.map(function (p, i) {
    return 'VIDEO:' + JSON.stringify({ n: i + 1, title: p.title, channel: p.channel, module: 'watch', length: p.length, why: p.why || '', url: p.url, id: p.id });
  }).join('\n');
}

function suggest(a) {
  try {
    var limit = Math.max(5, Math.min(90, parseInt(a.minutes, 10) || lengthSetting()));
    var minutes = bucket(limit), night = isNight(), st = pool(minutes, night);
    var topic = norm(a.topic), list = [], rest = [];
    st.picks.filter(allowed(limit, night)).forEach(function (v) {
      if (list.length < 3 && (!topic || norm(v.title + ' ' + v.channel + ' ' + (v.topic || '')).indexOf(topic) >= 0)) list.push(v);
      else rest.push(v);
    });
    if (topic && list.length < 3) nova.storage.set('wanted', { minutes: minutes, topic: topic.slice(0, 100) });
    if (!list.length) return EMPTY;
    take(list);
    // 'seen' also removes these IDs across moods and any refill that raced this read.
    if (pool(minutes, night).at === st.at) {
      st.picks = rest;
      nova.storage.set(poolKey(minutes, night), st);
    }
    return 'اختارتلك دول 🎬 دوس ▶ على اللي يعجبك:\n' + cards(list);
  } catch (e) { return EMPTY; }
  finally { requestRefresh(); }
}

function openPick(a) {
  var last = safe(function () { return nova.storage.get('last'); }, null);
  var n = parseInt(String(a.n || '1').replace(/[^\d]/g, ''), 10) || 1;
  var p = last && last.picks && last.picks[n - 1];
  if (!p) return 'Error: no suggestion number ' + n + '. Call watch_suggestions first.';
  var r = safe(function () { return nova.browser.run('open', { url: p.url }); }, null);
  return (r && r.opened ? 'فتحتلك في Edge ▶ ' : 'ده هو 👇 ') + p.title + '\n' + cards([p]).replace('"n":1', '"n":' + n);
}

function feedback(a) {
  var list = safe(function () { return nova.storage.get('feedback'); }, []) || [];
  list.push({ video: String(a.video || '').slice(0, 120), liked: /^(y|yes|true|1|اه|أيوه|ايوه|حلو)/i.test(String(a.liked || '')), why: String(a.why || '').slice(0, 120) });
  nova.storage.set('feedback', list.slice(-60));
  requestRefresh();
  return 'Saved.';
}

function vid(x) { var m = /(?:v=|youtu\.be\/)([\w-]{6,})/.exec(String(x || '')); return m ? m[1] : String(x || ''); }

/** The user said no to a pick: it never comes back, and the reason teaches the next picks. Kept for later review. */
function exclude(a) {
  var id = vid(a.id || a.url || '');
  var last = safe(function () { return nova.storage.get('last'); }, null);
  var st = safe(function () { return nova.storage.get('stash'); }, null);
  var known = [].concat(last && last.picks || [], st && st.picks || []).filter(function (p) { return (id && p.id === id) || p.title === a.title; })[0] || {};
  var block = /^(y|yes|true|1|اه|ايوه|أيوه)/i.test(String(a.block_channel || ''));
  var list = safe(function () { return nova.storage.get('excluded'); }, []) || [];
  list.push({ at: nova.now(), id: id || known.id || '', title: String(a.title || known.title || '').slice(0, 200), channel: String(a.channel || known.channel || '').slice(0, 100),
    topic: known.topic || '', length: known.length || '', url: known.url || '', reason: String(a.reason || '').slice(0, 300), block_channel: block });
  nova.storage.set('excluded', list.slice(-500));
  if (st && st.picks) { st.picks = st.picks.filter(function (p) { return p.id !== id && !(block && norm(p.channel) === norm(a.channel || known.channel)); }); nova.storage.set('stash', st); }
  requestRefresh();
  return 'تمام، مش هقترحه تاني' + (block ? ' ولا أي حاجة من القناة دي' : '') + '.';
}

function excludedList() {
  var list = safe(function () { return nova.storage.get('excluded'); }, []) || [];
  if (!list.length) return 'Nothing excluded yet.';
  return JSON.stringify(list.slice(-60).map(function (e) {
    return { when: new Date(e.at).toISOString().slice(0, 10), title: e.title, channel: e.channel, topic: e.topic, reason: e.reason, whole_channel: e.block_channel };
  }));
}

/** Pulls what the user watched from the Edge extension (every 15 minutes). */
function sync() {
  if (setting('learn', true) === false) return;
  var since = safe(function () { return nova.storage.get('synced'); }, 0) || 0;
  var r = safe(function () { return nova.browser.run('watched', { since: since }, '', 4000); }, null);
  if (!r || !r.videos) return;
  var hist = safe(function () { return nova.storage.get('history'); }, []) || [];
  r.videos.forEach(function (v) {
    var i = -1;
    for (var k = hist.length - 1; k >= 0 && k >= hist.length - 200; k--) if (hist[k].id === v.id && Math.abs(hist[k].at - v.at) < 6 * 3600000) { i = k; break; }
    var rec = { id: v.id, title: v.title, channel: v.channel, handle: v.handle, duration: v.duration, watched: v.watched, at: v.at };
    if (i >= 0) hist[i] = rec; else hist.push(rec);
  });
  nova.storage.set('history', hist.slice(-1500));
  nova.storage.set('watched_ids', hist.slice(-1500).map(function (p) { return p.id; }));
  nova.storage.set('synced', r.now || nova.now());
}

/** Subscribed channels (daily) and their new videos (every 2 hours), read by the Edge extension from signed-in YouTube. */
function syncSubs(force) {
  if (setting('learn', true) === false) return null;
  var now = nova.now(), err = null;
  var at = safe(function () { return nova.storage.get('subs_at'); }, 0) || 0;
  if (force || now - at > 20 * 3600000) {
    var r = safe(function () { return nova.browser.run('subscriptions', {}, '', 4000); }, null);
    if (r && r.channels) { nova.storage.set('subs', r.channels); nova.storage.set('subs_at', now); }
    else err = (r && r.error) || 'Edge not connected';
  }
  var fat = safe(function () { return nova.storage.get('subfeed_at'); }, 0) || 0;
  if (force || now - fat > 2 * 3600000) {
    var f = safe(function () { return nova.browser.run('sub_feed', {}, '', 4000); }, null);
    if (f && f.videos) { nova.storage.set('subfeed', f.videos.map(function (v) { v.secs = seconds(v.length); v.url = 'https://www.youtube.com/watch?v=' + v.id; return v; })); nova.storage.set('subfeed_at', now); }
    else if (!err) err = (f && f.error) || 'Edge not connected';
  }
  return err;
}

function ratio(v) { return v.duration ? Math.min(1, v.watched / v.duration) : 0; }

/** Channels they finish vs. leave, over the last weeks. */
function channelStats(days) {
  var from = nova.now() - (days || 30) * 86400000, by = {};
  (safe(function () { return nova.storage.get('history'); }, []) || []).forEach(function (v) {
    if (v.at < from || !v.channel) return;
    var c = by[v.channel] || (by[v.channel] = { channel: v.channel, n: 0, mins: 0, done: 0, left: 0 });
    c.n++; c.mins += v.watched / 60;
    if (ratio(v) >= 0.7) c.done++; else if (v.watched < 90) c.left++;
  });
  return Object.keys(by).map(function (k) { return by[k]; }).sort(function (a, b) { return b.mins - a.mins; });
}

/** What the user told Nova about their watching taste in the chat (saved as memories: channels, programs, kinds). */
function memoryTaste() {
  var out = [];
  ['قنوات يوتيوب بحب أتفرج عليها', 'برامج وبودكاست بحبها', 'بيحب يتفرج على', 'مش مهتم بـ'].forEach(function (q) {
    (safe(function () { return nova.memory.search(q, 10); }, []) || []).forEach(function (t) {
      if (/(قناة|برنامج|بودكاست|يتفرج|اتفرج|يوتيوب|youtube|channel|podcast|مهتم|بيحب|ذوق)/i.test(t) && out.indexOf(t) < 0) out.push(String(t).slice(0, 200));
    });
  });
  return out.slice(0, 25);
}

/** Once a day: what their watching says about their taste (topics to search, in Arabic or English). */
function learnTaste() {
  if (setting('learn', true) === false || nova.storage.get('taste_day') === today()) return;
  var hist = (safe(function () { return nova.storage.get('history'); }, []) || []).filter(function (v) { return v.at > nova.now() - 21 * 86400000 && v.watched >= 120; });
  var subsN = (safe(function () { return nova.storage.get('subs'); }, []) || []).length;
  var told = memoryTaste();
  if (hist.length < 5 && subsN < 5 && !told.length) return;
  var lines = hist.slice(-80).map(function (v) { return '- ' + v.title + ' — ' + v.channel + ' (' + Math.round(v.watched / 60) + ' of ' + Math.round(v.duration / 60) + ' min)'; }).join('\n');
  var ans = String(nova.ai.ask('From what this person actually watched on YouTube (mostly finished ones matter most), list 6 short YouTube search topics ' +
    'that would bring them more GOOD, worthwhile videos of the kinds they enjoy (skip gossip, pranks, brain-rot even if they watched some). One topic per line, no numbering.\n' + lines +
    (function () { var subs = safe(function () { return nova.storage.get('subs'); }, []) || []; return subs.length ? '\nChannels they subscribe to: ' + subs.slice(0, 40).map(function (c) { return c.name; }).join(', ') : ''; })() +
    (told.length ? '\nWhat THEY TOLD Nova about their taste (most important; include the channels/programs they named as topics): \n- ' + told.join('\n- ') : ''),
    { fast: true, timeoutMs: 12000 }) || '');
  var topics = ans.split('\n').map(function (l) { return l.replace(/^[\s\-•*\d.)]+/, '').trim(); }).filter(function (l) { return l && l.length < 60; }).slice(0, 6);
  if (topics.length) {
    nova.storage.set('taste', { at: nova.now(), topics: topics });
    nova.storage.set('taste_day', today());
  }
}

function history(a) {
  sync();
  var days = parseInt(a.days, 10) || 7, from = nova.now() - days * 86400000;
  var hist = (safe(function () { return nova.storage.get('history'); }, []) || []).filter(function (v) { return v.at >= from; });
  if (!hist.length) return 'No YouTube watching recorded in the last ' + days + ' days (needs the Edge extension 2.3+ connected).';
  var mins = hist.reduce(function (s, v) { return s + v.watched; }, 0) / 60;
  var taste = safe(function () { return nova.storage.get('taste'); }, null);
  return JSON.stringify({
    days: days, videos: hist.length, minutes: Math.round(mins),
    finished: hist.filter(function (v) { return ratio(v) >= 0.7; }).length,
    left_early: hist.filter(function (v) { return v.watched < 90; }).length,
    top_channels: channelStats(days).slice(0, 8).map(function (c) { return c.channel + ': ' + c.n + ' videos, ' + Math.round(c.mins) + ' min'; }),
    recent: hist.slice(-15).reverse().map(function (v) { return v.title + ' — ' + v.channel + ' (' + Math.round(v.watched / 60) + '/' + Math.round(v.duration / 60) + ' min)'; }),
    learned_topics: taste ? taste.topics : []
  });
}

function subscriptions() {
  var err = syncSubs(true);
  var subs = safe(function () { return nova.storage.get('subs'); }, []) || [];
  if (!subs.length) return 'Error: ' + (err || 'no subscriptions found') + '. The user must be signed in to YouTube in Edge Canary, with the Nova extension 2.4+ connected.';
  var stats = {};
  channelStats(60).forEach(function (c) { stats[norm(c.channel)] = c; });
  var watched = [], idle = [];
  subs.forEach(function (c) { var st = stats[norm(c.name)]; if (st) watched.push(c.name + ' (' + st.n + ' videos, ' + Math.round(st.mins) + ' min in 60 days)'); else idle.push(c.name); });
  var histDays = (function () { var h = safe(function () { return nova.storage.get('history'); }, []) || []; return h.length ? Math.round((nova.now() - h[0].at) / 86400000) : 0; })();
  var feed = (safe(function () { return nova.storage.get('subfeed'); }, []) || []).slice(0, 10);
  return JSON.stringify({
    subscribed: subs.length, watched_recently: watched,
    not_watched: idle.slice(0, 60), note: histDays < 14 ? 'Watching has only been recorded for ' + histDays + ' days; "not_watched" is not reliable yet.' : 'Channels in not_watched: none of their videos watched in Edge recently; candidates to unsubscribe.',
    new_videos: feed.map(function (v) { return v.title + ' — ' + v.channel + ' (' + v.length + ', ' + v.age + ')'; })
  });
}

/** "مش مهتم بالبرمجة" / "بحب البودكاست": changes the next picks right away. */
function taste(a) {
  if (/^(y|yes|true|1|اه|ايوه)/i.test(String(a.reset || ''))) { nova.storage.set('likes', []); nova.storage.set('dislikes', []); requestRefresh(); return 'نسيت كل اللي قلته عن ذوقك.'; }
  var add = function (k, v, other) {
    var cur = listOf(nova.storage.get(k)), opp = listOf(nova.storage.get(other));
    listOf(v).forEach(function (x) { if (cur.indexOf(x) < 0) cur.push(x); opp = opp.filter(function (o) { return norm(o) !== norm(x); }); });
    nova.storage.set(k, cur.slice(-40)); nova.storage.set(other, opp);
  };
  if (a.likes) add('likes', a.likes, 'dislikes');
  if (a.dislikes) add('dislikes', a.dislikes, 'likes');
  // Taste learned from watching shouldn't bring back what they just refused.
  var t = safe(function () { return nova.storage.get('taste'); }, null);
  if (t && t.topics) { t.topics = t.topics.filter(function (x) { return !disliked(x); }); nova.storage.set('taste', t); }
  requestRefresh();
  return 'تمام. ' + (likes().length ? 'بتحب: ' + likes().join('، ') + '. ' : '') + (dislikes().length ? 'مش عايز: ' + dislikes().join('، ') + '.' : '');
}

function parseTime(t) { var m = /^(\d{1,2})[:.](\d{2})/.exec(String(t || '')); return m ? +m[1] * 60 + +m[2] : null; }

function every15() {
  safe(blockedChannels, []);
  safe(function () { sync(); }, null);
  safe(function () { syncSubs(false); }, null);
  refill(true);
  safe(learnTaste, null);
}

function notifyDaily() {
  if (setting('daily', true) === false) return;
  var at = parseTime(setting('daily_time', '20:00')); if (at === null) at = 20 * 60;
  var d = new Date(nova.now()), now = d.getHours() * 60 + d.getMinutes();
  if (now < at || now > at + 120 || nova.storage.get('daily_day') === today()) return;
  var minutes = bucket(lengthSetting()), night = isNight();
  var st = pool(minutes, night);
  st.picks = st.picks.filter(allowed(minutes, night));
  if (!st || !st.picks || st.picks.length < 3) return;
  nova.storage.set('daily_day', today());
  nova.notify('اختيارات نوفا النهارده 🎬', st.picks.slice(0, 3).map(function (p, i) { return (i + 1) + '. ' + p.title + ' (' + p.length + ')' + (p.why ? ' — ' + p.why : ''); }).join('\n') +
    '\nقول لنوفا: اتفرج على إيه');
}

function statusText() {
  var last = safe(function () { return nova.storage.get('last'); }, null);
  var lines = ['🎬 نوفا بيختارلك تتفرج على إيه'];
  var exN = (safe(function () { return nova.storage.get('excluded'); }, []) || []).length;
  if (exN) lines.push('استبعدت ' + exN + ' فيديو (نوفا بيتعلم من أسبابك)');
  var wk = (safe(function () { return nova.storage.get('history'); }, []) || []).filter(function (v) { return v.at > nova.now() - 7 * 86400000; });
  if (wk.length) lines.push('اتفرجت الأسبوع ده على ' + wk.length + ' فيديو (' + Math.round(wk.reduce(function (s, v) { return s + v.watched; }, 0) / 60) + ' دقيقة)');
  var subsN = (safe(function () { return nova.storage.get('subs'); }, []) || []).length;
  if (subsN) lines.push('مشترك في ' + subsN + ' قناة');
  var tst = safe(function () { return nova.storage.get('taste'); }, null);
  if (tst && tst.topics && tst.topics.length) lines.push('اتعلم إنك بتحب: ' + tst.topics.slice(0, 4).join('، '));
  if (likes().length) lines.push('قلت إنك بتحب: ' + likes().join('، '));
  if (dislikes().length) lines.push('مش عايز: ' + dislikes().join('، '));
  if (last && last.picks && last.picks.length) {
    lines.push('آخر اختيارات:');
    last.picks.forEach(function (p, i) { lines.push((i + 1) + '. ' + p.title + ' (' + p.length + ')'); });
  } else lines.push('قول لنوفا «اقترح عليا حاجة أتفرج عليها».');
  return lines.join('\n');
}
