package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.GlassKind
import com.myassistant.app.ui.universe.universeGlass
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

    LunarSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            Text("اختيار الموديل", style = Lunar.type.title, color = Lunar.colors.text)
            Text(
                "اختار مين يرد، أو مين ينفّذ أوامرك على الموبايل.",
                style = Lunar.type.bodyMid,
                color = Lunar.colors.textMuted,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LunarChip(
                    selected = !asDefault, onClick = { asDefault = false },
                    label = { Text("للمحادثة دي") },
                )
                LunarChip(
                    selected = asDefault, onClick = { asDefault = true },
                    label = { Text("دايمًا") },
                )
            }
            Text(
                "أو دوس دوسة طويلة على أي موديل يبقى الافتراضي.",
                style = Lunar.type.bodySmall,
                color = Lunar.colors.textMuted,
            )
            if (providers.isEmpty()) {
                QuietWater("ضيف مزوّد أو فعّل واحد من الإعدادات")
                LunarButton(onClick = {
                    onDismiss()
                    vm.setupSection = "providers"
                    vm.screen = Screen.Settings
                }) { Text("إعداد المزوّدين") }
            } else {
                ModelSection("الردود", providers, sChat, dChat,
                    onDefault = { s.setChatBrain(it); s.sessionChat.value = "" }) { pick(true, it) }
                ModelSection("تنفيذ الأوامر", providers, sAction, dAction,
                    onDefault = { s.setActionBrain(it); s.sessionAction.value = "" }) { pick(false, it) }
            }
            OpenCodeSection(vm, asDefault)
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
        Text("OpenCode (البرمجة)", style = Lunar.type.heading, color = Lunar.colors.text,
            modifier = Modifier.weight(1f))
        Text(
            if (vm.opencodeLoading) "بيحمّل…" else "تحديث",
            style = Lunar.type.label, color = Lunar.colors.accent,
            modifier = Modifier.clip(Lunar.shapes.small).clickable { vm.refreshOpencodeModels() }.padding(6.dp),
        )
    }
    vm.opencodeError?.let { Text(it, style = Lunar.type.micro, color = Lunar.colors.danger) }
    if (models.isEmpty()) {
        Text("دوس تحديث علشان أجيب موديلات OpenCode من Termux.", style = Lunar.type.bodyMid,
            color = Lunar.colors.textMuted)
        return
    }
    if (models.size > 8) {
        LunarField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("دوّر على موديل") }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        )
    }
    val shown = (listOf("") + models).filter { query.isBlank() || it.contains(query.trim(), true) }
        .sortedByDescending { it == current }.take(30)
    shown.forEach { id ->
        val on = id == current
        Row(
            Modifier.padding(vertical = 5.dp).fillMaxWidth().then(
                    if (Themes.universe) Modifier.universeGlass(Lunar.shapes.small,
                        if (on) GlassKind.Frosted else GlassKind.Smoked)
                    else Modifier.clip(Lunar.shapes.small).background(if (on) Lunar.colors.dusk.copy(alpha = 0.32f) else Lunar.colors.panel),
                )
                .border(if (on) 1.dp else 0.8.dp, if (on) Lunar.colors.accent.copy(alpha = 0.55f) else Lunar.colors.rim, Lunar.shapes.small)
                .combinedClickable(onClick = { pick(id) }, onLongClick = { s.setOpencodeModel(id); s.sessionOpencode.value = "" })
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (id.isEmpty()) "اللي OpenCode مختاره" else id.substringAfter('/'),
                    style = Lunar.type.body, color = Lunar.colors.text, maxLines = 2)
                if (id.isNotEmpty()) Text(id.substringBefore('/'), style = Lunar.type.bodySmall,
                    color = Lunar.colors.textMuted, maxLines = 1)
            }
            if (id == default) Text("الافتراضي", style = Lunar.type.bodySmall, color = Lunar.colors.accent)
            if (on) { Spacer(Modifier.size(8.dp)); Text("مختار", style = Lunar.type.label,
                color = Lunar.colors.text) }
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
    SectionHeading(title, Modifier.padding(top = 12.dp))
    providers.forEach { c ->
        val on = (selected.ifEmpty { default }) == c.id
        Row(
            Modifier.padding(vertical = 5.dp).fillMaxWidth().then(
                    if (Themes.universe) Modifier.universeGlass(Lunar.shapes.small,
                        if (on) GlassKind.Frosted else GlassKind.Smoked)
                    else Modifier.clip(Lunar.shapes.small).background(if (on) Lunar.colors.dusk.copy(alpha = 0.32f) else Lunar.colors.panel),
                )
                .border(if (on) 1.dp else 0.8.dp, if (on) Lunar.colors.accent.copy(alpha = 0.55f) else Lunar.colors.rim, Lunar.shapes.small)
                .combinedClickable(onClick = { onPick(c.id) }, onLongClick = { onDefault(c.id) })
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = Lunar.type.body, color = Lunar.colors.text)
                Text(c.model, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, maxLines = 2)
            }
            if (c.id == default) Text("الافتراضي", style = Lunar.type.bodySmall, color = Lunar.colors.accent)
            if (on) { Spacer(Modifier.size(8.dp)); Text("مختار", style = Lunar.type.label,
                color = Lunar.colors.text) }
        }
    }
}
