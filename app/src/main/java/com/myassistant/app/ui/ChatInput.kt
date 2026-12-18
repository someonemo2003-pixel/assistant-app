package com.myassistant.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.myassistant.app.core.Role
import kotlin.math.cos
import kotlin.math.sin

// The bottom of the chat: input bar, mode, slash suggestions, voice bar, and the empty state.

/** While the message starts with "/", shows the matching commands; a tap opens that page. */
@Composable
internal fun SlashSuggestions(input: String, onPick: (String) -> Unit) {
    val list = SlashCommands.matching(input)
    if (list.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(4.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .heightIn(max = 300.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(vertical = 6.dp),
    ) {
        list.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(c.command) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (c.command) {
                            "/blockapps" -> Icons.Filled.Lock
                            "/update" -> Icons.Filled.Refresh
                            "/extension" -> Icons.Filled.Language
                            "/modules" -> Icons.Filled.Extension
                            "/tasks" -> Icons.Filled.CheckCircle
                            "/web" -> Icons.Filled.Search
                            "/providers" -> Icons.Filled.Settings
                            "/models" -> Icons.Filled.Refresh
                            else -> Icons.Filled.Edit
                        },
                        null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    // Commands are Latin: keep them left-to-right so "/" stays in front and never wraps.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            c.command,
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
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
        androidx.compose.material3.InputChip(
            selected = true,
            onClick = { vm.settings.setChatMode(com.myassistant.app.agent.ChatMode.AUTO) },
            label = { Text("الوضع: ${mode.label}") },
            trailingIcon = { Icon(Icons.Filled.Close, "رجوع للتلقائي", modifier = Modifier.size(16.dp)) },
        )
    }
}

/** Pick who handles the next messages: Nova decides, just talk, the phone, or OpenCode. */
@Composable
internal fun ModeRow(vm: AppViewModel) {
    val mode by vm.settings.chatMode.collectAsState()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        com.myassistant.app.agent.ChatMode.entries.forEach { m ->
            val on = m == mode
            androidx.compose.material3.FilterChip(
                selected = on,
                onClick = { vm.settings.setChatMode(m) },
                label = { Text(m.label, style = MaterialTheme.typography.labelLarge) },
                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f),
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
    if (mode != com.myassistant.app.agent.ChatMode.AUTO) {
        Text(
            mode.hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
    }
}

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
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(6.dp, RoundedCornerShape(32.dp))
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                IconButton(onClick = { plus = true }) { Icon(Icons.Filled.Add, "الوضع", tint = MaterialTheme.colorScheme.onSurface) }
                DropdownMenu(expanded = plus, onDismissRequest = { plus = false }) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("ضيف ملف", style = MaterialTheme.typography.bodyLarge)
                                Text("صورة، PDF، Word، Excel، نص…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        leadingIcon = { Icon(Icons.Filled.AttachFile, null) },
                        onClick = { plus = false; pick.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("الوضع الحازم", style = MaterialTheme.typography.bodyLarge)
                                Text("مكالمات وواتساب وتليجرام بس لمدة تختارها", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        onClick = { plus = false; strict = true },
                    )
                    androidx.compose.material3.HorizontalDivider()
                    com.myassistant.app.agent.ChatMode.entries.forEach { m ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(m.label, style = MaterialTheme.typography.bodyLarge)
                                    Text(m.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            trailingIcon = { if (m == mode) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = { vm.settings.setChatMode(m); plus = false },
                        )
                    }
                }
            }
            TextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text("اسأل Nova", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                modifier = Modifier.weight(1f).semantics { contentDescription = "اكتب رسالة" },
                maxLines = 5,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
            )
            if (!busy && !ready) {
                // ⚡ Quick actions (instead of typing /commands).
                Box {
                    var quick by remember { mutableStateOf(false) }
                    IconButton(onClick = { quick = true }) { Icon(Icons.Filled.Bolt, "اختصارات سريعة", tint = MaterialTheme.colorScheme.onSurface) }
                    DropdownMenu(expanded = quick, onDismissRequest = { quick = false }) {
                        QUICK_ACTIONS.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(q.label) },
                                leadingIcon = { Text(q.emoji) },
                                onClick = { quick = false; if (q.id == "strict") strict = true else vm.quick(q) },
                            )
                        }
                    }
                }
                IconButton(onClick = onMic) {
                    Icon(if (listening || speaking) Icons.Filled.Close else Icons.Filled.Mic, "اتكلم مع Nova",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
            }
            Spacer(Modifier.size(4.dp))
            androidx.compose.material3.FilledTonalIconButton(
                onClick = { when { busy -> onStop(); ready -> onSend(); else -> onMic() } },
                modifier = Modifier.size(48.dp),
            ) {
                when {
                    busy -> Icon(Icons.Filled.Close, "إيقاف")
                    ready -> Icon(Icons.AutoMirrored.Filled.Send, "إرسال")
                    else -> Icon(Icons.Filled.GraphicEq, "محادثة صوتية")
                }
            }
        }
    }
}

@Composable
internal fun RoundButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Nova's logo: a real full moon (NASA LRO photo map, public domain) with a warm glow that breathes,
 * and grows with the voice. Only the glow moves, in the draw/layer phase, so it stays smooth.
 */
@Composable
fun NovaRing(size: androidx.compose.ui.unit.Dp, active: Boolean, level: Float = 0f, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "moon")
    val breathe = t.animateFloat(
        initialValue = 0.0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = androidx.compose.animation.core.FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    val voice = androidx.compose.animation.core.animateFloatAsState(level.coerceIn(0f, 1f), label = "voice")
    val on = androidx.compose.animation.core.animateFloatAsState(if (active) 1f else 0f, label = "active")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // Warm moonlight around it.
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val g = 0.55f + breathe.value * 0.25f + on.value * 0.15f + voice.value * 0.35f
                    alpha = g.coerceAtMost(1f)
                    val s = 1f + breathe.value * 0.02f + voice.value * 0.12f
                    scaleX = s; scaleY = s
                }
                .drawWithCache {
                    // Light that comes out of the moon's own edge (the moon covers the inner part) and fades out.
                    val glow = Brush.radialGradient(
                        0.00f to Color(0xFFFFE8C2).copy(alpha = 0.70f),
                        0.66f to Color(0xFFFFE8C2).copy(alpha = 0.70f),
                        0.72f to Color(0xFFFFDDB0).copy(alpha = 0.42f),
                        0.82f to Color(0xFFFFD39C).copy(alpha = 0.14f),
                        1.00f to Color.Transparent,
                    )
                    onDrawBehind { drawCircle(glow) }
                },
        )
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.myassistant.app.R.drawable.nova_moon),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(0.68f).graphicsLayer {
                val s = 1f + voice.value * 0.04f
                scaleX = s; scaleY = s
            },
        )
    }
}

