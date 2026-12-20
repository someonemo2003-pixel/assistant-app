package com.myassistant.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*

/** Settings → المظهر: Nova's ready-made looks. Picking one switches the whole app at once. */
@Composable
internal fun ThemePicker() {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("كل مظهر جاهز بحاله: الألوان والخط وشكل الشات. اختار واحد وهيتغيّر فورًا.",
            style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
        // Pocket Universe needs Android 13: below that it isn't offered at all.
        NovaTheme.entries.filter { Themes.available(it) }.forEach { t ->
            val chosen = Themes.current == t
            val p = Lunar.paletteOf(t)
            Row(
                Modifier.fillMaxWidth().clip(Lunar.shapes.card)
                    .background(Lunar.colors.panel)
                    .border(if (chosen) 1.5.dp else 1.dp, if (chosen) Lunar.colors.accent else Lunar.colors.line, Lunar.shapes.card)
                    .clickable(role = Role.RadioButton, onClickLabel = "اختار ${t.label}") { Themes.set(ctx, t) }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A tiny night of that look: its sky, its moon and its text colour.
                if (t == NovaTheme.Universe) com.myassistant.app.ui.universe.UniversePreview(Modifier.size(64.dp).clip(Lunar.shapes.small))
                else Canvas(Modifier.size(64.dp).clip(Lunar.shapes.small)) {
                    drawRect(Brush.verticalGradient(listOf(p.navy, p.obsidian)))
                    val r = size.minDimension * 0.2f
                    val c = Offset(size.width * 0.62f, size.height * 0.38f)
                    drawCircle(p.silver.copy(alpha = 0.25f), r * 1.8f, c)
                    drawCircle(p.silver, r, c)
                    drawRect(p.accent, Offset(size.width * 0.14f, size.height * 0.74f), androidx.compose.ui.geometry.Size(size.width * 0.5f, 3.dp.toPx()))
                    drawRect(p.text.copy(alpha = 0.6f), Offset(size.width * 0.14f, size.height * 0.84f), androidx.compose.ui.geometry.Size(size.width * 0.32f, 3.dp.toPx()))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.label, style = Lunar.type.heading)
                    Spacer(Modifier.height(2.dp))
                    Text(t.blurb, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
                }
                LunarCheck(checked = chosen, onCheckedChange = { if (it) Themes.set(ctx, t) })
            }
        }
        // Pocket Universe's own settings ("كوني"), only while it is the look in use.
        if (Themes.universe) com.myassistant.app.ui.universe.UniverseSettingsPanel()
    }
}
