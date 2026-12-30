package com.arafat125ar.floating

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the log of the most recent fullscreen session so the user can copy it from App Settings.
 *
 * The log deliberately stores only the host name (never a full URL), plus the app build, WebView
 * version, requested/per-site percentage and the page-side computed style/rect diagnostics.
 */
object FullscreenDiag {
    private const val PREFS = "floating_fullscreen_diag"
    private const val KEY_LAST = "last_session"
    private const val MAX_CHARS = 16000

    private val stampFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val buffer = StringBuilder()
    private var active = false

    @Synchronized
    fun begin(context: Context, host: String?, savedPct: Int?, appliedPct: Int) {
        active = true
        buffer.setLength(0)
        val pkg = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${info.versionCode})"
        } catch (_: Throwable) {
            "?"
        }
        append("app=$pkg")
        append("webview=${DiagLog.webViewVersion(context)}")
        append("host=${host ?: "?"}")
        append("savedPct=" + (savedPct?.toString() ?: "default"))
        append("appliedPct=$appliedPct")
        append("script=requested")
        persist(context)
    }

    @Synchronized
    fun line(context: Context, message: String?) {
        if (!active) {
            // A stray callback after teardown: keep it in the last-session buffer only.
            if (buffer.isEmpty()) return
        }
        append(message ?: "")
        persist(context)
    }

    @Synchronized
    fun finish(context: Context) {
        if (!active) return
        append("session=exit")
        active = false
        persist(context)
    }

    @Synchronized
    fun read(context: Context): String {
        if (buffer.isNotEmpty()) return buffer.toString()
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST, "") ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    @Synchronized
    fun clear(context: Context) {
        buffer.setLength(0)
        active = false
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_LAST).apply()
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun append(message: String) {
        if (message.isBlank()) return
        if (buffer.isNotEmpty()) buffer.append('\n')
        buffer.append(stampFormat.format(Date())).append(' ').append(message)
        if (buffer.length > MAX_CHARS) {
            buffer.delete(0, buffer.length - MAX_CHARS)
        }
    }

    private fun persist(context: Context) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_LAST, buffer.toString()).apply()
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}
