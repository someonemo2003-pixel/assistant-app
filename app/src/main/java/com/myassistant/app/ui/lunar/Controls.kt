package com.myassistant.app.ui.lunar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val shape = Lunar.shapes.pill
    val fg = when (kind) {
        ButtonKind.Primary -> Lunar.colors.onLight
        ButtonKind.Quiet, ButtonKind.Soft -> Lunar.colors.text
        ButtonKind.Ghost -> Lunar.colors.accent
        ButtonKind.Danger -> Lunar.colors.danger
    }
    val surface = when (kind) {
        ButtonKind.Primary -> Modifier.background(Lunar.brush.moon, shape)
        ButtonKind.Quiet -> Modifier.background(Lunar.colors.panel, shape).border(0.8.dp, Lunar.colors.rimStrong, shape)
        ButtonKind.Soft -> Modifier.background(Lunar.colors.panelTop, shape)
        ButtonKind.Ghost -> Modifier
        ButtonKind.Danger -> Modifier.background(Lunar.colors.dangerDeep, shape).border(0.8.dp, Lunar.colors.danger.copy(alpha = 0.35f), shape)
    }
    Row(
        modifier
            .pressScale(source)
            .alpha(if (enabled) 1f else 0.38f)
            .defaultMinSize(minWidth = 64.dp, minHeight = if (kind == ButtonKind.Ghost) 40.dp else 46.dp)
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
            .size(size)
            .pressScale(source, 0.92f)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(Lunar.colors.panelTop).border(0.8.dp, Lunar.colors.rim, CircleShape) else Modifier)
            .clickable(interactionSource = source, indication = MoonlightIndication, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current) { content() }
    }
}

/** On/off: a small moon that slides across and fills from a crescent to full. */
@Composable
fun LunarSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "switch")
    val track by animateColorAsState(if (checked) Lunar.colors.dusk else Lunar.colors.well, tween(220), label = "track")
    val toggle = if (onCheckedChange != null) Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Switch,
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onValueChange = onCheckedChange,
    ) else Modifier
    Box(
        modifier.then(toggle).alpha(if (enabled) 1f else 0.38f).size(width = 50.dp, height = 30.dp)
            .clip(Lunar.shapes.pill).background(track)
            .border(0.8.dp, if (checked) Lunar.colors.rimStrong else Lunar.colors.line, Lunar.shapes.pill)
            .drawBehind {
                val r = 10.dp.toPx()
                val pad = 5.dp.toPx()
                val fromX = pad + r
                val toX = size.width - pad - r
                // Follows the reading direction: "on" sits at the end of the line.
                val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
                val x = if (ltr) fromX + (toX - fromX) * t else toX - (toX - fromX) * t
                val c = Offset(x, size.height / 2)
                drawCircle(Lunar.colors.silver, r, c)
                // The shadow that makes it a crescent shrinks away as it turns on.
                val shade = 1f - t
                if (shade > 0.01f) drawCircle(
                    track, r * 0.92f,
                    Offset(c.x + (if (ltr) -1 else 1) * r * (0.35f + 0.9f * (1f - shade)), c.y - r * 0.15f),
                )
            },
    )
}

/** A tick box with the same rounded corners as the rest of Nova. */
@Composable
fun LunarCheck(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val fill by animateColorAsState(if (checked) Lunar.colors.dusk else Color.Transparent, tween(160), label = "check")
    val toggle = if (onCheckedChange != null) Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Checkbox,
        interactionSource = remember { MutableInteractionSource() }, indication = null, onValueChange = onCheckedChange,
    ) else Modifier
    Box(modifier.then(toggle).size(40.dp).alpha(if (enabled) 1f else 0.38f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(20.dp).clip(Lunar.shapes.chip).background(fill)
                .border(1.4.dp, if (checked) Lunar.colors.dusk else Lunar.colors.mist, Lunar.shapes.chip),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(NovaIcons.Check, null, Modifier.size(15.dp), tint = Lunar.colors.text)
        }
    }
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
    val bg by animateColorAsState(if (selected) Lunar.colors.dusk.copy(alpha = 0.55f) else Color.Transparent, tween(180), label = "chip")
    Row(
        modifier.pressScale(source).alpha(if (enabled) 1f else 0.38f).height(36.dp).clip(Lunar.shapes.pill).background(bg)
            .border(0.8.dp, if (selected) Lunar.colors.accent.copy(alpha = 0.45f) else Lunar.colors.line, Lunar.shapes.pill)
            .clickable(interactionSource = source, indication = MoonlightIndication, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (selected) Lunar.colors.text else Lunar.colors.textMuted,
            LocalTextStyle provides Lunar.type.label,
        ) {
            if (selected && leadingIcon == null) Icon(NovaIcons.Check, null, Modifier.size(15.dp))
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
                Modifier.weight(1f).clip(Lunar.shapes.small).clickable { onSelect(i) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = Lunar.type.headingSmall, color = if (on) Lunar.colors.text else Lunar.colors.textMuted, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.width(28.dp).height(2.dp).graphicsLayer { scaleX = line; alpha = line }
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

/** Progress through a few steps as moon phases: done steps full, the current one a bright crescent, the rest dim. */
@Composable
fun MoonPhaseSteps(total: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val lit by animateFloatAsState(
                when { i < current -> 1f; i == current -> 0.55f; else -> 0f }, tween(400), label = "phase",
            )
            Canvas(Modifier.size(16.dp)) {
                val r = size.minDimension / 2
                drawCircle(Lunar.colors.silver.copy(alpha = 0.18f + 0.7f * kotlin.math.max(lit, if (i == current) 1f else 0f)), r)
                // The shadow slides off as the phase fills.
                if (lit < 0.99f) {
                    val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
                    drawCircle(Lunar.colors.sky, r * 0.92f, Offset(center.x + (if (ltr) -1 else 1) * r * (0.2f + 1.9f * lit), center.y))
                }
            }
        }
    }
}
