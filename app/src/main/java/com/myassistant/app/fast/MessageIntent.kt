package com.myassistant.app.fast

/**
 * "كلم أحمد على الواتس وقوله إني هتأخر" / "ابعت لماما على الواتساب: وصلت".
 * The fast brain knows the steps (open the chat, paste, Send); the big brain only writes the words.
 * Only when WhatsApp is named, so nothing else is caught by mistake.
 */
data class MessageRequest(
    /** The name as written (may still carry the "ل" of "لأحمد"; [candidates] has both forms). */
    val to: String,
    /** The exact text to send (written after ":" or in quotes), or null when the AI should write it. */
    val literal: String?,
    /** What the user wants said, in their words ("إني هتأخر نص ساعة"). */
    val instruction: String,
    /** The verb takes "ل" (ابعت لـ / قول لـ), so "لأحمد" most likely means "أحمد". */
    val takesLam: Boolean,
) {
    val candidates: List<String>
        get() {
            val stripped = to.removePrefix("لـ").removePrefix("ل").trim().takeIf { to.startsWith("ل") && it.length >= 2 }
            return (if (takesLam) listOfNotNull(stripped, to) else listOfNotNull(to, stripped)).distinct()
        }
}

object MessageIntent {

    private const val VERB = "(ابعتل[يى]|ابعت|إبعت|بعت|ارسل|أرسل|ابعث|كلّم|كلم|قولّ|قول|بلّغ|بلغ|اكتب|ردّ|رد)"
    private const val WA = "(?:(?:على|علي|ع|في)\\s+|عال|ف|ع)?(?:ال)?(?:واتساب|واتسآب|واتس|وتس|whatsapp|whats app|wa)(?=\\s|$|[:،,.!؟?])"
    private val afterName = Regex("^$VERB(?:\\s+(?:على|علي))?\\s+(?:رساله|رسالة)?\\s*(.{1,40}?)\\s+$WA(.*)$", RegexOption.IGNORE_CASE)
    private val beforeName = Regex("^$VERB\\s+$WA\\s+(.+)$", RegexOption.IGNORE_CASE)

    private val lamVerbs = setOf("ابعتلي", "ابعتلى", "ابعت", "إبعت", "بعت", "ارسل", "أرسل", "ابعث", "قول", "قولّ", "بلغ", "بلّغ", "اكتب")
    private val connectors = setOf(
        "قوله", "قولها", "قولهم", "قولّه", "قولّها", "قول", "قوليه", "ان", "إن", "انه", "إنه", "انها", "إنها", "اني", "إني", "انى", "إنى",
        "انك", "إنك", "انهم", "إنهم", "يقوله", "وقوله", "وقولها", "وقولهم", "وقول", "واكتبله", "اكتبله", "اكتبلها", "بإن", "بان", "بأن",
    )
    /** Things that aren't a text message: leave them to the big brain. */
    private val notText = listOf("صوره", "صورة", "الصوره", "الصورة", "ملف", "فيديو", "لوكيشن", "موقعي", "location", "فويس", "ريكورد", "استيكر", "ستيكر")

    fun parse(raw: String): MessageRequest? {
        val text = raw.trim().replace('\n', ' ')
        if (text.length > 400) return null
        beforeName.find(text)?.let { m ->
            val tokens = m.groupValues[2].trim().split(Regex("\\s+"))
            // The name runs until a connector ("وقوله", "إن", ":") — at most 3 words; else just the first word.
            var n = tokens.indexOfFirst { it in connectors || it.startsWith(":") || it.endsWith(":") }
            if (n <= 0 || n > 3) n = 1
            val name = cleanName(tokens.take(n).joinToString(" ")) ?: return null
            return build(m.groupValues[1], name, tokens.drop(n).joinToString(" "))
        }
        afterName.find(text)?.let { m ->
            val name = cleanName(m.groupValues[2]) ?: return null
            return build(m.groupValues[1], name, m.groupValues[3])
        }
        return null
    }

    private fun cleanName(s: String): String? {
        val n = s.trim().trim(':', '،', ',', '.', '-').trim()
        return n.takeIf { it.isNotEmpty() && it.length <= 40 && it.split(' ').size <= 4 }
    }

    private fun build(verb: String, name: String, restRaw: String): MessageRequest? {
        var rest = restRaw.trim()
        // "ابعت لأحمد الصورة على الواتس": the media word can land in the name too.
        if (notText.any { rest.contains(it, ignoreCase = true) || name.contains(it, ignoreCase = true) }) return null
        // ":" or quotes = the exact words to send.
        val colon = rest.startsWith(":") || rest.startsWith("：")
        rest = rest.trimStart(':', '：', '،', ',', '-', ' ')
        val quoted = Regex("^[\"“«'](.+)[\"”»']$").find(rest)?.groupValues?.get(1)?.trim()
        if (quoted != null) return MessageRequest(name, quoted, quoted, verb in lamVerbs)
        if (colon && rest.isNotEmpty()) return MessageRequest(name, rest, rest, verb in lamVerbs)
        // "وقوله إني هتأخر" → "إني هتأخر" (the AI turns it into the user's own words).
        val words = rest.split(Regex("\\s+")).toMutableList()
        while (words.isNotEmpty() && (words.first() == "و" || words.first() in setOf("وقوله", "وقولها", "وقولهم", "قوله", "قولها", "قولهم", "وقول", "قول", "يقوله", "واكتبله", "اكتبله", "اكتبلها", "وقوليه"))) {
            words.removeAt(0)
        }
        val instruction = words.joinToString(" ").trim()
        if (instruction.length < 2) return null
        return MessageRequest(name, null, instruction, verb in lamVerbs)
    }
}
