package com.myassistant.app.ui.chat.universe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.Screen
import com.myassistant.app.ui.universe.occupies
import com.myassistant.app.ui.lunar.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun FirstLight(needsKey: Boolean, drafting: Boolean, openSettings: () -> Unit, onDraft: (String) -> Unit) {
    val now = remember { LocalDateTime.now() }
    val date = remember(now) { now.format(DateTimeFormatter.ofPattern("EEEE، d MMMM", Locale.forLanguageTag("ar-EG"))) }
    Column(Modifier.occupies("greeting").widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(date, color = Lunar.colors.nova, style = Lunar.type.label)
        Spacer(Modifier.height(4.dp))
        Text(if (now.hour in 5..11) "صباح النور" else "مساء النور", style = Lunar.type.display)
        Spacer(Modifier.height(16.dp))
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
internal fun CompassSheet(vm: AppViewModel, dismiss: () -> Unit, models: () -> Unit) {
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
            // Daily integration point once Screen.Daily lands in the page branch:
            // IndexLine(NovaIcons.CheckCircle, "العادات والمهام") { open(Screen.Daily) }
            IndexLine(NovaIcons.Journal, "الذاكرة والتذكيرات") { open(Screen.Memory) }
            IndexLine(NovaIcons.CheckCircle, "مهام جوجل") { open(Screen.Settings, "tasks") }
            IndexLine(NovaIcons.Document, "البريد") { open(Screen.Settings, "gmail") }
            SectionHeading("المساعد")
            IndexLine(NovaIcons.Moon, "اختيار الموديل") { dismiss(); models() }
            IndexLine(NovaIcons.Settings, "المزوّدين والمفاتيح") { open(Screen.Settings, "providers") }
            IndexLine(NovaIcons.Orbit, "الوحدات") { open(Screen.Modules) }
            IndexLine(NovaIcons.Spark, "اللي نوفا اتعلّمته") { open(Screen.Learned) }
            SectionHeading("الحماية والبيانات")
            IndexLine(NovaIcons.ShieldCheck, "الصلاحيات") { open(Screen.Permissions) }
            IndexLine(NovaIcons.Lock, "حظر التطبيقات") { open(Screen.BlockApps) }
            IndexLine(NovaIcons.Globe, "حظر المواقع") { open(Screen.Browser) }
            IndexLine(NovaIcons.Shield, "حماية تليجرام") { open(Screen.TelegramShield) }
            IndexLine(NovaIcons.Copy, "النسخ الاحتياطي") { open(Screen.Settings, "backup") }
            SectionHeading("المظهر")
            IndexLine(NovaIcons.Moon, "إعدادات كوني") { open(Screen.Settings, "theme") }
        }
    }
}
