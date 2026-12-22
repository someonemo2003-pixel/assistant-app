package com.myassistant.app.tools

import com.myassistant.app.admin.BlockAppTool
import com.myassistant.app.focus.FocusRemoveTool
import com.myassistant.app.prayer.LogHabitTool
import com.myassistant.app.terminal.TerminalTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ToolArgumentsTest {
    private val block = BlockAppTool()

    @Test fun malformedCallCannotBecomeEmptyArguments() {
        assertRejected("{broken", "Invalid tool arguments JSON")
        assertRejected("[]", "Invalid tool arguments JSON")
    }

    @Test fun blockRequiresAnAppAndConfirmation() {
        assertRejected("{}", "Missing required tool argument: app")
        assertRejected("{\"app\":\"   \"}", "Missing required tool argument: app")
        assertEquals("TikTok", ToolArguments.parse("{\"app\":\"TikTok\"}", block.parameters).getString("app"))
        assertTrue(block.requiresConfirmation)
        assertTrue(Tool.askFirst(block.requiresConfirmation, block.isSend, false, false))
        assertTrue(block.describe(org.json.JSONObject("{\"app\":\"TikTok\",\"package\":\"com.zhiliaoapp.musically\"}"))
            .contains("TikTok"))
        assertTrue(block.describe(org.json.JSONObject("{\"app\":\"TikTok\",\"package\":\"com.zhiliaoapp.musically\"}"))
            .contains("com.zhiliaoapp.musically"))
    }

    @Test fun removingFocusRuleRequiresANameAndConfirmation() {
        val tool = FocusRemoveTool()
        try {
            ToolArguments.parse("{\"rule\":\"\"}", tool.parameters)
            fail("Accepted empty rule")
        } catch (e: IllegalArgumentException) {
            assertEquals("Missing required tool argument: rule", e.message)
        }
        assertTrue(tool.requiresConfirmation)
        assertTrue(tool.describe(org.json.JSONObject("{\"rule\":\"الصباح\"}")).contains("الصباح"))
    }

    @Test fun fieldsWithExecutionDefaultsRemainOptional() {
        ToolArguments.parse("{\"fact\":\"A fact\"}", RememberTool().parameters)
        ToolArguments.parse("{\"hour\":7}", com.myassistant.app.tools.SetAlarmTool().parameters)
        ToolArguments.parse("{\"habit\":\"water\"}", LogHabitTool().parameters)
        ToolArguments.parse("{\"command\":\"pwd\"}", TerminalTool().parameters)
    }

    private fun assertRejected(raw: String, expected: String) {
        try {
            ToolArguments.parse(raw, block.parameters)
            fail("Accepted invalid arguments: $raw")
        } catch (e: IllegalArgumentException) {
            assertEquals(expected, e.message)
        }
    }
}
