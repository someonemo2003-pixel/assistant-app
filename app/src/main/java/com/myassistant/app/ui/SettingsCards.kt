@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// Settings: the other cards (meaning model, Gmail, accounts, backup, protection, focus, updates, Google Tasks).

@Composable
internal fun MailCard(vm: AppViewModel) {
    val savedEmail by vm.mailEmail.collectAsState()
    var email by remember(savedEmail) { mutableStateOf(savedEmail) }
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    Text("Gmail", style = Lunar.type.heading, fontWeight = FontWeight.Bold)
    Spacer(Modifier.size(8.dp))
    GoogleConnectCard(
        com.myassistant.app.google.GoogleAuth.Service.GMAIL,
        connectedText = "مربوط بحساب جوجل. Nova بيقرا الإيميل ويرتبه ويكتب مسودات، والإرسال دايمًا بعد موافقتك.",
        notConnectedText = "اربط حساب جوجل علشان Nova يقرا الإيميل ويرد ويرتب من غير App Password.",
        test = { ctx -> "اتربط. في صندوق الوارد ${kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.myassistant.app.mail.GmailApi(com.myassistant.app.google.GoogleAuth.token(ctx, com.myassistant.app.google.GoogleAuth.Service.GMAIL)).test()
        }} رسالة." },
    )
    Spacer(Modifier.size(12.dp))
    Text("أو بـ App Password (طريقة قديمة)", style = Lunar.type.label, color = Lunar.colors.textMuted)
    Spacer(Modifier.size(8.dp))
    LunarCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LunarField(
                email, { email = it }, label = { Text("إيميل Gmail") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
            )
            LunarField(
                pass, { pass = it }, label = { Text("App Password (16 حرف)") }, singleLine = true,
                placeholder = { Text(if (vm.mailHasPassword()) "محفوظ — اكتب جديد لتغييره" else "xxxx xxxx xxxx xxxx") },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "إنشاء App Password",
                color = Lunar.colors.accent,
                textDecoration = TextDecoration.Underline,
                style = Lunar.type.bodySmall,
                modifier = Modifier.clickable { runCatching { uri.openUri("https://myaccount.google.com/apppasswords") } },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                LunarButton(enabled = !busy && email.contains('@'), onClick = {
                    busy = true
                    status = "بيجرّب الاتصال…"
                    scope.launch {
                        status = vm.saveAndTestMail(email, pass.takeIf { it.isNotBlank() })
                        pass = ""
                        busy = false
                    }
                }) { Text("حفظ واختبار") }
                if (savedEmail.isNotBlank()) {
                    LunarButton(kind = ButtonKind.Ghost, onClick = { vm.disconnectMail(); status = "اتشال الربط" }) {
                        Text("فصل", color = Lunar.colors.danger)
                    }
                }
            }
            status?.let { Text(it, style = Lunar.type.bodySmall) }

        }
    }
}

@Composable
internal fun BackupCard(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<android.net.Uri?>(null) }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) { vm.exportBackup(uri); status = "اتحفظت النسخة" } }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> pending = uri }

    LunarCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("نسخة احتياطية", style = Lunar.type.heading, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LunarButton(onClick = {
                    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    exporter.launch("assistant-backup-$d.zip")
                }) { Text("احفظ نسخة") }
                LunarButton(kind = ButtonKind.Quiet, onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) { Text("استرجع") }
            }
            status?.let { Text(it, style = Lunar.type.bodySmall) }
        }
    }

    pending?.let { uri ->
        LunarDialog(
            onDismissRequest = { pending = null },
            title = { Text("استرجاع النسخة؟") },
            text = { Text("هيتم استبدال بياناتك الحالية باللي في الملف، والتطبيق هيقفل ويفتح تاني.") },
            confirmButton = {
                LunarButton(kind = ButtonKind.Ghost, onClick = {
                    pending = null
                    scope.launch {
                        val r = vm.importBackup(uri)
                        if (r.startsWith("OK")) {
                            val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                            val restart = android.content.Intent.makeRestartActivityTask(intent?.component ?: android.content.ComponentName(ctx, com.myassistant.app.MainActivity::class.java))
                            ctx.startActivity(restart)
                            Runtime.getRuntime().exit(0)
                        } else {
                            status = "" + r.removePrefix("ERR:")
                        }
                    }
                }) { Text("استرجع") }
            },
            dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { pending = null }) { Text("إلغاء") } },
        )
    }
}

/** Connect Google Tasks with the phone's Google account (Google's own screen; no password in Nova). */
@Composable
internal fun GoogleTasksCard() {
    Text("Google Tasks", style = Lunar.type.heading, fontWeight = FontWeight.Bold)
    Spacer(Modifier.size(8.dp))
    GoogleConnectCard(
        com.myassistant.app.google.GoogleAuth.Service.TASKS,
        connectedText = "مربوط. قول لـ Nova مثلًا: ضيف مهمة أذاكر فصل 3 بكرة الساعة 5.",
        notConnectedText = "اربط حساب جوجل علشان Nova يضيف مهامك ويقراها ويخلّصها في Google Tasks.",
        test = { ctx -> "اتربط. لقيت ${com.myassistant.app.gtasks.GoogleTasks.lists(ctx).size} قايمة." },
    )
}

/** One Google service: connect with Google's own screen, try it, disconnect. */
@Composable
internal fun GoogleConnectCard(
    service: com.myassistant.app.google.GoogleAuth.Service,
    connectedText: String,
    notConnectedText: String,
    test: suspend (android.content.Context) -> String,
) {
    val G = com.myassistant.app.google.GoogleAuth
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(G.connected(ctx, service)) }
    var account by remember { mutableStateOf(G.account(ctx, service)) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun afterToken() {
        status = runCatching { test(ctx) }.getOrElse { "اتربط، بس فيه مشكلة: ${it.message}" }
        connected = G.connected(ctx, service)
        account = G.account(ctx, service)
        busy = false
    }

    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        when (val a = G.fromIntent(ctx, service, res.data)) {
            is com.myassistant.app.google.GoogleAuth.Auth.Token -> scope.launch { afterToken() }
            is com.myassistant.app.google.GoogleAuth.Auth.Failed -> { status = "ما اتربطش: ${a.why}"; busy = false }
            else -> busy = false
        }
    }

    LunarCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (connected) (if (account.isNotBlank()) "$account\n" else "") + connectedText else notConnectedText,
                style = Lunar.type.bodyMid,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                LunarButton(enabled = !busy, onClick = {
                    busy = true
                    status = "بيفتح جوجل…"
                    scope.launch {
                        when (val a = G.authorize(ctx, service)) {
                            is com.myassistant.app.google.GoogleAuth.Auth.Token -> afterToken()
                            is com.myassistant.app.google.GoogleAuth.Auth.NeedsUser -> launcher.launch(
                                androidx.activity.result.IntentSenderRequest.Builder(a.intent.intentSender).build(),
                            )
                            is com.myassistant.app.google.GoogleAuth.Auth.Failed -> { status = "ما اتربطش: ${a.why}"; busy = false }
                        }
                    }
                }) { Text(if (connected) "جرّب الربط" else "اربط بحساب جوجل") }
                if (connected) {
                    LunarButton(kind = ButtonKind.Ghost, onClick = { G.disconnect(ctx, service); connected = false; account = ""; status = "اتشال الربط من Nova" }) {
                        Text("فصل", color = Lunar.colors.danger)
                    }
                }
            }
            status?.let { Text(it, style = Lunar.type.bodySmall) }
        }
    }
}
