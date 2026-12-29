package com.myassistant.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandsTest {
    @Test fun suggestsWhileTyping() {
        assertEquals(SlashCommands.all.count { !it.hidden }, SlashCommands.matching("/").size)
        // /fresh is never suggested (it wipes the chat); it only runs when typed in full.
        assertTrue(SlashCommands.matching("/fr").isEmpty())
        assertTrue(SlashCommands.all.any { it.command == "/fresh" && it.hidden })
        assertEquals("/modules", SlashCommands.matching("/mod").first().command)
        assertEquals("/tasks", SlashCommands.matching("/ta").first().command)
        assertTrue(SlashCommands.matching("/set").isEmpty())
        assertTrue(SlashCommands.matching("/blo").isEmpty())
        assertTrue(SlashCommands.matching("/xyz").isEmpty())
        assertTrue(SlashCommands.matching("ازيك").isEmpty())
        assertTrue(SlashCommands.matching("/modules x").isEmpty())
    }

    @Test fun downloadWaitsForAName() {
        assertEquals(listOf("/download"), SlashCommands.all.filter { it.takesText }.map { it.command })
        assertTrue(SlashCommands.matching("/download واتساب").isEmpty())
    }
}
