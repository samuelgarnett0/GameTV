(function () {
  if (window.__sb) return;
  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,video[controls],audio[controls],iframe,' +
    '[onclick],[role=button],[role=link],[role=tab],[role=menuitem],[role=checkbox],[role=radio],[role=option],[role=switch],' +
    '[contenteditable=""],[contenteditable=true],[tabindex]:not([tabindex="-1"])';
  var SOFT = 'div,span,li,img,td,label,p,svg,article,section';
  var AD = 'ins.adsbygoogle,.adsbygoogle,iframe[id^="google_ads_"],div[id^="div-gpt-ad"],div[id^="taboola-"],.taboola,.OUTBRAIN,' +
    'iframe[src*="doubleclick.net"],iframe[src*="googlesyndication.com"],amp-ad';
  var cur = null, ring = null;
  var KEY = '__sb:' + location.href.split('#')[0];

  function addCss(css) {
    try {
      var s = new CSSStyleSheet(); s.replaceSync(css);
      document.adoptedStyleSheets = Array.prototype.slice.call(document.adoptedStyleSheets).concat(s);
    } catch (e) {
      var t = document.createElement('style'); t.textContent = css; (document.head || document.documentElement).appendChild(t);
    }
  }
  function vw() { return window.innerWidth; }
  function vh() { return window.innerHeight; }

  function shown(el, r) {
    if (r.width < 4 || r.height < 4 || el.disabled) return false;
    if (el.checkVisibility) return el.checkVisibility({ opacityProperty: true, visibilityProperty: true });
    var c = getComputedStyle(el);
    return c.visibility === 'visible' && c.display !== 'none' && c.opacity !== '0';
  }
  function inView(r) { return r.bottom > 2 && r.top < vh() - 2 && r.right > 2 && r.left < vw() - 2; }
  // First on-screen piece of the element, so links wrapped over two lines are hit correctly
  function point(el) {
    var rs = el.getClientRects(), r = el.getBoundingClientRect();
    for (var i = 0; i < rs.length; i++) if (rs[i].width > 3 && rs[i].height > 3 && inView(rs[i])) { r = rs[i]; break; }
    return { x: (Math.max(0, r.left) + Math.min(vw(), r.right)) / 2, y: (Math.max(0, r.top) + Math.min(vh(), r.bottom)) / 2 };
  }
  function reachable(el) {
    var p = point(el), h = document.elementFromPoint(p.x, p.y);
    return !!h && (h === el || el.contains(h));
  }

  function list() {
    var H = vh(), out = [], set = new Set(), i, r, el;
    var hard = document.querySelectorAll(SEL);
    for (i = 0; i < hard.length; i++) {
      el = hard[i];
      if (el === ring) continue;
      r = el.getBoundingClientRect();
      if (r.bottom < -H || r.top > 2 * H || !shown(el, r)) continue;
      out.push({ el: el, r: r }); set.add(el);
    }
    // Things that are only clickable through script: spotted by their hand pointer
    var soft = document.querySelectorAll(SOFT), n = 0;
    for (i = 0; i < soft.length && n < 1500; i++) {
      el = soft[i];
      r = el.getBoundingClientRect();
      if (r.bottom < -H || r.top > 2 * H || r.width < 4 || r.height < 4) continue;
      n++;
      if (set.has(el) || getComputedStyle(el).cursor !== 'pointer') continue;
      if (el.parentElement && getComputedStyle(el.parentElement).cursor === 'pointer') continue;
      if (el.closest(SEL) || el.querySelector(SEL) || !shown(el, r)) continue;
      out.push({ el: el, r: r });
    }
    // Skip links hidden behind a menu or pop-up, unless an overlay covers everything
    var open = out.filter(function (c) { return !inView(c.r) || reachable(c.el); });
    return open.some(function (c) { return inView(c.r); }) ? open : out;
  }

  function place() {
    if (!cur || !cur.isConnected) { if (ring) ring.style.display = 'none'; return; }
    if (!ring || !ring.isConnected) {
      ring = document.createElement('div');
      var s = ring.style;
      s.position = 'fixed'; s.zIndex = '2147483647'; s.pointerEvents = 'none'; s.boxSizing = 'border-box';
      s.border = '4px solid #FFB300'; s.borderRadius = '8px'; s.boxShadow = '0 0 0 2px #000, 0 0 14px #FFB300';
      s.background = 'rgba(255,179,0,.12)';
      document.documentElement.appendChild(ring);
    }
    var r = cur.getBoundingClientRect(), t = ring.style;
    t.display = 'block';
    t.left = (r.left - 5) + 'px'; t.top = (r.top - 5) + 'px';
    t.width = (r.width + 10) + 'px'; t.height = (r.height + 10) + 'px';
  }
  function isText(el) {
    return el.tagName === 'TEXTAREA' || el.isContentEditable ||
      (el.tagName === 'INPUT' && !/^(button|submit|reset|checkbox|radio|file|image|range|color)$/i.test(el.type));
  }
  function pick(el) {
    var was = cur;
    cur = el;
    var r = el.getBoundingClientRect(), H = vh();
    if (r.top < H * 0.12 || r.bottom > H * 0.88 || r.left < 0 || r.right > vw())
      el.scrollIntoView({ block: r.height > H * 0.7 ? 'start' : 'center', inline: 'nearest', behavior: 'instant' });
    if (was && was !== el && was.isConnected) was.dispatchEvent(new MouseEvent('mouseout', { bubbles: true }));
    el.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
    if (!isText(el) && el.tagName !== 'IFRAME') try { el.focus({ preventScroll: true }); } catch (e) {}
    if (document.activeElement && document.activeElement !== el && document.activeElement.blur) document.activeElement.blur();
    place();
    remember();
  }
  function remember() {
    try {
      var all = document.querySelectorAll(SEL + ',' + SOFT);
      sessionStorage.setItem(KEY, JSON.stringify({ i: Array.prototype.indexOf.call(all, cur), h: cur.href || '' }));
    } catch (e) {}
  }
  function restore() {
    try {
      var s = JSON.parse(sessionStorage.getItem(KEY)); if (!s) return false;
      var all = document.querySelectorAll(SEL + ',' + SOFT), el = all[s.i];
      if (!el || (el.href || '') !== s.h) el = s.h && Array.prototype.find.call(all, function (x) { return x.href === s.h; });
      if (!el || !shown(el, el.getBoundingClientRect())) return false;
      pick(el); return true;
    } catch (e) { return false; }
  }
  function canScroll(dir) {
    return dir === 'up' ? scrollY > 1 : scrollY + vh() < document.documentElement.scrollHeight - 2;
  }
  // True when a pop-up sits over the middle of the page
  function covered() { return pinned(document.elementFromPoint(vw() / 2, vh() / 2)); }
  function first(dir) {
    var c = list().filter(function (x) { return inView(x.r); });
    if (!c.length) return false;
    c.sort(function (a, b) { return Math.abs(a.r.top - b.r.top) > 8 ? a.r.top - b.r.top : a.r.left - b.r.left; });
    pick((dir === 'up' ? c[c.length - 1] : c[0]).el); return true;
  }

  // Part of a bar or pop-up that stays put while the page scrolls
  function pinned(el) {
    for (; el && el !== document.body; el = el.parentElement) if (/fixed|sticky/.test(getComputedStyle(el).position)) return true;
    return false;
  }

  function move(dir) {
    var H = vh(), vert = dir === 'up' || dir === 'down';
    if (!cur || !cur.isConnected || !shown(cur, cur.getBoundingClientRect())) {
      cur = null;
      if (first(dir)) return 'ok';
    }
    var b = cur ? cur.getBoundingClientRect() : { left: vw() / 2, right: vw() / 2, top: 0, bottom: 0 };
    var o = { left: b.left, right: b.right, top: b.top, bottom: b.bottom };
    if (o.bottom < 0) o.top = o.bottom = 0;        // scrolled past it: carry on from the screen edge
    if (o.top > H) o.top = o.bottom = H;
    var best = null, score = Infinity, cs = list();
    // Pinned bars mustn't catch the highlight mid-page, so they're only a last resort when moving up or down
    var pins = vert && cur && !pinned(cur) ? cs.map(function (c) { return inView(c.r) && pinned(c.el); }) : [];
    for (var i = 0; i < cs.length; i++) {
      var c = cs[i].r, el = cs[i].el, ahead, gap, off;
      if (el === cur) continue;
      var dx = (c.left + c.right - o.left - o.right) / 2, dy = (c.top + c.bottom - o.top - o.bottom) / 2;
      if (vert) {
        ahead = dir === 'down' ? c.top - o.bottom : o.top - c.bottom;
        if ((dir === 'down' ? dy : -dy) < 3 || ahead < -Math.min(c.bottom - c.top, o.bottom - o.top) * 0.5 - 1) continue;
        gap = Math.max(0, c.left - o.right, o.left - c.right); off = Math.abs(dx);
      } else {
        ahead = dir === 'right' ? c.left - o.right : o.left - c.right;
        if ((dir === 'right' ? dx : -dx) < 3 || ahead < -Math.min(c.right - c.left, o.right - o.left) * 0.5 - 1) continue;
        gap = Math.max(0, c.top - o.bottom, o.top - c.bottom); off = Math.abs(dy);
        if (gap > Math.max(0, ahead) + 60) continue;
      }
      var s = Math.max(0, ahead) + gap * (vert ? 1 : 3) + off * 0.1 + (pins[i] ? 1e6 : 0);
      if (s < score) { score = s; best = cs[i]; }
    }
    if (best) {
      // A long stretch of text comes first: scroll through it instead of leaping over it
      var far = dir === 'down' ? best.r.top > H * 1.4 : dir === 'up' ? best.r.bottom < -H * 0.4 : false;
      if (score >= 1e6 && !cs.every(function (c, j) { return !inView(c.r) || pins[j]; })) far = canScroll(dir);
      else if (score >= 1e6 && !covered()) far = canScroll(dir);
      if (!far) { pick(best.el); return 'ok'; }
    }
    if (vert) {
      var y = window.scrollY;
      window.scrollBy({ top: (dir === 'down' ? 1 : -1) * H * 0.6, behavior: 'instant' });
      place();
      return window.scrollY === y ? 'edge' : 'scroll';
    }
    return 'edge';
  }

  // Returns a screen point for the app to press, or presses the item directly if something covers it
  function press() {
    if (!cur || !cur.isConnected) { first('down'); return null; }
    if (!inView(cur.getBoundingClientRect())) { pick(cur); return null; }
    remember();
    if (reachable(cur)) {
      var p = point(cur), v = window.visualViewport;
      return v ? { x: (p.x - v.offsetLeft) / v.width, y: (p.y - v.offsetTop) / v.height } : { x: p.x / vw(), y: p.y / vh() };
    }
    if (isText(cur)) cur.focus(); else if (cur.click) cur.click(); else cur.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    return null;
  }
  function link() {
    var a = cur && (cur.closest('a[href]') || cur.querySelector('a[href]'));
    if (a) return a.href;
    var m = cur && (cur.matches('video,img,audio') ? cur : cur.querySelector('video,img,audio'));
    return m ? (m.currentSrc || m.src || '') : '';
  }
  function media(k) {
    var f = document.fullscreenElement, v = f && (f.matches('video') ? f : f.querySelector('video')) || document.querySelector('video');
    if (!v) return;
    if (k === 'ok') { if (v.paused) v.play(); else v.pause(); }
    if (k === 'left') v.currentTime -= 10;
    if (k === 'right') v.currentTime += 10;
  }

  addEventListener('scroll', place, true);
  addEventListener('resize', place);
  setInterval(place, 400);
  addEventListener('pageshow', function (e) { if (e.persisted) place(); });
  window.__sb = {
    move: move, press: press, link: link, media: media,
    start: function () { if (!cur && !restore()) first('down'); },
    hideAds: function () { addCss(AD + '{display:none!important}'); }
  };
})();
