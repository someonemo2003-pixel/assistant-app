package com.myassistant.app.library

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** How a file's text is written: what it needs to be saved the way it was found. */
data class TextFormat(val charset: Charset, val bom: Boolean, val newline: String) {
    companion object { val DEFAULT = TextFormat(Charsets.UTF_8, false, "\n") }
}

/** A file's text with every line ending in \n, and how to write it back. [original] is the text exactly as in the file. */
class DecodedText(val text: String, val format: TextFormat, val original: String)

/** Bytes to text and back without changing what the user didn't touch (pure, for tests). */
object TextCodec {
    private val ARABIC: Charset? = runCatching { Charset.forName("windows-1256") }.getOrNull()

    fun decode(bytes: ByteArray): DecodedText {
        fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
        val (charset, skip) = when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> Charsets.UTF_8 to 3
            at(0) == 0xFF && at(1) == 0xFE -> Charsets.UTF_16LE to 2
            at(0) == 0xFE && at(1) == 0xFF -> Charsets.UTF_16BE to 2
            else -> null to 0
        }
        if (charset != null) {
            val s = strict(bytes, skip, charset) ?: throw LibraryException(LibraryProblem.BROKEN)
            return of(s, charset, true)
        }
        // A zero byte in a file with no mark at its start isn't text.
        if (bytes.any { it == 0.toByte() }) throw LibraryException(LibraryProblem.BROKEN)
        strict(bytes, 0, Charsets.UTF_8)?.let { return of(it, Charsets.UTF_8, false) }
        // Old Arabic .txt files from Windows.
        val old = ARABIC ?: throw LibraryException(LibraryProblem.BROKEN)
        return of(String(bytes, old), old, false)
    }

    private fun strict(bytes: ByteArray, skip: Int, charset: Charset): String? = try {
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, skip, bytes.size - skip)).toString()
    } catch (_: CharacterCodingException) { null }

    private fun of(raw: String, charset: Charset, bom: Boolean): DecodedText {
        val crlf = count(raw, "\r\n")
        val lf = raw.count { it == '\n' } - crlf
        val cr = raw.count { it == '\r' } - crlf
        val newline = when { crlf > 0 && crlf >= lf && crlf >= cr -> "\r\n"; cr > lf -> "\r"; else -> "\n" }
        return DecodedText(plain(raw), TextFormat(charset, bom, newline), raw)
    }

    private fun count(s: String, what: String): Int { var n = 0; var i = s.indexOf(what); while (i >= 0) { n++; i = s.indexOf(what, i + what.length) }; return n }

    private fun plain(s: String) = if ('\r' in s) s.replace("\r\n", "\n").replace('\r', '\n') else s

    /**
     * [text] as bytes. With [before] (the file as it was read) the lines nobody touched keep the line endings they had,
     * even when the file mixes them. Throws CANT_ENCODE when the old encoding has no such letter.
     */
    fun encode(text: String, format: TextFormat, before: DecodedText? = null): ByteArray {
        val raw = lineEnds(text, format.newline, before)
        val out = try {
            format.charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(raw))
        } catch (_: CharacterCodingException) { throw LibraryException(LibraryProblem.CANT_ENCODE) }
        val body = ByteArray(out.remaining()).also { out.get(it) }
        val mark = if (!format.bom) byteArrayOf() else when (format.charset) {
            Charsets.UTF_16LE -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            Charsets.UTF_16BE -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            else -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        }
        return mark + body
    }

    private fun lineEnds(text: String, newline: String, before: DecodedText?): String {
        if (before == null || '\r' !in before.original) return if (newline == "\n") text else text.replace("\n", newline)
        if (text == before.text) return before.original
        val head = text.commonPrefixWith(before.text).length
        val tail = text.substring(head).commonSuffixWith(before.text.substring(head)).length
        val places = rawPlaces(before.original, head, before.text.length - tail)
        return before.original.substring(0, places.first) + text.substring(head, text.length - tail).replace("\n", newline) +
            before.original.substring(places.second)
    }

    /** Where the [a]th and [b]th letters of the plain text are in the original. */
    private fun rawPlaces(raw: String, a: Int, b: Int): Pair<Int, Int> {
        var i = 0
        var n = 0
        var first = -1
        while (true) {
            if (n == a && first < 0) first = i
            if (n == b) return first to i
            i += if (raw[i] == '\r' && i + 1 < raw.length && raw[i + 1] == '\n') 2 else 1
            n++
        }
    }

    /** What tells one version of a file from another. */
    fun print(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun print(s: java.io.InputStream): String {
        val d = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) { val n = s.read(buf); if (n < 0) break; d.update(buf, 0, n) }
        return hex(d.digest())
    }

    fun hex(b: ByteArray): String = buildString(b.size * 2) { for (x in b) { append(DIGITS[x.toInt() shr 4 and 15]); append(DIGITS[x.toInt() and 15]) } }

    private const val DIGITS = "0123456789abcdef"
}
