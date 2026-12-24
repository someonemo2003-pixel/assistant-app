package com.myassistant.app.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import com.myassistant.app.ai.ToolSpec
import com.myassistant.app.data.AppSettings
import com.myassistant.app.fast.ExperienceStore
import com.myassistant.app.memory.MemoryStore
import com.myassistant.app.semantic.Recall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * One capability of the assistant. To add a new one:
 *  1. create a class implementing Tool (one file),
 *  2. add it to the list in AppGraph.
 * The model discovers it automatically from [name], [description] and [parameters].
 */
interface Tool {
    /** Machine name the model calls, e.g. "set_alarm". */
    val name: String
    /** Short Arabic label shown in the chat, e.g. "منبه". */
    val title: String
    /** Tells the model what the tool does and when to use it. */
    val description: String
    /** JSON-schema of the arguments (build it with [Schema]). */
    val parameters: JSONObject
    /** If true, the user must approve before it runs (sending, deleting, paying...). */
    val requiresConfirmation: Boolean get() = false
    /**
     * A message to someone (WhatsApp, email, a reply). For these alone the "ask before sending" switch decides:
     * off = send without asking, unless outside content was just read (OutsideContent). Every other tool that needs approval
     * is asked about whatever that switch says.
     */
    val isSend: Boolean get() = false
    /** If true, the fast brain may learn phrases that trigger this tool and replay them offline. */
    val learnable: Boolean get() = false
    /** Works quietly: no step shown in the chat and no status line naming it (the user only sees the answer). */
    val background: Boolean get() = false
    /** Only looks something up: several such calls in one step may run at the same time. Never for one that changes or opens anything. */
    val readOnly: Boolean get() = false
    /** Tools in the same group share one approval per request (e.g. "screen"). Empty = ask each time. */
    val group: String get() = ""

    /** Whether this particular call needs the user's OK (defaults to [requiresConfirmation]). */
    fun needsConfirmation(args: JSONObject, ctx: ToolContext): Boolean = requiresConfirmation

    companion object {
        /**
         * Whether to ask the user before running a call. [perCall] is [needsConfirmation] for these args. The "ask before
         * sending" switch ([confirmSends]) only skips the question for [isSend] tools, and not when words from outside were
         * just read ([afterOutside]: they may be what asked for the message); [groupApproved] = the user already said yes
         * to this tool's group in this request.
         */
        fun askFirst(
            perCall: Boolean, isSend: Boolean, confirmSends: Boolean, groupApproved: Boolean, afterOutside: Boolean = false,
        ): Boolean = perCall && !(isSend && !confirmSends && !afterOutside) && !groupApproved
    }

    /** Android permissions this tool needs (checked before running). */
    val permissions: List<String> get() = emptyList()

    /** Human sentence shown in the approval dialog. */
    fun describe(args: JSONObject): String = title

    /** Do the work and return a short result for the model. */
    suspend fun execute(args: JSONObject, ctx: ToolContext): String
}

class ToolContext(
    val app: Context,
    val memory: MemoryStore,
    val experience: ExperienceStore,
    val recall: Recall,
    val settings: AppSettings,
) {
    /** Nova has one chat: searching it skips messages from this time on (the part the model already sees). */
    @Volatile var recallBefore: Long? = null

    /** Screen steps done during the current request, by stable selector (saved as a replayable recipe). */
    @Volatile var recorder: MutableList<String>? = null
    @Volatile var recordFailed = false
    /** The Gmail hub (null until the user connects it). */
    @Volatile var mail: com.myassistant.app.mail.MailConfig? = null

    fun record(step: String?) {
        if (step == null) recordFailed = true else recorder?.add(step)
    }

    /** Starts an activity from anywhere; returns false if nothing on the phone can handle it. */
    suspend fun launch(intent: Intent): Boolean = withContext(Dispatchers.Main) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

/** True if all of [perms] are granted. */
fun ToolContext.has(perms: List<String>) = perms.all {
    androidx.core.content.ContextCompat.checkSelfPermission(app, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

/** Nova's tools: the core ones ([base]) plus tools added by modules ([setExtra]), which can change at run time. */
class ToolRegistry(val base: List<Tool>) {
    @Volatile private var extra: List<Tool> = emptyList()
    @Volatile private var byName: Map<String, Tool> = base.associateBy { it.name }
    /** Tools the user put away (never offered to the model; quick paths and ⚡ still work). */
    @Volatile var hidden: Set<String> = emptySet()
    val all: List<Tool> get() = (base + extra).filter { it.name !in hidden }
    val everything: List<Tool> get() = base + extra
    operator fun get(name: String): Tool? = byName[name]
    fun specs(): List<ToolSpec> = all.map { ToolSpec(it.name, it.description, it.parameters) }

    fun setExtra(tools: List<Tool>) {
        val core = base.map { it.name }.toSet()
        extra = tools.filter { it.name !in core }
        byName = (base + extra).associateBy { it.name }
    }
}

/** Tiny helper to write argument schemas that both Gemini and OpenAI-style APIs accept. */
object Schema {
    fun obj(vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()): JSONObject {
        val properties = JSONObject()
        props.forEach { (k, v) -> properties.put(k, v) }
        val o = JSONObject().put("type", "object").put("properties", properties)
        if (required.isNotEmpty()) o.put("required", JSONArray(required))
        return o
    }

    fun string(description: String): JSONObject =
        JSONObject().put("type", "string").put("description", description)

    fun integer(description: String): JSONObject =
        JSONObject().put("type", "integer").put("description", description)

    fun number(description: String): JSONObject =
        JSONObject().put("type", "number").put("description", description)
}

fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key).trim()
fun JSONObject.int(key: String): Int? = if (isNull(key)) null else when (val v = opt(key)) {
    is Number -> v.toInt()
    is String -> v.trim().toIntOrNull()
    else -> null
}
