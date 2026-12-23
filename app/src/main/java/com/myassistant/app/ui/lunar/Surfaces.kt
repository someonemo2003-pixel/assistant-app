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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import com.myassistant.app.ui.universe.universeGlass
import com.myassistant.app.ui.universe.LiveSkyPreview
import com.myassistant.app.ui.universe.GlassKind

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
    // Pocket Universe: its own smoked glass (bevel, thickness, diffused rim).
    if (Themes.universe) return universeGlass(shape, com.myassistant.app.ui.universe.GlassKind.Smoked, haze)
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

/**
 * The night sky behind every screen, drawn once and never animated (glass blurs it, so a still sky keeps blur cheap):
 * a deep gradient, moonlight spilling from the top corner, a faint lavender haze across the middle, stars of uneven
 * size and brightness scattered as on a real night, and mist rising from the bottom.
 */
@Composable
fun SkyBackdrop(modifier: Modifier = Modifier, moon: Boolean = true) {
    if (Themes.harbor) { HarborWater(modifier, moon); return }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier.fillMaxSize().drawWithCache {
            val w = size.width
            val h = size.height
            val rnd = java.util.Random(11)
            val tints = listOf(Color(0xFFE8EDF3), Lunar.colors.silver, Color(0xFFBEC4E0), Color(0xFFD6DEEC))
            // Most stars are faint pinpricks; a few are brighter, so the field never looks like a pattern.
            val stars = List(170) {
                val y = rnd.nextFloat().let { it * it } * h * 0.92f
                val bright = rnd.nextFloat()
                val radius = (if (bright > 0.94f) 1.3f else if (bright > 0.75f) 0.9f else 0.55f) * density
                val a = if (bright > 0.94f) 0.55f + rnd.nextFloat() * 0.3f else 0.10f + rnd.nextFloat() * 0.32f
                Triple(Offset(rnd.nextFloat() * w, y), radius, tints[rnd.nextInt(tints.size)].copy(alpha = a))
            }
            val corner = Offset(if (rtl) w * 1.05f else -w * 0.05f, -h * 0.06f)
            val bloom = Brush.radialGradient(
                0f to Lunar.colors.silver.copy(alpha = if (moon) 0.10f else 0.06f),
                0.42f to Lunar.colors.veil.copy(alpha = 0.045f),
                1f to Color.Transparent,
                center = corner, radius = w * 0.95f,
            )
            val hazeR = w * 0.9f
            val hazeBand = Brush.radialGradient(
                0f to Lunar.colors.veil.copy(alpha = 0.09f), 0.5f to Lunar.colors.dusk.copy(alpha = 0.035f), 1f to Color.Transparent,
                center = Offset.Zero, radius = hazeR,
            )
            val mist = Brush.verticalGradient(
                0f to Color.Transparent, 0.6f to Lunar.colors.navy.copy(alpha = 0.35f), 1f to Lunar.colors.navy.copy(alpha = 0.85f),
                startY = h * 0.62f, endY = h,
            )
            onDrawBehind {
                drawRect(Lunar.brush.sky)
                drawRect(bloom)
                // The haze: a wide soft oval laid diagonally across the sky.
                withTransform({
                    translate(w * 0.45f, h * 0.38f)
                    rotate(if (rtl) 28f else -28f, Offset.Zero)
                    scale(1f, 0.32f, Offset.Zero)
                }) { drawCircle(hazeBand, hazeR, Offset.Zero) }
                stars.forEach { (p, rad, c) -> drawCircle(c, rad, p) }
                drawRect(mist)
            }
        },
    )
}

/** For custom rows that cannot use a Column-based LunarCard. */
@Composable
internal fun Modifier.panelSurface(shape: Shape = Lunar.shapes.card, color: Color = Lunar.colors.panel): Modifier =
    if (Themes.universe) universeGlass(Lunar.shapes.card, GlassKind.Frosted) else clip(shape).background(color)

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
        CardTone.Accent -> if (Themes.harbor) Color(0xFF243332) else Lunar.colors.panelHigh
        CardTone.Danger -> Lunar.colors.dangerDeep
        CardTone.Success -> Lunar.colors.successDeep
    }
    val edge: Brush = when (tone) {
        CardTone.Danger -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.danger.copy(alpha = 0.30f))
        CardTone.Success -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.success.copy(alpha = 0.22f))
        CardTone.Accent -> if (Themes.harbor) androidx.compose.ui.graphics.SolidColor(Lunar.colors.nova.copy(alpha = .46f)) else Lunar.brush.cardRim
        else -> Lunar.brush.cardRim
    }
    // Lunar Soul: a card catches the moonlight, brighter at its upper edge and a shade deeper toward the bottom.
    // Harbor: flat, with a firmer rim.
    var m = if (Themes.universe) {
        // Pocket Universe: frosted matte glass; warnings and successes keep a visible tint.
        val pane = modifier.fillMaxWidth().universeGlass(shape, if (tone == CardTone.Matte) GlassKind.Smoked else GlassKind.Frosted)
        when {
            tone == CardTone.Danger || tone == CardTone.Success || color != null -> pane.background(fill.copy(alpha = 0.46f)).border(1.dp, edge, shape)
            tone == CardTone.Accent -> pane.border(1.dp, Lunar.colors.nova.copy(alpha = 0.36f), shape)
            else -> pane
        }
    } else if (Themes.harbor) modifier.clip(shape).background(fill).border(1.dp, edge, shape)
    else modifier.clip(shape).background(fill)
        .drawBehind { drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.025f), 1f to Color.Black.copy(alpha = 0.10f))) }
        .border(0.8.dp, edge, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
    }
}

/** A small round well for a leading icon in a row or card. */
@Composable
fun IconWell(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Lunar.colors.panelTop, content: @Composable () -> Unit) {
    Box(
        if (Themes.universe) modifier.size(size).universeGlass(Lunar.shapes.small)
        else if (Themes.harbor) modifier.size(size).clip(Lunar.shapes.pill).background(color).border(1.dp, Lunar.colors.rim, Lunar.shapes.pill)
        else modifier.size(size).clip(Lunar.shapes.small).background(color)
            .background(Brush.radialGradient(listOf(Lunar.colors.silver.copy(alpha = 0.12f), Color.Transparent)))
            .border(0.8.dp, Lunar.brush.rim, Lunar.shapes.small),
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
    if (Themes.universe) {
        Row(
            modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)
                .universeGlass(Lunar.shapes.card).heightIn(min = 60.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navigationIcon()
            Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                CompositionLocalProvider(LocalTextStyle provides Lunar.type.title, LocalContentColor provides Lunar.colors.text) { title() }
            }
            CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { actions() }
            LiveSkyPreview(Modifier.size(52.dp).clip(Lunar.shapes.small), miniature = true)
        }
        return
    }
    val base = if (glass) modifier.glass(androidx.compose.ui.graphics.RectangleShape, rim = false) else modifier
    if (Themes.harbor) { HarborTopBar(title, base, navigationIcon, actions); return }
    Column(base.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 6.dp),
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

/** Harbor's backdrop: still bathymetric contours around the edges of the reading surface. */
@Composable
private fun HarborWater(modifier: Modifier, moon: Boolean) {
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

/** Harbor's page top: a small "نوفا" line over the title, and a compass rule underneath. */
@Composable
private fun HarborTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().background(Lunar.colors.sky)) {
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
