// Nova bridge: answers Nova's requests about the open page (top frame only).
(function () {
  if (window.top !== window) return;
  var port;
  try { port = browser.runtime.connectNative("nova"); } catch (e) { return; }

  function read() {
    var out = { title: document.title, url: location.href, items: [] };
    var els = document.querySelectorAll('a[href],button,input,select,textarea,[role=button],[role=link],[onclick]');
    var n = 0;
    for (var i = 0; i < els.length && n < 80; i++) {
      var e = els[i];
      var r = e.getBoundingClientRect();
      if (r.width < 2 || r.height < 2) continue;
      var st = getComputedStyle(e);
      if (st.visibility == 'hidden' || st.display == 'none') continue;
      n++;
      e.setAttribute('data-nova', n);
      var tag = e.tagName.toLowerCase();
      var type = (e.getAttribute('type') || '').toLowerCase();
      var label = (e.innerText || e.value || e.getAttribute('aria-label') || e.getAttribute('placeholder') ||
        e.getAttribute('title') || e.getAttribute('name') || '').replace(/\s+/g, ' ').trim().slice(0, 80);
      var kind = tag == 'a' ? 'link' : tag == 'input' ? ('input:' + (type || 'text')) : tag;
      var extra = tag == 'a' ? (' -> ' + (e.getAttribute('href') || '').slice(0, 100)) : '';
      out.items.push('[' + n + '] ' + kind + ' "' + label + '"' + extra);
    }
    var t = (document.body ? document.body.innerText : '').replace(/\n{3,}/g, '\n\n').trim();
    out.text = t.slice(0, 9000);
    return out;
  }

  function el(n) { return document.querySelector('[data-nova="' + n + '"]'); }

  function click(n) {
    var e = el(n);
    if (!e) return 'missing';
    e.scrollIntoView({ block: 'center' });
    e.click();
    return 'ok';
  }

  function type(n, text, submit) {
    var e = el(n);
    if (!e) return 'missing';
    if ((e.getAttribute('type') || '').toLowerCase() == 'password') return 'password';
    e.focus();
    var page = e.wrappedJSObject || e;
    var proto = e.tagName == 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    if (d && d.set && e.tagName != 'SELECT') d.set.call(e, text); else e.value = text;
    try { page.value = text; } catch (x) {}
    e.dispatchEvent(new Event('input', { bubbles: true }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
    if (submit) {
      var o = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true };
      e.dispatchEvent(new KeyboardEvent('keydown', o));
      e.dispatchEvent(new KeyboardEvent('keypress', o));
      e.dispatchEvent(new KeyboardEvent('keyup', o));
      if (e.form) { if (e.form.requestSubmit) e.form.requestSubmit(); else e.form.submit(); }
    }
    return 'ok';
  }

  port.onMessage.addListener(function (m) {
    var r;
    try {
      if (m.cmd == 'read') r = read();
      else if (m.cmd == 'click') r = click(m.n);
      else if (m.cmd == 'type') r = type(m.n, m.text || '', !!m.submit);
      else if (m.cmd == 'selection') r = String(window.getSelection ? window.getSelection() : '').slice(0, 4000);
      else r = 'unknown';
    } catch (e) { r = { error: String(e) }; }
    port.postMessage({ id: m.id, result: r });
  });
})();
