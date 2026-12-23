package com.myassistant.app.ui.lunar

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.myassistant.app.R

/**
 * Nova's design system. Every screen takes its colours, type and shapes from here, never from raw values.
 */
object Lunar {

    /** Pocket Universe palette with shared semantic roles. */
    class Palette(
        val obsidian: Color, val navy: Color, val silver: Color, val mist: Color, val dusk: Color, val veil: Color,
        val panelHigh: Color, val panelTop: Color, val well: Color,
        val text: Color, val textFaint: Color, val accent: Color, val nova: Color,
        val danger: Color, val dangerDeep: Color, val success: Color, val successDeep: Color,
        val rim: Color, val line: Color, val scrim: Color, val glass: Color,
    ) {
        val sky get() = obsidian
        val panel get() = navy
        val textMuted get() = mist
        val onLight get() = obsidian
        val novaDeep get() = veil
    }

    /**
     * Pocket Universe: calm neutral dark, not blue. Space Charcoal, Lunar Graphite, Smoky Grey, Soft Slate,
     * Lunar Silver, Pearl White and Dusty Violet. Coral Red (#F26368) is not a token: it belongs to the spacecraft only.
     */
    val colors = Palette(
        obsidian = Color(0xFF101216),   // Space Charcoal: the base
        navy = Color(0xFF1C1F25),       // Lunar Graphite: surfaces
        silver = Color(0xFFB9BEC6),     // Lunar Silver: moon, icons, primary fill
        mist = Color(0xFFB0B4BD),       // secondary text (Soft Slate lifted for contrast on the sky)
        dusk = Color(0xFF41464E),       // Soft Slate: details, your messages' edge, selection
        veil = Color(0xFF777482),       // Dusty Violet: minor accents
        panelHigh = Color(0xFF292D33),  // Smoky Grey: cards
        panelTop = Color(0xFF33373E),
        well = Color(0xFF15171B),
        text = Color(0xFFE4E2DE),       // Pearl White
        textFaint = Color(0xFFA5A9B1),
        accent = Color(0xFFCFD2D8),     // a lighter silver for text-sized accents
        nova = Color(0xFFB4B1BE),       // Dusty Violet, lifted to read as text
        danger = Color(0xFFE3A6A2),
        dangerDeep = Color(0xFF35262A),
        success = Color(0xFFA9C4B4),
        successDeep = Color(0xFF1F2A26),
        rim = Color.White.copy(alpha = 0.09f),
        line = Color(0xFF2E3238),
        scrim = Color(0xD90A0B0E),
        glass = Color(0xFF1C1F25).copy(alpha = 0.66f),
    )

    class Brushes(val sky: Brush, val rim: Brush, val moonstone: Brush, val pane: Brush, val rose: Brush, val cardRim: Brush)

    val brush = Brushes(
        /** The base under the live sky (the sky itself is drawn by the scene). */
        sky = Brush.verticalGradient(0f to Color(0xFF0E1014), 0.6f to colors.obsidian, 1f to Color(0xFF131418)),
        /** Glass rim: a faint top light fading round the sides. */
        rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.15f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.03f)),
        /** Matte pearl ceramic, for the main action. */
        moonstone = Brush.verticalGradient(0f to Color(0xFFFAF8F4), 0.52f to Color(0xFFD9D7D3), 1f to Color(0xFFAFB3BF)),
        /** Smoked glass, for quiet buttons and resting chips. */
        pane = Brush.verticalGradient(0f to Color(0x9933373E), 1f to Color(0x991C1F25)),
        rose = Brush.verticalGradient(0f to Color(0x80704A4C), 1f to Color(0x80503438)),
        cardRim = Brush.linearGradient(0f to Color.White.copy(alpha = 0.20f), 0.4f to Color.White.copy(alpha = 0.05f), 1f to Color(0x26777482)),
    )

    /** IBM Plex Sans Arabic: one family for Arabic and English, so mixed lines keep one rhythm. */
    val font = FontFamily(
        Font(R.font.plex_arabic_light, FontWeight.Light),
        Font(R.font.plex_arabic_regular, FontWeight.Normal),
        Font(R.font.plex_arabic_medium, FontWeight.Medium),
        Font(R.font.plex_arabic_semibold, FontWeight.SemiBold),
        Font(R.font.plex_arabic_bold, FontWeight.Bold),
    )

    private val trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    private fun style(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) = TextStyle(
        fontFamily = font, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
        letterSpacing = spacing.em, lineHeightStyle = trim,
        // Each paragraph follows its own first strong letter: English lines read left to right inside the Arabic app.
        textDirection = androidx.compose.ui.text.style.TextDirection.Content,
    )

    class TypeSet(
        val display: TextStyle, val title: TextStyle, val heading: TextStyle, val headingSmall: TextStyle,
        val body: TextStyle, val bodyMid: TextStyle, val bodySmall: TextStyle, val label: TextStyle, val micro: TextStyle,
    )

    /** Pocket Universe: light, airy weights with comfortable spacing. */
    val type = TypeSet(
        display = style(28, 40, FontWeight.Light),
        title = style(21, 30, FontWeight.SemiBold),
        heading = style(18, 28, FontWeight.SemiBold),
        headingSmall = style(15, 22, FontWeight.Medium),
        body = style(16, 28, FontWeight.Normal),
        bodyMid = style(15, 25, FontWeight.Normal),
        bodySmall = style(14, 22, FontWeight.Normal),
        label = style(13, 19, FontWeight.Medium, 0.01),
        micro = style(12, 18, FontWeight.Medium, 0.01),
    )

    class ShapeSet(
        val chip: RoundedCornerShape, val small: RoundedCornerShape, val card: RoundedCornerShape, val panel: RoundedCornerShape,
        val composer: RoundedCornerShape, val sheet: RoundedCornerShape, val pill: RoundedCornerShape,
    )

    /** Pocket Universe: soft-bevelled slabs, rectangular rather than pill-like. */
    val shapes = ShapeSet(
        chip = RoundedCornerShape(12.dp), small = RoundedCornerShape(14.dp), card = RoundedCornerShape(20.dp),
        panel = RoundedCornerShape(24.dp), composer = RoundedCornerShape(22.dp),
        sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), pill = RoundedCornerShape(50),
    )

}

/** The colour text and icons take when nothing else is said. */
val LocalContentColor = compositionLocalOf { Lunar.colors.text }

/** The text style [Text] uses when nothing else is said. */
val LocalTextStyle = compositionLocalOf { Lunar.type.body }

/** Applies Pocket Universe throughout the app: text, selection colours and the press feedback (no ripple anywhere). */
@Composable
fun LunarTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalContentColor provides Lunar.colors.text,
        LocalTextStyle provides Lunar.type.body,
        LocalIndication provides MoonlightIndication,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = Lunar.colors.accent,
            backgroundColor = Lunar.colors.dusk.copy(alpha = 0.45f),
        ),
        content = content,
    )
}
