package com.arafat125ar.floating

import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Notes tab: unlimited notes, title + body, debounced autosave, delete. No search or storage UI. */
class NotesController(
    private val service: FloatingService,
    private val container: FrameLayout
) {
    private val notes: MutableList<Note> = NotesStore.load(service)
    private var nextId: Long = (notes.maxOfOrNull { it.id } ?: 0L) + 1L
    private var editingId: Long? = null
    private var suppressWatcher = false
    private var savePending = false
    private var textZoomPercent = 100

    private var listScroll: ScrollView? = null
    private var listContainer: LinearLayout? = null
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
        if (editingId == null) showList()
    }

    fun onHidden() {
        flushPending()
    }

    fun refreshTheme() {
        rebuildKeepingEditor()
    }

    fun applyTextZoom(zoomPercent: Int) {
        val clamped = zoomPercent.coerceIn(50, 250)
        if (clamped == textZoomPercent) return
        textZoomPercent = clamped
        rebuildKeepingEditor()
    }

    private fun rebuildKeepingEditor() {
        flushPending()
        val currentId = editingId
        rebuildUi()
        val note = notes.firstOrNull { it.id == currentId }
        if (note != null) {
            openEditor(note)
        } else {
            showList()
        }
    }

    private fun scaledSp(base: Float): Float = (base * textZoomPercent / 100f).coerceAtLeast(6f)

    private fun scaledPx(baseDp: Int): Int {
        val base = service.dp(baseDp)
        return maxOf(base, (base * textZoomPercent / 100f).toInt())
    }

    fun destroy() {
        flushPending()
        service.mainHandler.removeCallbacks(saveRunnable)
        container.removeAllViews()
        listScroll = null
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
            setPadding(service.dp(8), service.dp(8), service.dp(8), service.dp(8))
        }

        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = service.makeText("Notes", scaledSp(13f), Palette.OVERLAY_TEXT, bold = true)
        header.addView(title)
        countLabel = service.makeText("", scaledSp(10f), Palette.MUTED).apply {
            setPadding(service.dp(6), 0, 0, 0)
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
            setPadding(0, service.dp(8), 0, 0)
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

        val editor = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val editorHeader = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, service.dp(8), 0, 0)
        }
        val back = makeMiniButton("← List").apply { setOnClickListener { backToList() } }
        val autoLabel = service.makeText("Auto-save", scaledSp(9f), Palette.MUTED).apply {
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
            textSize = scaledSp(14f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            background = service.roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(service.dp(10), service.dp(8), service.dp(10), service.dp(8))
        }
        val bodyView = EditText(service).apply {
            hint = "Write note…"
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textSize = scaledSp(13f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = true
            background = service.roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(service.dp(10), service.dp(8), service.dp(10), service.dp(8))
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
            ).apply { topMargin = service.dp(6) }
        )
        editor.addView(
            bodyView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = service.dp(6) }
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
            scaledSp(10.5f),
            if (danger) Palette.DANGER else Palette.OVERLAY_TEXT,
            bold = true
        ).apply {
            gravity = Gravity.CENTER
            background = service.roundedBg(Palette.OVERLAY_CHIP, 7f, Palette.STROKE, 1f)
            setPadding(service.dp(9), 0, service.dp(9), 0)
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
                scaledSp(12f),
                Palette.MUTED
            ).apply {
                gravity = Gravity.CENTER
                setPadding(service.dp(12), service.dp(28), service.dp(12), service.dp(12))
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
                setPadding(service.dp(10), service.dp(8), service.dp(10), service.dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { openEditor(note) }
            }
            val title = service.makeText(
                note.title.ifBlank { "Untitled" },
                scaledSp(13f),
                Palette.TEXT,
                bold = true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val previewText = note.body.trim().replace('\n', ' ').take(90)
            val preview = service.makeText(
                previewText.ifBlank { "(empty)" },
                scaledSp(11f),
                Palette.MUTED
            ).apply {
                setPadding(0, service.dp(3), 0, 0)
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
                ).apply { bottomMargin = service.dp(7) }
            )
        }
    }

    private fun showList() {
        editingId = null
        listScroll?.visibility = View.VISIBLE
        editorRoot?.visibility = View.GONE
        renderList()
    }

    private fun openEditor(note: Note) {
        editingId = note.id
        listScroll?.visibility = View.GONE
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
