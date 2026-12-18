package com.myassistant.app.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Raw key on a USER message that answers an earlier message: who wrote that one, its words, and when. */
const val REPLY_KEY = "reply_to"

/**
 * «رد» on a message: the new message carries the old one (even from long ago, outside what the model still sees), so
 * Nova knows exactly what's being answered. The bubble shows a short quote; the model gets the whole quote.
 */
object ReplyQuote {
    /** The most of the old message that goes to the model. */
    const val MAX_CHARS = 1500

    data class Quote(val fromNova: Boolean, val text: String, val at: Long)

    fun json(q: Quote): String = JSONObject().put("nova", q.fromNova).put("text", q.text.trim().take(MAX_CHARS)).put("at", q.at).toString()

    fun parse(raw: String?): Quote? = raw?.let {
        runCatching { JSONObject(it) }.getOrNull()?.let { o ->
            o.optString("text").takeIf { t -> t.isNotBlank() }?.let { t -> Quote(o.optBoolean("nova"), t, o.optLong("at")) }
        }
    }

    /** One short line for the bubble and the bar above the input. */
    fun snippet(text: String, max: Int = 120): String {
        val one = text.trim().replace(Regex("\\s+"), " ")
        return if (one.length <= max) one else one.take(max - 1).trimEnd() + "…"
    }

    /** What the model reads: the quoted message first, then what the user typed. */
    fun forModel(typed: String, q: Quote): String {
        val who = if (q.fromNova) "your (Nova's) earlier message" else "the user's own earlier message"
        val time = if (q.at > 0) " from " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(q.at)) else ""
        return "[The user is replying to $who$time:\n«${q.text.trim().take(MAX_CHARS)}»]\n\n$typed"
    }
}
