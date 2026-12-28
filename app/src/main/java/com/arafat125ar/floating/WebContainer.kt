package com.arafat125ar.floating

import android.content.Context
import android.widget.FrameLayout

/**
 * Browser WebView host that lets BrowserController adjust child constraints before they are
 * measured, so a window-size change cannot expose an intermediate landscape WebView size.
 */
class WebContainer(context: Context) : FrameLayout(context) {
    var beforeMeasure: ((width: Int, height: Int) -> Unit)? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        if (width > 0 && height > 0) beforeMeasure?.invoke(width, height)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
