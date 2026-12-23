package com.myassistant.app.ui

/** Commands typed in the chat that open one of Nova's pages. */
object SlashCommands {
    /** [hidden]: works when typed in full, but never shown in the list (one-off commands like /fresh). */
    data class Command(val command: String, val title: String, val hidden: Boolean = false)

    val all = listOf(
        Command("/tasks", "العادات والمهام"),
        Command("/modules", "القطع"),
        Command("/providers", "المزوّدين والموديلات"),
        Command("/backup", "نسخة احتياطية"),
        Command("/models", "اختار العقل اللي يرد"),
        Command("/update", "شوف فيه تحديث"),
        Command("/telegram", "حماية تليجرام"),
        Command("/health", "الصحة: الأكل والنوم"),
        Command("/bank", "تطبيقات البنوك (إنستاباي، المشرق)"),
        Command("/adb", "فتح خيارات المطوّر ٢٠ دقيقة"),
        Command("/fresh", "ابدأ من جديد (امسح الشات والذاكرة)", hidden = true),
    )

    /** Commands that start with what the user typed (only while the message starts with "/"). */
    fun matching(input: String): List<Command> {
        val t = input.trim().lowercase()
        if (!t.startsWith("/") || ' ' in t) return emptyList()
        return all.filter { !it.hidden && it.command.startsWith(t) }
    }
}
