package com.myassistant.app.setup

import android.content.Context
import com.myassistant.app.AssistantApp

/**
 * First-run setup for a new phone (a friend's): name, a brain key, permissions, device owner + protection.
 * An install that already works (has a key or memories) counts as set up, so the owner never sees the wizard.
 */
object Setup {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("setup", Context.MODE_PRIVATE)

    /** The adb command that makes Nova device owner (needs no Google/Samsung accounts on the phone for that moment). */
    const val OWNER_CMD = "adb shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver"

    fun done(ctx: Context) = prefs(ctx).getBoolean("done", false)
    fun finish(ctx: Context) { prefs(ctx).edit().putBoolean("done", true).apply() }

    fun name(ctx: Context): String = prefs(ctx).getString("name", "") ?: ""

    fun setName(ctx: Context, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty() || n == name(ctx)) return
        prefs(ctx).edit().putString("name", n).apply()
        val g = (ctx.applicationContext as AssistantApp).graph
        runCatching { g.memory.add("اسم المستخدم: $n", "personal") }
    }

    /** Social media / short-video apps blocked from the start (the owner's defaults); the friend picks it in the wizard. */
    fun blockSocial(ctx: Context) = prefs(ctx).getBoolean("block_social", true)
    fun setBlockSocial(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("block_social", on).apply() }

    /** Called once at start: an install that is already in use is marked as set up. */
    fun migrate(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("done")) return
        val g = (ctx.applicationContext as AssistantApp).graph
        val inUse = runCatching { g.providers.configs.value.any { g.providers.hasKey(it.id) } }.getOrDefault(false) ||
            runCatching { g.memory.count() > 0 }.getOrDefault(false)
        p.edit().putBoolean("done", inUse).apply()
    }

    /**
     * Saves the key, tries it with one tiny question, and makes it the brain that answers. Returns null when it
     * works, or a short Arabic reason.
     */
    suspend fun saveKey(ctx: Context, optionId: String, key: String): String? {
        val k = key.trim()
        if (k.length < 10) return "المفتاح شكله ناقص"
        val g = (ctx.applicationContext as AssistantApp).graph
        val id = if (optionId == "deepseek") {
            val existing = g.providers.configs.value.firstOrNull { "api.deepseek.com" in it.baseUrl }
            existing?.id ?: "deepseek".also {
                g.providers.upsert(com.myassistant.app.ai.ProviderConfig(
                    it, com.myassistant.app.ai.ProviderType.OPENAI_COMPATIBLE, "DeepSeek",
                    "https://api.deepseek.com/v1", "deepseek-flash", keyUrl = "https://platform.deepseek.com/api_keys",
                ))
            }
        } else optionId
        val cfg = g.providers.configs.value.firstOrNull { it.id == id } ?: return "المزوّد ده مش موجود"
        val err = runCatching {
            kotlinx.coroutines.withTimeout(40_000) {
                com.myassistant.app.ai.ProviderFactory.create(cfg, k).complete(
                    "Reply with one word.",
                    listOf(com.myassistant.app.core.ChatMessage(role = com.myassistant.app.core.Role.USER, text = "hi")),
                    emptyList(),
                )
            }
        }.exceptionOrNull()
        if (err != null) {
            val m = err.message.orEmpty()
            return when {
                "401" in m || "403" in m || "invalid" in m.lowercase() -> "المفتاح مش شغال، اتأكد إنك نسخته كله"
                "402" in m || "balance" in m.lowercase() -> "المفتاح سليم بس الرصيد خلصان"
                else -> "مقدرتش أجرّبه: ${m.take(120)}"
            }
        }
        g.providers.setApiKey(id, k)
        if (!cfg.enabled) g.providers.upsert(cfg.copy(enabled = true))
        // The first working key answers chats; Groq (fast) takes phone actions when it's there.
        val chatHasKey = g.providers.hasKey(g.settings.chatBrain.value)
        if (!chatHasKey || id == "deepseek") g.settings.setChatBrain(id)
        if (!g.providers.hasKey(g.settings.actionBrain.value) || id == "groq") g.settings.setActionBrain(id)
        return null
    }

    fun keyedCount(ctx: Context): Int {
        val g = (ctx.applicationContext as AssistantApp).graph
        return g.providers.configs.value.count { g.providers.hasKey(it.id) }
    }

    /** Free brains first, each with the page where the key is made. */
    data class KeyOption(val id: String, val title: String, val note: String, val url: String)

    val KEY_OPTIONS = listOf(
        KeyOption("gemini", "Gemini (جوجل)", "مجاني. اعمله بحساب جوجل في دقيقة.", "https://aistudio.google.com/apikey"),
        KeyOption("groq", "Groq", "مجاني وسريع جدًا، كويس لأوامر الموبايل.", "https://console.groq.com/keys"),
        KeyOption("nvidia-kimi", "NVIDIA (Kimi و Nemotron)", "مجاني، أذكى حاجة ببلاش. نفس المفتاح بيشغّل الاتنين.", "https://build.nvidia.com/settings/api-keys"),
        KeyOption("deepseek", "DeepSeek", "مدفوع بس رخيص جدًا (شحن بسيط يكفي شهور)، وأحسنهم في الكلام.", "https://platform.deepseek.com/api_keys"),
    )
}
