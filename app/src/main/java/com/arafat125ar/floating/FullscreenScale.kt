package com.arafat125ar.floating

import android.content.pm.ApplicationInfo
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Proportional scaling for the page's active fullscreen element.
 *
 * Chromium's UA stylesheet (`fullscreen.css`) sets `transform: none !important` on
 * `:not(:root):fullscreen`. Important user-agent declarations outrank author inline important
 * declarations, so writing `transform` from script can never win. The independent CSS `scale`
 * property (Chrome 104+) is not touched by that UA rule and composes with `transform: none`, so it
 * scales the whole fullscreen subtree (video frames, native/HTML controls, captions) as one unit.
 * Blink maps touch input through the same transform, so scaled buttons and seek bars stay accurate.
 *
 * The native fullscreen view remains full-size. The app's Exit/minimize overlay lives outside the
 * page and therefore stays unscaled.
 */
object FullscreenScale {
    private const val API_BODY = """
        var api = window.__floatingFullscreenScale;
        if (!api) {
          api = {};
          api.percent = 100;
          api.el = null;
          api.timers = [];
          api.lastBefore = '';
          api.lastAfter = '';

          api.isTop = function() {
            try { return window.top === window; } catch (e) { return false; }
          };

          api.fsEl = function() {
            try {
              return document.fullscreenElement || document.webkitFullscreenElement || null;
            } catch (e) { return null; }
          };

          api.tag = function(el) {
            try {
              var tag = el.tagName ? String(el.tagName).toLowerCase() : '?';
              var cls = el.getAttribute ? String(el.getAttribute('class') || '') : '';
              cls = cls.replace(/\s+/g, ' ').trim().slice(0, 80);
              return tag + (cls ? '.' + cls : '');
            } catch (e) { return '?'; }
          };

          api.rect = function(el) {
            try {
              var r = el.getBoundingClientRect();
              return Math.round(r.width) + 'x' + Math.round(r.height) +
                '@' + Math.round(r.left) + ',' + Math.round(r.top);
            } catch (e) { return '?'; }
          };

          api.resetEl = function(el) {
            if (!el) return;
            try {
              var rec = el.__floatingFsScaleSaved || null;
              if (rec) {
                if (rec.scale) {
                  el.style.setProperty('scale', rec.scale, rec.scalePriority);
                } else {
                  el.style.removeProperty('scale');
                }
                if (rec.origin) {
                  el.style.setProperty('transform-origin', rec.origin, rec.originPriority);
                } else {
                  el.style.removeProperty('transform-origin');
                }
                try { delete el.__floatingFsScaleSaved; } catch (e1) {}
              }
              el.removeAttribute('data-floating-fs-scale');
            } catch (e) {}
          };

          api.clearTimers = function() {
            try {
              for (var i = 0; i < api.timers.length; i++) clearTimeout(api.timers[i]);
            } catch (e) {}
            api.timers = [];
          };

          api.applyTo = function(el, pct) {
            if (!el) return false;
            try {
              var s = Math.max(0.6, Math.min(1, Number(pct) / 100));
              if (!isFinite(s)) s = 1;
              if (s >= 0.9995) {
                api.lastBefore = api.rect(el);
                api.resetEl(el);
                api.lastAfter = api.rect(el);
                return true;
              }
              var prev = el.getAttribute('data-floating-fs-scale');
              if (prev && prev !== String(pct)) {
                // Percentage changed while this element was already scaled: restore first so the
                // recorded "before" rect is the element's true unscaled size.
                api.resetEl(el);
              }
              if (!el.__floatingFsScaleSaved) {
                api.lastBefore = api.rect(el);
                el.__floatingFsScaleSaved = {
                  scale: el.style.getPropertyValue('scale'),
                  scalePriority: el.style.getPropertyPriority('scale'),
                  origin: el.style.getPropertyValue('transform-origin'),
                  originPriority: el.style.getPropertyPriority('transform-origin')
                };
              }
              el.style.setProperty('scale', String(s), 'important');
              el.style.setProperty('transform-origin', 'center center', 'important');
              el.setAttribute('data-floating-fs-scale', String(pct));
              api.lastAfter = api.rect(el);
              return true;
            } catch (e) { return false; }
          };

          api.diag = function(stage) {
            try {
              if (!api.isTop()) return 'top=false';
              var el = api.fsEl();
              var sup = '?';
              try {
                sup = (window.CSS && CSS.supports && CSS.supports('scale', '0.8')) ? 'yes' : 'no';
              } catch (e4) {}
              var line = 'stage=' + stage + ' pct=' + api.percent +
                ' supportsScale=' + sup;
              if (!el) {
                line += ' el=null before=' + api.lastBefore + ' after=' + api.lastAfter;
              } else {
                var cs = null;
                try { cs = window.getComputedStyle(el); } catch (e) {}
                line += ' el=' + api.tag(el);
                line += ' scale=' + (cs ? cs.getPropertyValue('scale') : '?');
                line += ' transform=' + (cs ? cs.getPropertyValue('transform') : '?');
                line += ' before=' + api.lastBefore + ' after=' + api.lastAfter;
              }
              try {
                var b = window.__floatingDiagLog;
                if (b && b.event) b.event(line);
              } catch (e3) {}
              return line;
            } catch (e) { return 'diag=false'; }
          };

          api.sync = function() {
            try {
              if (!api.isTop()) return false;
              var el = api.fsEl();
              if (api.el && api.el !== el) api.resetEl(api.el);
              api.el = null;
              if (!el) return false;
              if (Number(api.percent) >= 100) {
                api.resetEl(el);
                return true;
              }
              var ok = api.applyTo(el, api.percent);
              if (ok) api.el = el;
              return ok;
            } catch (e) { return false; }
          };

          api.apply = function(pct) {
            try {
              if (!api.isTop()) return false;
              var n = Number(pct);
              if (!isFinite(n)) n = 100;
              api.percent = Math.max(60, Math.min(100, Math.round(n)));
              api.clearTimers();
              api.sync();
              api.diag('apply');
              if (api.percent < 100) {
                var delays = [40, 120, 300, 700, 1200];
                for (var i = 0; i < delays.length; i++) {
                  (function(delay) {
                    var t = setTimeout(function() { api.sync(); }, delay);
                    api.timers.push(t);
                  })(delays[i]);
                }
                var d = setTimeout(function() { api.diag('late'); }, 300);
                api.timers.push(d);
              }
              return true;
            } catch (e) { return false; }
          };

          api.clear = function() {
            try {
              api.percent = 100;
              api.clearTimers();
              if (api.el) api.resetEl(api.el);
              api.el = null;
              var el = api.fsEl();
              if (el) api.resetEl(el);
              try {
                var all = document.querySelectorAll('[data-floating-fs-scale]');
                for (var i = 0; i < all.length; i++) api.resetEl(all[i]);
              } catch (e2) {}
            } catch (e) {}
          };

          api.onFsChange = function() {
            try {
              if (Number(api.percent) >= 100) return;
              if (!api.isTop()) return;
              api.clearTimers();
              var old = api.el;
              api.el = null;
              if (old) api.resetEl(old);
              setTimeout(function() { api.sync(); }, 0);
              setTimeout(function() { api.sync(); }, 120);
              setTimeout(function() { api.sync(); }, 400);
            } catch (e) {}
          };

          try {
            document.addEventListener('fullscreenchange', api.onFsChange, true);
            document.addEventListener('webkitfullscreenchange', api.onFsChange, true);
          } catch (e) {}
          window.__floatingFullscreenScale = api;
        }
    """

