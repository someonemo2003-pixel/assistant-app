package com.myassistant.app.ui.chat.lunar

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.SpaceMark
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind

// The bottom of the chat: input bar, mode, slash suggestions, voice bar, and the empty state.

/** While the message starts with "/", shows the matching commands; a tap opens that page. */
@Composable
internal fun SlashSuggestions(input: String, onPick: (String) -> Unit) {
    val list = SlashCommands.matching(input)
    if (list.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .floating(Lunar.shapes.panel)
            .glass(Lunar.shapes.panel)
            .heightIn(max = 300.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(vertical = 6.dp),
    ) {
        list.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(c.command) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(Lunar.shapes.small).background(Lunar.colors.panelTop),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (Themes.universe) when (c.command) {
                            "/update" -> SpaceMark.Comet
                            "/telegram" -> SpaceMark.Shield
                            "/health" -> SpaceMark.Pulse
                            "/bank" -> SpaceMark.Bank
                            "/tasks" -> SpaceMark.Check
                            "/modules" -> SpaceMark.Satellite
                            "/models" -> SpaceMark.Planet
                            "/providers" -> SpaceMark.Flash
                            "/backup" -> SpaceMark.Download
                            else -> SpaceMark.Console
                        }.vector else when (c.command) {
                            "/blockapps" -> NovaIcons.Lock
                            "/update" -> NovaIcons.Refresh
                            "/extension" -> NovaIcons.Globe
                            "/modules" -> NovaIcons.Orbit
                            "/tasks" -> NovaIcons.CheckCircle
                            "/web" -> NovaIcons.Search
                            "/providers" -> NovaIcons.Settings
                            "/models" -> NovaIcons.Refresh
                            else -> NovaIcons.Edit
                        },
                        null, tint = Lunar.colors.accent, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.title, style = Lunar.type.body, color = Lunar.colors.text, maxLines = 1)
                    // Commands are Latin: keep them left-to-right so "/" stays in front and never wraps.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            c.command,
                            style = Lunar.type.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                            color = Lunar.colors.textMuted, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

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
            leadingIcon = { Icon(NovaIcons.Moon, null, modifier = Modifier.size(13.dp), tint = Lunar.colors.nova) },
            trailingIcon = { Icon(NovaIcons.Close, "رجوع للتلقائي", modifier = Modifier.size(15.dp)) },
        )
    }
}

/** What the orb at the end of the composer does right now. */
private enum class Orb { Stop, Send, Voice }

/**
 * The floating composer, Nova's signature: a glass capsule lit from above that hovers over the chat.
 * It grows upward as you type; its orb turns from voice to a silver send moon, and to a stop ring while Nova works.
 */
