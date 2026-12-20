package com.myassistant.app.ui.chat.harbor

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind

// The chat's messages: bubbles, folded tool steps, errors and the "working" line.

@Composable
internal fun Bubble(text: String, mine: Boolean, at: Long? = null, footer: String? = null, thinking: String? = null, quote: com.myassistant.app.core.ReplyQuote.Quote? = null) {
    var showThinking by remember { mutableStateOf(false) }
    val ink = if (mine) Lunar.colors.accent else Lunar.colors.nova
    val time = remember(at) { at?.let {
        java.text.SimpleDateFormat("d MMM  ·  h:mm a", java.util.Locale.forLanguageTag("ar-EG")).format(java.util.Date(it))
    } }
    val frame = if (mine) Modifier.clip(Lunar.shapes.card).background(Lunar.colors.panel)
        .padding(horizontal = 16.dp, vertical = 12.dp)
    else Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    Column(Modifier.fillMaxWidth().then(frame)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (mine) NovaIcons.Person else NovaIcons.Moon, null, tint = ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(7.dp))
            Text(if (mine) "أنت" else "نوفا", color = ink, style = Lunar.type.label)
            Spacer(Modifier.size(12.dp))
            LunarDivider(Modifier.weight(1f))
            if (time != null) {
                Spacer(Modifier.size(8.dp))
                Text(time, color = Lunar.colors.textFaint, style = Lunar.type.micro, maxLines = 1)
            }
        }
        Column {
            // A reply: the message it answers, as a short quote on top.
            if (quote != null) Row(
                Modifier.padding(bottom = 8.dp).clip(Lunar.shapes.chip)
                    .background(Lunar.colors.sky.copy(alpha = 0.45f))
                    .drawBehind {
                        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - 1.5.dp.toPx() else 1.5.dp.toPx()
                        drawLine(Lunar.colors.accent.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(x, 6.dp.toPx()),
                            androidx.compose.ui.geometry.Offset(x, size.height - 6.dp.toPx()), 2.dp.toPx())
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column {
                    Text(if (quote.fromNova) "نوفا" else "انت", style = Lunar.type.micro, color = Lunar.colors.accent)
                    Text(com.myassistant.app.core.ReplyQuote.snippet(quote.text, 100), style = Lunar.type.bodySmall,
                        color = Lunar.colors.textMuted, maxLines = 2)
                }
            }
            // Your own messages: long-press opens «عدّل / انسخ / رد» (so no text selection there).
            if (mine) Text(text, style = Lunar.type.body, color = Lunar.colors.text)
            else SelectionContainer {
                Text(richText(text), style = Lunar.type.body, color = Lunar.colors.text)
            }
            if (!thinking.isNullOrBlank()) {
                Text(
                    if (showThinking) "إخفاء التفكير" else "شوف تفكيره",
                    style = Lunar.type.micro,
                    color = Lunar.colors.nova,
                    modifier = Modifier.padding(top = 8.dp).clip(Lunar.shapes.chip).clickable { showThinking = !showThinking }
                        .padding(vertical = 2.dp),
                )
                androidx.compose.animation.AnimatedVisibility(showThinking) {
                    Text(
                        thinking.trim(),
                        style = Lunar.type.bodySmall,
                        color = Lunar.colors.textMuted.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (footer != null) {
                Text(
                    footer,
                    style = Lunar.type.micro,
                    color = Lunar.colors.textFaint,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

internal val failMarks = listOf("Error", "Unknown tool", "Permission not granted", "The user declined", "Could not", "Cannot", "فشل")

/** One quiet line for the steps behind an answer: "8 خطوات ✓" — tap to see each step. */
@Composable
internal fun StepsChip(id: String, steps: List<Pair<String, String>>) {
    var open by rememberSaveable(id) { mutableStateOf(false) }
    val failed = steps.count { (_, r) -> failMarks.any { r.trimStart().startsWith(it) } }
    val label = when {
        steps.size == 1 -> steps.first().first
        else -> "${steps.size} خطوات"
    } + if (failed > 0) " · $failed مكملتش" else ""
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { open = !open }
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(if (failed > 0) Lunar.colors.danger.copy(alpha = 0.8f) else Lunar.colors.accent),
            )
            Spacer(Modifier.size(8.dp))
            Text(label, style = Lunar.type.label, color = if (failed > 0) Lunar.colors.danger else Lunar.colors.textMuted,
                modifier = Modifier.weight(1f, fill = false))
            Icon(if (open) NovaIcons.ChevronUp else NovaIcons.ChevronDown, null,
                modifier = Modifier.size(18.dp), tint = Lunar.colors.accent)
        }
        if (open) {
            steps.forEach { (title, result) ->
                Text(
                    "• $title: " + result.lineSequence().firstOrNull().orEmpty(),
                    style = Lunar.type.micro,
                    color = Lunar.colors.textMuted.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 14.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
internal fun ErrorCard(text: String) {
    LunarCard(Modifier.fillMaxWidth(), tone = CardTone.Danger) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(NovaIcons.Warning, null, tint = Lunar.colors.danger, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text(text, color = Lunar.colors.text, style = Lunar.type.bodyMid)
        }
    }
}

/** While Nova works: what it's doing right now, how long it's been, and its latest thought (if the model shares it). */
@Composable
internal fun WorkingLine() {
    val now by com.myassistant.app.agent.AgentStatus.now.collectAsState()
    val thought by com.myassistant.app.agent.AgentStatus.thought.collectAsState()
    var seconds by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            seconds = (System.currentTimeMillis() - com.myassistant.app.agent.AgentStatus.startedAt) / 1000
            kotlinx.coroutines.delay(1000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TypingIndicator()
            Spacer(Modifier.size(10.dp))
            Text(
                (now ?: "بيفكّر…") + if (seconds >= 3) "  ${seconds}ث" else "",
                style = Lunar.type.label,
                color = Lunar.colors.textMuted,
                maxLines = 2,
            )
        }
        thought?.let {
            Text(
                it.lines().filter { l -> l.isNotBlank() }.takeLast(3).joinToString("\n"),
                style = Lunar.type.micro,
                color = Lunar.colors.textMuted.copy(alpha = 0.6f),
                maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp),
            )
        }
    }
}

/** Nova thinking: its orb, with the companion moon circling steadily. */
@Composable
internal fun TypingIndicator() {
    NovaOrb(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), state = OrbState.Thinking, size = 18.dp)
}
