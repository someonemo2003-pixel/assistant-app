package com.myassistant.app.library

/** What a file in the library is, from its name (a provider's own type for .md files is often wrong). */
enum class DocKind {
    FOLDER, MARKDOWN, TEXT, PDF, DOCX,
    /** Shown, but opened by another app. */
    OTHER;

    /** Nova can change it. */
    val editable get() = this == MARKDOWN || this == TEXT

    companion object {
        fun of(name: String): DocKind = when (name.substringAfterLast('.', "").lowercase()) {
            "md", "markdown" -> MARKDOWN
            "txt" -> TEXT
            "pdf" -> PDF
            "docx" -> DOCX
            else -> OTHER
        }
    }
}

/** Why something in the library didn't work. */
enum class LibraryProblem {
    /** Android no longer lets Nova into the folder: pick it again. */
    NO_ACCESS,
    NOT_FOUND, READ_ONLY, NO_SPACE, TOO_BIG,
    /** Damaged, or not what its name says. */
    BROKEN,
    /** Locked with a password. */
    PROTECTED,
    NAME_TAKEN, BAD_NAME,
    /** Another app changed the file since it was opened. */
    CHANGED_OUTSIDE,
    /** The file's old encoding can't hold some of the new letters. */
    CANT_ENCODE,
    UNSUPPORTED, FAILED,
}

/**
 * The only error that leaves the library's own code. It says what kind of thing went wrong and nothing else: Android's own
 * errors carry file names and paths, and Nova's fault reports end up in the chat.
 */
class LibraryException(val problem: LibraryProblem) : Exception(problem.name)

/** Part of a file's text, by its place in the raw text: from [start] up to (not including) [end]. */
data class TextSpan(val start: Int, val end: Int) {
    val length get() = end - start
    fun overlaps(other: TextSpan) = start < other.end && other.start < end
}

enum class BlockKind { PARAGRAPH, HEADING, QUOTE, BULLET, NUMBERED, CODE, RULE }

enum class InlineKind { STRONG, EMPHASIS, STRIKE, CODE, LINK }

/** Formatting inside a block, by place in its shown text. */
data class Inline(val kind: InlineKind, val start: Int, val end: Int)

/**
 * Where each shown letter is in the raw text. Kept as runs, so a long file costs a few numbers and not one per letter.
 * Run i starts at [shown]\[i] in the shown text and at [raw]\[i] in the raw text.
 */
class SourceMap(private val shown: IntArray, private val raw: IntArray) {
    /** The raw place of the shown letter at [index]. */
    fun rawAt(index: Int): Int {
        val i = run(shown, index)
        return raw[i] + (index - shown[i])
    }

    /** The shown place of [offset]; a place inside hidden marks ("**") goes to the letter after them. */
    fun shownAt(offset: Int): Int {
        val i = run(raw, offset)
        val at = shown[i] + (offset - raw[i]).coerceAtLeast(0)
        return if (i + 1 < shown.size) minOf(at, shown[i + 1]) else at
    }

    private fun run(starts: IntArray, value: Int): Int {
        var lo = 0
        var hi = starts.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= value) lo = mid else hi = mid - 1
        }
        return lo
    }
}

/** One paragraph, heading, list line… as it's shown. [source] is all of it in the raw text, marks included. */
class DocBlock(
    val kind: BlockKind,
    /** Heading 1 to 6; how deep a list line or quote is, from 0. */
    val level: Int,
    val text: String,
    val inlines: List<Inline>,
    val source: TextSpan,
    val map: SourceMap,
    /** What a list line starts with ("•", "3."). */
    val marker: String? = null,
)

/** A line of the contents list. [offset] is where its heading is in the raw text. */
data class OutlineEntry(val title: String, val level: Int, val offset: Int)

/** What the reader lays out as one piece: a heading alone, or the paragraphs up to the next one (long runs are cut). */
class DocSection(val index: Int, val blocks: List<DocBlock>) {
    val source = TextSpan(blocks.first().source.start, blocks.last().source.end)
    val heading get() = blocks.first().takeIf { it.kind == BlockKind.HEADING }
}

enum class MarkKind { HIGHLIGHT, NOTE, BOOKMARK }

/** Something the reader left on a text. Kept in Nova only: the file itself never changes. */
data class Mark(
    val id: Long,
    val kind: MarkKind,
    /** Where it is now; null = the text around it changed and it waits to be put back by hand. */
    val at: TextSpan?,
    /** The words it was put on. */
    val quote: String,
    val note: String = "",
    /** Which of the reader's highlight colours, from 0. */
    val color: Int = 0,
    val created: Long = 0,
)