@Composable
internal fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    listening: Boolean,
    level: Float,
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
    // A soft flash of moonlight along the rim each time a message leaves.
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(sendFlashKey) {
        if (sendFlashKey > 0) { flash.snapTo(1f); flash.animateTo(0f, androidx.compose.animation.core.tween(700)) }
    }
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
    ) {
        // A pool of moonlight on the "ground" under the composer.
        Box(Modifier.matchParentSize().drawBehind {
            val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height + 4.dp.toPx())
            withTransform({ scale(1f, 0.16f, c) }) {
                drawCircle(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(Lunar.colors.silver.copy(alpha = 0.13f), Color.Transparent), c, size.width * 0.42f,
                    ),
                    size.width * 0.42f, c,
                )
            }
        })
        // The glass sits behind the row instead of clipping it, so the send moon can rise past the capsule's edge.
        Box(
            Modifier
                .matchParentSize()
                .floating(Lunar.shapes.composer, 22.dp)
                .glass(Lunar.shapes.composer)
                .drawBehind {
                    if (flash.value > 0f) drawRect(Lunar.colors.silver.copy(alpha = 0.10f * flash.value))
                },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box {
                Box(
                    Modifier.size(44.dp).padding(2.dp).clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Brush.radialGradient(
                            listOf(Lunar.colors.silver.copy(alpha = 0.13f), Lunar.colors.navy.copy(alpha = 0.25f)),
                        ))
                        .border(0.8.dp, Lunar.brush.rim, CircleShape),
                ) {
                    LunarIconButton(onClick = { plus = true }, size = 40.dp) { Icon(NovaIcons.Add, "الوضع", tint = Lunar.colors.silver) }
                }
                LunarMenu(expanded = plus, onDismissRequest = { plus = false }) {
                    LunarMenuItem(
                        text = {
                            Column {
                                Text("ضيف ملف")
                                Text("صورة، PDF، Word، Excel، نص…", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
                            }
                        },
                        leadingIcon = { Icon(NovaIcons.Attach, null) },
                        onClick = { plus = false; pick.launch(arrayOf("*/*")) },
                    )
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
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text("اسأل Nova", style = Lunar.type.body, color = Lunar.colors.textFaint, maxLines = 1)
                androidx.compose.foundation.text.BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اكتب رسالة" },
                    textStyle = Lunar.type.body.copy(color = Lunar.colors.text),
                    maxLines = 5,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Lunar.colors.accent),
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = !busy && !ready,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(),
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally(),
            ) {
                Row {
                    // Quick actions (instead of typing /commands).
                    Box {
                        var quick by remember { mutableStateOf(false) }
                        LunarIconButton(onClick = { quick = true }) { Icon(NovaIcons.Spark, "اختصارات سريعة", tint = Lunar.colors.textMuted) }
                        LunarMenu(expanded = quick, onDismissRequest = { quick = false }) {
                            QUICK_ACTIONS.forEach { q ->
                                LunarMenuItem(
                                    text = { Text(q.label) },
                                    leadingIcon = { Text(q.emoji) },
                                    onClick = { quick = false; if (q.id == "strict") strict = true else vm.quick(q) },
                                )
                            }
                        }
                    }
                    LunarIconButton(onClick = onMic) {
                        Icon(if (listening || speaking) NovaIcons.Close else NovaIcons.Mic, "اتكلم مع Nova",
                            tint = if (listening || speaking) Lunar.colors.nova else Lunar.colors.textMuted)
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
            val orb = when { busy -> Orb.Stop; ready -> Orb.Send; else -> Orb.Voice }
            val orbSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            // The orb: a small lit moon. Silver to send; a darker moon with lavender light for voice or while working.
            // It measures as 44dp but draws at 56dp, so it rises a little past the capsule.
            Box(
                Modifier
                    .layout { m, c ->
                        val p = m.measure(c)
                        val lift = 6.dp.roundToPx()
                        layout(p.width, p.height - 2 * lift) { p.place(0, -lift) }
                    }
                    .size(56.dp)
                    .pressScale(orbSource, 0.92f)
                    .drawBehind {
                        if (orb == Orb.Send) drawCircle(
                            androidx.compose.ui.graphics.Brush.radialGradient(
                                listOf(Lunar.colors.nova.copy(alpha = 0.30f), Color.Transparent), center, size.minDimension * 0.75f,
                            ),
                            size.minDimension * 0.75f,
                        )
                    }
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(
                        when (orb) {
                            Orb.Send -> androidx.compose.ui.graphics.Brush.radialGradient(
                                0f to Color(0xFFF6F8FB), 0.26f to Color(0xFFD3DBE4), 0.62f to Color(0xFF9AA9BB), 1f to Color(0xFF4E5F76),
                                center = androidx.compose.ui.geometry.Offset(16.dp.value * density, 14.dp.value * density),
                                radius = 46.dp.value * density,
                            )
                            else -> androidx.compose.ui.graphics.Brush.radialGradient(
                                0f to Color(0xFF4A4F6C), 0.5f to Color(0xFF2A3550), 1f to Color(0xFF141C2C),
                                center = androidx.compose.ui.geometry.Offset(16.dp.value * density, 14.dp.value * density),
                                radius = 46.dp.value * density,
                            )
                        },
                    )
                    .drawBehind {
                        // Shade toward the lower edge, so it reads as a sphere and not a disc.
                        drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(
                            0f to Color.Transparent, 0.7f to Color.Transparent, 1f to Lunar.colors.obsidian.copy(alpha = 0.35f),
                            center = center - androidx.compose.ui.geometry.Offset(size.width * 0.12f, size.height * 0.14f),
                            radius = size.minDimension * 0.62f,
                        ))
                    }
                    .border(0.8.dp, if (orb == Orb.Send) Color.White.copy(alpha = 0.35f) else Lunar.colors.veil.copy(alpha = 0.45f), CircleShape)
                    .clickable(interactionSource = orbSource, indication = MoonlightIndication, role = androidx.compose.ui.semantics.Role.Button) {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        when { busy -> onStop(); ready -> onSend(); else -> onMic() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.Crossfade(orb, animationSpec = androidx.compose.animation.core.tween(180), label = "orb") { o ->
                    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                        when (o) {
                            Orb.Stop -> {
                                LunarSpinner(size = 42.dp, color = Lunar.colors.nova, strokeWidth = 1.4.dp)
                                Icon(NovaIcons.Stop, "إيقاف", tint = Lunar.colors.text, modifier = Modifier.size(18.dp))
                            }
                            Orb.Send -> Icon(NovaIcons.Send, "إرسال", tint = Lunar.colors.navy, modifier = Modifier.size(22.dp))
                            Orb.Voice -> Icon(NovaIcons.Voice, "محادثة صوتية", tint = Lunar.colors.nova, modifier = Modifier.size(22.dp))
                        }
                    }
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
                .floating(Lunar.shapes.panel)
                .glass(Lunar.shapes.panel)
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

/** Nova's orb in the voice panel: its light follows your voice while it listens, and pulses with each word it speaks. */
@Composable
internal fun VoiceHalo(listening: Boolean, level: Float, beat: Int, onStop: () -> Unit) {
    val currentLevel by androidx.compose.runtime.rememberUpdatedState(level)
    Box(
        Modifier.size(56.dp).clip(CircleShape).clickable(onClick = onStop),
        contentAlignment = Alignment.Center,
    ) {
        NovaOrb(
            state = if (listening) OrbState.Listening else OrbState.Speaking,
            size = 30.dp, level = { currentLevel }, beat = beat,
        )
    }
}

/** Empty chat: Nova's orb floating in the sky, and a first question. */
@Composable
internal fun EmptyState(
    modifier: Modifier,
    active: Boolean,
    needsKey: Boolean,
    openSettings: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
            NovaOrb(state = if (active) OrbState.Thinking else OrbState.Idle, size = 84.dp)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "نبدأ منين؟",
            style = Lunar.type.display,
            color = Lunar.colors.text,
            textAlign = TextAlign.Center,
        )
        if (needsKey) {
            Spacer(Modifier.height(20.dp))
            LunarButton(kind = ButtonKind.Quiet, onClick = openSettings) { Text("حط مفتاح API الأول") }
        }
    }
}

/** Above the input while answering a message: whose message and its first words, with ✕ to stop replying. */
@Composable
internal fun ReplyBar(q: com.myassistant.app.core.ReplyQuote.Quote, onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .glass(Lunar.shapes.card)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NovaIcons.Reply, null, tint = Lunar.colors.accent, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(if (q.fromNova) "بترد على نوفا" else "بترد على رسالتك", style = Lunar.type.label,
                color = Lunar.colors.accent)
            Text(com.myassistant.app.core.ReplyQuote.snippet(q.text, 90), style = Lunar.type.bodySmall,
                color = Lunar.colors.textMuted, maxLines = 1)
        }
        LunarIconButton(onClick = onClose, size = 36.dp) { Icon(NovaIcons.Close, "متردش", modifier = Modifier.size(18.dp)) }
    }
}
