package com.myassistant.app.mail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportScheduleTest {
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test fun everyThreeDays() {
        val last = 1_000_000_000_000L
        assertFalse(ReportSchedule.isDue(last + day, last))
        assertFalse(ReportSchedule.isDue(last + 3 * day - 2 * hour, last))
        assertTrue(ReportSchedule.isDue(last + 3 * day - hour, last)) // the 12-hour worker may come a bit early
        assertTrue(ReportSchedule.isDue(last + 4 * day, last))
    }
}
