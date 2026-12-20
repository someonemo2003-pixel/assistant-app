package com.myassistant.app.ui.universe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.Lunar
import com.myassistant.app.ui.lunar.LunarCard
import com.myassistant.app.ui.lunar.LunarDivider
import com.myassistant.app.ui.lunar.LunarSwitch
import com.myassistant.app.ui.lunar.SectionHeading
import com.myassistant.app.ui.lunar.Text
import kotlin.math.roundToInt

/**
 * "كوني": the Pocket Universe look's own settings, shown under Settings → المظهر only while the look is in use.
 * Sound is deliberately absent: this look has no audio.
 */
@androidx.annotation.RequiresApi(33)
@Composable
fun UniverseSettingsPanel() {
    val s = UniverseSettings
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("كوني", Modifier.padding(top = 10.dp))
        // Today's moon, in words (the look never relies on the picture alone).
        val phase = remember { MoonPhase.at(System.currentTimeMillis()) }
        Text(
            "قمر النهارده: ${(phase.illumination * 100).roundToInt()}٪ منوّر، ${if (phase.waxing) "بيزيد" else "بيقل"}. " +
                "الطور حقيقي ومحسوب من التاريخ والساعة، من غير موقعك.",
            style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, modifier = Modifier.padding(horizontal = 4.dp),
        )
        SectionHeading("الجرم السماوي")
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (body in CelestialBody.entries) {
                val chosen = s.body == body
                Column(
                    Modifier.weight(1f).clip(Lunar.shapes.small)
                        .background(if (chosen) Lunar.colors.dusk else Lunar.colors.panel)
                        .border(1.dp, if (chosen) Lunar.colors.accent else Lunar.colors.rim, Lunar.shapes.small)
                        .selectable(chosen, role = Role.RadioButton) { s.changeBody(body) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LiveSkyPreview(Modifier.fillMaxWidth().height(56.dp).clip(Lunar.shapes.small), body, miniature = true)
                    Text(body.label, style = Lunar.type.label, color = if (chosen) Lunar.colors.text else Lunar.colors.textMuted)
                }
            }
        }
        LiveSkyPreview(Modifier.fillMaxWidth().height(116.dp).clip(Lunar.shapes.card))
        LunarCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                SliderRow("كثافة النجوم", s.starDensity, 0.4f, 1.6f) { s.changeStarDensity(it) }
                SliderRow("سطوع السما والجرم", s.brightness, 0.6f, 1.3f) { s.changeBrightness(it) }
                SliderRow("قوة الحركة", s.motion, 0f, 1f) { s.changeMotion(it) }
                SliderRow("سرعة المركبة", s.spacecraftSpeed, 0.25f, 3f) { s.changeSpacecraftSpeed(it) }
                SliderRow("الزجاج: شفاف ← مطفي", s.glassOpacity, 0.5f, 1f) { s.changeGlassOpacity(it) }
                SliderRow(if (s.body == CelestialBody.Moon) "حجم القمر" else "حجم الجرم", s.moonSize, 0.7f, 1.4f) { s.changeMoonSize(it) }
            }
        }
        LunarCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SwitchRow(if (s.body == CelestialBody.Moon) "ثبّت القمر" else "ثبّت الجرم", "يفضل مكان ما حطيته (اسحبه بعد ضغطة طويلة)", s.pinMoon) { s.changePinMoon(it) }
                LunarDivider()
                SwitchRow("حركة المركبة", "الصاروخ بيلف في مداره وبيطلع جولات صغيرة", s.spacecraft) { s.changeSpacecraft(it) }
                LunarDivider()
                SwitchRow("عمق السما", "النجوم القريبة بتتحرك سنة لما تسحب الجرم", s.parallax) { s.changeParallax(it) }
                LunarDivider()
                SwitchRow("الجيروسكوب", "السما بتميل مع الموبايل (مقفول في الأول)", s.gyroscope) { s.changeGyroscope(it) }
                LunarDivider()
                SwitchRow("اهتزاز خفيف", "لمسة خفيفة لما تمسك الجرم", s.haptics) { s.changeHaptics(it) }
                LunarDivider()
                SwitchRow("حركة أقل", "الجرم والنجوم شبه ثابتين، والحالة بتفضل مكتوبة", s.reducedMotion) { s.changeReducedMotion(it) }
                LunarDivider()
                SwitchRow("توفير البطارية", "زجاج مطفي ثابت وفريمات أقل" + if (s.systemSaver) " (شغال دلوقتي من الموبايل)" else "", s.batterySaver) { s.changeBatterySaver(it) }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(checked, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Lunar.type.headingSmall, color = Lunar.colors.text)
            Text(hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
        }
        Spacer(Modifier.width(12.dp))
        LunarSwitch(checked = checked, onCheckedChange = null)
    }
}

