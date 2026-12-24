package com.myassistant.app.bench

import com.myassistant.app.agent.*
import com.myassistant.app.ai.*
import com.myassistant.app.core.*
import com.myassistant.app.data.*
import com.myassistant.app.fast.*
import com.myassistant.app.memory.*
import com.myassistant.app.semantic.*
import com.myassistant.app.tools.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

typealias Step = suspend (system: String, history: List<ChatMessage>, tools: List<ToolSpec>) -> ChatMessage

fun say(t: String): Step = { _, _, _ -> ChatMessage(role = Role.ASSISTANT, text = t) }
fun call(name: String, args: String, text: String = ""): Step = { _, _, _ ->
    ChatMessage(role = Role.ASSISTANT, text = text, toolCalls = listOf(ToolCall(newId(), name, args)))
}

class Req(val system: String, val history: List<ChatMessage>, val tools: List<ToolSpec>) {
    val chars get() = system.length + history.sumOf { it.text.length } + tools.sumOf { it.name.length + it.description.length + it.parameters.toString().length }
}

class Llm(override val name: String, val steps: ArrayDeque<Step> = ArrayDeque(), var otherwise: Step = say("CLOUD")) : LlmProvider {
    val seen = mutableListOf<Req>()
    override suspend fun listModels() = emptyList<String>()
    override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
        seen += Req(system, history.toList(), tools)
        return (steps.removeFirstOrNull() ?: otherwise)(system, history, tools)
    }
}

class Ran(val tool: String, val args: JSONObject)
class Out(val calls: List<Ran>, val cloud: Int, val reply: String, val asked: List<String>, val messages: List<ChatMessage>) {
    fun ran(n: String) = calls.filter { it.tool == n }
    override fun toString() = "أدوات=${calls.map { it.tool + it.args }} موديل=$cloud سأل=${asked.size} رد=«${reply.replace('\n', ' ').take(90)}»"
}

/** Real Agent, FastBrain, Dispatcher, router, memory and settings. Only the model and the tools' effects are fake. */
class World(providers: List<Llm> = listOf(Llm("groq")), firstTokenMs: Long = 8000) {
    val ctx = FakeContext(Files.createTempDirectory("nova-bench").toFile())
    val settings = AppSettings(ctx)
    val memory = SqliteMemoryStore(ctx)
    val chats = ChatStore(ctx)
    val exp = ExperienceStore(ctx)
    val meaning = MeaningModel(ctx)
    val recall = Recall(meaning, memory, chats, exp)
    val tc = ToolContext(ctx, memory, exp, recall, settings)
    val llm = providers.first()
    val router = ProviderRouter(firstTokenMs) { providers.map { it.name to it } }
    val calls = mutableListOf<Ran>()
    val results = mutableMapOf<String, suspend (JSONObject) -> String>(
        "set_alarm" to { a -> "Alarm set for ${a.opt("hour")}:${a.opt("minute")}" },
        "set_timer" to { a -> "Timer started for ${a.opt("seconds")} seconds" },
        "send_whatsapp" to { a -> "Sent on WhatsApp to ${a.optString("to")}" },
        "open_app" to { a -> openApp(a.optString("app_name")) },
        "run_recipe" to { "Recipe done (2 steps)" },
    )
    /** Same matching rule as OpenAppTool.score (>= 50), on made-up installed apps. */
    private fun openApp(q: String): String {
        fun s(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
        val w = s(q)
        val hit = listOf("WhatsApp", "YouTube", "Camera", "Settings", "Bank").firstOrNull { l -> s(l).let { it == w || it.startsWith(w) || w.startsWith(it) || it.contains(w) } }
        return if (hit != null && w.isNotEmpty()) "Opened $hit" else "App not found. Closest: WhatsApp"
    }

    inner class Fake(val real: Tool) : Tool by real {
        override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
            calls += Ran(real.name, args)
            if (real.name in setOf("remember", "forget_memory", "search_memory", "search_chats")) return real.execute(args, ctx)
            return results[real.name]?.invoke(args) ?: "Done"
        }
    }
    val action = realActionTools()
    val registry = ToolRegistry((action + listOf(RememberTool(), ForgetMemoryTool(), SearchMemoryTool(), SearchChatsTool(),
        TeachShortcutTool(action.filter { it.learnable && it.name != "run_recipe" }.associate { it.name to it.description }))).map { Fake(it) })
    val agent = Agent(router, registry, memory, tc, { settings.learnFromAi.value }, null, Dispatcher(ctx, meaning))
    val history = mutableListOf<ChatMessage>()
    var approve = true

    suspend fun ask(text: String, mode: ChatMode = ChatMode.AUTO, raw: Map<String, String> = emptyMap(), forModel: String = text): Out {
        val from = history.size; val c0 = calls.size; val s0 = seen()
        history += ChatMessage(role = Role.USER, text = forModel, raw = raw)
        val asked = mutableListOf<String>()
        agent.run(history, {}, { asked += it; approve }, mode)
        val new = history.subList(from + 1, history.size).toList()
        return Out(calls.drop(c0), seen() - s0, new.lastOrNull { it.role == Role.ASSISTANT }?.text.orEmpty(), asked, new)
    }
    val all = providers
    fun seen() = all.sumOf { it.seen.size }
    fun script(vararg s: Step) { llm.steps.clear(); llm.steps.addAll(s) }
}

/** Numbers worth seeing in the test output, beside pass or fail. */
val metrics: MutableMap<String, Any> = java.util.Collections.synchronizedMap(java.util.TreeMap())

class Case(val id: String, val area: String, val sev: String, val text: String, val want: String, val run: suspend () -> Pair<Boolean, String>) {
    override fun toString() = "$id $text"
}
val cases = mutableListOf<Case>()
fun case(id: String, area: String, sev: String, text: String, want: String, run: suspend () -> Pair<Boolean, String>) { cases += Case(id, area, sev, text, want, run) }
