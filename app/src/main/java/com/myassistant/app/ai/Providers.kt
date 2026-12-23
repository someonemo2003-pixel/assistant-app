package com.myassistant.app.ai

import android.content.Context
import androidx.core.content.edit
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.security.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ProviderType { GEMINI, OPENAI_COMPATIBLE }

data class ProviderConfig(
    val id: String,
    val type: ProviderType,
    val name: String,
    val baseUrl: String,
    val model: String,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    /** Where to get a (free) key — shown as a link in settings. */
    val keyUrl: String? = null,
    val trusted: Boolean = builtIn,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("type", type.name).put("name", name).put("baseUrl", baseUrl)
        .put("trusted", trusted).put("model", model).put("enabled", enabled).put("builtIn", builtIn).put("keyUrl", keyUrl ?: "")

    companion object {
        fun fromJson(o: JSONObject) = ProviderConfig(
            id = o.getString("id"),
            type = runCatching { ProviderType.valueOf(o.getString("type")) }.getOrDefault(ProviderType.OPENAI_COMPATIBLE),
            name = o.optString("name"),
            baseUrl = o.optString("baseUrl"),
            model = o.optString("model"),
            trusted = o.optBoolean("trusted", true),
            enabled = o.optBoolean("enabled", true) && o.optBoolean("trusted", true),
            builtIn = o.optBoolean("builtIn", false),
            keyUrl = o.optString("keyUrl").ifBlank { null },
        )
    }
}

/** Ready-made providers, in the default fallback order. Add a line here to ship a new built-in one. */
object ProviderPresets {
    const val NVIDIA_URL = "https://integrate.api.nvidia.com/v1"
    const val KIMI_MODEL = "moonshotai/kimi-k3.1-pro"
    const val NEMOTRON_MODEL = "nvidia/nemotron-3-ultra-550b-a55b"
    const val GROQ_MODEL = "openai/gpt-oss-120b"

    fun cloudflareUrl(account: String): String =
        if (account.matches(Regex("[a-fA-F0-9]{32}"))) "https://api.cloudflare.com/client/v4/accounts/$account/ai/v1" else ""

    /**
     * New services stay out of every real request (chat, memory, background jobs, tools) until the user
     * approves them in settings: before that they only answer the general test question typed there.
     * Groq 20B is the same service and key as the already-approved Groq, so it starts approved.
     */
    val needsApproval = setOf("cloudflare", "mistral", "cohere", "modelscope")

    private val additions = listOf(
        ProviderConfig("groq-20b", ProviderType.OPENAI_COMPATIBLE, "Groq 20B", "https://api.groq.com/openai/v1",
            "openai/gpt-oss-20b", builtIn = true, keyUrl = "https://console.groq.com/keys"),
        ProviderConfig("cloudflare", ProviderType.OPENAI_COMPATIBLE, "Cloudflare Workers AI", "",
            "@cf/openai/gpt-oss-120b", builtIn = true, keyUrl = "https://dash.cloudflare.com/"),
        ProviderConfig("mistral", ProviderType.OPENAI_COMPATIBLE, "Mistral", "https://api.mistral.ai/openai/v1",
            "mistral-small-latest", builtIn = true, keyUrl = "https://console.mistral.ai/api-keys/"),
        ProviderConfig("cohere", ProviderType.OPENAI_COMPATIBLE, "Cohere", "https://api.cohere.ai/compatibility/v1",
            "command-a-plus-05-2026", builtIn = true, keyUrl = "https://dashboard.cohere.com/api-keys"),
        ProviderConfig("modelscope", ProviderType.OPENAI_COMPATIBLE, "ModelScope", "https://api-inference.modelscope.cn/v1",
            "Qwen/Qwen3-8B", builtIn = true, keyUrl = "https://www.modelscope.cn/my/myaccesstoken"),
    ).map { if (it.id in needsApproval) it.copy(trusted = false, enabled = false) else it }

    internal fun extend(existing: List<ProviderConfig>) = existing + additions.mapNotNull { preset ->
        val same = existing.filter { it.baseUrl == preset.baseUrl && it.baseUrl.isNotBlank() }
        when {
            existing.any { it.id == preset.id } || same.any { it.model == preset.model } -> null
            same.isNotEmpty() && same.none { it.enabled && it.trusted } -> preset.copy(enabled = false)
            else -> preset
        }
    }

