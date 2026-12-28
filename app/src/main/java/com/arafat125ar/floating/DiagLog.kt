package com.arafat125ar.floating

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebView
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Temporary diagnostic log for the YouTube resize/pause investigation.
 * Keeps only the last [MAX_LINES] entries in memory so the user can copy them without USB debugging.
 */
object DiagLog {
    private const val MAX_LINES = 200
    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(tag: String, message: String) {
        val time = timeFormat.format(Date())
        val clean = message
            .replace("\r", "")
            .replace("\n", " | ")
            .take(1500)
        lines.addLast("$time [$tag] $clean")
        while (lines.size > MAX_LINES) lines.removeFirst()
    }

    @Synchronized
    fun size(): Int = lines.size

    @Synchronized
    fun dump(context: Context): String {
        val builder = StringBuilder()
        val appVersion = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${info.versionCode})"
        } catch (_: Throwable) {
            "?"
        }
        builder.appendLine("Floating diagnostic log")
        builder.appendLine("app=$appVersion android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT}")
        builder.appendLine("device=${Build.MANUFACTURER} ${Build.MODEL}")
        builder.appendLine("webviewPkg=${webViewPackage(context)}")
        builder.appendLine("webviewVersion=${webViewVersion(context)}")
        builder.appendLine("note=app never calls requestAudioFocus; audio-cfg lines show media playback state changes")
        builder.appendLine("--- last ${lines.size} of max $MAX_LINES ---")
        for (line in lines) builder.appendLine(line)
        return builder.toString()
    }

    fun webViewVersion(context: Context): String {
        val pkg = try {
            if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage() else null
        } catch (_: Throwable) {
            null
        }
        return pkg?.versionName ?: installedWebViewVersion(context) ?: "unknown"
    }

    private fun webViewPackage(context: Context): String {
        val pkg = try {
            if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage() else null
        } catch (_: Throwable) {
            null
        }
        return pkg?.packageName ?: "unknown"
    }

    private fun installedWebViewVersion(context: Context): String? {
        val candidates = listOf(
            "com.google.android.webview",
            "com.android.webview",
            "com.google.android.trichromelibrary",
            "com.google.android.trichromelibrary_"
        )
        for (name in candidates) {
            try {
                val info = context.packageManager.getPackageInfo(name, 0)
                return info.versionName
            } catch (_: PackageManager.NameNotFoundException) {
                // Try the next package name.
            } catch (_: Throwable) {
                // Ignore and try next.
            }
        }
        return null
    }
}
