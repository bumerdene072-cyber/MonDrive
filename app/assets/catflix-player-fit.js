// Parked-video display compatibility only. No playback, network, or access-control changes.
(function () {
  'use strict';
  if (location.protocol !== 'https:' || !/(^|\.)catflix\.mov$/i.test(location.hostname)
      || window.__mondriveCatflixPlayerInfo) return;
  var target = null, active = false, savedMeta = null, savedContent = null, scheduled = false;
  var viewport = 'width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no';
  var attr = 'data-mondrive-player-fit', scaleAttr = 'data-mondrive-player-scale';
  function isWatch() {
    return /(?:^|\/)(?:watch|play|player|stream)(?:\/|$)/i.test(location.pathname);
  }
  function full() { return document.fullscreenElement || document.webkitFullscreenElement; }
  function visible(el) {
    var r = el.getBoundingClientRect(), st = getComputedStyle(el);
    return r.width >= 96 && r.height >= 54 && st.display !== 'none' &&
      st.visibility !== 'hidden' && r.bottom > 0 && r.right > 0 &&
      r.top < innerHeight && r.left < innerWidth;
  }
  function candidate() {
    var nodes = document.querySelectorAll('video,iframe'), best = null, area = 0, fs = full();
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!visible(el)) continue;
      var inFull = fs && (fs === el || fs.contains(el));
      if (el.tagName === 'VIDEO') {
        var real = el.readyState >= 1 && !el.paused && !el.ended;
        if (!inFull && !isWatch() && el.muted && el.loop && !el.controls) continue;
        if (!inFull && !real && !(el === target && !el.ended) &&
            !(isWatch() && el.controls)) continue;
      } else {
        // Only actual player frames; never resize adverts, sign-in or other frames.
        var playerFrame = el.hasAttribute('allowfullscreen') ||
          /(?:^|[; ])fullscreen(?:[; ]|$)/i.test(el.getAttribute('allow') || '');
        if (!inFull && !(playerFrame && isWatch())) continue;
      }
      var r = el.getBoundingClientRect(), a = r.width * r.height;
      if (inFull) a += 1e9;
      if (a > area) { best = el; area = a; }
    }
    return best;
  }
  var css = document.createElement('style');
  var nonceStyle = document.querySelector('style[nonce]');
  if (nonceStyle && nonceStyle.nonce) css.nonce = nonceStyle.nonce;
  css.textContent =
    'video[' + attr + ']{object-fit:contain!important;object-position:center!important;' +
    'width:100%!important;height:100%!important;max-width:100vw!important;max-height:100vh!important;' +
    'box-sizing:border-box!important;background-color:#000!important}' +
    'video[' + scaleAttr + ']{transform:none!important}' +
    'iframe[' + attr + ']{width:100%!important;max-width:100vw!important;' +
    'height:var(--mondrive-fit-frame-height)!important;max-height:100vh!important;' +
    'box-sizing:border-box!important;align-self:center!important;background-color:#000!important}';
  document.head.appendChild(css);
  function clearTarget() {
    if (!target) return;
    target.removeAttribute(attr);
    target.removeAttribute(scaleAttr);
    target.style.removeProperty('--mondrive-fit-frame-height');
    target = null;
  }
  function lockViewport() {
    var meta = document.querySelector('meta[name=viewport]');
    if (!active) {
      savedMeta = meta;
      savedContent = meta && meta.getAttribute('content');
      active = window.__mondriveCatflixPlayerActive = true;
    }
    if (!meta) {
      meta = document.createElement('meta'); meta.name = 'viewport';
      document.head.appendChild(meta);
    }
    if (meta.content !== viewport) meta.content = viewport;
  }
  function restoreViewport() {
    if (!active) return;
    active = window.__mondriveCatflixPlayerActive = false;
    var meta = document.querySelector('meta[name=viewport]');
    if (meta) {
      if (savedMeta && savedContent !== null) meta.content = savedContent;
      else if (savedMeta) meta.removeAttribute('content');
      else meta.remove();
    }
    savedMeta = savedContent = null;
    if (window.__mondriveCatflixRestoreViewport) window.__mondriveCatflixRestoreViewport();
  }
  function scan() {
    scheduled = false;
    var next = candidate();
    if (!next) { clearTarget(); restoreViewport(); return; }
    lockViewport();
    if (next !== target) { clearTarget(); target = next; target.setAttribute(attr, '1'); }
    if (target.tagName === 'VIDEO') {
      // Remove an actual pure zoom transform, but preserve positioning/rotation.
      var m = /^matrix\(([^)]+)\)$/.exec(getComputedStyle(target).transform);
      if (m) {
        var n = m[1].split(',').map(Number);
        if (n.length === 6 && n[0] > 1.01 && n[3] > 1.01 &&
            Math.abs(n[1])+Math.abs(n[2])+Math.abs(n[4])+Math.abs(n[5]) < 0.01)
          target.setAttribute(scaleAttr, '1');
      }
    } else {
      // Embedded player: size the frame itself, never access a cross-origin document.
      var parent = target.parentElement, w = Math.min(innerWidth, parent ? parent.clientWidth || innerWidth : innerWidth);
      var h = Math.max(1, Math.floor(Math.min(innerHeight, w * 9 / 16)));
      if (target.style.getPropertyValue('--mondrive-fit-frame-height') !== h + 'px')
        target.style.setProperty('--mondrive-fit-frame-height', h + 'px');
    }
  }
  function schedule() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(scan, 50);
  }
  window.__mondriveCatflixPlayerInfo = function () {
    return {active: active, scale: window.visualViewport ? window.visualViewport.scale : 1};
  };
  ['play','playing','loadedmetadata','ended','emptied','fullscreenchange','webkitfullscreenchange'].forEach(function (e) {
    document.addEventListener(e, schedule, true);
  });
  window.addEventListener('resize', schedule);
  window.addEventListener('popstate', schedule);
  setInterval(scan, 750);
  scan();
})();
