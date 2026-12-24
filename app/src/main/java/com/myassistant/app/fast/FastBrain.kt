package com.myassistant.app.fast

import android.os.SystemClock
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.ToolCall
import com.myassistant.app.core.newId
import com.myassistant.app.prayer.Prayer
import com.myassistant.app.tools.RememberTool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.ToolRegistry
import com.myassistant.app.tools.has
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The instant, offline brain. Handles simple requests in milliseconds using the same tools
 * as the AI, and returns null for anything it doesn't fully understand (→ cloud AI).
 */
class FastBrain(private val tools: ToolRegistry, private val ctx: ToolContext) {

    /** What the fast brain did last (so "لا مش ده" can undo the link). */
    private data class LastAction(val text: String, val experienceId: Long?, val how: String, val at: Long)
    @Volatile private var last: LastAction? = null

    private data class Action(val tool: String, val args: JSONObject, val reply: String)
    private data class Recent(val phrase: String, val action: Action, val at: Long)
    internal data class Correction(val phrase: String, val at: Long)

    @Volatile private var recent: Recent? = null
    @Volatile private var waiting: Correction? = null

    // Consume the correction on the next run, even if it fails or is cancelled.
    internal fun beginAi(): Correction? {
        last = null
        recent = null
        return waiting.also { waiting = null }
    }

    /** Called only for a successful single action with no attachments or screen control. */
    internal suspend fun rememberAction(
        request: String, name: String, args: String, reply: String, correction: Correction?, automatic: Boolean,
    ) = withContext(Dispatchers.IO) {
        if (tools[name]?.learnable != true || name == "run_recipe") return@withContext
        val now = SystemClock.elapsedRealtime()
        if (correction != null && now - correction.at > FIVE_MINUTES) return@withContext
        val phrase = correction?.phrase ?: request
        if (phrase.isBlank() || InContext.only(phrase) || TeachPhrase.saveLast(phrase) || TeachPhrase.looksLikeLesson(phrase)) return@withContext
        val json = runCatching { JSONObject(args.ifBlank { "{}" }) }.getOrNull() ?: return@withContext
        val action = Action(name, json, reply.take(200).ifBlank { "تمام ✓" })
        recent = Recent(phrase, action, now)
        if (!automatic || !ctx.settings.learnFromAi.value || reply.isBlank() || (correction == null && phrase.length > 60)) return@withContext
        if (ctx.experience.learn(phrase, name, json.toString(), action.reply, "ai") && correction != null) {
            BrainLog.unblock(ctx.app, phrase)
            BrainLog.add(ctx.app, "corrected_relearned", phrase, name)
        }
    }

    private suspend fun execute(tool: com.myassistant.app.tools.Tool, args: JSONObject): String {
        val trace = kotlin.coroutines.coroutineContext[com.myassistant.app.agent.TaskTrace]
        return trace?.tool(tool.name) { tool.execute(args, ctx) } ?: tool.execute(args, ctx)
    }

    /** The messages of a quick answer, or null when the cloud AI should take it. When the last one is a tool result, the steps
     *  are done but the answer is still to be written from what they show. */
    suspend fun tryHandle(text: String, allowSemantic: Boolean = true): List<ChatMessage>? {
        if (withContext(Dispatchers.IO) { BrainLog.isBlocked(ctx.app, text) }) return null // the user said a fast answer to this was wrong
        val out = handle(text, allowSemantic)
        if (out != null) {
            val how = lastHow
            last = if (how == "taught") null else LastAction(text, lastExperienceId, how, SystemClock.elapsedRealtime())
            withContext(Dispatchers.IO) { BrainLog.add(ctx.app, "fast", text, how) }
        }
        lastExperienceId = null; lastHow = "rule"
        return out
    }