    internal val original = listOf(
        // Reasoning and longer foreground requests.
        ProviderConfig(
            id = "nvidia-kimi", type = ProviderType.OPENAI_COMPATIBLE, name = "NVIDIA Kimi",
            baseUrl = NVIDIA_URL, model = KIMI_MODEL, builtIn = true,
            keyUrl = "https://build.nvidia.com/settings/api-keys",
        ),
        // Fast and still strong; uses the same NVIDIA key.
        ProviderConfig(
            id = "nvidia-nemotron", type = ProviderType.OPENAI_COMPATIBLE, name = "Nemotron 3 Ultra",
            baseUrl = NVIDIA_URL, model = NEMOTRON_MODEL, builtIn = true,
            keyUrl = "https://build.nvidia.com/settings/api-keys",
        ),
        // Default for phone actions before learning from local measurements.
        ProviderConfig(
            id = "groq", type = ProviderType.OPENAI_COMPATIBLE, name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            model = GROQ_MODEL, builtIn = true,
            keyUrl = "https://console.groq.com/keys",
        ),
        ProviderConfig(
            id = "gemini", type = ProviderType.GEMINI, name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-flash-latest", builtIn = true,
            keyUrl = "https://aistudio.google.com/apikey",
        ),
        ProviderConfig(
            id = "openrouter", type = ProviderType.OPENAI_COMPATIBLE, name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            model = "openrouter/free", builtIn = true,
            keyUrl = "https://openrouter.ai/keys",
        ),
    )
    val defaults = original + additions

    fun isNvidia(c: ProviderConfig) = "integrate.api.nvidia.com" in c.baseUrl
    fun isKimi(c: ProviderConfig) = isNvidia(c) && (c.model.startsWith("moonshotai/") || c.name.contains("kimi", true))
    fun isNemotron(c: ProviderConfig) = isNvidia(c) && (c.model.contains("nemotron") || c.name.contains("nemotron", true))
    fun isGroq(c: ProviderConfig) = "api.groq.com" in c.baseUrl

    /** Default order: Kimi → Nemotron → Groq → Gemini → OpenRouter → anything else. */
    fun rank(c: ProviderConfig) = when {
        isKimi(c) -> 0
        isNemotron(c) -> 1
        isGroq(c) -> 2
        c.type == ProviderType.GEMINI -> 3
        "openrouter.ai" in c.baseUrl -> 4
        else -> 5
    }
}

object ProviderFactory {
    fun create(config: ProviderConfig, apiKey: String): LlmProvider = when (config.type) {
        ProviderType.GEMINI -> GeminiProvider(config.name, config.baseUrl, apiKey, config.model)
        ProviderType.OPENAI_COMPATIBLE -> OpenAiCompatibleProvider(config.name, config.baseUrl, apiKey, config.model)
    }
}

/** Provider list (order = fallback order) persisted on the phone; keys kept in [SecretStore]. */
class ProviderStore(context: Context, private val secrets: SecretStore) {

    private val prefs = context.getSharedPreferences("providers", Context.MODE_PRIVATE)
    val health = ProviderHealth(context.getSharedPreferences("brain_stats", Context.MODE_PRIVATE))
    private val _configs = MutableStateFlow(load())
    val configs: StateFlow<List<ProviderConfig>> = _configs.asStateFlow()

    /** Bumps whenever a key changes so the UI can refresh "key saved" badges. */
    private val _keysVersion = MutableStateFlow(0)
    val keysVersion: StateFlow<Int> = _keysVersion.asStateFlow()

    init {
        if (!prefs.getBoolean("extra_brains_v1", false)) {
            save(ProviderPresets.extend(_configs.value))
            prefs.edit { putBoolean("extra_brains_v1", true) }
        }
    }

    fun hasKey(id: String) = apiKey(id)?.isNotBlank() == true

    /** The provider's own key, or the key of another provider on the same service (e.g. one NVIDIA key for both). */
    fun apiKey(id: String): String? {
        secrets.get(keyName(id))?.takeIf { it.isNotBlank() }?.let { return it }
        val me = _configs.value.firstOrNull { it.id == id } ?: return null
        if (me.baseUrl.isBlank()) return null
        return _configs.value.filter { it.id != id && it.trusted == me.trusted && it.baseUrl.trimEnd('/') == me.baseUrl.trimEnd('/') }
            .firstNotNullOfOrNull { secrets.get(keyName(it.id))?.takeIf { k -> k.isNotBlank() } }
    }

