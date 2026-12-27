package com.arafat125ar.floating

import android.content.ClipData
import android.content.ClipboardManager
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Notes tab: unlimited notes, list -> preview -> edit, copy full note, debounced autosave, delete. */
class NotesController(
    private val service: FloatingService,
    private val container: FrameLayout
) {
    private val notes: MutableList<Note> = NotesStore.load(service)
    private var nextId: Long = (notes.maxOfOrNull { it.id } ?: 0L) + 1L
    private var editingId: Long? = null
    private var previewId: Long? = null
    private var suppressWatcher = false
    private var savePending = false
    private var textZoomPercent = 100
    private var zoomMode: ResizeMode = SettingsStore.resizeMode(service)

    private var listScroll: ScrollView? = null
    private var listContainer: LinearLayout? = null
    private var previewRoot: LinearLayout? = null
    private var previewScroll: ScrollView? = null
    private var previewTitleView: TextView? = null
    private var previewBodyView: TextView? = null
    private var editorRoot: LinearLayout? = null
    private var titleInput: EditText? = null
    private var bodyInput: EditText? = null
    private var countLabel: TextView? = null
    private var newButton: TextView? = null

    private val saveRunnable = Runnable { flushPending() }

    init {
        rebuildUi()
        showList()
    }

    fun onShown() {
        if (editingId == null && previewId == null) showList()
    }

    fun onHidden() {
        flushPending()
    }

    fun refreshTheme() {
        rebuildKeepingScreen()
    }

    fun applyTextZoom(zoomPercent: Int) {
        applyZoom(zoomPercent, SettingsStore.resizeMode(service))
    }

    fun applyZoom(zoomPercent: Int, mode: ResizeMode) {
        val clamped = zoomPercent.coerceIn(
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MIN,
            SettingsStore.EFFECTIVE_TEXT_ZOOM_MAX
        )
        if (clamped == textZoomPercent && mode == zoomMode) return
        textZoomPercent = clamped
        zoomMode = mode
        rebuildKeepingScreen()
    }

    private fun rebuildKeepingScreen() {
        flushPending()
        val currentEdit = editingId
        val currentPreview = previewId
        rebuildUi()
        val editNote = currentEdit?.let { id -> notes.firstOrNull { it.id == id } }
        val previewNote = currentPreview?.let { id -> notes.firstOrNull { it.id == id } }
        when {
            editNote != null -> openEditor(editNote)
            previewNote != null -> showPreview(previewNote)
            else -> showList()
        }
    }

    private val zoomFactor: Float get() = textZoomPercent / 100f

    /** Notes body/preview/list text: scales in BOTH and TEXT modes. */
    private fun contentSp(base: Float): Float =
        (base * (if (zoomMode.scalesText) zoomFactor else 1f)).coerceAtLeast(4f)

    /** Button/header labels: part of UI chrome, scales in BOTH and UI modes. */
    private fun uiSp(base: Float): Float =
        (base * (if (zoomMode.scalesUi) zoomFactor else 1f)).coerceAtLeast(4f)

    /** Layout spacing, buttons, cards and editor boxes: scales in BOTH and UI modes. */
    private fun scaledPx(baseDp: Int): Int {
        val density = service.resources.displayMetrics.density
        val factor = if (zoomMode.scalesUi) zoomFactor else 1f
        return (baseDp * density * factor + 0.5f).toInt().coerceAtLeast(1)
    }

    private fun dp(baseDp: Int): Int = scaledPx(baseDp)

    fun destroy() {
        flushPending()
        service.mainHandler.removeCallbacks(saveRunnable)
        container.removeAllViews()
        listScroll = null
        listContainer = null
        previewRoot = null
        previewScroll = null
        previewTitleView = null
        previewBodyView = null
        editorRoot = null
        titleInput = null
        bodyInput = null
    }

    fun flushPending() {
        service.mainHandler.removeCallbacks(saveRunnable)
        if (!savePending) return
        savePending = false
        NotesStore.save(service, notes)
    }

    private fun rebuildUi() {
        container.removeAllViews()
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = service.makeText("Notes", uiSp(13f), Palette.OVERLAY_TEXT, bold = true)
        header.addView(title)
        countLabel = service.makeText("", uiSp(10f), Palette.MUTED).apply {
            setPadding(dp(6), 0, 0, 0)
        }
        header.addView(countLabel)
        header.addView(
            View(service),
            LinearLayout.LayoutParams(0, 1, 1f)
        )
        newButton = makeMiniButton("+ New").apply {
            setOnClickListener { createNewNote() }
        }
        header.addView(
            newButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                scaledPx(28)
            )
        )

        val scroll = ScrollView(service).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val list = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        scroll.addView(
            list,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        listScroll = scroll
        listContainer = list

        // Preview mode: full title/body, selectable text, Copy whole note, separate Edit button.
        val preview = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val previewHeader = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val previewBack = makeMiniButton("← List").apply {
            setOnClickListener { showList() }
        }
        val previewCopy = makeMiniButton("Copy").apply {
            setOnClickListener { copyPreviewNote() }
        }
        val previewEdit = makeMiniButton("Edit").apply {
            setOnClickListener {
                val id = previewId ?: return@setOnClickListener
                val note = notes.firstOrNull { it.id == id } ?: return@setOnClickListener
                openEditor(note)
            }
        }
        previewHeader.addView(
            previewBack,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, scaledPx(28))
        )
        previewHeader.addView(
            View(service),
            LinearLayout.LayoutParams(0, 1, 1f)
        )
        previewHeader.addView(
            previewCopy,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                scaledPx(28)
            ).apply { marginStart = dp(4) }
        )
        previewHeader.addView(
            previewEdit,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                scaledPx(28)
            ).apply { marginStart = dp(4) }
        )
        val previewTitle = service.makeText("", contentSp(16f), Palette.TEXT, bold = true).apply {
            setTextIsSelectable(true)
            setPadding(dp(2), 0, dp(2), 0)
        }
        val previewBody = service.makeText("", contentSp(13f), Palette.TEXT).apply {
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.15f)
            setPadding(dp(2), dp(4), dp(2), dp(8))
        }
        val previewBodyScroll = ScrollView(service).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        previewBodyScroll.addView(
            previewBody,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        preview.addView(previewHeader)
        preview.addView(
            previewTitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        preview.addView(
            previewBodyScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(4)
            }
        )
        previewRoot = preview
        previewScroll = previewBodyScroll
        previewTitleView = previewTitle
        previewBodyView = previewBody

        val editor = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val editorHeader = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val back = makeMiniButton("← List").apply { setOnClickListener { backToList() } }
        val autoLabel = service.makeText("Auto-save", uiSp(9f), Palette.MUTED).apply {
            gravity = Gravity.CENTER
        }
        val delete = makeMiniButton("Delete", danger = true).apply {
            setOnClickListener { deleteCurrent() }
        }
        editorHeader.addView(back, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, scaledPx(28)))
        editorHeader.addView(autoLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        editorHeader.addView(delete, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, scaledPx(28)))

        val titleView = EditText(service).apply {
            hint = "Title"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textSize = contentSp(14f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            background = service.roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val bodyView = EditText(service).apply {
            hint = "Write note…"
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textSize = contentSp(13f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = true
            background = service.roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        titleInput = titleView
        bodyInput = bodyView
        editorRoot = editor

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!suppressWatcher) updateCurrentNote()
            }
        }
        titleView.addTextChangedListener(watcher)
        bodyView.addTextChangedListener(watcher)

        editor.addView(editorHeader)
        editor.addView(
            titleView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )
        editor.addView(
            bodyView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = dp(6) }
        )

        root.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        root.addView(
            preview,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        root.addView(
            editor,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        container.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun makeMiniButton(label: String, danger: Boolean = false): TextView {
        return service.makeText(
            label,
            uiSp(10.5f),
            if (danger) Palette.DANGER else Palette.OVERLAY_TEXT,
            bold = true
        ).apply {
            gravity = Gravity.CENTER
            background = service.roundedBg(Palette.OVERLAY_CHIP, 7f, Palette.STROKE, 1f)
            setPadding(dp(9), 0, dp(9), 0)
            isClickable = true
            isFocusable = true
        }
    }

    private fun renderList() {
        val list = listContainer ?: return
        list.removeAllViews()
        countLabel?.text = notes.size.toString()
        if (notes.isEmpty()) {
            val empty = service.makeText(
                "Kono note nei. + New chap diye prothom note likhun.",
                contentSp(12f),
                Palette.MUTED
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(12))
            }
            list.addView(
                empty,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            return
        }
        for (note in notes) {
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = service.roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { showPreview(note) }
            }
            val title = service.makeText(
                note.title.ifBlank { "Untitled" },
                contentSp(13f),
                Palette.TEXT,
                bold = true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val previewText = note.body.trim().replace('\n', ' ').take(90)
            val preview = service.makeText(
                previewText.ifBlank { "(empty)" },
                contentSp(11f),
                Palette.MUTED
            ).apply {
                setPadding(0, dp(3), 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            card.addView(title)
            card.addView(preview)
            list.addView(
                card,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(7) }
            )
        }
    }

    private fun showList() {
        editingId = null
        previewId = null
        listScroll?.visibility = View.VISIBLE
        previewRoot?.visibility = View.GONE
        editorRoot?.visibility = View.GONE
        renderList()
    }

    private fun showPreview(note: Note) {
        editingId = null
        previewId = note.id
        listScroll?.visibility = View.GONE
        editorRoot?.visibility = View.GONE
        previewRoot?.visibility = View.VISIBLE
        val title = note.title
        previewTitleView?.text = title.ifBlank { "Untitled" }
        previewTitleView?.setTextColor(if (title.isBlank()) Palette.MUTED else Palette.TEXT)
        val body = note.body
        previewBodyView?.text = body.ifBlank { "(empty note)" }
        previewBodyView?.setTextColor(if (body.isBlank()) Palette.MUTED else Palette.TEXT)
        previewScroll?.scrollTo(0, 0)
    }

    private fun openEditor(note: Note) {
        editingId = note.id
        previewId = null
        listScroll?.visibility = View.GONE
        previewRoot?.visibility = View.GONE
        editorRoot?.visibility = View.VISIBLE
        suppressWatcher = true
        titleInput?.setText(note.title)
        bodyInput?.setText(note.body)
        suppressWatcher = false
    }

    private fun createNewNote() {
        flushPending()
        val note = Note(nextId++, "", "", System.currentTimeMillis())
        notes.add(0, note)
        savePending = true
        flushPending()
        openEditor(note)
        titleInput?.requestFocus()
    }

    private fun copyPreviewNote() {
        val id = previewId ?: return
        val note = notes.firstOrNull { it.id == id } ?: return
        val title = note.title.trim()
        val body = note.body
        val text = when {
            title.isNotEmpty() && body.isNotBlank() -> "$title\n\n$body"
            title.isNotEmpty() -> title
            else -> body
        }
        if (text.isBlank()) {
            service.showToast("Note khali")
            return
        }
        try {
            val clipboard = service.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Floating note", text))
            service.showToast("Puro note copy hoyeche")
        } catch (t: Throwable) {
            CrashLogger.log(service, "NotesController.copyPreviewNote", t)
            service.showToast("Note copy kora jayni")
        }
    }

    private fun updateCurrentNote() {
        val id = editingId ?: return
        val note = notes.firstOrNull { it.id == id } ?: return
        note.title = titleInput?.text?.toString().orEmpty()
        note.body = bodyInput?.text?.toString().orEmpty()
        note.updatedAt = System.currentTimeMillis()
        savePending = true
        service.mainHandler.removeCallbacks(saveRunnable)
        service.mainHandler.postDelayed(saveRunnable, 500L)
    }

    private fun backToList() {
        val id = editingId
        if (id != null) {
            val note = notes.firstOrNull { it.id == id }
            if (note != null && note.title.isBlank() && note.body.isBlank()) {
                service.mainHandler.removeCallbacks(saveRunnable)
                savePending = false
                notes.remove(note)
                NotesStore.save(service, notes)
            } else {
                flushPending()
            }
        }
        showList()
    }

    private fun deleteCurrent() {
        val id = editingId ?: return
        service.mainHandler.removeCallbacks(saveRunnable)
        savePending = false
        notes.removeAll { it.id == id }
        NotesStore.save(service, notes)
        editingId = null
        showList()
        service.showToast("Note delete hoyeche")
    }
}
