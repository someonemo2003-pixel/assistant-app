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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

// The sky, glass, cards, the top bar and the page frame.

/** The blur source of the current screen, when it has one; glass surfaces blur what lies under them. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** Frosted glass for the few floating surfaces: real blur where the screen has a source, a tinted veil elsewhere. */
@Composable
fun Modifier.glass(shape: Shape, tint: Color = Lunar.colors.glass, rim: Boolean = true): Modifier {
    val haze = LocalHaze.current
    val style = remember(tint) {
        HazeStyle(
            backgroundColor = Lunar.colors.sky,
            tint = HazeTint(tint),
            blurRadius = 28.dp,
            noiseFactor = 0.035f,
        )
    }
    val base = this.clip(shape)
    val frosted = if (haze != null) base.hazeEffect(state = haze, style = style) else base.background(tint.copy(alpha = 0.92f))
    return if (rim) frosted.border(0.8.dp, Lunar.brush.rim, shape) else frosted
}

/** A floating surface's soft, long shadow (no hard Material elevation). */
fun Modifier.floating(shape: Shape, depth: Dp = 18.dp): Modifier =
    this.shadow(depth, shape, clip = false, ambientColor = Color(0xFF000000), spotColor = Color(0xFF02040A))

/** The night sky behind every screen: gradient, still stars, and a large faint moon that drifts slowly. */
@Composable
fun SkyBackdrop(modifier: Modifier = Modifier, moon: Boolean = true) {
    var drift by remember { mutableFloatStateOf(0f) }
    if (moon) LaunchedEffect(Unit) {
        // Two steps a second are enough for a drift this slow, and cost nothing between them.
        val start = System.currentTimeMillis()
        while (true) {
            val t = (System.currentTimeMillis() - start) / 60_000.0
            drift = kotlin.math.sin(t * 2 * Math.PI).toFloat()
            kotlinx.coroutines.delay(500)
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier.fillMaxSize().drawWithCache {
            val rnd = java.util.Random(7)
            val stars = List(120) {
                val y = rnd.nextFloat().let { it * it } * size.height * 0.9f
                Triple(Offset(rnd.nextFloat() * size.width, y), (0.5f + rnd.nextFloat() * 0.9f).dp.toPx(), 0.12f + rnd.nextFloat() * 0.45f)
            }
            val r = size.minDimension * 0.16f
            val crescent = Path().apply {
                op(
                    Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, r)) },
                    Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(-r * 0.36f, -r * 0.22f), r * 0.98f)) },
                    PathOperation.Difference,
                )
            }
            val glow = Brush.radialGradient(
                0f to Lunar.colors.silver.copy(alpha = 0.07f),
                0.5f to Lunar.colors.silver.copy(alpha = 0.025f),
                1f to Color.Transparent,
                center = Offset.Zero, radius = r * 2.4f,
            )
            onDrawBehind {
                drawRect(Lunar.brush.sky)
                stars.forEach { (p, rad, a) -> drawCircle(Lunar.colors.silver.copy(alpha = a), rad, p) }
                if (moon) {
                    val cx = if (rtl) size.width * 0.2f else size.width * 0.8f
                    val c = Offset(cx + drift * 6.dp.toPx(), size.height * 0.2f + drift * 3.dp.toPx())
                    translate(c.x, c.y) {
                        drawRect(glow, topLeft = Offset(-r * 2.4f, -r * 2.4f), size = androidx.compose.ui.geometry.Size(r * 4.8f, r * 4.8f))
                        drawPath(crescent, Brush.linearGradient(
                            listOf(Lunar.colors.silver.copy(alpha = 0.11f), Lunar.colors.silver.copy(alpha = 0.03f)),
                            start = Offset(r, -r), end = Offset(-r, r),
                        ))
                    }
                }
            }
        },
    )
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
        CardTone.Accent -> Lunar.colors.panelHigh
        CardTone.Danger -> Lunar.colors.dangerDeep
        CardTone.Success -> Lunar.colors.successDeep
    }
    val edge = when (tone) {
        CardTone.Accent -> Lunar.colors.novaDeep.copy(alpha = 0.55f)
        CardTone.Danger -> Lunar.colors.danger.copy(alpha = 0.30f)
        CardTone.Success -> Lunar.colors.success.copy(alpha = 0.22f)
        else -> Lunar.colors.rim
    }
    var m = modifier.clip(shape).background(fill).border(0.8.dp, edge, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
    }
}

/** A small round well for a leading icon in a row or card. */
@Composable
fun IconWell(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Lunar.colors.panelTop, content: @Composable () -> Unit) {
    Box(modifier.size(size).clip(Lunar.shapes.small).background(color), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { content() }
    }
}

/** A section title above a group of cards. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), style = Lunar.type.label, color = Lunar.colors.textMuted)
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
    Column(base.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navigationIcon()
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f)) {
                CompositionLocalProvider(LocalTextStyle provides Lunar.type.title, LocalContentColor provides Lunar.colors.text) { title() }
            }
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.textMuted) { actions() }
        }
        if (glass) Box(Modifier.fillMaxWidth().height(0.8.dp).background(
            Brush.horizontalGradient(listOf(Color.Transparent, Lunar.colors.rim, Color.Transparent)),
        ))
    }
}

/** The usual page top: back arrow and a title. */
@Composable
fun PageTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    LunarTopBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { LunarIconButton(onClick = onBack) { Icon(NovaIcons.Back, "رجوع") } },
        actions = actions,
    )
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