    /**
     * "لا مش ده" right after a fast answer: forget that link and let the big brain handle it.
     * Returns true if a recent fast action was undone.
     */
    suspend fun onCorrection(userText: String): Boolean {
        val l = last ?: return false
        if (SystemClock.elapsedRealtime() - l.at > 3 * 60_000L || !isCorrection(userText)) return false
        last = null
        waiting = Correction(l.text, SystemClock.elapsedRealtime())
        withContext(Dispatchers.IO) {
            // exact phrase learned wrongly → delete it; matched by meaning/template → just block this phrase
            if (l.how == "exact" && l.experienceId != null) ctx.experience.delete(l.experienceId)
            BrainLog.block(ctx.app, l.text)
            BrainLog.add(ctx.app, "corrected", l.text, l.how)
        }
        return true
    }

    private fun isCorrection(t: String): Boolean {
        val n = FastParser.normalize(t).split(Regex("""\s+(?:قصدي|اقصد|كنت عايز)\b"""), limit = 2).first()
        if (n.length > 30) return false
        return listOf("لا مش ده", "مش ده", "لا مش كده", "مش كده", "غلط", "لا غلط", "مش ده اللي", "انا مقولتش", "لا لا").any { n.startsWith(it) } || n == "لا"
    }

    @Volatile private var lastExperienceId: Long? = null
    @Volatile private var lastHow = "rule"

    private suspend fun handle(text: String, allowSemantic: Boolean): List<ChatMessage>? {
        // Shortcuts the user taught come first, then built-in rules, then things learned from the AI.
        fromExperience(text, userOnly = true)?.let { return it }
        if (text.trim().trimEnd('؟', '?') in setOf("التقرير", "تقرير الأدوات")) {
            val tool = tools["tools_report"] ?: return null
            val args = JSONObject()
            val report = execute(tool, args)
            return actionMessages(tool.name, args, report, "ده تقرير الأدوات وتوقيت آخر الطلبات.")
        }
        if (TeachPhrase.saveLast(text)) {
            val saved = recent?.takeIf { SystemClock.elapsedRealtime() - it.at <= FIVE_MINUTES } ?: return null
            if (!teach(saved.phrase, saved.action)) return null
            recent = null
            return listOf(reply("حفظتها ✓ المرة الجاية هتبقى على طول"))
        }
        if (TeachPhrase.looksLikeLesson(text)) teachInChat(text)?.let { return it }
        val intent = FastParser.parse(text)
            ?: return fromExperience(text, userOnly = false) ?: fromTemplate(text) ?: if (allowSemantic) fromMeaning(text) else null
        return when (intent) {
            is LocalIntent.OpenCodeTask -> openCodePlan(intent.task)
            is LocalIntent.OpenCodeGo -> openCodeGo()
            is LocalIntent.AboutMe -> {
                val items = withContext(Dispatchers.IO) { ctx.memory.recent(2000) }
                listOf(reply(if (items.isEmpty()) "لسه معرفش عنك حاجة. احكيلي عن نفسك وأنا هفتكر." else aboutMe(items)))
            }
            is LocalIntent.AskTime -> listOf(reply("الساعة دلوقتي ${clock(nowHour(), nowMinute())}"))
            is LocalIntent.AskDate -> listOf(reply("النهارده ${SimpleDateFormat("EEEE d MMMM yyyy", Locale.forLanguageTag("ar-EG")).format(Date())}"))
            is LocalIntent.Alarm, is LocalIntent.Timer, is LocalIntent.OpenApp,
            is LocalIntent.Prayed -> perform(intent)
            // "مشيت ساعة" with a streak called "المشي": the big brain records it where it belongs.
            is LocalIntent.Habit -> if (aboutStreak(text, intent.habit)) null else perform(intent)
            is LocalIntent.Remember -> run(
                "remember", JSONObject().put("fact", intent.fact),
                ok = { RememberTool.isSaved(it) },
                success = "حفظتها ✓",
                failure = "معرفتش أحفظها.",
            )
            is LocalIntent.Places -> {
                val tool = tools["places_visited"] ?: return null
                val args = JSONObject().put("day", intent.day)
                val r = execute(tool, args)
                actionMessages("places_visited", args, r, if (r.startsWith("No places")) "مفيش أماكن متسجّلة لليوم ده." else r)
            }
            is LocalIntent.PrayerTime -> listOf(reply(prayerTimeText(intent)))
            is LocalIntent.SavePlace -> {
                val tool = tools["save_place"] ?: return null
                if (!ctx.has(tool.permissions)) return null
                val args = JSONObject().put("name", intent.name)
                val r = execute(tool, args)
                actionMessages(
                    "save_place", args, r,
                    when {
                        r.startsWith("Saved") -> "سجلت المكان ده باسم \"${intent.name}\" ✓"
                        r.startsWith("Location is too vague") -> "الموقع مش دقيق دلوقتي — افتح الواي فاي أو الـ GPS وقولّي تاني."
                        else -> "معرفتش أجيب مكانك دلوقتي، اتأكد إن الموقع شغال."
                    },
                )
            }
            is LocalIntent.Battery -> {
                val bm = ctx.app.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
                val level = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                listOf(reply("البطارية $level%" + if (bm.isCharging) " وبتشحن " else ""))
            }
            is LocalIntent.Streaks -> {
                val tool = tools["streak_list"] ?: return null
                val r = execute(tool, JSONObject())
                actionMessages("streak_list", JSONObject(), r, r)
            }
            is LocalIntent.CheckUpdate -> {
                val tool = tools["check_update"] ?: return null
                val r = execute(tool, JSONObject())
                actionMessages("check_update", JSONObject(), r, r)
            }
        }
    }

