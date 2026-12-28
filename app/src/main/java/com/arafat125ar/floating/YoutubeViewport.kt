package com.arafat125ar.floating

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * YouTube CSS viewport floor without expanding the WebView or applying a View transform.
 *
 * The WebView stays at the real content height (and is width-capped to 0.95x height by
 * BrowserController on wide windows so the CSS viewport is always portrait) with scaleX/scaleY =
 * 1. To keep the page's CSS viewport at/above the 420/450 height floor we update the page's meta
 * viewport width and scale (in CSS px). Chromium then resolves the page scale and layout viewport
 * natively, so the page sees a 420+ CSS height while the rendered surface is the small window
 * itself.
 *
 * Why the floor is maintained inside the renderer: the page-side capture resize listener runs
 * before YouTube's own resize listeners. When the native window shrinks, Chromium may briefly
 * expose a below-floor CSS viewport before the new meta viewport is applied; the capture listener
 * updates the meta viewport and stops that below-floor resize event from reaching YouTube, then
 * lets the follow-up resize event through once the floor is active again. Keeping the calculation
 * in the document-start script also means resizing does not queue a JS IPC call for every drag
 * step.
 *
 * The original meta content is remembered per element and restored as soon as the floor
 * disengages (or during native video fullscreen). The MutationObserver watches only <head> for
 * viewport meta changes so YouTube's frequent DOM updates cannot cause extra relayouts.
 *
 * The same script also guards YouTube's own "small window means picture-in-picture" check by
 * reporting virtual window.outerWidth/outerHeight values large enough to stay above its ratio;
 * otherwise a small floating window gets paused on timeupdate. Real values are returned during
 * video fullscreen so fullscreen sizing stays untouched.
 */
object YoutubeViewport {
    const val MIN_CSS_HEIGHT = 420
    const val HOLD_CSS_HEIGHT = 450

    private val ORIGINS = setOf(
        "https://youtube.com",
        "https://*.youtube.com"
    )

