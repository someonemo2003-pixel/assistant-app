package com.myassistant.app.data

/**
 * Remembers the last text written for each notification (pure, for tests), so an update of a notification with the
 * same words isn't written in the chat again. Forgets everything past [max] keys, to stay small.
 */
class LastTexts(private val max: Int = 200) {
    private val last = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** True the first time [body] is seen for [key] (and remembers it). */
    fun isNew(key: String, body: String): Boolean {
        if (body.isEmpty() || last.put(key, body) == body) return false
        if (last.size > max) { last.clear(); last[key] = body }
        return true
    }
}
