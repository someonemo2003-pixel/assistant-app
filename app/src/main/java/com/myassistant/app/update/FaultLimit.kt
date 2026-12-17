package com.myassistant.app.update

/** Which faults are worth keeping (pure, for tests): the same fault once a day, and at most [MAX_PER_DAY] a day. */
object FaultLimit {
    const val MAX_PER_DAY = 15

    /** Same kind + the first lines of the error = the same fault. */
    fun signature(kind: String, details: String): String =
        (kind + details.lineSequence().take(4).joinToString("|")).hashCode().toString()

    fun keep(signature: String, seenToday: Set<String>, countToday: Int): Boolean =
        signature !in seenToday && countToday < MAX_PER_DAY
}
