package com.arafat125ar.floating

import android.content.Context
import android.webkit.WebView

/** WebView that feeds size / window visibility / focus changes into the diagnostic log. */
class DiagWebView(context: Context) : WebView(context) {
    var diagLabel: String = "webview"

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        DiagResize.onSize(w, h)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        DiagLog.event("webview-window-visibility", "$diagLabel visibility=$visibility")
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        DiagLog.event("webview-focus", "$diagLabel hasWindowFocus=$hasWindowFocus")
    }

    override fun onPause() {
        DiagLog.event("webview-onPause", diagLabel)
        super.onPause()
    }

    override fun onResume() {
        DiagLog.event("webview-onResume", diagLabel)
        super.onResume()
    }

    override fun pauseTimers() {
        DiagLog.event("webview-pauseTimers", diagLabel)
        super.pauseTimers()
    }

    override fun resumeTimers() {
        DiagLog.event("webview-resumeTimers", diagLabel)
        super.resumeTimers()
    }
}
