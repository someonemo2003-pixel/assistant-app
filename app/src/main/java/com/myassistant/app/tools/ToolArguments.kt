package com.myassistant.app.tools

import org.json.JSONObject
import org.json.JSONArray

/** Reject malformed model tool calls before any permission prompt or side effect. */
object ToolArguments {
    fun parse(raw: String, schema: JSONObject, toolName: String = "", strict: Boolean = false): JSONObject {
        val emptyObject = raw.isBlank() || (raw.trim() == "null" && schema.optJSONObject("properties")?.length() == 0)
        val args = try {
            JSONObject(if (emptyObject) "{}" else raw)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid tool arguments JSON")
        }
        if (strict) {
            val required = schema.optJSONArray("required")
            if (required != null) for (i in 0 until required.length()) {
                val key = required.getString(i)
                val value = args.opt(key)
                val mayClear = toolName == "edge_fill" && key == "value" && value is String && value.isEmpty()
                if (value == null || value == JSONObject.NULL || (value is String && value.isBlank() && !mayClear)) {
                    throw IllegalArgumentException("Missing required tool argument: $key")
                }
            }
            val properties = schema.optJSONObject("properties")
            if (properties != null) for (key in properties.keys()) {
                if (properties.optJSONObject(key)?.optString("type") == "string" &&
                    (args.opt(key) is JSONObject || args.opt(key) is JSONArray)) {
                    throw IllegalArgumentException("Invalid string tool argument: $key")
                }
            }
            // A reply may use its UID instead of an explicit address; a new email needs one.
            if (toolName == "send_email" && args.optString("to").isBlank() &&
                (args.opt("reply_to_uid") == null || args.opt("reply_to_uid") == JSONObject.NULL)) {
                throw IllegalArgumentException("Missing required tool argument: to")
            }
        }
        return args
    }
}
