package com.myassistant.app.ui.universe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.Lunar
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** The glass materials of the look. */
enum class GlassKind {
    /** Darker smoked glass: your messages, the composer, navigation. */
    Smoked,
    /** Lighter frosted matte glass: cards, tools, permission and confirmation panels. */
    Frosted,
    /** Nearly opaque smoked glass for panels that open over other glass (the navigation panel): busy layers under
     *  a see-through panel turn it into noise. */
    Sheet,
}

/**
 * Pocket Universe glass, built in layers: a real backdrop blur where the screen offers a blur source (RenderEffect,
 * through the blur library Nova already uses) or a static matte fill in battery saver; a soft top bevel and a shade at
 * the bottom edge (a little visible thickness); a diffused inner rim; and a faint rim light, brighter above.
 * No chrome highlights, no bloom, nothing over the text itself.
 */
@Composable
fun Modifier.universeGlass(shape: Shape, kind: GlassKind = GlassKind.Smoked, haze: HazeState? = null): Modifier {
    val opacity = UniverseSettings.glassOpacity
    val saving = UniverseSettings.saving
    val tint = when (kind) {
        GlassKind.Smoked -> Lunar.colors.panel.copy(alpha = 0.66f + 0.27f * opacity)
        GlassKind.Frosted -> Lunar.colors.panelHigh.copy(alpha = 0.66f + 0.26f * opacity)
        GlassKind.Sheet -> Lunar.colors.panel.copy(alpha = 0.97f)
    }
    val style = remember(tint) {
        HazeStyle(backgroundColor = Lunar.colors.sky, tint = HazeTint(tint), blurRadius = 16.dp, noiseFactor = 0.012f)
    }
    val base = this.clip(shape)
    val filled = if (haze != null && !saving) base.hazeEffect(state = haze, style = style) else base.background(tint)
    return filled.drawWithCache {
        val bevel = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (kind == GlassKind.Frosted) 0.055f else 0.04f),
            0.22f to Color.White.copy(alpha = 0.012f),
            0.7f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.12f),
        )
        val outline = shape.createOutline(size, layoutDirection, this)
        val inner = Stroke(3.dp.toPx())
        val innerBrush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 1f to Color.Transparent)
        val edge = Brush.horizontalGradient(
            0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.16f), 1f to Color.Transparent,
            startX = size.width * 0.18f, endX = size.width * 0.82f,
        )
        onDrawBehind {
            drawRect(bevel)
            drawOutline(outline, innerBrush, style = inner)
            drawLine(edge, Offset(size.width * 0.18f, 0.8.dp.toPx()), Offset(size.width * 0.82f, 0.8.dp.toPx()), 1.dp.toPx())
        }
    }.border(0.8.dp, Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 1f to Color.White.copy(alpha = 0.04f)), shape)
}

/**
 * Tells the scene that this element occupies its bounds, so the moon looks for free sky elsewhere. Cheap: the scene
 * only compares rectangles and re-places the moon after the layout has been still for a moment.
 */
@Composable
fun Modifier.occupies(key: String): Modifier {
    DisposableEffect(key) { onDispose { UniverseScene.occupy(key, null) } }
    return this.onGloballyPositioned { c ->
        val r = c.boundsInRoot()
        UniverseScene.occupy(key, Area(r.left, r.top, r.right, r.bottom))
    }
}