    /** Replays something learned from the big brain or taught by the user. */
    private suspend fun fromExperience(text: String, userOnly: Boolean): List<ChatMessage>? {
        val exp = withContext(Dispatchers.IO) { ctx.experience.find(text) } ?: return null
        if (userOnly && exp.source != "user") return null
        if (!usable(exp, text)) return null
        val tool = tools[exp.tool]?.takeIf { it.learnable } ?: return null
        val args = runCatching { JSONObject(exp.args) }.getOrNull() ?: return null
        val result = execute(tool, args)
        if (com.myassistant.app.tools.Outcome.of(result) != com.myassistant.app.tools.Outcome.DONE) return null // let the big brain try instead
        withContext(Dispatchers.IO) { ctx.experience.markUsed(exp.id) }
        lastExperienceId = exp.id; lastHow = "exact"
        if (needsFreshAnswer(exp)) return stepsOnly(exp.tool, args, result)
        return actionMessages(exp.tool, args, result, withStreak(result, exp.reply))
    }

    /**
     * Same request with one word swapped, where that word is what the action used:
     * learned "كلم أحمد" (contact=أحمد) + "كلم محمد" → call محمد. No AI, no meaning model needed.
     */
    private suspend fun fromTemplate(text: String): List<ChatMessage>? {
        val all = withContext(Dispatchers.IO) { ctx.experience.all() }
        val candidates = all.filter { usable(it, text) }.mapNotNull { e -> Templates.adapt(e.phrase, e.args, text, requireChange = true)?.let { e to it } }
            .sortedByDescending { it.first.uses }
        val (exp, argsJson) = candidates.firstOrNull() ?: return null
        // two different learned actions fit → not sure, let the big brain decide
        if (candidates.drop(1).any { it.first.tool != exp.tool }) return null
        return replay(exp, argsJson, "template", text)
    }

    /** Same request said differently: matched by the on-device meaning model. Never replays with a different name/number. */
    private suspend fun fromMeaning(text: String): List<ChatMessage>? {
        val exp = ctx.recall.similarExperience(text)?.takeIf { usable(it, text) } ?: return null
        val argsJson = Templates.adapt(exp.phrase, exp.args, text, requireChange = false) ?: return null
        return replay(exp, argsJson, "meaning", text)
    }

