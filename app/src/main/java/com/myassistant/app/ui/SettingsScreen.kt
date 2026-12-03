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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val configs by vm.providerStore.configs.collectAsState()
    val keysVersion by vm.providerStore.keysVersion.collectAsState()
    val learn by vm.settings.learnFromAi.collectAsState()
    val autoMemory by vm.settings.autoMemory.collectAsState()
    val meaning by vm.meaningState.collectAsState()
    val speakReplies by vm.settings.speakReplies.collectAsState()
    val handsFree by vm.settings.handsFree.collectAsState()
    val chatBrain by vm.settings.chatBrain.collectAsState()
    val actionBrain by vm.settings.actionBrain.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var editing by remember { mutableStateOf<ProviderConfig?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (vm.setupSection) { "gmail" -> "Gmail"; "backup" -> "نسخة احتياطية"; "tasks" -> "Google Tasks"; else -> "المزوّدين" },
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { vm.screen = Screen.Chat }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (vm.setupSection) {
            "gmail" -> item { MailCard(vm) }
            "backup" -> item { BackupCard(vm) }
            "tasks" -> item { GoogleTasksCard() }
            else -> {
            item {
                Text("مين يعمل إيه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        BrainPicker("الدردشة والأسئلة", "محتاج عقل فاهم عربي كويس (Gemini مثلاً)", chatBrain, configs) {
                            vm.settings.setChatBrain(it)
                        }
                        BrainPicker("تنفيذ الأوامر على الموبايل", "محتاج عقل سريع في الخطوات", actionBrain, configs) {
                            vm.settings.setActionBrain(it)
                        }
                        // The WhatsApp auto-reply module's brain (its own "model" setting), when the module is installed.
                        if (vm.modules.manifest("autoreply") != null) {
                            var replyBrain by remember {
                                mutableStateOf(runCatching { vm.modules.settingJson("autoreply", "model").trim('"') }.getOrDefault(""))
                            }
                            BrainPicker("الرد على الواتساب", "", replyBrain.takeUnless { it == "auto" || it == "null" }.orEmpty(), configs) {
                                val id = it.ifEmpty { "auto" }
                                runCatching { vm.modules.setSetting("autoreply", "model", "\"" + id + "\"") }
                                replyBrain = id
                            }
                        }
                    }
                }
            }
            item {
                Text("المزوّدين (العقل الكبير)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            itemsIndexed(configs, key = { _, c -> c.id }) { index, c ->
                val hasKey = remember(c.id, keysVersion) { vm.providerStore.hasKey(c.id) }
                ProviderCard(
                    config = c,
                    position = index + 1,
                    hasKey = hasKey,
                    canUp = index > 0,
                    canDown = index < configs.lastIndex,
                    onToggle = { vm.toggleProvider(c, it) },
                    onUp = { vm.moveProvider(c.id, -1) },
                    onDown = { vm.moveProvider(c.id, 1) },
                    onEdit = { editing = c },
                    roles = listOfNotNull(
                        "الدردشة".takeIf { chatBrain == c.id },
                        "الأوامر".takeIf { actionBrain == c.id },
                        "الواتساب".takeIf { runCatching { vm.modules.settingJson("autoreply", "model").trim('"') }.getOrNull() == c.id },
                    ),
                )
            }
            item {
                OutlinedButton(
                    onClick = {
                        editing = ProviderConfig(
                            id = "custom-" + newId(), type = ProviderType.OPENAI_COMPATIBLE,
                            name = "", baseUrl = "https://", model = "",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.size(8.dp))
                    Text("إضافة مزوّد تاني")
                }
            }
            }
            }
        }
    }

    editing?.let { cfg ->
        val isNew = configs.none { it.id == cfg.id }
        androidx.compose.runtime.key(cfg.id) { ProviderDialog(
            initial = cfg,
            isNew = isNew,
            hasKey = vm.providerStore.hasKey(cfg.id),
            onDismiss = { editing = null },
            onSave = { c, key -> vm.saveProvider(c, key); editing = null },
            onDelete = if (!cfg.builtIn && !isNew) ({ vm.deleteProvider(cfg.id); editing = null }) else null,
            fetchModels = { c, key -> vm.fetchModels(c, key) },
            test = { c, key -> vm.testProvider(c, key) },
            onDuplicate = if (!isNew) ({ c: ProviderConfig -> editing = vm.duplicateProvider(c) }) else null,
        ) }
    }
}

