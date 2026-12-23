package com.myassistant.app.agent

import com.myassistant.app.memory.ArabicText
import com.myassistant.app.tools.Outcome
import com.myassistant.app.tools.Tool
import org.json.JSONObject

/**
 * Catches "I sent it" when nothing was sent. Only for what can't be taken back or matters most (sending, blocking,
 * deleting), and only when the user asked for it: a question about yesterday's message isn't checked.
 */
internal object Claims {
    // Matched against folded words with one space around each.
    enum class Kind(asked: String, claimed: String, val not: String) {
        SENT(
            // "ابعتلي الملف" and "tell me" are answered here in the chat, so they need no sending.
            "[وف]?(?:[ات]بعت|[ات]?رسل|ارسل|راسل|بلغ|تبلغ)(?!\\p{L}* ?(?:لي|ليا|لنا) )\\p{L}*|[وف]?[ت]?قول(?:ه|ها|هم)|[وف]?[ت]?قول ل(?!ي |نا )\\p{L}*|[وف]?[ت]?رد علي\\p{L}*|" +
                "(?:send|tell|text|message)(?! (?:me|us) )|reply",
            "(?:بعت|ارسلت|بلغت)(?:ه|ها|هم)?(?:له|لها|لهم|اله|الها|الهم)?(?! (?:لك|ليك|لكم|ليكم) )|بعته(?:وله|ولها|ولهم)|اتبعت(?:ت)?|اترسلت?|" +
                "رديت|قلت(?:له|لها|لهم)|تم (?:ال)?ارسال\\p{L}*|sent(?! you )",
            "مقدرش أأكد إن الرسالة اتبعتت: مفيش خطوة إرسال نجحت. تحب أحاول تاني؟",
        ),
        BLOCKED(
            "[وف]?(?:امنع|تمنع|احظر|تحظر)\\p{L}*|block",
            "(?:منعت|حظرت)(?:ه|ها|هم)?|اتمنع(?:ت|وا)?|اتحظر(?:ت|وا)?|تم (?:ال)?(?:منع|حظر)\\p{L}*|blocked",
            "مقدرش أأكد إن المنع اتعمل: مفيش خطوة منع نجحت. تحب أحاول تاني؟",
        ),
        DELETED(
            "[وف]?(?:امسح|تمسح|احذف|تحذف|الغي|تلغي|شيل|تشيل)(?:ه|ها|هم|لي|هولي|هالي)?|delete|remove|cancel",
            "(?:مسحت|حذفت|لغيت|الغيت|شلت)(?:ه|ها|هم)?|اتمسح(?:ت|وا)?|اتحذف(?:ت|وا)?|اتلغ(?:ي|ت|وا)|تم (?:ال)?(?:مسح|حذف|الغاء)\\p{L}*|" +
                "deleted|removed|cancell?ed",
            "مقدرش أأكد إن ده اتمسح: مفيش خطوة مسح نجحت. تحب أحاول تاني؟",
        );

        val asked = Regex(" (?:$asked) ")
        val claimed = Regex(" (?:$claimed) ")
    }

    private val yes = setOf("اه", "ايوه", "ايوا", "نعم", "تمام", "ماشي", "اوكي", "اكيد", "يلا", "كمل", "yes", "ok", "okay", "sure")
    private val negative = setOf(
        "مش", "ما", "لم", "لن", "لسه", "لو", "لما", "قبل",
        "not", "no", "never", "didn", "couldn", "wasn", "hasn", "haven", "isn", "can", "if", "when", "unable",
    )
    private val beforeISent = setOf("تمام", "خلاص", "حاضر", "انا", "اه", "ايوه", "ايوا", "اهو", "طيب", "ماشي", "حالا", "فعلا")
    /** Taking words out of a text happens in the answer itself. */
    private val editing = Regex(" (?:و?ال)?(?:كلم[هت]|كلمات|كلام|جمله|جمل|سطر|سطور|فقره|نص|حرف|حروف|عنوان)(?:ي|ه|ها)? | (?:words?|sentences?|lines?|paragraphs?|text|letters?|title) ")
    private val quoted = Regex("«[^»]*»|\"[^\"]*\"|“[^”]*”")
    private val sentence = Regex("(?<=[.!?؟\\n،,؛;:])")
    private val word = Regex("[\\p{L}\\p{N}]+")