    private suspend fun replay(exp: Experience, argsJson: String, how: String, text: String): List<ChatMessage>? {
        val tool = tools[exp.tool]?.takeIf { it.learnable } ?: return null
        val args = runCatching { JSONObject(argsJson) }.getOrNull() ?: return null
        val result = execute(tool, args)
        if (com.myassistant.app.tools.Outcome.of(result) != com.myassistant.app.tools.Outcome.DONE) return null
        withContext(Dispatchers.IO) { ctx.experience.markUsed(exp.id) }
        lastExperienceId = exp.id; lastHow = how
        if (needsFreshAnswer(exp)) return stepsOnly(exp.tool, args, result)
        val reply = if (argsJson == exp.args) exp.reply else Templates.adaptReply(exp.reply, exp.phrase, text)
        return actionMessages(exp.tool, args, result, withStreak(result, reply))
    }

    /** "اه" learned by an older version stays in the notebook but no longer runs anything. A habit learned before its streak was made isn't replayed either. */
    private suspend fun usable(exp: Experience, text: String) = exp.source == "user" ||
        !(InContext.only(text) || InContext.only(exp.phrase) || (exp.tool == "log_habit" && aboutStreak(text, null)))

    private suspend fun aboutStreak(text: String, habit: String?): Boolean = withContext(Dispatchers.IO) {
        val titles = runCatching { com.myassistant.app.cycles.CycleStore.get(ctx.app).titles() }.getOrDefault(emptyList())
        com.myassistant.app.cycles.CycleTalk.named(text, titles) || (habit != null && com.myassistant.app.cycles.CycleTalk.sameHabit(habit, titles))
    }

    /** Screen steps learned from the big brain: their saved answer may hold what the screen said that day (a balance). */
    private fun needsFreshAnswer(exp: Experience) = exp.tool == "run_recipe" && exp.source != "user"

    /** The steps without an answer: ends with the tool's result, so the agent goes on to read the screen and answer. */
    private fun stepsOnly(toolName: String, args: JSONObject, result: String): List<ChatMessage> {
        recent = null
        return actionMessages(toolName, args, result, "").dropLast(1)
    }

    private fun prayerTimeText(i: LocalIntent.PrayerTime): String {
        val times = com.myassistant.app.prayer.Prayers.times(ctx.app, 0)
        val tf = SimpleDateFormat("h:mm", Locale.forLanguageTag("ar-EG"))
        val now = System.currentTimeMillis()
        if (i.prayer == null) {
            if (i.remaining) {
                val next = Prayer.entries.firstOrNull { times.at(it) > now }
                val at = next?.let { times.at(it) } ?: com.myassistant.app.prayer.Prayers.times(ctx.app, 1).fajr
                return "فاضل ${minutesText(at - now)} على ${(next ?: Prayer.FAJR).ar}"
            }
            return Prayer.entries.joinToString("\n") { "${it.ar}: ${tf.format(Date(times.at(it)))}" }
        }
        val p = Prayer.of(i.prayer) ?: return "مش فاهم أنهي صلاة"
        var at = times.at(p)
        if (at < now) at = com.myassistant.app.prayer.Prayers.times(ctx.app, 1).at(p)
        return if (i.remaining) "فاضل ${minutesText(at - now)} على ${p.ar}" else "${p.ar} الساعة ${tf.format(Date(at))}"
    }

    private fun minutesText(ms: Long): String {
        val m = (ms / 60_000L).toInt()
        val h = m / 60
        return when {
            h == 0 -> "$m دقيقة"
            m % 60 == 0 -> if (h == 1) "ساعة" else "$h ساعات"
            else -> (if (h == 1) "ساعة" else "$h ساعات") + " و${m % 60} دقيقة"
        }
    }

    /** Pure planning. Teaching uses the very same arguments without running the tool. */
    private fun actionFor(intent: LocalIntent): Action? = when (intent) {
        is LocalIntent.Alarm -> Action(
            "set_alarm", JSONObject().put("hour", intent.hour).put("minute", intent.minute),
            "تمام، ضبطتلك منبه ${clock(intent.hour, intent.minute)} ",
        )
        is LocalIntent.Timer -> Action(
            "set_timer", JSONObject().put("seconds", intent.seconds), "اشتغل مؤقت ${duration(intent.seconds)} ",
        )
        is LocalIntent.OpenApp -> Action(
            "open_app", JSONObject().put("app_name", intent.names.first()), "فتحتلك ${intent.names.first()} ✓",
        )
        is LocalIntent.Habit -> Action(
            "log_habit", JSONObject().put("habit", intent.habit).put("amount", intent.amount).put("unit", intent.unit),
            "سجلتها ✓",
        )
        is LocalIntent.Prayed -> Action(
            "prayed", JSONObject().apply { intent.prayer?.let { put("prayer", it) } }, "تقبل الله ✓",
        )
        else -> null
    }

