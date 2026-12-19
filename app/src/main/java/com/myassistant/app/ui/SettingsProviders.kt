@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.layout.widthIn

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import com.myassistant.app.ai.ProviderConfig
import com.myassistant.app.ai.ProviderType
import kotlinx.coroutines.launch

// Settings: AI providers (the list, add/edit dialog, model search, and which brain does what).

@Composable
internal fun BrainPicker(title: String, hint: String, selected: String, configs: List<ProviderConfig>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = configs.firstOrNull { it.id == selected }?.let { "${it.name} · ${it.model}" } ?: "بالترتيب العادي"
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Lunar.type.headingSmall)
        }
        Box {
            LunarButton(kind = ButtonKind.Ghost, onClick = { open = true }, modifier = Modifier.widthIn(max = 190.dp)) {
                Text(current, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = Lunar.type.label,
                    modifier = Modifier.weight(1f, fill = false))
                Icon(NovaIcons.ChevronDown, null, Modifier.size(14.dp))
            }
            LunarMenu(expanded = open, onDismissRequest = { open = false }) {
                LunarMenuItem(text = { Text("بالترتيب العادي") }, onClick = { onSelect(""); open = false })
                configs.filter { it.enabled }.forEach { c ->
                    LunarMenuItem(text = { Text("${c.name} · ${c.model}") }, onClick = { onSelect(c.id); open = false })
                }
            }
        }
    }
}

@Composable
internal fun ProviderCard(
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
    LunarCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$position",
                style = Lunar.type.title,
                color = Lunar.colors.accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(config.name.ifBlank { "بدون اسم" }, style = Lunar.type.heading, fontWeight = FontWeight.SemiBold)
                Text(
                    config.model.ifBlank { "—" },
                    style = Lunar.type.bodySmall,
                    color = Lunar.colors.textMuted,
                    maxLines = 2,
                    softWrap = true,
                )
                Spacer(Modifier.size(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (hasKey) NovaIcons.CheckCircle else NovaIcons.Warning, null,
                        tint = if (hasKey) Lunar.colors.success else Lunar.colors.danger,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        if (hasKey) "المفتاح محفوظ" else "محتاج مفتاح",
                        style = Lunar.type.micro,
                        color = if (hasKey) Lunar.colors.success else Lunar.colors.danger,
                    )
                    if (roles.isNotEmpty()) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "بيستخدم في: " + roles.joinToString("، "),
                            style = Lunar.type.micro,
                            color = Lunar.colors.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Column {
                LunarIconButton(onClick = onUp, enabled = canUp, modifier = Modifier.size(32.dp)) {
                    Icon(NovaIcons.ChevronUp, "لفوق")
                }
                LunarIconButton(onClick = onDown, enabled = canDown, modifier = Modifier.size(32.dp)) {
                    Icon(NovaIcons.ChevronDown, "لتحت")
                }
            }
            LunarIconButton(onClick = onEdit) { Icon(NovaIcons.Edit, "تعديل") }
            LunarSwitch(checked = config.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
internal fun ProviderDialog(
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

    LunarDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "مزوّد جديد" else initial.name) },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isNew) {
                    Text("اختار جاهز، أو املا البيانات بنفسك:", style = Lunar.type.label)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PROVIDER_TEMPLATES.forEach { t ->
                            LunarChip(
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
                    LunarField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LunarChip(
                            selected = type == ProviderType.OPENAI_COMPATIBLE,
                            onClick = { type = ProviderType.OPENAI_COMPATIBLE },
                            label = { Text("صيغة OpenAI") },
                        )
                        LunarChip(
                            selected = type == ProviderType.GEMINI,
                            onClick = { type = ProviderType.GEMINI },
                            label = { Text("Gemini") },
                        )
                    }
                    LunarField(
                        baseUrl, { baseUrl = it }, label = { Text("الرابط (Base URL)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                LunarField(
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
                        color = Lunar.colors.accent,
                        textDecoration = TextDecoration.Underline,
                        style = Lunar.type.bodyMid,
                        modifier = Modifier.clickable { runCatching { uri.openUri(url) } },
                    )
                }

                LunarField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("الموديل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        if (loading) {
                            LunarSpinner(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            LunarIconButton(onClick = { if (models.isNotEmpty()) menuOpen = true else loadModels() }) {
                                Icon(NovaIcons.Search, "اختار موديل")
                            }
                        }
                    },
                )
                Text(
                    "دوس على العدسة عشان تدوّر وتختار من كل الموديلات المتاحة لمفتاحك.",
                    style = Lunar.type.micro,
                    color = Lunar.colors.textMuted,
                )
                fetchError?.let { Text(it, color = Lunar.colors.danger, style = Lunar.type.bodySmall) }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    LunarButton(kind = ButtonKind.Quiet, 
                        onClick = {
                            testing = true
                            testResult = null
                            scope.launch { testResult = runCatching { test(current(), key) }.getOrElse { it.message }; testing = false }
                        },
                        enabled = !testing && model.isNotBlank() && baseUrl.startsWith("http"),
                    ) { Text(if (testing) "بيجرّب…" else "جرّب") }
                    if (testing) {
                        Spacer(Modifier.size(10.dp))
                        LunarSpinner(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                testResult?.let {
                    Text(
                        it, style = Lunar.type.bodySmall,
                        color = if (it.startsWith("شغال")) Lunar.colors.success else Lunar.colors.danger,
                    )
                }
                if (onDuplicate != null) {
                    LunarButton(kind = ButtonKind.Ghost, onClick = { onDuplicate(current()) }) { Text("نسخة بموديل تاني (نفس المفتاح)") }
                }
                if (onDelete != null) {
                    LunarButton(kind = ButtonKind.Ghost, onClick = onDelete) { Text("حذف المزوّد", color = Lunar.colors.danger) }
                }
            }
        },
        confirmButton = {
            LunarButton(kind = ButtonKind.Ghost, 
                onClick = { onSave(current(), key.takeIf { it.isNotBlank() }) },
                enabled = name.isNotBlank() && model.isNotBlank() && baseUrl.startsWith("http"),
            ) { Text("حفظ") }
        },
        dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = onDismiss) { Text("إلغاء") } },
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
internal fun ModelSearchDialog(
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
    LunarDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختار الموديل (${models.size})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LunarField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("دوّر… مثلًا deepseek أو flash") },
                    leadingIcon = { Icon(NovaIcons.Search, null) },
                )
                if (models.any { isFree(it) }) {
                    LunarChip(selected = onlyFree, onClick = { onlyFree = !onlyFree }, label = { Text("المجاني بس") })
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it }) { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(m) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                m, modifier = Modifier.weight(1f), style = Lunar.type.bodyMid,
                                fontWeight = if (m == current) FontWeight.Bold else FontWeight.Normal,
                                color = if (m == current) Lunar.colors.accent else Lunar.colors.text,
                            )
                            if (isFree(m)) {
                                Text("مجاني", style = Lunar.type.micro, color = Lunar.colors.success)
                            }
                        }
                        LunarDivider()
                    }
                }
                if (shown.isEmpty()) Text("مفيش موديل بالاسم ده.", style = Lunar.type.bodySmall)
            }
        },
        confirmButton = { LunarButton(kind = ButtonKind.Ghost, onClick = onDismiss) { Text("قفل") } },
        dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = onRefresh) { Text("تحديث القايمة") } },
    )
}

/** Ready-made services for "add a provider" (all speak the OpenAI format). */
internal val PROVIDER_TEMPLATES = listOf(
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
