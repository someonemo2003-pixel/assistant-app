package com.myassistant.app.library

/**
 * What was typed, so it can be taken back. Letters typed one after another go together, up to a space or a new line.
 * Keeps changes and not copies of the text, up to [maxChars] letters in all.
 */
class UndoStack(private val maxChars: Int = 2_000_000, private val maxSteps: Int = 1_000) {
    /** At [at], take out [remove] letters and put [insert] in. */
    class Step(val at: Int, val remove: Int, val insert: String)

    private class Edit(val at: Int, val removed: String, var added: String) { val size get() = removed.length + added.length }

    private val past = ArrayDeque<Edit>()
    private val future = ArrayDeque<Edit>()
    private var size = 0
    private var open = false

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun changed(at: Int, removed: String, added: String) {
        if (removed == added) return
        size -= future.sumOf { it.size }
        future.clear()
        val last = past.lastOrNull()
        // The keyboard sends the whole word again with every letter: only what really changed counts.
        val same = removed.commonPrefixWith(added).length
        val gone = removed.substring(same)
        val new = added.substring(same)
        val place = at + same
        if (open && last != null && gone.isEmpty() && new.length <= 2 && place == last.at + last.added.length && last.added.lastOrNull()?.isWhitespace() != true) {
            last.added += new
        } else past.addLast(Edit(place, gone, new))
        size += gone.length + new.length
        open = gone.isEmpty() && new.isNotEmpty()
        while (past.size > 1 && (size > maxChars || past.size > maxSteps)) size -= past.removeFirst().size
    }

    /** The next change is a step of its own. */
    fun stop() { open = false }

    fun undo(): Step? {
        val e = past.removeLastOrNull() ?: return null
        open = false
        future.addLast(e)
        return Step(e.at, e.added.length, e.removed)
    }

    fun redo(): Step? {
        val e = future.removeLastOrNull() ?: return null
        open = false
        past.addLast(e)
        return Step(e.at, e.removed.length, e.added)
    }

    fun clear() { past.clear(); future.clear(); size = 0; open = false }
}
