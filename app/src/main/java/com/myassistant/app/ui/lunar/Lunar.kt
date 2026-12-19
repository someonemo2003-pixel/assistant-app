package com.myassistant.app.ui.lunar

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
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

    /** The palette. Six brand colours, plus the few tints the interface needs around them. */
    object colors {
        // Brand
        val obsidian = Color(0xFF090D16)   // Obsidian Night: the sky
        val navy = Color(0xFF111B2B)       // Midnight Navy: panels
        val silver = Color(0xFFC5CFDA)     // Moonlit Silver: main text, primary fill
        val mist = Color(0xFF8999AD)       // Lunar Mist: secondary text, idle icons
        val dusk = Color(0xFF647C98)       // Dusty Blue: your messages, focus, selection
        val veil = Color(0xFF77758D)       // Muted Lavender: Nova's own accents

        // Surfaces, from deepest to closest
        val sky = obsidian
        val panel = navy
        val panelHigh = Color(0xFF172438)
        val panelTop = Color(0xFF1E2D44)
        val well = Color(0xFF0D1420)        // inside of fields

        // Text and icons
        val text = Color(0xFFDCE3EB)        // silver lifted slightly for long reading
        val textMuted = mist
        val textFaint = Color(0xFF5C6B7F)
        val onLight = obsidian               // text on a silver fill

        // Accents
        val accent = Color(0xFF9FB3CB)       // dusty blue, light enough for text on the sky
        val accentDeep = dusk
        val nova = Color(0xFFA8A6BF)         // lavender, light enough for text
        val novaDeep = veil
        val bubble = Color(0xFF2A3B53)       // your message: dusty blue deepened into the night

        // States (muted, never neon)
        val danger = Color(0xFFD9A3A3)
        val dangerDeep = Color(0xFF3A2228)
        val success = Color(0xFF9DBFAE)
        val successDeep = Color(0xFF1C3029)
        val warning = Color(0xFFD6C29A)

        // Light on edges
        val rim = Color.White.copy(alpha = 0.10f)
        val rimStrong = Color.White.copy(alpha = 0.16f)
        val line = Color(0xFF223047)
        val scrim = Color(0xCC05080E)
        val glass = navy.copy(alpha = 0.62f)
    }

    object brush {
        /** The night sky: obsidian above, navy low on the screen, with a faint lavender haze at the very bottom. */
        val sky = Brush.verticalGradient(
            0f to colors.obsidian,
            0.55f to Color(0xFF0C1220),
            0.86f to colors.navy,
            1f to Color(0xFF181A2C),
        )

        /** The top-lit edge of a glass surface. */
        val rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.02f))

        /** Polished moonstone, for the main action and chosen chips. */
        val moonstone = Brush.verticalGradient(0f to Color(0xFFEEF2F6), 0.52f to Color(0xFFC3CDD9), 1f to Color(0xFF9FAEC0))

        /** A translucent pane for quiet buttons and resting chips. */
        val pane = Brush.verticalGradient(0f to Color(0x8C22324B), 1f to Color(0x8C111B2B))

        /** Muted rose, for actions that can't be undone. */
        val rose = Brush.verticalGradient(0f to Color(0x73966068), 1f to Color(0x80623A42))

        /** A card's edge, lit from the top corner and fading round the sides. */
        val cardRim = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.26f), 0.38f to Color.White.copy(alpha = 0.05f), 1f to Color(0x2E77758D),
        )

        /** Primary fill: moonlit silver with a soft top light. */
        val moon = Brush.verticalGradient(0f to Color(0xFFDDE4EC), 1f to Color(0xFFB4C0CE))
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

    /** Seven styles, not fifteen. */
    object type {
        val display = style(30, 40, FontWeight.Light, -0.01)
        val title = style(20, 28, FontWeight.Medium)
        val heading = style(17, 26, FontWeight.Medium)
        val headingSmall = style(15, 22, FontWeight.Medium)
        val body = style(16, 27, FontWeight.Normal)
        val bodyMid = style(15, 24, FontWeight.Normal)
        val bodySmall = style(14, 21, FontWeight.Normal)
        val label = style(13, 18, FontWeight.Medium, 0.01)
        val micro = style(11, 15, FontWeight.Medium, 0.03)
    }

    /** Corners that are Nova's own: never Material's 12 / 16 / 28 scale. */
    object shapes {
        val chip = RoundedCornerShape(10.dp)
        val small = RoundedCornerShape(14.dp)
        val card = RoundedCornerShape(18.dp)
        val panel = RoundedCornerShape(22.dp)
        val composer = RoundedCornerShape(26.dp)
        val sheet = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        val pill = RoundedCornerShape(50)
    }

    /** A 4 dp grid. */
    object space {
        val xs = 4.dp
        val s = 8.dp
        val m = 12.dp
        val l = 16.dp
        val xl = 20.dp
        val xxl = 28.dp
        val huge = 40.dp
    }
}

/** The colour text and icons take when nothing else is said. */
val LocalContentColor = compositionLocalOf { Lunar.colors.text }

/** The text style [Text] uses when nothing else is said. */
val LocalTextStyle = compositionLocalOf { Lunar.type.body }

/** True inside a surface drawn as glass, so children can soften themselves. */
val LocalOnGlass = staticCompositionLocalOf { false }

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