@Composable
private fun MeaningModelCard(state: ModelState, onDownload: () -> Unit, onDelete: () -> Unit) {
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
private fun MailCard(vm: AppViewModel) {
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
private fun AccountsSection(vm: AppViewModel) {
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
private fun BrainPicker(title: String, hint: String, selected: String, configs: List<ProviderConfig>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = configs.firstOrNull { it.id == selected }?.let { "${it.name} · ${it.model}" } ?: "بالترتيب العادي"
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Box {
            TextButton(onClick = { open = true }) { Text(current, maxLines = 1) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("بالترتيب العادي") }, onClick = { onSelect(""); open = false })
                configs.filter { it.enabled }.forEach { c ->
                    DropdownMenuItem(text = { Text("${c.name} · ${c.model}") }, onClick = { onSelect(c.id); open = false })
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.size(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ProviderCard(
    config: ProviderConfig,
    position: Int,
    hasKey: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onEdit: () -> Unit,
    roles: List<String> = emptyList(),
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$position",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(config.name.ifBlank { "بدون اسم" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    config.model.ifBlank { "—" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    softWrap = true,
                )
                Spacer(Modifier.size(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (hasKey) Icons.Filled.CheckCircle else Icons.Filled.Warning, null,
                        tint = if (hasKey) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        if (hasKey) "المفتاح محفوظ" else "محتاج مفتاح",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasKey) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                    if (roles.isNotEmpty()) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "بيستخدم في: " + roles.joinToString("، "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Column {
                IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.KeyboardArrowUp, "لفوق")
                }
                IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.KeyboardArrowDown, "لتحت")
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "تعديل") }
            Switch(checked = config.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun ProviderDialog(
    initial: ProviderConfig,
    isNew: Boolean,
    hasKey: Boolean,
    onDismiss: () -> Unit,
    onSave: (ProviderConfig, String?) -> Unit,
    onDelete: (() -> Unit)?,
    fetchModels: suspend (ProviderConfig, String?) -> List<String>,
    test: suspend (ProviderConfig, String?) -> String = { _, _ -> "" },
    onDuplicate: ((ProviderConfig) -> Unit)? = null,
) {
    var name by remember { mutableStateOf(initial.name) }
    var type by remember { mutableStateOf(initial.type) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var key by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var menuOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var keyUrl by remember { mutableStateOf(initial.keyUrl) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current

    fun current() = initial.copy(name = name.trim(), type = type, baseUrl = baseUrl.trim(), model = model.trim(), keyUrl = keyUrl)

    fun loadModels() {
        loading = true
        fetchError = null
        scope.launch {
            try {
                models = fetchModels(current(), key).sorted()
                menuOpen = models.isNotEmpty()
                if (models.isEmpty()) fetchError = "مفيش موديلات راجعة"
            } catch (e: Exception) {
                fetchError = e.message
            } finally {
                loading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "مزوّد جديد" else initial.name) },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isNew) {
                    Text("اختار جاهز، أو املا البيانات بنفسك:", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PROVIDER_TEMPLATES.forEach { t ->
                            FilterChip(
                                selected = baseUrl == t.baseUrl,
                                onClick = {
                                    name = t.name; type = t.type; baseUrl = t.baseUrl; model = t.model; keyUrl = t.keyUrl
                                    models = emptyList(); fetchError = null; testResult = null
                                },
                                label = { Text(t.name) },
                            )
                        }
                    }
                }
                if (!initial.builtIn) {
                    OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = type == ProviderType.OPENAI_COMPATIBLE,
                            onClick = { type = ProviderType.OPENAI_COMPATIBLE },
                            label = { Text("صيغة OpenAI") },
                        )
                        FilterChip(
                            selected = type == ProviderType.GEMINI,
                            onClick = { type = ProviderType.GEMINI },
                            label = { Text("Gemini") },
                        )
                    }
                    OutlinedTextField(
                        baseUrl, { baseUrl = it }, label = { Text("الرابط (Base URL)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("مفتاح الـ API") },
                    placeholder = { Text(if (hasKey) "محفوظ — اكتب جديد لتغييره" else "الصق المفتاح هنا") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                keyUrl?.let { url ->
                    Text(
                        "هات مفتاح مجاني من هنا ",
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.clickable { runCatching { uri.openUri(url) } },
                    )
                }

                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("الموديل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { if (models.isNotEmpty()) menuOpen = true else loadModels() }) {
                                Icon(Icons.Filled.Search, "اختار موديل")
                            }
                        }
                    },
                )
                Text(
                    "دوس على العدسة عشان تدوّر وتختار من كل الموديلات المتاحة لمفتاحك.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                fetchError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            testing = true
                            testResult = null
                            scope.launch { testResult = runCatching { test(current(), key) }.getOrElse { it.message }; testing = false }
                        },
                        enabled = !testing && model.isNotBlank() && baseUrl.startsWith("http"),
                    ) { Text(if (testing) "بيجرّب…" else "جرّب") }
                    if (testing) {
                        Spacer(Modifier.size(10.dp))
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                testResult?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall,
                        color = if (it.startsWith("شغال")) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                }
                if (onDuplicate != null) {
                    TextButton(onClick = { onDuplicate(current()) }) { Text("نسخة بموديل تاني (نفس المفتاح)") }
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("حذف المزوّد", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(current(), key.takeIf { it.isNotBlank() }) },
                enabled = name.isNotBlank() && model.isNotBlank() && baseUrl.startsWith("http"),
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )

    if (menuOpen) {
        ModelSearchDialog(
            models = models,
            current = model,
            onPick = { model = it; menuOpen = false; testResult = null },
            onRefresh = { loadModels() },
            onDismiss = { menuOpen = false },
        )
    }
}

/** All the models a key can use, with search — free ones marked and listed first. */
@Composable
private fun ModelSearchDialog(
    models: List<String>,
    current: String,
    onPick: (String) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var onlyFree by remember { mutableStateOf(false) }
    fun isFree(m: String) = m.endsWith(":free") || m.contains("/free") || m.contains("-free")
    val shown = remember(models, query, onlyFree) {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        models.filter { m -> words.all { m.lowercase().contains(it) } && (!onlyFree || isFree(m)) }
            .sortedWith(compareBy<String>({ !isFree(it) }, { it }))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختار الموديل (${models.size})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("دوّر… مثلًا deepseek أو flash") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                )
                if (models.any { isFree(it) }) {
                    FilterChip(selected = onlyFree, onClick = { onlyFree = !onlyFree }, label = { Text("المجاني بس") })
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it }) { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(m) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                m, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (m == current) FontWeight.Bold else FontWeight.Normal,
                                color = if (m == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            if (isFree(m)) {
                                Text("مجاني", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        HorizontalDivider()
                    }
                }
                if (shown.isEmpty()) Text("مفيش موديل بالاسم ده.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("قفل") } },
        dismissButton = { TextButton(onClick = onRefresh) { Text("تحديث القايمة") } },
    )
}

/** Ready-made services for "add a provider" (all speak the OpenAI format). */
private val PROVIDER_TEMPLATES = listOf(
    ProviderConfig("t-deepseek", ProviderType.OPENAI_COMPATIBLE, "DeepSeek", "https://api.deepseek.com/v1", "deepseek-flash",
        keyUrl = "https://platform.deepseek.com/api_keys"),
    ProviderConfig("t-openai", ProviderType.OPENAI_COMPATIBLE, "OpenAI", "https://api.openai.com/v1", "",
        keyUrl = "https://platform.openai.com/api-keys"),
    ProviderConfig("t-mistral", ProviderType.OPENAI_COMPATIBLE, "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest",
        keyUrl = "https://console.mistral.ai/api-keys"),
    ProviderConfig("t-cerebras", ProviderType.OPENAI_COMPATIBLE, "Cerebras", "https://api.cerebras.ai/v1", "",
        keyUrl = "https://cloud.cerebras.ai"),
    ProviderConfig("t-together", ProviderType.OPENAI_COMPATIBLE, "Together", "https://api.together.xyz/v1", "",
        keyUrl = "https://api.together.ai/settings/api-keys"),
    ProviderConfig("t-xai", ProviderType.OPENAI_COMPATIBLE, "xAI Grok", "https://api.x.ai/v1", "",
        keyUrl = "https://console.x.ai"),
)


@Composable
private fun BackupCard(vm: AppViewModel) {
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
private fun GuardCard() {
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
private fun FocusCard() {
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
private fun UpdateCard() {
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


/** Daily Gmail report: on/off, time, try now. */
@Composable
private fun ReportCard(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تقرير Gmail اليومي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(checked = vm.reportOn, onCheckedChange = { vm.setReport(it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    android.app.TimePickerDialog(ctx, { _, h, m -> vm.setReport(true, h, m) }, vm.reportHour, vm.reportMinute, false).show()
                }) { Text("الميعاد: " + String.format(java.util.Locale.US, "%02d:%02d", vm.reportHour, vm.reportMinute)) }
                TextButton(onClick = { vm.reportNow() }) { Text("جرّب دلوقتي") }
            }
        }
    }
}

/** Connect Google Tasks with the phone's Google account (Google's own screen; no password in Nova). */
@Composable
private fun GoogleTasksCard() {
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
private fun GoogleConnectCard(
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
