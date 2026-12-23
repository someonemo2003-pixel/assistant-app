package com.myassistant.app.tools

/** What a tool's answer means. The only place that reads result texts: a new way to fail is added here. */
enum class Outcome {
    DONE,
    /** It worked and there was nothing to show, like an empty calendar. */
    EMPTY,
    FAILED,
    /** Not done, and another way isn't the answer: the user said no, has to choose or allow, or a send isn't confirmed. */
    OPEN;

    companion object {
        private val open = listOf(
            "The user declined", "Permission not granted", "Which ", "None of ", "Several contacts match", "Pressed Send", "REFUSED",
        )
        private val failed = listOf(
            "Error", "{\"error\"", "Unknown", "Missing", "Invalid", "Cannot", "Could not", "Couldn't", "App not found", "File not found",
            "Folder not found", "Email not found", "Chat \"", "Place \"", "Bad start time", "Need '", "That time is in the past",
            "WhatsApp is not installed", "Automatic WhatsApp send didn't finish", "The notification is gone", "Not sent", "NOT SAVED", "Not possible", "Not linked",
            "Not a text file", "Screen control is OFF", "Screen not available", "Usage access is OFF", "Location unknown",
            "Location is too vague", "Gmail is not connected", "Gmail error", "Gmail login failed", "Email error",
            "Telegram didn't", "Termux can't", "Nothing to save", "Nothing to open",
            // "No events" is an answer, these are not.
            "No app can", "No clock app", "No writable calendar", "No steps", "No such ", "No account matches", "No routine called",
            "No provider named", "No data for that report", "No internet", "No connection", "No permission",
        )

        fun of(result: String): Outcome = when {
            result.isBlank() || result == "null" -> EMPTY
            open.any(result::startsWith) -> OPEN
            failed.any(result::startsWith) -> FAILED
            result.startsWith("No ") || result.startsWith("Nothing ") -> EMPTY
            else -> DONE
        }

        /** The start of the text that says it wasn't done, for the task log (never the whole result, which can be private). */
        fun problem(result: String): String? = (open + failed).firstOrNull(result::startsWith)
    }
}
