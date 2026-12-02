package com.myassistant.app.ui

import androidx.compose.foundation.background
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
 * Settings page of one module, drawn from the fields its manifest declares. Values are kept as simple Kotlin
 * values while editing (Boolean, String, list of strings, list of rows) and saved as JSON.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModuleSettingsScreen(vm: AppViewModel) {
    val id = vm.moduleSettingsId ?: run { vm.screen = Screen.Modules; return }
    val m = vm.modules.manifest(id) ?: run { vm.screen = Screen.Modules; return }
    val values = remember(id) {
        mutableStateMapOf<String, Any>().apply { m.settings.forEach { d -> put(d.key, fromJson(d, vm.modules.settingJson(id, d.key))) } }
    }
    var saved by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = { Text(m.name) },
                navigationIcon = { IconButton(onClick = { vm.screen = Screen.Modules }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            m.settings.forEach { d ->
                item(key = d.key) {
                    Field(vm, d, values[d.key], onChange = { values[d.key] = it; saved = false })
                }
            }
            item {
                Button(onClick = {
                    m.settings.forEach { d -> values[d.key]?.let { vm.modules.setSetting(id, d.key, toJson(d, it)) } }
                    saved = true
                }, modifier = Modifier.fillMaxWidth()) { Text("حفظ") }
                if (saved) Text("اتحفظ", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Field(vm: AppViewModel, d: SettingDef, value: Any?, onChange: (Any) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (d.type == "toggle") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                Switch(checked = value == true, onCheckedChange = { onChange(it) })
            }
        } else {
            Text(d.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        if (d.help.isNotBlank()) Text(d.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (d.type) {
            "toggle" -> Unit
            "items" -> ItemsEditor(d, value as? List<*> ?: emptyList<Any>(), onChange)
            "model" -> {
                val models = remember { listOf("auto" to "تلقائي (العقل السريع)") + vm.modules.models() }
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
    list.forEachIndexed { i, row ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            d.fields.forEach { f ->
                Text(f.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                SimpleEditor(f, row[f.key]) { v -> onChange(list.toMutableList().also { it[i] = row + (f.key to v) }) }
            }
            OutlinedButton(onClick = { onChange(list.filterIndexed { j, _ -> j != i }) }) {
                Icon(Icons.Filled.Delete, null); Text("امسح")
            }
        }
    }
    OutlinedButton(onClick = { onChange(list + d.fields.associate { it.key to defaultOf(it) }) }) {
        Icon(Icons.Filled.Add, null); Text("ضيف")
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
