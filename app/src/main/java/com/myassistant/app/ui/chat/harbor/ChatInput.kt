package com.myassistant.app.ui.chat.harbor

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.chat.lunar.VoiceHalo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind

// The bottom of the chat: input bar, mode, slash suggestions, and voice bar.
/** Shows the chosen mode when it isn't automatic; tap to go back to automatic. */
@Composable
internal fun ModeBadge(vm: AppViewModel) {
    val mode by vm.settings.chatMode.collectAsState()
    if (mode == com.myassistant.app.agent.ChatMode.AUTO) return
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
        LunarChip(
            selected = true,
            onClick = { vm.settings.setChatMode(com.myassistant.app.agent.ChatMode.AUTO) },
            label = { Text("الوضع: ${mode.label}") },
            leadingIcon = { Icon(NovaIcons.Moon, null, modifier = Modifier.size(13.dp), tint = Lunar.colors.onLight) },
            trailingIcon = { Icon(NovaIcons.Close, "رجوع للتلقائي", modifier = Modifier.size(15.dp)) },
        )
    }
}

/** Primary action at the end of the composer. */
private enum class ComposerAction { Stop, Send, Voice }

/** Writing desk. Keep the draft full-width and all actions within thumb reach. */
@Composable
internal fun InputBar(
    value: String,
    focus: androidx.compose.ui.focus.FocusRequester,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    listening: Boolean,
    speaking: Boolean,
    onSend: () -> Unit,
    sendFlashKey: Int,
    onStop: () -> Unit,
    onMic: () -> Unit,
    vm: AppViewModel,
    hasFiles: Boolean = false,
) {
    var plus by remember { mutableStateOf(false) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) vm.attach(uris) }
    val ready = value.isNotBlank() || hasFiles
    var strict by remember { mutableStateOf(false) }
    if (strict) StrictModeDialog { strict = false }
    val mode by vm.settings.chatMode.collectAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(sendFlashKey) {
        if (sendFlashKey > 0) { flash.snapTo(1f); flash.animateTo(0f, androidx.compose.animation.core.tween(600)) }
    }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val density = androidx.compose.ui.platform.LocalDensity.current
    val short = with(density) { window.height.toDp() < 500.dp }
    val showLabel = with(density) { window.width.toDp() >= (if (ready) 380.dp else 350.dp) && fontScale < 1.4f }
    val action = when { busy -> ComposerAction.Stop; ready -> ComposerAction.Send; else -> ComposerAction.Voice }
    Column(Modifier.fillMaxWidth().background(Lunar.colors.sky)
        .navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 6.dp)
        .clip(Lunar.shapes.composer).background(Lunar.colors.panel)
        .border(1.dp, Lunar.colors.line, Lunar.shapes.composer)
        .drawBehind {
            if (flash.value > 0f) drawRect(Lunar.colors.nova.copy(alpha = .09f * flash.value))
        }.padding(horizontal = 8.dp, vertical = 6.dp)) {
        androidx.compose.foundation.text.BasicTextField(
            value = value, onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "اكتب رسالة" },
            textStyle = Lunar.type.body.copy(color = Lunar.colors.text),
            maxLines = if (short) 2 else 5,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Lunar.colors.nova),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(if (hasFiles) "تحب أعمل إيه بالملف؟" else "إيه اللي في بالك؟",
                        style = Lunar.type.body, color = Lunar.colors.textMuted, maxLines = 1)
                    field()
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                LunarIconButton(onClick = { plus = true }, size = 48.dp) {
                    Icon(NovaIcons.Add, "الوضع والمزيد", tint = Lunar.colors.accent)
                }
                LunarMenu(expanded = plus, onDismissRequest = { plus = false }) {
                    LunarMenuItem(
                        text = {
                            Column {
                                Text("الوضع الحازم")
                                Text("مكالمات وواتساب وتليجرام بس لمدة تختارها", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
                            }
                        },
                        leadingIcon = { Icon(NovaIcons.Lock, null) },
                        onClick = { plus = false; strict = true },
                    )
                    LunarDivider(Modifier.padding(vertical = 4.dp))
                    com.myassistant.app.agent.ChatMode.entries.forEach { m ->
                        LunarMenuItem(
                            text = {
                                Column {
                                    Text(m.label)
                                    Text(m.hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
                                }
                            },
                            trailingIcon = { if (m == mode) Icon(NovaIcons.Check, null, tint = Lunar.colors.accent) },
                            onClick = { vm.settings.setChatMode(m); plus = false },
                        )
                    }
                }
            }
            LunarIconButton(onClick = { pick.launch(arrayOf("*/*")) }, size = 48.dp) {
                Icon(NovaIcons.Attach, "إرفاق ملف", tint = Lunar.colors.textMuted)
            }
            if (!busy) Box {
                var quick by remember { mutableStateOf(false) }
                LunarIconButton(onClick = { quick = true }, size = 48.dp) {
                    Icon(NovaIcons.Spark, "اختصارات سريعة", tint = Lunar.colors.nova)
                }
                LunarMenu(expanded = quick, onDismissRequest = { quick = false }) {
                    QUICK_ACTIONS.forEach { q ->
                        LunarMenuItem(
                            text = { Text(q.label) },
                            leadingIcon = { Icon(when (q.id) {
                                "strict" -> NovaIcons.Lock
                                "update" -> NovaIcons.Refresh
                                "telegram" -> NovaIcons.Shield
                                "health" -> NovaIcons.Dawn
                                else -> NovaIcons.Spark
                            }, null) },
                            onClick = { quick = false; if (q.id == "strict") strict = true else vm.quick(q) },
                        )
                    }
                }
            }
            if (ready && !busy) LunarIconButton(onClick = onMic, size = 48.dp) {
                if (listening || speaking) Icon(NovaIcons.Close, "إيقاف الصوت", tint = Lunar.colors.danger)
                else Icon(NovaIcons.Mic, "اتكلّم", tint = Lunar.colors.accent)
            }
            Spacer(Modifier.weight(1f))
            val cancelVoice = action == ComposerAction.Voice && (listening || speaking)
            val label = when (action) {
                ComposerAction.Stop -> "إيقاف"
                ComposerAction.Send -> "ابعت"
                ComposerAction.Voice -> if (cancelVoice) "إيقاف الصوت" else "اتكلّم"
            }
            val glyph = when (action) {
                ComposerAction.Stop -> NovaIcons.Stop
                ComposerAction.Send -> NovaIcons.Send
                ComposerAction.Voice -> if (cancelVoice) NovaIcons.Close else NovaIcons.Voice
            }
            LunarButton(
                kind = if (busy || cancelVoice) ButtonKind.Danger else ButtonKind.Primary,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                onClick = {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    when (action) {
                        ComposerAction.Stop -> onStop()
                        ComposerAction.Send -> onSend()
                        ComposerAction.Voice -> onMic()
                    }
                },
            ) {
                Icon(glyph, if (showLabel) null else label, modifier = Modifier.size(22.dp))
                if (showLabel) {
                    Spacer(Modifier.size(7.dp))
                    Text(label, maxLines = 1)
                }
            }
        }
    }
}

/**
 * The voice halo, above the composer while Nova listens or talks: rings of moonlight that follow your voice
 * (or breathe slowly while Nova speaks), with your words as they're heard. Tap the halo to stop.
 */
@Composable
internal fun VoiceBar(
    listening: Boolean,
    partial: String,
    level: Float,
    speaking: Boolean,
    voiceMode: Boolean,
    onStop: () -> Unit,
    beat: Int = 0,
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = listening || speaking,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(Lunar.shapes.panel)
                .background(Lunar.colors.panelHigh)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VoiceHalo(listening = listening, level = level, beat = beat, onStop = onStop)
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (listening) "بسمعك…" else "بيتكلم…" + if (voiceMode) " (وبعدها هسمعك تاني)" else "",
                    style = Lunar.type.label,
                    color = Lunar.colors.nova,
                )
                if (listening && partial.isNotEmpty()) {
                    Text(partial, style = Lunar.type.body, color = Lunar.colors.text, maxLines = 3,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
            LunarIconButton(onClick = onStop) { Icon(NovaIcons.Close, "إيقاف", tint = Lunar.colors.textMuted) }
        }
    }
}
