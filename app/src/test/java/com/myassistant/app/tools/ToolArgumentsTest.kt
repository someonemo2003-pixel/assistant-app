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
        assertEquals(0, ToolArguments.parse("null", Schema.obj()).length())
        assertRejected("null", "Invalid tool arguments JSON")
    }

    @Test fun clearingAFieldAcceptsEmptyReplacementText() {
        val typeText = com.myassistant.app.control.TypeTextTool()
        assertEquals("", ToolArguments.parse("{\"text\":\"\"}", typeText.parameters, typeText.name).getString("text"))
        val edgeFill = Schema.obj("value" to Schema.string("Replacement"), required = listOf("value"))
        assertEquals("", ToolArguments.parse("{\"value\":\"\"}", edgeFill, "edge_fill", strict = true).getString("value"))
        for (raw in listOf("{}", "{\"value\":null}")) {
            assertEquals("Missing required tool argument: value", runCatching {
                ToolArguments.parse(raw, edgeFill, "edge_fill", strict = true)
            }.exceptionOrNull()?.message)
        }
    }

    @Test fun emptySendTargetsAndMessagesStillFailBeforeApproval() {
        val whatsapp = com.myassistant.app.control.SendWhatsAppTool()
        val reply = com.myassistant.app.control.ReplyNotificationTool()
        val email = com.myassistant.app.mail.SendEmailTool()
        for (tool in listOf(whatsapp, reply)) {
            for ((raw, key) in listOf(
                "{\"to\":\"\",\"message\":\"Hi\"}" to "to",
                "{\"to\":\"Sara\",\"message\":\"\"}" to "message",
            )) {
                assertEquals("Missing required tool argument: $key", runCatching {
                    ToolArguments.parse(raw, tool.parameters, tool.name, strict = true)
                }.exceptionOrNull()?.message)
            }
        }
        assertEquals("Missing required tool argument: body", runCatching {
            ToolArguments.parse("{\"body\":\"\"}", email.parameters, email.name, strict = true)
        }.exceptionOrNull()?.message)
        assertEquals("Missing required tool argument: to", runCatching {
            ToolArguments.parse("{\"body\":\"Hello\"}", email.parameters, email.name, strict = true)
        }.exceptionOrNull()?.message)
    }

    @Test fun toolsWithExecutionDefaultsMayOmitSchemaRequiredFields() {
        ToolArguments.parse("{}", com.myassistant.app.control.ScrollTool().parameters)
        ToolArguments.parse("{\"page\":\"\"}", com.myassistant.app.tools.OpenSettingsTool().parameters)
        ToolArguments.parse("{\"content\":\"Report\"}", MakeFileTool().parameters)
        val rate = Schema.obj("from" to Schema.string("Currency"), "to" to Schema.string("Currency"), required = listOf("from"))
        ToolArguments.parse("{\"to\":\"EGP\"}", rate, "exchange_rate")
        val style = Schema.obj("style" to Schema.string("Style"), required = listOf("style"))
        ToolArguments.parse("{}", style, "autoreply_style")
    }

    @Test fun blockRequiresAnAppAndConfirmation() {
        assertRejected("{}", "Missing required tool argument: app", strict = true)
        assertRejected("{\"app\":\"   \"}", "Missing required tool argument: app", strict = true)
        assertEquals("TikTok", ToolArguments.parse("{\"app\":\"TikTok\"}", block.parameters, block.name, strict = true).getString("app"))
        assertEquals("Invalid string tool argument: app", runCatching {
            ToolArguments.parse("{\"app\":[]}", block.parameters, block.name, strict = true)
        }.exceptionOrNull()?.message)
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
            ToolArguments.parse("{\"rule\":\"\"}", tool.parameters, tool.name, strict = true)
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

    private fun assertRejected(raw: String, expected: String, strict: Boolean = false) {
        try {
            ToolArguments.parse(raw, block.parameters, block.name, strict)
            fail("Accepted invalid arguments: $raw")
        } catch (e: IllegalArgumentException) {
            assertEquals(expected, e.message)
        }
    }
}
