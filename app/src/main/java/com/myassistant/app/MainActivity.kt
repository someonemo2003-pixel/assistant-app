package com.myassistant.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.edit
import com.myassistant.app.core.SharedFiles
import com.myassistant.app.ui.AppRoot
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.lunar.LunarTheme

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            LunarTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppRoot(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        (application as AssistantApp).graph.modules.onOpen()
    }

    override fun onResume() {
        super.onResume()
        vm.foreground = true
    }

    override fun onPause() {
        vm.foreground = false
        super.onPause()
    }

    /** Opened from the mic shortcut, the quick-settings tile, or the phone's assistant button → start listening. */
    private fun handle(intent: Intent?) {
        val listen = intent?.action == ACTION_LISTEN || intent?.action == Intent.ACTION_ASSIST ||
            intent?.action == Intent.ACTION_VOICE_COMMAND || intent?.getBooleanExtra(EXTRA_LISTEN, false) == true
        if (listen) vm.listenRequest++
        intent?.getStringExtra("open_screen")?.let {
            // Android hands the same intent back from recents or after a rotation: go to its screen only once.
            intent.removeExtra("open_screen")
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) com.myassistant.app.ui.UiRequests.open(it)
        }
        if ((intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE) &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            // «احفظ في أتفرج على إيه»: the page opens with the link ready, and the user saves it there.
            val link = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(2000)
            if (intent.component?.className?.endsWith(com.myassistant.app.library.LibraryGate.SHARE) == true) toLibrary(intent)
            else if (intent.component?.className?.endsWith(".WatchShare") == true && !link.isNullOrBlank() && vm.modules.hasPage("watch")) vm.openPage("watch", link)
            else shared(intent)
            intent.action = null
        }
        intent?.getStringExtra(EXTRA_ASK)?.takeIf { it.isNotBlank() }?.let { ask ->
            intent.removeExtra(EXTRA_ASK)
            // MainActivity is exported, so any app could send an "ask" and have Nova act on it as if the user typed it.
            // Only asks built by Nova itself (askIntent, carrying this process's secret) are taken, and never a /command.
            val secret = intent.getStringExtra(EXTRA_ASK_SECRET)
            intent.removeExtra(EXTRA_ASK_SECRET)
            if (secret == null || !java.security.MessageDigest.isEqual(secret.toByteArray(), ASK_SECRET.toByteArray())) return
            if (ask.trimStart().startsWith("/")) return
            // Android hands the same intent back when Nova is reopened from recents or restarts: do each ask only once.
            val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            val token = intent.getLongExtra(EXTRA_ASK_TOKEN, 0L)
            val prefs = getSharedPreferences("main_activity", MODE_PRIVATE)
            val fresh = token != 0L && token != prefs.getLong("last_ask", 0L) && System.currentTimeMillis() - token < 2 * 60_000
            if (!fromRecents && fresh) {
                prefs.edit { putLong("last_ask", token) }
                vm.screen = com.myassistant.app.ui.Screen.Chat
                vm.send(ask)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun files(intent: Intent): List<android.net.Uri> = when (intent.action) {
        Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM).orEmpty()
        else -> listOfNotNull(intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
    }.filterNot { SharedFiles.isNovasOwn(it.scheme, it.authority, it.path, packageName) }

    /** «احفظ في مكتبتي»: goes to the library or nowhere, never on to the chat. */
    private fun toLibrary(intent: Intent) {
        val uris = files(intent)
        val text = if (uris.isEmpty()) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        vm.shareToLibrary(com.myassistant.app.ui.library.LibraryShare(uris, text))
    }

    /** Something shared to Nova: files are attached, text goes in the input box, then the user says what to do. */
    private fun shared(intent: Intent) {
        val uris = files(intent)
        val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            .filter { it.isNotBlank() }.distinct().joinToString("\n")
        vm.screen = com.myassistant.app.ui.Screen.Chat
        if (uris.isNotEmpty()) vm.attach(uris)
        vm.draft = when {
            text.isNotBlank() -> text + "\n"
            uris.isNotEmpty() -> ""
            else -> null
        }
        if (uris.isEmpty() && text.isBlank()) vm.notice = "موصلنيش حاجة من المشاركة"
    }

    companion object {
        const val ACTION_LISTEN = "com.myassistant.app.LISTEN"
        const val EXTRA_LISTEN = "listen"
        /** Text Nova sends in a new chat as if the user typed it (e.g. the Edge extension asking for its update). */
        const val EXTRA_ASK = "ask"
        /** When the ask was made (it's done once, and only if it's fresh). */
        const val EXTRA_ASK_TOKEN = "ask_token"
        /** Proves the ask came from inside Nova's own process (other apps can't know it). */
        private const val EXTRA_ASK_SECRET = "ask_secret"
        private val ASK_SECRET: String = java.util.UUID.randomUUID().toString()

        /** An intent that opens Nova and sends [text] in a new chat as if the user typed it. For Nova's own code only. */
        fun askIntent(ctx: android.content.Context, text: String): Intent =
            Intent(ctx, MainActivity::class.java)
                .putExtra(EXTRA_ASK, text)
                .putExtra(EXTRA_ASK_TOKEN, System.currentTimeMillis())
                .putExtra(EXTRA_ASK_SECRET, ASK_SECRET)
    }
}
