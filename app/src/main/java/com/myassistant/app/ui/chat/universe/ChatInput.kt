package com.myassistant.app.ui.chat.universe

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.GlassKind
import com.myassistant.app.ui.universe.UniverseScene
import com.myassistant.app.ui.universe.occupies
import com.myassistant.app.ui.universe.universeGlass
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** What the round key at the end of the composer does right now. */
private enum class Key { Stop, Send, Voice }

/**
 * The composer: a floating slab of matte smoked glass with soft bevels and a little visible thickness. It grows with
 * multiline text and rides up with the keyboard; on a cold launch it settles into place as the sky fades in (it can be
 * used at once). Every action of the chat is here: the + menu (files, strict mode, chat modes), quick actions, voice,
 * send, and stop while Nova works.
 */
@Composable
internal fun InputBar(
    value: String,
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
    // A soft pearl light along the slab each time a message leaves.
    val flash = remember { Animatable(0f) }
    LaunchedEffect(sendFlashKey) {
        if (sendFlashKey > 0) { flash.snapTo(1f); flash.animateTo(0f, tween(650)) }
    }
    val shape = Lunar.shapes.composer
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)
            .graphicsLayer {
                // The launch intro: the composer settles from a little lower (read here, not in composition).
                val i = if (UniverseScene.intro < 1f) { UniverseScene.frame.longValue; UniverseScene.intro } else 1f
                translationY = (1f - i) * (1f - i) * 28.dp.toPx()
                alpha = 0.4f + 0.6f * i
            },
    ) {
        // Thickness: the slab's lower edge, a shade darker, just under the glass; and a soft contact shadow.
        Box(Modifier.matchParentSize().drawBehind {
            val r = 22.dp.toPx()
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(0f, 4.dp.toPx()), size, CornerRadius(r))
            drawRoundRect(Color(0xFF15171B), Offset(0f, 2.dp.toPx()), size, CornerRadius(r))
        })
        Box(
            Modifier.matchParentSize()
                .floating(shape, 20.dp)
                .universeGlass(shape, GlassKind.Smoked, LocalHaze.current)
                .drawBehind { if (flash.value > 0f) drawRect(Color(0xFFE4E2DE).copy(alpha = 0.08f * flash.value)) },
        )
        Row(
            Modifier.fillMaxWidth()
                .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 520f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box {
                GlassKeyButton(onClick = { plus = true }, label = "ملفات والوضع") { Icon(NovaIcons.Add, null, tint = Lunar.colors.silver) }
                LunarMenu(expanded = plus, onDismissRequest = { plus = false }) {
                    LunarMenuItem(
                        text = { Column { Text("ضيف ملف"); Text("صورة، PDF، Word، Excel، نص…", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted) } },
                        leadingIcon = { Icon(NovaIcons.Attach, null) },
                        onClick = { plus = false; pick.launch(arrayOf("*/*")) },
                    )
                    LunarMenuItem(
                        text = { Column { Text("الوضع الحازم"); Text("مكالمات وواتساب وتليجرام بس لمدة تختارها", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted) } },
                        leadingIcon = { Icon(NovaIcons.Lock, null) },
                        onClick = { plus = false; strict = true },
                    )
                    LunarDivider(Modifier.padding(vertical = 4.dp))
                    com.myassistant.app.agent.ChatMode.entries.forEach { m ->
                        LunarMenuItem(
                            text = { Column { Text(m.label); Text(m.hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted) } },
                            trailingIcon = { if (m == mode) Icon(NovaIcons.Check, null, tint = Lunar.colors.accent) },
                            onClick = { vm.settings.setChatMode(m); plus = false },
                        )
                    }
                }
            }
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text("اكتب رسالتك…", style = Lunar.type.body, color = Lunar.colors.textFaint, maxLines = 1)
                androidx.compose.foundation.text.BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اكتب رسالة" },
                    textStyle = Lunar.type.body.copy(color = Lunar.colors.text),
                    maxLines = 6,
                    cursorBrush = SolidColor(Lunar.colors.text),
                )
            }
            AnimatedVisibility(
                visible = !busy && !ready,
                enter = fadeIn(tween(180)) + expandHorizontally(),
                exit = fadeOut(tween(140)) + shrinkHorizontally(),
            ) {
                Row {
                    Box {
                        var quick by remember { mutableStateOf(false) }
                        LunarIconButton(onClick = { quick = true }, size = 48.dp) { Icon(NovaIcons.Spark, "اختصارات سريعة", tint = Lunar.colors.textMuted) }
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
                    LunarIconButton(onClick = onMic, size = 48.dp) {
                        Icon(if (listening || speaking) NovaIcons.Close else NovaIcons.Mic, if (listening || speaking) "وقف الصوت" else "اتكلم مع Nova",
                            tint = if (listening || speaking) Lunar.colors.text else Lunar.colors.textMuted)
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
            val key = when { busy -> Key.Stop; ready -> Key.Send; else -> Key.Voice }
            val source = remember { MutableInteractionSource() }
            // Send: a matte pearl ceramic key. Voice and stop: a glass key. Both 48 dp.
            Box(
                Modifier.size(48.dp)
                    .pressScale(source, 0.93f)
                    .clip(CircleShape)
                    .background(
                        if (key == Key.Send) Brush.verticalGradient(listOf(Color(0xFFEDEBE7), Color(0xFFC9CBCF)))
                        else Brush.verticalGradient(listOf(Color(0x5541464E), Color(0x33292D33))),
                    )
                    .border(0.8.dp, if (key == Key.Send) Color.White.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(interactionSource = source, indication = MoonlightIndication, role = androidx.compose.ui.semantics.Role.Button) {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        when { busy -> onStop(); ready -> onSend(); else -> onMic() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.Crossfade(key, animationSpec = tween(160), label = "key") { k ->
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        when (k) {
                            Key.Stop -> {
                                LunarSpinner(size = 40.dp, color = Lunar.colors.silver, strokeWidth = 1.3.dp)
                                Icon(NovaIcons.Stop, "إيقاف", tint = Lunar.colors.text, modifier = Modifier.size(17.dp))
                            }
                            Key.Send -> Icon(NovaIcons.Send, "إرسال", tint = Color(0xFF1C1F25), modifier = Modifier.size(21.dp))
                            Key.Voice -> Icon(NovaIcons.Voice, "محادثة صوتية", tint = Lunar.colors.text, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A round glass key for the composer (48 dp target). */
@Composable
private fun GlassKeyButton(onClick: () -> Unit, label: String, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).pressScale(source, 0.93f).clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0x4441464E), Color(0x22292D33))))
            .border(0.8.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            .clickable(interactionSource = source, indication = MoonlightIndication, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Voice: while Nova listens or speaks, the moon takes centre stage in the sky (the scene moves it there and ripples
 * follow the speech); here, above the composer, are the status in words, what it has heard so far, and the way out.
 */
@Composable
internal fun VoiceStage(listening: Boolean, partial: String, speaking: Boolean, voiceMode: Boolean, onStop: () -> Unit) {
    AnimatedVisibility(
        visible = listening || speaking,
        enter = fadeIn(tween(260)) + expandVertically(),
        exit = fadeOut(tween(200)) + shrinkVertically(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (listening) "بسمعك…" else "بيتكلم…" + if (voiceMode) " (وبعدها هسمعك تاني)" else "",
                style = Lunar.type.heading, color = Lunar.colors.text,
            )
            if (listening && partial.isNotEmpty()) {
                Text(partial, style = Lunar.type.body, color = Lunar.colors.textMuted, maxLines = 4,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(64.dp).pressScale(source, 0.94f).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFEDEBE7), Color(0xFFC9CBCF))))
                        .clickable(interactionSource = source, indication = MoonlightIndication, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "وقف", onClick = onStop)
                        .semantics { contentDescription = if (listening) "وقف الاستماع" else "وقف الكلام" },
                    contentAlignment = Alignment.Center,
                ) { Icon(if (listening) NovaIcons.Mic else NovaIcons.Stop, null, tint = Color(0xFF1C1F25), modifier = Modifier.size(24.dp)) }
                GlassKeyButton(onClick = onStop, label = "اخرج من الصوت") { Icon(NovaIcons.Close, null, tint = Lunar.colors.text) }
            }
        }
    }
}

/**
 * Navigation: a quiet smoked-glass panel that rises from below when asked for and hides again. It only adds a way to
 * the existing pages (the chat menu's «بياناتي» and «المظهر» are both here); everything still goes through vm.screen.
 */
@Composable
internal fun NavPanel(open: Boolean, onClose: () -> Unit, vm: AppViewModel) {
    BackHandler(enabled = open, onBack = onClose)
    if (open) Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "اقفل", onClick = onClose).background(Color.Black.copy(alpha = 0.35f)))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(220)) + slideInVertically(tween(320)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(240)) { it / 2 },
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp)
                    .occupies("nav")
                    .floating(Lunar.shapes.panel, 24.dp)
                    .universeGlass(Lunar.shapes.panel, GlassKind.Smoked)
                    .padding(vertical = 8.dp),
            ) {
                fun go(screen: Screen, section: String? = null) {
                    onClose()
                    if (section != null) vm.setupSection = section
                    vm.screen = screen
                }
                NavRow(NovaIcons.Person, "بياناتي", "اللي نوفا فاكره عنك") { go(Screen.Memory) }
                NavRow(NovaIcons.Moon, "المظهر وكوني", "غيّر المظهر، أو اظبط سماك") { go(Screen.Settings, "theme") }
                NavRow(NovaIcons.Settings, "المزوّدين", "العقول ومفاتيح API") { go(Screen.Settings, "providers") }
                NavRow(NovaIcons.Orbit, "الوحدات", "إضافات نوفا") { go(Screen.Modules) }
                NavRow(NovaIcons.Lock, "الصلاحيات", "اللي نوفا محتاجه من الموبايل") { go(Screen.Permissions) }
            }
        }
    }
}

@Composable
private fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Lunar.colors.silver, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Lunar.type.headingSmall, color = Lunar.colors.text)
            Text(hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, maxLines = 1)
        }
    }
}
