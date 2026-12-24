package com.myassistant.app.agent

import com.myassistant.app.memory.ArabicText
import com.myassistant.app.tools.Tool

/**
 * Which tools a request needs, by its words: for when the meaning model isn't on the phone (or is still loading).
 * Only plain cases: no known topic means every tool is sent, as before. The rest can still be asked for with find_tools.
 */
internal object ToolTopics {
    // Matched on ArabicText.fold, at the start of a word ("جميل" isn't "ميل"), with what Arabic glues in front of one.
    private fun words(list: String) = Regex("(?<!\\p{L})[وفلبك]?(?:ال|لل)?(?:$list)", RegexOption.IGNORE_CASE)

    private val reminders = setOf("add_reminder", "list_reminders", "cancel_reminder", "save_place")
    private val messages = setOf("read_notifications", "missed_messages", "reply_message", "send_whatsapp", "find_contact")
    /** What reading a mail or a calendar often leads to. */
    private val next = setOf("send_whatsapp", "set_alarm", "set_timer", "add_reminder", "add_event", "task_save")
    private val topics = listOf(
        words("ايميل|جيميل|email|e-mail|gmail|inbox") to
            setOf("check_email", "search_email", "read_email", "mark_email_read", "draft_email", "send_email"),
        words("رساله|رسايل|رسائل|واتس|whatsapp|اشعار|ابعت|ارسل|قول(?:ه|ها|هم|ي ل)(?!\\p{L})|رد علي|كلم(?:ي|ه|ها|هم)?(?!\\p{L})|send|messages?(?!\\p{L})|notifications?") to messages,
        words("ميعاد|معاد|مواعيد|اجتماع|calendar|meeting") to setOf("list_events", "add_event") + reminders,
        words("فكرني|تذكير|remind") to reminders,
        words("ستريك|streaks?(?!\\p{L})") to setOf("streak_save", "streak_mark", "streak_list", "streak_delete"),
        words("منبه|صحيني|تايمر|مؤقت|alarm|timer") to setOf("set_alarm", "set_timer") + reminders,
        words("مهام|مهمات|تاسك|tasks?(?!\\p{L})|to-?do") to setOf("task_save", "task_done", "task_delete", "tasks_list"),
        words("ملف|ملفات|فايل|files?(?!\\p{L})|pdf") to setOf("list_files", "search_files", "read_file", "open_file"),
    )

    /** The names of the tools for [text], or null when its topic isn't one of the plain ones. */
    fun pick(text: String, all: List<Tool>): Set<String>? {
        val folded = ArabicText.fold(text)
        val known = topics.filter { (r, _) -> r.containsMatchIn(folded) }
        if (known.isEmpty()) return null
        // A tool whose own Arabic title shares a word with the request comes too (the weather, exchange rates… of a module).
        val said = ArabicText.words(text).filter { it.length >= 3 }.toSet()
        val titled = all.filter { t -> ArabicText.words(t.title).any { it in said } }.map { it.name }
        return known.flatMap { it.second }.toSet() + next + titled
    }
}
