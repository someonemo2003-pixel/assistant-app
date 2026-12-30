package com.myassistant.app.ui.library

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.myassistant.app.R
import com.myassistant.app.library.BlockKind
import com.myassistant.app.library.DocSection
import com.myassistant.app.library.InlineKind
import com.myassistant.app.library.Mark
import com.myassistant.app.library.MarkKind
import com.myassistant.app.library.TextSpan
import kotlinx.coroutines.flow.conflate
import kotlin.math.roundToInt

/** Colours and spacing of the text itself; the screen makes it from Lunar's tokens. */
@Immutable data class ReaderLook(
    val text: Color, val muted: Color, val heading: Color, val link: Color,
    val quoteBar: Color, val codeBack: Color,
    /** One per colour a highlight can have. */
    val highlights: List<Color>,
    /** The line under words that carry a note. */
    val note: Color,
    val hit: Color, val currentHit: Color, val selection: Color,
    val paragraphGap: Dp = 12.dp,
)

/** What the user asked to do with the words they selected. */
enum class MarkWish { HIGHLIGHT, NOTE, BOOKMARK, PLACE }

/** Moves the text and says where it is. Make it with `remember(reader.key) { ReaderScroller() }`. */
@Stable class ReaderScroller {
    internal val list = LazyListState()
    internal var target by mutableStateOf<Pair<Int, Boolean>?>(null)
    internal val views = HashMap<Int, SectionView>()

    /** 0..1, for the progress line. Read it in a draw or layer block. */
    var progress by mutableFloatStateOf(0f)
        internal set

    /** The raw place at the top of the screen. */
    var offset by mutableIntStateOf(0)
        internal set

    /** Goes to a raw place: a heading, a mark, a search hit. */
    fun jumpTo(offset: Int, smooth: Boolean = false) { target = offset to smooth }
}

/**
 * The text of the open file. It lays out only what is near the screen, so a very long file opens as fast as a short one.
 * Android's own text view draws each piece: selecting, copying, the magnifier and TalkBack work as in any app, and what
 * was selected can be found again in the file.
 *
 * Everything around it (bars, contents, sheets, colours) belongs to the screen.
 */
@Composable
fun LibraryReaderBody(
    reader: ReaderState,
    look: ReaderLook,
    scroller: ReaderScroller,
    onSelection: (wish: MarkWish, at: TextSpan, words: String) -> Unit,
    onMark: (Mark) -> Unit,
    onTap: () -> Unit,
    onReadAt: (offset: Int, progress: Float) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    header: (@Composable () -> Unit)? = null,
) {
    val sections = reader.sections
    if (sections.isEmpty()) return
    val lead = if (header == null) 0 else 1
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val face = remember(reader.style.font) { readerFaceOf(ctx, reader.style.font) }
    val measures = remember(reader.style, density, look) {
        with(density) { Measures(reader.style.size.sp.toPx(), look.paragraphGap.toPx(), 1.dp.toPx()) }
    }
    val select by rememberUpdatedState(onSelection)
    val tapMark by rememberUpdatedState(onMark)
    val tap by rememberUpdatedState(onTap)
    val readAt by rememberUpdatedState(onReadAt)
    val end = sections.last().source.end.coerceAtLeast(1)

    LazyColumn(modifier, state = scroller.list, contentPadding = contentPadding) {
        if (header != null) item(key = "header") { header() }
        items(sections, key = { it.index }, contentType = { it.heading != null }) { s ->
            val base = remember(s, look, measures) { SectionText(s, look, measures) }
            val marks = remember(s, reader.marks) { reader.marks.filter { m -> m.at?.overlaps(s.source) == true && m.kind != MarkKind.BOOKMARK } }
            val hits = remember(s, reader.find) { reader.find?.hits.orEmpty().filter { it.overlaps(s.source) } }
            val current = reader.find?.let { it.hits.getOrNull(it.current) }?.takeIf { it.overlaps(s.source) }
            val shown = remember(base, marks, hits, current) { base.with(marks, hits, current, look) }
            AndroidView(
                factory = { SectionView(it) },
                modifier = Modifier.fillMaxWidth(),
                onReset = { v -> scroller.views.values.remove(v); v.clear() },
                onRelease = { v -> scroller.views.values.remove(v) },
                update = { v ->
                    scroller.views.values.remove(v)
                    scroller.views[s.index] = v
                    v.bind(shown, base, marks, face, measures.size, reader.style.line, look, reader.placing != null)
                    v.onWish = { w, at, words -> select(w, at, words) }
                    v.onMark = { tapMark(it) }
                    v.onPlainTap = { tap() }
                },
            )
        }
    }

    // Where the last reading stopped, once per file.
    LaunchedEffect(reader.key, scroller) { if (reader.start > 0 && scroller.target == null) scroller.jumpTo(reader.start) }

    // A new size or font moves every line: stay at the same words.
    val style = reader.style
    val laidOut = remember(reader.key) { arrayOf(style) }
    LaunchedEffect(style) {
        if (laidOut[0] != style) { laidOut[0] = style; scroller.jumpTo(scroller.offset) }
    }

    val target = scroller.target
    LaunchedEffect(target, sections) {
        val (offset, smooth) = target ?: return@LaunchedEffect
        val i = sections.indexOfLast { it.source.start <= offset }.coerceAtLeast(0)
        scroller.list.scrollToItem(i + lead)
        // The piece is measured in the next frame; only then is the line inside it known.
        var view = scroller.views[sections[i].index]
        var frames = 0
        while (view?.layout == null && frames++ < 10) { withFrameNanos { }; view = scroller.views[sections[i].index] }
        view?.topOf(offset)?.takeIf { it > 0 }?.let { y -> if (smooth) scroller.list.animateScrollBy(y.toFloat()) else scroller.list.scrollBy(y.toFloat()) }
        scroller.target = null
    }

    LaunchedEffect(scroller, sections) {
        snapshotFlow { Triple(scroller.list.firstVisibleItemIndex, scroller.list.firstVisibleItemScrollOffset, scroller.list.canScrollForward) }.conflate().collect { (item, y, more) ->
            if (scroller.target != null) return@collect
            val i = item - lead
            val s = sections.getOrNull(i.coerceAtLeast(0)) ?: return@collect
            val at = if (i < 0) 0 else scroller.views[s.index]?.offsetAt(y) ?: s.source.start
            // A file that fits on the screen counts as read once it's open.
            val part = if (!more) 1f else (at.toFloat() / end).coerceIn(0f, 1f)
            scroller.offset = at
            scroller.progress = part
            readAt(at, part)
        }
    }
}

