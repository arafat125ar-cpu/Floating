package com.arafat125ar.floating

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

object Palette {
    const val BG = 0xFF0F1115.toInt()
    const val SURFACE = 0xFF1A1D24.toInt()
    const val SURFACE_2 = 0xFF232733.toInt()
    const val STROKE = 0xFF2E3444.toInt()
    const val TEXT = 0xFFF4F6FB.toInt()
    const val MUTED = 0xFF9AA3B2.toInt()
    const val ACCENT = 0xFF4F8CFF.toInt()
    const val MINT = 0xFF37D6B0.toInt()
    const val DANGER = 0xFFFF5C6C.toInt()
    const val WARN = 0xFFFFB84D.toInt()
    const val OK = 0xFF42D392.toInt()
    const val OVERLAY = 0xF2121622.toInt()
    const val OVERLAY_BAR = 0xFF1B2133.toInt()
    const val OVERLAY_CHIP = 0xFF283149.toInt()
    const val OVERLAY_TEXT = 0xFFEAF0FF.toInt()
    const val CARD = 0xFF171B24.toInt()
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
