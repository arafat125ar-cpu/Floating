package com.arafat125ar.floating

import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.ContextThemeWrapper
import android.webkit.WebSettings
import android.webkit.WebView
import java.util.Locale
import kotlin.math.roundToInt

/** Best-effort sync of WebView page appearance with the app's selected Dark/Light/System theme. */
object WebAppearance {
    /**
     * WebView reads prefers-color-scheme and Force/algorithmic darkening from its Context theme's
     * isLightTheme flag, not from our in-app Palette. Always create WebViews with the matching
     * light/dark framework theme wrapper.
     */
    fun themedContext(context: Context, dark: Boolean): Context {
        val theme = if (dark) R.style.AppThemeDark else R.style.AppThemeLight
        return ContextThemeWrapper(context, theme)
    }

    fun apply(wv: WebView, dark: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                wv.settings.setAlgorithmicDarkeningAllowed(dark)
            } else if (Build.VERSION.SDK_INT >= 29) {
                @Suppress("DEPRECATION")
                wv.settings.forceDark = if (dark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
            }
            wv.setBackgroundColor(Palette.BG)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "WebAppearance.apply", t)
        }
    }
}

/**
 * Page zoom that follows the selected [ResizeMode]:
 * - BOTH: CSS zoom on the page root so text, buttons, images and layout scale together.
 * - TEXT: native WebSettings.textZoom so only text scales and page layout/controls stay put.
 * - UI: CSS zoom scales layout/buttons/images while an inverse textZoom keeps text glyph size steady.
 *
 * Video hosts (YouTube) always fall back to native textZoom so CSS zoom never disturbs the player.
 * For other pages, CSS zoom changes are deferred while a video/audio element is playing so resizing
 * the floating window does not interrupt playback.
 */
object WebZoom {
    fun apply(
        wv: WebView,
        textZoomPercent: Int,
        uiZoomPercent: Int,
        url: String? = wv.url
    ) {
        val textZoom = textZoomPercent.coerceIn(
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MIN,
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MAX
        )
        val uiZoom = uiZoomPercent.coerceIn(
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MIN,
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MAX
        )
        // Video hosts: CSS zoom can disturb the player, so use native text zoom only.
        val useCssZoom = !isVideoHost(url)
        // CSS zoom scales UI/layout; the inverse native text zoom keeps text at textZoom.
        val targetTextZoom = if (!useCssZoom) {
            textZoom
        } else {
            (10000.0 * textZoom / uiZoom).roundToInt().coerceIn(1, 1000)
        }
        val scale = if (useCssZoom) uiZoom / 100.0 else 1.0
        val scaleText = String.format(Locale.US, "%.4f", scale)
        val enableText = if (useCssZoom) "true" else "false"
        val js = "(function(){try{" +
            "var d=document.documentElement;if(!d)return;" +
            "var A=window.__floatingZoomApi;" +
            "if(!A){" +
            "A={};" +
            "A.apply=function(scale){" +
            "if(window.__floatingPageScale===scale)return;" +
            "window.__floatingPageScale=scale;" +
            "var old=document.getElementById('__floating_page_zoom');" +
            "if(scale>=0.9999){d.style.removeProperty('zoom');if(old&&old.parentNode)old.parentNode.removeChild(old);return;}" +
            "d.style.setProperty('zoom',String(scale),'important');" +
            "var s=old;" +
            "if(!s){s=document.createElement('style');s.id='__floating_page_zoom';(document.head||d).appendChild(s);}" +
            "s.textContent='html{zoom:'+scale+' !important;}';" +
            "};" +
            "A.isPlaying=function(){try{var vs=document.querySelectorAll('video,audio');for(var i=0;i<vs.length;i++){var v=vs[i];if(!v.paused&&!v.ended&&v.readyState>2)return true;}}catch(e){}return false;};" +
            "A.flush=function(){if(window.__floatingPendingScale!=null){var p=window.__floatingPendingScale;window.__floatingPendingScale=null;A.apply(p);}};" +
            "A.set=function(scale){" +
            "if(scale>=0.9999){window.__floatingPendingScale=null;A.apply(scale);return;}" +
            "if(A.isPlaying()&&window.__floatingPageScale&&Math.abs(window.__floatingPageScale-scale)>0.0001){" +
            "window.__floatingPendingScale=scale;" +
            "var vs=document.querySelectorAll('video,audio');" +
            "for(var i=0;i<vs.length;i++){vs[i].addEventListener('pause',A.flush);vs[i].addEventListener('ended',A.flush);}" +
            "return;" +
            "}" +
            "A.apply(scale);" +
            "};" +
            "window.__floatingZoomApi=A;" +
            "}" +
            "if($enableText){A.set($scaleText);}else{window.__floatingPendingScale=null;A.apply(1);}" +
            "}catch(e){}})()"
        try {
            if (wv.settings.textZoom != targetTextZoom) {
                wv.settings.textZoom = targetTextZoom
            }
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "WebZoom.apply", t)
        }
    }

    fun isVideoHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = try {
            Uri.parse(url).host?.lowercase(Locale.US) ?: return false
        } catch (_: Throwable) {
            return false
        }
        return host == "youtu.be" ||
            host.endsWith(".youtu.be") ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host.endsWith("youtube-nocookie.com")
    }
}
