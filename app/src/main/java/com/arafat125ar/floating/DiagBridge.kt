package com.arafat125ar.floating

import android.content.Context
import android.webkit.JavascriptInterface

/** Receives log lines from the diagnostic JS. Temporary build only. */
class DiagBridge(private val context: Context, private val label: String) {
    @Volatile
    private var announced = false

    @JavascriptInterface
    fun event(line: String?) {
        announceOnce()
        if (line != null && line.startsWith("[fs]") && FullscreenDiag.isActive()) {
            FullscreenDiag.line(context, line)
        }
        DiagLog.addEventRaw(line)
    }

    @JavascriptInterface
    fun system(line: String?) {
        announceOnce()
        DiagLog.addSystemRaw(line)
    }

    private fun announceOnce() {
        if (announced) return
        announced = true
        DiagLog.event("js-bridge", "JS -> native bridge is receiving messages from $label")
    }
}
