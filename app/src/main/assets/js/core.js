/*
 * YT Lite core script — chạy ở document-start (trước mọi script của YouTube).
 * window.__ytlCfg được app chèn phía trên: { adblock, bg, sb }
 *
 * 1. Xoá dữ liệu quảng cáo trong player response (JSON.parse / fetch().json / ytInitialPlayerResponse)
 * 2. Giả lập trang luôn "visible" để YouTube không tự dừng khi chạy nền
 * 3. Hook navigator.mediaSession để lấy metadata + nút next/prev của YouTube
 * 4. CSS ẩn quảng cáo, vòng lặp tự skip quảng cáo còn sót
 * 5. Báo trạng thái <video> về Android (YtlAndroid) + nhận lệnh play/pause/seek/next/prev
 * 6. SponsorBlock: bỏ qua các đoạn do app gửi xuống
 */
(function () {
  'use strict';
  if (window.__ytl) return;
  var cfg = window.__ytlCfg || { adblock: true, bg: true, sb: true };
  var ytl = (window.__ytl = { cfg: cfg });
  var A = function () { return window.YtlAndroid; };

  // ------------------------------------------------------------------ 1. Ad data pruning
  if (cfg.adblock) {
    var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams', 'adBreakParams'];
    var prune = function (o) {
      if (!o || typeof o !== 'object') return o;
      try {
        for (var i = 0; i < AD_KEYS.length; i++) {
          if (Object.prototype.hasOwnProperty.call(o, AD_KEYS[i])) delete o[AD_KEYS[i]];
        }
        if (o.playerResponse && typeof o.playerResponse === 'object') prune(o.playerResponse);
        if (Array.isArray(o)) {
          for (var j = 0; j < o.length; j++) {
            if (o[j] && typeof o[j] === 'object' && o[j].playerResponse) prune(o[j].playerResponse);
          }
        }
      } catch (e) {}
      return o;
    };
    ytl.prune = prune;

    var origParse = JSON.parse;
    JSON.parse = function () {
      return prune(origParse.apply(this, arguments));
    };

    try {
      var origJson = Response.prototype.json;
      Response.prototype.json = function () {
        return origJson.apply(this, arguments).then(prune);
      };
    } catch (e) {}

    ['ytInitialPlayerResponse'].forEach(function (name) {
      try {
        var value = window[name];
        Object.defineProperty(window, name, {
          configurable: true,
          get: function () { return value; },
          set: function (v) { value = prune(v); }
        });
      } catch (e) {}
    });
  }

  // ------------------------------------------------------------------ 2. Background play
  if (cfg.bg) {
    var defineGetter = function (obj, prop, val) {
      try { Object.defineProperty(obj, prop, { configurable: true, get: function () { return val; } }); } catch (e) {}
    };
    defineGetter(Document.prototype, 'hidden', false);
    defineGetter(Document.prototype, 'webkitHidden', false);
    defineGetter(Document.prototype, 'visibilityState', 'visible');
    defineGetter(Document.prototype, 'webkitVisibilityState', 'visible');
    try { Document.prototype.hasFocus = function () { return true; }; } catch (e) {}
    var stop = function (e) { e.stopImmediatePropagation(); };
    ['visibilitychange', 'webkitvisibilitychange'].forEach(function (ev) {
      window.addEventListener(ev, stop, true);
      document.addEventListener(ev, stop, true);
    });
    // Chống popup "Video đã tạm dừng. Tiếp tục xem?" — YouTube dựa vào _lact (last activity)
    setInterval(function () { window._lact = Date.now(); }, 15000);
  }

  // Khoá pause: khi app ở nền / PiP, YouTube tự gọi video.pause() (handler timeupdate).
  // Lúc khoá, chỉ lệnh pause đến từ app (thông báo, tai nghe, hẹn giờ) mới được thực hiện.
  var pauseLock = false, allowPause = false;
  try {
    var origPause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function () {
      if (pauseLock && !allowPause && this.tagName === 'VIDEO' && !this.ended) return;
      return origPause.apply(this, arguments);
    };
  } catch (e) {}
  ytl.lock = function (on) { pauseLock = !!on && !!cfg.bg; };

  // ------------------------------------------------------------------ 3. MediaSession hook
  var handlers = {};
  try {
    if (navigator.mediaSession && navigator.mediaSession.setActionHandler) {
      var ms = navigator.mediaSession;
      var origSet = ms.setActionHandler.bind(ms);
      ms.setActionHandler = function (action, fn) {
        handlers[action] = fn;
        try { return origSet(action, fn); } catch (e) {}
      };
    } else {
      var stub = {
        metadata: null,
        playbackState: 'none',
        setActionHandler: function (action, fn) { handlers[action] = fn; },
        setPositionState: function () {},
        setMicrophoneActive: function () {},
        setCameraActive: function () {}
      };
      Object.defineProperty(navigator, 'mediaSession', { configurable: true, value: stub });
      if (!window.MediaMetadata) {
        window.MediaMetadata = function (init) {
          init = init || {};
          this.title = init.title || '';
          this.artist = init.artist || '';
          this.album = init.album || '';
          this.artwork = init.artwork || [];
        };
      }
    }
  } catch (e) {}

  // ------------------------------------------------------------------ helpers
  function player() { return document.getElementById('movie_player') || document.querySelector('.html5-video-player'); }
  function video() {
    return document.querySelector('#movie_player video') ||
      document.querySelector('.html5-video-player video') ||
      document.querySelector('video');
  }
  function isAd() {
    var p = player();
    return !!(p && p.classList && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting')));
  }
  function urlVideoId() {
    try {
      var u = new URL(location.href);
      var v = u.searchParams.get('v');
      if (v) return v;
      var m = u.pathname.match(/^\/(?:shorts|live)\/([\w-]{6,})/);
      return m ? m[1] : '';
    } catch (e) { return ''; }
  }
  function clickAll(selector) {
    var els = document.querySelectorAll(selector);
    for (var i = 0; i < els.length; i++) { try { els[i].click(); } catch (e) {} }
    return els.length;
  }

  // ------------------------------------------------------------------ 4. CSS + ad skipper
  var CSS = '';
  if (cfg.adblock) {
    CSS += [
      'ad-slot-renderer', 'ytm-ad-slot-renderer', 'ytd-ad-slot-renderer',
      'ytm-promoted-sparkles-web-renderer', 'ytm-promoted-sparkles-text-search-renderer',
      'ytm-promoted-video-renderer', 'ytm-companion-ad-renderer', 'ytm-companion-slot',
      'ytm-in-feed-ad-layout-renderer', 'ytm-display-ad-renderer', 'ytm-banner-promo-renderer',
      'ytm-statement-banner-renderer', 'ytm-mealbar-promo-renderer', 'ytm-paid-content-overlay-renderer',
      'ytm-brand-video-singleton-renderer', 'ytm-engagement-panel-section-list-renderer[target-id="engagement-panel-ads"]',
      'ytm-rich-item-renderer:has(ad-slot-renderer)', 'ytm-rich-item-renderer:has(ytm-ad-slot-renderer)',
      'ytm-item-section-renderer:has(ad-slot-renderer)', 'ytm-reel-item-renderer:has(.ad-badge)',
      '.ytp-ad-overlay-container', '.ytp-ad-text-overlay', '.ytp-ad-image-overlay', '.ytp-ad-message-container',
      '#player-ads', '.ad-container', '.ad-div', '.masthead-ad', 'ytm-single-column-watch-next-results-renderer ytm-ad-slot-renderer'
    ].join(',') + '{display:none!important}\n';
  }
  // Nút / popup "Open App", "Get the best experience" (mời cài app YouTube chính chủ)
  CSS += 'ytm-button-renderer:has(> a[href^="intent:"]),a[href^="intent:"],ytm-upsell-dialog-renderer,' +
    'ytm-mealbar-promo-renderer,ytm-open-app-promo-renderer,.open-app-button{display:none!important}\n';
  CSS += 'html.ytl-pip,html.ytl-pip body{overflow:hidden!important;background:#000!important}' +
    'html.ytl-pip body *{visibility:hidden!important}' +
    'html.ytl-pip video{visibility:visible!important;position:fixed!important;top:0!important;left:0!important;' +
    'width:100vw!important;height:100vh!important;object-fit:contain!important;z-index:2147483647!important;' +
    'background:#000!important;transform:none!important;margin:0!important}';

  function ensureStyle() {
    if (document.getElementById('ytl-style')) return;
    var root = document.head || document.documentElement;
    if (!root) return;
    var s = document.createElement('style');
    s.id = 'ytl-style';
    s.textContent = CSS;
    root.appendChild(s);
  }
  ensureStyle();
  document.addEventListener('DOMContentLoaded', ensureStyle);

  var SKIP_SEL = '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,' +
    '.ytp-ad-skip-button-container button,.ytm-ad-skip-button,button[class*="skip-button"],.ytp-ad-overlay-close-button';
  var DIALOG_SEL = '[role="dialog"],[role="alertdialog"],ytm-bottom-sheet-container,bottom-sheet-container,' +
    'bottom-sheet-layout,.dialog-container,ytm-dialog,tp-yt-paper-dialog,ytm-popup-container';
  /** Đóng các dialog/bottom-sheet có chứa link intent:// (mời mở app YouTube). */
  function killUpsell() {
    var links = document.querySelectorAll('a[href^="intent:"]');
    for (var i = 0; i < links.length; i++) {
      var dlg = links[i].closest(DIALOG_SEL);
      if (!dlg || dlg.dataset.ytlKilled) continue;
      dlg.dataset.ytlKilled = '1';
      var close = dlg.querySelector('button[aria-label*="lose" i],button[aria-label*="óng" i],button[aria-label*="ismiss" i],.close-button,.dialog-close');
      if (close) { try { close.click(); } catch (e) {} }
      else dlg.style.setProperty('display', 'none', 'important');
    }
  }

  var inAd = false, savedMuted = false, savedRate = 1;
  function adTick() {
    ensureStyle();
    killUpsell();
    if (!cfg.adblock) return;
    var v = video();
    if (!v) return;
    if (isAd()) {
      if (!inAd) { inAd = true; savedMuted = v.muted; savedRate = v.playbackRate || 1; }
      v.muted = true;
      try { v.playbackRate = 16; } catch (e) {}
      try { if (isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.2) v.currentTime = v.duration - 0.1; } catch (e) {}
      clickAll(SKIP_SEL);
    } else if (inAd) {
      inAd = false;
      v.muted = savedMuted;
      try { v.playbackRate = savedRate > 2 ? 1 : savedRate; } catch (e) {}
    }
  }
  setInterval(adTick, 250);

  // ------------------------------------------------------------------ 6. SponsorBlock
  var segments = [], segId = '';
  ytl.setSegments = function (id, segs) { segId = id; segments = Array.isArray(segs) ? segs : []; };
  function sponsorSkip(v) {
    if (!cfg.sb || !segments.length || isAd() || segId !== currentId()) return;
    var t = v.currentTime;
    for (var i = 0; i < segments.length; i++) {
      var s = segments[i];
      if (t >= s[0] && t < s[1] - 0.3) {
        v.currentTime = s[1];
        break;
      }
    }
  }

  // ------------------------------------------------------------------ 5. State bridge
  var lastId = '', lastSent = 0, lastJson = '';
  function currentId() {
    var id = urlVideoId();
    if (id) return id;
    // Đang phát ở miniplayer trong khi URL đã sang trang khác → giữ id cũ
    var v = video();
    if (v && v.currentSrc && !v.paused) return lastId;
    return '';
  }
  function meta() {
    var t = '', a = '', art = '';
    try {
      var md = navigator.mediaSession && navigator.mediaSession.metadata;
      if (md) {
        t = md.title || '';
        a = md.artist || '';
        if (md.artwork && md.artwork.length) art = md.artwork[md.artwork.length - 1].src || '';
      }
    } catch (e) {}
    if (!t) t = (document.title || '').replace(/\s*-\s*YouTube\s*$/, '');
    return { t: t, a: a, art: art };
  }
  function report(force) {
    var bridge = A();
    if (!bridge) return;
    var now = Date.now();
    if (!force && now - lastSent < 1000) return;
    var v = video();
    var id = currentId();
    if (id !== lastId) {
      lastId = id;
      segments = [];
      if (id) { try { bridge.onVideo(id); } catch (e) {} }
    }
    var m = meta();
    var state = {
      id: id,
      playing: !!(v && !v.paused && !v.ended),
      pos: v ? Math.floor(v.currentTime * 1000) : 0,
      dur: v && isFinite(v.duration) ? Math.floor(v.duration * 1000) : 0,
      rate: v ? (inAd ? savedRate : v.playbackRate) : 1,
      title: m.t,
      artist: m.a,
      art: m.art,
      ad: isAd(),
      ended: !!(v && v.ended)
    };
    var json = JSON.stringify(state);
    if (!force && json === lastJson) return;
    lastSent = now;
    lastJson = json;
    try { bridge.onState(json); } catch (e) {}
  }
  ytl.report = function () { report(true); };

  ['play', 'playing', 'pause', 'ended', 'loadedmetadata', 'durationchange', 'seeked', 'ratechange', 'emptied'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (e.target && e.target.tagName === 'VIDEO') report(true);
    }, true);
  });
  document.addEventListener('timeupdate', function (e) {
    if (e.target && e.target.tagName === 'VIDEO') {
      sponsorSkip(e.target);
      report(false);
    }
  }, true);
  ['yt-navigate-finish', 'state-navigateend', 'popstate'].forEach(function (ev) {
    window.addEventListener(ev, function () { setTimeout(function () { report(true); }, 600); });
  });
  setInterval(function () { report(false); }, 5000);

  // ------------------------------------------------------------------ commands from Android
  ytl.play = function () {
    var p = player();
    if (p && typeof p.playVideo === 'function') { try { p.playVideo(); return; } catch (e) {} }
    var v = video();
    if (v) { var r = v.play(); if (r && r.catch) r.catch(function () {}); }
  };
  ytl.pause = function () {
    allowPause = true;
    try {
      var p = player();
      if (p && typeof p.pauseVideo === 'function') { try { p.pauseVideo(); } catch (e) {} }
      var v = video();
      if (v && !v.paused) v.pause();
    } finally {
      allowPause = false;
    }
  };
  ytl.seek = function (ms) {
    var v = video();
    if (v) v.currentTime = Math.max(0, ms / 1000);
  };
  ytl.next = function () {
    if (handlers.nexttrack) { try { handlers.nexttrack({ action: 'nexttrack' }); return; } catch (e) {} }
    if (clickAll('.ytp-next-button')) return;
    var link = document.querySelector('ytm-single-column-watch-next-results-renderer a[href*="/watch?v="], ytm-video-with-context-renderer a[href*="/watch?v="]');
    if (link) link.click();
  };
  ytl.prev = function () {
    if (handlers.previoustrack) { try { handlers.previoustrack({ action: 'previoustrack' }); return; } catch (e) {} }
    history.back();
  };
  ytl.pip = function (on) {
    var r = document.documentElement;
    if (r) r.classList.toggle('ytl-pip', !!on);
  };
})();
