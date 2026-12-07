package com.myassistant.app.agent

import android.content.Context
import com.myassistant.app.semantic.EmbedKind
import com.myassistant.app.semantic.MeaningModel
import com.myassistant.app.semantic.Vectors
import com.myassistant.app.tools.Tool
import com.myassistant.app.ai.ToolSpec
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The "manager" in front of the big brains. After the fast brain passes on a request, it decides in a few
 * milliseconds, on the phone: what kind of request this is, which model should take it (learning from which ones
 * worked before), and which tools to show that model (only related ones, so it's faster and less confused).
 *
 * Uses the on-device meaning model when downloaded; falls back to word rules otherwise.
 */
class Dispatcher(context: Context, private val meaning: MeaningModel?) {

    enum class Kind(val label: String) { PHONE("موبايل"), WEB("مواقع"), HARD("تفكير"), CHAT("كلام") }

    data class Plan(val kind: Kind, val order: List<String>, val tools: List<ToolSpec>?)

    private val prefs = context.getSharedPreferences("dispatcher", Context.MODE_PRIVATE)

    // ---------- 1) what kind of request ----------

    private val examples = mapOf(
        Kind.PHONE to listOf(
            "افتح واتساب وابعت لأحمد إني جاي", "شغل منبه الساعة 7", "اتصل بماما", "اقفل الواي فاي", "علّي الصوت",
            "ابعت رسالة لمحمد", "صوّر الشاشة", "شغّل أغنية", "فكّرني بكرة الساعة 5", "سجل مصروف 50 جنيه",
        ),
        Kind.WEB to listOf(
            "افتحلي موقع جوميا ودوّر على سماعة", "ادخل على الموقع واحجز", "قارن سعر الموبايل في أمازون ونون",
            "سجل دخول في الموقع", "اقرالي الصفحة دي", "دوّر على النت عن", "نزّل الملف من اللينك",
        ),
        Kind.HARD to listOf(
            "ليه الدولار بيغلى", "اشرحلي النسبية ببساطة", "قارن بين الخيارين وقولي أحسن واحد", "اعملي خطة مذاكرة لشهر",
            "احسب لو حطيت 1000 كل شهر بفايدة 20%", "حلل الموقف ده وانصحني", "اكتبلي كود بايثون",
        ),
        Kind.CHAT to listOf("صباح الخير", "عامل ايه", "شكرا", "احكيلي نكتة", "أنا زهقان", "تمام كده"),
    )
    private var exampleVectors: Map<Kind, List<FloatArray>>? = null
    private val vecLock = Mutex()

    suspend fun classify(text: String): Kind {
        meaningKind(text)?.let { return it }
        return when {
            Smarts.isWebRequest(text) -> Kind.WEB
            Smarts.isHardQuestion(text) -> Kind.HARD
            phoneWords.containsMatchIn(text) -> Kind.PHONE
            text.trim().length < 25 -> Kind.CHAT
            else -> Kind.HARD
        }
    }

    private val phoneWords = Regex(
        "افتح|شغل|شغّل|اقفل|ابعت|اتصل|كلم|منبه|فكرني|فكّرني|صوت|واي فاي|بلوتوث|سجل|احذف|صور|رسالة|رسايل|اشعار|إشعار|" +
            "open|call|send|alarm|remind|wifi|volume",
        RegexOption.IGNORE_CASE,
    )

    private suspend fun meaningKind(text: String): Kind? {
        val m = meaning?.takeIf { it.isReady } ?: return null
        val q = m.embed(text, EmbedKind.SIMILARITY) ?: return null
        val ex = vecLock.withLock {
            exampleVectors ?: examples.mapValues { (_, list) -> list.mapNotNull { m.embed(it, EmbedKind.SIMILARITY) } }
                .also { exampleVectors = it }
        }
        val scored = ex.mapValues { (_, vs) -> vs.maxOfOrNull { Vectors.dot(q, it) } ?: 0f }
        val best = scored.maxByOrNull { it.value } ?: return null
        return if (best.value >= 0.45f) best.key else null
    }

    // ---------- 2) which model ----------

    /**
     * Order of models to try. The user's chosen brains come first for their kind of work; a model that keeps
     * failing on this kind of request moves to the back.
     */
    fun order(kind: Kind, chatBrain: String, actionBrain: String, available: List<String>): List<String> {
        val base = when (kind) {
            Kind.PHONE -> listOf(actionBrain, "groq", "gemini", chatBrain)
            Kind.WEB -> listOf(actionBrain, "gemini", "groq", chatBrain)
            Kind.HARD -> listOf("nvidia-kimi", chatBrain, "gemini", "nvidia-nemotron")
            Kind.CHAT -> listOf(chatBrain, "groq", "gemini")
        }.filter { it.isNotBlank() && it in available }.distinct()
        val (good, bad) = (base + available.filterNot { it in base }).partition { failureRate(kind, it) < 0.5f }
        return good + bad
    }

    fun record(kind: Kind, provider: String, ok: Boolean) {
        val k = "${kind.name}|$provider"
        // Recent results count more: scores decay so a model can win its place back.
        val tries = prefs.getFloat("t_$k", 0f) * 0.9f + 1f
        val fails = prefs.getFloat("f_$k", 0f) * 0.9f + if (ok) 0f else 1f
        prefs.edit().putFloat("t_$k", tries).putFloat("f_$k", fails).apply()
    }

    private fun failureRate(kind: Kind, provider: String): Float {
        val t = prefs.getFloat("t_${kind.name}|$provider", 0f)
        if (t < 3f) return 0f
        return prefs.getFloat("f_${kind.name}|$provider", 0f) / t
    }

    // ---------- 3) which tools ----------

    private val toolVectors = HashMap<String, FloatArray>()

    /**
     * Only the tools related to this request (plus a core set and any used earlier in the chat); null = send all
     * (when the meaning model isn't ready). The model can always ask for more with find_tools.
     */
    suspend fun pickTools(text: String, kind: Kind, all: List<Tool>, alwaysInclude: Set<String>): List<ToolSpec>? {
        val m = meaning?.takeIf { it.isReady } ?: return null
        if (all.size <= MAX_TOOLS) return null
        val q = m.embed(text, EmbedKind.QUERY) ?: return null
        val scored = all.map { t ->
            val key = t.name + "|" + t.description.hashCode()
            val v = vecLock.withLock { toolVectors[key] } ?: m.embed("${t.title}. ${t.description}", EmbedKind.DOCUMENT)
                ?.also { vecLock.withLock { toolVectors[key] = it } }
            t to (v?.let { Vectors.dot(q, it) } ?: 0f)
        }
        val wanted = CORE + alwaysInclude + KIND_TOOLS[kind].orEmpty()
        val top = scored.sortedByDescending { it.second }.take(MAX_TOOLS).map { it.first.name }.toSet()
        return all.filter { it.name in top || it.name in wanted }.map { ToolSpec(it.name, it.description, it.parameters) }
    }

    companion object {
        const val MAX_TOOLS = 22
        val CORE = setOf("remember", "search_memory", "search_chats", "web_search", "open_app", "change_setting", "app_settings", "make_file", "read_attachment", "tools_report", "tools_put_away")
        val KIND_TOOLS = mapOf(
            Kind.WEB to setOf("edge_open", "edge_read_page", "edge_click", "edge_fill", "edge_tabs", "edge_history", "edge_bookmarks"),
            Kind.PHONE to setOf("read_screen", "tap", "type_text", "do_steps", "press_button", "scroll"),
        )
    }
}