    private suspend fun perform(intent: LocalIntent): List<ChatMessage>? {
        val action = actionFor(intent) ?: return null
        val tool = tools[action.tool] ?: return null
        val args = action.args
        var result = execute(tool, args)
        val answer = when (intent) {
            is LocalIntent.OpenApp -> {
                for (name in intent.names.drop(1)) {
                    if (result.startsWith("Opened")) break
                    args.put("app_name", name)
                    result = execute(tool, args)
                }
                if (!result.startsWith("Opened")) return null
                "فتحتلك ${result.removePrefix("Opened ").trim()} ✓"
            }
            is LocalIntent.Alarm -> if (result.startsWith("Alarm set")) action.reply else "معرفتش أضبط المنبه، تطبيق الساعة مستجابش."
            is LocalIntent.Timer -> if (result.startsWith("Timer started")) action.reply else "معرفتش أشغّل المؤقت."
            is LocalIntent.Prayed -> if (result == "Which prayer?") return null else "${action.reply} ($result)"
            else -> withStreak(result, action.reply)
        }
        return actionMessages(action.tool, args, result, answer)
    }

    private suspend fun teachInChat(text: String): List<ChatMessage>? = withContext(Dispatchers.IO) {
        val lesson = TeachPhrase.parse(text) { ctx.experience.find(it) != null } ?: return@withContext null
        val phrase = lesson.phrase
        if (FastParser.parse(phrase) != null) {
            return@withContext listOf(reply("«$phrase» شغّالة عندي أصلًا ✓"))
        }
        if (TeachPhrase.multipleActions(lesson.action)) return@withContext null
        val intent = FastParser.parse(lesson.action)
        val action = if (intent != null) {
            actionFor(intent) ?: return@withContext null
        } else {
            val known = ctx.experience.find(lesson.action) ?: return@withContext null
            val args = runCatching { JSONObject(known.args) }.getOrNull() ?: return@withContext null
            Action(known.tool, args, known.reply)
        }
        if (!teach(phrase, action)) return@withContext null
        listOf(reply("تمام، لما تقول \"$phrase\" هعمل كده على طول ✓"))
    }

    private suspend fun teach(phrase: String, action: Action): Boolean = withContext(Dispatchers.IO) {
        if (tools[action.tool]?.learnable != true || action.tool == "run_recipe") return@withContext false
        if (!ctx.experience.learn(phrase, action.tool, action.args.toString(), action.reply, "user")) return@withContext false
        BrainLog.unblock(ctx.app, phrase)
        BrainLog.add(ctx.app, "taught", phrase, action.tool)
        lastHow = "taught"
        true
    }

    private suspend fun run(
        toolName: String,
        args: JSONObject,
        ok: (String) -> Boolean,
        success: String,
        failure: String,
    ): List<ChatMessage>? {
        val tool = tools[toolName] ?: return null
        val result = execute(tool, args)
        return actionMessages(toolName, args, result, if (ok(result)) success else failure)
    }

    /** OpenCode mode / "خلّي OpenCode …": straight to OpenCode, no AI model in between. */
    suspend fun openCode(text: String): List<ChatMessage>? =
        if (FastParser.parse(text) == LocalIntent.OpenCodeGo && com.myassistant.app.terminal.OpenCode.hasFreshPlan()) openCodeGo()
        else openCodePlan(text)

