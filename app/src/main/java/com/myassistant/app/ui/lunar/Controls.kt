package com.myassistant.app.ui.lunar

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.myassistant.app.ui.universe.GlassKind
import com.myassistant.app.ui.universe.universeGlass
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Buttons, toggles, chips, tabs and progress.

enum class ButtonKind {
    /** The one main action: a silver capsule. */
    Primary,
    /** A second action: navy with a moonlit rim. */
    Quiet,
    /** A filled but calm action inside cards. */
    Soft,
    /** Text only. */
    Ghost,
    /** Something that deletes or can't be undone. */
    Danger,
}

/** Shrinks a touch while pressed. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, to: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

@Composable
fun LunarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: ButtonKind = ButtonKind.Primary,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    /** False keeps a disabled button at full strength (e.g. a countdown that must stay readable); it still can't be pressed. */
    dimWhenDisabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val harbor = Themes.harbor
    val shape = if (harbor || Themes.universe) Lunar.shapes.small else Lunar.shapes.pill
    val fg = when (kind) {
        ButtonKind.Primary -> Lunar.colors.onLight
        ButtonKind.Quiet, ButtonKind.Soft -> Lunar.colors.text
        ButtonKind.Ghost -> Lunar.colors.accent
        ButtonKind.Danger -> Color(0xFFF3E4E4)
    }
    val surface = if (Themes.universe) when (kind) {
        ButtonKind.Primary -> Modifier.background(Lunar.brush.moonstone, shape).drawBehind {
            topEdge(Color.White.copy(alpha = 0.85f))
        }
        ButtonKind.Quiet -> Modifier.universeGlass(shape)
        ButtonKind.Soft -> Modifier.universeGlass(shape, GlassKind.Frosted)
        ButtonKind.Ghost -> Modifier
        ButtonKind.Danger -> Modifier.background(Lunar.colors.dangerDeep, shape)
            .border(1.dp, Lunar.colors.danger.copy(alpha = 0.5f), shape)
    } else if (harbor && kind == ButtonKind.Primary) Modifier.background(Lunar.brush.moonstone, shape)
    else if (harbor && kind == ButtonKind.Quiet) Modifier.border(1.dp, Lunar.colors.accent.copy(alpha = 0.46f), shape)
    else when (kind) {
        // Polished moonstone: lit from above, a bright top edge and a little shade at the bottom.
        ButtonKind.Primary -> Modifier.background(Lunar.brush.moonstone, shape).drawBehind {
            drawRect(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Lunar.colors.navy.copy(alpha = 0.20f)))
            topEdge(Color.White.copy(alpha = 0.85f))
        }
        ButtonKind.Quiet -> Modifier.background(Lunar.brush.pane, shape).drawBehind { topEdge(Color.White.copy(alpha = 0.12f)) }
            .border(0.8.dp, Lunar.brush.rim, shape)
        ButtonKind.Soft -> Modifier.background(Lunar.colors.panelTop, shape).border(0.8.dp, Lunar.brush.rim, shape)
        ButtonKind.Ghost -> Modifier
        ButtonKind.Danger -> Modifier.background(Lunar.brush.rose, shape).drawBehind { topEdge(Color.White.copy(alpha = 0.10f)) }
            .border(0.8.dp, Lunar.colors.danger.copy(alpha = 0.30f), shape)
    }
    Row(
        modifier
            .pressScale(source)
            .alpha(if (enabled || !dimWhenDisabled) 1f else 0.38f)
            .defaultMinSize(minWidth = 64.dp, minHeight = if (kind == ButtonKind.Ghost && !Themes.universe) 40.dp else 48.dp)
            .then(if (kind == ButtonKind.Primary && enabled) Modifier.floating(shape, 8.dp) else Modifier)
            .clip(shape)
            .then(surface)
            .clickable(interactionSource = source, indication = MoonlightIndication, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg, LocalTextStyle provides Lunar.type.headingSmall) { content() }
    }
}

/** A round touch target for an icon, with a soft halo instead of a ripple. [filled] gives it a navy disc. */
@Composable
fun LunarIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    size: Dp = 44.dp,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(if (Themes.universe) maxOf(size, 48.dp) else size)
            .pressScale(source, 0.92f)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .then(if (filled && Themes.universe) Modifier.universeGlass(CircleShape) else if (filled) Modifier.background(Lunar.colors.panelTop).border(0.8.dp, Lunar.colors.rim, CircleShape) else Modifier)
            .clickable(interactionSource = source, indication = MoonlightIndication, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current) { content() }
    }
}

/**
 * On/off as an eclipse: a small moon in a recessed slot. Off, it sits in shadow at the start; on, it slides to the
 * end and comes out fully lit, with a faint glow.
 */