    fun setApiKey(id: String, key: String?) {
        if (apiKey(id) != key?.trim()) health.clear(id)
        secrets.put(keyName(id), key?.trim())
        _keysVersion.value++
    }

    fun upsert(input: ProviderConfig) {
        val config = if (input.trusted) input else input.copy(enabled = false)
        val list = _configs.value.toMutableList()
        val i = list.indexOfFirst { it.id == config.id }
        if (i >= 0) {
            val old = list[i]
            if (old.baseUrl != config.baseUrl) setApiKey(config.id, null)
            if (old.baseUrl != config.baseUrl || old.model != config.model || old.type != config.type) health.clear(config.id)
            list[i] = config
        } else list += config
        save(list)
    }

    fun remove(id: String) {
        save(_configs.value.filterNot { it.id == id })
        setApiKey(id, null)
    }

    fun move(id: String, delta: Int) {
        val list = _configs.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        save(list)
    }

    /** Enabled providers that have a key, in fallback order, with their ids. */
    fun activeProviders(): List<Pair<String, LlmProvider>> = _configs.value
        .filter { it.enabled && it.trusted && it.baseUrl.isNotBlank() }
        .mapNotNull { c -> apiKey(c.id)?.takeIf { it.isNotBlank() }?.let { c.id to ProviderFactory.create(c, it) } }

    private fun keyName(id: String) = "api_key_$id"

    /**
     * One-time setup of the recommended defaults on an existing install: fixes NVIDIA model names, adds the
     * missing built-ins, puts them in the recommended order, and returns (chat brain id, action brain id).
     */
    fun applyDefaultsOnce(): Pair<String?, String?>? {
        if (prefs.getBoolean("defaults_v2", false)) return null
        var list = _configs.value.map { c ->
            when {
                ProviderPresets.isKimi(c) && !c.model.startsWith("moonshotai/kimi") -> c.copy(model = ProviderPresets.KIMI_MODEL)
                ProviderPresets.isKimi(c) && c.model.endsWith("/") -> c.copy(model = ProviderPresets.KIMI_MODEL)
                ProviderPresets.isNemotron(c) && (c.model.endsWith("/") || !c.model.contains("nemotron")) -> c.copy(model = ProviderPresets.NEMOTRON_MODEL)
                c.id == "groq" && c.builtIn -> c.copy(model = ProviderPresets.GROQ_MODEL)
                else -> c
            }
        }
        // add the built-ins that aren't there yet (an existing NVIDIA provider already covers Kimi/Nemotron)
        for (p in ProviderPresets.original) {
            val covered = list.any { it.id == p.id } ||
                (ProviderPresets.isKimi(p) && list.any { ProviderPresets.isKimi(it) }) ||
                (ProviderPresets.isNemotron(p) && list.any { ProviderPresets.isNemotron(it) })
            if (!covered) list = list + p
        }
        list = list.sortedBy { ProviderPresets.rank(it) }
        save(list)
        prefs.edit { putBoolean("defaults_v2", true) }
        return list.firstOrNull { ProviderPresets.isKimi(it) }?.id to list.firstOrNull { ProviderPresets.isGroq(it) }?.id
    }

