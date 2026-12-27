package com.arafat125ar.floating

import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper
import android.webkit.WebSettings
import android.webkit.WebView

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