@Composable
fun LunarSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 420f), label = "switch")
    val toggle = if (onCheckedChange != null) Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Switch,
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onValueChange = onCheckedChange,
    ) else Modifier
    Box(
        modifier.then(toggle).alpha(if (enabled) 1f else 0.38f)
            .then(if (Themes.universe) Modifier.padding(vertical = 8.dp) else Modifier).size(width = 56.dp, height = 32.dp)
            .clip(Lunar.shapes.pill).background(Lunar.colors.well)
            .drawBehind {
                val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
                if (Themes.universe) {
                    val k = t.coerceIn(0f, 1f)
                    val x = 16.dp.toPx() + 24.dp.toPx() * (if (ltr) k else 1f - k)
                    val r = 11.dp.toPx()
                    val c = Offset(x, center.y)
                    drawRect(Lunar.colors.dusk, alpha = k)
                    drawCircle(Lunar.colors.silver, r, c)
                    drawCircle(Lunar.colors.text, r, c, alpha = k)
                    drawCircle(Lunar.colors.well, r * .83f, c + Offset(r * .28f, -r * .18f), alpha = 1f - k)
                    drawCircle(Lunar.colors.mist, 1.7.dp.toPx(), Offset(size.width - x, center.y))
                    return@drawBehind
                }
                if (Themes.harbor) {
                    // Harbor: a lantern that slides across the water and lights up.
                    drawRect(Lunar.colors.dusk, alpha = t)
                    val r = 11.dp.toPx()
                    val margin = 16.dp.toPx()
                    val progress = if (ltr) t else 1f - t
                    val c = Offset(margin + (size.width - 2 * margin) * progress, center.y)
                    drawCircle(Lunar.colors.mist, r, c)
                    drawCircle(Lunar.colors.nova, r, c, alpha = t)
                    drawCircle(Lunar.colors.well, r * 0.86f, c + Offset(r * 0.38f, -r * 0.19f), alpha = 1f - t)
                    return@drawBehind
                }
                // The lit slot fades in behind the moon.
                if (t > 0f) drawRect(Brush.horizontalGradient(
                    if (ltr) listOf(Lunar.colors.navy, Lunar.colors.dusk.copy(alpha = 0.75f)) else listOf(Lunar.colors.dusk.copy(alpha = 0.75f), Lunar.colors.navy),
                ), alpha = t)
                drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.35f to Color.Transparent))
                val r = 12.dp.toPx()
                val pad = 4.dp.toPx()
                val fromX = pad + r
                val toX = size.width - pad - r
                val x = if (ltr) fromX + (toX - fromX) * t else toX - (toX - fromX) * t
                val c = Offset(x, size.height / 2)
                if (t > 0f) drawCircle(Brush.radialGradient(listOf(Lunar.colors.silver.copy(alpha = 0.35f * t), Color.Transparent), c, r * 1.7f), r * 1.7f, c)
                drawCircle(Color.Black.copy(alpha = 0.35f), r, c + Offset(0f, 1.5.dp.toPx()))
                moon(c, r)
                // The eclipse: shadow over the moon while off.
                if (t < 1f) drawCircle(Lunar.colors.obsidian.copy(alpha = 0.86f * (1f - t)), r, c)
                drawCircle(Color.White.copy(alpha = 0.10f + 0.10f * t), r - 0.5f, c, style = Stroke(1f))
            }
            .border(0.8.dp, Lunar.colors.rim, Lunar.shapes.pill),
    )
}

