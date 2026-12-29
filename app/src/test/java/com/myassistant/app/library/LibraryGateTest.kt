package com.myassistant.app.library

import com.myassistant.app.modules.ModuleHost
import com.myassistant.app.modules.ModuleManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class LibraryGateTest {
    private val dir = File("../modules/library")

    /** The module asks for nothing and gives the assistant nothing. */
    @Test fun theModuleOnlySwitchesTheLibraryOn() {
        assumeTrue("the module is published after the app that can open it", dir.isDirectory)
        val manifest = ModuleManifest.parse(File(dir, "manifest.json").readText())
        assertEquals(LibraryGate.MODULE, manifest.id); assertEquals("page.html", manifest.page)
        assertTrue(manifest.permissions.isEmpty() && manifest.tools.isEmpty() && manifest.commands.isEmpty() && manifest.schedules.isEmpty() && manifest.events.isEmpty()); assertTrue(manifest.prompt.isBlank())
        assertTrue(File(dir, "main.js").exists()); assertFalse(File(dir, "page.html").readText().contains("http"))
    }

    @Test fun opensOnlyWhenOnAndWhole() {
        val manifest = ModuleManifest.parse("""{"id":"library","name":"مكتبتي","version":"1.0.0","api":1}""")
        fun open(vararg l: ModuleHost.Info) = LibraryGate.open(l.toList())
        assertTrue(open(ModuleHost.Info(manifest, true, null)))
        assertFalse(open()); assertFalse(open(ModuleHost.Info(manifest, false, null))); assertFalse(open(ModuleHost.Info(manifest, true, "خطأ")))
    }

    /** What is shared to the library is looked at before the branch that sends everything else to the chat. */
    @Test fun aShareToTheLibraryNeverReachesTheChat() {
        val main = File("src/main/java/com/myassistant/app/MainActivity.kt").readText()
        val library = main.indexOf("LibraryGate.SHARE) == true) toLibrary(intent)")
        assertTrue(library in 0 until main.indexOf("else shared(intent)"))
        val body = main.substring(main.indexOf("private fun toLibrary"), main.indexOf("/** Something shared to Nova"))
        for (chat in listOf("vm.attach", "vm.draft", "shared(", "Screen.Chat")) assertFalse(chat, chat in body)
        val alias = File("src/main/AndroidManifest.xml").readText().substringAfter("android:name=\"${LibraryGate.SHARE}\"").substringBefore("</activity-alias>")
        assertTrue("android:enabled=\"false\"" in alias && "SEND_MULTIPLE" in alias)
    }
}
