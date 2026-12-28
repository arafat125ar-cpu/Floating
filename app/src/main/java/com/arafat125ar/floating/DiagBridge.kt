package com.arafat125ar.floating

import android.webkit.JavascriptInterface

/** Receives log lines from the diagnostic JS. Temporary build only. */
class DiagBridge(private val label: String) {
    @JavascriptInterface
    fun log(line: String?) {
        if (line.isNullOrBlank()) return
        DiagLog.add("js:$label", line)
    }
}
