package com.myassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** "/modules": Nova's add-ons — on/off, version, rollback, and a manual update check. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModulesScreen(vm: AppViewModel) {
    val list by vm.modules.list.collectAsState()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun check() {
        if (checking) return
        checking = true
        status = null
        scope.launch {
            val r = vm.moduleUpdater.check()
            status = when {
                r.error != null -> "ما قدرتش أشيك: ${r.error}"
                r.updated.isEmpty() && r.removed.isEmpty() -> "كل القطع آخر نسخة"
                else -> "اتحدّث: " + (r.updated + r.removed.map { "شيلت $it" }).joinToString("، ")
            }
            checking = false
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        // Transparent container → no content color of its own; set it so text is light in the dark theme.
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = { Text("القطع") },
                navigationIcon = { IconButton(onClick = { vm.screen = Screen.Chat }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                actions = { IconButton(onClick = { check() }) { Icon(Icons.Filled.Refresh, "شيك على تحديثات") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 4.dp)) }
                Text(
                    "القطع بتتحدّث لوحدها من غير تحديث للتطبيق. كل قطعة متوقّعة، ومش بتعمل غير اللي مسموحلها بيه.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list.isEmpty()) item {
                Text("مفيش قطع لسه. دوس على زرار التحديث فوق.", modifier = Modifier.padding(top = 24.dp))
            }
            items(list, key = { it.manifest.id }) { m ->
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.manifest.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text("نسخة ${m.manifest.version}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = m.enabled, onCheckedChange = { vm.modules.setEnabled(m.manifest.id, it) })
                    }
                    if (m.manifest.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(m.manifest.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                    val perms = m.manifest.permissions.map {
                        when {
                            it == "net" -> "النت"; it == "notify" -> "الإشعارات"; it == "ai" -> "العقل"
                            it == "storage" -> "حفظ بيانات"; it == "memory" -> "الذاكرة"
                            it == "reply" -> "الرد على الرسايل"; it == "messages" -> "قراية الرسايل"; it == "status" -> "حالتك (التقويم والمكان والصلاة)"; it == "browser" -> "المتصفح Edge (التابات والصفحات والتحكم)"; it == "strict" -> "الوضع الحازم (قفل الموبايل لمدة)"
                            else -> "أداة " + it.removePrefix("tools:")
                        }
                    }
                    if (perms.isNotEmpty()) {
                        Text("بتستخدم: " + perms.joinToString("، "), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                    m.error?.let { Text("فيها مشكلة: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
                    if ((m.manifest.settings.isNotEmpty() || m.manifest.statusFunction != null) && m.enabled) {
                        TextButton(onClick = { vm.moduleSettingsId = m.manifest.id; vm.screen = Screen.ModuleSettings }) { Text("الإعدادات") }
                    }
                    if (m.canRollBack) {
                        TextButton(onClick = {
                            status = if (vm.moduleUpdater.rollback(m.manifest.id)) "رجعت ${m.manifest.name} للنسخة اللي قبلها" else "مفيش نسخة قديمة"
                        }) { Text("رجّعها للنسخة القديمة") }
                    }
                }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
