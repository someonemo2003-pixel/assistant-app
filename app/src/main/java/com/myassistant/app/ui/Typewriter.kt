package com.myassistant.app.ui

/**
 * Nova's answer appears word by word, like someone typing, however the brain sends it: a word at a time,
 * a whole sentence at a time, or the whole reply at once. The screen shows a growing start of [target];
 * each tick shows one more word, or a few when it's far behind, so a long answer never takes ages.
 */
object Typewriter {
    /** Time between two steps, in ms. */
    const val TICK_MS = 30L

    /** How many characters may wait before it shows more than one word per step. */
    private const val CATCH_UP = 120

    /** Where the shown text ends after the next step, starting from [shown] characters of [target]. */
    fun next(target: String, shown: Int): Int {
        if (shown >= target.length) return target.length
        val words = 1 + (target.length - shown) / CATCH_UP
        var i = shown
        repeat(words) {
            while (i < target.length && target[i].isWhitespace()) i++
            while (i < target.length && !target[i].isWhitespace()) i++
        }
        return i
    }

    /** How much of what's on screen is still right after the text changed (a new call, or a reply cleaned at the end). */
    fun keep(shown: String, target: String): Int {
        val n = minOf(shown.length, target.length)
        var i = 0
        while (i < n && shown[i] == target[i]) i++
        return i
    }

    /** The part of a streamed answer to show: a reasoning model's <think>…</think> stays hidden, even half-written. */
    fun visible(text: String): String {
        val open = text.indexOf("<think>")
        if (open < 0) return text
        val close = text.indexOf("</think>", open)
        if (close < 0) return text.substring(0, open)
        return visible(text.substring(0, open) + text.substring(close + "</think>".length)).trimStart()
    }
}
