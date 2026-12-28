package com.arafat125ar.floating

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Owns every open tab's WebView. While the floating window is running, all tabs stay loaded;
 * switching tabs only changes visibility and pauses media in the hidden tab (nothing is reloaded or destroyed).
 */
class BrowserController(
    private val service: FloatingService,
    private val webContainer: FrameLayout,
    private val fullscreenContainer: FrameLayout,
    private val fullscreenExit: View,
    private val onTabsChanged: () -> Unit,
    private val onToast: (String) -> Unit,
    private val onStatusChanged: (tabId: Long, loading: Boolean, error: String?) -> Unit
) {
    data class Tab(
        val id: Long,
        var url: String,
        var title: String,
        var desktop: Boolean = false,
        var home: Boolean = false
    )

    companion object {
        private const val MAX_TABS = 8
        private const val CACHE_LIMIT_BYTES = 80L * 1024L * 1024L
        private const val HOME_BASE_URL = "https://floating.home.local/"
        private const val REFERENCE_WIDTH_DP = 300f
        private const val AUTO_ZOOM_MIN = 0.75
        private const val AUTO_ZOOM_MAX = 1.35
        private const val MIN_ZOOM = 20
        private const val MAX_ZOOM = 500
        private const val BASE_ZOOM_MIN = 30
        private const val BASE_ZOOM_MAX = 300
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val PAUSE_MEDIA_JS =
            "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})}catch(e){}})()"
    }

    private val tabs = ArrayList<Tab>()
    private val webViews = LinkedHashMap<Long, WebView>()
    private val tabLoading = HashMap<Long, Boolean>()
    private val tabErrors = HashMap<Long, String>()
    private var nextId = 1L
    private var activeId = 0L
    private var originalMobileUa: String? = null
    private var paused = false
    private var destroyed = false
    private var customView: View? = null
    /** WebView -> scale currently applied by the YouTube CSS-height floor (hysteresis state). */
    private val capScale = java.util.WeakHashMap<WebView, Float>()
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var lastCacheCheckAt = 0L
    private var windowWidthPx = 0
    private var lastAppliedTextZoom = -1
    private var lastAppliedElementZoom = -1
    private var appliedDark = Palette.isDark

    val tabList: List<Tab> get() = tabs
    val activeTabId: Long get() = activeId
    val activeTab: Tab? get() = tabs.firstOrNull { it.id == activeId }
    val isFullscreen: Boolean get() = customView != null
    val desktopActive: Boolean get() = activeTab?.desktop == true
    val tabCount: Int get() = tabs.size

    fun start() {
        if (destroyed) return
        if (tabs.isEmpty()) {
            val tab = newTabModel()
            tabs.add(tab)
            activeId = tab.id
        }
        windowWidthPx = service.currentWindowWidthPx()
        val tab = activeTab ?: return
        val wv = ensureWebView(tab)
        wv.visibility = View.VISIBLE
        if (!paused) resumeTab(wv)
        loadTab(tab, wv)
        notifyTabs()
        notifyStatus(tab.id)
    }

    fun newTab() {
        if (destroyed) return
        preserveActiveMeta()
        exitFullscreen()
        if (tabs.size >= MAX_TABS) {
            val victim = tabs.firstOrNull { it.id != activeId } ?: return
            destroyTabWebView(victim.id)
            tabs.remove(victim)
            tabLoading.remove(victim.id)
            tabErrors.remove(victim.id)
            onToast("Max $MAX_TABS tab — purano tab bondho kora holo")
        }
        val oldId = activeId
        val tab = newTabModel()
        tabs.add(tab)
        activeId = tab.id
        val oldWv = webViews[oldId]
        if (oldWv != null) {
            oldWv.visibility = View.GONE
            pauseTabMedia(oldWv)
        }
        val wv = ensureWebView(tab)
        wv.visibility = View.VISIBLE
        if (!paused) resumeTab(wv)
        loadTab(tab, wv)
        notifyTabs()
        notifyStatus(tab.id)
        onToast("New tab khola holo")
    }

    fun selectTab(id: Long) {
        if (destroyed || id == activeId) return
        val tab = tabs.firstOrNull { it.id == id } ?: return
        preserveActiveMeta()
        exitFullscreen()
        switchActiveTab(id)
        val wv = webViews[id]
        if (wv == null) {
            val created = ensureWebView(tab)
            loadTab(tab, created)
        }
        notifyTabs()
        notifyStatus(id)
    }

    fun closeTab(id: Long) {
        if (destroyed) return
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val closingActive = id == activeId
        if (closingActive) exitFullscreen()
        destroyTabWebView(id)
        tabLoading.remove(id)
        tabErrors.remove(id)
        tabs.removeAt(index)

        if (tabs.isEmpty()) {
            val tab = newTabModel()
            tabs.add(tab)
            activeId = tab.id
            val wv = ensureWebView(tab)
            wv.visibility = View.VISIBLE
            if (!paused) resumeTab(wv)
            loadTab(tab, wv)
            notifyTabs()
            notifyStatus(tab.id)
            return
        }

        if (closingActive) {
            val next = tabs[index.coerceAtMost(tabs.size - 1)]
            activeId = next.id
            val existing = webViews[next.id]
            if (existing != null) {
                existing.visibility = View.VISIBLE
                if (!paused) resumeTab(existing)
            } else {
                val wv = ensureWebView(next)
                loadTab(next, wv)
            }
            notifyStatus(next.id)
        }
        notifyTabs()
    }

    fun goBack() {
        val wv = activeWebView()
        if (wv != null && wv.canGoBack()) wv.goBack() else onToast("Pichone kono page nei")
    }

    fun goForward() {
        val wv = activeWebView()
        if (wv != null && wv.canGoForward()) wv.goForward() else onToast("Samne kono page nei")
    }

    fun reload() {
        val tab = activeTab
        if (tab == null) {
            start()
            return
        }
        tabErrors.remove(tab.id)
        tabLoading[tab.id] = true
        notifyStatus(tab.id)
        val wv = activeWebView()
        if (wv == null) {
            val created = ensureWebView(tab)
            loadTab(tab, created)
        } else if (tab.home) {
            loadHome(wv)
        } else {
            wv.reload()
        }
    }

    fun retryActive() {
        val tab = activeTab ?: return
        tabErrors.remove(tab.id)
        reload()
    }

    fun goHome() {
        val tab = activeTab ?: return
        exitFullscreen()
        val custom = SettingsStore.homepage(service).takeIf { it.isNotBlank() }
        if (custom != null) {
            tab.home = false
            tab.url = custom
            tab.title = SettingsStore.displayHost(custom)
            tabErrors.remove(tab.id)
            val wv = activeWebView() ?: ensureWebView(tab)
            loadTab(tab, wv)
        } else {
            tab.home = true
            tab.url = ""
            tab.title = "Home"
            tabErrors.remove(tab.id)
            val wv = activeWebView() ?: ensureWebView(tab)
            loadTab(tab, wv)
        }
        notifyTabs()
    }

    fun toggleDesktop() {
        val tab = activeTab ?: return
        tab.desktop = !tab.desktop
        webViews[tab.id]?.let { applyUserAgent(it, tab) }
        webViews[tab.id]?.reload()
        notifyTabs()
        onToast(if (tab.desktop) "Desktop mode ON" else "Desktop mode OFF")
    }

    fun openUrlInActiveTab(url: String) {
        val tab = activeTab ?: return
        tab.home = false
        tab.url = url
        tabErrors.remove(tab.id)
        val wv = activeWebView()
        if (wv != null) loadTab(tab, wv) else {
            val created = ensureWebView(tab)
            loadTab(tab, created)
        }
    }

    fun updateTextZoomForWidth(widthPx: Int) {
        if (widthPx <= 0) return
        windowWidthPx = widthPx
        applyTextZoomToAll(force = false)
    }

    /** Re-applies the YouTube portrait width cap after the overlay window was resized. */
    fun refreshContentWidth() {
        for ((id, wv) in webViews) {
            applyContentWidth(wv, tabUrl(id, wv))
        }
    }

    /** Lays out the cap once the content area has its real size (first measure after a resize). */
    fun postContentWidthRefresh() {
        webContainer.post { refreshContentWidth() }
    }

    fun effectiveTextZoom(): Int {
        val width = if (windowWidthPx > 0) windowWidthPx else service.currentWindowWidthPx()
        return computeZoom(SettingsStore.textZoomBase(service), width)
    }

    fun effectiveElementZoom(): Int {
        val width = if (windowWidthPx > 0) windowWidthPx else service.currentWindowWidthPx()
        return computeZoom(SettingsStore.webElementZoomBase(service), width)
    }

    fun effectiveUiZoom(): Int {
        val width = if (windowWidthPx > 0) windowWidthPx else service.currentWindowWidthPx()
        return computeZoom(SettingsStore.uiZoomBase(service), width)
    }

    /** Value shown in the Aa label: the target(s) the A−/A+ buttons are currently editing. */
    fun effectiveDisplayZoom(): Int {
        return when (SettingsStore.resizeMode(service)) {
            ResizeMode.WEB_TEXT -> effectiveTextZoom()
            ResizeMode.WEB_ELEMENTS -> effectiveElementZoom()
            ResizeMode.UI -> effectiveUiZoom()
            ResizeMode.WEB_BOTH -> effectiveElementZoom()
        }
    }

    fun adjustTextZoom(deltaPercent: Int): Int {
        val mode = SettingsStore.resizeMode(service)
        if (mode.editsWebText) {
            val base = (SettingsStore.textZoomBase(service) + deltaPercent)
                .coerceIn(BASE_ZOOM_MIN, BASE_ZOOM_MAX)
            SettingsStore.setTextZoomBase(service, base)
        }
        if (mode.editsWebElements) {
            val base = (SettingsStore.webElementZoomBase(service) + deltaPercent)
                .coerceIn(BASE_ZOOM_MIN, BASE_ZOOM_MAX)
            SettingsStore.setWebElementZoomBase(service, base)
        }
        if (mode.editsUi) {
            val base = (SettingsStore.uiZoomBase(service) + deltaPercent)
                .coerceIn(BASE_ZOOM_MIN, BASE_ZOOM_MAX)
            SettingsStore.setUiZoomBase(service, base)
        }
        applyTextZoomToAll(force = true)
        return effectiveDisplayZoom()
    }

    fun toggleAutoTextZoom(): Boolean {
        val next = !SettingsStore.autoTextZoom(service)
        val liveWidth = service.currentWindowWidthPx()
        if (liveWidth > 0) windowWidthPx = liveWidth
        SettingsStore.setAutoTextZoom(service, next)
        applyTextZoomToAll(force = true)
        return next
    }

    /** Re-applies the current zoom after the resize mode (text/UI/both) changes. */
    fun applyZoomMode() {
        applyTextZoomToAll(force = true)
    }

    fun resetTextZoom(): Int {
        SettingsStore.setTextZoomBase(service, 100)
        SettingsStore.setWebElementZoomBase(service, 100)
        SettingsStore.setUiZoomBase(service, 100)
        SettingsStore.setAutoTextZoom(service, true)
        applyTextZoomToAll(force = true)
        return effectiveDisplayZoom()
    }

    /**
     * Re-creates live WebViews with the new light/dark framework theme so prefers-color-scheme
     * and algorithmic darkening follow our in-app theme. Tabs stay open and reload their URL.
     */
    fun refreshTheme() {
        val dark = Palette.isDark
        if (dark == appliedDark) {
            for (wv in webViews.values) wv.setBackgroundColor(Palette.BG)
            return
        }
        appliedDark = dark
        if (webViews.isEmpty()) return
        if (customView != null) exitFullscreen()
        preserveActiveMeta()
        val oldIds = webViews.keys.toList()
        for (id in oldIds) {
            tabErrors.remove(id)
            tabLoading[id] = true
            destroyTabWebView(id)
        }
        for (tab in tabs) {
            val wv = ensureWebView(tab)
            if (tab.id == activeId) {
                wv.visibility = View.VISIBLE
                if (!paused) resumeTab(wv)
            } else {
                wv.visibility = View.GONE
            }
            loadTab(tab, wv)
        }
        notifyTabs()
        notifyStatus(activeId)
    }

    /** Reloads built-in Floating Home tabs so bookmark changes appear immediately. */
    fun refreshHomePages() {
        for ((id, wv) in webViews) {
            val tab = tabs.firstOrNull { it.id == id } ?: continue
            if (tab.home) {
                try {
                    loadHome(wv)
                } catch (t: Throwable) {
                    CrashLogger.log(service, "BrowserController.refreshHomePages", t)
                }
            }
        }
    }

    fun pausePlayback() {
        if (paused) return
        paused = true
        DiagLog.event("native-pause", "pausePlayback()")
        val all = webViews.values.toList()
        for (wv in all) pauseTabMedia(wv)
        try {
            DiagLog.event("native-pause", "pauseTimers()")
            all.firstOrNull()?.pauseTimers()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.pausePlayback", t)
        }
    }

    fun resumePlayback() {
        if (!paused) return
        paused = false
        val wv = activeWebView() ?: return
        resumeTab(wv)
    }

    private fun pauseTabMedia(wv: WebView) {
        DiagLog.event("native-pause", "pauseTabMedia ${(wv as? DiagWebView)?.diagLabel ?: "webview"}")
        try {
            wv.evaluateJavascript(PAUSE_MEDIA_JS, null)
            wv.onPause()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.pauseTabMedia", t)
        }
    }

    private fun resumeTab(wv: WebView) {
        DiagLog.event("native-resume", "resumeTab ${(wv as? DiagWebView)?.diagLabel ?: "webview"}")
        try {
            wv.resumeTimers()
            wv.onResume()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.resumeTab", t)
        }
    }

    fun clearCache() {
        try {
            (activeWebView() ?: webViews.values.firstOrNull())?.clearCache(true)
            CookieManager.getInstance().flush()
            lastCacheCheckAt = SystemClock.elapsedRealtime()
            onToast("Cache clear hoyeche — login/cookie thik ache")
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.clearCache", t)
            onToast("Cache clear korte parini")
        }
    }

    fun onLowMemory(level: Int) {
        try {
            (activeWebView() ?: webViews.values.firstOrNull())?.clearCache(false)
            if (level >= 10) trimCacheIfNeeded(force = false)
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.onLowMemory", t)
        }
    }

    fun exitFullscreen() {
        val cb = customCallback
        customCallback = null
        try {
            cb?.onCustomViewHidden()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.exitFullscreen", t)
        }
        teardownFullscreen()
    }

    fun destroy() {
        destroyed = true
        UploadBridge.cancel()
        exitFullscreen()
        for (id in webViews.keys.toList()) destroyTabWebView(id)
        webViews.clear()
        tabs.clear()
        activeId = 0
        webContainer.removeAllViews()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun activeWebView(): WebView? = webViews[activeId]

    private fun newTabModel(): Tab {
        val custom = SettingsStore.homepage(service).takeIf { it.isNotBlank() }
        return if (custom != null) {
            Tab(nextId++, custom, SettingsStore.displayHost(custom))
        } else {
            Tab(nextId++, "", "Home", home = true)
        }
    }

    private fun switchActiveTab(newId: Long) {
        val oldWv = webViews[activeId]
        if (oldWv != null) {
            oldWv.visibility = View.GONE
            pauseTabMedia(oldWv)
        }
        activeId = newId
        val newTab = activeTab ?: return
        val newWv = ensureWebView(newTab)
        newWv.visibility = View.VISIBLE
        applyContentWidth(newWv, tabUrl(newId, newWv))
        if (!paused) resumeTab(newWv)
    }

    /** True for youtube.com and its subdomains (m.youtube.com, music.youtube.com, ...). */
    private fun isYoutubeHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = try {
            Uri.parse(url).host?.lowercase(Locale.US) ?: return false
        } catch (_: Throwable) {
            return false
        }
        return host == "youtube.com" || host.endsWith(".youtube.com")
    }

    /**
     * YouTube pauses a playing video from its own resize listener when the page's CSS viewport
     * height gets small. With a 340px floor the player still paused at 340-345px, so the floor is
     * 420px, with hysteresis: the scaled layout engages below 420px and stays engaged until the
     * window is comfortably taller (450px), so small resizes near the boundary cannot make the
     * cap flap. The page always sees at least 420px of height while the visible result still
     * fills the window exactly (no cropping, no side gaps).
     *
     * Layout/transform only — no reload, no JS. Other sites stay MATCH_PARENT at scale 1.
     *
     * While the native video fullscreen view is showing, the WebView layout is left untouched:
     * changing its viewport mid-fullscreen makes YouTube's own resize listener exit fullscreen
     * immediately (and pause). Teardown re-applies the layout afterwards.
     */
    private fun applyContentWidth(wv: WebView, url: String?) {
        if (customView != null) return
        val parent = wv.parent as? View ?: return
        val areaWidth = parent.width
        val areaHeight = parent.height
        if (areaWidth <= 0 || areaHeight <= 0) return

        val youtube = isYoutubeHost(url)
        val density = wv.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        // Engage below 420 CSS px; once engaged keep a 450 CSS px floor until the window passes
        // that height, then release. Scale is continuous, so neither boundary produces a jump.
        val capEngagePx = 420f * density
        val capHoldPx = 450f * density
        val wasCapped = capScale[wv] != null
        val engaged = youtube && areaHeight < (if (wasCapped) capHoldPx else capEngagePx)
        val floorPx = if (wasCapped) capHoldPx else capEngagePx
        val safeScale = if (engaged) {
            minOf(1f, areaHeight / floorPx).coerceIn(0.2f, 1f)
        } else {
            1f
        }

        val lp = wv.layoutParams as? FrameLayout.LayoutParams ?: return
        val targetWidth: Int
        val targetHeight: Int
        if (engaged) {
            targetWidth = (areaWidth / safeScale).roundToInt().coerceAtLeast(1)
            targetHeight = (areaHeight / safeScale).roundToInt().coerceAtLeast(1)
        } else {
            targetWidth = FrameLayout.LayoutParams.MATCH_PARENT
            targetHeight = FrameLayout.LayoutParams.MATCH_PARENT
        }

        val scaleChanged = wv.scaleX != safeScale || wv.scaleY != safeScale
        val layoutChanged = lp.width != targetWidth || lp.height != targetHeight
        // Track the state before the early return so hysteresis is not lost on no-op passes.
        if (engaged) capScale[wv] = safeScale else capScale.remove(wv)
        if (!layoutChanged && !scaleChanged) return

        if (layoutChanged) {
            lp.width = targetWidth
            lp.height = targetHeight
            lp.leftMargin = 0
            lp.topMargin = 0
            lp.rightMargin = 0
            lp.bottomMargin = 0
            lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
            wv.layoutParams = lp
        }
        wv.pivotX = 0f
        wv.pivotY = 0f
        wv.scaleX = safeScale
        wv.scaleY = safeScale
        wv.requestLayout()

        val capLabel = (wv as? DiagWebView)?.diagLabel ?: "webview"
        DiagResize.onCap(
            capLabel,
            if (targetWidth == FrameLayout.LayoutParams.MATCH_PARENT) areaWidth else targetWidth,
            if (targetHeight == FrameLayout.LayoutParams.MATCH_PARENT) areaHeight else targetHeight,
            safeScale
        )
    }

    private fun tabUrl(tabId: Long, wv: WebView? = null): String? {
        val live = wv?.url?.takeIf { it.isNotBlank() }
        return live ?: tabs.firstOrNull { it.id == tabId }?.url
    }

    private fun ensureWebView(tab: Tab): WebView {
        webViews[tab.id]?.let { return it }
        val wv = createWebView(tab)
        webViews[tab.id] = wv
        webContainer.addView(
            wv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        wv.visibility = if (tab.id == activeId) View.VISIBLE else View.GONE
        applyContentWidth(wv, tab.url.takeIf { it.isNotBlank() } ?: wv.url)
        try {
            WebZoom.apply(
                wv,
                effectiveTextZoom(),
                effectiveElementZoom(),
                tab.url.takeIf { it.isNotBlank() } ?: wv.url
            )
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.ensureWebView.textZoom", t)
        }
        if (tab.id != activeId || paused) pauseTabMedia(wv)
        return wv
    }

    private fun loadTab(tab: Tab, wv: WebView) {
        tabErrors.remove(tab.id)
        tabLoading[tab.id] = true
        notifyStatus(tab.id)
        applyContentWidth(wv, tab.url.takeIf { it.isNotBlank() } ?: wv.url)
        if (tab.home) {
            loadHome(wv)
        } else {
            wv.loadUrl(tab.url)
        }
    }

    private fun loadHome(wv: WebView) {
        wv.loadDataWithBaseURL(HOME_BASE_URL, buildHomeHtml(), "text/html", "UTF-8", null)
    }

    private fun buildHomeHtml(): String {
        val bookmarks = SettingsStore.bookmarks(service)
        val cards = StringBuilder()
        if (bookmarks.isEmpty()) {
            cards.append("<div class=\"empty\">Kono bookmark nei. Main app theke bookmark add korun.</div>")
        } else {
            for (bm in bookmarks) {
                val title = escapeHtml(bm.title.ifBlank { SettingsStore.displayHost(bm.url) })
                val host = escapeHtml(SettingsStore.displayHost(bm.url))
                val url = escapeHtml(bm.url)
                cards.append(
                    "<a class=\"card\" href=\"$url\">" +
                        "<div class=\"name\">$title</div>" +
                        "<div class=\"host\">$host</div>" +
                        "</a>"
                )
            }
        }
        val dark = Palette.isDark
        val pageBg = hexColor(Palette.BG)
        val cardBg = hexColor(Palette.SURFACE)
        val inputBg = hexColor(Palette.SURFACE_2)
        val stroke = hexColor(Palette.STROKE)
        val text = hexColor(Palette.TEXT)
        val muted = hexColor(Palette.MUTED)
        val accent = hexColor(Palette.ACCENT)
        val host = hexColor(Palette.MINT)
        val scheme = if (dark) "dark" else "light"
        return """
            <!doctype html>
            <html><head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=5">
            <meta name="color-scheme" content="$scheme">
            <style>
              * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
              html, body { margin: 0; padding: 0; background: $pageBg; color: $text; font-family: -apple-system, Roboto, sans-serif; }
              body { padding: 16px 14px 24px; }
              .title { font-size: 1.35rem; font-weight: 700; letter-spacing: 0.2px; }
              .sub { margin-top: 4px; font-size: 0.78rem; color: $muted; }
              .grid { margin-top: 16px; display: grid; grid-template-columns: repeat(auto-fill, minmax(125px, 1fr)); gap: 10px; }
              .card { display: block; text-decoration: none; color: $text; background: $cardBg; border: 1px solid $stroke; border-radius: 14px; padding: 13px 12px; min-height: 76px; }
              .card:active { opacity: 0.75; }
              .name { font-size: 0.95rem; font-weight: 700; line-height: 1.25; word-break: break-word; }
              .host { margin-top: 7px; font-size: 0.7rem; color: $host; word-break: break-all; }
              .empty { margin-top: 16px; padding: 16px; border-radius: 14px; background: $cardBg; border: 1px solid $stroke; color: $muted; font-size: 0.85rem; }
              .section { margin-top: 20px; margin-bottom: 8px; font-size: 0.95rem; font-weight: 700; }
              .visit { display: flex; gap: 8px; align-items: stretch; }
              .visit input { flex: 1; min-width: 0; border: 1px solid $stroke; border-radius: 12px; padding: 11px 12px; background: $inputBg; color: $text; font-size: 0.9rem; outline: none; }
              .visit input::placeholder { color: $muted; }
              .visit button { border: 0; border-radius: 12px; padding: 0 16px; background: $accent; color: #ffffff; font-size: 0.9rem; font-weight: 700; }
              .foot { margin-top: 18px; font-size: 0.7rem; color: $muted; line-height: 1.45; }
            </style>
            </head><body>
              <div class="title">Floating Home</div>
              <div class="sub">Bookmarks — tap kore open korun</div>
              <div class="grid">$cards</div>
              <div class="section">Visit a URL</div>
              <form class="visit" id="visitForm" autocomplete="off">
                <input id="urlInput" type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" placeholder="example.com">
                <button type="submit">Go</button>
              </form>
              <div class="foot">Bookmark add/remove ba custom homepage set korte main app khulun.</div>
              <script>
                (function () {
                  var form = document.getElementById('visitForm');
                  var input = document.getElementById('urlInput');
                  function go() {
                    var raw = (input.value || '').trim();
                    if (!raw) return;
                    var candidate = raw;
                    if (!/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(candidate)) candidate = 'https://' + candidate;
                    try {
                      var u = new URL(candidate);
                      if (u.protocol !== 'http:' && u.protocol !== 'https:') { input.value = ''; return; }
                      window.location.href = u.href;
                    } catch (e) {
                      // Invalid URL — keep the text so the user can fix it.
                    }
                  }
                  if (form) form.addEventListener('submit', function (e) { e.preventDefault(); go(); });
                })();
              </script>
            </body></html>
        """.trimIndent()
    }

    private fun hexColor(color: Int): String =
        String.format(Locale.US, "#%06X", color and 0xFFFFFF)

    private fun escapeHtml(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun computeZoom(base: Int, widthPx: Int): Int {
        if (!SettingsStore.autoTextZoom(service)) return base
        val density = service.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val widthDp = (widthPx / density).coerceAtLeast(1f)
        val factor = sqrt(widthDp / REFERENCE_WIDTH_DP).toDouble()
            .coerceIn(AUTO_ZOOM_MIN, AUTO_ZOOM_MAX)
        // 1% steps keep Auto responsive to window resizes without jumping.
        val zoom = (base * factor).roundToInt()
        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    private fun applyTextZoomToAll(force: Boolean) {
        val textZoom = effectiveTextZoom()
        val elementZoom = effectiveElementZoom()
        if (!force && textZoom == lastAppliedTextZoom && elementZoom == lastAppliedElementZoom) return
        lastAppliedTextZoom = textZoom
        lastAppliedElementZoom = elementZoom
        for ((id, wv) in webViews) {
            try {
                val tabUrl = tabs.firstOrNull { it.id == id }?.url?.takeIf { it.isNotBlank() }
                val url = wv.url?.takeIf { it.isNotBlank() } ?: tabUrl
                WebZoom.apply(wv, textZoom, elementZoom, url)
            } catch (t: Throwable) {
                CrashLogger.log(service, "BrowserController.applyTextZoom", t)
            }
        }
    }

    private fun notifyTabs() {
        onTabsChanged()
    }

    private fun notifyStatus(tabId: Long) {
        if (tabId != activeId) return
        val error = tabErrors[tabId]
        val loading = tabLoading[tabId] == true
        onStatusChanged(tabId, loading, error)
    }

    private fun preserveActiveMeta() {
        val tab = activeTab ?: return
        val wv = activeWebView() ?: return
        if (!tab.home) {
            val live = wv.url
            if (!live.isNullOrBlank() && live != "about:blank") {
                if (live.startsWith(HOME_BASE_URL)) {
                    tab.home = true
                    tab.url = ""
                } else {
                    tab.url = live
                }
            }
        }
        val title = wv.title
        if (!title.isNullOrBlank()) tab.title = if (tab.home) "Home" else title
    }

    private fun updateTabUrlFromWeb(tab: Tab, url: String?) {
        if (url.isNullOrBlank() || url == "about:blank") return
        if (url.startsWith(HOME_BASE_URL)) {
            tab.home = true
            tab.url = ""
            tab.title = "Home"
        } else {
            tab.home = false
            tab.url = url
        }
    }

    private fun destroyTabWebView(tabId: Long) {
        val wv = webViews.remove(tabId) ?: return
        tabLoading.remove(tabId)
        tabErrors.remove(tabId)
        safeDestroyView(wv)
    }

    private fun safeDestroyView(wv: WebView) {
        try {
            wv.stopLoading()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.safeDestroyView", t)
        }
    }

    /** Temporary diagnostic build: install the timestamped YouTube logger before page scripts run. */
    private fun installDiagScript(wv: WebView) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                DiagLog.event("diag", "DOCUMENT_START_SCRIPT unsupported; onPageFinished re-injection only")
                return
            }
            WebViewCompat.addDocumentStartJavaScript(
                wv,
                DiagScript.youtube,
                setOf("https://youtube.com", "https://*.youtube.com")
            )
            DiagLog.event("diag", "document-start script installed")
        } catch (t: Throwable) {
            DiagLog.event("diag", "document-start install failed: ${t.message}")
            CrashLogger.log(service, "BrowserController.installDiagScript", t)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: Tab): WebView {
        val tabId = tab.id
        val wv = DiagWebView(WebAppearance.themedContext(service, Palette.isDark)).apply {
            diagLabel = "tab$tabId"
        }
        wv.addJavascriptInterface(DiagBridge("tab$tabId"), "__floatingDiagLog")
        DiagLog.event("webview-create", "tab$tabId url=${tab.url}")
        wv.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        wv.setBackgroundColor(Palette.BG)
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true

        val settings = wv.settings
        settings.textZoom = 100
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadsImagesAutomatically = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        WebAppearance.apply(wv, Palette.isDark)

        if (originalMobileUa == null) {
            originalMobileUa = settings.userAgentString
        }
        applyUserAgent(wv, tab)

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri: Uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
                if (scheme == "http" || scheme == "https" || scheme == "about") return false
                // Links that try to launch external apps (intent://, market://, fb://, whatsapp://, mailto:, tel: ...).
                onToast("External app link block kora holo")
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (webViews[tabId] !== view) return
                val current = tabs.firstOrNull { it.id == tabId } ?: return
                DiagLog.event("native-url", "onPageStarted tab$tabId $url")
                updateTabUrlFromWeb(current, url)
                if (view != null) applyContentWidth(view, url ?: view.url)
                tabErrors.remove(tabId)
                tabLoading[tabId] = true
                if (tabId == activeId) notifyStatus(tabId)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (view != null && webViews[tabId] === view) {
                    val current = tabs.firstOrNull { it.id == tabId }
                    if (current != null) updateTabUrlFromWeb(current, url)
                    DiagLog.event("native-url", "doUpdateVisitedHistory tab$tabId $url")
                    applyContentWidth(view, url ?: view.url)
                    if (WebZoom.isVideoHost(url ?: view.url)) {
                        view.evaluateJavascript(DiagScript.environment, null)
                    }
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (view != null && webViews[tabId] === view) {
                    WebZoom.apply(
                        view,
                        effectiveTextZoom(),
                        effectiveElementZoom(),
                        view.url ?: tabs.firstOrNull { it.id == tabId }?.url
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (webViews[tabId] !== view) return
                // Content area is fully measured now; apply the cap with the real size.
                if (view != null) {
                    applyContentWidth(view, url ?: view.url)
                    if (WebZoom.isVideoHost(view.url ?: url)) {
                        // Guarded by __floatingDiagInstalled / __floatingWrapped, so a second run
                        // can never wrap pause() twice.
                        view.evaluateJavascript(DiagScript.youtube, null)
                        view.evaluateJavascript(DiagScript.environment, null)
                    }
                    WebZoom.apply(
                        view,
                        effectiveTextZoom(),
                        effectiveElementZoom(),
                        view.url ?: tabs.firstOrNull { it.id == tabId }?.url
                    )
                }
                val current = tabs.firstOrNull { it.id == tabId } ?: return
                DiagLog.event("native-url", "onPageFinished tab$tabId $url")
                updateTabUrlFromWeb(current, url)
                if (view != null) applyContentWidth(view, url ?: view.url)
                val pageTitle = view?.title
                current.title = if (current.home) {
                    "Home"
                } else if (!pageTitle.isNullOrBlank()) {
                    pageTitle
                } else {
                    current.title
                }
                tabLoading[tabId] = false
                notifyTabs()
                if (tabId == activeId) notifyStatus(tabId)
                trimCacheIfNeeded(force = false)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (webViews[tabId] !== view) return
                if (request?.isForMainFrame != true) return
                tabLoading[tabId] = false
                tabErrors[tabId] = error?.description?.toString() ?: "Page load hoyni"
                notifyStatus(tabId)
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (destroyed) return true
                // Already closed/replaced by us: nothing to recover.
                if (webViews[tabId] !== view) return true
                val didCrash = detail?.didCrash() == true
                val current = tabs.firstOrNull { it.id == tabId }
                val label = if (didCrash) "Renderer crash" else "Renderer system theke reclaim hoyeche"
                CrashLogger.note(
                    service,
                    "$label (didCrash=$didCrash) — tab reload hocche, url=${current?.url ?: "home"}"
                )
                webViews.remove(tabId)
                if (view != null) safeDestroyView(view)
                tabErrors.remove(tabId)
                tabLoading[tabId] = true
                if (tabId == activeId) notifyStatus(tabId)
                if (current != null) {
                    onToast(if (didCrash) "Renderer crash — tab reload hocche" else "Tab reload hocche")
                    service.mainHandler.post { recoverTab(tabId) }
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                if (webViews[tabId] !== view) return
                val current = tabs.firstOrNull { it.id == tabId } ?: return
                if (!title.isNullOrBlank() && !current.home) {
                    current.title = title
                    notifyTabs()
                }
            }

            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                if (view == null || callback == null) return
                if (tabId != activeId || customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                DiagLog.event(
                    "native-fullscreen",
                    "onShowCustomView tab$tabId view=${view.javaClass.name} " +
                        "wv=${wv.width}x${wv.height} scale=${wv.scaleX} viewport=untouched"
                )
                customView = view
                customCallback = callback
                try {
                    (view.parent as? ViewGroup)?.removeView(view)
                } catch (_: Throwable) {
                    // Ignore.
                }
                fullscreenContainer.addView(
                    view,
                    0,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenContainer.visibility = View.VISIBLE
                fullscreenExit.visibility = View.VISIBLE
                // Keep the WebView viewport as-is while fullscreen is showing; changing its
                // layout here triggers a resize event and YouTube exits fullscreen right away.
            }

            override fun onHideCustomView() {
                teardownFullscreen()
            }

            override fun onShowFileChooser(
                view: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: WebChromeClient.FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                if (webViews[tabId] !== view) {
                    filePathCallback.onReceiveValue(null)
                    return true
                }
                UploadBridge.start(filePathCallback)
                val pickerIntent = buildFileChooserIntent(fileChooserParams)
                val trampoline = Intent(service, FilePickerActivity::class.java).apply {
                    putExtra(FilePickerActivity.EXTRA_PICKER_INTENT, pickerIntent)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                return try {
                    service.startActivity(trampoline)
                    true
                } catch (t: Throwable) {
                    UploadBridge.cancel()
                    CrashLogger.log(service, "BrowserController.onShowFileChooser", t)
                    onToast("File picker khola jayni")
                    true
                }
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                // Camera/mic/location requests from web pages are not needed for the browser's core use.
                request?.deny()
            }
        }

        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            startDownload(tabId, url, userAgent, contentDisposition, mimetype)
        })

        installDiagScript(wv)

        return wv
    }

    private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams?): Intent {
        val intent = try {
            params?.createIntent()
        } catch (_: Throwable) {
            null
        } ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return intent
    }

    private fun startDownload(
        tabId: Long,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?
    ) {
        try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
            if (scheme != "http" && scheme != "https") {
                onToast("Ei link download kora jay na")
                return
            }
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimetype) ?: "download"
            val filename = guessed.map { ch ->
                if (ch.code < 32 || ch in "\\/:*?\"<>|") '_' else ch
            }.joinToString("").trim().trim('.').ifBlank { "download" }

            val manager = service.getSystemService(DownloadManager::class.java)
            val request = DownloadManager.Request(uri)
            mimetype?.takeIf { it.isNotBlank() }?.let { request.setMimeType(it) }
            request.setTitle(filename)
            request.setDescription("Floating browser download")
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setAllowedOverMetered(true)
            request.setAllowedOverRoaming(true)
            userAgent?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("User-Agent", it) }
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
            val referer = webViews[tabId]?.url
            if (!referer.isNullOrBlank() && referer.startsWith("http")) {
                request.addRequestHeader("Referer", referer)
            }

            if (Build.VERSION.SDK_INT >= 29) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            } else {
                request.setDestinationInExternalFilesDir(service, Environment.DIRECTORY_DOWNLOADS, filename)
            }
            manager.enqueue(request)
            onToast("Download shuru: $filename")
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.startDownload", t)
            onToast("Download shuru kora jayni")
        }
    }

    private fun recoverTab(tabId: Long) {
        if (destroyed) return
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        if (webViews.containsKey(tabId)) return
        val wv = ensureWebView(tab)
        if (tabId == activeId) {
            wv.visibility = View.VISIBLE
            if (!paused) resumeTab(wv)
        }
        loadTab(tab, wv)
        notifyTabs()
        notifyStatus(tabId)
    }

    private fun teardownFullscreen() {
        if (customView != null) DiagLog.event("native-fullscreen", "onHideCustomView/teardown")
        val cv = customView
        customView = null
        customCallback = null
        if (cv != null) {
            try {
                (cv.parent as? ViewGroup)?.removeView(cv)
            } catch (t: Throwable) {
                CrashLogger.log(service, "BrowserController.teardownFullscreen", t)
            }
        }
        fullscreenContainer.visibility = View.GONE
        fullscreenExit.visibility = View.GONE
        // Coming back from video fullscreen changes the visible area; re-check the YouTube cap.
        webContainer.post { refreshContentWidth() }
    }

    private fun applyUserAgent(wv: WebView, tab: Tab) {
        val mobile = originalMobileUa ?: wv.settings.userAgentString
        wv.settings.userAgentString = if (tab.desktop) DESKTOP_UA else mobile
    }

    private fun trimCacheIfNeeded(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastCacheCheckAt < 60_000L) return
        lastCacheCheckAt = now
        try {
            val dirs = listOf(
                service.cacheDir,
                File(service.applicationInfo.dataDir, "app_webview")
            )
            var total = 0L
            for (dir in dirs) {
                if (dir.exists()) {
                    dir.walkTopDown().forEach { f ->
                        if (f.isFile) total += f.length()
                    }
                }
            }
            if (total > CACHE_LIMIT_BYTES) {
                (activeWebView() ?: webViews.values.firstOrNull())?.clearCache(true)
                CookieManager.getInstance().flush()
            }
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.trimCacheIfNeeded", t)
        }
    }
}
