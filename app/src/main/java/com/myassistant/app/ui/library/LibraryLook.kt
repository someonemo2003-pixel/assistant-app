package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Same swatch order in the chooser, stored colour index and native spans. */
internal val libraryLook = with(Lunar.colors) {
    ReaderLook(
        text = text, muted = accent, heading = text, link = success, quoteBar = success, codeBack = panelHigh,
        highlights = folderTones.map { lerp(obsidian, it, .31f) },
        note = nova, hit = lerp(navy, nova, .22f), currentHit = lerp(successDeep, success, .36f),
        selection = silver.copy(alpha = .33f), paragraphGap = 14.dp,
    )
}

@Composable
internal fun ReadingPreferences(style: ReaderStyle, set: (ReaderStyle) -> Unit, dismiss: () -> Unit) {
    LibraryForm("شكل القراءة", dismiss) {
        Text("فصل صغير من دفتر الرحلة", style = Lunar.type.body.copy(
            fontFamily = when (style.font) {
                ReaderFont.PLEX -> Lunar.font
                ReaderFont.SYSTEM_SERIF -> FontFamily.Serif
                ReaderFont.SYSTEM -> FontFamily.Default
            },
            fontSize = style.size.sp, lineHeight = (style.size * style.line).sp))
        SectionHeading("الخط")
        for (font in ReaderFont.entries) {
            Option(when (font) {
                ReaderFont.PLEX -> "خط نوفا"
                ReaderFont.SYSTEM_SERIF -> "كلاسيكي"
                ReaderFont.SYSTEM -> "خط الجهاز"
            }, style.font == font) { set(style.copy(font = font)) }
        }
        Adjustment("حجم الخط", style.size.toString(), style.size > ReaderStyle.SIZES.first, style.size < ReaderStyle.SIZES.last) {
            set(style.copy(size = (style.size + it).coerceIn(ReaderStyle.SIZES)))
        }
        val tenths = (style.line * 10).roundToInt()
        Adjustment("تباعد السطور", "${tenths / 10}٫${tenths % 10}", style.line > ReaderStyle.LINES.start,
            style.line < ReaderStyle.LINES.endInclusive) {
            set(style.copy(line = ((tenths + it) / 10f).coerceIn(ReaderStyle.LINES)))
        }
        Option("الرجوع للشكل الأصلي") { set(ReaderStyle()) }
        LibraryButton("تم", dismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Adjustment(label: String, value: String, less: Boolean, more: Boolean, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = Lunar.type.bodySmall)
        LibraryIcon(NovaIcons.Minus, "تقليل $label", { change(-1) }, less)
        Text(value, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Lunar.type.headingSmall)
        LibraryIcon(NovaIcons.Add, "زيادة $label", { change(1) }, more)
    }
}
