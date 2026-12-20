package com.myassistant.app.tools

import android.app.usage.UsageStatsManager
import android.content.Context
import androidx.core.content.edit
import com.myassistant.app.control.BrowserBridge
import com.myassistant.app.control.NovaFiles
import com.myassistant.app.control.Routines
import com.myassistant.app.control.TaskLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

// ---------------- routines ----------------

class RoutineSaveTool : Tool {
    override val name = "routine_save"
    override val title = "حفظ روتين"
    override val description =
        "Save a one-word routine: when the user says the phrase alone (e.g. «أنا نايم», «أنا خارج»), you do all the steps. " +
            "Steps in plain words, in order (e.g. 'silent mode; put Omar to sleep; alarm 7:00'). Use when the user says " +
            "'لما أقول X اعمل كذا وكذا' with more than one action (one single action → teach_shortcut)."
    override val parameters = Schema.obj(
        "name" to Schema.string("Short name, e.g. نوم"),
        "phrases" to Schema.string("What the user will say, comma-separated, e.g. أنا نايم, هنام"),
        "steps" to Schema.string("What to do, in order, in plain words"),
        required = listOf("phrases", "steps"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) {
        Routines.put(ctx.app, args.str("name"), args.str("phrases").split(',', '،', '\n').map { it.trim() }, args.str("steps"))
    }
}

class RoutineListTool : Tool {
    override val name = "routine_list"
    override val title = "الروتينات"
    override val description = "List the user's one-word routines (phrase → steps)."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) {
        Routines.all(ctx.app).ifEmpty { return@withContext "No routines yet." }
            .joinToString("\n") { "- ${it.name} (${it.phrases.joinToString(" / ")}): ${it.steps}" }
    }
}

class RoutineDeleteTool : Tool {
    override val name = "routine_delete"
    override val title = "مسح روتين"
    override val description = "Delete a routine by its name or phrase."
    override val parameters = Schema.obj("name" to Schema.string("Routine name or phrase"), required = listOf("name"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) { Routines.remove(ctx.app, args.str("name")) }
}

// ---------------- diagnosis ----------------

class NovaDiagnosisTool : Tool {
    override val name = "nova_diagnosis"
    override val title = "تشخيص نوفا"
    override val description =
        "Make a diagnosis file of the whole of Nova (recent tasks with brains, tools, failures and times; auto-reply log; " +
            "modules and their errors; providers without keys; permissions; Termux; Edge link; protection), kept inside Nova and " +
            "shown in the chat, for the user to share with the developer (Claude) to analyse."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val app = ctx.app
        val graph = runCatching { (app.applicationContext as com.myassistant.app.AssistantApp).graph }.getOrNull()
        val r = JSONObject()
            .put("made", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
            .put("nova", runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "")
            .put("phone", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE)
            .put("phoneNow", runCatching { com.myassistant.app.control.PhoneState.contextLine(app) }.getOrDefault(""))
            .put("switchedOff", JSONArray(runCatching { com.myassistant.app.control.PhoneState.missing(app) }.getOrDefault(emptyList())))
            .put("settings", JSONObject().put("chatBrain", ctx.settings.effectiveChat()).put("actionBrain", ctx.settings.effectiveAction()))
            .put("providers", JSONArray(graph?.providers?.configs?.value.orEmpty().map { c ->
                JSONObject().put("id", c.id).put("name", c.name).put("model", c.model).put("enabled", c.enabled)
                    .put("hasKey", graph?.providers?.hasKey(c.id) == true)
            }))
            .put("modules", JSONArray(graph?.modules?.list?.value.orEmpty().map { m ->
                JSONObject().put("id", m.manifest.id).put("version", m.manifest.version).put("enabled", m.enabled).put("error", m.error ?: "")
            }))
            .put("termux", com.myassistant.app.terminal.Termux.problem(app) ?: "ok")
            .put("deviceOwner", com.myassistant.app.admin.DeviceOwner.isOwner(app))
            .put("protection", com.myassistant.app.admin.ProtectionLock.status(app))
            .put("weekly", runCatching { com.myassistant.app.focus.WeeklyReport.json(app) }.getOrDefault(org.json.JSONObject()))
            .put("telegramShield", runCatching { com.myassistant.app.telegram.TgShield.statusJson(app) }.getOrDefault(org.json.JSONObject()))
            .put("blockedApps", org.json.JSONArray().also { a ->
                runCatching { com.myassistant.app.admin.DeviceOwner.blocked(app) }.getOrDefault(emptyList())
                    .forEach { b -> a.put(b.name + (b.pkg?.let { " | $it" } ?: "")) }
            })
            .put("edgeProfiles", BrowserBridge.profilesJson())
            .put("autoReplyLog", JSONArray(runCatching { com.myassistant.app.control.AutoReply.log(app).takeLast(60) }.getOrDefault(emptyList())))
            .put("tasks", TaskLog.recent(app, 150))
        val fileName = "nova-diagnosis-${NovaFiles.stamp()}.json"
        // Inside the app only: other apps can't read it; the user shares it from the file card in the chat.
        val local = java.io.File(com.myassistant.app.core.Attachments.privateDir(app), fileName).apply { writeText(r.toString(2)) }
        "Saved.\n${com.myassistant.app.core.FILE_MARK}${local.absolutePath}\nTell the user (Arabic): ملف التشخيص جاهز تحت، متحفظ جوه نوفا بس. دوس «شارك» وابعته لـ Claude يحلله."
    }
}

// ---------------- where the time went ----------------

object TimeReport {
    private fun label(ctx: Context, pkg: String) = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun usage(ctx: Context, start: Long, end: Long): Map<String, Long> {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val home = ctx.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        return usm.queryAndAggregateUsageStats(start, end)
            .filterKeys { it != home && it != "com.android.systemui" && it != ctx.packageName }
            .mapValues { it.value.totalTimeInForeground }.filterValues { it > 60_000 }
    }

