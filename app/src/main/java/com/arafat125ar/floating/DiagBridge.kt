package com.arafat125ar.floating

import android.webkit.JavascriptInterface

/** Receives log lines from the diagnostic JS. Temporary build only. */
class DiagBridge(private val label: String) {
    @Volatile
    private var announced = false

    @JavascriptInterface
    fun event(line: String?) {
        announceOnce()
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
