package com.myassistant.app.agent

import android.content.Context
import androidx.core.content.edit
import com.myassistant.app.semantic.EmbedKind
import com.myassistant.app.semantic.MeaningModel
import com.myassistant.app.semantic.Vectors
import com.myassistant.app.tools.Tool
import com.myassistant.app.ai.ToolSpec
import com.myassistant.app.ai.ProviderHealth
import com.myassistant.app.memory.ArabicText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    enum class Kind { PHONE, WEB, HARD, CHAT }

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
    private val vectors = DispatchVectors(java.io.File(context.cacheDir, "dispatcher-gemma-v1"))
    private val warming = Mutex()

    private fun toolKey(tool: Tool) = DispatchVectors.key(tool.name, "${tool.title}. ${tool.description}", EmbedKind.DOCUMENT)
    private fun exampleKey(text: String) = DispatchVectors.key("example", text, EmbedKind.SIMILARITY)

    suspend fun warm(all: List<Tool>) = withContext(Dispatchers.IO) {
        val m = meaning?.takeIf { it.isReady } ?: return@withContext
        warming.withLock {
            for (text in examples.values.flatten()) {
                vectors.warm(exampleKey(text)) { m.embed(text, EmbedKind.SIMILARITY) }
            }
            for (tool in all) {
                vectors.warm(toolKey(tool)) { m.embed("${tool.title}. ${tool.description}", EmbedKind.DOCUMENT) }
            }
        }
    }

    suspend fun classify(text: String): Kind {
        val rules = byWords(text)
        if (rules != Kind.CHAT || simpleTools(text) != null) return rules
        return meaningKind(text)?.takeUnless { it == Kind.HARD } ?: rules
    }

    private suspend fun meaningKind(text: String): Kind? {
        val m = meaning?.takeIf { it.isReady } ?: return null
        val ex = examples.mapValues { (_, list) -> list.map { vectors.get(exampleKey(it)) ?: return null } }
        val q = m.embed(text, EmbedKind.SIMILARITY) ?: return null
        val scored = ex.mapValues { (_, vs) -> vs.maxOfOrNull { Vectors.dot(q, it) } ?: 0f }
        val best = scored.maxByOrNull { it.value } ?: return null
        return if (best.value >= 0.45f) best.key else null
    }

    // ---------- 2) which model ----------

    /**
     * Order of models to try. The user's chosen brains come first for their kind of work; a model that keeps
     * failing on this kind of request moves to the back.
     */
    fun order(kind: Kind, chatBrain: String, actionBrain: String, available: List<String>,
              health: ProviderHealth, attachment: Boolean, arabic: Boolean): List<String> {
        val base = ranked(kind, chatBrain, actionBrain, available, health, attachment, arabic) { id ->
            prefs.getFloat("startup_${kind.name}|$id", health[id].startupMs?.toFloat() ?: 2500f)
        }
        val (good, bad) = base.partition { failureRate(kind, it) < 0.5f }
        val pin = if (kind == Kind.PHONE || kind == Kind.WEB) actionBrain else chatBrain
        val order = good + bad
        return if (pin in available) listOf(pin) + (order - pin) else order
    }

    fun record(kind: Kind, provider: String, ok: Boolean, firstTokenMs: Long? = null) {
        if (ok && firstTokenMs != null) {
            val key = "startup_${kind.name}|$provider"
            val previous = prefs.getFloat(key, firstTokenMs.toFloat())
            prefs.edit { putFloat(key, previous * 0.75f + firstTokenMs * 0.25f) }
        }
        val k = "${kind.name}|$provider"
        // Recent results count more: scores decay so a model can win its place back.
        val tries = prefs.getFloat("t_$k", 0f) * 0.9f + 1f
        val fails = prefs.getFloat("f_$k", 0f) * 0.9f + if (ok) 0f else 1f
        prefs.edit { putFloat("t_$k", tries).putFloat("f_$k", fails) }
    }

    private fun failureRate(kind: Kind, provider: String): Float {
        val t = prefs.getFloat("t_${kind.name}|$provider", 0f)
        if (t < 3f) return 0f
        return prefs.getFloat("f_${kind.name}|$provider", 0f) / t
    }

    // ---------- 3) which tools ----------

    /**
     * Only the tools related to this request (plus a core set and any used earlier in the chat); null = send all
     * (the meaning model isn't ready and the words don't tell). The model can always ask for more with find_tools.
     */
    suspend fun pickTools(text: String, kind: Kind, all: List<Tool>, alwaysInclude: Set<String>): List<ToolSpec>? {
        if (all.size <= MAX_TOOLS) return null
        val m = meaning?.takeIf { it.isReady } ?: return pickByWords(text, kind, all, alwaysInclude)
        // During cold warm-up go by the words instead of embedding the corpus inline.
        val candidates = all.map { it to (vectors.get(toolKey(it)) ?: return pickByWords(text, kind, all, alwaysInclude)) }
        val q = m.embed(text, EmbedKind.QUERY) ?: return null
        val scored = candidates.map { (tool, v) -> tool to Vectors.dot(q, v) }
        val wanted = CORE + alwaysInclude + KIND_TOOLS[kind].orEmpty()
        val top = scored.sortedByDescending { it.second }.take(MAX_TOOLS).map { it.first.name }.toSet()
        return all.filter { it.name in top || it.name in wanted }.map { ToolSpec(it.name, it.description, it.parameters) }
    }

    private fun pickByWords(text: String, kind: Kind, all: List<Tool>, alwaysInclude: Set<String>): List<ToolSpec>? {
        if (kind == Kind.WEB) return null
        val wanted = (ToolTopics.pick(text, all) ?: return null) + CORE + alwaysInclude + KIND_TOOLS[kind].orEmpty()
        return all.filter { it.name in wanted }.map { ToolSpec(it.name, it.description, it.parameters) }
    }

    companion object {
        private const val forNova = "(?:ال)?(?:سؤال|اسئل|استفسار|كلام)|بال|(?:بسرعه|باختصار|بصراحه|بجد|بهدوء|بصوت|دلوقتي|تاني|يا|لو|من|في|وقولي)(?!\\p{L})"

        // Matched on ArabicText.fold: أ/إ → ا, ى → ي, ة → ه, no diacritics.
        private val phoneWords = Regex(
            "افتح|شغل|اقفل|ابعت|اتصل|كلم|منبه|فكرني|صوت|واي فاي|بلوتوث|سجل|احذف|صور|رساله|رسايل|اشعار|امسح|" +
                "(?<!\\p{L})[وف]?[تا]?صحيني|" + // not "بتنصحيني"
                "الغي(?:ه|ها|هم|لي)?(?!\\p{L})|" + // not "الغيوم"
                // "رد عليه / على أحمد", but "رد عليّ بالعربي" and "رد على سؤالي" are for Nova itself
                "(?<!\\p{L})رد علي(?:ه|ها|هم| (?!$forNova)\\p{L}+)(?!\\p{L})|" + Smarts.END_CALL + "|" +
                "open|call|send|alarm|remind|wifi|volume",
            RegexOption.IGNORE_CASE,
        )

        internal fun byWords(text: String): Kind = when {
            Smarts.isWebRequest(text) -> Kind.WEB
            Smarts.isHardQuestion(text) -> Kind.HARD
            phoneWords.containsMatchIn(ArabicText.fold(Smarts.withoutEmails(text))) -> Kind.PHONE
            else -> Kind.CHAT
        }

        // Only narrow self-contained requests. Follow-ups, attachments and routines keep full context.
        private val smallTalk = Regex(
            "(?:ممكن )?(?:يا نوفا )?(?:تقولي )?(?:صباح الخير|مساء الخير|عامل[ةه]? ايه|ازيك|شكرا|احكيلي نكت[ةه]|اهلا|سلام|hi|hello|thanks)(?: يا نوفا| النهارده)?",
        )
        private val reminder = Regex("""فكّ?رني (?:بكره|بكرة|النهارده|غدا|بعد بكره) (?:الساع[ةه] )?[\p{N}:]+(?: الصبح| بالليل| مساء| صباحا)?""")

        internal fun simpleTools(text: String): Set<String>? {
            val clean = text.trim().trimEnd('؟', '?', '!', '.', '،').trim().lowercase()
                .replace('أ', 'ا').replace('إ', 'ا')
            return when {
                smallTalk.matches(clean) -> setOf("remember", "search_memory", "search_chats")
                reminder.matches(clean) -> setOf("add_reminder", "list_reminders", "search_memory")
                else -> null
            }
        }

        internal fun ranked(
            kind: Kind, chat: String, action: String, available: List<String>, health: ProviderHealth,
            attachment: Boolean, arabic: Boolean, latency: (String) -> Float,
        ): List<String> {
            val phone = kind == Kind.PHONE || kind == Kind.WEB
            val ordered = preferred(kind, chat, action, available) { id ->
                val s = health[id]
                val toolPenalty = if (phone) 6000f * (s.tools - s.toolsOk) / (s.tools + 2) else 0f
                val languageBonus = if (arabic && !phone) 1000f * s.egyptian else 0f
                val low = if (s.remainingAt(health.now()) == 1L) 4000f else 0f
                latency(id) + toolPenalty + low - languageBonus
            }
            val pin = if (phone) action else chat
            return (listOf(pin) + (if (attachment) listOf("gemini") else emptyList()) + ordered)
                .filter { it in available }.distinct()
        }

        internal fun preferred(
            kind: Kind, chat: String, action: String, available: List<String>,
            latency: (String) -> Float = { Float.MAX_VALUE },
        ): List<String> {
            val groq = if (kind == Kind.CHAT) listOf("groq-20b", "groq") else listOf("groq", "groq-20b")
            val fast = (groq + listOf("gemini", "mistral", "cloudflare", "nvidia-nemotron", "cohere", "modelscope"))
                .filter { it in available }.sortedBy(latency)
            val first = when (kind) {
                Kind.PHONE -> listOf(action) + fast + chat
                Kind.WEB -> listOf(action, "gemini") + fast + chat
                Kind.HARD -> listOf("nvidia-kimi", chat) + fast
                Kind.CHAT -> listOf(chat) + fast
            }
            return (first + available).filter { it in available }.distinct()
        }

        const val MAX_TOOLS = 22
        val CORE = setOf("remember", "forget_memory", "search_memory", "search_chats", "web_search", "open_app", "change_setting", "app_settings", "make_file", "read_attachment", "tools_report", "tools_put_away")
        val KIND_TOOLS = mapOf(
            Kind.WEB to setOf("edge_open", "edge_read_page", "edge_click", "edge_fill", "edge_tabs", "edge_history", "edge_bookmarks"),
            Kind.PHONE to setOf("read_screen", "tap", "type_text", "do_steps", "press_button", "scroll"),
        )
    }
}