    /**
     * Defines window.__floatingYoutubeViewport (idempotent). While inactive the page's own
     * viewport meta is left untouched; while active all viewport metas are kept on the same
     * floor so a later YouTube meta insert cannot silently win.
     */
    private val API_BODY = """
        var existing = window.__floatingYoutubeViewport;
        if (!existing) {
          var api = {};
          api.enabled = true;
          api.minH = 420;
          api.holdH = 450;
          api.minW = 0;
          api.holdW = 0;
          api.engaged = false;
          api.target = 0;
          api.scale = 1;
          api.created = null;
          api.obs = null;
          api.obsHead = null;
          api.headWatch = null;
          api.applying = false;
          api.syncing = false;
          api.timer = null;
          api.lastW = 0;
          api.lastH = 0;
          api.pipGuard = false;
          api.pipGuardEnabled = true;
          api.rawOuterW = null;
          api.rawOuterH = null;

          /*
           * YouTube's resize handler (base.js) marks the player as picture-in-picture when the
           * window's outer area is a small fraction of the screen area (0.30 in the current
           * experiment config, 0.33 as the code default):
           *   outerWidth*outerHeight / max(screen.width*screen.height, outer area) < ratio
           * It then calls pauseVideo() from its timeupdate handler unless the video is
           * backgroundable. A small floating window always hits that ratio, so report a
           * virtual outer size large enough (0.40 ratio) to stay safely above it. Values are
           * real during video fullscreen so YouTube's Android fullscreen sizing is unaffected.
           */
          api.readOuter = function() {
            var w = 0;
            var h = 0;
            try {
              if (api.rawOuterW) w = Number(api.rawOuterW.call(window));
            } catch (e) {}
            try {
              if (api.rawOuterH) h = Number(api.rawOuterH.call(window));
            } catch (e) {}
            if (!(w > 0)) {
              try { w = Number(window.innerWidth) || 0; } catch (e) {}
            }
            if (!(h > 0)) {
              try { h = Number(window.innerHeight) || 0; } catch (e) {}
            }
            return { w: w, h: h };
          };

          api.virtualOuter = function() {
            var raw = api.readOuter();
            if (!api.pipGuardEnabled) return raw;
            try {
              if (document.fullscreenElement || document.webkitFullscreenElement) return raw;
            } catch (e) {}
            try {
              var sw = Number(window.screen && window.screen.width) || 0;
              var sh = Number(window.screen && window.screen.height) || 0;
              if (sw > 0 && sh > 0 && raw.w > 0 && raw.h > 0) {
                var need = 0.40 * sw * sh;
                var area = raw.w * raw.h;
                if (area < need) {
                  var f = Math.sqrt(need / area);
                  return { w: Math.ceil(raw.w * f), h: Math.ceil(raw.h * f) };
                }
              }
            } catch (e) {}
            return raw;
          };

          api.captureOuterGetter = function(name) {
            try {
              var d = Object.getOwnPropertyDescriptor(window, name);
              if (d && typeof d.get === 'function') return d.get;
              if (d && 'value' in d) {
                var ownValue = d.value;
                return function() { return ownValue; };
              }
            } catch (e) {}
            try {
              var proto = window.Window && window.Window.prototype;
              if (!proto) {
                try { proto = Object.getPrototypeOf(window); } catch (e) {}
              }
              if (proto) {
                var pd = Object.getOwnPropertyDescriptor(proto, name);
                if (pd && typeof pd.get === 'function') return pd.get;
                if (pd && 'value' in pd) {
                  var protoValue = pd.value;
                  return function() { return protoValue; };
                }
              }
            } catch (e) {}
            return null;
          };

          api.installPipGuard = function() {
            if (api.pipGuard) return;
            api.pipGuard = true;
            try {
              api.rawOuterW = api.captureOuterGetter('outerWidth');
              api.rawOuterH = api.captureOuterGetter('outerHeight');
            } catch (e) {}
            function defineOuter(name, isWidth, fallback) {
              var getter = function() {
                try {
                  var v = api.virtualOuter();
                  return isWidth ? v.w : v.h;
                } catch (e) {
                  try { return fallback ? fallback.call(window) : 0; } catch (e2) { return 0; }
                }
              };
              try {
                Object.defineProperty(window, name, {
                  configurable: true,
                  enumerable: true,
                  get: getter
                });
                return true;
              } catch (e) {
                try {
                  var proto = window.Window && window.Window.prototype;
                  if (proto) {
                    Object.defineProperty(proto, name, {
                      configurable: true,
                      enumerable: true,
                      get: getter
                    });
                    return true;
                  }
                } catch (e2) {}
                return false;
              }
            }
            defineOuter('outerWidth', true, api.rawOuterW);
            defineOuter('outerHeight', false, api.rawOuterH);
          };

          api.isViewportMeta = function(el) {
            return !!el && el.nodeType === 1 && el.tagName === 'META' &&
              String(el.getAttribute('name') || '').toLowerCase() === 'viewport';
          };

          api.query = function() {
            try {
              var list = document.querySelectorAll('meta[name="viewport"]');
              var out = [];
              for (var i = 0; i < list.length; i++) {
                if (list[i] !== api.created) out.push(list[i]);
              }
              return out;
            } catch (e) { return []; }
          };

          api.detachObserver = function() {
            try {
              if (api.obs) api.obs.disconnect();
            } catch (e) {}
            api.obs = null;
            api.obsHead = null;
          };

          api.watchForHead = function() {
            try {
              if (document.head || api.headWatch) return;
              var root = document.documentElement || document;
              if (!root) return;
              api.headWatch = new MutationObserver(function() {
                if (document.head) {
                  try { api.headWatch.disconnect(); } catch (e) {}
                  api.headWatch = null;
                  api.onReady();
                }
              });
              api.headWatch.observe(root, { childList: true, subtree: true });
            } catch (e) {}
          };

          api.observe = function() {
            try {
              var head = document.head;
              if (!head) {
                api.watchForHead();
                return;
              }
              if (api.obs && api.obsHead === head) return;
              api.detachObserver();
              api.obsHead = head;
              api.obs = new MutationObserver(function(mutations) {
                if (api.applying) return;
                var relevant = false;
                try {
                  for (var i = 0; i < mutations.length && !relevant; i++) {
                    var mut = mutations[i];
                    if (mut.target === api.created) continue;
                    if (mut.type === 'attributes') {
                      var target = mut.target;
                      if (!api.isViewportMeta(target)) continue;
                      if (mut.attributeName === 'content') {
                        try {
                          if (typeof target.__floatingOwn !== 'undefined' &&
                              target.__floatingOwn === target.getAttribute('content')) {
                            continue;
                          }
                        } catch (e) {}
                      }
                      relevant = true;
                    } else if (mut.type === 'childList') {
                      var added = mut.addedNodes || [];
                      for (var j = 0; j < added.length; j++) {
                        var n = added[j];
                        if (!n || n.nodeType !== 1) continue;
                        if (n === api.created || n.__floatingCreated) continue;
                        if (api.isViewportMeta(n) ||
                            (n.querySelector && n.querySelector('meta[name="viewport"]'))) {
                          relevant = true;
                          break;
                        }
                      }
                      if (relevant) break;
                      var removed = mut.removedNodes || [];
                      for (var k = 0; k < removed.length; k++) {
                        var r = removed[k];
                        if (!r || r.nodeType !== 1) continue;
                        if (r === api.created || r.__floatingCreated) continue;
                        if (api.isViewportMeta(r) ||
                            (r.querySelector && r.querySelector('meta[name="viewport"]'))) {
                          relevant = true;
                          break;
                        }
                      }
                    }
                  }
                } catch (e) {}
                if (relevant) api.write();
              });
              api.obs.observe(head, {
                childList: true,
                subtree: true,
                attributes: true,
                attributeFilter: ['content', 'name']
              });
            } catch (e) {}
          };

          api.stamp = function(m) {
            try {
              if (typeof m.__floatingOrig === 'undefined') {
                m.__floatingHadOrig = m.hasAttribute('content');
                m.__floatingOrig = m.getAttribute('content');
              }
            } catch (e) {}
          };

          api.compose = function(orig, targetWidth, scale) {
            var parts = [];
            if (orig) {
              var tokens = String(orig).split(/[;,]/);
              for (var i = 0; i < tokens.length; i++) {
                var token = tokens[i].trim();
                if (!token) continue;
                var key = token.split('=')[0].trim().toLowerCase();
                if (key === 'width' || key === 'initial-scale' || key === 'minimum-scale') continue;
                parts.push(token);
              }
            }
            var s = String(scale);
            parts.unshift('width=' + Math.round(targetWidth));
            parts.push('initial-scale=' + s);
            parts.push('minimum-scale=' + s);
            return parts.join(', ');
          };

          api.write = function() {
            var changed = false;
            try {
              var head = document.head;
              if (!head) {
                api.watchForHead();
                return false;
              }
              api.observe();
              var metas = api.query();
              if (api.target > 0 && api.scale > 0) {
                if (metas.length === 0) {
                  var created = api.created;
                  if (!created || !created.parentNode) {
                    created = document.createElement('meta');
                    created.setAttribute('name', 'viewport');
                    try { created.__floatingCreated = true; } catch (e) {}
                    head.appendChild(created);
                    api.created = created;
                    changed = true;
                  }
                  var createdDesired = api.compose(null, api.target, api.scale);
                  if (created.getAttribute('content') !== createdDesired) {
                    try { created.__floatingOwn = createdDesired; } catch (e) {}
                    api.applying = true;
                    try {
                      created.setAttribute('content', createdDesired);
                    } finally {
                      api.applying = false;
                    }
                    changed = true;
                  }
                  return changed;
                }
                if (api.created) {
                  try {
                    if (api.created.parentNode) api.created.parentNode.removeChild(api.created);
                  } catch (e) {}
                  api.created = null;
                  changed = true;
                }
                api.applying = true;
                try {
                  for (var i = 0; i < metas.length; i++) {
                    var m = metas[i];
                    api.stamp(m);
                    var desired = api.compose(m.__floatingOrig, api.target, api.scale);
                    if (m.getAttribute('content') !== desired) {
                      try { m.__floatingOwn = desired; } catch (e) {}
                      m.setAttribute('content', desired);
                      changed = true;
                    }
                  }
                } finally {
                  api.applying = false;
                }
              } else {
                api.applying = true;
                try {
                  if (api.created) {
                    try {
                      if (api.created.parentNode) api.created.parentNode.removeChild(api.created);
                    } catch (e) {}
                    api.created = null;
                    changed = true;
                  }
                  var all = [];
                  try {
                    var raw = document.querySelectorAll('meta[name="viewport"]');
                    for (var j = 0; j < raw.length; j++) all.push(raw[j]);
                  } catch (e) {}
                  for (var k = 0; k < all.length; k++) {
                    var el = all[k];
                    if (typeof el.__floatingOrig === 'undefined') continue;
                    try {
                      var restored = el.__floatingHadOrig ? el.__floatingOrig : null;
                      try { el.__floatingOwn = restored; } catch (e) {}
                      if (el.__floatingHadOrig) {
                        if (el.getAttribute('content') !== el.__floatingOrig) {
                          el.setAttribute('content', el.__floatingOrig);
                          changed = true;
                        }
                      } else if (el.hasAttribute('content')) {
                        el.removeAttribute('content');
                        changed = true;
                      }
                    } catch (e) {}
                    try {
                      delete el.__floatingOrig;
                      delete el.__floatingHadOrig;
                    } catch (e) {}
                  }
                } finally {
                  api.applying = false;
                }
              }
            } catch (e) {}
            return changed;
          };

          api.nativeSize = function() {
            try {
              var vv = window.visualViewport;
              if (vv && vv.scale > 0 && vv.width > 0 && vv.height > 0) {
                var s = vv.scale;
                return { w: vv.width * s, h: vv.height * s };
              }
            } catch (e) {}
            try {
              var s2 = api.scale > 0 ? api.scale : 1;
              return {
                w: (window.innerWidth || document.documentElement.clientWidth || 0) * s2,
                h: (window.innerHeight || document.documentElement.clientHeight || 0) * s2
              };
            } catch (e) {
              return { w: 0, h: 0 };
            }
          };

          api.report = function(w, h) {
            try {
              if (w > 0 && h > 0) {
                api.lastW = w;
                api.lastH = h;
              }
              clearTimeout(api.timer);
              api.timer = setTimeout(function() {
                try {
                  var b = window.__floatingDiagLog;
                  if (b && b.event) {
                    var m = null;
                    try {
                      var list = document.querySelectorAll('meta[name="viewport"]');
                      if (list.length) m = list[list.length - 1];
                    } catch (e) {}
                    var vv = '?';
                    try {
                      if (window.visualViewport) vv = window.visualViewport.scale.toFixed(3);
                    } catch (e) {}
                    var rawOuter = { w: 0, h: 0 };
                    var virtOuter = { w: 0, h: 0 };
                    var scr = { w: 0, h: 0 };
                    try { rawOuter = api.readOuter(); } catch (e) {}
                    try { virtOuter = api.virtualOuter(); } catch (e) {}
                    try {
                      scr.w = window.screen.width;
                      scr.h = window.screen.height;
                    } catch (e) {}
                    b.event('[viewport] apply target=' + api.target +
                      ' scale=' + api.scale +
                      ' engaged=' + api.engaged +
                      ' native=' + Math.round(api.lastW) + 'x' + Math.round(api.lastH) +
                      ' meta=' + (m ? m.getAttribute('content') : 'none') +
                      ' inner=' + window.innerWidth + 'x' + window.innerHeight +
                      ' vv=' + vv +
                      ' outer=' + Math.round(rawOuter.w) + 'x' + Math.round(rawOuter.h) +
                      ' virtualOuter=' + Math.round(virtOuter.w) + 'x' + Math.round(virtOuter.h) +
                      ' screen=' + scr.w + 'x' + scr.h);
                  }
                } catch (e) {}
              }, 250);
            } catch (e) {}
          };

          api.belowFloor = function() {
            var needH = api.engaged ? (api.holdH > 0 ? api.holdH : api.minH) : api.minH;
            var needW = api.engaged ? (api.holdW > 0 ? api.holdW : api.minW) : api.minW;
            var nowH = window.innerHeight || 0;
            var nowW = window.innerWidth || 0;
            return (needH > 0 && nowH < needH - 0.5) ||
              (needW > 0 && nowW < needW - 0.5);
          };

          api.applySize = function(w, h) {
            if (!(w > 0 && h > 0)) return;
            api.lastW = w;
            api.lastH = h;
            if (!api.enabled) {
              var wasActive = api.engaged || api.target > 0 || api.created;
              if (!wasActive) return;
              api.engaged = false;
              api.target = 0;
              api.scale = 1;
              api.write();
              api.report(w, h);
              return;
            }
            var was = api.engaged;
            var engage = (api.minH > 0 && h < api.minH) ||
              (api.minW > 0 && w < api.minW);
            var stay = (api.holdH > 0 && h < api.holdH) ||
              (api.holdW > 0 && w < api.holdW);
            var engaged = was ? stay : engage;
            if (!engaged) {
              var hadMeta = was || api.target > 0 || api.created;
              api.engaged = false;
              api.target = 0;
              api.scale = 1;
              if (hadMeta) {
                api.write();
                api.report(w, h);
              }
              return;
            }
            var floorH = api.holdH > 0 ? api.holdH : api.minH;
            var floorW = api.holdW > 0 ? api.holdW : api.minW;
            var hScale = floorH > 0 && h < floorH ? Math.min(1, h / floorH) : 1;
            var wScale = floorW > 0 && w < floorW ? Math.min(1, w / floorW) : 1;
            var scale = Math.min(hScale, wScale);
            scale = Math.max(0.2, Math.min(1, scale));
            var targetW = Math.max(1, Math.ceil(w / scale));
            api.engaged = true;
            if (api.target === targetW && Math.abs(api.scale - scale) < 0.0001) return;
            api.target = targetW;
            api.scale = scale;
            api.write();
            api.report(w, h);
          };

          api.sync = function() {
            if (api.syncing) return;
            api.syncing = true;
            try {
              var sz = api.nativeSize();
              api.applySize(sz.w, sz.h);
            } catch (e) {
            } finally {
              api.syncing = false;
            }
          };

          api.configure = function(enabled, minH, holdH, pipGuard) {
            var prevGuard = api.pipGuardEnabled;
            api.enabled = !!enabled;
            api.pipGuardEnabled = (typeof pipGuard === 'undefined') ? true : !!pipGuard;
            minH = Number(minH);
            holdH = Number(holdH);
            if (isFinite(minH) && minH > 0) api.minH = minH;
            if (isFinite(holdH) && holdH > 0) api.holdH = holdH;
            api.sync();
            api.write();
            if (!prevGuard && api.pipGuardEnabled) {
              // Fullscreen exit can happen without a resize. Re-run YouTube's resize listener
              // with the guard active so any fullscreen-time PiP state is cleared.
              try { window.dispatchEvent(new Event('resize')); } catch (e) {}
            }
          };

          api.wasBelowFloor = function() {
            var needH = api.engaged ? (api.holdH > 0 ? api.holdH : api.minH) : api.minH;
            var needW = api.engaged ? (api.holdW > 0 ? api.holdW : api.minW) : api.minW;
            var nowH = window.innerHeight || 0;
            var nowW = window.innerWidth || 0;
            return (needH > 0 && nowH < needH - 0.5) ||
              (needW > 0 && nowW < needW - 0.5);
          };

          api.onResize = function(ev) {
            // Check the size BEFORE syncing: applying the viewport meta can update
            // window.innerHeight synchronously in some Chromium paths, but the resize that
            // carried the sub-floor size must still be hidden from the page. The follow-up
            // resize emitted after the meta takes effect has the floored size and is allowed.
            var belowBefore = false;
            try { belowBefore = api.wasBelowFloor(); } catch (e) {}
            try { api.sync(); } catch (e) {}
            try {
              if (ev && (belowBefore || api.belowFloor())) {
                ev.stopImmediatePropagation();
                ev.cancelBubble = true;
              }
            } catch (e) {}
          };

          api.onViewportEvent = function() {
            try { api.sync(); } catch (e) {}
          };

          api.onReady = function() {
            try {
              api.observe();
              api.sync();
              api.write();
            } catch (e) {}
          };

          window.__floatingYoutubeViewport = api;

          api.installPipGuard();

          try {
            window.addEventListener('resize', api.onResize, true);
            window.addEventListener('orientationchange', api.onViewportEvent, true);
            window.addEventListener('pageshow', api.onViewportEvent, true);
            if (window.visualViewport) {
              window.visualViewport.addEventListener('resize', api.onResize, true);
            }
          } catch (e) {}

          try {
            if (document.readyState === 'loading') {
              document.addEventListener('DOMContentLoaded', api.onReady, true);
            }
          } catch (e) {}
          try {
            window.addEventListener('load', api.onReady, true);
          } catch (e) {}

          api.onReady();
        }
    """.trimIndent()

