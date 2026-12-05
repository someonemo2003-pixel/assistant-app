package com.myassistant.app.agent

import android.content.Context
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import org.json.JSONObject

/**
 * Sits between the user and the model: reads the chat and works out what short, referring messages mean
 * ("ابعت لينك التاني", "قوله إني جاي", "اعمل زي امبارح") — with plain rules, no AI, in a few milliseconds.
 * The result is either a direct action (no model needed) or a few notes and tools that make the model's job obvious.
 */
object Interpreter {

    data class Sheet(
        /** Do this tool now, no model (e.g. open video 2 of the last picks). */
        val direct: Pair<String, JSONObject>? = null,
        /** Facts for the model ("«هو» = Eslam on WhatsApp"). */
        val notes: List<String> = emptyList(),
        /** Tools the model will need. */
        val tools: Set<String> = emptySet(),
        /** One line for the user ("فهمت: …"). */
        val shown: String = "",
    ) {
        val empty get() = direct == null && notes.isEmpty()
    }

    fun norm(s: String) = s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("[\\u064B-\\u0652\\u0640]"), "").replace(Regex("\\s+"), " ").trim()

    fun read(ctx: Context, text: String, history: List<ChatMessage>): Sheet {
        val t = norm(text)
        if (t.isEmpty() || t.length > 160) return Sheet()
        val before = history.dropLast(1) // without the message being read
        ordinal(t, before)?.let { return it }
        val notes = mutableListOf<String>()
        val tools = mutableSetOf<String>()
        val shown = mutableListOf<String>()
        person(t, before)?.let { (who, via) ->
            notes += "«هو/هي» in the user's message most likely means $who (the last person in this chat${via?.let { ", via $it" }.orEmpty()}). Use them unless the message names someone else."
            tools += listOfNotNull(via, "send_whatsapp", "reply_message").toSet()
            shown += "تقصد $who"
        }
        repeatLast(ctx, t, text)?.let { (req, used) ->
            notes += "\"Like last time / the same\" most likely means doing again: «$req»" + (if (used.isNotEmpty()) " (last time it used: ${used.joinToString()})" else "") + "."
            tools += used
            shown += "زي آخر مرة: ${req.take(40)}"
        }
        return Sheet(notes = notes, tools = tools, shown = shown.joinToString("، "))
    }

    // ---- "التاني" / "رقم 3" / "آخر واحد" → an item of the last list or the last picks ----

    private val ORDINALS = listOf(
        1 to listOf("الاول", "اول واحد", "الاولاني", "رقم 1", "رقم واحد", "١"),
        2 to listOf("التاني", "الثاني", "تاني واحد", "رقم 2", "رقم اتنين", "٢"),
        3 to listOf("التالت", "الثالث", "تالت واحد", "رقم 3", "رقم تلاته", "٣"),
        4 to listOf("الرابع", "رقم 4", "رقم اربعه", "٤"),
        5 to listOf("الخامس", "رقم 5", "رقم خمسه", "٥"),
    )
    private val LAST = listOf("الاخير", "اخر واحد", "الاخراني")
    private val OPEN_VERBS = Regex("(افتح|شغل|ابعت|هات|لينك|رابط|عايز|عاوز|اختار|خليني|وريني|اتفرج)")

    private fun ordinal(t: String, before: List<ChatMessage>): Sheet? {
        if (t.length > 60) return null
        val n = ORDINALS.firstOrNull { (_, ws) -> ws.any { Regex("(^|\\s)" + Regex.escape(it) + "(\\s|$)").containsMatchIn(t) } }?.first
            ?: if (LAST.any { t.contains(it) }) -1 else return null
        val onlyTheWord = t.split(' ').size <= 3
        if (!onlyTheWord && !OPEN_VERBS.containsMatchIn(t)) return null
        val recent = before.takeLast(8).asReversed()
        // Nova's video picks (cards) → open it straight away.
        recent.firstOrNull { it.text.contains("VIDEO:{") }?.let { m ->
            val count = m.text.lines().count { it.contains("VIDEO:{") }
            val k = if (n == -1) count else n
            if (k in 1..count) return Sheet(direct = "watch_open" to JSONObject().put("n", k.toString()), shown = "هفتح الفيديو رقم $k")
        }
        // A numbered list in the last answer → tell the model which line.
        recent.firstOrNull { it.role == Role.ASSISTANT && it.text.isNotBlank() }?.let { m ->
            val items = m.text.lines().mapNotNull { l -> Regex("^\\s*\\**\\s*(\\d{1,2})\\s*[.)\\-:]\\s*(.+)").find(l)?.let { it.groupValues[1].toInt() to it.groupValues[2].trim() } }
            if (items.size >= 2) {
                val item = if (n == -1) items.last() else items.firstOrNull { it.first == n }
                if (item != null) return Sheet(
                    notes = listOf("The user means item ${item.first} of your last list: «${item.second.replace("**", "").take(200)}». Act on exactly that one."),
                    shown = "تقصد رقم ${item.first}",
                )
            }
        }
        return null
    }

    // ---- "قوله" / "ابعتلها" → the last person in this chat ----

    private val PRONOUN_ASK = Regex("(^|\\s)(قوله|قولها|قولهم|ابعتله|ابعتلها|ابعت له|ابعت لها|رد عليه|رد عليها|رديله|ردلها|كلمه|كلمها|بلغه|بلغها|اسالها|اساله|فكره|فكرها|طمنه|طمنها|اتصل بيه|اتصل بيها|كلمني عليه)(\\s|$)")
    private val PERSON_TOOLS = setOf("send_whatsapp", "reply_message", "send_sms", "call", "find_contact", "draft_sms", "missed_messages")
    private val PERSON_KEYS = listOf("contact", "to", "name", "person", "chat", "recipient", "who")

    private fun person(t: String, before: List<ChatMessage>): Pair<String, String?>? {
        if (!PRONOUN_ASK.containsMatchIn(t)) return null
        for (m in before.takeLast(20).asReversed()) {
            for (c in m.toolCalls.asReversed()) {
                if (c.name !in PERSON_TOOLS) continue
                val o = runCatching { JSONObject(c.argsJson) }.getOrNull() ?: continue
                val who = PERSON_KEYS.firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() && it.length < 60 } } ?: continue
                return who to c.name
            }
        }
        return null
    }

    // ---- "زي امبارح" / "نفس اللي فات" → the last finished task ----

    private val REPEAT = Regex("(زي امبارح|زي المره اللي فاتت|زي المره الي فاتت|زي اخر مره|نفس اللي فات|نفس الي فات|نفس الحاجه|نفس اللي عملته|كرر اللي|اعمل نفس|زي ما عملت|تاني زي)")

    private fun repeatLast(ctx: Context, t: String, raw: String): Pair<String, List<String>>? {
        if (!REPEAT.containsMatchIn(t)) return null
        val log = runCatching { com.myassistant.app.control.TaskLog.recent(ctx, 15) }.getOrNull() ?: return null
        for (i in log.length() - 1 downTo 0) {
            val e = log.optJSONObject(i) ?: continue
            val req = e.optString("request")
            if (req.isBlank() || norm(req) == t || e.optString("end") != "done" || REPEAT.containsMatchIn(norm(req))) continue
            val tools = e.optJSONArray("tools")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("tool")?.takeIf { s -> s.isNotBlank() } } }
                .orEmpty().distinct().take(6)
            return req to tools
        }
        return null
    }
}
