package com.myassistant.app.ui.lunar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

// The sky, glass, cards, the top bar and the page frame.

/** The blur source of the current screen, when it has one; glass surfaces blur what lies under them. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/**
 * Glass for the few floating surfaces, built in layers like a real pane: the blurred sky behind it (where the screen
 * has a blur source, else a tinted veil), a soft angled sheen, a bright hairline where light catches the top edge,
 * and a rim that is brighter above than below.
 */
@Composable
fun Modifier.glass(shape: Shape, tint: Color = Lunar.colors.glass, rim: Boolean = true): Modifier {
    val haze = LocalHaze.current
    val style = remember(tint) {
        HazeStyle(
            backgroundColor = Lunar.colors.sky,
            tint = HazeTint(tint),
            blurRadius = 26.dp,
            noiseFactor = 0.03f,
        )
    }
    val base = this.clip(shape)
    val frosted = if (haze != null) base.hazeEffect(state = haze, style = style) else base.background(tint.copy(alpha = 0.92f))
    val lit = frosted.drawWithCache {
        val sheen = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.065f), 0.34f to Color.Transparent,
            start = Offset.Zero, end = Offset(size.width * 0.55f, size.height * 1.4f),
        )
        val depth = Brush.verticalGradient(
            0.55f to Color.Transparent, 1f to Lunar.colors.obsidian.copy(alpha = 0.22f),
        )
        val edge = Brush.horizontalGradient(
            0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.22f), 1f to Color.Transparent,
            startX = size.width * 0.14f, endX = size.width * 0.86f,
        )
        onDrawBehind {
            drawRect(sheen)
            drawRect(depth)
            drawLine(edge, Offset(size.width * 0.14f, 0.7.dp.toPx()), Offset(size.width * 0.86f, 0.7.dp.toPx()), 1.dp.toPx())
        }
    }
    return if (rim) lit.border(0.8.dp, Lunar.brush.rim, shape) else lit
}

/** A floating surface's soft, long shadow (no hard Material elevation). */
fun Modifier.floating(shape: Shape, depth: Dp = 18.dp): Modifier =
    this.shadow(depth, shape, clip = false, ambientColor = Color(0xFF000000), spotColor = Color(0xFF02040A))

/** Still bathymetric contours around the edges of the reading surface. */
@Composable
fun SkyBackdrop(modifier: Modifier = Modifier, moon: Boolean = true) {
    Box(modifier.fillMaxSize().background(Lunar.brush.sky).drawWithCache {
        val paths = List(12) { i ->
            val d = i * 9.dp.toPx()
            val w = size.width
            val h = size.height
            Path().apply {
                moveTo(-d, h * .44f)
                cubicTo(w * .5f - d, h * .58f, -d, h * .7f, w * .35f - d, h + d)
                moveTo(w + d, h * .15f)
                cubicTo(w * .56f + d, h * .34f, w * .84f + d, h * .39f, w + d, h * .7f)
            }
        }
        val pen = androidx.compose.ui.graphics.drawscope.Stroke(.65.dp.toPx())
        onDrawBehind {
            if (moon) paths.forEach { drawPath(it, Lunar.colors.accent.copy(alpha = .034f), style = pen) }
        }
    })
}

enum class CardTone { Matte, Raised, Accent, Danger, Success }

/** A matte navy card with a hairline rim. [onClick] makes the whole card pressable. */
@Composable
fun LunarCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tone: CardTone = CardTone.Matte,
    color: Color? = null,
    shape: Shape = Lunar.shapes.card,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fill = color ?: when (tone) {
        CardTone.Matte -> Lunar.colors.panel
        CardTone.Raised -> Lunar.colors.panelHigh
        CardTone.Accent -> Color(0xFF243332)
        CardTone.Danger -> Lunar.colors.dangerDeep
        CardTone.Success -> Lunar.colors.successDeep
    }
    val edge: Brush = when (tone) {
        CardTone.Danger -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.danger.copy(alpha = 0.30f))
        CardTone.Success -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.success.copy(alpha = 0.22f))
        CardTone.Accent -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.nova.copy(alpha = .46f))
        else -> Lunar.brush.cardRim
    }
    var m = modifier.clip(shape).background(fill).border(1.dp, edge, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
    }
}

/** A small round well for a leading icon in a row or card. */
@Composable
fun IconWell(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Lunar.colors.panelTop, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).clip(Lunar.shapes.pill).background(color)
            .border(1.dp, Lunar.colors.rim, Lunar.shapes.pill),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { content() }
    }
}

/**
 * The top of a page: a strip under the status bar with the back arrow, the title and actions.
 * [glass] frosts it (used where content scrolls underneath, as in the chat).
 */
@Composable
fun LunarTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    glass: Boolean = false,
) {
    val base = if (glass) modifier.glass(androidx.compose.ui.graphics.RectangleShape, rim = false) else modifier
    Column(base.fillMaxWidth().background(Lunar.colors.sky)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 68.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navigationIcon()
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text("نوفا", color = Lunar.colors.nova, style = Lunar.type.micro)
                CompositionLocalProvider(LocalTextStyle provides Lunar.type.title, LocalContentColor provides Lunar.colors.text) { title() }
            }
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.textMuted) { actions() }
        }
        TideRule()
    }
}

/**
 * A page: top bar, optional bottom bar, and the content between them. The content gets the space the bars
 * (or the phone's status and navigation bars) take as padding, so it can scroll under glass bars.
 */
@Composable
fun LunarPage(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val insets = WindowInsets.systemBars
    SubcomposeLayout(modifier.fillMaxSize()) { c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val top = subcompose("top", topBar).map { it.measure(loose) }
        val bottom = subcompose("bottom", bottomBar).map { it.measure(loose) }
        val topH = top.maxOfOrNull { it.height } ?: 0
        val bottomH = bottom.maxOfOrNull { it.height } ?: 0
        val pad = PaddingValues(
            top = (if (topH > 0) topH else insets.getTop(this)).toDp(),
            bottom = (if (bottomH > 0) bottomH else insets.getBottom(this)).toDp(),
        )
        val body = subcompose("body") {
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content(pad) }
        }.map { it.measure(loose) }
        layout(c.maxWidth, c.maxHeight) {
            body.forEach { it.place(0, 0) }
            top.forEach { it.place(0, 0) }
            bottom.forEach { it.place(0, c.maxHeight - it.height) }
        }
    }
}

/** A hairline that fades out at both ends. */
@Composable
fun LunarDivider(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(1.dp).drawBehind {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Lunar.colors.line, Lunar.colors.line, Color.Transparent)))
        },
    )
}

/**
 * A true crescent: a disc of [brush] with a second disc cut out of it (not painted over), so it sits cleanly on any
 * background. [shadow] is where the cut-out disc's centre sits relative to the moon's; far away = a full moon.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCrescent(
    brush: Brush,
    center: Offset,
    radius: Float,
    shadow: Offset,
    shadowScale: Float = 0.94f,
    alpha: Float = 1f,
) {
    val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, radius)) }
    val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center + shadow, radius * shadowScale)) }
    drawPath(Path.combine(PathOperation.Difference, moon, cut), brush, alpha = alpha)
}

fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCrescent(
    color: Color, center: Offset, radius: Float, shadow: Offset, shadowScale: Float = 0.94f,
) = drawCrescent(androidx.compose.ui.graphics.SolidColor(color), center, radius, shadow, shadowScale)