    /** Also «مقدرتش», «معرفش», «مابعتش»… */
    private fun negates(w: String) = w in negative || (w.length >= 4 && w.startsWith("م") && w.endsWith("ش"))

    private fun words(s: String) = word.findAll(ArabicText.fold(s)).map { it.value }.toList()
    private fun List<String>.padded() = joinToString(" ", " ", " ")

    /** Whether [text] says this was done. Questions, "couldn't", quoted words and "أحمد بعت" don't count. */
    fun says(kind: Kind, text: String): Boolean = quoted.replace(text, " ").split(sentence).any { part ->
        val w = words(part.replace("زي ما", " "))
        if (part.trimEnd().lastOrNull() in setOf('?', '؟') || w.any(::negates)) return@any false
        val bare = w.indexOf("بعت")
        if (bare > 0 && w[bare - 1] !in beforeISent) return@any false
        kind.claimed.containsMatchIn(w.padded())
    }

    /**
     * What [reply] says was done though nothing in [done] (this request's tool calls and what came of them) did it;
     * null when all is well. [before] is Nova's previous answer, which a plain "yes" refers to.
     */
    fun unproven(request: String, before: String, reply: String, done: List<Pair<Tool, Outcome>>): Kind? {
        val w = words(request)
        val agrees = w.size in 1..3 && w.first() in yes
        return Kind.entries.firstOrNull { kind ->
            val wanted = (kind.asked.containsMatchIn(w.padded()) && !kind.claimed.containsMatchIn(w.padded())) ||
                (agrees && !says(kind, before))
            wanted && !(kind == Kind.DELETED && editing.containsMatchIn(w.padded())) && says(kind, reply) && done.none { (tool, outcome) -> outcome == Outcome.DONE && proves(tool, kind) }
        }
    }

    /** Tools that act by hand, so they can finish anything; the model has just read the screen they return. */
    private val hands = setOf("do_steps", "tap", "press_button", "run_recipe", "media_flow", "terminal", "opencode_do", "edge_click", "edge_page_action")
    private val sending = Regex("send|reply|whatsapp|message")
    private val looking = Regex("^(?:read|list|search|check|find|get|open|draft|missed)_.*|.*_(?:list|report|history|search|messages)$|remember|scroll|type_text")

    private fun proves(tool: Tool, kind: Kind): Boolean = when {
        tool.name in hands || (kind == Kind.SENT && tool.isSend) -> true
        looking.matches(tool.name) -> false
        kind == Kind.SENT -> sending.containsMatchIn(tool.name)
        else -> !tool.isSend
    }

    /** Added to the instructions for one more try, instead of showing the user a claim nothing backs. */
    fun note(kind: Kind) = "\n- CHECK: your last draft told the user this was ${kind.name.lowercase()}, but no tool in this request " +
        "reported that, so the draft was not shown. Do it now with a tool, or say plainly that it wasn't done and why."

    /** What the user reads when the model insists: a short claim is replaced, a longer answer keeps its other content. */
    fun corrected(reply: String, truth: String) = if (reply.length <= 160) truth else reply.trimEnd() + "\n\n" + truth

    /** The same message to the same person, however it goes out. */
    fun sendKey(argsJson: String): String? = runCatching {
        val o = JSONObject(argsJson)
        o.keys().asSequence().filter { it != "app" }.sorted()
            .joinToString("|") { "$it=" + ArabicText.fold(o.optString(it)).trim().replace(Regex("\\s+"), " ") }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    const val PRESSED = "دوست على زرار الإرسال بس مقدرتش أتأكد إن الرسالة خرجت. بص على المحادثة قبل ما نبعتها تاني."

    const val ALREADY_SENT = "Already sent: this same message went to them in this request, so it was NOT sent again. Tell the user it was sent once."
}
