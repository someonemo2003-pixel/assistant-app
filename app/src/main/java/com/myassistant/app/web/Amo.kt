package com.myassistant.app.web

import com.myassistant.app.ai.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/** Firefox's add-on store (addons.mozilla.org): search, and the file to install. */
object Amo {
    data class Addon(val name: String, val summary: String, val users: Int, val xpi: String)

    private fun text(v: Any?): String = when (v) {
        is String -> v
        is JSONObject -> v.optString("en-US").ifBlank { v.keys().asSequence().firstOrNull()?.let { v.optString(it) }.orEmpty() }
        else -> ""
    }

    suspend fun search(query: String, androidOnly: Boolean = false): List<Addon> = withContext(Dispatchers.IO) {
        val url = "https://addons.mozilla.org/api/v5/addons/search/?q=" + URLEncoder.encode(query, "UTF-8") +
            "&type=extension&sort=users&page_size=15&lang=en-US" + if (androidOnly) "&app=android" else ""
        val body = Http.client.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string().orEmpty() }
        val arr = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
        (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
            val file = o.optJSONObject("current_version")?.optJSONObject("file")?.optString("url").orEmpty()
            if (file.isBlank()) null
            else Addon(text(o.opt("name")), text(o.opt("summary")), o.optInt("average_daily_users"), file)
        }
    }
}
