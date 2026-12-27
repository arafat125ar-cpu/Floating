package com.arafat125ar.floating

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Scales floating-window chrome (top bar/toolbar/buttons/status/action menu) together with the Aa
 * size control. Web pages and Notes content use full zoom (20–500%); native overlay chrome is
 * capped to a safe range and also fits inside narrow floating windows without clipping controls.
 */
object OverlayScale {
    private const val MIN_FACTOR = 0.65f
    private const val MAX_FACTOR = 1.5f
    // Base width of the top bar (drag + 3 mode icons + Aa + minimize + close + margins).
    private const val BASE_TOPBAR_WIDTH_DP = 228f

    @Volatile
    var factor: Float = 1f
        private set

    fun reset() {
        factor = 1f
    }

    fun updateForZoom(zoomPercent: Int, windowWidthPx: Int = 0, density: Float = 1f) {
        var next = (zoomPercent / 100f).coerceIn(MIN_FACTOR, MAX_FACTOR)
        if (windowWidthPx > 0 && density > 0f) {
            val widthDp = windowWidthPx / density
            val fit = widthDp / BASE_TOPBAR_WIDTH_DP
            next = minOf(next, fit.coerceAtLeast(MIN_FACTOR))
        }
        factor = next.coerceIn(MIN_FACTOR, MAX_FACTOR)
    }

    fun px(context: Context, baseDp: Int): Int =
        (baseDp * context.resources.displayMetrics.density * factor + 0.5f)
            .toInt()
            .coerceAtLeast(1)

    fun sp(baseSp: Float): Float = (baseSp * factor).coerceAtLeast(4f)
}

object Palette {
    var BG = 0xFF0F1115.toInt()
        private set
    var SURFACE = 0xFF1A1D24.toInt()
        private set
    var SURFACE_2 = 0xFF232733.toInt()
        private set
    var STROKE = 0xFF2E3444.toInt()
        private set
    var TEXT = 0xFFF4F6FB.toInt()
        private set
    var MUTED = 0xFF9AA3B2.toInt()
        private set
    var ACCENT = 0xFF4F8CFF.toInt()
        private set
    var MINT = 0xFF37D6B0.toInt()
        private set
    var DANGER = 0xFFFF5C6C.toInt()
        private set
    var WARN = 0xFFFFB84D.toInt()
        private set
    var OK = 0xFF42D392.toInt()
        private set
    var OVERLAY = 0xF2121622.toInt()
        private set
    var OVERLAY_BAR = 0xFF1B2133.toInt()
        private set
    var OVERLAY_CHIP = 0xFF283149.toInt()
        private set
    var OVERLAY_TEXT = 0xFFEAF0FF.toInt()
        private set
    var CARD = 0xFF171B24.toInt()
        private set
    var isDark: Boolean = true
        private set

    fun applyTheme(dark: Boolean) {
        isDark = dark
        if (dark) {
            BG = 0xFF0F1115.toInt()
            SURFACE = 0xFF1A1D24.toInt()
            SURFACE_2 = 0xFF232733.toInt()
            STROKE = 0xFF2E3444.toInt()
            TEXT = 0xFFF4F6FB.toInt()
            MUTED = 0xFF9AA3B2.toInt()
            ACCENT = 0xFF4F8CFF.toInt()
            MINT = 0xFF37D6B0.toInt()
            DANGER = 0xFFFF5C6C.toInt()
            WARN = 0xFFFFB84D.toInt()
            OK = 0xFF42D392.toInt()
            OVERLAY = 0xF2121622.toInt()
            OVERLAY_BAR = 0xFF1B2133.toInt()
            OVERLAY_CHIP = 0xFF283149.toInt()
            OVERLAY_TEXT = 0xFFEAF0FF.toInt()
            CARD = 0xFF171B24.toInt()
        } else {
            BG = 0xFFF4F6FB.toInt()
            SURFACE = 0xFFFFFFFF.toInt()
            SURFACE_2 = 0xFFE9EEF7.toInt()
            STROKE = 0xFFD3DBEA.toInt()
            TEXT = 0xFF141A26.toInt()
            MUTED = 0xFF5D687B.toInt()
            ACCENT = 0xFF2F6FE4.toInt()
            MINT = 0xFF0F9A82.toInt()
            DANGER = 0xFFD9364A.toInt()
            WARN = 0xFFB36A00.toInt()
            OK = 0xFF12805C.toInt()
            OVERLAY = 0xF7FFFFFF.toInt()
            OVERLAY_BAR = 0xFFFFFFFF.toInt()
            OVERLAY_CHIP = 0xFFE6EDF9.toInt()
            OVERLAY_TEXT = 0xFF162033.toInt()
            CARD = 0xFFFFFFFF.toInt()
        }
    }
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

fun Context.roundedBg(
    color: Int,
    radiusDp: Float,
    strokeColor: Int? = null,
    strokeDp: Float = 1f
): GradientDrawable {
    val density = resources.displayMetrics.density
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density
        setColor(color)
        if (strokeColor != null) {
            setStroke((strokeDp * density + 0.5f).toInt(), strokeColor)
        }
    }
}

fun Context.makeText(
    text: String,
    sizeSp: Float = 14f,
    color: Int = Palette.TEXT,
    bold: Boolean = false
): TextView {
    return TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
}

fun Context.card(): LinearLayout {
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(Palette.CARD, 18f, Palette.STROKE, 1f)
        val p = dp(16)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) }
    }
}

fun Context.cardTitle(parent: LinearLayout, title: String): TextView {
    val tv = makeText(title, 15f, Palette.TEXT, bold = true)
    tv.setPadding(0, 0, 0, dp(10))
    parent.addView(tv)
    return tv
}

fun Context.primaryButton(label: String, color: Int = Palette.ACCENT): TextView {
    return makeText(label, 14f, 0xFFFFFFFF.toInt(), bold = true).apply {
        gravity = Gravity.CENTER
        background = roundedBg(color, 12f)
        val py = dp(11)
        val px = dp(14)
        setPadding(px, py, px, py)
        isClickable = true
        isFocusable = true
    }
}

fun Context.secondaryButton(label: String): TextView {
    return makeText(label, 13f, Palette.TEXT, bold = true).apply {
        gravity = Gravity.CENTER
        background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
        val py = dp(9)
        val px = dp(12)
        setPadding(px, py, px, py)
        isClickable = true
        isFocusable = true
    }
}
