package com.myassistant.app.modules

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.myassistant.app.AssistantApp
import com.myassistant.app.control.SavedNotification
import org.json.JSONObject

/**
 * Turns phone happenings into module events. New chat messages are grouped per chat for a short wait the module
 * chooses (0 = at once; people often send several lines in a row), then "on: message" handlers get the latest.
 */
object ModuleEvents {
    private val main = Handler(Looper.getMainLooper())
    private val pending = HashMap<String, Runnable>()

    fun message(ctx: Context, item: SavedNotification, group: Boolean) {
        val app = ctx.applicationContext as? AssistantApp ?: return
        val host = runCatching { app.graph.modules }.getOrNull() ?: return
        if (!host.handles("message")) return
        val key = item.pkg + "|" + item.conversation.ifBlank { item.sender }
        main.post {
            pending.remove(key)?.let { main.removeCallbacks(it) }
            val r = Runnable {
                pending.remove(key)
                host.dispatch(
                    "message",
                    JSONObject()
                        .put("app", item.app).put("pkg", item.pkg)
                        .put("chat", item.conversation.ifBlank { item.sender })
                        .put("sender", item.sender).put("text", item.text)
                        .put("group", group).put("time", item.time).put("key", item.key),
                )
            }
            pending[key] = r
            main.postDelayed(r, host.settleMs("message"))
        }
    }
}
