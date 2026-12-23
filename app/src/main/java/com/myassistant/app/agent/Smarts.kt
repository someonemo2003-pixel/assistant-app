package com.myassistant.app.agent

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.memory.ArabicText

/**
 * Small, pure helpers that make the big brain think better: how to recall, when a question needs real
 * thinking, how to plan a multi-step task, and what to do after a failed step. No Android here (unit-tested).
 */
object Smarts {

    /** Words that mean the user is pointing at an earlier conversation. */
    private val pastWords = Regex(
        "فاكر|فاكره|فاكرة|افتكر|تفتكر|قلتلك|قولتلك|قلت لك|قولت لك|حكيتلك|كلمتك عن|المرة اللي فاتت|المره اللي فاتت|" +
            "امبارح|إمبارح|الأسبوع اللي فات|الاسبوع اللي فات|الشهر اللي فات|زي ما اتفقنا|اللي اتكلمنا|اتكلمنا عن|" +
            "remember|last time|yesterday|we talked|i told you|you said",
        RegexOption.IGNORE_CASE,
    )

    fun refersToPast(text: String): Boolean = pastWords.containsMatchIn(text)

    /**
     * What to search memory with. A short follow-up ("وهو عامل إيه؟", "طب وبكره؟") carries little meaning alone,
     * so the previous user turn is added.
     */
    fun recallQuery(lastUser: String, history: List<ChatMessage>): String {
        val words = lastUser.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        if (words > 6) return lastUser
        val users = history.filter { it.role == Role.USER && it.text.isNotBlank() }
        val previous = users.dropLast(1).lastOrNull()?.text ?: return lastUser
        return (previous.take(200) + " " + lastUser).trim()
    }

    // Matched on ArabicText.fold (أ/إ → ا, ة → ه, no diacritics) and only from the start of a word, so "عليه" isn't "ليه"
    // and "المكيف" isn't "كيف".
    private const val START = "(?<![\\p{L}\\p{N}])[وف]?"
    private const val END = "(?![\\p{L}\\p{N}])"
    /** "End the call": the verb is written like "which one" (أنهي), so only with what can be ended. */
    internal const val END_CALL = "انهي ال(?:مكالمه|اتصال|جلسه|تسجيل)"
    private val hardWords = Regex(
        // question words, whole ("which one", unless it's the verb: "انهي المكالمة")
        "$START(?:ليه|لماذا|ازاي|كيف(?:يه)?|(?!$END_CALL)انهي)$END|$START(?:لو .* هيحصل)|" +
            // nouns: الخطه، بنصيحه…
            "$START(?:ال|بال|لل|ب|ل)?(?:خطه|خطط|خطتي|نصيحه|مساله|معادله|رايك|احسن|مقارن|الفرق بين|كام لو)|" +
            // verbs with their prefixes and endings: تفسرلي، هنقارن، احسبها…
            "$START[هبم]?[اتني]?(?:اشرح|فسر|قارن|اختار|انصحني|حلل|احسب|برهن|اثبت)|" +
            "$START(?:why|how|explain(?:s|ed|ing)?|compar(?:e|es|ed|ing)|differences?|which is better|should i|analy[sz](?:e|es|ed|ing)|" +
            "plan(?:s|ned|ning)?|calculate[sd]?|prove[sdn]?|pros and cons)$END",
        RegexOption.IGNORE_CASE,
    )
    private val mathLike = Regex("\\d+\\s*[-+*/×÷^%]\\s*\\d+")

    /** A question that deserves careful thinking rather than a quick reply. */
    fun isHardQuestion(text: String): Boolean {
        val t = withoutEmails(text).trim()
        if (t.length < 8) return false
        return hardWords.containsMatchIn(ArabicText.fold(t)) || mathLike.containsMatchIn(t) || t.length > 220
    }

    private val multiStepWords = Regex(
        "وبعدين|وبعد كده|وكمان| ثم | وابعت| وقول| وشوف| وافتح| وسجل| وخلي| وحط| then | and then |after that",
        RegexOption.IGNORE_CASE,
    )

    /** A request that will take several actions (do X, then Y…). */
    fun isMultiStep(text: String): Boolean =
        multiStepWords.containsMatchIn(text) || text.count { it == '،' || it == ',' } >= 2

    private val webWords = Regex(
        "متصفح|موقع|الموقع|لينك|رابط|صفحة|افتحلي|افتح لي|ادخل على|ادخل ع|سجل دخول|اطلب من|احجز|www\\.|https?://|\\.com|\\.net|\\.org|\\.eg\\b|" +
            "browser|website|site|open .*\\.(com|net|org)",
        RegexOption.IGNORE_CASE,
    )

    /** A request that will be done on websites, in Edge Canary (needs the fast brain, not long thinking). */
    fun isWebRequest(text: String): Boolean = webWords.containsMatchIn(withoutEmails(text))

    // Possessive and only from the start of a word, so a long text is read once.
    private val emailAddress = Regex("(?<![\\w.+-])[\\w.+-]++@[\\w-]+(?:\\.[\\w-]+)+")

    /** "plan@example.com" is a person to write to: not a site, and its words say nothing about the request. */
    internal fun withoutEmails(text: String): String = if ('@' in text) text.replace(emailAddress, " ") else text

    /** Extra instructions for this request, added to the system prompt. */
    fun guidance(lastUser: String): String = buildString {
        appendLine()
        appendLine("HOW TO THINK:")
        appendLine("- First work out what the user really wants (use the memory above to know who/what they mean). If the request is ambiguous in a way that changes the result, ask ONE short question instead of guessing.")
        appendLine("- For facts that change (prices, news, schedules, who holds a role, exchange rates, match results) use web_search; never guess them. If you are not sure, say so briefly.")
        appendLine("- Be proactive within the request: if you notice something the user would clearly want (a clash with a reminder, a missing detail, a better option), mention it in one line.")
        if (isMultiStep(lastUser)) {
            appendLine("- This request has several parts. Make a short plan in your head, do the parts in order, and check each tool result before the next step. At the end say in one or two lines what was done — and anything that could not be done.")
        }
        if (isHardQuestion(lastUser)) {
            appendLine("- This question needs real thinking: reason step by step privately, double-check numbers and facts, consider the user's situation, then give a clear answer first and the key reasons in a few short lines. No filler.")
        }
    }

    /** Added to a failed tool result so the model changes approach instead of looping. */
    fun recoveryHint(sameFailureCount: Int): String = when {
        sameFailureCount >= 3 -> "\n[Nova: this exact call failed $sameFailureCount times. Stop retrying it. Use a completely different tool or way, or tell the user plainly what is blocking.]"
        sameFailureCount == 2 -> "\n[Nova: the same call failed again. Don't repeat it as is: change the arguments or try another way (e.g. another tool, or do_steps on screen).]"
        else -> "\n[Nova: this step failed. Read the error, then fix the arguments or try another way.]"
    }
}
