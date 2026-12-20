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
 * The values follow the look picked in Settings ([Themes]): Lunar Soul (a quiet light in a midnight sky) or Harbor.
 */
object Lunar {

    /** The colours of one look. Lunar Soul: six brand colours plus the few tints around them. */
    class Palette(
        val obsidian: Color, val navy: Color, val silver: Color, val mist: Color, val dusk: Color, val veil: Color,
        val panelHigh: Color, val panelTop: Color, val well: Color,
        val text: Color, val textFaint: Color, val accent: Color, val nova: Color,
        val danger: Color, val dangerDeep: Color, val success: Color, val successDeep: Color,
        val rim: Color, val line: Color, val scrim: Color, val glass: Color,
    )

    private val lunarPalette = Palette(
        obsidian = Color(0xFF090D16),   // Obsidian Night: the sky
        navy = Color(0xFF111B2B),       // Midnight Navy: panels
        silver = Color(0xFFC5CFDA),     // Moonlit Silver: main text, primary fill
        mist = Color(0xFF8999AD),       // Lunar Mist: secondary text, idle icons
        dusk = Color(0xFF647C98),       // Dusty Blue: your messages, focus, selection
        veil = Color(0xFF77758D),       // Muted Lavender: Nova's own accents
        panelHigh = Color(0xFF172438),
        panelTop = Color(0xFF1E2D44),
        well = Color(0xFF0D1420),       // inside of fields
        text = Color(0xFFDCE3EB),       // silver lifted slightly for long reading
        textFaint = Color(0xFF5C6B7F),
        accent = Color(0xFF9FB3CB),     // dusty blue, light enough for text on the sky
        nova = Color(0xFFA8A6BF),       // lavender, light enough for text
        danger = Color(0xFFD9A3A3),
        dangerDeep = Color(0xFF3A2228),
        success = Color(0xFF9DBFAE),
        successDeep = Color(0xFF1C3029),
        rim = Color.White.copy(alpha = 0.10f),
        line = Color(0xFF223047),
        scrim = Color(0xCC05080E),
        glass = Color(0xFF111B2B).copy(alpha = 0.62f),
    )

    /** Harbor: deep water, celadon and lantern light. All text tokens include their final opacity. */
    private val harborPalette = Palette(
        obsidian = Color(0xFF061316),
        navy = Color(0xFF0D2326),
        silver = Color(0xFFFFDBA0),
        mist = Color(0xFFA9C2BF),
        dusk = Color(0xFF377875),
        veil = Color(0xFFB48452),
        panelHigh = Color(0xFF133034),
        panelTop = Color(0xFF1E4142),
        well = Color(0xFF071B1F),
        text = Color(0xFFF7F3E8),
        textFaint = Color(0xFF8AA5A4),
        accent = Color(0xFF99E2D5),
        nova = Color(0xFFFFDBA0),
        danger = Color(0xFFFFAF9F),
        dangerDeep = Color(0xFF3A2223),
        success = Color(0xFF9DE4B6),
        successDeep = Color(0xFF123128),
        rim = Color(0x3397D0C3),
        line = Color(0xFF2B4A4B),
        scrim = Color(0xDE02090B),
        glass = Color(0xFF0D2326).copy(alpha = 0.94f),
    )

