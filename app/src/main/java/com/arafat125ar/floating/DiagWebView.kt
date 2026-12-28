package com.arafat125ar.floating

import android.content.Context
import android.webkit.WebView

/** WebView that logs size / window visibility / focus changes for the resize diagnostic build. */
class DiagWebView(context: Context) : WebView(context) {
    var diagLabel: String = "webview"

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        DiagLog.add("webview-size", "$diagLabel ${oldw}x$oldh -> ${w}x$h")
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        DiagLog.add("webview-window-visibility", "$diagLabel visibility=$visibility")
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        DiagLog.add("webview-focus", "$diagLabel hasWindowFocus=$hasWindowFocus")
    }

    override fun onPause() {
        DiagLog.add("webview-onPause", diagLabel)
        super.onPause()
    }

    override fun onResume() {
        DiagLog.add("webview-onResume", diagLabel)
        super.onResume()
    }

    override fun pauseTimers() {
        DiagLog.add("webview-pauseTimers", diagLabel)
        super.pauseTimers()
    }

    override fun resumeTimers() {
        DiagLog.add("webview-resumeTimers", diagLabel)
        super.resumeTimers()
    }
}
