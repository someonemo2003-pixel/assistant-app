package com.myassistant.app.ui

/** Commands typed in the chat that open one of Nova's pages. */
object SlashCommands {
    /** [hidden]: works when typed in full, but never shown in the list (one-off commands like /fresh). */
    /** [takesText]: picking it from the list writes it in the box, so the user adds the rest (an app's name). */
    data class Command(val command: String, val title: String, val hidden: Boolean = false, val takesText: Boolean = false)

    val all = listOf(
        Command("/tasks", "العادات والمهام"),
        Command("/modules", "القطع"),
        Command("/providers", "المزوّدين والموديلات"),
        Command("/backup", "نسخة احتياطية"),
        Command("/models", "اختار العقل اللي يرد"),
        Command("/update", "حدّث كل التطبيقات ونوفا"),
        Command("/download", "نزّل تطبيق من المتجر، أو اقفل المتجر", takesText = true),
        Command("/telegram", "حماية تليجرام"),
        Command("/health", "الصحة: الأكل والنوم"),
        Command("/bank", "تطبيقات البنوك (إنستاباي، المشرق)"),
        Command("/adb", "فتح خيارات المطوّر ٢٠ دقيقة"),
        Command("/insta", "انستجرام ٢٤ ساعة (مرة واحدة)", hidden = true),
        Command("/fresh", "ابدأ من جديد (امسح الشات والذاكرة)", hidden = true),
    )

    /** Commands that start with what the user typed (only while the message starts with "/"). */
    fun matching(input: String): List<Command> {
        val t = input.trim().lowercase()
        if (!t.startsWith("/") || ' ' in t) return emptyList()
        return all.filter { !it.hidden && it.command.startsWith(t) }
    }
}
