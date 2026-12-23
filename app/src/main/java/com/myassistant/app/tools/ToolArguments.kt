package com.myassistant.app.tools

import org.json.JSONObject

/** Reject malformed model tool calls before any permission prompt or side effect. */
object ToolArguments {
    fun parse(raw: String, schema: JSONObject, toolName: String = ""): JSONObject {
        val emptyObject = raw.isBlank() || (raw.trim() == "null" && schema.optJSONObject("properties")?.length() == 0)
        val args = try {
            JSONObject(if (emptyObject) "{}" else raw)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid tool arguments JSON")
        }
        val required = schema.optJSONArray("required") ?: return args
        for (i in 0 until required.length()) {
            val key = required.getString(i)
            val value = args.opt(key)
            val canClearField = (toolName == "type_text" && key == "text") ||
                (toolName == "edge_fill" && key == "value")
            if (value == null || value == JSONObject.NULL || (value is String && value.isBlank() && !canClearField)) {
                throw IllegalArgumentException("Missing required tool argument: $key")
            }
        }
        return args
    }
}
