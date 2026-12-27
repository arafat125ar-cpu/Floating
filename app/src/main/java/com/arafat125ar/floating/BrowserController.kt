package com.arafat125ar.floating

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.File
import java.util.Locale

/**
 * Owns the single active WebView and tab metadata.
 * Only the active tab has a WebView; other tabs keep just URL/title/desktop state and are reloaded on switch.
 */
class BrowserController(
    private val service: FloatingService,
    private val webContainer: FrameLayout,
    private val fullscreenContainer: FrameLayout,
    private val fullscreenExit: View,
    private val onTabsChanged: () -> Unit,
    private val onToast: (String) -> Unit
) {
    data class Tab(
        val id: Long,
        var url: String,
        var title: String,
        var desktop: Boolean = false
    )

    companion object {
        private const val MAX_TABS = 8
        private const val CACHE_LIMIT_BYTES = 80L * 1024L * 1024L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private val tabs = ArrayList<Tab>()
    private var nextId = 1L
    private var activeId = 0L
    private var webView: WebView? = null
    private var originalMobileUa: String? = null
    private var paused = false
    private var destroyed = false
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var lastCacheCheckAt = 0L

    val tabList: List<Tab> get() = tabs
    val activeTabId: Long get() = activeId
    val activeTab: Tab? get() = tabs.firstOrNull { it.id == activeId }
    val isFullscreen: Boolean get() = customView != null
    val desktopActive: Boolean get() = activeTab?.desktop == true
    val tabCount: Int get() = tabs.size

    fun start() {
        if (tabs.isEmpty()) {
            val tab = Tab(nextId++, SettingsStore.homepage(service), "New tab")
            tabs.add(tab)
            activeId = tab.id
        }
        loadActive()
        notifyTabs()
    }

    fun newTab() {
        if (destroyed) return
        preserveActiveState()
        exitFullscreen()
        destroyWebView()
        if (tabs.size >= MAX_TABS) {
            val removable = tabs.indexOfFirst { it.id != activeId }
            if (removable >= 0) tabs.removeAt(removable)
        }
        val tab = Tab(nextId++, SettingsStore.homepage(service), "New tab")
        tabs.add(tab)
        activeId = tab.id
        loadActive()
        notifyTabs()
        onToast("New tab khola holo")
    }

    fun selectTab(id: Long) {
        if (destroyed || id == activeId) return
        if (tabs.none { it.id == id }) return
        preserveActiveState()
        exitFullscreen()
        destroyWebView()
        activeId = id
        loadActive()
        notifyTabs()
    }

    fun closeTab(id: Long) {
        if (destroyed) return
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val closingActive = id == activeId
        if (closingActive) {
            exitFullscreen()
            destroyWebView()
        }
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            val tab = Tab(nextId++, SettingsStore.homepage(service), "New tab")
            tabs.add(tab)
            activeId = tab.id
            loadActive()
        } else if (closingActive) {
            activeId = tabs[index.coerceAtMost(tabs.size - 1)].id
            loadActive()
        }
        notifyTabs()
    }

    fun goBack() {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onToast("Pichone kono page nei")
    }

    fun goForward() {
        val wv = webView
        if (wv != null && wv.canGoForward()) wv.goForward() else onToast("Samne kono page nei")
    }

    fun reload() {
        val wv = webView
        if (wv != null) wv.reload() else loadActive()
    }

    fun goHome() {
        val tab = activeTab ?: return
        exitFullscreen()
        tab.url = SettingsStore.homepage(service)
        tab.title = "Home"
        if (webView != null) webView?.loadUrl(tab.url) else loadActive()
        notifyTabs()
    }

    fun toggleDesktop() {
        val tab = activeTab ?: return
        tab.desktop = !tab.desktop
        webView?.let { applyUserAgent(it, tab) }
        webView?.reload()
        notifyTabs()
        onToast(if (tab.desktop) "Desktop mode ON" else "Desktop mode OFF")
    }

    fun openUrlInActiveTab(url: String) {
        val tab = activeTab ?: return
        val wv = webView
        tab.url = url
        if (wv != null) wv.loadUrl(url) else loadActive()
    }

    fun pausePlayback() {
        if (paused) return
        paused = true
        val wv = webView ?: return
        try {
            wv.evaluateJavascript(
                "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})}catch(e){}})()",
                null
            )
            wv.onPause()
            wv.pauseTimers()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.pausePlayback", t)
        }
    }

    fun resumePlayback() {
        if (!paused) return
        paused = false
        val wv = webView ?: return
        try {
            wv.resumeTimers()
            wv.onResume()
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.resumePlayback", t)
        }
    }

    fun clearCache() {
        try {
            webView?.clearCache(true)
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
            webView?.clearCache(false)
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
        exitFullscreen()
        destroyWebView()
        tabs.clear()
        activeId = 0
        webContainer.removeAllViews()
    }

    private fun teardownFullscreen() {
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
    }

    private fun preserveActiveState() {
        val tab = activeTab ?: return
        val current = currentUrl()
        if (!current.isNullOrBlank()) tab.url = current
        val title = webView?.title
        if (!title.isNullOrBlank()) tab.title = title
    }

    private fun currentUrl(): String? {
        val live = webView?.url
        return if (!live.isNullOrBlank() && live != "about:blank") live else activeTab?.url
    }

    private fun notifyTabs() {
        onTabsChanged()
    }

    private fun loadActive() {
        if (destroyed) return
        val tab = activeTab ?: return
        val wv = createWebView(tab)
        webView = wv
        webContainer.removeAllViews()
        webContainer.addView(wv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        wv.loadUrl(tab.url)
        if (paused) {
            wv.onPause()
            wv.pauseTimers()
        } else {
            wv.resumeTimers()
            wv.onResume()
        }
    }

    private fun destroyWebView() {
        val wv = webView
        webView = null
        if (wv != null) {
            try {
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            } catch (t: Throwable) {
                CrashLogger.log(service, "BrowserController.destroyWebView", t)
            }
        }
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: Tab): WebView {
        val wv = WebView(service)
        wv.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        wv.setBackgroundColor(Color.BLACK)
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true

        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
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
                val active = activeTab ?: return
                if (!url.isNullOrBlank() && url != "about:blank") active.url = url
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val active = activeTab ?: return
                if (!url.isNullOrBlank() && url != "about:blank") active.url = url
                val title = view?.title
                if (!title.isNullOrBlank()) active.title = title
                notifyTabs()
                trimCacheIfNeeded(force = false)
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                CrashLogger.log(
                    service,
                    "WebView renderer gone (didCrash=${detail?.didCrash()})",
                    IllegalStateException("WebView render process terminated")
                )
                if (destroyed) return true
                destroyWebView()
                onToast("Renderer crash — tab reload hocche")
                service.mainHandler.post {
                    if (!destroyed) {
                        loadActive()
                        notifyTabs()
                    }
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                val active = activeTab ?: return
                if (!title.isNullOrBlank()) {
                    active.title = title
                    notifyTabs()
                }
            }

            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                if (view == null || callback == null) return
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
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
            }

            override fun onHideCustomView() {
                teardownFullscreen()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                // Camera/mic/location requests from web pages are not needed for the browser's core use.
                request?.deny()
            }
        }

        wv.setDownloadListener(DownloadListener { _, _, _, _, _ ->
            onToast("Download support Stage 2 e asbe")
        })

        return wv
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
                webView?.clearCache(true)
                CookieManager.getInstance().flush()
            }
        } catch (t: Throwable) {
            CrashLogger.log(service, "BrowserController.trimCacheIfNeeded", t)
        }
    }
}
