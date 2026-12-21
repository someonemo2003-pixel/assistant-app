@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*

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
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = Lunar.type.headingSmall)
        if (hint.isNotBlank()) Text(hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
        Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            LunarButton(kind = ButtonKind.Soft, onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(current, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = Lunar.type.label, color = Lunar.colors.accent, modifier = Modifier.weight(1f))
                Icon(NovaIcons.ChevronDown, null, Modifier.size(16.dp))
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
    LunarCard(Modifier.fillMaxWidth(), onClick = onEdit) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconWell(size = 36.dp) { Text(position.toString(), style = Lunar.type.headingSmall, color = Lunar.colors.nova) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(config.name.ifBlank { "بدون اسم" }, style = Lunar.type.heading)
                Text(config.model.ifBlank { "—" }, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!config.trusted) Text("للتجربة بس", style = Lunar.type.label, color = Lunar.colors.accent)
                if (roles.isNotEmpty()) Text(roles.joinToString(" · "), style = Lunar.type.label, color = Lunar.colors.accent)
            }
            LunarSwitch(checked = config.enabled, onCheckedChange = onToggle)
        }
        LunarDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (hasKey) "المفتاح محفوظ" else "محتاج مفتاح", Modifier.weight(1f).padding(start = 8.dp),
                style = Lunar.type.micro, color = if (hasKey) Lunar.colors.success else Lunar.colors.danger)
            LunarIconButton(onClick = onEdit) { Icon(NovaIcons.Edit, "تعديل", Modifier.size(19.dp)) }
            LunarIconButton(onClick = onUp, enabled = canUp) { Icon(NovaIcons.ChevronUp, "لفوق") }
            LunarIconButton(onClick = onDown, enabled = canDown) { Icon(NovaIcons.ChevronDown, "لتحت") }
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
    test: suspend (ProviderConfig, String?, String) -> String,
    onDuplicate: ((ProviderConfig) -> Unit)? = null,
) {
    var name by remember { mutableStateOf(initial.name) }
    var type by remember { mutableStateOf(initial.type) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    val cloudflare = initial.id == "cloudflare"
    var account by remember { mutableStateOf(initial.baseUrl.substringAfter("/accounts/", "").substringBefore('/')) }
    var trusted by remember { mutableStateOf(initial.trusted) }
    var question by remember { mutableStateOf("") }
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

    val validUrl = baseUrl.trim().startsWith("https://") && baseUrl.trim().length > 8
    val savedKey = hasKey && initial.baseUrl == baseUrl.trim()
    fun current() = initial.copy(name = name.trim(), type = type, baseUrl = baseUrl.trim(), model = model.trim(),
        keyUrl = keyUrl, trusted = trusted, enabled = trusted && (initial.enabled || !initial.trusted))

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
                                    if (baseUrl != t.baseUrl) key = ""
                                    trusted = com.myassistant.app.ai.ProviderPresets.defaults.any { it.trusted && it.baseUrl == t.baseUrl }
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
                        baseUrl, {
                            baseUrl = it
                            trusted = false
                            key = ""
                            keyUrl = null
                            models = emptyList()
                            testResult = null
                        }, label = { Text("الرابط (Base URL)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (cloudflare) {
                    LunarField(account, {
                        account = it.trim()
                        baseUrl = com.myassistant.app.ai.ProviderPresets.cloudflareUrl(account)
                        models = emptyList()
                        testResult = null
                    }, label = { Text("رقم حساب Cloudflare · Account ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (!validUrl) Text("رقم الحساب ٣٢ حرف ورقم من لوحة Cloudflare.", style = Lunar.type.micro)
                }
                if (!initial.builtIn || initial.id in com.myassistant.app.ai.ProviderPresets.needsApproval) {
                    LunarChip(selected = trusted, onClick = { trusted = !trusted }, label = { Text("أثق في المزوّد ده") })
                    Text(if (trusted) "ممكن يستقبل سياق المحادثة والملفات والأدوات."
                        else "للتجربة بس. هنرسل السؤال اللي تكتبه هنا من غير محادثات أو ذاكرة أو أدوات.", style = Lunar.type.bodySmall)
                    if (!trusted) LunarField(question, { question = it }, label = { Text("سؤال عام للتجربة من غير معلومات شخصية") },
                        modifier = Modifier.fillMaxWidth())
                }

                LunarField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("مفتاح الـ API") },
                    placeholder = { Text(if (savedKey) "محفوظ — اكتب جديد لتغييره" else "الصق المفتاح هنا") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                keyUrl?.let { url ->
                    Text(
                        "هات مفتاح من هنا ",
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
                            LunarIconButton(enabled = validUrl && !testing, onClick = { if (models.isNotEmpty()) menuOpen = true else loadModels() }) {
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
                            scope.launch { testResult = runCatching { test(current(), key, if (trusted) "" else question) }.getOrElse { it.message }; testing = false }
                        },
                        enabled = !testing && model.isNotBlank() && validUrl && (trusted || question.isNotBlank()),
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
                if (onDuplicate != null && validUrl && baseUrl == initial.baseUrl) {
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
                enabled = !testing && name.isNotBlank() && model.isNotBlank() && validUrl,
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
    ProviderConfig("t-mistral", ProviderType.OPENAI_COMPATIBLE, "Mistral", "https://api.mistral.ai/openai/v1", "mistral-small-latest",
        keyUrl = "https://console.mistral.ai/api-keys"),
    ProviderConfig("t-cerebras", ProviderType.OPENAI_COMPATIBLE, "Cerebras", "https://api.cerebras.ai/v1", "",
        keyUrl = "https://cloud.cerebras.ai"),
    ProviderConfig("t-together", ProviderType.OPENAI_COMPATIBLE, "Together", "https://api.together.xyz/v1", "",
        keyUrl = "https://api.together.ai/settings/api-keys"),
    ProviderConfig("t-xai", ProviderType.OPENAI_COMPATIBLE, "xAI Grok", "https://api.x.ai/v1", "",
        keyUrl = "https://console.x.ai"),
)
