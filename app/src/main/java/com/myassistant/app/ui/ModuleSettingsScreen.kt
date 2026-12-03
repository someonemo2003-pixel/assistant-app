package com.myassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontWeight
import com.myassistant.app.modules.ModuleManifest.SectionDef
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.myassistant.app.modules.ModuleManifest.SettingDef
import org.json.JSONArray
import org.json.JSONObject

private val DAYS = listOf("sat" to "س", "sun" to "ح", "mon" to "ن", "tue" to "ث", "wed" to "ر", "thu" to "خ", "fri" to "ج")

/**
 * Settings page of one module, drawn from the fields its manifest declares: a status card on top (if the module
 * has one), then its sections as cards that open and close, the rarely used fields under "متقدم". Every change is
 * saved right away. Values are kept as simple Kotlin values while editing and saved as JSON.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModuleSettingsScreen(vm: AppViewModel) {
    val id = vm.moduleSettingsId ?: run { vm.screen = Screen.Modules; return }
    val m = vm.modules.manifest(id) ?: run { vm.screen = Screen.Modules; return }
    val values = remember(id) {
        mutableStateMapOf<String, Any>().apply { m.settings.forEach { d -> put(d.key, fromJson(d, vm.modules.settingJson(id, d.key))) } }
    }
    var savedAt by remember { mutableStateOf(0L) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id, savedAt) {
        if (savedAt > 0) delay(800) // after a pause in typing
        status = vm.modules.status(id)
    }
    fun change(d: SettingDef, v: Any) {
        values[d.key] = v
        vm.modules.setSetting(id, d.key, toJson(d, v))
        savedAt = System.currentTimeMillis()
    }

    val known = m.sections.map { it.id }.toSet()
    val groups = buildList {
        val first = m.sections.firstOrNull()?.id
        if (m.sections.isEmpty()) add(SectionDef("", "", "") to m.settings.filter { !it.advanced })
        m.sections.forEach { sec ->
            add(sec to m.settings.filter { d -> !d.advanced && (d.section == sec.id || (sec.id == first && d.section !in known)) })
        }
        m.settings.filter { it.advanced }.takeIf { it.isNotEmpty() }?.let {
            add(SectionDef("__advanced", "متقدم", "حاجات نادرًا ما هتحتاج تغيّرها.") to it)
        }
    }.filter { it.second.isNotEmpty() }
    val open = remember(id) { mutableStateMapOf<String, Boolean>().apply { groups.firstOrNull()?.let { put(it.first.id, true) } } }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(m.name, maxLines = 1)
                        if (savedAt > 0) Text("اتحفظ ✓", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                },
                navigationIcon = { IconButton(onClick = { vm.screen = Screen.Modules }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            status?.let { st ->
                item(key = "__status") {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        st.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
                            Text(
                                line,
                                style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                                fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
            groups.forEach { (sec, fields) ->
                item(key = "sec_" + sec.id) {
                    val isOpen = open[sec.id] == true || groups.size == 1
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                        if (sec.title.isNotBlank()) {
                            Row(
                                Modifier.fillMaxWidth().clickable { open[sec.id] = !isOpen }.padding(horizontal = 18.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(sec.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    if (sec.help.isNotBlank()) {
                                        Text(sec.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Icon(if (isOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
                            }
                        }
                        if (isOpen) {
                            fields.forEachIndexed { i, d ->
                                if (i > 0 || sec.title.isNotBlank()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                Field(vm, d, values[d.key], onChange = { change(d, it) })
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Field(vm: AppViewModel, d: SettingDef, value: Any?, onChange: (Any) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (d.type == "toggle") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    if (d.help.isNotBlank()) Text(d.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = value == true, onCheckedChange = { onChange(it) })
            }
            return@Column
        }
        Text(d.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        if (d.help.isNotBlank()) Text(d.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (d.type) {
            "items" -> ItemsEditor(d, value as? List<*> ?: emptyList<Any>(), onChange)
            "model" -> {
                val models = remember { listOf("auto" to "تلقائي") + vm.modules.models() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    models.forEach { (v, label) -> FilterChip(selected = (value ?: "auto") == v, onClick = { onChange(v) }, label = { Text(label) }) }
                }
            }
            else -> SimpleEditor(d, value, onChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimpleEditor(d: SettingDef, value: Any?, onChange: (Any) -> Unit) {
    when (d.type) {
        "text", "time" -> OutlinedTextField(
            value = value as? String ?: "", onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { if (d.type == "time") Text("مثلًا 23:00") },
            keyboardOptions = if (d.type == "time") KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            shape = RoundedCornerShape(14.dp),
        )
        "textarea" -> OutlinedTextField(
            value = value as? String ?: "", onValueChange = onChange, minLines = 3, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        "choice" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            d.options.forEach { (v, label) -> FilterChip(selected = value == v, onClick = { onChange(v) }, label = { Text(label) }) }
        }
        "days" -> {
            val sel = (value as? List<*>)?.map { it.toString() }.orEmpty()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DAYS.forEach { (k, label) ->
                    FilterChip(selected = k in sel, onClick = { onChange(if (k in sel) sel - k else sel + k) }, label = { Text(label) })
                }
            }
            Text(if (sel.isEmpty()) "كل الأيام" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        "list" -> {
            val items = (value as? List<*>)?.map { it.toString() }.orEmpty()
            var typed by remember { mutableStateOf("") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEach { t ->
                    InputChip(selected = false, onClick = { onChange(items - t) }, label = { Text(t) },
                        trailingIcon = { Icon(Icons.Filled.Close, "شيل", Modifier.padding(0.dp)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(typed, { typed = it }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text("اكتب واضغط +") }, shape = RoundedCornerShape(14.dp))
                Spacer(Modifier.width(6.dp))
                IconButton(onClick = {
                    val t = typed.trim()
                    if (t.isNotEmpty() && t !in items) onChange(items + t)
                    typed = ""
                }) { Icon(Icons.Filled.Add, "ضيف") }
            }
        }
    }
}

@Composable
private fun ItemsEditor(d: SettingDef, rows: List<*>, onChange: (Any) -> Unit) {
    @Suppress("UNCHECKED_CAST")
    val list = rows.map { (it as? Map<String, Any>).orEmpty() }
    val expanded = remember(d.key) { mutableStateMapOf<Int, Boolean>() }
    var confirmDelete by remember { mutableStateOf(-1) }
    val titleKey = d.itemTitle ?: d.fields.firstOrNull()?.key
    list.forEachIndexed { i, row ->
        val isOpen = expanded[i] == true
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded[i] = !isOpen }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val title = titleKey?.let { row[it]?.toString() }.orEmpty().ifBlank { "جديد — دوس عشان تملاه" }
                val sub = d.fields.filter { it.key != titleKey && (it.type == "text" || it.type == "time" || it.type == "textarea") }
                    .mapNotNull { f -> row[f.key]?.toString()?.takeIf { it.isNotBlank() } }.firstOrNull().orEmpty()
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (sub.isNotBlank() && !isOpen) {
                        Text(sub.replace('\n', ' '), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Icon(if (isOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
            }
            if (isOpen) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.fields.forEach { f ->
                        Text(f.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                        SimpleEditor(f, row[f.key]) { v -> onChange(list.toMutableList().also { it[i] = row + (f.key to v) }) }
                    }
                    TextButton(onClick = {
                        if (confirmDelete == i) {
                            onChange(list.filterIndexed { j, _ -> j != i }); confirmDelete = -1; expanded.clear()
                        } else confirmDelete = i
                    }) {
                        Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(6.dp))
                        Text(if (confirmDelete == i) "متأكد؟ دوس تاني للمسح" else "امسح", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    OutlinedButton(onClick = {
        onChange(list + d.fields.associate { it.key to defaultOf(it) })
        expanded[list.size] = true
    }) {
        Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("ضيف")
    }
}

private fun defaultOf(d: SettingDef): Any = when (d.type) {
    "toggle" -> d.default as? Boolean ?: false
    "list", "days" -> (d.default as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList<String>()
    "items" -> emptyList<Map<String, Any>>()
    else -> d.default?.toString() ?: d.options.firstOrNull()?.first ?: ""
}

/** JSON text → editing value. */
private fun fromJson(d: SettingDef, json: String): Any {
    val v = runCatching { JSONArray("[$json]").get(0) }.getOrNull()
    return when (d.type) {
        "toggle" -> v == true
        "list", "days" -> (v as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: defaultOf(d)
        "items" -> (v as? JSONArray)?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
                d.fields.associate { f ->
                    f.key to when (f.type) {
                        "toggle" -> o.optBoolean(f.key)
                        "list", "days" -> o.optJSONArray(f.key)?.let { x -> (0 until x.length()).map { x.optString(it) } } ?: emptyList<String>()
                        else -> o.optString(f.key, defaultOf(f).toString())
                    }
                }
            }
        } ?: emptyList<Map<String, Any>>()
        else -> (v as? String) ?: if (v == null || v == JSONObject.NULL) defaultOf(d) else v.toString()
    }
}

/** Editing value → JSON text. */
private fun toJson(d: SettingDef, value: Any): String = when (d.type) {
    "toggle" -> (value == true).toString()
    "list", "days" -> JSONArray((value as? List<*>)?.map { it.toString() }.orEmpty()).toString()
    "items" -> JSONArray((value as? List<*>)?.mapNotNull { r ->
        (r as? Map<*, *>)?.let { row ->
            JSONObject().apply {
                d.fields.forEach { f ->
                    val x = row[f.key]
                    put(f.key, if (x is List<*>) JSONArray(x.map { it.toString() }) else x ?: "")
                }
            }
        }
    }.orEmpty()).toString()
    else -> JSONObject.quote(value.toString())
}
