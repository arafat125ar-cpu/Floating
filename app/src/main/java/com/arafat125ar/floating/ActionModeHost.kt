package com.arafat125ar.floating

import android.content.Context
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView

/**
 * Root container for the overlay window. A Service window has no Activity/DecorView action-mode
 * host, so WebView/EditText text selection otherwise gets a null ActionMode and clears the
 * selection without showing Copy/Cut/Paste. This host intercepts action-mode requests from every
 * child and renders the menu inside the floating window itself.
 */
class ActionModeHost(context: Context) : FrameLayout(context) {

    private var activeMode: OverlayActionMode? = null
    private var toolbarView: View? = null

    override fun startActionModeForChild(
        originalView: View?,
        callback: ActionMode.Callback?,
        type: Int
    ): ActionMode? = startOverlayActionMode(callback)

    override fun startActionModeForChild(
        originalView: View?,
        callback: ActionMode.Callback?
    ): ActionMode? = startOverlayActionMode(callback)

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? =
        startOverlayActionMode(callback)

    private fun startOverlayActionMode(callback: ActionMode.Callback?): ActionMode? {
        if (callback == null) return null
        activeMode?.finish()
        hideToolbar()
        val menu = try {
            PopupMenu(context, this).menu
        } catch (t: Throwable) {
            CrashLogger.log(context, "ActionModeHost.createMenu", t)
            return null
        }
        menu.clear()
        val mode = OverlayActionMode(this, context, callback, menu)
        activeMode = mode
        val created = try {
            mode.begin()
        } catch (t: Throwable) {
            CrashLogger.log(context, "ActionModeHost.begin", t)
            false
        }
        if (!created) {
            if (activeMode === mode) activeMode = null
            hideToolbar()
            return null
        }
        return mode
    }

    fun finishActionMode() {
        activeMode?.finish()
    }

    internal fun showActionToolbar(mode: OverlayActionMode) {
        if (activeMode !== mode || mode.isFinished) return
        rebuildToolbar(mode)
    }

    internal fun refreshActionToolbar(mode: OverlayActionMode) {
        if (activeMode !== mode || mode.isFinished) return
        rebuildToolbar(mode)
    }

    internal fun onActionModeFinished(mode: OverlayActionMode) {
        if (activeMode === mode) {
            activeMode = null
            hideToolbar()
        }
    }

