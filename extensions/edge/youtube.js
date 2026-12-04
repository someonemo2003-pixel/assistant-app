// YouTube: no Shorts at all, and no channels the user blocked (their pages, their videos, their items in lists).
(function () {
  let channels = [];

  function norm(s) { return String(s || '').trim().toLowerCase().replace(/^@/, ''); }

  function load() {
    chrome.storage.local.get(['channels'], s => { channels = s.channels || []; check(); });
  }
  chrome.storage.onChanged.addListener(c => { if (c.channels) { channels = c.channels.newValue || []; check(); } });

  /** The channel of the page: a channel page, or the owner of the video being watched. */
  function currentChannel() {
    const p = location.pathname;
    let m = /^\/@([^/]+)/.exec(p);
    if (m) return { handle: decodeURIComponent(m[1]), name: titleName() };
    m = /^\/channel\/([^/]+)/.exec(p);
    if (m) return { id: m[1], name: titleName() };
    if (p.startsWith('/watch')) {
      const a = document.querySelector('ytd-watch-metadata #owner a[href^="/@"], ytd-video-owner-renderer a[href^="/@"], ' +
        'ytm-slim-owner-renderer a[href^="/@"], ytm-slim-owner-renderer a[href^="/channel/"], #owner a[href^="/channel/"], ' +
        'ytd-video-owner-renderer a[href^="/channel/"], .slim-owner-icon-and-title[href]');
      const meta = document.querySelector('span[itemprop="author"] link[itemprop="url"]');
      const href = (a && a.getAttribute('href')) || (meta && new URL(meta.href).pathname) || '';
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

  /** Hides list items (home, search, suggestions) from blocked channels. */
  function hideItems() {
    if (!channels.length) return;
    const items = document.querySelectorAll('ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-compact-video-renderer, ' +
      'ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ytm-compact-channel-renderer, ytd-channel-renderer');
    items.forEach(it => {
      if (it.classList.contains('nova-blocked-item')) return;
      const links = Array.from(it.querySelectorAll('a[href^="/@"], a[href^="/channel/"]')).map(a => a.getAttribute('href'));
      const names = Array.from(it.querySelectorAll('#channel-name, ytd-channel-name, .ytm-badge-and-byline-item-byline, .media-item-byline, .yt-core-attributed-string'))
        .map(e => e.textContent.trim()).filter(Boolean);
      const hit = channels.some(b =>
        links.some(h => (b.handle && norm(h.replace(/^\/@/, '').split(/[/?]/)[0]) === norm(b.handle)) || (b.id && h.indexOf(b.id) >= 0)) ||
        (b.name && names.some(n => norm(n) === norm(b.name))));
      if (hit) it.classList.add('nova-blocked-item');
    });
  }

  // No endless feed: the home page shows Nova's picks instead, and a video page has no "up next" list.
  let picks = [];
  chrome.storage.local.get(['picks'], s => { picks = s.picks || []; check(); });
  chrome.storage.onChanged.addListener(c => { if (c.picks) { picks = c.picks.newValue || []; const b = document.getElementById('nova-picks'); if (b) b.remove(); check(); } });

  function isHome() { const p = location.pathname; return p === '/' || p === '' || p === '/feed/trending' || p === '/feed/explore'; }

  function el(tag, cls, text) { const e = document.createElement(tag); if (cls) e.className = cls; if (text) e.textContent = text; return e; }

  function showPicks() {
    document.documentElement.classList.toggle('nova-home', isHome());
    document.documentElement.classList.toggle('nova-watch', location.pathname.startsWith('/watch'));
    const old = document.getElementById('nova-picks');
    if (!isHome()) { if (old) old.remove(); return; }
    if (old || !document.body) return;
    const box = el('div', ''); box.id = 'nova-picks'; box.dir = 'rtl';
    box.appendChild(el('div', 'nova-h', '🎬 اختيارات نوفا'));
    if (!picks.length) {
      box.appendChild(el('div', 'nova-empty', 'مفيش اختيارات لسه. قول لنوفا: «اقترح عليا حاجة أتفرج عليها» — أو دوّر على حاجة معيّنة من فوق.'));
    } else picks.forEach(p => {
      const a = el('a', 'nova-pick'); a.href = p.url;
      a.appendChild(el('div', 'nova-t', p.title));
      a.appendChild(el('div', 'nova-m', p.channel + (p.length ? ' · ' + p.length : '')));
      if (p.why) a.appendChild(el('div', 'nova-w', p.why));
      box.appendChild(a);
    });
    document.body.appendChild(box);
  }

  let last = '';
  function check() {
    if (location.pathname.startsWith('/shorts/')) return leave('shorts');
    if (isBlocked(currentChannel())) return leave('channel');
    hideItems();
    showPicks();
  }

  // YouTube changes pages without reloading: watch the address and the page.
  setInterval(() => { if (location.href !== last) { last = location.href; check(); } }, 400);
  window.addEventListener('yt-navigate-finish', check, true);
  window.addEventListener('state-navigateend', check, true);
  let pending = false;
  new MutationObserver(() => {
    if (pending) return;
    pending = true;
    setTimeout(() => { pending = false; check(); }, 500);
  }).observe(document.documentElement, { childList: true, subtree: true });

  // The popup's "block this channel" asks the page whose channel it is.
  chrome.runtime.onMessage.addListener((m, _s, reply) => {
    if (m && m.type === 'channel') { reply(currentChannel()); return false; }
    return false;
  });
  load();
})();
