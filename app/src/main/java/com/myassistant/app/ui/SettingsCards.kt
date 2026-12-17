@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.myassistant.app.ai.ProviderConfig
import com.myassistant.app.ai.ProviderType
import com.myassistant.app.core.newId
import com.myassistant.app.semantic.MeaningModel
import com.myassistant.app.semantic.ModelState
import kotlinx.coroutines.launch

// Settings: the other cards (meaning model, Gmail, accounts, backup, protection, focus, updates, Google Tasks).

@Composable
internal fun MeaningModelCard(state: ModelState, onDownload: () -> Unit, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("موديل فهم المعنى", style = MaterialTheme.typography.titleSmall)
            when (state) {
                is ModelState.NotDownloaded -> {
                    Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Text("تحميل (حوالي ${MeaningModel.APPROX_MB} ميجا)")
                    }
                }
                is ModelState.Downloading -> {
                    val frac = if (state.total > 0) state.downloaded.toFloat() / state.total else 0f
                    if (state.total > 0) {
                        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        "${state.downloaded / 1_000_000} / ${state.total / 1_000_000} ميجا",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                is ModelState.Loading -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("بيجهّز الموديل…", style = MaterialTheme.typography.labelSmall)
                }
                is ModelState.Ready -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("شغال ", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDelete) { Text("مسح الموديل", color = MaterialTheme.colorScheme.error) }
                    }
                }
                is ModelState.Failed -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onDownload) { Text("حاول تاني") }
                }
            }
        }
    }
}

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

    Text("Gmail", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
    Text("أو بـ App Password (طريقة قديمة)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.size(8.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                email, { email = it }, label = { Text("إيميل Gmail") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                pass, { pass = it }, label = { Text("App Password (16 حرف)") }, singleLine = true,
                placeholder = { Text(if (vm.mailHasPassword()) "محفوظ — اكتب جديد لتغييره" else "xxxx xxxx xxxx xxxx") },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "إنشاء App Password",
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable { runCatching { uri.openUri("https://myaccount.google.com/apppasswords") } },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = !busy && email.contains('@'), onClick = {
                    busy = true
                    status = "بيجرّب الاتصال…"
                    scope.launch {
                        status = vm.saveAndTestMail(email, pass.takeIf { it.isNotBlank() })
                        pass = ""
                        busy = false
                    }
                }) { Text("حفظ واختبار") }
                if (savedEmail.isNotBlank()) {
                    TextButton(onClick = { vm.disconnectMail(); status = "اتشال الربط" }) {
                        Text("فصل", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        }
    }
}

/** WhatsApp (and twin) accounts the assistant has seen, with names the user picks. */
@Composable
internal fun AccountsSection(vm: AppViewModel) {
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.loadAccounts() }
    if (vm.chatAccounts.isEmpty()) return
    var editing by remember { mutableStateOf<AppViewModel.ChatAccount?>(null) }
    HorizontalDivider()
    Text("حسابات الشات", style = MaterialTheme.typography.titleSmall)
    vm.chatAccounts.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.label, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = { editing = a }) { Icon(Icons.Filled.Edit, "تسمية") }
        }
    }
    editing?.let { a ->
        var name by remember(a) { mutableStateOf(a.custom.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("اسم الحساب") },
            text = { OutlinedTextField(name, { name = it }, placeholder = { Text("مثلاً: شغل") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameAccount(a, name); editing = null }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
internal fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.size(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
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

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("نسخة احتياطية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    exporter.launch("assistant-backup-$d.zip")
                }) { Text("احفظ نسخة") }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) { Text("استرجع") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }

    pending?.let { uri ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("استرجاع النسخة؟") },
            text = { Text("هيتم استبدال بياناتك الحالية باللي في الملف، والتطبيق هيقفل ويفتح تاني.") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        val r = vm.importBackup(uri)
                        if (r.startsWith("OK")) {
                            val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                            val restart = android.content.Intent.makeRestartActivityTask(intent!!.component)
                            ctx.startActivity(restart)
                            Runtime.getRuntime().exit(0)
                        } else {
                            status = "" + r.removePrefix("ERR:")
                        }
                    }
                }) { Text("استرجع") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("إلغاء") } },
        )
    }
}

/** Full control: add apps to block (permanent — no list, no undo). */
@Composable
internal fun GuardCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val D = com.myassistant.app.admin.DeviceOwner
    val owner = remember { D.isOwner(ctx) }
    var newApp by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("التحكم الكامل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newApp, { newApp = it; msg = null }, placeholder = { Text("اسم برنامج") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = { D.block(ctx, newApp); msg = "اتمنع"; newApp = "" }, enabled = newApp.isNotBlank()) { Text("امنع") }
            }
            msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (!owner) {
                Text("مالك الجهاز مش مفعّل", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(D.ADB_COMMAND)) }) { Text("انسخ أمر التفعيل") }
            }
        }
    }
}

/** Focus rules (added from chat), today's usage, delete with PIN. */
@Composable
internal fun FocusCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val F = com.myassistant.app.focus.Focus
    var tick by remember { mutableStateOf(0) }
    val rules = remember(tick) { F.rules(ctx) }
    val usage = remember(tick) { F.usageToday(ctx, rules.flatMap { it.apps }) }
    val blocked = remember(tick) { F.blockedNow(ctx) }
    var deleting by remember { mutableStateOf<com.myassistant.app.focus.FocusRule?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("وضع التركيز", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (rules.isEmpty()) Text("مفيش قواعد", color = MaterialTheme.colorScheme.onSurfaceVariant)
            rules.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val on = r.apps.any { it in blocked }
                        Text(r.name + ": " + r.labels.joinToString("، "), style = MaterialTheme.typography.bodyMedium,
                            color = if (on) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        Text(
                            listOfNotNull(
                                r.from?.let { "من $it لحد ${r.to}" },
                                if (r.limitMin > 0) "${r.apps.sumOf { usage[it] ?: 0 }} من ${r.limitMin} دقيقة النهارده" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { deleting = r }) { Text("شيل") }
                }
            }
            msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("شيل \"${r.name}\"؟") },
            text = { Text("التطبيقات هترجع تفتح عادي.") },
            confirmButton = { TextButton(onClick = { msg = F.remove(ctx, r.id.toString()); deleting = null; tick++ }) { Text("شيل") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("إلغاء") } },
        )
    }
}

/** Version + auto update from GitHub. */
@Composable
internal fun UpdateCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val U = com.myassistant.app.update.Updater
    var auto by remember { mutableStateOf(U.autoOn(ctx)) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("تحديث تلقائي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("النسخة ${U.current(ctx)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = auto, onCheckedChange = { auto = it; U.setAuto(ctx, it) })
            }
            OutlinedButton(onClick = {
                busy = true; status = "بيدوّر…"
                scope.launch { status = U.checkAndInstall(ctx.applicationContext); busy = false }
            }, enabled = !busy) { Text("دوّر على تحديث دلوقتي") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Connect Google Tasks with the phone's Google account (Google's own screen; no password in Nova). */
@Composable
internal fun GoogleTasksCard() {
    Text("Google Tasks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (connected) (if (account.isNotBlank()) "$account\n" else "") + connectedText else notConnectedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = !busy, onClick = {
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
                    TextButton(onClick = { G.disconnect(ctx, service); connected = false; account = ""; status = "اتشال الربط من Nova" }) {
                        Text("فصل", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
