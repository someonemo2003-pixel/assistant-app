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
 * Lunar Soul: Nova's own design system. A quiet light source in a midnight sky.
 * Every screen takes its colours, type, shapes and spacing from here, never from raw values.
 */
object Lunar {

    // Deep water, celadon and lantern light. All text tokens include their final opacity.
    object colors {
        val obsidian = Color(0xFF061316)
        val navy = Color(0xFF0D2326)
        val silver = Color(0xFFFFDBA0)
        val mist = Color(0xFFA9C2BF)
        val dusk = Color(0xFF377875)
        val veil = Color(0xFFB48452)
        val sky = obsidian
        val panel = navy
        val panelHigh = Color(0xFF133034)
        val panelTop = Color(0xFF1E4142)
        val well = Color(0xFF071B1F)
        val text = Color(0xFFF7F3E8)
        val textMuted = mist
        val textFaint = Color(0xFF8AA5A4)
        val onLight = obsidian
        val accent = Color(0xFF99E2D5)
        val nova = silver
        val novaDeep = veil
        val danger = Color(0xFFFFAF9F)
        val dangerDeep = Color(0xFF3A2223)
        val success = Color(0xFF9DE4B6)
        val successDeep = Color(0xFF123128)
        val rim = Color(0x3397D0C3)
        val line = Color(0xFF2B4A4B)
        val scrim = Color(0xDE02090B)
        val glass = navy.copy(alpha = 0.94f)
    }

    object brush {
        val sky = Brush.verticalGradient(0f to Color(0xFF0E292D), 0.45f to colors.sky, 1f to colors.sky)
        val rim = Brush.verticalGradient(listOf(colors.line, colors.rim))
        val moonstone = Brush.horizontalGradient(listOf(Color(0xFFFFCA87), Color(0xFFFFE6B9)))
        val pane = Brush.horizontalGradient(listOf(colors.panel, colors.panelHigh))
        val rose = Brush.horizontalGradient(listOf(Color(0xFF763D39), Color(0xFF613233)))
        val cardRim = Brush.verticalGradient(listOf(colors.line, colors.rim.copy(alpha = 0.08f)))
    }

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

    object type {
        val display = style(32, 46, FontWeight.Medium)
        val title = style(22, 32, FontWeight.SemiBold)
        val heading = style(18, 28, FontWeight.SemiBold)
        val headingSmall = style(15, 22, FontWeight.Medium)
        val body = style(16, 28, FontWeight.Normal)
        val bodyMid = style(15, 24, FontWeight.Normal)
        val bodySmall = style(14, 21, FontWeight.Normal)
        val label = style(13, 18, FontWeight.Medium)
        val micro = style(12, 18, FontWeight.Medium)
    }

    object shapes {
        val chip = RoundedCornerShape(8.dp)
        val small = RoundedCornerShape(12.dp)
        val card = RoundedCornerShape(20.dp, 6.dp, 20.dp, 6.dp)
        val panel = RoundedCornerShape(24.dp)
        val composer = RoundedCornerShape(24.dp)
        val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        val pill = RoundedCornerShape(50)
    }
}

/** The colour text and icons take when nothing else is said. */
val LocalContentColor = compositionLocalOf { Lunar.colors.text }

/** The text style [Text] uses when nothing else is said. */
val LocalTextStyle = compositionLocalOf { Lunar.type.body }

/** Puts Lunar Soul around the app: text, selection colours and the press feedback (no ripple anywhere). */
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
