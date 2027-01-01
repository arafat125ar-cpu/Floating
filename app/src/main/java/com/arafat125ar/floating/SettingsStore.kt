package com.arafat125ar.floating

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.util.Base64
import java.net.URI

data class Bookmark(val title: String, val url: String)

/** What the Aa size control edits. Only UI mode touches the floating window / Notes. */
enum class ResizeMode(val key: String, val label: String, val shortLabel: String) {
    WEB_BOTH("web_both", "Web text + elements", "T+W"),
    WEB_TEXT("web_text", "Web text only", "T"),
    WEB_ELEMENTS("web_elements", "Web elements only", "W"),
    UI("ui", "UI text only", "UI");

    val editsWebText: Boolean get() = this == WEB_BOTH || this == WEB_TEXT
    val editsWebElements: Boolean get() = this == WEB_BOTH || this == WEB_ELEMENTS
    val editsUi: Boolean get() = this == UI

    fun next(): ResizeMode = when (this) {
        WEB_BOTH -> WEB_TEXT
        WEB_TEXT -> WEB_ELEMENTS
        WEB_ELEMENTS -> UI
        UI -> WEB_BOTH
    }

    companion object {
        fun fromKey(key: String?): ResizeMode = when (key) {
            // Old Build 14/15 keys.
            "both" -> WEB_BOTH
            "text" -> WEB_TEXT
            "ui" -> UI
            else -> entries.firstOrNull { it.key == key } ?: WEB_BOTH
        }
    }
}

object SettingsStore {
    private const val PREFS = "floating_settings"
    private const val KEY_HOME = "homepage"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_SOURCE_LANG = "lang_source"
    private const val KEY_TARGET_LANG = "lang_target"
    private const val KEY_THEME = "theme"
    private const val KEY_NOTIFY_ASKED = "notify_asked"
    private const val KEY_TEXT_ZOOM_BASE = "text_zoom_base"
    private const val KEY_UI_ZOOM_BASE = "ui_zoom_base"
    private const val KEY_WEB_ELEMENT_ZOOM_BASE = "web_element_zoom_base"
    private const val KEY_TEXT_ZOOM_STEP = "text_zoom_step"
    private const val KEY_AUTO_TEXT_ZOOM = "auto_text_zoom"
    private const val KEY_RESIZE_MODE = "resize_mode"
    private const val KEY_SITE_VIEWPORT = "site_viewport_json"
    private const val KEY_SITE_ZOOM = "site_zoom_json"
    private const val KEY_YT_DEFAULT_SPEED = "yt_default_speed"
    private const val KEY_YT_DEFAULT_QUALITY = "yt_default_quality"
    private const val KEY_YT_DEFAULT_CAPTIONS = "yt_default_captions"
    private const val KEY_YT_DEFAULT_AUTOPLAY = "yt_default_autoplay"
    private const val KEY_BUBBLE_SIZE = "bubble_size_dp"
    private const val KEY_BUBBLE_OPACITY = "bubble_opacity_pct"
    private const val KEY_BUBBLE_LABEL = "bubble_label"
    private const val KEY_HOME_MIGRATED = "home_migrated_v2"
    private const val KEY_ZOOM_SAFE_MIGRATED = "zoom_safe_v3"
    private const val KEY_GOOGLE_BOOKMARK_MIGRATED = "google_bookmark_v1"
    private const val KEY_FULLSCREEN_SCALE_REVERTED = "fullscreen_scale_reverted_v1"
    private const val OLD_DEFAULT_HOME = "https://www.youtube.com/"

    // Empty homepage means the built-in floating bookmark homepage.
    const val DEFAULT_HOMEPAGE = ""
    const val DEFAULT_TEXT_ZOOM_BASE = 100
    const val DEFAULT_TEXT_ZOOM_STEP = 5
    const val TEXT_ZOOM_MIN = 30
    const val TEXT_ZOOM_MAX = 300
    const val EFFECTIVE_TEXT_ZOOM_MIN = 20
    const val EFFECTIVE_TEXT_ZOOM_MAX = 500
    const val TEXT_ZOOM_STEP_MIN = 1
    const val TEXT_ZOOM_STEP_MAX = 50
    const val BUBBLE_SIZE_MIN = 40
    const val BUBBLE_SIZE_MAX = 96
    const val BUBBLE_SIZE_DEFAULT = 58
    const val BUBBLE_OPACITY_MIN = 30
    const val BUBBLE_OPACITY_MAX = 100
    const val BUBBLE_OPACITY_DEFAULT = 100
    const val BUBBLE_LABEL_DEFAULT = "F"
    const val BUBBLE_LABEL_MAX_CHARS = 2
    const val DEFAULT_SOURCE_LANG = "auto"
    const val DEFAULT_TARGET_LANG = "bn"
    const val THEME_SYSTEM = "system"
    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"

