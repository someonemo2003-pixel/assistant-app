package com.myassistant.app.bridge

import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Talks to the user's own apps that expose a "Nova bridge" (a content provider at content://<package>.nova).
 * The app says what it can do ("capabilities") and Nova runs those actions in the background, so the app can
 * grow new abilities without a Nova update. The app only accepts Nova's signing key. See NOVA_INTEGRATION.md in
 * the other app's repo.
 */
class AppBridge(private val authority: String, val appName: String) {
    private val uri = "content://$authority".toUri()

    fun installed(ctx: Context) = ctx.packageManager.resolveContentProvider(authority, 0) != null

    private suspend fun call(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(25_000) { runCatching { ctx.contentResolver.call(uri, method, arg, extras) }.getOrNull() }
    }

    /** What the app can do, written for the model. */
    suspend fun capabilities(ctx: Context): String {
        if (!installed(ctx)) return "$appName isn't installed, or its version has no Nova bridge yet."
        val b = call(ctx, "capabilities", null, null) ?: return "$appName didn't answer."
        val json = b.getString("json") ?: return "$appName refused: ${b.getString("result").orEmpty()} (is Nova's signing key in its trusted list?)"
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return "$appName answered something unreadable."
        val arr = o.optJSONArray("actions") ?: return "$appName lists no actions."
        return buildString {
            appendLine("$appName can do (call again with action and args):")
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                val p = a.optJSONObject("params")
                val params = p?.keys()?.asSequence()?.joinToString("; ") { k -> "$k: ${p.optString(k)}" }.orEmpty()
                appendLine("- ${a.optString("name")}: ${a.optString("description")}" + if (params.isNotBlank()) " Params — $params" else "")
            }
        }
    }

    suspend fun run(ctx: Context, action: String, args: JSONObject): String {
        if (!installed(ctx)) return "$appName isn't installed, or its version has no Nova bridge yet."
        val b = call(ctx, "run", action, Bundle().apply { putString("args", args.toString()) }) ?: return "$appName didn't answer."
        val text = b.getString("result").orEmpty()
        return if (b.getBoolean("ok")) text.ifBlank { "Done." } else "$appName: $text"
    }
}

/** Nova's tool for MediaFlow (the user's downloader/player app). */
class MediaFlowTool : Tool {
    private val bridge = AppBridge("com.zdownloader.app.nova", "MediaFlow")
    override val name = "media_flow"
    override val title = "ميديا فلو"
    override val background = true
    override val description =
        "Control MediaFlow, the user's own video/audio downloader and player app, in the background: download a link " +
            "(any quality or audio only), list/pause/resume/cancel downloads, play a finished download, control the player. " +
            "Use action 'help' first if you don't know the exact actions and params. Prefer this over the screen for MediaFlow. " +
            "It runs silently: in your reply just say the result naturally (e.g. 'بدأ التحميل'), never mention the bridge, tools or ids."
    override val parameters = Schema.obj(
        "action" to Schema.string("help, or an action MediaFlow lists (e.g. download, downloads, pause, resume, cancel, play, player, open)"),
        "args" to Schema.string("JSON object with the action's params, e.g. {\"url\":\"https://…\",\"quality\":\"720\"}"),
        required = listOf("action"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val action = args.str("action").lowercase().ifBlank { "help" }
        if (action == "help" || action == "capabilities") return bridge.capabilities(ctx.app)
        val a = args.opt("args").let { v ->
            when (v) {
                is JSONObject -> v
                is String -> runCatching { JSONObject(v.ifBlank { "{}" }) }.getOrNull() ?: return "args must be a JSON object."
                else -> JSONObject()
            }
        }
        return bridge.run(ctx.app, action, a)
    }
}
