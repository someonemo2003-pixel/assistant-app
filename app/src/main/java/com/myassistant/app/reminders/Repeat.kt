package com.myassistant.app.reminders

import java.util.Calendar

/** When a repeating reminder comes next (plain Kotlin, so it is tested on its own). */
object Repeat {
    /** The first time after [after] that [at] lands on, stepping by [repeat] (daily, weekly, monthly). Other: [at]. */
    fun next(at: Long, repeat: String, after: Long): Long {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        do {
            when (repeat) {
                "daily" -> c.add(Calendar.DAY_OF_MONTH, 1)
                "weekly" -> c.add(Calendar.WEEK_OF_YEAR, 1)
                "monthly" -> c.add(Calendar.MONTH, 1)
                else -> return at
            }
        } while (c.timeInMillis <= after)
        return c.timeInMillis
    }
}
