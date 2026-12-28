package com.arafat125ar.floating

import android.content.Context

/**
 * Stores window and bubble geometry as fractions of the screen, separately for portrait and landscape.
 * Fraction order: [x, y, width, height]; x/y are top-left of the window relative to screen width/height.
 */
class OverlayGeometry(context: Context) {
    private val prefs = context.getSharedPreferences("floating_geometry", Context.MODE_PRIVATE)

    private fun suffix(landscape: Boolean): String = if (landscape) "land" else "port"

    fun loadWindow(landscape: Boolean): FloatArray {
        val s = suffix(landscape)
        val defaults = if (landscape) {
            floatArrayOf(0.17f, 0.06f, 0.66f, 0.88f)
        } else {
            floatArrayOf(0.04f, 0.10f, 0.92f, 0.64f)
        }
        return floatArrayOf(
            prefs.getFloat("x_$s", defaults[0]),
            prefs.getFloat("y_$s", defaults[1]),
            prefs.getFloat("w_$s", defaults[2]),
            prefs.getFloat("h_$s", defaults[3])
        )
    }

    fun saveWindow(landscape: Boolean, x: Float, y: Float, width: Float, height: Float) {
        val s = suffix(landscape)
        prefs.edit()
            .putFloat("x_$s", x.coerceIn(0f, 1f))
            .putFloat("y_$s", y.coerceIn(0f, 1f))
            .putFloat("w_$s", width.coerceIn(0.1f, 1f))
            .putFloat("h_$s", height.coerceIn(0.1f, 1f))
            .apply()
    }

    /** Bubble top-left position as fractions of (screen - bubble size). */
    fun loadBubble(landscape: Boolean): FloatArray {
        val s = suffix(landscape)
        val defaults = if (landscape) floatArrayOf(0.90f, 0.62f) else floatArrayOf(0.85f, 0.72f)
        return floatArrayOf(
            prefs.getFloat("bx_$s", defaults[0]),
            prefs.getFloat("by_$s", defaults[1])
        )
    }

    fun saveBubble(landscape: Boolean, x: Float, y: Float) {
        val s = suffix(landscape)
        prefs.edit()
            .putFloat("bx_$s", x.coerceIn(0f, 1f))
            .putFloat("by_$s", y.coerceIn(0f, 1f))
            .apply()
    }
}
