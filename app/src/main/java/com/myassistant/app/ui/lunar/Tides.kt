package com.myassistant.app.ui.lunar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

/** A compass rose separating the page heading from its contents. */
@Composable
fun TideRule(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val x = center.x
        val y = center.y
        val r = 6.dp.toPx()
        val brass = Lunar.colors.nova
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, brass.copy(alpha = .48f), Color.Transparent)),
            Offset(0f, y), Offset(size.width, y), .7.dp.toPx())
        val star = Path().apply {
            moveTo(x, y-r)
            quadraticTo(x+r*.12f, y-r*.12f, x+r, y)
            quadraticTo(x+r*.12f, y+r*.12f, x, y+r)
            quadraticTo(x-r*.12f, y+r*.12f, x-r, y)
            quadraticTo(x-r*.12f, y-r*.12f, x, y-r)
            close()
        }
        drawPath(star, brass)
        drawCircle(brass, r*.22f, Offset(x-r*2, y))
        drawCircle(brass, r*.22f, Offset(x+r*2, y))
    }
}

/** A section title. Lunar Soul: a quiet muted line. Harbor: a lantern star and a rule. */
@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier) {
    if (!Themes.harbor) {
        Text(title, style = Lunar.type.headingSmall, color = Lunar.colors.textMuted,
            modifier = modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp))
        return
    }
    Row(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(NovaIcons.Spark, null, tint = Lunar.colors.nova, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(9.dp))
        Text(title, style = Lunar.type.headingSmall, color = Lunar.colors.nova, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(14.dp))
        LunarDivider(Modifier.weight(.35f))
    }
}

/** What an empty list says. Harbor adds a dawn mark above it. */
@Composable
fun QuietWater(description: String) {
    if (!Themes.harbor) {
        Text(description, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(NovaIcons.Dawn, null, tint = Lunar.colors.nova, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(description, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A moon on the horizon. The number is live, and the explanation remains selectable by TalkBack. */
@Composable
fun HorizonCount(count: String, title: String, detail: String, modifier: Modifier = Modifier) {
    if (!Themes.harbor) {
        // Lunar Soul: the number large on a raised panel.
        Column(modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp))
            .background(Lunar.colors.panelTop).padding(horizontal = 20.dp, vertical = 18.dp)) {
            Text(count, style = Lunar.type.display, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Lunar.colors.text)
            Text(title, style = Lunar.type.heading, color = Lunar.colors.text)
            Spacer(Modifier.size(6.dp))
            Text(detail, style = Lunar.type.bodySmall, color = Lunar.colors.text.copy(alpha = 0.8f))
        }
        return
    }
    LunarCard(modifier.fillMaxWidth(), tone = CardTone.Raised) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 64.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val r = size.minDimension * .49f
                    drawOval(Lunar.colors.sky)
                    drawOval(Lunar.colors.nova.copy(alpha = .53f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                    drawArc(Lunar.colors.accent, 35f, 110f, false,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    drawCircle(Lunar.colors.nova, 3.dp.toPx(), center - Offset(0f, r))
                }
                Text(count, style = Lunar.type.headingSmall, color = Lunar.colors.nova,
                    maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Lunar.type.heading)
                Text(detail, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