/** A quiet slider: a hairline track, a lit part, and a small pearl moon to hold (48 dp tall, works with TalkBack). */
@Composable
private fun SliderRow(title: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    val current by rememberUpdatedState(value)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(title, style = Lunar.type.label, color = Lunar.colors.text)
        Box(
            Modifier.fillMaxWidth().height(48.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(current, min..max)
                    setProgress { v -> onChange(v.coerceIn(min, max)); true }
                }
                .pointerInput(min, max, rtl) {
                    fun at(x: Float) {
                        var f = (x / size.width).coerceIn(0f, 1f)
                        if (rtl) f = 1f - f
                        onChange(min + (max - min) * f)
                    }
                    detectTapGestures { at(it.x) }
                }
                .pointerInput(min, max, rtl) {
                    detectHorizontalDragGestures { change, _ ->
                        var f = (change.position.x / size.width).coerceIn(0f, 1f)
                        if (rtl) f = 1f - f
                        onChange(min + (max - min) * f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val f = ((current - min) / (max - min)).coerceIn(0f, 1f)
                val r = 9.dp.toPx()
                val y = size.height / 2
                val x0 = r
                val x1 = size.width - r
                val x = if (rtl) x1 - (x1 - x0) * f else x0 + (x1 - x0) * f
                drawLine(Lunar.colors.line, Offset(x0, y), Offset(x1, y), 2.dp.toPx())
                drawLine(Lunar.colors.silver.copy(alpha = 0.7f), Offset(if (rtl) x1 else x0, y), Offset(x, y), 2.dp.toPx())
                drawCircle(Color.Black.copy(alpha = 0.35f), r, Offset(x, y + 1.5.dp.toPx()))
                drawCircle(
                    Brush.radialGradient(listOf(Color(0xFFEDEBE7), Color(0xFFB9BEC6)), Offset(x - r * 0.3f, y - r * 0.3f), r * 1.4f),
                    r, Offset(x, y),
                )
                drawCircle(Color.White.copy(alpha = 0.25f), r - 0.5f, Offset(x, y), style = Stroke(1f))
            }
        }
    }
}

/** The picker's preview of this look: charcoal space, a few stars, a part-lit moon, its orbit and a coral craft. */
@Composable
fun UniversePreview(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(Color(0xFF101216))
        val w = size.width
        val h = size.height
        listOf(0.12f to 0.18f, 0.8f to 0.12f, 0.3f to 0.82f, 0.9f to 0.7f, 0.55f to 0.08f, 0.18f to 0.55f)
            .forEach { (x, y) -> drawCircle(Color(0xFFE4E2DE).copy(alpha = 0.55f), 1.dp.toPx(), Offset(w * x, h * y)) }
        val c = Offset(w * 0.5f, h * 0.5f)
        val r = size.minDimension * 0.24f
        drawOval(Color(0xFFD6D4D0).copy(alpha = 0.3f), Offset(c.x - r * 1.6f, c.y - r * 0.45f), androidx.compose.ui.geometry.Size(r * 3.2f, r * 0.9f), style = Stroke(1.dp.toPx()))
        drawCircle(Brush.radialGradient(0f to Color(0xFFE2E0DC), 0.45f to Color(0xFF9A9EA6), 0.8f to Color(0xFF2A2D33), 1f to Color(0xFF1C1F25), center = c + Offset(r * 0.55f, -r * 0.35f), radius = r * 1.7f), r, c)
        drawCircle(Color(0xFFF26368), 2.2.dp.toPx(), Offset(c.x + r * 1.35f, c.y + r * 0.28f))
        drawCircle(Color(0xFFFFB27A).copy(alpha = 0.6f), 1.6.dp.toPx(), Offset(c.x + r * 1.05f, c.y + r * 0.38f))
    }
}
