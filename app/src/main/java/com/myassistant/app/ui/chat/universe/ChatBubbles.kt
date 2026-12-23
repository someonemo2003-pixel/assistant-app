package com.myassistant.app.ui.chat.universe

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.GlassKind
import com.myassistant.app.ui.universe.universeGlass
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

// The chat's messages in Pocket Universe: Nova's words free on the sky, yours on smoked glass.

/** Your message: a quiet smoked-glass panel at the end side. Long-press (in the screen) opens its actions. */
@Composable
internal fun UserPanel(text: String, modifier: Modifier, at: Long, quote: com.myassistant.app.core.ReplyQuote.Quote? = null) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val shape = Lunar.shapes.card
        Column(
            modifier.widthIn(max = 440.dp)
                .universeGlass(shape, GlassKind.Smoked)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            MessageTime(at)
            if (quote != null) Quote(quote)
            Text(text, style = Lunar.type.body, color = Lunar.colors.text, literal = true)
        }
    }
}

private val messageClock = java.time.format.DateTimeFormatter.ofPattern("d MMM  ·  h:mm a", java.util.Locale.forLanguageTag("ar-EG"))

@Composable
private fun MessageTime(at: Long) {
    val time = remember(at) { messageClock.format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())) }
    Text(time, style = Lunar.type.micro, color = Lunar.colors.textFaint, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun Quote(quote: com.myassistant.app.core.ReplyQuote.Quote) {
    Row(
        Modifier.padding(bottom = 8.dp).clip(Lunar.shapes.chip)
            .background(Lunar.colors.sky.copy(alpha = 0.45f))
            .drawBehind {
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - 1.5.dp.toPx() else 1.5.dp.toPx()
                drawLine(Lunar.colors.silver.copy(alpha = 0.5f), Offset(x, 6.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 2.dp.toPx())
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column {
            Text(if (quote.fromNova) "نوفا" else "انت", style = Lunar.type.micro, color = Lunar.colors.accent)
            Text(com.myassistant.app.core.ReplyQuote.snippet(quote.text, 100), literal = true, style = Lunar.type.bodySmall,
                color = Lunar.colors.textMuted, maxLines = 2)
        }
    }
}

/** Streamed and finished replies share the same text-sized layout and glyph shadow. */
@Composable
internal fun NovaText(text: String, at: Long? = null, footer: String? = null, thinking: String? = null) {
    var showThinking by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 640.dp).padding(2.dp)) {
        if (at != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(NovaIcons.Spark, null, Modifier.size(16.dp), tint = Lunar.colors.nova)
            Spacer(Modifier.size(8.dp))
            MessageTime(at)
        }
        SelectionContainer {
            Text(
                richText(text),
                style = Lunar.type.body.copy(shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 5f)),
                color = Lunar.colors.text,
            )
        }
        if (!thinking.isNullOrBlank()) {
            Text(
                if (showThinking) "إخفاء التفكير" else "شوف تفكيره",
                style = Lunar.type.micro, color = Lunar.colors.nova,
                modifier = Modifier.padding(top = 8.dp).clip(Lunar.shapes.chip).clickable { showThinking = !showThinking }
                    .padding(vertical = 2.dp),
            )
            androidx.compose.animation.AnimatedVisibility(showThinking) {
                Text(thinking.trim(), style = Lunar.type.bodySmall, color = Lunar.colors.textMuted.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (footer != null) {
            Text(footer, style = Lunar.type.micro, color = Lunar.colors.textFaint, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** While Nova works: what it's doing now, for how long, and its latest thought. The text carries the status. */
@Composable
internal fun WorkingLine() {
    val now by com.myassistant.app.agent.AgentStatus.now.collectAsState()
    val thought by com.myassistant.app.agent.AgentStatus.thought.collectAsState()
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            seconds = (System.currentTimeMillis() - com.myassistant.app.agent.AgentStatus.startedAt) / 1000
            kotlinx.coroutines.delay(1000)
        }
    }
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OrbitMark()
            Spacer(Modifier.size(10.dp))
            Text(
                (now ?: "بيفكّر…") + if (seconds >= 3) "  ${seconds}ث" else "",
                style = Lunar.type.label, color = Lunar.colors.textMuted, maxLines = 2,
            )
        }
        thought?.let {
            Text(
                it.lines().filter { l -> l.isNotBlank() }.takeLast(3).joinToString("\n"),
                style = Lunar.type.micro, color = Lunar.colors.textMuted.copy(alpha = 0.65f), maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp),
            )
        }
    }
}

/** A tiny tilted orbit with a pearl dot travelling round it (read only while drawing; still when animations are off). */
@Composable
private fun OrbitMark() {
    val t = rememberInfiniteTransition(label = "orbit")
    val a by t.animateFloat(0f, 6.2831855f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Box(Modifier.size(22.dp).drawBehind {
        val c = center
        val rx = size.width * 0.44f
        val ry = size.height * 0.16f
        rotate(-18f, c) {
            drawOval(Lunar.colors.silver.copy(alpha = 0.35f), Offset(c.x - rx, c.y - ry), Size(rx * 2, ry * 2), style = Stroke(1.dp.toPx()))
            drawCircle(Lunar.colors.silver.copy(alpha = 0.9f), size.width * 0.12f, c)
            val p = Offset(c.x + kotlin.math.cos(a) * rx, c.y + kotlin.math.sin(a) * ry)
            drawCircle(Lunar.colors.text, 1.8.dp.toPx(), p)
        }
    })
}
