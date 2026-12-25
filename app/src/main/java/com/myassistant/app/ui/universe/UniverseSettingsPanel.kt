package com.myassistant.app.ui.universe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.myassistant.app.R
import com.myassistant.app.ui.lunar.ButtonKind
import com.myassistant.app.ui.lunar.Lunar
import com.myassistant.app.ui.lunar.LunarButton
import com.myassistant.app.ui.lunar.LunarCard
import com.myassistant.app.ui.lunar.LunarDivider
import com.myassistant.app.ui.lunar.LunarSwitch
import com.myassistant.app.ui.lunar.SectionHeading
import com.myassistant.app.ui.lunar.Text
import kotlin.math.roundToInt

/** Universe preferences under Settings → المظهر. */
@Composable
fun UniverseSettingsPanel() {
    val s = UniverseSettings
    val moon = s.body == CelestialBody.Moon || s.body == CelestialBody.Atlas
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("كوني", Modifier.padding(top = 10.dp))
        // Today's moon, in words (the look never relies on the picture alone).
        val phase = UniverseScene.phase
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
        SectionHeading("خلفية السما")
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (sky in SkyBackground.entries) {
                val chosen = s.background == sky
                val image = when (sky) {
                    SkyBackground.Classic -> R.drawable.sky_classic
                    SkyBackground.Orion -> R.drawable.sky_orion
                    SkyBackground.Dipper -> R.drawable.sky_dipper
                }
                Column(
                    Modifier.weight(1f).heightIn(min = 52.dp).clip(Lunar.shapes.small)
                        .background(if (chosen) Lunar.colors.dusk else Lunar.colors.panel)
                        .border(1.dp, if (chosen) Lunar.colors.accent else Lunar.colors.rim, Lunar.shapes.small)
                        .selectable(chosen, role = Role.RadioButton) { s.changeBackground(sky) }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painterResource(image), contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(336f / 186f).clip(Lunar.shapes.small),
                        contentScale = ContentScale.Fit,
                    )
                    Text(sky.label, Modifier.padding(vertical = 6.dp), style = Lunar.type.label, textAlign = TextAlign.Center,
                        color = if (chosen) Lunar.colors.text else Lunar.colors.textMuted)
                }
            }
        }
        SectionHeading("المركبة في المدار")
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (pair in OrbitVehicle.entries.chunked(2)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (vehicle in pair) {
                        val selected = s.vehicle == vehicle
                        Row(
                            Modifier.weight(1f).heightIn(min = 68.dp).clip(Lunar.shapes.small)
                                .background(if (selected) Lunar.colors.dusk else Lunar.colors.panel)
                                .border(1.dp, if (selected) Lunar.colors.accent else Lunar.colors.rim, Lunar.shapes.small)
                                .selectable(selected, role = Role.RadioButton) { s.changeVehicle(vehicle) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Image(painterResource(vehicle.thumbnail), contentDescription = null, modifier = Modifier.size(50.dp))
                            Text(
                                vehicle.label, Modifier.weight(1f), style = Lunar.type.label,
                                color = if (selected) Lunar.colors.text else Lunar.colors.textMuted,
                            )
                        }
                    }
                }
            }
        }
        if (s.vehicle != OrbitVehicle.Rocket && OrbitVehicleRenderer.degraded) {
            Text("تفاصيل المركبة الكاملة مش متاحة دلوقتي.", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
        }
        LiveSkyPreview(Modifier.fillMaxWidth().height(116.dp).clip(Lunar.shapes.card))
        if (s.background != SkyBackground.Classic) {
            val hint = when {
                SkyResources.failed -> "السما الحقيقية مش متاحة دلوقتي. بنعرض الأصلية مؤقتًا."
                s.calm -> "السما ثابتة عشان إعدادات الحركة أو توفير البطارية."
                !s.gyroscope -> "شغّل الجيروسكوب من تحت عشان السما تتحرّك مع ميل الموبايل."
                else -> "ميّل الموبايل بهدوء عشان تشوف نجوم أكتر."
            }
            Text(hint, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, modifier = Modifier.padding(horizontal = 4.dp))
            Text(
                "النجوم من HYG 4.1 · David Nash ‏(CC BY-SA 4.0)، ودرب التبانة من NASA SVS. " +
                    "خريطة ثابتة من غير استخدام موقعك.",
                style = Lunar.type.micro, color = Lunar.colors.textMuted, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (s.body == CelestialBody.Atlas) {
            if (AtlasStatus.failed) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("أطلس الكامل مش متاح دلوقتي، فظاهر الشكل الخفيف.", Modifier.weight(1f), style = Lunar.type.bodySmall, color = Lunar.colors.text)
                LunarButton({ AtlasStatus.attempt++ }, kind = ButtonKind.Ghost) { Text("جرّب تاني") }
            }
            Text(
                "أطلس: تضاريس القمر الحقيقية من بيانات ناسا (LRO/LOLA) وصور LROC بجامعة ولاية أريزونا، من CGI Moon Kit. الألوان والإضاءة من Nova.",
                style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        LunarCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                SliderRow("كثافة النجوم", s.starDensity, 0.4f, 1.6f) { s.changeStarDensity(it) }
                SliderRow("سطوع السما والجرم", s.brightness, 0.6f, 1.3f) { s.changeBrightness(it) }
                SliderRow("قوة الحركة", s.motion, 0f, 1f) { s.changeMotion(it) }
                SliderRow("سرعة المركبة", s.spacecraftSpeed, 0.25f, 3f) { s.changeSpacecraftSpeed(it) }
                SliderRow("الزجاج: شفاف ← مطفي", s.glassOpacity, 0.5f, 1f) { s.changeGlassOpacity(it) }
                SliderRow(if (moon) "حجم القمر" else "حجم الجرم", s.moonSize, 0.7f, 1.4f) { s.changeMoonSize(it) }
            }
        }
        LunarCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SwitchRow(if (moon) "ثبّت القمر" else "ثبّت الجرم", "يفضل مكان ما حطيته (اسحبه بعد ضغطة طويلة)", s.pinMoon) { s.changePinMoon(it) }
                LunarDivider()
                SwitchRow("حركة المركبة", "المركبة بتلف في مدارها وبتطلع جولات صغيرة", s.spacecraft) { s.changeSpacecraft(it) }
                LunarDivider()
                SwitchRow("عمق السما", "القمر بيتحرك سنة مع السحب", s.parallax) { s.changeParallax(it) }
                LunarDivider()
                SwitchRow(
                    "الجيروسكوب",
                    if (s.background == SkyBackground.Classic) "القمر بيميل مع الموبايل (مقفول في الأول)"
                    else "السما بتتحرّك مع ميل الموبايل",
                    s.gyroscope,
                ) { s.changeGyroscope(it) }
                LunarDivider()
                SwitchRow("اهتزاز خفيف", "لمسة خفيفة لما تمسك الجرم", s.haptics) { s.changeHaptics(it) }
                LunarDivider()
                SwitchRow("حركة أقل", "الجرم والنجوم شبه ثابتين، والحالة بتفضل مكتوبة", s.reducedMotion) { s.changeReducedMotion(it) }
                LunarDivider()
                SwitchRow("توفير البطارية", "زجاج مطفي وسما ثابتة" + if (s.systemSaver) " (شغال دلوقتي من الموبايل)" else "", s.batterySaver) { s.changeBatterySaver(it) }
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
