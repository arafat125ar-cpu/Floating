package com.arafat125ar.floating

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * YouTube CSS viewport floor without touching the WebView's view hierarchy.
 *
 * The WebView always stays at the real content-area size with scaleX/scaleY = 1. To keep the
 * page's CSS viewport at/above the 420/450 floor we update the page's meta viewport width and
 * scale (in CSS px). Chromium then resolves the page scale and layout viewport natively, so the
 * page still sees a 420+ CSS height while the rendered surface is the small window itself.
 *
 * Setting the viewport meta dynamically re-runs Chromium's viewport layout with no reload. The
 * original meta content is remembered per element and restored as soon as the floor disengages
 * (or during native video fullscreen). A document-start script installs the controller before
 * YouTube's scripts run; the MutationObserver keeps YouTube's SPA updates from overwriting it.
 */
object YoutubeViewport {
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
          api.target = 0;
          api.scale = 1;
          api.created = null;
          api.obs = null;
          api.applying = false;
          api.timer = null;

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

          api.observe = function() {
            try {
              if (!api.obs) {
                api.obs = new MutationObserver(function() {
                  if (!api.applying) api.write();
                });
                api.obs.observe(document, {
                  childList: true,
                  subtree: true,
                  attributes: true,
                  attributeFilter: ['content', 'name']
                });
              }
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
            try {
              api.observe();
              var metas = api.query();
              if (api.target > 0 && api.scale > 0) {
                if (metas.length === 0) {
                  if (!document.head) return;
                  var created = api.created;
                  if (!created || !created.parentNode) {
                    created = document.createElement('meta');
                    created.setAttribute('name', 'viewport');
                    document.head.appendChild(created);
                    api.created = created;
                  }
                  var createdDesired = api.compose(null, api.target, api.scale);
                  if (created.getAttribute('content') !== createdDesired) {
                    api.applying = true;
                    try {
                      created.setAttribute('content', createdDesired);
                    } finally {
                      api.applying = false;
                    }
                  }
                  return;
                }
                if (api.created) {
                  try {
                    if (api.created.parentNode) api.created.parentNode.removeChild(api.created);
                  } catch (e) {}
                  api.created = null;
                }
                api.applying = true;
                try {
                  for (var i = 0; i < metas.length; i++) {
                    var m = metas[i];
                    api.stamp(m);
                    var desired = api.compose(m.__floatingOrig, api.target, api.scale);
                    if (m.getAttribute('content') !== desired) {
                      m.setAttribute('content', desired);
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
                      if (el.__floatingHadOrig) {
                        el.setAttribute('content', el.__floatingOrig);
                      } else {
                        el.removeAttribute('content');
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
          };

          api.report = function() {
            try {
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
                    b.event('[viewport] apply target=' + api.target +
                      ' scale=' + api.scale +
                      ' meta=' + (m ? m.getAttribute('content') : 'none') +
                      ' inner=' + window.innerWidth + 'x' + window.innerHeight +
                      ' vv=' + vv);
                  }
                } catch (e) {}
              }, 250);
            } catch (e) {}
          };

          api.set = function(w, s) {
            w = Number(w) || 0;
            s = Number(s) || 0;
            if (w < 1 || s <= 0) {
              api.restore();
              return;
            }
            api.target = w;
            api.scale = s;
            api.write();
            api.report();
          };

          api.restore = function() {
            api.target = 0;
            api.scale = 1;
            api.write();
            api.report();
          };

          window.__floatingYoutubeViewport = api;
          api.observe();
          api.write();
        }
    """.trimIndent()

    private val DOCUMENT_START_JS =
        "(function(){try{" + API_BODY + "}catch(e){}})()"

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

    /** Applies the CSS viewport floor, or restores the page's own viewport when width <= 0. */
    fun apply(wv: WebView, cssWidth: Int, scale: Float) {
        try {
            val action = if (cssWidth > 0) {
                "if(a)a.set($cssWidth,${scale.toString()});"
            } else {
                "if(a)a.restore();"
            }
            val js = "(function(){try{" + API_BODY +
                "var a=window.__floatingYoutubeViewport;" + action +
                "}catch(e){}})()"
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeViewport.apply", t)
        }
    }
}
