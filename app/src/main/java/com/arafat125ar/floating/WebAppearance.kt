package com.arafat125ar.floating

import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper
import android.webkit.WebSettings
import android.webkit.WebView
import java.util.Locale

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
 * Whole-content page zoom through CSS zoom so buttons, images, videos and layout scale along with
 * text (WebSettings.textZoom only scales text glyphs and leaves images/buttons unchanged).
 * WebSettings.textZoom is kept at 100 to avoid double-scaling the text.
 */
object WebZoom {
    fun apply(wv: WebView, zoomPercent: Int) {
        val scale = zoomPercent.coerceIn(
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MIN,
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MAX
        ) / 100.0
        val scaleText = String.format(Locale.US, "%.4f", scale)
        val js = "(function(){try{" +
            "var d=document.documentElement;" +
            "if(!d)return;" +
            "d.style.setProperty('zoom','$scaleText','important');" +
            "var id='__floating_page_zoom';" +
            "var s=document.getElementById(id);" +
            "if(!s){s=document.createElement('style');s.id=id;(document.head||d).appendChild(s);}" +
            "s.textContent='html{zoom:$scaleText !important;}';" +
            "}catch(e){}})()"
        try {
            if (wv.settings.textZoom != 100) wv.settings.textZoom = 100
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "WebZoom.apply", t)
        }
    }
}
