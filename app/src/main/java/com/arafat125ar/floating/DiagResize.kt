package com.arafat125ar.floating

/**
 * Aggregates noisy layout callbacks so the diagnostic log shows one resize line per drag:
 * start size, final size, and any moment the WebView became wider than tall.
 */
object DiagResize {
    private var dragging = false
    private var startW = 0
    private var startH = 0
    private var lastW = 0
    private var lastH = 0
    private var lastAt = 0L
    private var landscapeLogged = false
    private var lastCapWidth = -1
    private var lastCapLabel = ""

    fun onDragStart() {
        dragging = true
        // True "before" size: the last layout size we saw before the drag began.
        startW = lastW
        startH = lastH
        landscapeLogged = false
    }

    fun onDragEnd() {
        if (!dragging) return
        dragging = false
        if (lastW <= 0 && lastH <= 0) return
        val start = if (startW > 0 && startH > 0) "${startW}x$startH" else "?"
        val cap = if (lastCapWidth > 0) " cap=$lastCapLabel:$lastCapWidth" else ""
        DiagLog.event("resize-drag", "webview start=$start final=${lastW}x$lastH$cap")
    }

    fun onSize(w: Int, h: Int) {
        if (lastW == w && lastH == h) return
        lastW = w
        lastH = h
        lastAt = System.currentTimeMillis()
        if (dragging && startW == 0) {
            startW = w
            startH = h
        }
        if (w > h && !landscapeLogged) {
            landscapeLogged = true
            DiagLog.event("landscape-moment", "webview ${w}x$h (width > height)")
        }
    }

    fun onCap(label: String, width: Int, height: Int, scale: Float) {
        lastCapLabel = "$label ${width}x$height"
        lastCapWidth = width
        DiagLog.system("native-transform", "$label layout=${width}x$height scale=$scale")
    }

    fun onViewport(label: String, width: Int, height: Int, scale: Float, cssWidth: Int) {
        lastCapLabel = "$label ${width}x$height viewport=$cssWidth"
        lastCapWidth = width
        DiagLog.system(
            "native-viewport",
            "$label layout=${width}x$height scale=$scale cssWidth=$cssWidth"
        )
    }

    fun describeLast(): String {
        if (lastW <= 0 || lastH <= 0) return "lastResize=none"
        val age = (System.currentTimeMillis() - lastAt).coerceAtLeast(0)
        return "lastResize=${lastW}x${lastH} age=${age}ms"
    }
}
