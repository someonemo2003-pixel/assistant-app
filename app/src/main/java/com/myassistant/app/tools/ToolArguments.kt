package com.myassistant.app.tools

import org.json.JSONObject

/** Reject malformed model tool calls before any permission prompt or side effect. */
object ToolArguments {
    fun parse(raw: String, schema: JSONObject): JSONObject {
        val args = try {
            JSONObject(raw.ifBlank { "{}" })
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid tool arguments JSON")
        }
        val required = schema.optJSONArray("required") ?: return args
        for (i in 0 until required.length()) {
            val key = required.getString(i)
            val value = args.opt(key)
            if (value == null || value == JSONObject.NULL || (value is String && value.isBlank())) {
                throw IllegalArgumentException("Missing required tool argument: $key")
            }
        }
        return args
    }
}
