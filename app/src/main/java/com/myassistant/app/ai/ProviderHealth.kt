package com.myassistant.app.ai

import android.content.SharedPreferences
import com.myassistant.app.agent.TaskTrace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Headers
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal class RateLimited : Exception("HTTP 429 — المزوّد طلب ننتظر شوية")

internal data class Quota(val remaining: Long?, val expires: Long, val retryAt: Long) {
    companion object {
        private val duration = Regex("""(\d+(?:\.\d+)?)(ms|s|m|h|d)""")

        private fun deadline(value: String?, now: Long): Long? {
            val s = value?.trim() ?: return null
            s.toLongOrNull()?.let { return now + it.coerceIn(0, (Long.MAX_VALUE - now) / 1000) * 1000 }
            val parts = duration.findAll(s).toList()
            if (parts.isNotEmpty() && parts.joinToString("") { it.value } == s) {
                val ms = parts.sumOf {
                    it.groupValues[1].toDouble() * when (it.groupValues[2]) {
                        "d" -> 86_400_000
                        "h" -> 3_600_000
                        "m" -> 60_000
                        "s" -> 1000
                        else -> 1
                    }
                }
                return now + kotlin.math.ceil(ms).toLong()
            }
            return runCatching { ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        }

        fun read(headers: Headers, code: Int, now: Long): Quota {
            fun left(unit: String) = headers["x-ratelimit-remaining-$unit"]?.toLongOrNull()?.takeIf { it >= 0 }
            fun reset(unit: String): Long? {
                val value = headers["x-ratelimit-reset-$unit"]
                // Some compatible services send Unix seconds instead of a duration.
                val number = value?.toLongOrNull()
                val time = when {
                    number == null || number < 1_000_000_000L -> deadline(value, now)
                    number < 10_000_000_000L -> number * 1000
                    else -> number
                }
                return time?.takeIf { it > now }
            }
            val requests = left("requests")
            val reset = reset("requests")
            val exhausted = maxOf(if (requests == 0L) reset ?: 0 else 0,
                if (left("tokens") == 0L) reset("tokens") ?: 0 else 0)
            val until = if (code == 429) {
                deadline(headers["Retry-After"], now)?.takeIf { it > now }
                    ?: exhausted.takeIf { it > now } ?: (now + 60_000)
            } else exhausted
            return Quota(requests, reset ?: (now + 60_000), until)
        }
    }
}

data class BrainStats(
    val attempts: Int = 0, val successes: Int = 0, val startupMs: Long? = null,
    val retryAt: Long = 0, val remaining: Long? = null, val expires: Long = 0,
    val tools: Int = 0, val toolsOk: Int = 0, val egyptian: Int = 0,
    val lastFailure: String = "",
    /** Largest request (in [RequestShape.size] characters) this provider is expected to accept; 0 = unknown. */
    val fitChars: Int = 0,
) {
    fun remainingAt(now: Long) = remaining?.takeIf { now < expires }
    fun waitSeconds(now: Long) = ((retryAt - now).coerceAtLeast(0) + 999) / 1000
    fun quotaText(now: Long): String {
        val left = remainingAt(now)?.let { "المتبقي $it طلب" } ?: "الحصة غير معروفة"
        return if (retryAt > now) "$left · انتظار ${waitSeconds(now)} ث" else left
    }

    internal fun json() = JSONObject().put("attempts", attempts).put("ok", successes).put("ms", startupMs)
        .put("retry", retryAt).put("left", remaining).put("expires", expires).put("tools", tools)
        .put("toolsOk", toolsOk).put("egyptian", egyptian).put("failure", lastFailure).put("fit", fitChars)

    internal companion object {
        fun decode(o: JSONObject) = BrainStats(o.optInt("attempts"), o.optInt("ok"), o.optLong("ms", -1).takeIf { it >= 0 },
            o.optLong("retry"), o.optLong("left", -1).takeIf { it >= 0 }, o.optLong("expires"), o.optInt("tools"),
            o.optInt("toolsOk"), o.optInt("egyptian"), o.optString("failure"), o.optInt("fit"))
    }
}

/** Device-local counters only. Never store prompts, responses, URLs, keys or server error bodies. */
class ProviderHealth(private val prefs: SharedPreferences? = null, internal val now: () -> Long = System::currentTimeMillis) {
    /** Failures belong to one user task, not to the persisted provider score or the next request. */
    private val taskFailures = java.util.WeakHashMap<TaskTrace, MutableSet<String>>()

