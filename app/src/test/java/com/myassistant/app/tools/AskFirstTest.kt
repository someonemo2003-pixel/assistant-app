package com.myassistant.app.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Nova asks before a tool call (SEC-03). */
class AskFirstTest {
    @Test fun sendSwitchOffSkipsOnlyMessages() {
        // "Ask before sending" off: a message goes without a question...
        assertFalse(Tool.askFirst(perCall = true, isSend = true, confirmSends = false, groupApproved = false))
        // ...but a delete, a lock or a module action marked confirm is still asked about.
        assertTrue(Tool.askFirst(perCall = true, isSend = false, confirmSends = false, groupApproved = false))
    }

    @Test fun sendSwitchOnAsksForMessages() {
        assertTrue(Tool.askFirst(perCall = true, isSend = true, confirmSends = true, groupApproved = false))
    }

    @Test fun noQuestionWhenTheCallDoesNotNeedOne() {
        assertFalse(Tool.askFirst(perCall = false, isSend = false, confirmSends = true, groupApproved = false))
        assertFalse(Tool.askFirst(perCall = false, isSend = true, confirmSends = true, groupApproved = false))
    }

    @Test fun oneOkCoversTheGroup() {
        assertFalse(Tool.askFirst(perCall = true, isSend = false, confirmSends = true, groupApproved = true))
    }

    @Test fun a_message_right_after_outside_content_is_asked_about_even_with_the_switch_off() {
        assertTrue(Tool.askFirst(perCall = true, isSend = true, confirmSends = false, groupApproved = false, afterOutside = true))
        // Nothing else changes: a tool that never asks still doesn't.
        assertFalse(Tool.askFirst(perCall = false, isSend = false, confirmSends = false, groupApproved = false, afterOutside = true))
    }
}
