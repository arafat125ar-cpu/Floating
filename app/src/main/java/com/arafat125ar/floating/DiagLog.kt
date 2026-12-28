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
 *
 * Two separate buffers so noisy resize lines can never push out the interesting events:
 * - events: player/visibility/fullscreen/focus/audio/logger messages (max 300 lines)
 * - system: resize/layout/window bookkeeping (max 200 lines)
 */
object DiagLog {
    private const val MAX_EVENT_LINES = 300
    private const val MAX_SYSTEM_LINES = 200
    private val events = ArrayDeque<String>()
    private val system = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private fun stamp(): String = timeFormat.format(Date())

    private fun clean(message: String): String =
        message.replace("\r", "").replace("\n", " | ").take(1800)

    @Synchronized
    fun event(tag: String, message: String) {
        var text = clean(message)
        // Each pause must carry the last resize size/time so it can be correlated later.
        if (tag.contains("video-pause") || tag.contains("pause-call")) {
            text += " " + DiagResize.describeLast()
        }
        push(events, MAX_EVENT_LINES, "${stamp()} [$tag] $text")
    }

    @Synchronized
    fun system(tag: String, message: String) {
        push(system, MAX_SYSTEM_LINES, "${stamp()} [$tag] ${clean(message)}")
    }

    /** Route by tag so call sites stay short. */
    fun add(tag: String, message: String) {
        if (SYSTEM_TAGS.any { tag == it || tag.startsWith(it) }) system(tag, message) else event(tag, message)
    }

    @Synchronized
    fun addEventRaw(line: String?) {
        if (line.isNullOrBlank()) return
        push(events, MAX_EVENT_LINES, clean(line))
    }

    @Synchronized
    fun addSystemRaw(line: String?) {
        if (line.isNullOrBlank()) return
        push(system, MAX_SYSTEM_LINES, clean(line))
    }

    private fun push(target: ArrayDeque<String>, limit: Int, line: String) {
        target.addLast(line)
        while (target.size > limit) target.removeFirst()
    }

    private val SYSTEM_TAGS = listOf(
        "webview-size",
        "window-resize",
        "native-cap",
        "native-viewport",
        "resize-state"
    )

    @Synchronized
    fun size(): Int = events.size + system.size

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
        builder.appendLine("note=app never calls requestAudioFocus; audio-playback lines show media state changes")
        builder.appendLine("=== EVENTS (${events.size}/$MAX_EVENT_LINES) ===")
        for (line in events) builder.appendLine(line)
        builder.appendLine("=== SYSTEM / RESIZE (${system.size}/$MAX_SYSTEM_LINES) ===")
        for (line in system) builder.appendLine(line)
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
