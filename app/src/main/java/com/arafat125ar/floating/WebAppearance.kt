package com.arafat125ar.floating

import android.os.Build
import android.webkit.WebSettings
import android.webkit.WebView

/** Best-effort sync of WebView page appearance with the app's selected Dark/Light/System theme. */
object WebAppearance {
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
