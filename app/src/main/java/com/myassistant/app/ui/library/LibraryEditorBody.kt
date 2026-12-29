package com.myassistant.app.ui.library

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.myassistant.app.library.MarkdownEdit
import com.myassistant.app.library.UndoStack

/**
 * What is being written, and what the toolbar can do to it. The text lives here and not in [EditorState]: copying a long
 * file into the state on every letter is what makes editors slow.
 */
@Stable class EditorController {
    internal var view: EditText? = null
    internal val undo = UndoStack()
    internal var applying = false
    private var kept: CharSequence = ""
    private var keptAt = 0

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /** Goes up with every change; watch this, not the text. */
    var changes by mutableStateOf(0L)
        private set

    /** The whole text as it is now. */
    val text: String get() = (view?.text ?: kept).toString()

    /** A file's text; forgets what could be undone. */
    fun load(text: String) {
        kept = text; keptAt = 0
        undo.clear()
        view?.let { fill(it) }
        refresh()
    }

    // Markdown only: a .txt file has no formatting, so don't show these for one.
    fun strong() = apply { t, a, z -> MarkdownEdit.wrap(t, a, z, "**") }
    fun emphasis() = apply { t, a, z -> MarkdownEdit.wrap(t, a, z, "*") }
    /** 1 to 6; the same level again makes it a plain line. */
    fun heading(level: Int) = apply { t, a, z -> MarkdownEdit.heading(t, a, z, level) }
    fun bullets() = apply { t, a, z -> MarkdownEdit.lines(t, a, z, MarkdownEdit.Lines.BULLETS) }
    fun numbers() = apply { t, a, z -> MarkdownEdit.lines(t, a, z, MarkdownEdit.Lines.NUMBERS) }
    fun quote() = apply { t, a, z -> MarkdownEdit.lines(t, a, z, MarkdownEdit.Lines.QUOTE) }

    fun undo() { undo.undo()?.let(::put) }
    fun redo() { undo.redo()?.let(::put) }

    private fun apply(make: (String, Int, Int) -> MarkdownEdit.Change) {
        val v = view ?: return
        val a = v.selectionStart.coerceAtLeast(0)
        val z = v.selectionEnd.coerceAtLeast(0)
        val c = make(v.text.toString(), minOf(a, z), maxOf(a, z))
        undo.stop() // one step of its own
        v.text.replace(c.start, c.end, c.replacement)
        undo.stop()
        v.setSelection(c.selectFrom.coerceIn(0, v.length()), c.selectTo.coerceIn(0, v.length()))
    }

    private fun put(s: UndoStack.Step) {
        val v = view ?: return
        applying = true
        try {
            v.text.replace(s.at, s.at + s.remove, s.insert)
            v.setSelection((s.at + s.insert.length).coerceIn(0, v.length()))
        } finally { applying = false }
        refresh()
    }

    internal fun refresh() { canUndo = undo.canUndo; canRedo = undo.canRedo; changes++ }

    internal fun attach(v: EditText) {
        // The next view can come before the last one is let go of (a new file gets its name when it's saved).
        view?.let { kept = it.text.toString(); keptAt = it.selectionStart.coerceAtLeast(0) }
        view = v
        fill(v)
    }

    private fun fill(v: EditText) {
        applying = true
        try { v.setText(kept); v.setSelection(keptAt.coerceIn(0, v.length())) } finally { applying = false }
    }

    internal fun detach(v: EditText) {
        if (view !== v) return
        kept = v.text.toString(); keptAt = v.selectionStart.coerceAtLeast(0)
        view = null
    }
}

/**
 * Where the file is written, as raw text. Android's own editor lays out only the lines that changed, so typing in a long
 * file stays quick. It scrolls by itself: give it the space that is left (and `imePadding()`), not a scrolling column.
 */
@Composable
fun LibraryEditorBody(
    controller: EditorController,
    look: ReaderLook,
    style: ReaderStyle,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    hint: String = "اكتب هنا",
) {
    val ctx = LocalContext.current
    val face = remember(style.font) { readerFaceOf(ctx, style.font) }
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    AndroidView(
        modifier = modifier,
        factory = { EditorView(it, controller) },
        onRelease = { controller.detach(it) },
        update = { v ->
            with(density) {
                v.setPadding(
                    contentPadding.calculateStartPadding(dir).roundToPx(), contentPadding.calculateTopPadding().roundToPx(),
                    contentPadding.calculateEndPadding(dir).roundToPx(), contentPadding.calculateBottomPadding().roundToPx(),
                )
                v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, style.size.sp.toPx())
            }
            v.typeface = face
            v.setLineSpacing(0f, style.line)
            v.setTextColor(look.text.toArgb())
            v.setHintTextColor(look.muted.toArgb())
            v.highlightColor = look.selection.toArgb()
            v.hint = hint
        },
    )
}

@SuppressLint("ViewConstructor", "AppCompatCustomView")
private class EditorView(ctx: Context, controller: EditorController) : EditText(ctx) {
    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG_RTL
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        // The keyboard isn't told to learn from what is written here, and never covers the page with its own box.
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isVerticalScrollBarEnabled = true
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setTextClassifier(android.view.textclassifier.TextClassifier.NO_OP)
        // Like the reader's: Android's "web search", "translate", "share" and other apps would send the words out.
        customSelectionActionModeCallback = object : android.view.ActionMode.Callback {
            override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu) = true
            override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean { menu.keepOnly(EDITING); return true }
            override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem) = false
            override fun onDestroyActionMode(mode: android.view.ActionMode) = Unit
        }
        controller.attach(this)
        addTextChangedListener(object : TextWatcher {
            private var removed = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                removed = if (controller.applying) "" else s.subSequence(start, start + count).toString()
            }
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (controller.applying) return
                controller.undo.changed(start, removed, s.subSequence(start, start + count).toString())
            }
            override fun afterTextChanged(s: Editable) { if (!controller.applying) controller.refresh() }
        })
    }
}

private val EDITING = setOf(android.R.id.cut, android.R.id.copy, android.R.id.paste, android.R.id.pasteAsPlainText, android.R.id.selectAll)
