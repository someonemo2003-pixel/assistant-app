package com.myassistant.app.modules

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.myassistant.app.AssistantApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A button on a module's notification: closes the notification and runs the module's act_… function. */
class ModuleActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("module") ?: return
        val fn = intent.getStringExtra("fn") ?: return
        val value = intent.getStringExtra("value").orEmpty()
        NotificationManagerCompat.from(ctx).cancel(intent.getIntExtra("nid", 0))
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching { (ctx.applicationContext as AssistantApp).graph.modules.actionCall(id, fn, value) }
            } finally { done.finish() }
        }
    }
}
