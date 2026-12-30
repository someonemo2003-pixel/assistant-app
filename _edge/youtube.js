// YouTube: no Shorts at all, and no channels the user blocked (their pages, their videos, their items in lists).
(function () {
  let channels = [];

  function norm(s) { return String(s || '').trim().toLowerCase().replace(/^@/, ''); }

  function load() {
    chrome.storage.local.get(['channels'], s => { channels = s.channels || []; check(); });
  }
  chrome.storage.onChanged.addListener(c => { if (c.channels) { channels = c.channels.newValue || []; check(); } });

  function videoId() { return location.pathname.startsWith('/watch') && new URLSearchParams(location.search).get('v') || ''; }
  // YouTube moves from video to video without loading the page again. The page's own tags only ever describe the video it
  // was loaded with, so any other video's channel is asked for by its id (background.js).
  const loadedWith = videoId();
  const owners = {}, asked = {};
  function askOwner(v) {
    const a = asked[v] || (asked[v] = { n: 0, at: 0 });
    if (a.n >= 6 || Date.now() - a.at < 5000 * a.n) return;
    a.n++;
    a.at = Date.now();
    try { chrome.runtime.sendMessage({ type: 'owner', v }).then(ch => { if (ch) { owners[v] = ch; check(); } }).catch(() => {}); } catch (e) { /* the extension was updated */ }
  }
  function ownerFromTags() {
    const author = document.querySelector('span[itemprop="author"]'), url = author && author.querySelector('link[itemprop="url"]');
    if (!url) return null;
    const p = new URL(url.href).pathname, h = /^\/@([^/?]+)/.exec(p), c = /^\/channel\/([^/?]+)/.exec(p), name = author.querySelector('link[itemprop="name"]');
    return h || c ? { handle: h ? decodeURIComponent(h[1]) : '', id: c ? c[1] : '', name: name && name.getAttribute('content') || '' } : null;
  }

  /** The channel of the page: a channel page, or the owner of the video being watched. null = not known yet. */
  function currentChannel() {
    const p = location.pathname;
    let m = /^\/@([^/]+)/.exec(p);
    if (m) return { handle: decodeURIComponent(m[1]), name: titleName() };
    m = /^\/channel\/([^/]+)/.exec(p);
    if (m) return { id: m[1], name: titleName() };
    const v = videoId();
    if (!v) return null;
    if (owners[v]) return owners[v];
    askOwner(v);
    return v === loadedWith ? ownerFromTags() : null;
  }

  /** The owner as the page shows it. It can still be the previous video's: only for checking against the blocked channels. */
  function shownOwner() {
    if (videoId()) {
      const a = document.querySelector('ytd-watch-metadata #owner a[href^="/@"], ytd-video-owner-renderer a[href^="/@"], ' +
        'ytm-slim-owner-renderer a[href^="/@"], ytm-slim-owner-renderer a[href^="/channel/"], #owner a[href^="/channel/"], ' +
        'ytd-video-owner-renderer a[href^="/channel/"], .slim-owner-icon-and-title[href]');
      const href = (a && a.getAttribute('href')) || '';
      const nameEl = document.querySelector('ytd-watch-metadata #owner #channel-name a, ytd-channel-name a, ytm-slim-owner-renderer .slim-owner-channel-name, .slim-owner-channel-name');
      const name = nameEl ? nameEl.textContent.trim() : '';
      let h = /^\/@([^/?]+)/.exec(href), c = /^\/channel\/([^/?]+)/.exec(href);
      if (h || c || name) return { handle: h ? decodeURIComponent(h[1]) : '', id: c ? c[1] : '', name };
    }
    return null;
  }

  function titleName() {
    const h = document.querySelector('ytd-channel-name #text, yt-dynamic-text-view-model h1, .c4-tabbed-header-title, ytm-c4-tabbed-header-renderer h1, .page-header-view-model-wiz__page-header-title');
    return h ? h.textContent.trim() : document.title.replace(/ - YouTube$/, '').trim();
  }

  function isBlocked(ch) {
    if (!ch) return false;
    return channels.some(b => (b.handle && ch.handle && norm(b.handle) === norm(ch.handle)) ||
      (b.id && ch.id && b.id === ch.id) || (b.name && ch.name && norm(b.name) === norm(ch.name)));
  }

  let leaving = false;
  function leave(why) {
    if (leaving) return;
    leaving = true;
    // A page can't open the extension's page itself: the extension does it. Until then, nothing shows.
    document.documentElement.style.visibility = 'hidden';
    try { document.querySelectorAll('video').forEach(v => v.pause()); } catch (e) { /* none */ }
    chrome.runtime.sendMessage({ type: 'leave', why, url: location.href }).catch(() => {});
    setTimeout(() => { leaving = false; }, 3000);
  }

  // AI-made videos (pictures or voice): YouTube's own "altered or synthetic content" label, or the creator saying so.
  const AI_LABEL = /altered or synthetic content|synthetic content|ai-generated content|محتوى (?:تم )?(?:تعديله|معدَّ?ل)|محتوى اصطناعي|اصطناعي أو معدَّ?ل|مُنشأ بواسطة الذكاء|معدّل أو اصطناعي/i;
  // Only words that say the video itself was made by AI (not videos that talk about AI).
  const AI_WORDS = new RegExp([
    '\\bai[\\s-]*(generated|made|created|animation|animated|voiceover|voice[\\s-]?over|narrated|narration|story|stories|movie|film|cartoon|slop)\\b',
    '\\b(made|created|generated|animated|narrated|voiced) (with|by|using) (ai|artificial intelligence|sora|veo|kling|runway|midjourney|elevenlabs|eleven labs|invideo|pika|heygen|synthesia)\\b',
    '#ai(art|video|generated|animation|voice|story|movie|film)\\b', '#(sora|veo3?|klingai|midjourney)\\b', '\\bai\\s*[|\\-]\\s*(?:story|animation|film)\\b',
    '(?:مصنوع|معمول|منشأ|مُنشأ|مولد|مولّد|متعمل|انتاج|إنتاج|بصوت|صوت|تعليق صوتي|رسوم|انيميشن|أنيميشن|فيلم|قصة|قصص)[^.\\n]{0,12}(?:بال)?ذكاء (?:الا?صطناعي|الصناعي|اصطناعي|صناعي)'
  ].join('|'), 'i');

  function looksAi(text) { return AI_WORDS.test(String(text || '')); }

  let aiChecked = '';
  // Each video is checked a few times while its page fills in (title, description, label), then never again —
  // re-reading the description every half second during playback made videos stutter.
  const aiTries = {};
  let aiLastAt = 0;
  function checkAi() {
    if (!location.pathname.startsWith('/watch')) return;
    const id = new URLSearchParams(location.search).get('v') || location.href;
    const ch = currentChannel();
    if (aiChecked === id + '|ok' ) return;
    if ((aiTries[id] || 0) >= 4 || Date.now() - aiLastAt < 2500) return;
    aiTries[id] = (aiTries[id] || 0) + 1;
    aiLastAt = Date.now();
    const label = Array.from(document.querySelectorAll('how-this-was-made-section-view-model, ytd-how-this-was-made-section-view-model, ' +
      'yt-how-this-was-made-section-view-model, ytm-how-this-was-made-section-view-model, #how-this-was-made, ytd-structured-description-content-renderer, ' +
      'ytm-structured-description-content-renderer, .ytp-paid-content-overlay, ytd-info-panel-content-renderer, ytm-info-panel-container-renderer'))
      .map(e => e.textContent).join(' ');
    const title = (document.querySelector('ytd-watch-metadata h1, h1.title, .slim-video-information-title, ytm-slim-video-metadata-section-renderer h2') || {}).textContent ||
      document.title;
    const desc = (document.querySelector('#description-inline-expander, ytd-text-inline-expander, ytm-expandable-video-description-body-renderer, #description') || {}).textContent || '';
    const tags = Array.from(document.querySelectorAll('meta[property="og:video:tag"], meta[name="keywords"]')).map(m => m.content).join(' ');
    let why = '';
    if (AI_LABEL.test(label)) why = 'label';
    else if (looksAi(title) || looksAi(desc) || looksAi(tags)) why = 'words';
    if (why) {
      aiChecked = id + '|ok';
      chrome.runtime.sendMessage({ type: 'aiChannel', channel: ch, v: videoId(), why }).catch(() => {});
      leave('channel');
    }
  }

  /** Hides list items (home, search, suggestions) from blocked channels. */
  function hideItems() {
    const items = document.querySelectorAll('ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-compact-video-renderer, ' +
      'ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ytm-compact-channel-renderer, ytd-channel-renderer, ' +
      'yt-lockup-view-model, ytm-media-item, ytm-video-card-renderer, ytd-playlist-renderer, ytm-compact-playlist-renderer');
    const ver = String(channels.length) + ':' + (channels[channels.length - 1] || {}).handle;
    items.forEach(it => {
      if (it.classList.contains('nova-blocked-item')) return;
      // Already looked at with this block list (and it had its title then): skip.
      if (it.dataset.novaSeen === ver) return;
      const hasTitle = !!it.querySelector('#video-title, h3, .media-item-headline, .yt-lockup-metadata-view-model__title, a[title]');
      if (hasTitle) it.dataset.novaSeen = ver;
      const t = it.querySelector('#video-title, h3, .media-item-headline, .yt-lockup-metadata-view-model__title, a[title]');
      if (t && looksAi(t.textContent + ' ' + (t.getAttribute('title') || '') + ' ' + (t.getAttribute('aria-label') || ''))) { it.classList.add('nova-blocked-item'); return; }
      if (!channels.length) return;
      const links = Array.from(it.querySelectorAll('a[href^="/@"], a[href^="/channel/"]')).map(a => a.getAttribute('href'));
      const names = Array.from(it.querySelectorAll('#channel-name, ytd-channel-name, .ytm-badge-and-byline-item-byline, .media-item-byline, .yt-core-attributed-string'))
        .map(e => e.textContent.trim()).filter(Boolean);
      const hit = channels.some(b =>
        links.some(h => (b.handle && norm(h.replace(/^\/@/, '').split(/[/?]/)[0]) === norm(b.handle)) || (b.id && h.indexOf(b.id) >= 0)) ||
        (b.name && names.some(n => norm(n) === norm(b.name))));
      if (hit) it.classList.add('nova-blocked-item');
    });
  }

  // What the user actually watches (for Nova's picks): video, channel, how long, how much of it.
  let track = null;
  function trackWatch() {
    if (!location.pathname.startsWith('/watch')) { flushWatch(); return; }
    const id = new URLSearchParams(location.search).get('v');
    if (!id) return;
    if (!track || track.id !== id) { flushWatch(); track = { id, start: Date.now(), watched: 0, lastT: null, sent: 0 }; }
    const v = document.querySelector('video');
    if (v && !v.paused && !v.ended) {
      if (track.lastT !== null && v.currentTime > track.lastT && v.currentTime - track.lastT < 5) track.watched += v.currentTime - track.lastT;
      track.lastT = v.currentTime;
    } else if (v) track.lastT = v.currentTime;
    if (v && isFinite(v.duration)) track.duration = Math.round(v.duration);
    const ch = currentChannel() || {};
    const t = (document.querySelector('ytd-watch-metadata h1, h1.title, .slim-video-information-title, ytm-slim-video-metadata-section-renderer h2') || {}).textContent;
    if (t && t.trim()) track.title = t.trim().slice(0, 200);
    if (ch.name || ch.handle) { track.channel = (ch.name || '').slice(0, 100); track.handle = ch.handle || ''; track.channelId = ch.id || ''; track.own = true; }
    if (track.watched - track.sent >= 30) flushWatch(true);
  }
  function flushWatch(keep) {
    if (!track || track.watched < 5 || !track.title) { if (!keep) track = null; return; }
    track.sent = track.watched;
    chrome.runtime.sendMessage({ type: 'watched', video: { id: track.id, title: track.title, channel: track.channel || '', handle: track.handle || '',
      channelId: track.channelId || '', own: !!track.own, duration: track.duration || 0, watched: Math.round(track.watched), at: track.start } }).catch(() => {});
    if (!keep) track = null;
  }
  setInterval(trackWatch, 2000);
  window.addEventListener('pagehide', () => flushWatch());
  document.addEventListener('visibilitychange', () => { if (document.hidden) flushWatch(true); });

  let last = '';
  function check() {
    if (location.pathname.startsWith('/shorts/')) return leave('shorts');
    if (isBlocked(currentChannel()) || isBlocked(shownOwner())) return leave('channel');
    hideItems();
    checkAi();
  }

  // YouTube changes pages without reloading: watch the address and the page.
  setInterval(() => { if (location.href !== last) { last = location.href; check(); } }, 400);
  window.addEventListener('yt-navigate-finish', check, true);
  window.addEventListener('state-navigateend', check, true);
  let pending = false;
  const idle = window.requestIdleCallback || (f => setTimeout(f, 1));
  new MutationObserver(muts => {
    if (pending) return;
    // The video player changes all the time while playing: those changes don't matter here.
    if (muts.every(m => m.target && m.target.closest && m.target.closest('#movie_player, .html5-video-player, ytm-custom-control, .player-controls-content'))) return;
    pending = true;
    setTimeout(() => idle(() => { pending = false; check(); }, { timeout: 1500 }), 1200);
  }).observe(document.documentElement, { childList: true, subtree: true });

  load();
})();