    private fun hm(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60} س ${m % 60} د" else "$m د"
    }

    /** The week (last [days] days) vs the [days] before: apps, top Edge sites, blocks. Plain Arabic lines. */
    fun build(ctx: Context, days: Int = 7): String {
        if (!hasUsageAccess(ctx)) return "Usage access is OFF. Tell the user: → الصلاحيات → بيانات الاستخدام."
        val day = 86_400_000L
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()
        val thisStart = midnight - (days - 1) * day
        val cur = usage(ctx, thisStart, now)
        val prev = usage(ctx, thisStart - days * day, thisStart)
        val total = cur.values.sum()
        val prevTotal = prev.values.sum()
        val lines = mutableListOf<String>()
        lines += "وقت الشاشة آخر $days أيام: ${hm(total)} (في اليوم ${hm(total / days)})" +
            if (prevTotal > 0) {
                val diff = (total - prevTotal) * 100 / prevTotal
                if (diff <= 0) " — أقل من اللي قبلها بـ ${-diff}% 👏" else " — أكتر من اللي قبلها بـ $diff%"
            } else ""
        cur.entries.sortedByDescending { it.value }.take(8).forEach { (pkg, ms) ->
            val before = prev[pkg] ?: 0
            val arrow = when { before == 0L -> ""; ms < before -> " ↓"; ms > before -> " ↑"; else -> "" }
            lines += "• ${label(ctx, pkg)}: ${hm(ms)}$arrow"
        }
        // Edge: top sites by visits.
        val visits = BrowserBridge.visitsJson(null, days * 24, 2000)
        if (visits.length() > 0) {
            val hosts = HashMap<String, Int>()
            for (i in 0 until visits.length()) {
                val h = runCatching { java.net.URI(visits.getJSONObject(i).optString("url")).host?.removePrefix("www.")?.removePrefix("m.") }.getOrNull() ?: continue
                hosts[h] = (hosts[h] ?: 0) + 1
            }
            lines += "أكتر المواقع في Edge: " + hosts.entries.sortedByDescending { it.value }.take(5).joinToString("، ") { "${it.key} (${it.value})" }
        }
        BrowserBridge.blockStats().takeIf { it.isNotEmpty() }?.let { s ->
            val parts = listOfNotNull(
                s["adult"]?.let { "محتوى مش مناسب $it" }, s["social"]?.let { "سوشيال $it" },
                s["shorts"]?.let { "شورتس $it" }, s["channel"]?.let { "قنوات $it" },
            )
            if (parts.isNotEmpty()) lines += "الحماية وقّفت (من أول ما اتسطبت): " + parts.joinToString("، ")
        }
        return lines.joinToString("\n")
    }

    /** Fridays after 8 PM, once a week: the report as a notification. */
    fun weeklyIfDue(ctx: Context) {
        val c = Calendar.getInstance()
        if (c.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY || c.get(Calendar.HOUR_OF_DAY) < 20) return
        val week = c.get(Calendar.YEAR) * 100 + c.get(Calendar.WEEK_OF_YEAR)
        val p = ctx.getSharedPreferences("report", Context.MODE_PRIVATE)
        if (p.getInt("weekly_sent", 0) == week || !hasUsageAccess(ctx)) return
        p.edit { putInt("weekly_sent", week) }
        com.myassistant.app.terminal.Termux.notifyDone(ctx, "وقتك راح فين الأسبوع ده", build(ctx, 7))
    }
}

class TimeReportTool : Tool {
    override val name = "time_report"
    override val title = "وقتك راح فين"
    override val description =
        "Where the user's time went: screen time per app this period vs the one before (↑/↓), top sites opened in Edge, and " +
            "what the protection blocked. Default the last 7 days. Present it kindly; praise progress, never shame."
    override val parameters = Schema.obj("days" to Schema.string("How many days, default 7"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) {
        TimeReport.build(ctx.app, args.str("days").toIntOrNull()?.coerceIn(1, 14) ?: 7)
    }
}
