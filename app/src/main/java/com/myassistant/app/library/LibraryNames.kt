package com.myassistant.app.library

/** File and folder names that Android and Files take as they are (pure, for tests). */
object LibraryNames {
    /** Bytes, not letters: an Arabic letter takes two. */
    const val MAX_BYTES = 255
    // Letters that turn the reading order around can make "gnp.exe" look like something else.
    private val HIDDEN = Regex("[\\u0000-\\u001F\\u007F\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val BAD = Regex("[/\\\\:*?\"<>|]")

    /** The name as typed, tidied; throws BAD_NAME when it can't be used. */
    fun check(name: String): String {
        val n = name.replace(HIDDEN, "").trim()
        if (n.isEmpty() || BAD.containsMatchIn(n) || n.startsWith('.') || n.endsWith('.') || n.toByteArray().size > MAX_BYTES) throw LibraryException(LibraryProblem.BAD_NAME)
        return n
    }

    /** A name another app gave: made usable instead of refused. */
    fun clean(name: String?, fallback: String): String {
        val n = name.orEmpty().substringAfterLast('/').replace(HIDDEN, "").replace(BAD, "_").trim().trimStart('.').trimEnd('.', ' ')
        return fit(n.ifEmpty { fallback })
    }

    /** Cut to the size allowed; the end that says what the file is stays. */
    fun fit(name: String, extra: String = ""): String {
        val (base, ext) = split(name)
        val room = MAX_BYTES - ext.toByteArray().size - extra.toByteArray().size
        val out = StringBuilder()
        var used = 0
        var i = 0
        while (i < base.length) {
            val cp = base.codePointAt(i)
            val s = String(Character.toChars(cp))
            val n = s.toByteArray().size
            if (used + n > room) break
            out.append(s); used += n; i += s.length
        }
        return out.toString().trimEnd() + extra + ext
    }

    /** "ملف.txt" → "ملف" and ".txt". */
    fun split(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || name.length - dot > 12) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    /** The first of "x (2).md", "x (3).md"… that isn't taken. Files doesn't tell "A.md" from "a.md". */
    fun free(name: String, taken: Collection<String>): String {
        val low = taken.mapTo(HashSet()) { it.lowercase() }
        if (name.lowercase() !in low) return name
        for (i in 2..10_000) { val n = fit(name, " ($i)"); if (n.lowercase() !in low) return n }
        throw LibraryException(LibraryProblem.NAME_TAKEN)
    }
}
