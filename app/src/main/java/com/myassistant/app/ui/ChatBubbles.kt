package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// The chat's messages: bubbles, folded tool steps, errors and the "working" line.

@Composable
internal fun Bubble(text: String, mine: Boolean, footer: String? = null, thinking: String? = null, quote: com.myassistant.app.core.ReplyQuote.Quote? = null) {
    var showThinking by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        // Yours: a dusty-blue bubble with one tail corner. Nova's: no bubble, its voice marked by a crescent and a
        // faint lavender line down the start side.
        val shape = RoundedCornerShape(
            topStart = 20.dp, topEnd = 20.dp,
            bottomStart = 20.dp, bottomEnd = 6.dp,
        )
        val frame = if (mine) {
            Modifier.widthIn(max = 320.dp).clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF30435D), Lunar.colors.bubble)), shape)
                .border(0.8.dp, Lunar.colors.rim, shape)
                .padding(horizontal = 16.dp, vertical = 11.dp)
        } else {
            Modifier.widthIn(max = 620.dp).novaVoice().padding(start = 18.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
        }
        Column(frame) {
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

/** Nova's voice: a small crescent at the first line and a lavender thread that fades down the start side. */
internal fun Modifier.novaVoice(): Modifier = this.drawBehind {
    val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
    val r = 5.dp.toPx()
    val cx = if (rtl) size.width - r - 1.dp.toPx() else r + 1.dp.toPx()
    val cy = 13.dp.toPx()
    drawCrescent(Lunar.colors.nova, androidx.compose.ui.geometry.Offset(cx, cy), r,
        shadow = androidx.compose.ui.geometry.Offset((if (rtl) -1 else 1) * r * 0.55f, -r * 0.3f), shadowScale = 0.86f)
    if (size.height > 34.dp.toPx()) drawLine(
        Brush.verticalGradient(listOf(Lunar.colors.novaDeep.copy(alpha = 0.45f), Color.Transparent), startY = cy + r * 2, endY = size.height),
        androidx.compose.ui.geometry.Offset(cx, cy + r * 2.2f), androidx.compose.ui.geometry.Offset(cx, size.height - 4.dp.toPx()),
        strokeWidth = 1.dp.toPx(),
    )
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
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(if (failed > 0) Lunar.colors.danger.copy(alpha = 0.8f) else Lunar.colors.accent),
            )
            Spacer(Modifier.size(8.dp))
            Text(label, style = Lunar.type.label, color = Lunar.colors.textMuted)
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

/** Nova thinking: three small moons that wax and wane in turn. */
@Composable
internal fun TypingIndicator() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "moons")
    val phase by t.animateFloat(
        0f, 3f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1800, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    androidx.compose.foundation.Canvas(Modifier.size(width = 44.dp, height = 18.dp)) {
        val r = 4.dp.toPx()
        val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
        for (i in 0 until 3) {
            // 0 → 1 → 0 over this moon's share of the cycle.
            val d = ((phase - i + 3f) % 3f)
            val lit = if (d < 1f) kotlin.math.sin(d * Math.PI).toFloat() else 0f
            val x = r + i * (size.width - 2 * r) / 2f
            val c = androidx.compose.ui.geometry.Offset(if (ltr) x else size.width - x, size.height / 2 - lit * 2.dp.toPx())
            drawCrescent(Lunar.colors.silver.copy(alpha = 0.3f + 0.65f * lit), c, r,
                shadow = androidx.compose.ui.geometry.Offset(r * (0.45f + 1.4f * lit), -r * 0.2f), shadowScale = 0.9f)
        }
    }
}
