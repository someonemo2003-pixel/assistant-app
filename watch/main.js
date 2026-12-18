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
  var p = String(len || '').split(':').map(Number), s = 0;
  for (var i = 0; i < p.length; i++) s = s * 60 + (p[i] || 0);
  return s;
}

function video(v) {
  if (!v.videoId) return null;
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
  var r = safe(function () { return nova.browser.run('channels', {}); }, null);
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
/** What the current picks depend on: when it changes, the ready picks are thrown away. */
var OLD_DEFAULT = ['برمجة وتطوير تطبيقات', 'هندسة مدنية وخرسانة', 'تلاوة قرآن', 'علوم ومعرفة عامة'];
/** The interests from the settings — no ready-made ones (the user teaches Nova from scratch). */
function interestsSetting() {
  var v = listOf(setting('interests', []));
  return JSON.stringify(v) === JSON.stringify(OLD_DEFAULT) ? [] : v;
}

/** Once: forget everything learned so far (the user wants to teach it from the start). */
function freshStart() {
  if (nova.storage.get('fresh_v') === 2) return;
  ['likes', 'dislikes', 'taste', 'feedback', 'excluded', 'stash', 'seen', 'last', 'taste_day'].forEach(function (k) { nova.storage.set(k, null); });
  nova.storage.set('fresh_v', 2);
}
function tasteKey() { return JSON.stringify([interestsSetting(), likes(), dislikes(), isNight() ? 'n' : 'd']); }

function pick(minutes, topic) {
  freshStart();
  var interests = topic ? [String(topic)] : interestsSetting().concat(likes());
  interests = interests.filter(function (x, i, a) { return a.indexOf(x) === i && (topic || !disliked(x)); });
  if (!interests.length && !topic) {
    // Nothing in the settings: learn now from what they told Nova and what they watch.
    if (!safe(function () { return nova.storage.get('taste'); }, null)) { nova.storage.set('taste_day', null); safe(function () { learnTaste(); return 1; }, 0); }
  }
  if (!interests.length) {
    // Nothing said yet: what they watch (learned) is enough to start.
    var tl = safe(function () { return nova.storage.get('taste'); }, null);
    interests = (tl && tl.topics || []).filter(function (x) { return !disliked(x); });
  }
  if (!interests.length) return { ask: 'لسه معرفش ذوقك 🙂 قولي بتحب تتفرج على إيه؟ (بودكاست؟ تاريخ؟ علوم؟ كوميديا؟ …) وأنا هحفظه وأختارلك على أساسه.' };
  // A few topics each time, so it's not always the same: one of theirs, one learned from what they watch.
  var taste = topic ? null : safe(function () { return nova.storage.get('taste'); }, null);
  var learned = taste && taste.topics ? taste.topics.filter(function (x) { return !disliked(x); }).sort(function () { return Math.random() - 0.5; }) : [];
  var shuffled = interests.slice().sort(function () { return Math.random() - 0.5; }).slice(0, topic ? 1 : (learned.length ? 1 : 2));
  if (learned.length) shuffled.push(learned[0]);
  if (learned.length > 1 && !interestsSetting().length && !likes().length) shuffled.push(learned[1]);
  var seen = safe(function () { return nova.storage.get('seen'); }, []) || [];
  var watchedHist = safe(function () { return nova.storage.get('history'); }, []) || [];
  seen = seen.concat(watchedHist.map(function (v) { return v.id; }));
  var blocked = blockedChannels();
  var ex = safe(function () { return nova.storage.get('excluded'); }, []) || [];
  var exIds = ex.map(function (e) { return e.id; });
  var exChannels = ex.filter(function (e) { return e.block_channel; }).map(function (e) { return norm(e.channel); });
  var cands = [];
  shuffled.forEach(function (q) {
    search(q, minutes).forEach(function (v) {
      if (v.secs < 120 || v.secs > minutes * 60 * 1.5) return; // no Shorts, nothing far too long
      if (seen.indexOf(v.id) >= 0 || exIds.indexOf(v.id) >= 0 || exChannels.indexOf(norm(v.channel)) >= 0) return;
      if (disliked(v.title + ' ' + v.channel)) return;
      if (/\bai[\s-]*(generated|made|animation|animated|voiceover|story|stories|movie|film|cartoon)\b|#ai(art|video|generated|animation|story)\b|made with (ai|sora|veo)|(?:بصوت|صوت|قصة|قصص|فيلم|رسوم|انيميشن|مصنوع|منشأ|مولد)[^.]{0,12}(?:بال)?ذكاء (?:الا?صطناعي|الصناعي)/i.test(v.title)) return;
      if (blocked.some(function (b) { return (b.handle && norm(b.handle) === norm(v.handle)) || (b.id && b.id === v.channelId) || (b.name && norm(b.name) === norm(v.channel)); })) return;
      if (!cands.some(function (c) { return c.id === v.id; })) { v.topic = q; cands.push(v); }
    });
  });
  if (!topic) (safe(function () { return nova.storage.get('subfeed'); }, []) || []).slice(0, 25).forEach(function (v) {
    if (!v.secs || v.secs < 120 || v.secs > minutes * 60 * 1.5) return;
    if (seen.indexOf(v.id) >= 0 || exIds.indexOf(v.id) >= 0 || exChannels.indexOf(norm(v.channel)) >= 0) return;
    if (blocked.some(function (b) { return (b.id && b.id === v.channelId) || (b.name && norm(b.name) === norm(v.channel)); })) return;
    if (!cands.some(function (c) { return c.id === v.id; })) cands.push({ id: v.id, title: v.title, channel: v.channel, channelId: v.channelId, handle: '',
      length: v.length, secs: v.secs, views: v.views || '', age: v.age || '', url: v.url, topic: 'from a channel they subscribe to' });
  });
  if (!cands.length) return { error: 'YouTube search returned nothing usable right now. Try again later or another topic.' };
  var fb = safe(function () { return nova.storage.get('feedback'); }, []) || [];
  var avoid = setting('avoid', '');
  var list = cands.slice(0, 30).map(function (v, i) { return (i + 1) + ') ' + v.title + ' — ' + v.channel + ' (' + v.length + ', ' + v.views + ', ' + v.age + ') [' + v.topic + ']'; }).join('\n');
  var answer = String(nova.ai.ask(
    (isNight() ? 'It is NIGHT: they want to relax with something worthwhile — podcasts, storytelling, documentaries, history and civilizations, ' +
      'Dahih-style popular science. NO lessons, tutorials, courses, lectures or study material now.\n' : '') +
    (dislikes().length ? 'They are NOT interested in: ' + dislikes().join(', ') + ' — skip anything about these.\n' : '') +
    (likes().length ? 'They said they like: ' + likes().join(', ') + '.\n' : '') +
    'Pick the 6 most worthwhile videos for the user from this list: genuine value, good quality channels, ' +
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
    '\nVIDEOS:\n' + list + '\n\nAnswer up to 6 lines, best first: number | one short reason in Egyptian Arabic why it is worth their time.',
    { fast: true }
  ) || '');
  var picks = [];
  answer.split('\n').forEach(function (line) {
    var m = /^\s*\D?(\d+)\D*?\|\s*(.+)$/.exec(line);
    if (m && cands[+m[1] - 1] && picks.length < 6 && !picks.some(function (p) { return p.id === cands[+m[1] - 1].id; })) {
      var v = cands[+m[1] - 1]; v.why = m[2].trim(); picks.push(v);
    }
  });
  if (!picks.length) picks = cands.slice(0, 6);
  return { picks: picks };
}

var STASH_HOURS = 8;

/** Picks are made ahead of time (every15), so asking is instant. */
function refill(minutes, force) {
  var st = safe(function () { return nova.storage.get('stash'); }, null);
  if (!force && st && st.picks && st.picks.length >= 3 && st.minutes === minutes && st.key === tasteKey() && nova.now() - st.at < STASH_HOURS * 3600000) return st;
  var r = pick(minutes);
  if (r.error || r.ask) return st && st.picks && st.picks.length && !r.ask ? st : r;
  st = { at: nova.now(), minutes: minutes, picks: r.picks, key: tasteKey() };
  nova.storage.set('stash', st);
  return st;
}

function take(list) {
  var seen = safe(function () { return nova.storage.get('seen'); }, []) || [];
  var watchedHist = safe(function () { return nova.storage.get('history'); }, []) || [];
  seen = seen.concat(watchedHist.map(function (v) { return v.id; }));
  nova.storage.set('seen', seen.concat(list.map(function (p) { return p.id; })).slice(-300));
  nova.storage.set('last', { at: nova.now(), picks: list });
}

function cards(list) {
  return list.map(function (p, i) {
    return 'VIDEO:' + JSON.stringify({ n: i + 1, title: p.title, channel: p.channel, module: 'watch', length: p.length, why: p.why || '', url: p.url, id: p.id });
  }).join('\n');
}

function suggest(a) {
  freshStart();
  var minutes = parseInt(a.minutes, 10) || parseInt(setting('minutes', '20'), 10) || 20;
  minutes = Math.max(5, Math.min(minutes, 90));
  var list;
  if (a.topic) {
    var r = pick(minutes, a.topic);
    if (r.ask) return r.ask;
    if (r.error) return 'Error: ' + r.error;
    list = r.picks.slice(0, 3);
  } else {
    var st = refill(minutes, false);
    if (st.ask) return st.ask;
    if (st.error) return 'Error: ' + st.error;
    if (String(a.fresh || '') === 'yes' || st.picks.length < 3) {
      // Shown ones are gone from the stash; top it up when it runs low.
      if (st.picks.length < 3) st = refill(minutes, true);
      if (st.error) return 'Error: ' + st.error;
    }
    list = st.picks.slice(0, 3);
    st.picks = st.picks.slice(3);
    nova.storage.set('stash', st);
  }
  if (!list.length) return 'Error: nothing to suggest right now';
  take(list);
  return 'اختارتلك دول 🎬 دوس ▶ على اللي يعجبك:\n' + cards(list);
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
  var r = safe(function () { return nova.browser.run('watched', { since: since }); }, null);
  if (!r || !r.videos) return;
  var hist = safe(function () { return nova.storage.get('history'); }, []) || [];
  r.videos.forEach(function (v) {
    var i = -1;
    for (var k = hist.length - 1; k >= 0 && k >= hist.length - 200; k--) if (hist[k].id === v.id && Math.abs(hist[k].at - v.at) < 6 * 3600000) { i = k; break; }
    var rec = { id: v.id, title: v.title, channel: v.channel, handle: v.handle, duration: v.duration, watched: v.watched, at: v.at };
    if (i >= 0) hist[i] = rec; else hist.push(rec);
  });
  nova.storage.set('history', hist.slice(-1500));
  nova.storage.set('synced', r.now || nova.now());
}

/** Subscribed channels (daily) and their new videos (every 2 hours), read by the Edge extension from signed-in YouTube. */
function syncSubs(force) {
  if (setting('learn', true) === false) return null;
  var now = nova.now(), err = null;
  var at = safe(function () { return nova.storage.get('subs_at'); }, 0) || 0;
  if (force || now - at > 20 * 3600000) {
    var r = safe(function () { return nova.browser.run('subscriptions', {}); }, null);
    if (r && r.channels) { nova.storage.set('subs', r.channels); nova.storage.set('subs_at', now); }
    else err = (r && r.error) || 'Edge not connected';
  }
  var fat = safe(function () { return nova.storage.get('subfeed_at'); }, 0) || 0;
  if (force || now - fat > 2 * 3600000) {
    var f = safe(function () { return nova.browser.run('sub_feed', {}); }, null);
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
  nova.storage.set('taste_day', today());
  var lines = hist.slice(-80).map(function (v) { return '- ' + v.title + ' — ' + v.channel + ' (' + Math.round(v.watched / 60) + ' of ' + Math.round(v.duration / 60) + ' min)'; }).join('\n');
  var ans = String(nova.ai.ask('From what this person actually watched on YouTube (mostly finished ones matter most), list 6 short YouTube search topics ' +
    'that would bring them more GOOD, worthwhile videos of the kinds they enjoy (skip gossip, pranks, brain-rot even if they watched some). One topic per line, no numbering.\n' + lines +
    (function () { var subs = safe(function () { return nova.storage.get('subs'); }, []) || []; return subs.length ? '\nChannels they subscribe to: ' + subs.slice(0, 40).map(function (c) { return c.name; }).join(', ') : ''; })() +
    (told.length ? '\nWhat THEY TOLD Nova about their taste (most important; include the channels/programs they named as topics): \n- ' + told.join('\n- ') : ''),
    { fast: true }) || '');
  var topics = ans.split('\n').map(function (l) { return l.replace(/^[\s\-•*\d.)]+/, '').trim(); }).filter(function (l) { return l && l.length < 60; }).slice(0, 6);
  if (topics.length) nova.storage.set('taste', { at: nova.now(), topics: topics });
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
  if (/^(y|yes|true|1|اه|ايوه)/i.test(String(a.reset || ''))) { nova.storage.set('likes', []); nova.storage.set('dislikes', []); nova.storage.set('stash', null); return 'نسيت كل اللي قلته عن ذوقك.'; }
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
  nova.storage.set('stash', null);
  return 'تمام. ' + (likes().length ? 'بتحب: ' + likes().join('، ') + '. ' : '') + (dislikes().length ? 'مش عايز: ' + dislikes().join('، ') + '.' : '');
}

function parseTime(t) { var m = /^(\d{1,2})[:.](\d{2})/.exec(String(t || '')); return m ? +m[1] * 60 + +m[2] : null; }

function every15() {
  freshStart();
  safe(function () { sync(); syncSubs(false); learnTaste(); return 1; }, 0);
  var minutes = parseInt(setting('minutes', '20'), 10) || 20;
  var st = safe(function () { return nova.storage.get('stash'); }, null);
  if (!st || !st.picks || st.picks.length < 3 || st.minutes !== minutes || st.key !== tasteKey() || nova.now() - st.at > STASH_HOURS * 3600000) {
    var last = safe(function () { return nova.storage.get('refill_try'); }, 0) || 0;
    if (nova.now() - last > 45 * 60000) { nova.storage.set('refill_try', nova.now()); refill(minutes, true); }
  }
  if (setting('daily', true) === false) return;
  var at = parseTime(setting('daily_time', '20:00')); if (at === null) at = 20 * 60;
  var d = new Date(nova.now()), now = d.getHours() * 60 + d.getMinutes();
  if (now < at || now > at + 120 || nova.storage.get('daily_day') === today()) return;
  st = safe(function () { return nova.storage.get('stash'); }, null);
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
