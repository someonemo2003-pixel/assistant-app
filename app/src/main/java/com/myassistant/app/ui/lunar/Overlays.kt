package com.myassistant.app.ui.lunar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch

// Dialogs, menus and sheets: the glass that floats above everything else.

/**
 * A question or a short form over the page: a glass card that rises a little as it appears.
 * Same slots as the dialog it replaces (icon, title, text, confirm and dismiss buttons).
 */
@Composable
fun LunarDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
        val shape = Lunar.shapes.panel
        Column(
            modifier
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = enter.value.coerceIn(0f, 1f)
                    val s = 0.94f + 0.06f * enter.value
                    scaleX = s; scaleY = s
                    translationY = (1f - enter.value) * 24.dp.toPx()
                }
                .floating(shape, 28.dp)
                .background(Lunar.colors.panelHigh, shape)
                .drawBehind {
                    drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.055f), 0.35f to Color.Transparent,
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(size.width * 0.6f, size.height)))
                    topEdge(Color.White.copy(alpha = 0.2f))
                }
                .border(0.8.dp, Lunar.brush.cardRim, shape)
                .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) {
                if (icon != null) {
                    Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides Lunar.colors.nova) { icon() }
                    }
                }
                if (title != null) {
                    Box(Modifier.padding(bottom = 10.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides Lunar.type.title) { title() }
                    }
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false).padding(bottom = 18.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides Lunar.type.bodyMid, LocalContentColor provides Lunar.colors.textMuted) { text() }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    dismissButton?.invoke()
                    if (dismissButton != null) Spacer(Modifier.width(6.dp))
                    confirmButton()
                }
            }
        }
    }
}

/** Opens next to its anchor (the box it sits in), below it when there's room, from the start edge. */
private class AnchorBelow(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height) below
        else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x.coerceIn(0, maxX), y)
    }
}

/** A small glass menu that unfolds from where you tapped. */
@Composable
fun LunarMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = expanded
    if (!state.currentState && !state.targetState) return
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap) { AnchorBelow(gap) },
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        val t = rememberTransition(state, label = "menu")
        val p by t.animateFloat({ tween(if (targetState) 170 else 120) }, label = "p") { if (it) 1f else 0f }
        val shape = Lunar.shapes.card
        Column(
            modifier
                .padding(8.dp)
                .graphicsLayer {
                    alpha = p
                    scaleX = 0.92f + 0.08f * p; scaleY = 0.88f + 0.12f * p
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .floating(shape, 20.dp)
                .background(Lunar.colors.panelHigh, shape)
                .drawBehind {
                    drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.055f), 0.35f to Color.Transparent,
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(size.width * 0.6f, size.height)))
                    topEdge(Color.White.copy(alpha = 0.2f))
                }
                .border(0.8.dp, Lunar.brush.cardRim, shape)
                .width(IntrinsicSize.Max)
                .widthIn(min = 180.dp, max = 320.dp)
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (Themes.harbor) 10.dp else 6.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
        }
    }
}

/** One row of a [LunarMenu]: icon, words (and an optional second line), and something at the end. */
@Composable
fun LunarMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { leadingIcon() }
            }
            Spacer(Modifier.width(14.dp))
        }
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalTextStyle provides Lunar.type.bodyMid, LocalContentColor provides Lunar.colors.text) { text() }
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(10.dp))
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { trailingIcon() }
        }
    }
}

/** A glass sheet that rises from the bottom; drag it down, tap outside or press back to close. */
@Composable
fun LunarSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val scope = rememberCoroutineScope()
        val shown = remember { Animatable(0f) }
        val drag = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 380f)) }
        val close: () -> Unit = { scope.launch { shown.animateTo(0f, tween(180)); onDismissRequest() } }
        val density = LocalDensity.current
        Box(
            Modifier.fillMaxSize()
                .drawBehind { drawRect(Lunar.colors.scrim.copy(alpha = 0.55f * shown.value)) }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val shape = Lunar.shapes.sheet
            Column(
                Modifier
                    .statusBarsPadding()
                    .padding(top = 40.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = (1f - shown.value) * size.height + drag.value
                    }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(Lunar.colors.panelHigh, Lunar.colors.panel)), shape)
                    .drawBehind {
                    drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.055f), 0.35f to Color.Transparent,
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(size.width * 0.6f, size.height)))
                    topEdge(Color.White.copy(alpha = 0.2f))
                }
                    .border(0.8.dp, Lunar.brush.rim, shape)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // The handle you pull down: a thin crescent (Harbor: a compass rose).
                Box(
                    Modifier.fillMaxWidth().height(if (Themes.harbor) 36.dp else 28.dp).draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                        onDragStopped = {
                            if (drag.value > with(density) { 110.dp.toPx() }) close()
                            else scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.7f)) }
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (Themes.harbor) TideRule(Modifier.width(88.dp))
                    else Box(Modifier.width(38.dp).height(4.dp).background(Lunar.colors.mist.copy(alpha = 0.5f), Lunar.shapes.pill))
                }
                CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
            }
        }
    }
}