    private const val INSTALL_WRAPPER = "var api = (function(){try{" + API_BODY +
        "return window.__floatingFullscreenScale;}catch(e){return null;}})();"

    val INSTALL_JS: String = "(function(){try{" + INSTALL_WRAPPER + "}catch(e){}})()"

    fun install(wv: WebView) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(wv, INSTALL_JS, setOf("*"))
            }
            // Debug builds only: allow chrome://inspect. Release APKs stay non-debuggable.
            val app = wv.context.applicationInfo
            if ((app.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                WebView.setWebContentsDebuggingEnabled(true)
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.install", t)
        }
    }

    fun apply(wv: WebView?, percent: Int, onLog: (String?) -> Unit = {}) {
        if (wv == null) return
        val pct = percent.coerceIn(60, 100)
        val js = "(function(){try{var pre=!!window.__floatingFullscreenScale;" +
            INSTALL_WRAPPER +
            "if(!api)return 'api-missing pre='+pre;api.apply(" + pct + ");" +
            "return 'apiPre='+pre+' '+api.diag('apply-return');" +
            "}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.apply", t)
        }
    }

    fun clear(wv: WebView?, onLog: (String?) -> Unit = {}) {
        if (wv == null) {
            onLog("no-webview")
            return
        }
        val js = "(function(){try{var a=window.__floatingFullscreenScale;" +
            "var el=(a&&a.el)||document.fullscreenElement||" +
            "document.webkitFullscreenElement||null;" +
            "function st(e){try{var cs=window.getComputedStyle(e);" +
            "return 'scale='+cs.getPropertyValue('scale')+' transform='+" +
            "cs.getPropertyValue('transform');}catch(x){return 'st=?';}}" +
            "var tag=el?String(el.tagName||'?').toLowerCase():'null';" +
            "var before=el?st(el):'';" +
            "if(a)a.clear();" +
            "var after=el?st(el):'';" +
            "return 'clear tag='+tag+' before['+before+'] after['+after+']';" +
            "}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.clear", t)
        }
    }

    /** Reads the current fullscreen element state without changing it. */
    fun probe(wv: WebView?, percent: Int, onLog: (String?) -> Unit) {
        if (wv == null) return
        val pct = percent.coerceIn(60, 100)
        val js = "(function(){try{var a=window.__floatingFullscreenScale;" +
            "if(!a)return 'api-missing';a.percent=" + pct + ";" +
            "return a.diag('probe');}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.probe", t)
        }
    }
}