    /**
     * Pocket Universe: calm neutral dark, not blue. Space Charcoal, Lunar Graphite, Smoky Grey, Soft Slate,
     * Lunar Silver, Pearl White and Dusty Violet. Coral Red (#F26368) is not a token: it belongs to the spacecraft only.
     */
    private val universePalette = Palette(
        obsidian = Color(0xFF101216),   // Space Charcoal: the base
        navy = Color(0xFF1C1F25),       // Lunar Graphite: surfaces
        silver = Color(0xFFB9BEC6),     // Lunar Silver: moon, icons, primary fill
        mist = Color(0xFF9EA2AA),       // secondary text (Soft Slate lifted for contrast on the sky)
        dusk = Color(0xFF41464E),       // Soft Slate: details, your messages' edge, selection
        veil = Color(0xFF777482),       // Dusty Violet: minor accents
        panelHigh = Color(0xFF292D33),  // Smoky Grey: cards
        panelTop = Color(0xFF33373E),
        well = Color(0xFF15171B),
        text = Color(0xFFE4E2DE),       // Pearl White
        textFaint = Color(0xFF80848C),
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

    private val p: Palette get() = when (Themes.current) {
        NovaTheme.LunarSoul -> lunarPalette
        NovaTheme.Harbor -> harborPalette
        NovaTheme.Universe -> universePalette
    }

    /** A look's colours without switching to it (for the previews in the theme picker). */
    fun paletteOf(theme: NovaTheme): Palette = when (theme) {
        NovaTheme.LunarSoul -> lunarPalette
        NovaTheme.Harbor -> harborPalette
        NovaTheme.Universe -> universePalette
    }

    object colors {
        val obsidian get() = p.obsidian
        val navy get() = p.navy
        val silver get() = p.silver
        val mist get() = p.mist
        val dusk get() = p.dusk
        val veil get() = p.veil
        val sky get() = p.obsidian
        val panel get() = p.navy
        val panelHigh get() = p.panelHigh
        val panelTop get() = p.panelTop
        val well get() = p.well
        val text get() = p.text
        val textMuted get() = p.mist
        val textFaint get() = p.textFaint
        val onLight get() = p.obsidian       // text on a silver (or lantern) fill
        val accent get() = p.accent
        val nova get() = p.nova
        val novaDeep get() = p.veil
        val danger get() = p.danger
        val dangerDeep get() = p.dangerDeep
        val success get() = p.success
        val successDeep get() = p.successDeep
        val rim get() = p.rim
        val line get() = p.line
        val scrim get() = p.scrim
        val glass get() = p.glass
    }

    class Brushes(val sky: Brush, val rim: Brush, val moonstone: Brush, val pane: Brush, val rose: Brush, val cardRim: Brush)

    private val lunarBrushes = Brushes(
        /** The night sky: obsidian above, navy low on the screen, with a faint lavender haze at the very bottom. */
        sky = Brush.verticalGradient(
            0f to lunarPalette.obsidian, 0.55f to Color(0xFF0C1220), 0.86f to lunarPalette.navy, 1f to Color(0xFF181A2C),
        ),
        /** The top-lit edge of a glass surface. */
        rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.02f)),
        /** Polished moonstone, for the main action and chosen chips. */
        moonstone = Brush.verticalGradient(0f to Color(0xFFEEF2F6), 0.52f to Color(0xFFC3CDD9), 1f to Color(0xFF9FAEC0)),
        /** A translucent pane for quiet buttons and resting chips. */
        pane = Brush.verticalGradient(0f to Color(0x8C22324B), 1f to Color(0x8C111B2B)),
        /** Muted rose, for actions that can't be undone. */
        rose = Brush.verticalGradient(0f to Color(0x73966068), 1f to Color(0x80623A42)),
        /** A card's edge, lit from the top corner and fading round the sides. */
        cardRim = Brush.linearGradient(0f to Color.White.copy(alpha = 0.26f), 0.38f to Color.White.copy(alpha = 0.05f), 1f to Color(0x2E77758D)),
    )

    private val harborBrushes = Brushes(
        sky = Brush.verticalGradient(0f to Color(0xFF0E292D), 0.45f to harborPalette.obsidian, 1f to harborPalette.obsidian),
        rim = Brush.verticalGradient(listOf(harborPalette.line, harborPalette.rim)),
        moonstone = Brush.horizontalGradient(listOf(Color(0xFFFFCA87), Color(0xFFFFE6B9))),
        pane = Brush.horizontalGradient(listOf(harborPalette.navy, harborPalette.panelHigh)),
        rose = Brush.horizontalGradient(listOf(Color(0xFF763D39), Color(0xFF613233))),
        cardRim = Brush.verticalGradient(listOf(harborPalette.line, harborPalette.rim.copy(alpha = 0.08f))),
    )

    private val universeBrushes = Brushes(
        /** The base under the live sky (the sky itself is drawn by the scene). */
        sky = Brush.verticalGradient(0f to Color(0xFF0E1014), 0.6f to universePalette.obsidian, 1f to Color(0xFF131418)),
        /** Glass rim: a faint top light fading round the sides. */
        rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.15f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.03f)),
        /** Matte pearl ceramic, for the main action. */
        moonstone = Brush.verticalGradient(0f to Color(0xFFEDEBE7), 0.55f to Color(0xFFD9D7D3), 1f to Color(0xFFB9BEC6)),
        /** Smoked glass, for quiet buttons and resting chips. */
        pane = Brush.verticalGradient(0f to Color(0x9933373E), 1f to Color(0x991C1F25)),
        rose = Brush.verticalGradient(0f to Color(0x80704A4C), 1f to Color(0x80503438)),
        cardRim = Brush.linearGradient(0f to Color.White.copy(alpha = 0.20f), 0.4f to Color.White.copy(alpha = 0.05f), 1f to Color(0x26777482)),
    )

    object brush {
        private val b: Brushes get() = when (Themes.current) {
            NovaTheme.LunarSoul -> lunarBrushes
            NovaTheme.Harbor -> harborBrushes
            NovaTheme.Universe -> universeBrushes
        }
        val sky get() = b.sky
        val rim get() = b.rim
        val moonstone get() = b.moonstone
        val pane get() = b.pane
        val rose get() = b.rose
        val cardRim get() = b.cardRim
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

    class TypeSet(
        val display: TextStyle, val title: TextStyle, val heading: TextStyle, val headingSmall: TextStyle,
        val body: TextStyle, val bodyMid: TextStyle, val bodySmall: TextStyle, val label: TextStyle, val micro: TextStyle,
    )

    private val lunarType = TypeSet(
        display = style(30, 40, FontWeight.Light, -0.01),
        title = style(20, 28, FontWeight.Medium),
        heading = style(17, 26, FontWeight.Medium),
        headingSmall = style(15, 22, FontWeight.Medium),
        body = style(16, 27, FontWeight.Normal),
        bodyMid = style(15, 24, FontWeight.Normal),
        bodySmall = style(14, 21, FontWeight.Normal),
        label = style(13, 18, FontWeight.Medium, 0.01),
        micro = style(11, 15, FontWeight.Medium, 0.03),
    )

    private val harborType = TypeSet(
        display = style(32, 46, FontWeight.Medium),
        title = style(22, 32, FontWeight.SemiBold),
        heading = style(18, 28, FontWeight.SemiBold),
        headingSmall = style(15, 22, FontWeight.Medium),
        body = style(16, 28, FontWeight.Normal),
        bodyMid = style(15, 24, FontWeight.Normal),
        bodySmall = style(14, 21, FontWeight.Normal),
        label = style(13, 18, FontWeight.Medium),
        micro = style(12, 18, FontWeight.Medium),
    )

    /** Pocket Universe: light, airy weights with comfortable spacing. */
    private val universeType = TypeSet(
        display = style(28, 40, FontWeight.Light),
        title = style(19, 28, FontWeight.Normal, 0.01),
        heading = style(17, 26, FontWeight.Medium),
        headingSmall = style(15, 22, FontWeight.Medium),
        body = style(16, 28, FontWeight.Normal),
        bodyMid = style(15, 25, FontWeight.Normal),
        bodySmall = style(14, 22, FontWeight.Normal),
        label = style(13, 19, FontWeight.Medium, 0.01),
        micro = style(11, 16, FontWeight.Medium, 0.04),
    )

    object type {
        private val t: TypeSet get() = when (Themes.current) {
            NovaTheme.LunarSoul -> lunarType
            NovaTheme.Harbor -> harborType
            NovaTheme.Universe -> universeType
        }
        val display get() = t.display
        val title get() = t.title
        val heading get() = t.heading
        val headingSmall get() = t.headingSmall
        val body get() = t.body
        val bodyMid get() = t.bodyMid
        val bodySmall get() = t.bodySmall
        val label get() = t.label
        val micro get() = t.micro
    }

    class ShapeSet(
        val chip: RoundedCornerShape, val small: RoundedCornerShape, val card: RoundedCornerShape, val panel: RoundedCornerShape,
        val composer: RoundedCornerShape, val sheet: RoundedCornerShape, val pill: RoundedCornerShape,
    )

    /** Lunar Soul's corners are its own: never Material's 12 / 16 / 28 scale. */
    private val lunarShapes = ShapeSet(
        chip = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), card = RoundedCornerShape(18.dp),
        panel = RoundedCornerShape(22.dp), composer = RoundedCornerShape(26.dp),
        sheet = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), pill = RoundedCornerShape(50),
    )

    private val harborShapes = ShapeSet(
        chip = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), card = RoundedCornerShape(20.dp, 6.dp, 20.dp, 6.dp),
        panel = RoundedCornerShape(24.dp), composer = RoundedCornerShape(24.dp),
        sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), pill = RoundedCornerShape(50),
    )

    /** Pocket Universe: soft-bevelled slabs, rectangular rather than pill-like. */
    private val universeShapes = ShapeSet(
        chip = RoundedCornerShape(12.dp), small = RoundedCornerShape(14.dp), card = RoundedCornerShape(20.dp),
        panel = RoundedCornerShape(24.dp), composer = RoundedCornerShape(22.dp),
        sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), pill = RoundedCornerShape(50),
    )

    object shapes {
        private val s: ShapeSet get() = when (Themes.current) {
            NovaTheme.LunarSoul -> lunarShapes
            NovaTheme.Harbor -> harborShapes
            NovaTheme.Universe -> universeShapes
        }
        val chip get() = s.chip
        val small get() = s.small
        val card get() = s.card
        val panel get() = s.panel
        val composer get() = s.composer
        val sheet get() = s.sheet
        val pill get() = s.pill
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
