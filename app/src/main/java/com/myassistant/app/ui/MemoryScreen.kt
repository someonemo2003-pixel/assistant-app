package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.memory.MemoryCategories
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "بياناتي": everything the assistant knows and tracks, organised in tabs and filters. */
@Composable
fun MemoryScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("الذاكرة", "التذكيرات")

    LunarPage(
        topBar = {
            LunarTopBar(
                title = { Text("دفتر نوفا") },
                navigationIcon = {
                    LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LunarTabs(tabs, tab, onSelect = { tab = it })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(NovaIcons.Lock, null, tint = Lunar.colors.success, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            "كل ده محفوظ على موبايلك بس.",
                            style = Lunar.type.bodySmall,
                            color = Lunar.colors.textMuted,
                        )
                    }
                }
                when (tab) {
                    0 -> memoryTab(vm)
                    else -> remindersTab(vm)
                }
            }
        }
    }
    LaunchedEffect(tab) {
        when (tab) {
            0 -> vm.loadMemories()
            else -> vm.loadReminders()
        }
    }
}

// ---------------- memory ----------------

private fun LazyListScope.memoryTab(vm: AppViewModel) {
    item { MemoryFilters(vm) }
}

@Composable
private fun MemoryFilters(vm: AppViewModel) {
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var newCat by remember { mutableStateOf(MemoryCategories.GENERAL) }
    val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val counts = vm.memories.groupingBy { it.category }.eachCount()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LunarCard(Modifier.fillMaxWidth(), tone = CardTone.Raised) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LunarField(newText, { newText = it }, placeholder = { Text("تحب نوفا تفتكر إيه؟") },
                    modifier = Modifier.fillMaxWidth(), maxLines = 3)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("التصنيف", style = Lunar.type.label, color = Lunar.colors.textMuted)
                    CategoryPicker(newCat, MemoryCategories.all) { newCat = it }
                    Spacer(Modifier.weight(1f))
                    LunarButton(onClick = { vm.addMemory(newText, newCat); newText = "" }, enabled = newText.isNotBlank()) {
                        Text("احفظ")
                    }
                }
            }
        }
        SectionHeading("المعلومات المحفوظة")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LunarChip(selected = filter == null, onClick = { filter = null }, label = { Text("الكل (${vm.memories.size})") })
            MemoryCategories.all.forEach { (k, label) ->
                val n = counts[k] ?: 0
                if (n > 0 || filter == k) LunarChip(selected = filter == k, onClick = { filter = k }, label = { Text("$label ($n)") })
            }
        }
        LunarField(query, { query = it }, placeholder = { Text("دوّر في الذاكرة…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val shown = vm.memories.filter { (filter == null || it.category == filter) && (query.isBlank() || it.text.contains(query.trim(), true)) }
        if (shown.isEmpty()) QuietWater(
            if (vm.memories.isEmpty()) "أول معلومة هتحفظها هتظهر هنا" else "مفيش نتيجة، جرّب كلمة أو تصنيف تاني"
        )
        shown.forEach { m ->
            LunarCard {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.text, style = Lunar.type.body)
                        Text(fmt.format(Date(m.createdAt)), style = Lunar.type.micro, color = Lunar.colors.textMuted)
                    }
                    CategoryPicker(m.category, MemoryCategories.all) { vm.setMemoryCategory(m.id, it) }
                    LunarIconButton(onClick = { vm.deleteMemory(m.id) }) { Icon(NovaIcons.Delete, "حذف", tint = Lunar.colors.danger) }
                }
            }
        }
    }
}

// ---------------- reminders ----------------

private fun LazyListScope.remindersTab(vm: AppViewModel) {
    item { RemindersView(vm) }
}

@Composable
private fun RemindersView(vm: AppViewModel) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("EEE d MMM HH:mm", Locale.forLanguageTag("ar-EG")) }
    val repeatLabel = mapOf("daily" to "كل يوم", "weekly" to "كل أسبوع", "monthly" to "كل شهر")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("تذكيراتك")
        Text("قول لنوفا \"فكّرني بكرة ٥ أكلم أحمد\" أو \"فكّرني أشتري عيش لما أوصل البيت\".", style = Lunar.type.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LunarChip(selected = !showDone, onClick = { showDone = false }, label = { Text("الجاية") })
            LunarChip(selected = showDone, onClick = { showDone = true }, label = { Text("اللي خلصت") })
        }
        val shown = vm.reminders.filter { it.done == showDone }
        if (shown.isEmpty()) QuietWater(if (showDone) "لسّه مفيش تذكيرات خلصت" else "مفيش تذكيرات جاية")
        shown.forEach { r ->
            LunarCard {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.text, style = Lunar.type.body)
                        Text(
                            if (r.isPlace) "" + (if (r.event == "leave") "لما تخرج من " else "لما توصل ") + r.place
                            else "" + fmt.format(Date(r.at)) + (repeatLabel[r.repeat]?.let { " · $it" } ?: ""),
                            style = Lunar.type.micro,
                            color = Lunar.colors.textMuted,
                        )
                    }
                    LunarIconButton(onClick = { vm.deleteReminder(r) }) { Icon(NovaIcons.Delete, "حذف", tint = Lunar.colors.danger) }
                }
            }
        }
        SectionHeading("أماكنك المحفوظة")
        if (vm.places.isEmpty()) Text("وإنت في البيت قول: \"احفظ مكاني ده باسم البيت\"", style = Lunar.type.bodySmall)
        vm.places.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("• ${p.name}", modifier = Modifier.weight(1f))
                LunarIconButton(onClick = { vm.deletePlace(p.name) }) { Icon(NovaIcons.Delete, "حذف", tint = Lunar.colors.danger) }
            }
        }
    }
}

// ---------------- shared ----------------

@Composable
private fun CategoryPicker(selected: String, options: Map<String, String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            (options[selected] ?: selected).substringBefore(' '),
            style = Lunar.type.heading,
            modifier = Modifier.clickable { open = true }.padding(8.dp),
        )
        LunarMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, label) -> LunarMenuItem(text = { Text(label) }, onClick = { onSelect(k); open = false }) }
        }
    }
}
