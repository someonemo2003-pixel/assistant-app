package com.myassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

// The model menu (tap the model name in the top bar).

/**
 * Model menu: who answers (chat) and who runs phone actions. By default a pick applies to this chat only;
 * "خليه الافتراضي" saves it for every chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelPicker(vm: AppViewModel, providers: List<com.myassistant.app.ai.ProviderConfig>, onDismiss: () -> Unit) {
    val s = vm.settings
    val sChat by s.sessionChat.collectAsState()
    val sAction by s.sessionAction.collectAsState()
    val dChat by s.chatBrain.collectAsState()
    val dAction by s.actionBrain.collectAsState()
    var asDefault by remember { mutableStateOf(false) }

    fun pick(chat: Boolean, id: String) {
        if (asDefault) {
            if (chat) { s.setChatBrain(id); s.sessionChat.value = "" } else { s.setActionBrain(id); s.sessionAction.value = "" }
        } else {
            if (chat) s.sessionChat.value = id else s.sessionAction.value = id
        }
    }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            Text("اختيار الموديل", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "اختار مين يرد، أو مين ينفّذ أوامرك على الموبايل.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(
                    selected = !asDefault, onClick = { asDefault = false },
                    label = { Text("للمحادثة دي بس") },
                )
                androidx.compose.material3.FilterChip(
                    selected = asDefault, onClick = { asDefault = true },
                    label = { Text("الافتراضي دايمًا") },
                )
            }
            Text(
                "أو دوس دوسة طويلة على أي موديل يبقى الافتراضي.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ModelSection("يرد عليا", providers, sChat, dChat, onDefault = { s.setChatBrain(it); s.sessionChat.value = "" }) { pick(true, it) }
            ModelSection("ينفّذ الأوامر على الموبايل", providers, sAction, dAction,
                onDefault = { s.setActionBrain(it); s.sessionAction.value = "" }) { pick(false, it) }
            OpenCodeSection(vm, asDefault)
            if (providers.isEmpty()) Text("مفيش مزوّدين جاهزين. قول لـ Nova: عايز أضيف مزوّد.", color = MaterialTheme.colorScheme.error)
        }
    }
}

/** OpenCode's models (the coding agent in Termux): pick one for this chat or as the default. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun OpenCodeSection(vm: AppViewModel, asDefault: Boolean) {
    val s = vm.settings
    val models by s.opencodeModels.collectAsState()
    val session by s.sessionOpencode.collectAsState()
    val default by s.opencodeModel.collectAsState()
    var query by remember { mutableStateOf("") }
    val current = session.ifEmpty { default }
    fun pick(id: String) { if (asDefault) { s.setOpencodeModel(id); s.sessionOpencode.value = "" } else s.sessionOpencode.value = id }

    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("OpenCode (البرمجة)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f))
        Text(
            if (vm.opencodeLoading) "بيحمّل…" else "تحديث",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.refreshOpencodeModels() }.padding(6.dp),
        )
    }
    vm.opencodeError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
    if (models.isEmpty()) {
        Text("دوس تحديث علشان أجيب موديلات OpenCode من Termux.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (models.size > 8) {
        androidx.compose.material3.OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("دوّر على موديل") }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        )
    }
    val shown = (listOf("") + models).filter { query.isBlank() || it.contains(query.trim(), true) }
        .sortedByDescending { it == current }.take(30)
    shown.forEach { id ->
        val on = id == current
        Row(
            Modifier.padding(vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .combinedClickable(onClick = { pick(id) }, onLongClick = { s.setOpencodeModel(id); s.sessionOpencode.value = "" })
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (id.isEmpty()) "اللي OpenCode مختاره" else id.substringAfter('/'),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                if (id.isNotEmpty()) Text(id.substringBefore('/'), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (id == default) Text("الافتراضي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (on) { Spacer(Modifier.size(8.dp)); Text("مختار", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ModelSection(
    title: String,
    providers: List<com.myassistant.app.ai.ProviderConfig>,
    selected: String,
    default: String,
    onDefault: (String) -> Unit,
    onPick: (String) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
    providers.forEach { c ->
        val on = (selected.ifEmpty { default }) == c.id
        Row(
            Modifier.padding(vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .combinedClickable(onClick = { onPick(c.id) }, onLongClick = { onDefault(c.id) })
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(c.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            if (c.id == default) Text("الافتراضي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (on) { Spacer(Modifier.size(8.dp)); Text("مختار", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
    }
}
