package com.arafat125ar.floating

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Translate tab: embeds the normal Google Translate web page (no API key). */
class TranslateController(
    private val service: FloatingService,
    private val container: FrameLayout
) {
    private var rootView: LinearLayout? = null
    private var barView: LinearLayout? = null
    private var labelView: TextView? = null
    private var swapButton: TextView? = null
    private var reloadButton: TextView? = null
    private var webView: WebView? = null
    private var lastUrl: String = ""
    private var active = false
    private var textZoom: Int = 100
    private var appliedDark: Boolean = Palette.isDark

    init {
        buildUi()
        refreshLanguageLabel()
    }

    fun onShown() {
        refreshLanguages()
    }

    fun onHidden() {
        // Pause handled through setActive() from the service.
    }

    fun setActive(shouldPlay: Boolean) {
        active = shouldPlay
        val wv = webView ?: return
        try {
            if (shouldPlay) {
                wv.resumeTimers()
                wv.onResume()
            } else {
                wv.evaluateJavascript(
                    "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})}catch(e){}})()",
                    null
                )
                wv.onPause()
            }
        } catch (t: Throwable) {
            CrashLogger.log(service, "TranslateController.setActive", t)
        }
    }

    fun refreshLanguages() {
        val source = SettingsStore.sourceLang(service)
        val target = SettingsStore.targetLang(service)
        labelView?.text = "${Languages.name(source)} → ${Languages.name(target)}"
        val url = buildUrl(source, target)
        val wv = webView ?: return
        if (url != lastUrl || wv.url.isNullOrBlank()) {
            lastUrl = url
            wv.loadUrl(url)
        }
    }

    fun applyTextZoom(zoomPercent: Int) {
        val clamped = zoomPercent.coerceIn(
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MIN,
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MAX
        )
        textZoom = clamped
        val wv = webView ?: return
        try {
            wv.settings.textZoom = clamped
        } catch (t: Throwable) {
            CrashLogger.log(service, "TranslateController.applyTextZoom", t)
        }
    }

    fun refreshTheme() {
        val dark = Palette.isDark
        if (dark != appliedDark) {
            appliedDark = dark
            val currentUrl = try {
                webView?.url
            } catch (_: Throwable) {
                null
            } ?: lastUrl
            destroy()
            buildUi()
            refreshLanguageLabel()
            applyTextZoom(textZoom)
            if (currentUrl.isNotBlank() && currentUrl != "about:blank") {
                lastUrl = currentUrl
                webView?.loadUrl(currentUrl)
            }
            setActive(active)
            return
        }
        styleChrome()
    }

    private fun styleChrome() {
        barView?.background = service.roundedBg(Palette.OVERLAY_BAR, 8f, Palette.STROKE, 1f)
        labelView?.setTextColor(Palette.OVERLAY_TEXT)
        styleSmallButton(swapButton)
        styleSmallButton(reloadButton)
    }

    fun destroy() {
        val wv = webView
        webView = null
        if (wv != null) {
            try {
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            } catch (t: Throwable) {
                CrashLogger.log(service, "TranslateController.destroy", t)
            }
        }
        container.removeAllViews()
        rootView = null
    }

    private fun styleSmallButton(button: TextView?) {
        button ?: return
        button.setTextColor(Palette.OVERLAY_TEXT)
        button.background = service.roundedBg(Palette.OVERLAY_CHIP, 6f, Palette.STROKE, 1f)
    }

    private fun buildUrl(source: String, target: String): String {
        return "https://translate.google.com/?sl=${Uri.encode(source)}&tl=${Uri.encode(target)}&op=translate"
    }

    private fun refreshLanguageLabel() {
        val source = SettingsStore.sourceLang(service)
        val target = SettingsStore.targetLang(service)
        labelView?.text = "${Languages.name(source)} → ${Languages.name(target)}"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildUi() {
        container.removeAllViews()
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(service.dp(6), service.dp(6), service.dp(6), service.dp(6))
        }
        rootView = root

        val bar = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = service.roundedBg(Palette.OVERLAY_BAR, 8f, Palette.STROKE, 1f)
            setPadding(service.dp(8), service.dp(2), service.dp(3), service.dp(2))
        }
        barView = bar
        val label = service.makeText("", 10.5f, Palette.OVERLAY_TEXT, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        labelView = label
        val swap = smallButton("⇄ Swap").apply {
            setOnClickListener {
                SettingsStore.swapLanguages(service)
                refreshLanguages()
                service.showToast("Language swap hoyeche")
            }
        }
        swapButton = swap
        val reload = smallButton("⟳").apply {
            setOnClickListener { webView?.reload() }
        }
        reloadButton = reload
        reload.contentDescription = "Reload translate"
        bar.addView(
            label,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(
            swap,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                service.dp(26)
            ).apply { marginStart = service.dp(4) }
        )
        bar.addView(
            reload,
            LinearLayout.LayoutParams(
                service.dp(30),
                service.dp(26)
            ).apply { marginStart = service.dp(3) }
        )

        val wv = WebView(WebAppearance.themedContext(service, Palette.isDark))
        webView = wv
        wv.setBackgroundColor(Palette.BG)
        val settings = wv.settings
        settings.textZoom = textZoom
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

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri: Uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
                if (scheme == "http" || scheme == "https" || scheme == "about") return false
                service.showToast("External app link block kora holo")
                return true
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                request?.deny()
            }
        }

        root.addView(
            bar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                service.dp(31)
            ).apply { bottomMargin = service.dp(5) }
        )
        root.addView(
            wv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        container.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun smallButton(label: String): TextView {
        return service.makeText(label, 10f, Palette.OVERLAY_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = service.roundedBg(Palette.OVERLAY_CHIP, 6f, Palette.STROKE, 1f)
            setPadding(service.dp(8), 0, service.dp(8), 0)
            isClickable = true
            isFocusable = true
            maxLines = 1
        }
    }
}