    @Synchronized internal fun failedInTask(task: TaskTrace?, id: String): Boolean =
        task != null && taskFailures[task]?.contains(id) == true

    @Synchronized internal fun failForTask(task: TaskTrace?, id: String) {
        if (task != null) taskFailures.getOrPut(task) { mutableSetOf() }.add(id)
    }

    private val state = MutableStateFlow(prefs?.all.orEmpty().mapNotNull { (id, value) ->
        runCatching { id to BrainStats.decode(JSONObject(value as String)) }.getOrNull()
    }.toMap())
    val stats = state.asStateFlow()
    private val active = MutableStateFlow<Map<String, Int>>(emptyMap())
    val running = active.asStateFlow()

    @Synchronized internal fun running(id: String, started: Boolean) {
        val count = (active.value[id] ?: 0) + if (started) 1 else -1
        active.value = if (count <= 0) active.value - id else active.value + (id to count)
    }

    operator fun get(id: String) = state.value[id] ?: BrainStats()
    fun available(id: String) = get(id).retryAt <= now()

    @Synchronized private fun change(id: String, update: (BrainStats) -> BrainStats?) {
        val s = update(get(id))
        state.value = if (s == null) state.value - id else state.value + (id to s)
        prefs?.edit()?.putString(id, s?.json()?.toString())?.apply()
    }

    fun clear(id: String) = change(id) { null }
    fun rateEgyptian(id: String, vote: Int) = change(id) { it.copy(egyptian = vote.coerceIn(-1, 1)) }
    internal fun fit(id: String, chars: Int) = change(id) { it.copy(fitChars = chars.coerceAtLeast(2_000)) }
    fun tool(id: String, ok: Boolean) = change(id) { it.copy(tools = it.tools + 1, toolsOk = it.toolsOk + if (ok) 1 else 0) }

    internal fun record(id: String, token: Long?, failure: String?, quota: Quota?) = change(id) { s ->
        val ms = if (token == null || failure != null) s.startupMs else s.startupMs?.let { (3 * it + token) / 4 } ?: token
        val retry = quota?.retryAt?.takeIf { it > 0 } ?: if (failure == "HTTP 429") now() + 60_000 else 0
        s.copy(attempts = s.attempts + 1, successes = s.successes + if (failure == null) 1 else 0,
            lastFailure = failure.orEmpty(), startupMs = ms, retryAt = maxOf(s.retryAt, retry),
            remaining = quota?.remaining, expires = quota?.expires ?: 0)
    }

    /** Grounded search uses a separate Gemini API path. Respect its quota without scoring it as chat. */
    internal suspend fun <T> direct(id: String, request: suspend () -> T): T? {
        if (!available(id)) return null
        val attempt = ModelAttempt(null)
        running(id, true)
        return try {
            withContext(attempt) { request() }
        } finally {
            running(id, false)
            attempt.quota?.let { q ->
                change(id) { it.copy(retryAt = maxOf(it.retryAt, q.retryAt), remaining = q.remaining, expires = q.expires) }
            }
        }
    }

    fun fastest(ids: List<String>): String? {
        val snapshot = state.value
        val at = now()
        return ids.mapNotNull { id ->
            snapshot[id]?.takeIf { it.retryAt <= at }?.startupMs?.let { id to it }
        }.minByOrNull { it.second }?.first
    }
}