    private fun load(): List<ProviderConfig> {
        val stored = prefs.getString("list", null) ?: return ProviderPresets.defaults.also { prefs.edit { putBoolean("defaults_v2", true) } }
        return try {
            val arr = JSONArray(stored)
            (0 until arr.length()).map { ProviderConfig.fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            ProviderPresets.defaults
        }
    }

    private fun save(list: List<ProviderConfig>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit { putString("list", arr.toString()) }
        _configs.value = list
    }
}

class NoProvidersException : Exception("مفيش مزوّد شغال. افتح الإعدادات وحط مفتاح API واحد على الأقل.")

class AllProvidersFailedException(errors: List<String>) :
    Exception("مقدرتش أرد دلوقتي، كل العقول مردتش:\n" + errors.joinToString("\n"))

/** Tries each provider in order; if one fails (limit reached, offline, error) moves to the next. */
class ProviderRouter(
    private val firstTokenMs: Long = 8_000,
    val health: ProviderHealth = ProviderHealth(),
    private val providers: () -> List<Pair<String, LlmProvider>>,
) {

    private val fusedScripts = Regex("(?<=[\\u0621-\\u063a\\u0641-\\u064a])(?=[A-Za-z])|(?<=[A-Za-z])(?=[\\u0621-\\u063a\\u0641-\\u064a])")

    /** A reply that is gibberish: fake [[tool]] tags written as text, or Chinese/Japanese mixed in. */
    internal fun looksBroken(text: String, cjkTranslation: Boolean = false): Boolean {
        if (text.isBlank()) return false
        val fakeTags = Regex("""\[\[[a-z_]+""").findAll(text).count()
        val cjk = text.count { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' || it in '\uff00'..'\uffef' }
        val mixedInsideWords = fusedScripts.findAll(text).count()
        return fakeTags >= 2 || (cjk >= 3 && (!cjkTranslation || mixedInsideWords >= 2))
    }

    private val cjkTarget = Regex(
        "(?<![\\u0621-\\u064a])[وف]?(?:لل|بال|ل|ب)(?:يابان|صين)(?:ي(?:ه|ة)?)?|" +
            "(?<![\\u0621-\\u064a])(?:الى|إلى)\\s+(?:ال)?(?:يابان|صين)ي(?:ه|ة)?|" +
            "\\b(?:to|into|in)\\s+(?:japanese|chinese)\\b",
        RegexOption.IGNORE_CASE,
    )

    private fun requestsCjkTranslation(history: List<ChatMessage>): Boolean {
        val request = history.lastOrNull { it.role == com.myassistant.app.core.Role.USER }?.text.orEmpty()
        return cjkTarget.containsMatchIn(request)
    }

    /** Ids of the brains that can be used now (enabled with a key). */
    fun ids(): List<String> = providers().map { it.first }

    internal fun names(): Map<String, String> = providers().associate { (id, provider) -> id to provider.name }

    /** Display name of the brain with this id. */
    fun nameOf(id: String): String? = providers().firstOrNull { it.first == id }?.second?.name

    internal suspend fun probe(question: String): ChatMessage = complete(
        "Answer briefly in Egyptian Arabic.",
        listOf(ChatMessage(role = com.myassistant.app.core.Role.USER, text = question.take(1000))), emptyList(),
    )

    /** [preferred] = provider id to try first (e.g. the one chosen for chatting or for phone actions). */
    suspend fun complete(
        system: String,
        history: List<ChatMessage>,
        tools: List<ToolSpec>,
        preferred: String? = null,
        then: List<String> = emptyList(),
        background: Boolean = false,
        onResult: (id: String, success: Boolean, ms: Long?) -> Unit = { _, _, _ -> },
        onAttempt: (name: String, previousFailed: String?) -> Unit = { _, _ -> },
    ): ChatMessage {
        val all = providers()
        // preferred first, then the [then] ids in order, then everything else in the default order
        val order = (listOfNotNull(preferred) + then).distinct()
        if (all.isEmpty()) throw NoProvidersException()
        val ordered = order.mapNotNull { id -> all.firstOrNull { it.first == id } } + all.filterNot { it.first in order }
        val trace = kotlin.coroutines.coroutineContext[com.myassistant.app.agent.TaskTrace]
        val ready = ordered.filter { health.available(it.first) }
        if (ready.isEmpty()) {
            val now = health.now()
            val wait = all.minOf { health[it.first].waitSeconds(now) }
            throw ProviderException("كل العقول في فترة انتظار. جرّب بعد $wait ثانية.")
        }
        val now = health.now()
        val ranked = if (background) ready.sortedBy { (id, _) ->
            // Preserve the foreground model and, where possible, its shared service quota.
            when {
                id == preferred -> 4
                id in setOf("groq", "groq-20b") && preferred in setOf("groq", "groq-20b") -> 3
                id.startsWith("nvidia-") && preferred?.startsWith("nvidia-") == true -> 3
                health[id].remainingAt(now) == 1L -> 2
                id in listOf("cloudflare", "mistral", "nvidia-nemotron", "cohere", "modelscope") -> 0
                else -> 1
            }
        } else ready
        // A timeout or access/quota refusal is demoted for this task, but remains a last resort.
        val list = ranked.filterNot { health.failedInTask(trace, it.first) } +
            ranked.filter { health.failedInTask(trace, it.first) }
        val errors = mutableListOf<String>()
        var failed: String? = null
        trace?.nextStep()
        // Every provider gets complete call/result pairs; strict ones reject the request otherwise.
        // Only the answer the user sees: background jobs may ask for the word NONE.
        val inChat = kotlin.coroutines.coroutineContext[StreamNowKey] != null
        val dropNone = inChat && !EmptyAnswer.expected(history)
        val clean = RequestShape.paired(if (inChat) EmptyAnswer.without(history) else history)
        val cjkTranslation = requestsCjkTranslation(clean)
        val fullSize = RequestShape.size(system, clean, tools)
        for ((index, entry) in list.withIndex()) {
            val (id, p) = entry
            if (!health.available(id)) continue
            // The last provider has nobody to hand over to: let it finish under the normal call limits.
            val hasBackup = (index + 1..list.lastIndex).any { health.available(list[it].first) }
            val deadline = if (hasBackup || health.failedInTask(trace, id)) firstTokenMs else Long.MAX_VALUE
            // A provider that refused a request this big before gets the compact form straight away.
            val fit = health[id].fitChars
            var request = if (fit in 1 until fullSize) RequestShape.compact(system, clean, tools, fit)
                else RequestShape.Compact(clean, tools)
            var compacted = fit in 1 until fullSize
            while (true) {
                val attempt = ModelAttempt(if (kotlin.coroutines.coroutineContext[StreamNowKey] != null) trace else null)
                var failure: String? = null
                var retry = false
                health.running(id, true)
                try {
                    onAttempt(p.name, failed)
                    // One deadline spans streaming and any compatibility retry. Once the model
                    // starts producing content, the existing whole-call limit allows a long answer.
                    val reply = coroutineScope {
                        val response = async(Dispatchers.IO + attempt) {
                            p.complete(system, request.history, request.tools).also {
                                if (it.text.isBlank() && it.toolCalls.isEmpty()) throw ProviderException("رد فارغ")
                                attempt.token()
                            }
                        }
                        if (withTimeoutOrNull(deadline) { attempt.started.await() } == null) {
                            failure = "first_token_timeout"
                            response.cancel()
                            throw ProviderException("المزوّد اتأخر في بداية الرد")
                        }
                        response.await()
                    }
                    // Some free models break down and write fake tool tags or other languages: try the next one.
                    if (reply.toolCalls.isEmpty() && looksBroken(reply.text, cjkTranslation)) throw ProviderException("رد مكسور")
                    if (dropNone && EmptyAnswer.matches(reply.text)) {
                        if (reply.toolCalls.isEmpty()) throw ProviderException("رد مكسور")
                        return reply.copy(text = "", providerName = p.name)
                    }
                    return reply.copy(providerName = p.name)
                } catch (e: CancellationException) {
                    failure = "cancelled"
                    throw e
                } catch (e: Exception) {
                    val sent = RequestShape.size(system, request.history, request.tools)
                    if (failure == null && e !is RateLimited && RequestShape.tooLarge(e.message)) {
                        // Too big for this provider: remember what fits and try once more in the compact form.
                        val target = RequestShape.limits(e.message)?.let { (limit, requested) ->
                            (sent.toLong() * limit * 85 / (requested.toLong() * 100)).toInt()
                        } ?: (sent / 2)
                        health.fit(id, target)
                        failure = "too_large"
                        if (!compacted) {
                            compacted = true
                            retry = true
                            request = RequestShape.compact(system, clean, tools, target.coerceAtLeast(2_000))
                        }
                    }
                    if (failure == null) failure = Regex("HTTP [0-9]{3}").find(e.message.orEmpty())?.value ?: when {
                        e.message == "رد مكسور" -> "broken_reply"
                        e.message?.contains("فارغ") == true -> "empty_reply"
                        else -> e.javaClass.simpleName
                    }
                    if (!retry) {
                        if (failure in setOf("first_token_timeout", "HTTP 401", "HTTP 403", "HTTP 429")) {
                            health.failForTask(trace, id)
                        }
                        errors += "• ${p.name}: ${RequestShape.reason(failure)}"
                        failed = p.name
                    }
                } finally {
                    health.running(id, false)
                    // A request that only needed shrinking is not held against the provider.
                    if (failure != "cancelled" && !retry) {
                        health.record(id, attempt.firstToken, failure, attempt.quota)
                        onResult(id, failure == null, attempt.firstToken)
                    }
                    trace?.attempt(p.name, system.length, request.tools.size, attempt.firstByte, attempt.firstToken, attempt.elapsed(), failure)
                }
                if (!retry) break
            }
        }
        throw AllProvidersFailedException(errors)
    }
}
