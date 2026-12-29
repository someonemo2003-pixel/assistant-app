package com.myassistant.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** «مكتبتي» stays on the phone: its code has no way to the internet, the brains, the chat, the memory or the fault reports. */
class LibraryIsolationTest {
    private val banned = Regex(
        """com\.myassistant\.app\.(ai|agent|memory|semantic|fast|data|mail|web|telegram|proactive|teacher|tools|update|terminal|google|gtasks|bridge)\b""" +
            """|okhttp3|java\.net\.|android\.net\.http|HttpURLConnection|\bSocket\(|WebView|android\.util\.Log|\bLog\.[dewiv]\(|\bReporter\b|\breportTo\b|printStackTrace|ToolRegistry|ChatLog""",
    )

    @Test fun nothingInTheLibraryCanSendAnything() {
        val main = File("src/main/java/com/myassistant/app")
        val files = listOf(File(main, "library"), File(main, "ui/library")).flatMap { d -> d.walk().filter { it.extension == "kt" } }
        assertTrue("no files", files.size > 8)
        val found = files.flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> banned.find(l)?.let { "${f.name}:${i + 1} ${it.value}" } } }
        assertEquals(emptyList<String>(), found)
    }
}
