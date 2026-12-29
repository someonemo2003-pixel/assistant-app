package com.myassistant.app.ui.chat.universe

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.SlashCommands
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.SpaceMark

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
                            "/update" -> SpaceMark.Comet
                            "/telegram" -> SpaceMark.Shield
                            "/health" -> SpaceMark.Pulse
                            "/bank" -> SpaceMark.Bank
                            "/tasks" -> SpaceMark.Check
                            "/modules" -> SpaceMark.Satellite
                            "/models" -> SpaceMark.Planet
                            "/providers" -> SpaceMark.Flash
                            "/backup", "/download" -> SpaceMark.Download
                            else -> SpaceMark.Console
                        }.vector,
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
        LunarIconButton(onClick = onClose, size = 48.dp) { Icon(NovaIcons.Close, "متردش", modifier = Modifier.size(18.dp)) }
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
            .clip(Lunar.shapes.chip)
            .clickable { open = !open }.heightIn(min = 44.dp)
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