    private val DOCUMENT_START_JS =
        "(function(){try{if(window.top!==window)return;" + API_BODY + "}catch(e){}})()"

    fun install(wv: WebView) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                DiagLog.event("viewport", "DOCUMENT_START_SCRIPT unsupported; injection at page commit only")
                return
            }
            WebViewCompat.addDocumentStartJavaScript(wv, DOCUMENT_START_JS, ORIGINS)
            DiagLog.event("viewport", "document-start viewport script installed")
        } catch (t: Throwable) {
            DiagLog.event("viewport", "document-start viewport install failed: ${t.message}")
            CrashLogger.log(wv.context, "YoutubeViewport.install", t)
        }
    }

    /**
     * Enables/disables the floor for the current document and re-syncs it. Per-resize updates
     * are handled inside the page by the capture resize listener, so this is only called on
     * page lifecycle changes, tab switches, fullscreen changes and settings refreshes.
     */
    fun configure(
        wv: WebView,
        enabled: Boolean,
        minCssHeight: Int = MIN_CSS_HEIGHT,
        holdCssHeight: Int = HOLD_CSS_HEIGHT,
        pipGuard: Boolean = true
    ) {
        try {
            val args = "${if (enabled) 1 else 0},$minCssHeight,$holdCssHeight,${if (pipGuard) 1 else 0}"
            val fast = "(function(){try{var a=window.__floatingYoutubeViewport;" +
                "if(!a)return 0;a.configure($args);return 1;}catch(e){return 0;}})()"
            wv.evaluateJavascript(fast) { result ->
                if (result == "0" || result == "null" || result == null) {
                    injectAndConfigure(wv, args)
                }
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeViewport.configure", t)
        }
    }

    private fun injectAndConfigure(wv: WebView, args: String) {
        try {
            val js = "(function(){try{" + API_BODY +
                "var a=window.__floatingYoutubeViewport;if(a)a.configure($args);" +
                "}catch(e){}})()"
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeViewport.injectAndConfigure", t)
        }
    }
}