private class Measures(val size: Float, val gap: Float, val dp: Float)

/** Plex and the phone's own fonts, with a real bold instead of a thickened one. */
internal fun readerFaceOf(ctx: Context, font: ReaderFont): Typeface = when (font) {
    ReaderFont.PLEX -> runCatching {
        val r = ctx.resources
        val family = FontFamily.Builder(Font.Builder(r, R.font.plex_arabic_regular).setWeight(400).build())
            .addFont(Font.Builder(r, R.font.plex_arabic_bold).setWeight(700).build()).build()
        Typeface.CustomFallbackBuilder(family).setSystemFallback("sans-serif").build()
    }.getOrDefault(Typeface.DEFAULT)
    ReaderFont.SYSTEM_SERIF -> Typeface.SERIF
    ReaderFont.SYSTEM -> Typeface.DEFAULT
}

/** One section as styled text, and the way from its letters to the file's and back. */
private class SectionText(val section: DocSection, look: ReaderLook, m: Measures) {
    private val starts = IntArray(section.blocks.size)
    private val text: SpannableString

    init {
        val sb = StringBuilder()
        section.blocks.forEachIndexed { i, b ->
            if (i > 0) sb.append('\n')
            starts[i] = sb.length
            // An empty line would take the next one's style.
            sb.append(b.text.ifEmpty { "\u200B" })
        }
        text = SpannableString(sb)
        section.blocks.forEachIndexed { i, b ->
            val from = starts[i]
            val to = if (i + 1 < starts.size) starts[i + 1] else text.length
            fun put(span: Any) = text.setSpan(span, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val step = 20 * m.dp
            when (b.kind) {
                BlockKind.HEADING -> {
                    put(AbsoluteSizeSpan((m.size * HEADINGS[(b.level - 1).coerceIn(0, 5)]).roundToInt()))
                    put(StyleSpan(Typeface.BOLD)); put(ForegroundColorSpan(look.heading.toArgb()))
                }
                BlockKind.QUOTE -> { put(BarSpan(look.quoteBar.toArgb(), (3 * m.dp).roundToInt(), (14 * m.dp).roundToInt(), b.level + 1)); put(ForegroundColorSpan(look.muted.toArgb())) }
                BlockKind.BULLET, BlockKind.NUMBERED -> put(MarkerSpan(b.marker ?: "•", (step * b.level).roundToInt(), (if (b.kind == BlockKind.BULLET) step else step * 1.5f).roundToInt()))
                BlockKind.CODE -> { put(TypefaceSpan("monospace")); put(BackgroundColorSpan(look.codeBack.toArgb())) }
                BlockKind.RULE -> put(ForegroundColorSpan(look.muted.toArgb()))
                BlockKind.PARAGRAPH -> Unit
            }
            val tight = b.kind == BlockKind.CODE && section.blocks.getOrNull(i + 1)?.kind == BlockKind.CODE
            put(GapSpan((if (tight) 0f else m.gap).roundToInt()))
            for (x in b.inlines) {
                val span: Any = when (x.kind) {
                    InlineKind.STRONG -> StyleSpan(Typeface.BOLD)
                    InlineKind.EMPHASIS -> StyleSpan(Typeface.ITALIC)
                    InlineKind.STRIKE -> StrikethroughSpan()
                    InlineKind.CODE -> TypefaceSpan("monospace")
                    InlineKind.LINK -> ForegroundColorSpan(look.link.toArgb())
                }
                val a = (from + x.start).coerceIn(from, to)
                val z = (from + x.end).coerceIn(a, to)
                if (z > a) text.setSpan(span, a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    fun with(marks: List<Mark>, hits: List<TextSpan>, current: TextSpan?, look: ReaderLook): Spannable {
        if (marks.isEmpty() && hits.isEmpty()) return text
        val out = SpannableString(text)
        fun put(span: Any, at: TextSpan) { shown(at)?.let { (a, z) -> out.setSpan(span, a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
        for (mark in marks) {
            val at = mark.at ?: continue
            look.highlights.getOrNull(mark.color.coerceIn(0, (look.highlights.size - 1).coerceAtLeast(0)))?.let { put(BackgroundColorSpan(it.toArgb()), at) }
            if (mark.note.isNotBlank()) put(UnderlineSpan(), at)
        }
        for (h in hits) put(BackgroundColorSpan((if (h == current) look.currentHit else look.hit).toArgb()), h)
        return out
    }

    /** Where a piece of the raw text is on this section's screen text. */
    fun shown(at: TextSpan): Pair<Int, Int>? {
        val a = shownAt(at.start)
        val z = shownAt((at.end - 1).coerceAtLeast(at.start)) + 1
        return (a to z.coerceAtMost(text.length)).takeIf { it.second > it.first }
    }

    fun shownAt(raw: Int): Int {
        val i = section.blocks.indexOfLast { it.source.start <= raw }.coerceAtLeast(0)
        val b = section.blocks[i]
        return starts[i] + b.map.shownAt(raw).coerceIn(0, b.text.length)
    }

    fun rawAt(shown: Int): Int {
        var i = starts.indexOfLast { it <= shown }.coerceAtLeast(0)
        val b = section.blocks[i]
        return b.map.rawAt((shown - starts[i]).coerceIn(0, b.text.length)).coerceIn(b.source.start, b.source.end)
    }

    private companion object { val HEADINGS = floatArrayOf(1.55f, 1.35f, 1.2f, 1.1f, 1.05f, 1f) }
}

/** Space under a paragraph. */
private class GapSpan(private val gap: Int) : LineHeightSpan {
    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
        if (text is Spanned && end >= text.getSpanEnd(this)) { fm.descent += gap; fm.bottom += gap }
    }
}

/** A list line: its sign in the margin, on the side the line itself starts from. */
private class MarkerSpan(private val marker: String, private val indent: Int, private val width: Int) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = indent + width
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!first || (text as? Spanned)?.getSpanStart(this) != start) return
        val align = p.textAlign
        p.textAlign = if (dir > 0) Paint.Align.LEFT else Paint.Align.RIGHT
        c.drawText(marker, (x + dir * indent).toFloat(), baseline.toFloat(), p)
        p.textAlign = align
    }
}

/** The line beside a quote. */
private class BarSpan(private val color: Int, private val bar: Int, private val gap: Int, private val depth: Int) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = (bar + gap) * depth
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        val old = p.color
        val style = p.style
        p.color = color; p.style = Paint.Style.FILL
        for (i in 0 until depth) {
            val a = x + dir * i * (bar + gap)
            c.drawRect(minOf(a, a + dir * bar).toFloat(), top.toFloat(), maxOf(a, a + dir * bar).toFloat(), bottom.toFloat(), p)
        }
        p.color = old; p.style = style
    }
}

/** One section on the screen. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class SectionView(ctx: Context) : TextView(ctx) {
    var onWish: (MarkWish, TextSpan, String) -> Unit = { _, _, _ -> }
    var onMark: (Mark) -> Unit = {}
    var onPlainTap: () -> Unit = {}
    private var base: Any? = null
    private var marks: List<Mark> = emptyList()
    private var placing = false
    private var downX = 0f
    private var downY = 0f

    init {
        includeFontPadding = false
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG_RTL
        textAlignment = View.TEXT_ALIGNMENT_TEXT_START
        breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        setPadding(0, 0, 0, 0)
        setTextIsSelectable(true)
        setTextClassifier(android.view.textclassifier.TextClassifier.NO_OP) // no guessing about the words, no smart actions
        setOnClickListener {
            if (hasSelection()) return@setOnClickListener
            val hit = markAt(downX, downY)
            if (hit != null) onMark(hit) else onPlainTap()
        }
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (placing) menu.add(Menu.NONE, WISH + MarkWish.PLACE.ordinal, 0, "حط التعليق هنا")
                else {
                    menu.add(Menu.NONE, WISH + MarkWish.HIGHLIGHT.ordinal, 0, "ظلّل")
                    menu.add(Menu.NONE, WISH + MarkWish.NOTE.ordinal, 1, "علّق")
                    menu.add(Menu.NONE, WISH + MarkWish.BOOKMARK.ordinal, 2, "علامة")
                }
                return true
            }

            /** Only Nova's own items and copy: Android adds "web search", "translate" and other apps, which would send the words out. */
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.keepOnly(setOf(android.R.id.copy, android.R.id.selectAll) + (WISH..WISH + 10))
                return true
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val wish = MarkWish.entries.getOrNull(item.itemId - WISH) ?: return false
                val t = base as? SectionText ?: return false
                val a = minOf(selectionStart, selectionEnd)
                val z = maxOf(selectionStart, selectionEnd)
                if (a in 0 until z) onWish(wish, TextSpan(t.rawAt(a), t.rawAt(z - 1) + 1), text.subSequence(a, z).toString())
                mode.finish()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }
    }

    fun bind(shown: CharSequence, source: Any, marks: List<Mark>, face: Typeface, size: Float, line: Float, look: ReaderLook, placing: Boolean) {
        base = source
        this.marks = marks
        this.placing = placing
        if (typeface !== face) typeface = face
        if (textSize != size) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
        if (lineSpacingMultiplier != line) setLineSpacing(0f, line)
        setTextColor(look.text.toArgb())
        highlightColor = look.selection.toArgb()
        isAccessibilityHeading = (source as? SectionText)?.section?.heading != null
        if (this.tag !== shown) { tag = shown; setText(shown, BufferType.SPANNABLE) }
    }

    fun clear() { tag = null; base = null; marks = emptyList(); text = null }

    /** A view taken from the pool forgets that it can be selected until it's told again. */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isEnabled = false
        isEnabled = true
    }

    /**
     * The page scrolls, never the text inside a piece: a piece is always as tall as its words. Android moves selectable text
     * to its cursor by itself, and for a reused piece it did that before the piece had a size: the words went off its side
     * and only their empty space stayed on the page.
     */
    override fun scrollTo(x: Int, y: Int) = super.scrollTo(0, 0)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y }
        return super.onTouchEvent(event)
    }

    private fun markAt(x: Float, y: Float): Mark? {
        val l = layout ?: return null
        val t = base as? SectionText ?: return null
        val at = l.getOffsetForHorizontal(l.getLineForVertical(y.toInt()), x)
        return marks.lastOrNull { m -> m.at?.let { t.shown(it) }?.let { (a, z) -> at in a until z } == true }
    }

    fun topOf(raw: Int): Int? {
        val l = layout ?: return null
        val t = base as? SectionText ?: return null
        return l.getLineTop(l.getLineForOffset(t.shownAt(raw).coerceIn(0, text.length)))
    }

    fun offsetAt(y: Int): Int? {
        val l = layout ?: return null
        val t = base as? SectionText ?: return null
        return t.rawAt(l.getLineStart(l.getLineForVertical(y)))
    }

    private companion object { const val WISH = 0x4e00 }
}

internal fun Menu.keepOnly(ids: Set<Int>) = (size() - 1 downTo 0).map { getItem(it) }.filter { it.itemId !in ids }.forEach { it.isVisible = false; removeItem(it.itemId) }