    private fun hideToolbar() {
        val current = toolbarView
        toolbarView = null
        if (current != null) {
            try {
                removeView(current)
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    private fun rebuildToolbar(mode: OverlayActionMode) {
        hideToolbar()
        val menu = mode.actionMenu
        val items = ArrayList<MenuItem>()
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            if (item.isVisible) items.add(item)
        }
        if (items.isEmpty()) return

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(OverlayScale.px(context, 4), OverlayScale.px(context, 4), OverlayScale.px(context, 4), OverlayScale.px(context, 4))
            background = context.roundedBg(Palette.OVERLAY_BAR, 12f, Palette.STROKE, 1f)
            elevation = context.resources.displayMetrics.density * 6f * OverlayScale.factor
        }
        for (item in items) {
            val enabled = item.isEnabled
            val button = TextView(context).apply {
                text = actionLabel(item)
                textSize = OverlayScale.sp(12f)
                setTextColor(if (enabled) Palette.OVERLAY_TEXT else Palette.MUTED)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(OverlayScale.px(context, 10), OverlayScale.px(context, 7), OverlayScale.px(context, 10), OverlayScale.px(context, 7))
                background = context.roundedBg(Palette.OVERLAY_CHIP, 7f, Palette.STROKE, 1f)
                isClickable = enabled
                isEnabled = enabled
                // Keep focus on the WebView/EditText so the selection does not collapse on click.
                isFocusable = false
                setOnClickListener { mode.clickItem(item) }
            }
            row.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(OverlayScale.px(context, 2), 0, OverlayScale.px(context, 2), 0) }
            )
        }
        val close = TextView(context).apply {
            text = "✕"
            textSize = OverlayScale.sp(12f)
            setTextColor(Palette.MUTED)
            gravity = Gravity.CENTER
            contentDescription = "Close text menu"
            setPadding(OverlayScale.px(context, 9), OverlayScale.px(context, 7), OverlayScale.px(context, 9), OverlayScale.px(context, 7))
            background = context.roundedBg(Palette.OVERLAY_CHIP, 7f, Palette.STROKE, 1f)
            isClickable = true
            isFocusable = false
            setOnClickListener { mode.finish() }
        }
        row.addView(
            close,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(OverlayScale.px(context, 2), 0, OverlayScale.px(context, 2), 0) }
        )

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(
                row,
                LayoutParams(
                    LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT
                )
            )
        }
        val lp = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = OverlayScale.px(context, 38)
            leftMargin = OverlayScale.px(context, 8)
            rightMargin = OverlayScale.px(context, 8)
        }
        addView(scroll, lp)
        toolbarView = scroll
    }

    private fun actionLabel(item: MenuItem): String {
        val title = item.title?.toString()?.trim().orEmpty()
        if (title.isNotEmpty()) return title
        return when (item.itemId) {
            android.R.id.copy -> "Copy"
            android.R.id.cut -> "Cut"
            android.R.id.paste -> "Paste"
            android.R.id.pasteAsPlainText -> "Paste plain"
            android.R.id.selectAll -> "Select all"
            android.R.id.shareText -> "Share"
            android.R.id.undo -> "Undo"
            android.R.id.redo -> "Redo"
            android.R.id.autofill -> "Autofill"
            else -> item.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: "Action"
        }
    }

    internal class OverlayActionMode(
        private val host: ActionModeHost,
        private val context: Context,
        private val callback: ActionMode.Callback,
        val actionMenu: Menu
    ) : ActionMode() {

        private var finished = false
        private var titleText: CharSequence = ""
        private var subtitleText: CharSequence = ""
        private var customView: View? = null

        val isFinished: Boolean get() = finished

        fun begin(): Boolean {
            val created = try {
                callback.onCreateActionMode(this, actionMenu)
            } catch (t: Throwable) {
                CrashLogger.log(context, "OverlayActionMode.onCreateActionMode", t)
                false
            }
            if (!created || finished) {
                finished = true
                return false
            }
            try {
                callback.onPrepareActionMode(this, actionMenu)
            } catch (t: Throwable) {
                CrashLogger.log(context, "OverlayActionMode.onPrepareActionMode", t)
            }
            if (finished) return false
            host.showActionToolbar(this)
            return true
        }

        fun clickItem(item: MenuItem) {
            if (finished) return
            val handled = try {
                callback.onActionItemClicked(this, item)
            } catch (t: Throwable) {
                CrashLogger.log(context, "OverlayActionMode.onActionItemClicked", t)
                false
            }
            if (finished) return
            val title = item.title?.toString().orEmpty()
            val isSelectAll = item.itemId == android.R.id.selectAll ||
                title.contains("select all", ignoreCase = true)
            if (handled && isSelectAll) {
                invalidate()
            } else {
                finish()
            }
        }

        override fun setTitle(title: CharSequence?) {
            titleText = title ?: ""
        }

        override fun setTitle(resId: Int) {
            titleText = try {
                context.getString(resId)
            } catch (_: Throwable) {
                ""
            }
        }

        override fun setSubtitle(subtitle: CharSequence?) {
            subtitleText = subtitle ?: ""
        }

        override fun setSubtitle(resId: Int) {
            subtitleText = try {
                context.getString(resId)
            } catch (_: Throwable) {
                ""
            }
        }

        override fun setCustomView(view: View?) {
            customView = view
            host.refreshActionToolbar(this)
        }

        override fun getCustomView(): View? = customView

        override fun getMenu(): Menu = actionMenu

        override fun getMenuInflater(): MenuInflater = MenuInflater(context)

        override fun getTitle(): CharSequence = titleText

        override fun getSubtitle(): CharSequence = subtitleText

        override fun invalidate() {
            if (finished) return
            try {
                callback.onPrepareActionMode(this, actionMenu)
            } catch (t: Throwable) {
                CrashLogger.log(context, "OverlayActionMode.invalidate", t)
            }
            host.refreshActionToolbar(this)
        }

        override fun finish() {
            if (finished) return
            finished = true
            host.onActionModeFinished(this)
            try {
                callback.onDestroyActionMode(this)
            } catch (t: Throwable) {
                CrashLogger.log(context, "OverlayActionMode.onDestroyActionMode", t)
            }
        }
    }
}
