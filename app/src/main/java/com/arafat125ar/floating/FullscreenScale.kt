package com.arafat125ar.floating

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Proportional scaling for the page's active fullscreen element.
 *
 * WebView renders fullscreen HTML (video, play/pause/seek/settings controls, YouTube overlays and
 * captions) inside Chromium's FullScreenView. Resizing the native FullScreenView only changes the
 * CSS viewport, so fixed-size controls stay large; and a native View transform can be ignored by
 * the hardware-drawn fullscreen surface on some devices. Scaling the fullscreen DOM element with a
 * CSS transform instead scales the whole composed subtree (video frames, native video controls,
 * HTML overlays and captions) together, while Blink also maps touch coordinates through the same
 * transform. The native fullscreen view stays full-size, and the app's Exit/minimize overlay stays
 * outside this transform and remains unscaled.
 */
object FullscreenScale {
    private const val API_BODY = """
        var api = window.__floatingFullscreenScale;
        if (!api) {
          api = {};
          api.percent = 100;
          api.el = null;
          api.timers = [];

          api.fsEl = function() {
            try {
              return document.fullscreenElement || document.webkitFullscreenElement || null;
            } catch (e) { return null; }
          };

          api.resetEl = function(el) {
            if (!el) return;
            try {
              var rec = el.__floatingFsScaleSaved || null;
              if (rec) {
                if (rec.transform) {
                  el.style.setProperty('transform', rec.transform, rec.transformPriority);
                } else {
                  el.style.removeProperty('transform');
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
                api.resetEl(el);
                return true;
              }
              if (!el.__floatingFsScaleSaved) {
                el.__floatingFsScaleSaved = {
                  transform: el.style.getPropertyValue('transform'),
                  transformPriority: el.style.getPropertyPriority('transform'),
                  origin: el.style.getPropertyValue('transform-origin'),
                  originPriority: el.style.getPropertyPriority('transform-origin')
                };
              }
              el.style.setProperty('transform', 'scale(' + s + ')', 'important');
              el.style.setProperty('transform-origin', 'center center', 'important');
              el.setAttribute('data-floating-fs-scale', String(pct));
              return true;
            } catch (e) { return false; }
          };

          api.sync = function() {
            try {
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
              var n = Number(pct);
              if (!isFinite(n)) n = 100;
              api.percent = Math.max(60, Math.min(100, Math.round(n)));
              api.clearTimers();
              api.sync();
              if (api.percent < 100) {
                var delays = [40, 120, 300, 700, 1200];
                for (var i = 0; i < delays.length; i++) {
                  (function(delay) {
                    var t = setTimeout(function() { api.sync(); }, delay);
                    api.timers.push(t);
                  })(delays[i]);
                }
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
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
            WebViewCompat.addDocumentStartJavaScript(wv, INSTALL_JS, setOf("*"))
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.install", t)
        }
    }

    fun apply(wv: WebView?, percent: Int) {
        if (wv == null) return
        val pct = percent.coerceIn(60, 100)
        val js = "(function(){try{" + INSTALL_WRAPPER +
            "if(api)api.apply(" + pct + ");}catch(e){}})()"
        try {
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.apply", t)
        }
    }

    fun clear(wv: WebView?) {
        if (wv == null) return
        try {
            wv.evaluateJavascript(
                "(function(){try{var a=window.__floatingFullscreenScale;" +
                    "if(a)a.clear();}catch(e){}})()",
                null
            )
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.clear", t)
        }
    }
}
