package com.myassistant.app.ai

import android.util.Base64
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.IMAGES_KEY
import org.json.JSONArray
import java.io.File

/** Pictures attached to a user message, ready for the model (mime, base64). */
object ImageParts {
    fun of(m: ChatMessage): List<Pair<String, String>> {
        val list = m.raw[IMAGES_KEY] ?: return emptyList()
        return runCatching {
            val a = JSONArray(list)
            (0 until a.length()).mapNotNull { i ->
                File(a.getString(i)).takeIf { it.exists() }?.let { "image/jpeg" to Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
            }
        }.getOrDefault(emptyList())
    }
}