    private suspend fun openCodePlan(task: String): List<ChatMessage>? {
        val tool = tools["opencode_plan"] ?: return null
        val args = JSONObject().put("task", task)
        val r = execute(tool, args)
        val oc = com.myassistant.app.terminal.OpenCode
        val text = oc.clean(r)
        val failed = oc.lastPlanAt == 0L
        val isPlan = !failed && oc.proposesChanges(text)
        if (!isPlan) oc.lastPlanAt = 0L // just an answer: nothing to carry out
        return actionMessages(
            "opencode_plan", args, r,
            when {
                failed -> "OpenCode مقدرش يكمّل:\n${text.ifBlank { r.take(800) }}"
                isPlan -> "$text\n\nقول «نفّذ» علشان يبدأ، أو اكتبله تعديلك."
                else -> text.ifBlank { "OpenCode مارجّعش رد." }
            },
        )
    }

    private suspend fun openCodeGo(): List<ChatMessage>? {
        val oc = com.myassistant.app.terminal.OpenCode
        if (!oc.hasFreshPlan()) return null
        val tool = tools["opencode_do"] ?: return null
        val args = JSONObject().put("summary", "الخطة اللي OpenCode عملها")
        val r = execute(tool, args)
        oc.lastPlanAt = 0L
        return actionMessages("opencode_do", args, r, oc.clean(r).takeLast(3000).ifBlank { "OpenCode خلّص." })
    }

    /** A logged habit with a streak answers with where the streak is now, never with the count in an old saved reply. */
    private fun withStreak(result: String, reply: String): String =
        result.lineSequence().firstOrNull { it.startsWith(com.myassistant.app.prayer.STREAK_MARK) }
            ?.let { "سجلتها ✓\n" + it.removePrefix(com.myassistant.app.prayer.STREAK_MARK) } ?: reply

    /** Same shape the AI produces (call → result → reply), so the conversation stays consistent. */
    private fun actionMessages(toolName: String, args: JSONObject, result: String, text: String): List<ChatMessage> {
        val call = ToolCall("local-" + newId(), toolName, args.toString())
        return listOf(
            ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(call), providerName = NAME),
            ChatMessage(role = Role.TOOL, text = result, toolCallId = call.id, toolName = toolName),
            reply(text),
        )
    }

    /** What Nova remembers, grouped by folder (newest first, a few per folder). */
    private fun aboutMe(items: List<com.myassistant.app.memory.MemoryItem>): String {
        val cats = com.myassistant.app.memory.MemoryCategories
        val byCat = items.groupBy { cats.normalize(it.category) }
        return buildString {
            append("ده اللي أعرفه عنك (").append(items.size).append(" حاجة):")
            for (key in cats.all.keys) {
                val list = byCat[key] ?: continue
                val label = cats.label(key)
                append("\n\n").append(label).append(":")
                list.take(8).forEach { append("\n• ").append(it.text) }
                if (list.size > 8) append("\n… و").append(list.size - 8).append(" كمان")
            }
            append("\n\nعايز تعدّل أو تمسح حاجة؟ قولّي.")
        }
    }

    private fun reply(text: String) = ChatMessage(role = Role.ASSISTANT, text = text, providerName = NAME)

    private fun nowHour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    private fun nowMinute() = Calendar.getInstance().get(Calendar.MINUTE)

    companion object {
        private const val FIVE_MINUTES = 5 * 60_000L
        const val NAME = "سريع"

        fun clock(hour: Int, minute: Int): String {
            val h12 = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val period = when (hour) {
                in 0..3 -> "بالليل"
                in 4..11 -> "الصبح"
                in 12..14 -> "الضهر"
                in 15..17 -> "العصر"
                else -> "بالليل"
            }
            return String.format(Locale.US, "%d:%02d %s", h12, minute, period)
        }

        fun duration(seconds: Int): String {
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            return buildList {
                if (h > 0) add(if (h == 1) "ساعة" else "$h ساعات")
                if (m > 0) add(if (m == 1) "دقيقة" else "$m دقايق")
                if (s > 0) add("$s ثانية")
            }.joinToString(" و ")
        }
    }
}
