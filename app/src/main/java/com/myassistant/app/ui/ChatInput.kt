package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer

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
                        when (c.command) {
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
        Row(
            Modifier
                .fillMaxWidth()
                .floating(Lunar.shapes.composer, 22.dp)
                .glass(Lunar.shapes.composer)
                .drawBehind {
                    if (flash.value > 0f) drawRect(Lunar.colors.silver.copy(alpha = 0.10f * flash.value))
                }
                .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box {
                LunarIconButton(onClick = { plus = true }) { Icon(NovaIcons.Add, "الوضع", tint = Lunar.colors.textMuted) }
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
            Box(
                Modifier
                    .size(46.dp)
                    .pressScale(orbSource, 0.9f)
                    .clip(CircleShape)
                    .background(
                        when (orb) {
                            Orb.Send -> Lunar.brush.moon
                            Orb.Stop -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.panelTop)
                            Orb.Voice -> androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(Color(0xFF3A3F58), Lunar.colors.panelTop),
                            )
                        },
                    )
                    .border(0.8.dp, Lunar.colors.rimStrong, CircleShape)
                    .clickable(interactionSource = orbSource, indication = MoonlightIndication, role = androidx.compose.ui.semantics.Role.Button) {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        when { busy -> onStop(); ready -> onSend(); else -> onMic() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.Crossfade(orb, animationSpec = androidx.compose.animation.core.tween(180), label = "orb") { o ->
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        when (o) {
                            Orb.Stop -> {
                                LunarSpinner(size = 40.dp, color = Lunar.colors.nova, strokeWidth = 1.4.dp)
                                Icon(NovaIcons.Stop, "إيقاف", tint = Lunar.colors.text, modifier = Modifier.size(18.dp))
                            }
                            Orb.Send -> Icon(NovaIcons.Send, "إرسال", tint = Lunar.colors.onLight, modifier = Modifier.size(22.dp))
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
            VoiceHalo(listening = listening, level = level, onStop = onStop)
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

/** A small moon with rings: they swell with your voice level, or breathe on their own while Nova speaks. */
@Composable
private fun VoiceHalo(listening: Boolean, level: Float, onStop: () -> Unit) {
    val voice by androidx.compose.animation.core.animateFloatAsState(
        if (listening) level else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 300f), label = "level",
    )
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "halo")
    val breath by t.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "breath",
    )
    val swell = if (listening) voice else breath * 0.55f
    val ring = if (listening) Lunar.colors.accent else Lunar.colors.nova
    androidx.compose.foundation.Canvas(
        Modifier.size(56.dp).clip(CircleShape).clickable(onClick = onStop),
    ) {
        val core = size.minDimension * 0.22f
        for (i in 3 downTo 1) {
            val r = core + (size.minDimension / 2 - core) * (i / 3f) * (0.55f + 0.45f * swell)
            drawCircle(ring.copy(alpha = 0.07f + 0.05f * (3 - i) + 0.12f * swell), r)
        }
        drawCrescent(Lunar.colors.silver, center, core,
            shadow = androidx.compose.ui.geometry.Offset(core * (0.55f + 1.6f * swell), -core * 0.2f), shadowScale = 0.9f)
    }
}

/** Empty chat: Nova's moon, softly lit from one side with a slow sweep of light, and a first question. */
@Composable
internal fun EmptyState(
    modifier: Modifier,
    active: Boolean,
    needsKey: Boolean,
    openSettings: () -> Unit,
) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "empty")
    val glow by t.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(if (active) 1400 else 4200, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "glow",
    )
    val float by t.animateFloat(
        -1f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(5200, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "float",
    )
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.foundation.Canvas(
            Modifier.size(150.dp).graphicsLayer { translationY = float * 5.dp.toPx() },
        ) {
            val r = size.minDimension * 0.30f
            drawCircle(
                androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(Lunar.colors.silver.copy(alpha = 0.10f + 0.08f * glow), Color.Transparent),
                    center, size.minDimension / 2,
                ),
            )
            // The moon, lit from the upper side, with a shadow that turns it into a crescent.
            drawCrescent(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFFE6ECF2), Lunar.colors.silver, Lunar.colors.mist),
                    start = center.copy(x = center.x - r, y = center.y - r), end = center.copy(x = center.x + r, y = center.y + r),
                ),
                center, r,
                shadow = androidx.compose.ui.geometry.Offset(r * 0.46f * (if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1), -r * 0.16f),
            )
            // The unlit part still faintly visible, as on a real crescent night.
            drawCircle(Lunar.colors.silver.copy(alpha = 0.05f), r)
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
