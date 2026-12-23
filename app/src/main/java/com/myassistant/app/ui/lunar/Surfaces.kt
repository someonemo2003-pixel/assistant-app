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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import com.myassistant.app.ui.universe.universeGlass
import com.myassistant.app.ui.universe.LiveSkyPreview
import com.myassistant.app.ui.universe.GlassKind

// The sky, glass, cards, the top bar and the page frame.

/** The blur source of the current screen, when it has one; glass surfaces blur what lies under them. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** The only Haze source is the still star field. */
@Composable
fun Modifier.glass(shape: Shape): Modifier = universeGlass(shape, GlassKind.Smoked, LocalHaze.current)

/** A floating surface's soft, long shadow (no hard Material elevation). */
fun Modifier.floating(shape: Shape, depth: Dp = 18.dp): Modifier =
    this.shadow(depth, shape, clip = false, ambientColor = Color(0xFF000000), spotColor = Color(0xFF02040A))

/** Standalone protection activities have no chat controller or animated scene. */
@Composable
fun SkyBackdrop() {
    Box(Modifier.fillMaxSize().background(Lunar.brush.sky))
}

/** For custom rows that cannot use a Column-based LunarCard. */
@Composable
internal fun Modifier.panelSurface(shape: Shape = Lunar.shapes.card, color: Color = Lunar.colors.panel): Modifier =
    universeGlass(shape, GlassKind.Frosted).background(color.copy(alpha = 0.18f))

enum class CardTone { Matte, Raised, Accent, Danger, Success }

/** A wide graphite card with a hairline rim. [onClick] makes the whole card pressable. */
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
    val edge: Brush = when (tone) {
        CardTone.Danger -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.danger.copy(alpha = 0.30f))
        CardTone.Success -> androidx.compose.ui.graphics.SolidColor(Lunar.colors.success.copy(alpha = 0.22f))
        else -> Lunar.brush.cardRim
    }
    val pane = modifier.fillMaxWidth().universeGlass(shape, if (tone == CardTone.Matte) GlassKind.Smoked else GlassKind.Frosted)
    var m = when {
        tone == CardTone.Danger || tone == CardTone.Success || color != null -> pane.background(fill.copy(alpha = 0.46f)).border(1.dp, edge, shape)
        tone == CardTone.Accent -> pane.border(1.dp, Lunar.colors.nova.copy(alpha = 0.36f), shape)
        else -> pane
    }
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.text) { content() }
    }
}

/** A small round well for a leading icon in a row or card. */
@Composable
fun IconWell(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Lunar.colors.panelTop, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).universeGlass(Lunar.shapes.small).background(color.copy(alpha = 0.20f)),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides Lunar.colors.accent) { content() }
    }
}

/**
 * The top of a page: a strip under the status bar with the back arrow, the title and actions.
 */
@Composable
fun LunarTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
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