    private val DEFAULT_BOOKMARKS = listOf(
        Bookmark("YouTube", "https://www.youtube.com/"),
        Bookmark("Facebook", "https://www.facebook.com/"),
        Bookmark("Instagram", "https://www.instagram.com/"),
        Bookmark("ChatGPT", "https://chatgpt.com/"),
        Bookmark("Google", "https://www.google.com/")
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun migrateHomepage(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_HOME_MIGRATED, false)) return
        val edit = p.edit().putBoolean(KEY_HOME_MIGRATED, true)
        if (p.getString(KEY_HOME, null) == OLD_DEFAULT_HOME) edit.remove(KEY_HOME)
        edit.apply()
    }

    /** One-time repair for the Build 15 huge-text bug; later changes are preserved again. */
    fun migrateZoomDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_ZOOM_SAFE_MIGRATED, false)) return
        p.edit()
            .putBoolean(KEY_ZOOM_SAFE_MIGRATED, true)
            .putInt(KEY_TEXT_ZOOM_BASE, DEFAULT_TEXT_ZOOM_BASE)
            .putInt(KEY_UI_ZOOM_BASE, DEFAULT_TEXT_ZOOM_BASE)
            .putBoolean(KEY_AUTO_TEXT_ZOOM, true)
            .putString(KEY_RESIZE_MODE, ResizeMode.WEB_BOTH.key)
            .apply()
    }

    /** One-time default bookmark addition for users who already saved a bookmark list. */
    fun migrateDefaultBookmarks(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_GOOGLE_BOOKMARK_MIGRATED, false)) return
        val edit = p.edit().putBoolean(KEY_GOOGLE_BOOKMARK_MIGRATED, true)
        val raw = p.getString(KEY_BOOKMARKS, null)
        if (!raw.isNullOrBlank()) {
            val list = bookmarks(context).toMutableList()
            if (list.isNotEmpty() && list.none { siteKeyForUrl(it.url) == "google.com" }) {
                list.add(Bookmark("Google", "https://www.google.com/"))
                edit.putString(KEY_BOOKMARKS, encodeBookmarks(list))
            }
        }
        edit.apply()
    }

    /**
     * One-time cleanup for the removed Build 48-53 Fullscreen % feature. Earlier builds stored a
     * per-site "fullScale" field inside site_viewport_json plus a fullscreen diagnostic session.
     * Remove only those keys; keep each site's enabled/minH/holdH/minW values untouched.
     */
    fun migrateRemoveFullscreenScale(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_FULLSCREEN_SCALE_REVERTED, false)) return
        val edit = p.edit().putBoolean(KEY_FULLSCREEN_SCALE_REVERTED, true)
        val raw = p.getString(KEY_SITE_VIEWPORT, null)
        if (!raw.isNullOrBlank()) {
            try {
                val root = org.json.JSONObject(raw)
                val keys = root.keys()
                var changed = false
                while (keys.hasNext()) {
                    val obj = root.optJSONObject(keys.next()) ?: continue
                    for (legacyKey in listOf(
                        "fullScale",
                        "fullscreenScalePct",
                        "fullscreenPercent",
                        "savedPct"
                    )) {
                        if (obj.has(legacyKey)) {
                            obj.remove(legacyKey)
                            changed = true
                        }
                    }
                }
                if (changed) edit.putString(KEY_SITE_VIEWPORT, root.toString())
            } catch (_: Throwable) {
                // Corrupt or unreadable JSON: leave prefs alone; cleanup is best-effort.
            }
        }
        edit.apply()
        try {
            // Diagnostic log file written only by the removed fullscreen feature.
            context.getSharedPreferences("floating_fullscreen_diag", Context.MODE_PRIVATE)
                .edit().clear().apply()
        } catch (_: Throwable) {
            // Ignore. Harmless if the old debug file remains.
        }
    }

    /** Per-site CSS viewport floor: the page sees a larger viewport, the WebView is scaled down. */
    data class SiteViewportConfig(
        val enabled: Boolean,
        val minCssHeightPx: Int,
        val holdCssHeightPx: Int,
        val minCssWidthPx: Int = 0
    ) {
        fun normalized(): SiteViewportConfig {
            val minH = minCssHeightPx.coerceIn(200, 1200)
            return copy(
                minCssHeightPx = minH,
                holdCssHeightPx = holdCssHeightPx.coerceIn(minH, 1400),
                minCssWidthPx = minCssWidthPx.coerceIn(0, 1600)
            )
        }
    }

    /** Appearance of the round F bubble shown after minimizing the floating window. */
    data class BubbleAppearance(
        val sizeDp: Int = BUBBLE_SIZE_DEFAULT,
        val opacityPct: Int = BUBBLE_OPACITY_DEFAULT,
        val label: String = BUBBLE_LABEL_DEFAULT
    ) {
        fun normalized(): BubbleAppearance {
            val cleanLabel = label.trim()
                .ifEmpty { BUBBLE_LABEL_DEFAULT }
                .take(BUBBLE_LABEL_MAX_CHARS)
            return copy(
                sizeDp = sizeDp.coerceIn(BUBBLE_SIZE_MIN, BUBBLE_SIZE_MAX),
                opacityPct = opacityPct.coerceIn(BUBBLE_OPACITY_MIN, BUBBLE_OPACITY_MAX),
                label = cleanLabel
            )
        }
    }

    fun bubbleAppearance(context: Context): BubbleAppearance {
        val p = prefs(context)
        return BubbleAppearance(
            sizeDp = p.getInt(KEY_BUBBLE_SIZE, BUBBLE_SIZE_DEFAULT),
            opacityPct = p.getInt(KEY_BUBBLE_OPACITY, BUBBLE_OPACITY_DEFAULT),
            label = p.getString(KEY_BUBBLE_LABEL, null) ?: BUBBLE_LABEL_DEFAULT
        ).normalized()
    }

    fun setBubbleAppearance(context: Context, appearance: BubbleAppearance) {
        val value = appearance.normalized()
        prefs(context).edit()
            .putInt(KEY_BUBBLE_SIZE, value.sizeDp)
            .putInt(KEY_BUBBLE_OPACITY, value.opacityPct)
            .putString(KEY_BUBBLE_LABEL, value.label)
            .apply()
    }

    fun resetBubbleAppearance(context: Context) {
        prefs(context).edit()
            .remove(KEY_BUBBLE_SIZE)
            .remove(KEY_BUBBLE_OPACITY)
            .remove(KEY_BUBBLE_LABEL)
            .apply()
    }

    /** Per-site text/element zoom bases. UI zoom stays global-only. */
    data class SiteZoomOverride(val textZoom: Int, val elementZoom: Int)

    /** Defaults applied to every YouTube.com visit (per-tab speed can override speed only). */
    data class YoutubeDefaults(
        val speed: Float,
        val quality: String,
        val captions: String,
        val autoplay: String
    )

    const val DEFAULT_YT_SPEED = 1.0f
    const val DEFAULT_YT_QUALITY = "auto"
    const val DEFAULT_YT_CAPTIONS = "default"
    const val DEFAULT_YT_AUTOPLAY = "default"

    val YT_SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    val YT_QUALITY_OPTIONS = listOf(
        "auto" to "Auto (recommended)",
        "tiny" to "144p",
        "small" to "240p",
        "medium" to "360p",
        "large" to "480p",
        "hd720" to "720p",
        "hd1080" to "1080p",
        "hd1440" to "1440p",
        "hd2160" to "2160p"
    )
    val YT_TOGGLE_OPTIONS = listOf(
        "default" to "Default (site)",
        "off" to "Off",
        "on" to "On"
    )

    fun youtubeDefaults(context: Context): YoutubeDefaults {
        val p = prefs(context)
        val rawSpeed = p.getFloat(KEY_YT_DEFAULT_SPEED, DEFAULT_YT_SPEED)
        val speed = if (rawSpeed.isFinite()) rawSpeed.coerceIn(0.25f, 2.0f) else DEFAULT_YT_SPEED
        val quality = p.getString(KEY_YT_DEFAULT_QUALITY, DEFAULT_YT_QUALITY) ?: DEFAULT_YT_QUALITY
        val captions = p.getString(KEY_YT_DEFAULT_CAPTIONS, DEFAULT_YT_CAPTIONS) ?: DEFAULT_YT_CAPTIONS
        val autoplay = p.getString(KEY_YT_DEFAULT_AUTOPLAY, DEFAULT_YT_AUTOPLAY) ?: DEFAULT_YT_AUTOPLAY
        return YoutubeDefaults(
            speed = speed,
            quality = if (YT_QUALITY_OPTIONS.any { it.first == quality }) quality else DEFAULT_YT_QUALITY,
            captions = if (captions == "on" || captions == "off") captions else DEFAULT_YT_CAPTIONS,
            autoplay = if (autoplay == "on" || autoplay == "off") autoplay else DEFAULT_YT_AUTOPLAY
        )
    }

    fun setYoutubeDefaults(context: Context, defaults: YoutubeDefaults) {
        val speed = if (defaults.speed.isFinite()) {
            defaults.speed.coerceIn(0.25f, 2.0f)
        } else {
            DEFAULT_YT_SPEED
        }
        val quality = if (YT_QUALITY_OPTIONS.any { it.first == defaults.quality }) {
            defaults.quality
        } else {
            DEFAULT_YT_QUALITY
        }
        val captions = if (defaults.captions == "on" || defaults.captions == "off") {
            defaults.captions
        } else {
            DEFAULT_YT_CAPTIONS
        }
        val autoplay = if (defaults.autoplay == "on" || defaults.autoplay == "off") {
            defaults.autoplay
        } else {
            DEFAULT_YT_AUTOPLAY
        }
        prefs(context).edit()
            .putFloat(KEY_YT_DEFAULT_SPEED, speed)
            .putString(KEY_YT_DEFAULT_QUALITY, quality)
            .putString(KEY_YT_DEFAULT_CAPTIONS, captions)
            .putString(KEY_YT_DEFAULT_AUTOPLAY, autoplay)
            .apply()
    }

    fun resetYoutubeDefaults(context: Context) {
        prefs(context).edit()
            .remove(KEY_YT_DEFAULT_SPEED)
            .remove(KEY_YT_DEFAULT_QUALITY)
            .remove(KEY_YT_DEFAULT_CAPTIONS)
            .remove(KEY_YT_DEFAULT_AUTOPLAY)
            .apply()
    }

    private val DEFAULT_SITE_VIEWPORTS = mapOf(
        "facebook.com" to SiteViewportConfig(true, 420, 450),
        "instagram.com" to SiteViewportConfig(true, 420, 450),
        "chatgpt.com" to SiteViewportConfig(true, 420, 450),
        "google.com" to SiteViewportConfig(true, 420, 450)
    )

    fun siteDisplayName(siteKey: String): String = when (siteKey) {
        "facebook.com" -> "Facebook"
        "instagram.com" -> "Instagram"
        "chatgpt.com" -> "ChatGPT"
        "youtube.com" -> "YouTube"
        "google.com" -> "Google"
        else -> siteKey
    }

    /**
     * Canonical per-site key: subdomains collapse to one entry so m.facebook.com and
     * www.facebook.com share the same saved settings.
     */
    fun siteKeyForUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val host = try {
            Uri.parse(url).host?.lowercase() ?: return null
        } catch (_: Throwable) {
            return null
        }
        val bare = host.removePrefix("www.")
        return when {
            bare == "facebook.com" || bare.endsWith(".facebook.com") ||
                bare == "fb.com" || bare.endsWith(".fb.com") ||
                bare == "fb.me" || bare.endsWith(".fb.me") -> "facebook.com"
            bare == "instagram.com" || bare.endsWith(".instagram.com") ||
                bare == "instagr.am" -> "instagram.com"
            bare == "chatgpt.com" || bare.endsWith(".chatgpt.com") ||
                bare == "chat.openai.com" || bare.endsWith(".chat.openai.com") -> "chatgpt.com"
            bare == "youtube.com" || bare.endsWith(".youtube.com") ||
                bare == "youtu.be" -> "youtube.com"
            else -> bare
        }
    }

    /** Default tuning for any bookmarked site: enabled, 420 / 450. */
    fun defaultSiteViewport(siteKey: String): SiteViewportConfig? =
        if (siteKey.isBlank()) null
        else DEFAULT_SITE_VIEWPORTS[siteKey] ?: SiteViewportConfig(true, 420, 450)

    /** Unique canonical site keys in current bookmark order, for the Per-site tuning UI. */
    fun bookmarkedSiteKeys(context: Context): List<String> {
        val keys = LinkedHashSet<String>()
        for (bookmark in bookmarks(context)) {
            val key = siteKeyForUrl(bookmark.url) ?: continue
            if (key.isNotBlank()) keys.add(key)
        }
        return keys.toList()
    }

    /**
     * Viewport config used by the browser for a host. Every non-YouTube site gets the default
     * 420/450 floor automatically. A saved per-site override is only honoured while that site is
     * currently bookmarked, because the Per-site tuning controls are bookmark-backed.
     */
    fun browserSiteViewport(context: Context, siteKey: String): SiteViewportConfig? {
        if (siteKey.isBlank() || siteKey == "youtube.com") return null
        if (bookmarkedSiteKeys(context).contains(siteKey)) {
            val stored = readSiteViewports(context)[siteKey]
            if (stored != null) return if (stored.enabled) stored else null
        }
        val config = defaultSiteViewport(siteKey) ?: SiteViewportConfig(true, 420, 450)
        return if (config.enabled) config else null
    }

    private fun readSiteViewports(context: Context): LinkedHashMap<String, SiteViewportConfig> {
        val result = LinkedHashMap<String, SiteViewportConfig>()
        val raw = prefs(context).getString(KEY_SITE_VIEWPORT, null)
        if (raw.isNullOrBlank()) return result
        try {
            val root = org.json.JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                result[key] = SiteViewportConfig(
                    enabled = obj.optBoolean("enabled", true),
                    minCssHeightPx = obj.optInt("minH", 420),
                    holdCssHeightPx = obj.optInt("holdH", 450),
                    minCssWidthPx = obj.optInt("minW", 0)
                ).normalized()
            }
        } catch (_: Throwable) {
            // Corrupted JSON: fall back to defaults.
        }
        return result
    }

    fun siteViewport(context: Context, siteKey: String): SiteViewportConfig? =
        readSiteViewports(context)[siteKey] ?: defaultSiteViewport(siteKey)

    fun setSiteViewport(context: Context, siteKey: String, config: SiteViewportConfig) {
        val map = readSiteViewports(context)
        map[siteKey] = config.normalized()
        writeSiteViewports(context, map)
    }

    fun clearSiteViewport(context: Context, siteKey: String) {
        val map = readSiteViewports(context)
        map.remove(siteKey)
        writeSiteViewports(context, map)
    }

    fun clearAllSiteViewports(context: Context) {
        prefs(context).edit().remove(KEY_SITE_VIEWPORT).apply()
    }

    private fun writeSiteViewports(context: Context, map: Map<String, SiteViewportConfig>) {
        val root = org.json.JSONObject()
        for ((key, config) in map) {
            root.put(
                key,
                org.json.JSONObject()
                    .put("enabled", config.enabled)
                    .put("minH", config.minCssHeightPx)
                    .put("holdH", config.holdCssHeightPx)
                    .put("minW", config.minCssWidthPx)
            )
        }
        prefs(context).edit().putString(KEY_SITE_VIEWPORT, root.toString()).apply()
    }

    fun siteZoomOverride(context: Context, siteKey: String?): SiteZoomOverride? {
        if (siteKey.isNullOrBlank()) return null
        val root = readSiteZoomJson(context).optJSONObject(siteKey) ?: return null
        return SiteZoomOverride(
            textZoom = root.optInt("text", DEFAULT_TEXT_ZOOM_BASE)
                .coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX),
            elementZoom = root.optInt("elements", DEFAULT_TEXT_ZOOM_BASE)
                .coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)
        )
    }

    fun setSiteZoomOverride(
        context: Context,
        siteKey: String?,
        textZoom: Int,
        elementZoom: Int
    ) {
        if (siteKey.isNullOrBlank()) return
        val root = readSiteZoomJson(context)
        root.put(
            siteKey,
            org.json.JSONObject()
                .put("text", textZoom.coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX))
                .put("elements", elementZoom.coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX))
        )
        prefs(context).edit().putString(KEY_SITE_ZOOM, root.toString()).apply()
    }

    fun clearSiteZoomOverride(context: Context, siteKey: String?) {
        if (siteKey.isNullOrBlank()) return
        val root = readSiteZoomJson(context)
        root.remove(siteKey)
        prefs(context).edit().putString(KEY_SITE_ZOOM, root.toString()).apply()
    }

    fun clearAllSiteZoomOverrides(context: Context) {
        prefs(context).edit().remove(KEY_SITE_ZOOM).apply()
    }

    private fun readSiteZoomJson(context: Context): org.json.JSONObject {
        val raw = prefs(context).getString(KEY_SITE_ZOOM, null)
        if (raw.isNullOrBlank()) return org.json.JSONObject()
        return try {
            org.json.JSONObject(raw)
        } catch (_: Throwable) {
            org.json.JSONObject()
        }
    }

    fun homepage(context: Context): String {
        return prefs(context).getString(KEY_HOME, null)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_HOMEPAGE
    }

    fun setHomepage(context: Context, url: String) {
        prefs(context).edit().putString(KEY_HOME, url).apply()
    }

    fun textZoomBase(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_ZOOM_BASE, DEFAULT_TEXT_ZOOM_BASE)
            .coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)

    fun setTextZoomBase(context: Context, zoom: Int): Int {
        val clamped = zoom.coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)
        prefs(context).edit().putInt(KEY_TEXT_ZOOM_BASE, clamped).apply()
        return clamped
    }

    /** Seeds the independent values once, then never overwrites them again. */
    fun ensureZoomValuesInitialized(context: Context) {
        val p = prefs(context)
        val edit = p.edit()
        if (!p.contains(KEY_UI_ZOOM_BASE)) {
            edit.putInt(KEY_UI_ZOOM_BASE, textZoomBase(context))
        }
        if (!p.contains(KEY_WEB_ELEMENT_ZOOM_BASE)) {
            // Build <=16 used the UI value as the whole-page CSS zoom; keep that look.
            edit.putInt(KEY_WEB_ELEMENT_ZOOM_BASE, uiZoomBase(context))
        }
        edit.apply()
    }

    /** Floating-window / Notes text scale. Never changed by web-only modes. */
    fun uiZoomBase(context: Context): Int =
        prefs(context).getInt(KEY_UI_ZOOM_BASE, DEFAULT_TEXT_ZOOM_BASE)
            .coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)

    fun setUiZoomBase(context: Context, zoom: Int): Int {
        val clamped = zoom.coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)
        prefs(context).edit().putInt(KEY_UI_ZOOM_BASE, clamped).apply()
        return clamped
    }

    /** Web page elements: buttons, images, layout. */
    fun webElementZoomBase(context: Context): Int =
        prefs(context).getInt(KEY_WEB_ELEMENT_ZOOM_BASE, DEFAULT_TEXT_ZOOM_BASE)
            .coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)

    fun setWebElementZoomBase(context: Context, zoom: Int): Int {
        val clamped = zoom.coerceIn(TEXT_ZOOM_MIN, TEXT_ZOOM_MAX)
        prefs(context).edit().putInt(KEY_WEB_ELEMENT_ZOOM_BASE, clamped).apply()
        return clamped
    }

    fun textZoomStep(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_ZOOM_STEP, DEFAULT_TEXT_ZOOM_STEP)
            .coerceIn(TEXT_ZOOM_STEP_MIN, TEXT_ZOOM_STEP_MAX)

    fun setTextZoomStep(context: Context, step: Int): Int {
        val clamped = step.coerceIn(TEXT_ZOOM_STEP_MIN, TEXT_ZOOM_STEP_MAX)
        prefs(context).edit().putInt(KEY_TEXT_ZOOM_STEP, clamped).apply()
        return clamped
    }

    fun autoTextZoom(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_TEXT_ZOOM, true)

    fun setAutoTextZoom(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_TEXT_ZOOM, enabled).apply()
    }

    fun resizeMode(context: Context): ResizeMode =
        ResizeMode.fromKey(prefs(context).getString(KEY_RESIZE_MODE, ResizeMode.WEB_BOTH.key))

    fun setResizeMode(context: Context, mode: ResizeMode) {
        prefs(context).edit().putString(KEY_RESIZE_MODE, mode.key).apply()
    }

    fun bookmarks(context: Context): List<Bookmark> {
        val raw = prefs(context).getString(KEY_BOOKMARKS, null) ?: return DEFAULT_BOOKMARKS
        val result = ArrayList<Bookmark>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val parts = line.split("|", limit = 2)
            if (parts.size == 2) {
                try {
                    val title = String(Base64.decode(parts[0], Base64.NO_WRAP), Charsets.UTF_8)
                    val url = String(Base64.decode(parts[1], Base64.NO_WRAP), Charsets.UTF_8)
                    if (url.isNotBlank()) result.add(Bookmark(title, url))
                } catch (_: IllegalArgumentException) {
                    // Ignore a corrupted bookmark line.
                }
            }
        }
        return result
    }

    private fun encodeBookmarks(bookmarks: List<Bookmark>): String {
        return bookmarks.joinToString("\n") { bm ->
            val t = Base64.encodeToString(bm.title.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val u = Base64.encodeToString(bm.url.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            "$t|$u"
        }
    }

    fun setBookmarks(context: Context, bookmarks: List<Bookmark>) {
        prefs(context).edit().putString(KEY_BOOKMARKS, encodeBookmarks(bookmarks)).apply()
    }

    fun addBookmark(context: Context, bookmark: Bookmark) {
        val list = bookmarks(context).toMutableList()
        list.removeAll { it.url.equals(bookmark.url, ignoreCase = true) }
        list.add(0, bookmark)
        setBookmarks(context, list)
    }

    fun removeBookmark(context: Context, bookmark: Bookmark) {
        val list = bookmarks(context).toMutableList()
        list.removeAll { it.url == bookmark.url && it.title == bookmark.title }
        setBookmarks(context, list)
    }

    fun sourceLang(context: Context): String =
        Languages.normalizeSource(prefs(context).getString(KEY_SOURCE_LANG, DEFAULT_SOURCE_LANG))

    fun targetLang(context: Context): String =
        Languages.normalizeTarget(prefs(context).getString(KEY_TARGET_LANG, DEFAULT_TARGET_LANG))

    fun setLanguages(context: Context, source: String, target: String) {
        prefs(context).edit()
            .putString(KEY_SOURCE_LANG, Languages.normalizeSource(source))
            .putString(KEY_TARGET_LANG, Languages.normalizeTarget(target))
            .apply()
    }

    fun swapLanguages(context: Context) {
        val source = sourceLang(context)
        val target = targetLang(context)
        if (source == Languages.AUTO) {
            setLanguages(context, target, Languages.fallbackTargetDifferentFrom(target))
        } else {
            setLanguages(context, target, source)
        }
    }

    fun theme(context: Context): String {
        val value = prefs(context).getString(KEY_THEME, THEME_SYSTEM) ?: THEME_SYSTEM
        return if (value == THEME_DARK || value == THEME_LIGHT || value == THEME_SYSTEM) value else THEME_SYSTEM
    }

    fun effectiveDark(context: Context): Boolean {
        return when (theme(context)) {
            THEME_DARK -> true
            THEME_LIGHT -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    fun setTheme(context: Context, theme: String) {
        prefs(context).edit().putString(KEY_THEME, theme).apply()
    }

    fun wasNotificationAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFY_ASKED, false)

    fun setNotificationAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIFY_ASKED, true).apply()
    }

    fun normalizeUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.contains(' ') || trimmed.contains('\n')) return null
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase()
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) candidate else null
        } catch (_: Exception) {
            null
        }
    }

    fun displayHost(url: String): String {
        return try {
            val uri = URI(url)
            uri.host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
    }
}
