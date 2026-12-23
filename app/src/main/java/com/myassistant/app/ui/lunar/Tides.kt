package com.myassistant.app.ui.lunar

import com.myassistant.app.ui.universe.SpaceMark
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().semantics { heading() }.padding(start = 4.dp, top = 14.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(NovaIcons.Spark, null, Modifier.size(18.dp), tint = Lunar.colors.nova)
        Text(title, style = Lunar.type.heading, color = Lunar.colors.text, modifier = Modifier.weight(1f, false))
        Box(Modifier.weight(0.45f).height(1.dp).background(Lunar.brush.cardRim))
    }
}

@Composable
fun QuietWater(description: String) {
    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(SpaceMark.Satellite.vector, null, Modifier.size(38.dp), tint = Lunar.colors.silver)
        Text(description, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun HorizonCount(count: String, title: String, detail: String, modifier: Modifier = Modifier) {
    LunarCard(modifier.fillMaxWidth(), tone = CardTone.Raised) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.defaultMinSize(minWidth = 68.dp, minHeight = 68.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
                    // Multi-digit counts and fractions need a wider orbit at large font scales.
                    val inset = Offset(5.dp.toPx(), 5.dp.toPx())
                    val face = androidx.compose.ui.geometry.Size(size.width - 2 * inset.x, size.height - 2 * inset.y)
                    drawOval(Lunar.colors.well, inset, face)
                    drawOval(Lunar.colors.mist.copy(alpha = .45f), inset, face, style = stroke)
                    drawArc(Lunar.colors.silver, 205f, 88f, false, style = stroke)
                    drawCircle(Lunar.colors.text, 2.5.dp.toPx(), center - Offset(0f, size.height / 2))
                }
                Text(count, style = if (count.length > 2) Lunar.type.title else Lunar.type.display,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = Lunar.type.heading)
                Text(detail, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
            }
        }
    }
}
