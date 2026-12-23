package com.myassistant.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The texts Nova's tools really return. */
class OutcomeTest {
    private fun all(outcome: Outcome, vararg results: String) = results.forEach { assertEquals(it, outcome, Outcome.of(it)) }

    @Test fun done() = all(
        Outcome.DONE, "Alarm set for 7:00", "Sent on WhatsApp to أحمد", "Reply sent to أحمد", "Sent to a@example.com", "Opened YouTube",
        "Opened main settings", "Event added: x at 2026-01-01 10:00", "Reminder #3 cancelled", "Marked 4 emails as read", "Recipe done (2 steps)",
        "Prayer lock: everywhere.", "Draft saved in Gmail (Drafts)", "Done", "✓ tap 1", "[1] Button «Send»", "منعت تيك توك",
    )

    @Test fun emptyIsAnAnswerNotAFailure() = all(
        Outcome.EMPTY, "No events", "No events in the next 7 days", "No emails", "No reminders", "No blocked apps", "No open tasks.",
        "No matching memories", "No messages or emails in the last 5 hours", "No contact matches \"x\"", "No files found",
        "Nothing found in the last 5 hours", "Nothing to mark", "", "null",
    )

    @Test fun failed() = all(
        Outcome.FAILED, "Error: x", "{\"error\":\"x\"}", "Unknown tool: x", "Missing uid", "Invalid time", "Cannot open WhatsApp",
        "Could not add event", "App not found. Closest: x", "WhatsApp is not installed", "Screen control is OFF. Tell the user to enable it",
        "That time is in the past", "No app can open it", "No clock app could set the alarm", "No writable calendar on this phone",
        "No such reminder", "No steps", "Chat \"x\" not found in WhatsApp", "Usage access is OFF. Tell the user", "Not sent: empty.", "NOT SAVED: couldn't", "Not possible: needs Android 10",
        "Automatic WhatsApp send didn't finish. Continue yourself", "Gmail is not connected. Open setup", "Email error: x",
        "The notification is gone. Do it yourself now", "Location is too vague right now",
    )

    /** "Try another way" is the wrong advice here: the user said no, has to choose, or must look first. */
    @Test fun openWaitsForTheUser() = all(
        Outcome.OPEN, "The user declined this action", "Permission not granted (READ_CONTACTS).", "Which prayer?",
        "Several contacts match \"أحمد\": أ, ب. Ask the user which one.", "None of these are saved places. Saved: x",
        "Pressed Send in WhatsApp to أحمد, but couldn't confirm it went.",
    )

    @Test fun theLogGetsOnlyTheStartOfAProblem() {
        assertEquals("Error", Outcome.problem("Error: private words"))
        assertEquals("The user declined", Outcome.problem("The user declined this action"))
        assertNull(Outcome.problem("No events"))
    }
}
