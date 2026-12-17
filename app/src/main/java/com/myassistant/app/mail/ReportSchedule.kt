package com.myassistant.app.mail

/** When the 3-day report is due (pure, for tests). */
object ReportSchedule {
    const val EVERY_DAYS = 3
    private const val DAY = 86_400_000L
    /** The worker runs every ~12 hours, so an hour early still counts (otherwise it could slip by half a day). */
    private const val EARLY = 3_600_000L

    fun isDue(now: Long, last: Long): Boolean = now - last >= EVERY_DAYS * DAY - EARLY
}
