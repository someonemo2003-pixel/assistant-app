package com.myassistant.app.modules

import org.json.JSONArray
import org.json.JSONObject

/**
 * manifest.json of a module (API version 1):
 * {
 *   "id": "rates", "name": "أسعار العملات", "version": "1.0.0", "api": 1,
 *   "description": "…",
 *   "permissions": ["net", "notify", "ai", "storage", "memory", "tools:get_location"],
 *   "tools": [{ "name": "exchange_rate", "title": "سعر العملة", "description": "…",
 *               "params": {"from": "…"}, "required": ["from"], "function": "exchangeRate", "confirm": false }],
 *   "commands": [{ "phrases": ["سعر الدولار"], "tool": "exchange_rate", "args": {"from": "USD"} }],
 *   "schedules": [{ "function": "check", "every_minutes": 180 }],
 *   "prompt": "extra line for Nova's instructions"
 * }
 */
data class ModuleManifest(
    val id: String,
    val name: String,
    val version: String,
    val api: Int,
    val description: String,
    val permissions: Set<String>,
    val tools: List<ToolDef>,
    val commands: List<CommandDef>,
    val schedules: List<ScheduleDef>,
    val prompt: String,
    val events: List<EventDef> = emptyList(),
    val settings: List<SettingDef> = emptyList(),
    /** Groups on the settings page (in order); settings name theirs with "section". */
    val sections: List<SectionDef> = emptyList(),
    /** A module function returning a few plain lines shown at the top of its settings page. */
    val statusFunction: String? = null,
    /** A page of its own (an HTML file in the module, shown full screen; it calls the module's page_* functions). */
    val page: String? = null,
    val pageTitle: String? = null,
    val refresh: String? = null,
) {
    data class SectionDef(val id: String, val title: String, val help: String)

    /**
     * One field on the module's settings page. type: toggle | text | textarea | choice | list | time | days | items.
     * options (choice): "value:label". fields (items): the sub-fields of each row. bind: a core setting the field
     * edits directly (see ModuleHost.BINDINGS) instead of the module's own storage.
     */
    data class SettingDef(
        val key: String, val type: String, val label: String, val help: String,
        val options: List<Pair<String, String>>, val fields: List<SettingDef>, val bind: String?, val default: Any?,
        val section: String = "", val advanced: Boolean = false,
        /** items: which field names each row on the page. */
        val itemTitle: String? = null,
    )

    data class ToolDef(
        val name: String, val title: String, val description: String,
        val params: Map<String, String>, val required: List<String>, val function: String,
        val confirm: Boolean, val background: Boolean,
    )
    data class CommandDef(val phrases: List<String>, val tool: String, val args: JSONObject)
    data class ScheduleDef(val function: String, val everyMinutes: Int, val at: String?)
    /** Something that happens on the phone, e.g. "message" (a new chat message). */
    data class EventDef(val on: String, val function: String, val settleSeconds: Double = 3.0)

    fun may(permission: String) = permission in permissions
    fun mayUseTool(name: String) = "tools:*" in permissions || "tools:$name" in permissions

    companion object {
        const val API = 1
        private val ID = Regex("^[a-z][a-z0-9_-]{1,40}$")
        private val TOOL_NAME = Regex("^[a-z][a-z0-9_]{1,50}$")
        val KNOWN_PERMISSIONS = setOf("net", "notify", "ai", "storage", "memory", "reply", "messages", "status", "browser", "strict", "block", "telegram", "applock")

        fun parse(text: String): ModuleManifest {
            val o = JSONObject(text)
            val id = o.getString("id").trim()
            require(ID.matches(id)) { "bad module id" }
            val api = o.optInt("api", 1)
            require(api <= API) { "module needs a newer Nova" }
            val perms = o.optJSONArray("permissions").strings().map { it.trim() }
                .filter { it in KNOWN_PERMISSIONS || it.startsWith("tools:") }.toSet()
            val tools = o.optJSONArray("tools").objects().map { t ->
                val p = t.optJSONObject("params") ?: JSONObject()
                ToolDef(
                    name = t.getString("name").also { require(TOOL_NAME.matches(it)) { "bad tool name $it" } },
                    title = t.optString("title", t.getString("name")),
                    description = t.optString("description"),
                    params = p.keys().asSequence().associateWith { k -> p.optString(k) },
                    required = t.optJSONArray("required").strings(),
                    function = t.optString("function", t.getString("name")),
                    confirm = t.optBoolean("confirm", false),
                    background = t.optBoolean("background", false),
                )
            }
            val commands = o.optJSONArray("commands").objects().mapNotNull { c ->
                val phrases = c.optJSONArray("phrases").strings().filter { it.isNotBlank() }
                if (phrases.isEmpty()) null
                else CommandDef(phrases, c.getString("tool"), c.optJSONObject("args") ?: JSONObject())
            }
            val schedules = o.optJSONArray("schedules").objects().map { s ->
                ScheduleDef(s.getString("function"), s.optInt("every_minutes", 0).coerceAtLeast(0), s.optString("at").ifBlank { null })
            }
            val events = o.optJSONArray("events").objects().map { e -> EventDef(e.getString("on"), e.getString("function"), e.optDouble("settle_seconds", 3.0)) }
            val settings = o.optJSONArray("settings").objects().mapNotNull { parseSetting(it) }
            return ModuleManifest(
                id = id, name = o.optString("name", id), version = o.optString("version", "0"), api = api,
                description = o.optString("description"), permissions = perms, tools = tools,
                commands = commands, schedules = schedules, prompt = o.optString("prompt").take(1500), events = events, settings = settings,
                sections = o.optJSONArray("sections").objects().mapNotNull { x ->
                    x.optString("id").ifBlank { null }?.let { SectionDef(it, x.optString("title", it), x.optString("help")) }
                },
                statusFunction = o.optString("status_function").ifBlank { null },
                page = o.optString("page").ifBlank { null }?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]+\\.html")) },
                refresh = o.optString("refresh").takeIf { TOOL_NAME.matches(it) },
                pageTitle = o.optString("page_title").ifBlank { null },
            )
        }

        val SETTING_TYPES = setOf("toggle", "text", "textarea", "choice", "list", "time", "days", "items", "model")

        private fun parseSetting(o: JSONObject): SettingDef? {
            val key = o.optString("key").takeIf { it.matches(Regex("^[a-z][a-z0-9_]{0,40}$")) } ?: return null
            val type = o.optString("type").takeIf { it in SETTING_TYPES } ?: return null
            return SettingDef(
                key = key, type = type, label = o.optString("label", key), help = o.optString("help"),
                options = o.optJSONArray("options").strings().map { it.substringBefore(':') to it.substringAfter(':', it) },
                fields = if (type == "items") o.optJSONArray("fields").objects().mapNotNull { parseSetting(it) }.filter { it.type != "items" } else emptyList(),
                bind = o.optString("bind").ifBlank { null },
                default = if (o.has("default")) o.get("default") else null,
                section = o.optString("section"), advanced = o.optBoolean("advanced", false),
                itemTitle = o.optString("item_title").ifBlank { null },
            )
        }

        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        /** "1.2.10" > "1.2.9". */
        fun newer(a: String, b: String): Boolean {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
                if (d != 0) return d > 0
            }
            return false
        }
    }
}
