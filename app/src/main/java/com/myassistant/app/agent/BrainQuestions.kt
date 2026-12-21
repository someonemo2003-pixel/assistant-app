package com.myassistant.app.agent

import com.myassistant.app.ai.ProviderRouter
import com.myassistant.app.fast.FastParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only exact, standalone questions. Never send diagnostic queries or the task log to a model. */
internal object BrainQuestions {
    suspend fun answer(text: String, router: ProviderRouter, select: (String) -> Unit,
                       recent: () -> JSONObject?): String? {
        val q = FastParser.normalize(text)
        return when (q) {
            "انهي عقل اسرع عندي", "ايه اسرع عقل عندي", "مين اسرع عقل", "استخدم اسرع عقل متاح" -> {
                val id = router.health.fastest(router.ids()) ?: return "لسه مفيش قياس لعقل متاح. جرّب العقول من الإعدادات."
                val use = q.startsWith("استخدم")
                if (use) select(id)
                val name = router.nameOf(id)
                val ms = router.health[id].startupMs
                if (use) "هستخدم $name للدردشة في الجلسة دي. متوسط بداية الرد $ms ملّي ثانية."
                else "أسرع عقل متاح من اللي جرّبتهم هو $name. متوسط بداية الرد $ms ملّي ثانية."
            }
            "فاضلي كام طلب مجاني", "فاضلي كام طلب", "فاضل كام طلب مجاني" -> {
                val now = router.health.now()
                val lines = router.names().map { (id, name) -> "$name · ${router.health[id].quotaText(now)}" }
                if (lines.isEmpty()) "مفيش عقول مفعّلة بمفتاح."
                else "دي حدود الطلبات المعلنة، ومش شرط كلها مجانية. ممكن أكتر من موديل يشتركوا في نفس الحصة.\n" + lines.joinToString("\n")
            }
            "ليه الرد اتاخر", "ليه الرد اتاخر كده", "ليه اتاخرت" ->
                withContext(Dispatchers.IO) { describe(recent()) }
            else -> null
        }
    }

    internal fun describe(row: JSONObject?): String {
        if (row == null || !row.has("ms")) return "مفيش قياس للرد السابق."
        val models = row.optJSONArray("models")
        val tools = row.optJSONArray("tools")
        val calls = (0 until (models?.length() ?: 0)).mapNotNull { models?.optJSONObject(it) }
        val toolMs = (0 until (tools?.length() ?: 0)).sumOf { tools?.optJSONObject(it)?.optLong("ms") ?: 0L }
        return buildString {
            append("الطلب السابق أخد ${row.optLong("ms")} ملّي ثانية.")
            if (calls.isNotEmpty()) {
                val longest = calls.maxBy { it.optLong("ms") }
                append(" أطول محاولة كانت مع ${longest.optString("provider")} وأخدت ${longest.optLong("ms")} ملّي ثانية.")
                if (calls.any { it.optString("failure") == "first_token_timeout" }) append(" بدّلت العقل بسبب تأخّر بداية الرد.")
                if (calls.any { it.optString("failure") == "HTTP 429" }) append(" فيه مزوّد وصل لحد الطلبات.")
            }
            if (toolMs > 0) append(" تنفيذ الأدوات أخد $toolMs ملّي ثانية.")
            if (calls.isEmpty() && toolMs == 0L) append(" مفيش وقت مسجّل لمزوّد أو أداة.")
        }
    }
}