/** Shows what the assistant is hearing, or that it is talking, with a button to stop. */
@Composable
internal fun VoiceBar(
    listening: Boolean,
    partial: String,
    level: Float,
    speaking: Boolean,
    voiceMode: Boolean,
    onStop: () -> Unit,
) {
    if (!listening && !speaking) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (listening) "بسمعك…" else "بيتكلم…" + if (voiceMode) " (وبعدها هسمعك تاني)" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            if (listening && partial.isNotEmpty()) {
                Text(partial, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 3)
            }
        }
        IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "إيقاف", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Empty chat: the animated orb becomes the focus without a spinning app icon. */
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
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.myassistant.app.R.drawable.ic_launcher_fg),
            contentDescription = null,
            modifier = Modifier.size(96.dp),
        )
        Text(
            "نبدأ منين؟",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (needsKey) {
            Spacer(Modifier.height(20.dp))
            androidx.compose.material3.TextButton(onClick = openSettings) { Text("حط مفتاح API الأول", color = MaterialTheme.colorScheme.primary) }
        }
    }
}

/** Above the input while answering a message: whose message and its first words, with ✕ to stop replying. */
@Composable
internal fun ReplyBar(q: com.myassistant.app.core.ReplyQuote.Quote, onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.Reply, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(if (q.fromNova) "بترد على نوفا" else "بترد على رسالتك", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(com.myassistant.app.core.ReplyQuote.snippet(q.text, 90), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "متردش", modifier = Modifier.size(18.dp)) }
    }
}
