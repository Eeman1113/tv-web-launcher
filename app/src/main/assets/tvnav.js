/*
 * TV remote navigation for any website (spatial navigation).
 * The app calls window.__tv.key(name) for each remote button and gets back
 * "handled" or "none" (Back only, so the app can fall back to history/exit).
 * Plain ES5 so it runs on old built-in WebViews.
 */
(function () {
  if (window.__tv) return;

  var CLICKABLE = 'a[href],button,input,select,textarea,summary,[role=button],[role=link],' +
    '[role=tab],[role=menuitem],[role=option],[role=checkbox],[tabindex]:not([tabindex="-1"]),[onclick]';
  var LOOSE = 'div,span,li,img,picture,figure,article,section,p,h1,h2,h3,h4,h5,svg';
  var EDITABLE = /^(input|textarea|select)$/i;

  var cur = null;          // focused element
  var cache = null, cacheAt = 0, stamp = 0;
  var playerNav = false;   // while a video fills the screen: false = arrows seek, true = arrows pick player buttons
  var ring, toastEl, toastTimer;

  // ------------------------------------------------------------------ helpers
  function vw() { return window.innerWidth || document.documentElement.clientWidth; }
  function vh() { return window.innerHeight || document.documentElement.clientHeight; }
  function rectOf(el) { return el.getBoundingClientRect(); }
  function centre(r) { return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; }
  function inDoc(el) { return el && document.documentElement.contains(el); }

  function shown(el) {
    if (!el || !el.getBoundingClientRect || el === ring || el === toastEl) return false;
    var r = rectOf(el);
    if (r.width < 8 || r.height < 8) return false;
    var s = window.getComputedStyle(el);
    return !(s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity) === 0 ||
             s.pointerEvents === 'none');
  }

  function pointer(el) {
    try { return window.getComputedStyle(el).cursor === 'pointer'; } catch (e) { return false; }
  }

  function editable(el) {
    return el && (EDITABLE.test(el.tagName) || el.isContentEditable);
  }

  // All things you could click, outermost first; a click target nested in a same-sized
  // parent target (e.g. an <img> inside a card link) is merged into the parent.
  function candidates() {
    var now = Date.now();
    if (cache && now - cacheAt < 350) return cache;
    stamp++;
    var list = [], i, el, all;
    all = document.querySelectorAll(CLICKABLE);
    for (i = 0; i < all.length; i++) { all[i].__tvc = stamp; list.push(all[i]); }
    all = document.querySelectorAll(LOOSE);
    for (i = 0; i < all.length; i++) {
      el = all[i];
      if (el.__tvc === stamp) continue;
      if (pointer(el) && !(el.parentElement && pointer(el.parentElement))) { el.__tvc = stamp; list.push(el); }
    }
    var out = [];
    for (i = 0; i < list.length; i++) {
      el = list[i];
      if (!shown(el)) continue;
      var r = rectOf(el), p = el.parentElement, merged = false;
      while (p && p !== document.body) {
        if (p.__tvc === stamp) {
          var pr = rectOf(p);
          if (r.width * r.height > 0.7 * pr.width * pr.height) { merged = true; break; }
        }
        p = p.parentElement;
      }
      if (!merged) out.push(el);
    }
    cache = out; cacheAt = now;
    return out;
  }

  // ------------------------------------------------------------------ highlight
  function ensureUi() {
    if (ring && inDoc(ring)) return;
    ring = document.createElement('div');
    ring.style.cssText = 'position:fixed;z-index:2147483647;pointer-events:none;border:4px solid #ffc83d;' +
      'border-radius:12px;box-shadow:0 0 0 3px rgba(0,0,0,.55),0 0 24px 6px rgba(255,200,61,.55);' +
      'transition:all .12s ease-out;display:none;box-sizing:border-box';
    toastEl = document.createElement('div');
    toastEl.style.cssText = 'position:fixed;z-index:2147483647;left:50%;top:12%;transform:translateX(-50%);' +
      'background:rgba(0,0,0,.75);color:#fff;font:600 30px/1.2 sans-serif;padding:14px 28px;' +
      'border-radius:40px;pointer-events:none;display:none';
    (document.body || document.documentElement).appendChild(ring);
    (document.body || document.documentElement).appendChild(toastEl);
  }

  function drawRing() {
    ensureUi();
    if (!cur || !inDoc(cur) || !shown(cur) || (bigVideo() && !playerNav)) { ring.style.display = 'none'; return; }
    var r = rectOf(cur), pad = 4;
    ring.style.display = 'block';
    ring.style.left = (r.left - pad) + 'px';
    ring.style.top = (r.top - pad) + 'px';
    ring.style.width = (r.width + pad * 2) + 'px';
    ring.style.height = (r.height + pad * 2) + 'px';
  }

  function toast(text) {
    ensureUi();
    toastEl.textContent = text;
    toastEl.style.display = 'block';
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toastEl.style.display = 'none'; }, 900);
  }

  // ------------------------------------------------------------------ focus
  function fire(el, type, bubbles) {
    try { el.dispatchEvent(new MouseEvent(type, { bubbles: bubbles, cancelable: true, view: window })); } catch (e) {}
  }

  function chain(el) { var out = []; while (el && el.nodeType === 1) { out.push(el); el = el.parentElement; } return out; }

  // Mimic the pointer moving from `from` to `to`: leave events on every ancestor of `from`
  // that isn't shared with `to` (so menus that open on hover close again), then enter events.
  function moveHover(from, to) {
    var a = from ? chain(from) : [], b = to ? chain(to) : [], i;
    if (from) { fire(from, 'pointerout', true); fire(from, 'mouseout', true); }
    for (i = 0; i < a.length; i++) {
      if (b.indexOf(a[i]) >= 0) break;
      fire(a[i], 'pointerleave', false); fire(a[i], 'mouseleave', false);
    }
    if (to) {
      fire(to, 'pointerover', true); fire(to, 'mouseover', true);
      for (i = b.length - 1; i >= 0; i--) {
        if (a.indexOf(b[i]) >= 0) continue;
        fire(b[i], 'pointerenter', false); fire(b[i], 'mouseenter', false);
      }
    }
  }

  function focusEl(el) {
    if (cur !== el) moveHover(cur, el);
    cur = el;
    if (!el) { drawRing(); return; }
    try { el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' }); }
    catch (e) { el.scrollIntoView(false); }
    if (!editable(el) && el.focus) { try { el.focus({ preventScroll: true }); } catch (e) {} }
    drawRing();
    setTimeout(drawRing, 180);
    setTimeout(drawRing, 400);
  }

  var PRIMARY = /^\s*(watch|play|resume|continue|start|দেখুন|চালান)/i;

  function firstTarget() {
    var c = candidates(), best = null, bestScore = 1e12, i, r;
    for (i = 0; i < c.length; i++) {
      r = rectOf(c[i]);
      if (r.bottom < 0 || r.top > vh() || r.right < 0 || r.left > vw()) continue;
      if (PRIMARY.test(c[i].textContent || '') && r.width < vw() * 0.6) return c[i];
    }
    for (i = 0; i < c.length; i++) {
      r = rectOf(c[i]);
      if (r.bottom < 0 || r.top > vh() || r.right < 0 || r.left > vw()) continue;
      if (r.left < vw() * 0.06 || r.width * r.height < 4000) continue; // skip side menu, logo, icons
      var score = Math.max(0, r.top) * 2 + Math.max(0, r.left) - Math.min(r.width * r.height, 60000) / 200;
      if (score < bestScore) { bestScore = score; best = c[i]; }
    }
    return best || c[0] || null;
  }

  function gap(a1, a2, b1, b2) { // distance between ranges [a1,a2] and [b1,b2], 0 if they overlap
    return b1 > a2 ? b1 - a2 : (a1 > b2 ? a1 - b2 : 0);
  }

  function nextInDirection(dir) {
    var c = candidates(), r = rectOf(cur), cc = centre(r), best = null, bestScore = 1e12;
    for (var i = 0; i < c.length; i++) {
      var el = c[i];
      if (el === cur || el.contains(cur) || cur.contains(el)) continue;
      var q = rectOf(el), qc = centre(q), primary, ortho, drift;
      if (dir === 'right') {
        if (!(qc.x > cc.x && q.left >= r.right - r.width * 0.4)) continue;
        primary = Math.max(0, q.left - r.right); ortho = gap(r.top, r.bottom, q.top, q.bottom); drift = Math.abs(qc.y - cc.y);
      } else if (dir === 'left') {
        if (!(qc.x < cc.x && q.right <= r.left + r.width * 0.4)) continue;
        primary = Math.max(0, r.left - q.right); ortho = gap(r.top, r.bottom, q.top, q.bottom); drift = Math.abs(qc.y - cc.y);
      } else if (dir === 'down') {
        if (!(qc.y > cc.y && q.top >= r.bottom - r.height * 0.4)) continue;
        primary = Math.max(0, q.top - r.bottom); ortho = gap(r.left, r.right, q.left, q.right); drift = Math.abs(qc.x - cc.x);
      } else {
        if (!(qc.y < cc.y && q.bottom <= r.top + r.height * 0.4)) continue;
        primary = Math.max(0, r.top - q.bottom); ortho = gap(r.left, r.right, q.left, q.right); drift = Math.abs(qc.x - cc.x);
      }
      var horizontal = dir === 'left' || dir === 'right';
      var area = q.width * q.height;
      var score = primary + ortho * (horizontal ? 12 : 3) + drift * (horizontal ? 0.6 : 0.15);
      if (!horizontal && area < 3500) score += 160;          // icons and "View all" links
      if (horizontal && ortho > Math.min(r.height, q.height) * 0.5) continue; // different row
      if (score < bestScore) { bestScore = score; best = el; }
    }
    return best;
  }

  function move(dir) {
    var a = document.activeElement;
    if (a && editable(a)) { a.blur(); if (window.TV && TV.setEditing) TV.setEditing(false); }
    if (!cur || !inDoc(cur) || !shown(cur)) { focusEl(firstTarget()); return; }
    var next = nextInDirection(dir);
    if (next) { focusEl(next); return; }
    // Nothing further that way: scroll the page so more content loads (infinite rows etc).
    if (dir === 'down' || dir === 'up') {
      window.scrollBy(0, (dir === 'down' ? 1 : -1) * vh() * 0.6);
      cache = null;
      setTimeout(function () { var n = nextInDirection(dir); if (n) focusEl(n); else drawRing(); }, 250);
    }
  }

  function activate() {
    if (!cur || !inDoc(cur) || !shown(cur)) { focusEl(firstTarget()); return; }
    var el = cur, r = rectOf(el), x = r.left + r.width / 2, y = r.top + r.height / 2;
    if (editable(el)) {
      el.focus();
      try { el.click(); } catch (e) {}
      if (window.TV && TV.setEditing) TV.setEditing(true);
      return;
    }
    var seq = ['pointerdown', 'mousedown', 'pointerup', 'mouseup'];
    for (var i = 0; i < seq.length; i++) {
      try {
        el.dispatchEvent(new MouseEvent(seq[i], { bubbles: true, cancelable: true, view: window, clientX: x, clientY: y, button: 0 }));
      } catch (e) {}
    }
    try { el.click(); } catch (e) {}
    cache = null;
    setTimeout(function () { if (!inDoc(cur) || !shown(cur)) cur = null; drawRing(); }, 600);
  }

  // ------------------------------------------------------------------ video
  function bigVideo() {
    var vs = document.getElementsByTagName('video');
    for (var i = 0; i < vs.length; i++) {
      var r = rectOf(vs[i]);
      if (r.width * r.height > 0.45 * vw() * vh() && vs[i].readyState > 0) return vs[i];
    }
    return null;
  }

  function anyVideo() {
    return bigVideo() || document.getElementsByTagName('video')[0] || null;
  }

  // Prefer the site's own player buttons (they keep its UI and resume point in sync);
  // fall back to driving the <video> element directly.
  var PLAYER_BTN = {
    play: /^(play|pause|resume)\b|play-?btn|play-?pause/i,
    rew: /rewind|replay|back(ward)? ?10|skip ?back|-10/i,
    ff: /forward|skip ?ahead|fwd|\+10/i
  };

  function wakePlayer() {
    var v = anyVideo(); if (!v) return;
    var r = rectOf(v), x = r.left + r.width / 2, y = r.top + r.height / 2;
    try { v.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, view: window, clientX: x, clientY: y })); } catch (e) {}
  }

  function playerButton(kind) {
    var all = document.querySelectorAll('button,[role=button]'), re = PLAYER_BTN[kind];
    for (var i = 0; i < all.length; i++) {
      var b = all[i];
      var label = (b.getAttribute('aria-label') || '') + ' ' + (b.getAttribute('title') || '') + ' ' +
                  (b.getAttribute('data-testid') || '');
      if (re.test(label)) return b;
    }
    return null;
  }

  function press(el) {
    var r = rectOf(el), x = r.left + r.width / 2, y = r.top + r.height / 2;
    var seq = ['pointerdown', 'mousedown', 'pointerup', 'mouseup'];
    for (var i = 0; i < seq.length; i++) {
      try { el.dispatchEvent(new MouseEvent(seq[i], { bubbles: true, cancelable: true, view: window, clientX: x, clientY: y, button: 0 })); } catch (e) {}
    }
    try { el.click(); } catch (e) {}
  }

  function playerAction(kind, fallback) {
    wakePlayer();
    var b = playerButton(kind);
    if (b) { press(b); return true; }
    fallback();
    return false;
  }

  function seek(s) {
    playerAction(s > 0 ? 'ff' : 'rew', function () {
      var v = anyVideo(); if (!v) return;
      v.currentTime = Math.max(0, Math.min((v.duration || 1e9) - 1, v.currentTime + s));
    });
    toast((s > 0 ? '\u23E9 +' : '\u23EA ') + Math.abs(s) + 's');
  }

  function togglePlay() {
    var v = anyVideo();
    var wasPaused = v ? v.paused : true;
    playerAction('play', function () {
      if (!v) return;
      if (v.paused) { v.play(); } else { v.pause(); }
    });
    toast(wasPaused ? '\u25B6 Play' : '\u23F8 Paused');
  }

  // ------------------------------------------------------------------ remote buttons
  function key(name) {
    var v = bigVideo();
    if (!v) playerNav = false;
    if (v && !playerNav) {
      if (name === 'left') { seek(-10); return 'handled'; }
      if (name === 'right') { seek(10); return 'handled'; }
      if (name === 'ok') { togglePlay(); return 'handled'; }
      if (name === 'up' || name === 'down') {
        playerNav = true; cache = null;
        // Wake the player's own controls, then select one of them.
        try { v.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, view: window })); } catch (e) {}
        setTimeout(function () { cur = null; move(name); }, 150);
        return 'handled';
      }
    }
    if (name === 'back') {
      if (v && playerNav) { playerNav = false; drawRing(); return 'handled'; }
      if (document.activeElement && editable(document.activeElement)) {
        document.activeElement.blur();
        if (window.TV && TV.setEditing) TV.setEditing(false);
        return 'handled';
      }
      return 'none';
    }
    if (name === 'playpause') { togglePlay(); return 'handled'; }
    if (name === 'ff') { seek(10); return 'handled'; }
    if (name === 'rew') { seek(-10); return 'handled'; }
    if (name === 'ok') { activate(); return 'handled'; }
    move(name);
    return 'handled';
  }

  // Tell the app when a text box gains or loses focus (so it can show the keyboard).
  document.addEventListener('focusin', function (e) {
    if (editable(e.target) && window.TV && TV.setEditing) TV.setEditing(true);
  }, true);
  document.addEventListener('focusout', function (e) {
    if (editable(e.target) && window.TV && TV.setEditing) TV.setEditing(false);
  }, true);
  window.addEventListener('scroll', function () { drawRing(); }, true);
  window.addEventListener('resize', function () { cache = null; drawRing(); });
  setInterval(drawRing, 300);

  window.__tv = { key: key };
  setTimeout(function () { if (!cur) focusEl(firstTarget()); }, 800);
})();
