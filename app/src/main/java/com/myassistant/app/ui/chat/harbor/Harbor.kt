package com.myassistant.app.ui.chat.harbor

import com.myassistant.app.ui.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myassistant.app.R
import com.myassistant.app.ui.lunar.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Keep the moon clear of the controls. When reading, trade the panorama for a small live dial. */
@Composable
internal fun Harbor(
    compact: Boolean,
    empty: Boolean,
    model: String,
    state: OrbState,
    level: () -> Float,
    beat: Int,
    onModel: () -> Unit,
    onAtlas: () -> Unit,
    onMemory: () -> Unit,
    onToggle: () -> Unit,
    allowExpand: Boolean,
) {
    val window = LocalWindowInfo.current.containerSize
    val (width, availableHeight) = with(LocalDensity.current) { window.width.toDp() to window.height.toDp() }
    val folded = compact || availableHeight < 510.dp
    val scenic = minOf(width * .68f, availableHeight * (if (empty) .37f else .25f))
    val height by animateDpAsState(if (folded) 58.dp else scenic, tween(320), label = "horizon")
    Box(Modifier.fillMaxWidth().background(Lunar.colors.sky).statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(height)) {
            if (height > 60.dp) {
                // Keep a natural aspect ratio on tablets and blend the print into the night.
                Box(Modifier.align(Alignment.Center).widthIn(max = height * 2.15f).fillMaxSize()) {
                    Image(painterResource(R.drawable.nova_harbor), null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        0f to Lunar.colors.sky, .18f to Color.Transparent,
                        .82f to Color.Transparent, 1f to Lunar.colors.sky,
                    )).background(Brush.verticalGradient(
                        0f to Lunar.colors.sky.copy(alpha = .6f), .16f to Color.Transparent,
                        .68f to Color.Transparent, 1f to Lunar.colors.sky,
                    )))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            LunarIconButton(onClick = onAtlas, filled = true, size = 48.dp) {
                Icon(NovaIcons.Compass, "دليل نوفا", tint = Lunar.colors.nova)
            }
            if (folded) {
                Row(Modifier.weight(1f).clip(Lunar.shapes.small).clickable(role = Role.Button,
                    onClickLabel = "اختيار الموديل", onClick = onModel),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        NovaOrb(size = 26.dp, state = state, level = level, beat = beat)
                    }
                    Text(model, Modifier.weight(1f, fill = false), style = Lunar.type.label,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(NovaIcons.ChevronDown, null, modifier = Modifier.size(16.dp))
                }
                if (allowExpand && availableHeight >= 510.dp) LunarIconButton(onClick = onToggle, size = 48.dp) {
                    Icon(NovaIcons.Dawn, "إظهار المشهد", tint = Lunar.colors.nova)
                }
            } else Spacer(Modifier.weight(1f))
            LunarIconButton(onClick = onMemory, filled = true, size = 48.dp) {
                Icon(NovaIcons.Journal, "الذاكرة والتذكيرات", tint = Lunar.colors.text)
            }
        }
        if (!folded) {
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).wrapContentWidth(Alignment.Start).clip(Lunar.shapes.small)
                    .background(Lunar.colors.sky.copy(alpha = .82f))
                    .clickable(role = Role.Button, onClickLabel = "اختيار الموديل", onClick = onModel)
                    .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("نوفا", style = Lunar.type.heading)
                    Spacer(Modifier.width(9.dp))
                    Text(model, Modifier.weight(1f, fill = false), style = Lunar.type.label,
                        color = Lunar.colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(NovaIcons.ChevronDown, null, tint = Lunar.colors.accent, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                LunarIconButton(onClick = onToggle, size = 48.dp) {
                    Icon(NovaIcons.ChevronUp, "تصغير المشهد", tint = Lunar.colors.text)
                }
            }
        }
    }
}

@Composable
internal fun FirstLight(needsKey: Boolean, drafting: Boolean, openSettings: () -> Unit, onDraft: (String) -> Unit) {
    val now = remember { LocalDateTime.now() }
    val date = remember(now) { now.format(DateTimeFormatter.ofPattern("EEEE، d MMMM", Locale.forLanguageTag("ar-EG"))) }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(date, color = Lunar.colors.nova, style = Lunar.type.label)
        Spacer(Modifier.height(4.dp))
        Text(if (now.hour in 5..11) "صباح النور" else "مساء النور", style = Lunar.type.display)
        TideRule(Modifier.width(148.dp).padding(vertical = 12.dp))
        if (needsKey) {
            Text("ضيف مفتاح المزوّد عشان نبدأ", style = Lunar.type.bodyMid, color = Lunar.colors.textMuted)
            Spacer(Modifier.height(12.dp))
            LunarButton(onClick = openSettings) { Text("إعداد المزوّدين") }
        } else if (!drafting) {
            listOf(
                NovaIcons.Dawn to "ساعدني أرتّب يومي",
                NovaIcons.Bell to "فكّرني بكرة إنّي ",
                NovaIcons.Edit to "ساعدني أكتب رسالة لـ ",
            ).forEach { (icon, prompt) ->
                IndexLine(icon, prompt.trimEnd()) { onDraft(prompt) }
            }
        }
    }
}

@Composable
private fun IndexLine(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Lunar.shapes.small).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 54.dp).padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Lunar.colors.accent, modifier = Modifier.size(21.dp))
        Text(title, Modifier.weight(1f).padding(horizontal = 14.dp), style = Lunar.type.bodyMid)
        Icon(NovaIcons.OpenOut, null, tint = Lunar.colors.textFaint, modifier = Modifier.size(17.dp))
    }
    LunarDivider()
}

/** Local destinations never generate a synthetic chat message. */
@Composable
internal fun Atlas(vm: AppViewModel, dismiss: () -> Unit, models: () -> Unit) {
    fun open(page: Screen, section: String? = null) {
        dismiss()
        if (section != null) vm.setupSection = section
        vm.screen = page
    }
    LunarSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(bottom = 24.dp)) {
            Text("دليل نوفا", style = Lunar.type.title)
            SectionHeading("يومك")
            IndexLine(NovaIcons.Journal, "الذاكرة والتذكيرات") { open(Screen.Memory) }
            IndexLine(NovaIcons.CheckCircle, "مهام جوجل") { open(Screen.Settings, "tasks") }
            IndexLine(NovaIcons.Document, "البريد") { open(Screen.Settings, "gmail") }
            SectionHeading("المساعد")
            IndexLine(NovaIcons.Moon, "اختيار الموديل") { dismiss(); models() }
            IndexLine(NovaIcons.Settings, "المزوّدين والمفاتيح") { open(Screen.Settings, "providers") }
            IndexLine(NovaIcons.Orbit, "القطع") { open(Screen.Modules) }
            IndexLine(NovaIcons.Spark, "اللي نوفا اتعلّمته") { open(Screen.Learned) }
            SectionHeading("الحماية والبيانات")
            IndexLine(NovaIcons.ShieldCheck, "الصلاحيات") { open(Screen.Permissions) }
            IndexLine(NovaIcons.Lock, "حظر التطبيقات") { open(Screen.BlockApps) }
            IndexLine(NovaIcons.Globe, "حظر المواقع") { open(Screen.Browser) }
            IndexLine(NovaIcons.Shield, "حماية تليجرام") { open(Screen.TelegramShield) }
            IndexLine(NovaIcons.Copy, "النسخ الاحتياطي") { open(Screen.Settings, "backup") }
            SectionHeading("المظهر")
            IndexLine(NovaIcons.Moon, "اختيار المظهر") { open(Screen.Settings, "theme") }
        }
    }
}