/** A tick in a moon: an empty ring that fills to a lit moon with a navy tick. */
@Composable
fun LunarCheck(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t by animateFloatAsState(if (checked) 1f else 0f, tween(180), label = "check")
    val toggle = if (onCheckedChange != null) Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Checkbox,
        interactionSource = remember { MutableInteractionSource() }, indication = null, onValueChange = onCheckedChange,
    ) else Modifier
    Box(modifier.then(toggle).size(if (Themes.universe) 48.dp else 40.dp).alpha(if (enabled) 1f else 0.38f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(22.dp).drawBehind {
                val r = size.minDimension / 2
                drawCircle(Lunar.colors.well, r)
                drawCircle(Lunar.colors.mist.copy(alpha = 0.6f * (1f - t)), r - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                if (Themes.universe) {
                    drawCircle(Lunar.colors.text, r, alpha = t)
                } else if (t > 0f) {
                    drawCircle(Brush.radialGradient(listOf(Lunar.colors.silver.copy(alpha = 0.3f * t), Color.Transparent), center, r * 1.6f), r * 1.6f)
                    moon(center, r * (0.6f + 0.4f * t), alpha = t)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(NovaIcons.Check, null, Modifier.size(14.dp).then(if (Themes.universe) Modifier.graphicsLayer { alpha = t } else Modifier.alpha(t)), tint = Lunar.colors.navy)
        }
    }
}

/** A lit sphere: the shared look of every small moon in the controls. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.moon(c: Offset, r: Float, alpha: Float = 1f) {
    drawCircle(
        Brush.radialGradient(
            *(if (Themes.harbor) arrayOf(0f to Color(0xFFFFF6DC), 0.3f to Color(0xFFFFDBA0), 0.66f to Color(0xFFF0B875), 1f to Color(0xFFB48452))
            else arrayOf(0f to Color(0xFFF5F7FA), 0.3f to Color(0xFFC9D2DD), 0.66f to Color(0xFF8999AD), 1f to Color(0xFF3A4A60))),
            center = c + Offset(-r * 0.32f, -r * 0.4f), radius = r * 1.5f,
        ),
        r, c, alpha = alpha,
    )
}

/** A bright hairline where light catches a surface's top edge. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.topEdge(color: Color) {
    drawLine(
        Brush.horizontalGradient(0f to Color.Transparent, 0.5f to color, 1f to Color.Transparent, startX = size.width * 0.12f, endX = size.width * 0.88f),
        Offset(size.width * 0.12f, 0.8.dp.toPx()), Offset(size.width * 0.88f, 0.8.dp.toPx()), 1.dp.toPx(),
    )
}

/** A pill to pick or filter: an outline that fills with dusty blue when chosen. */
@Composable
fun LunarChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val shape = if (Themes.harbor || Themes.universe) Lunar.shapes.chip else Lunar.shapes.pill
    Row(
        modifier.pressScale(source).alpha(if (enabled) 1f else 0.38f).heightIn(min = if (Themes.universe) 48.dp else 36.dp).clip(shape)
            .then(
                if (Themes.universe && !selected) Modifier.universeGlass(shape)
                else if (Themes.universe) Modifier.background(Lunar.brush.moonstone, shape)
                else if (selected) Modifier.background(Lunar.brush.moonstone, shape).drawBehind { topEdge(Color.White.copy(alpha = 0.8f)) }
                else Modifier.background(Lunar.brush.pane, shape).border(0.8.dp, Lunar.brush.rim, shape),
            )
            .clickable(interactionSource = source, indication = MoonlightIndication, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (selected) Lunar.colors.navy else Lunar.colors.textMuted,
            LocalTextStyle provides Lunar.type.label,
        ) {
            if (selected && leadingIcon == null) Box(Modifier.size(7.dp).clip(CircleShape).background(Lunar.colors.navy))
            leadingIcon?.invoke()
            label()
            trailingIcon?.invoke()
        }
    }
}

/** Text tabs with a sliding silver line under the chosen one. */
@Composable
fun LunarTabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        titles.forEachIndexed { i, title ->
            val on = i == selected
            val line by animateFloatAsState(if (on) 1f else 0f, tween(240), label = "tab")
            Column(
                Modifier.weight(1f).clip(Lunar.shapes.small)
                    .then(if (Themes.universe && on) Modifier.universeGlass(Lunar.shapes.small) else Modifier)
                    .clickable { onSelect(i) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = Lunar.type.headingSmall, color = if (!on) Lunar.colors.textMuted else if (Themes.harbor) Lunar.colors.nova else Lunar.colors.text, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                Box((if (Themes.harbor) Modifier.fillMaxWidth(0.7f) else Modifier.width(28.dp)).height(2.dp).graphicsLayer { scaleX = line; alpha = line }
                    .clip(Lunar.shapes.pill).background(Lunar.colors.silver))
            }
        }
    }
}

/** Waiting: a thin ring with a dot that orbits it. */
@Composable
fun LunarSpinner(modifier: Modifier = Modifier, size: Dp = 28.dp, color: Color = Lunar.colors.silver, strokeWidth: Dp = 1.6.dp) {
    val t = rememberInfiniteTransition(label = "orbit")
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "a")
    Canvas(modifier.size(size)) {
        val w = strokeWidth.toPx()
        val r = this.size.minDimension / 2 - w * 1.6f
        drawCircle(color.copy(alpha = 0.16f), r, style = Stroke(w))
        drawArc(
            Brush.sweepGradient(listOf(Color.Transparent, color.copy(alpha = 0.7f)), center),
            a - 90f, 90f, false,
            topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round),
        )
        val rad = Math.toRadians(a.toDouble())
        drawCircle(color, w * 1.5f, Offset(center.x + r * kotlin.math.cos(rad).toFloat(), center.y + r * kotlin.math.sin(rad).toFloat()))
    }
}

/** A thin progress line. [progress] null = still working, no known end. */
@Composable
fun LunarProgressBar(progress: (() -> Float)?, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "bar")
    val sweep by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    Box(
        modifier.fillMaxWidth().height(4.dp).clip(Lunar.shapes.pill).background(Lunar.colors.well).drawBehind {
            val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
            if (progress != null) {
                val w = size.width * progress().coerceIn(0f, 1f)
                drawRect(SolidColor(Lunar.colors.accent), topLeft = Offset(if (ltr) 0f else size.width - w, 0f), size = Size(w, size.height))
            } else {
                val w = size.width * 0.35f
                val x = -w + (size.width + w) * sweep
                val left = if (ltr) x else size.width - x - w
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Lunar.colors.accent, Color.Transparent), startX = left, endX = left + w),
                    topLeft = Offset(left, 0f), size = Size(w, size.height),
                )
            }
        },
    )
}
