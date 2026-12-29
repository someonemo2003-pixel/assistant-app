package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myassistant.app.library.DocKind
import com.myassistant.app.ui.universe.UniverseSettings

internal enum class NewEntry { MD, TXT, FOLDER }
internal sealed interface LibraryPanel {
    data object Options : LibraryPanel
    data object Filter : LibraryPanel
    data object Leave : LibraryPanel
    data class Name(val type: NewEntry, val item: LibraryItem? = null) : LibraryPanel
    data class Item(val item: LibraryItem) : LibraryPanel
    data class Move(val item: LibraryItem) : LibraryPanel
    data class Tags(val item: LibraryItem) : LibraryPanel
    data class Look(val item: LibraryItem) : LibraryPanel
}

/** Compact windows and reduced motion get a stationary Lunar surface with no drag handle. */
@Composable
internal fun LibrarySheet(
    dismiss: () -> Unit, locked: Boolean = false, content: @Composable ColumnScope.() -> Unit,
) {
    if (!locked && !UniverseSettings.calm && LocalConfiguration.current.screenHeightDp >= 480) {
        LunarSheet(dismiss, content)
    } else {
        Dialog(dismiss, properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = !locked,
            usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(10.dp), contentAlignment = Alignment.Center) {
                LunarCard(Modifier.widthIn(max = 600.dp).background(Lunar.colors.navy, Lunar.shapes.card), content = content)
            }
        }
    }
}

@Composable
internal fun LibraryForm(
    title: String, dismiss: () -> Unit, locked: Boolean = false, content: @Composable ColumnScope.() -> Unit,
) {
    LibrarySheet(dismiss, locked) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LibrarySheetTitle(title, if (locked) null else dismiss)
            content()
        }
    }
}

@Composable
internal fun LibrarySheetTitle(title: String, dismiss: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Lunar.type.heading, literal = true)
        if (dismiss != null) LibraryIcon(NovaIcons.Close, "إغلاق", dismiss)
    }
}

@Composable
internal fun Option(label: String, selected: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    LibraryButton(label, click, Modifier.fillMaxWidth().semantics { this.selected = selected },
        if (selected) NovaIcons.Check else null, if (selected) ButtonKind.Quiet else ButtonKind.Ghost, enabled)
}

@Composable
internal fun LibraryDialogs(
    panel: LibraryPanel, state: LibraryUiState, actions: LibraryActions,
    show: (LibraryPanel) -> Unit, dismiss: () -> Unit,
) {
    val writable = state.place?.writable == true
    fun finish(task: () -> Unit) { dismiss(); task() }
    when (panel) {
        LibraryPanel.Options -> LibraryForm("اختيارات المكتبة", dismiss) {
            state.place?.let { Text(it.path, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, literal = true) }
            if (writable && !state.folder.showingHidden && state.folder.problem == null && !state.folder.loading) {
                LibraryButton("إضافة ملفات", { finish(actions::pickFiles) }, Modifier.fillMaxWidth(), NovaIcons.Add)
                Option("ملف جديد") { show(LibraryPanel.Name(NewEntry.MD)) }
                Option("فولدر جديد") { show(LibraryPanel.Name(NewEntry.FOLDER)) }
                LunarDivider()
            }
            Option("تصدير بيانات القراءة") { finish(actions::exportReading) }
            Option("استيراد بيانات القراءة") { finish(actions::importReading) }
            Text("انسخ الفولدر عشان تحتفظ بالملفات. صدّر بيانات القراءة كمان عشان ترجع التقدّم والعلامات.", style = Lunar.type.bodySmall)
            LunarDivider()
            Option("تغيير مكان المكتبة") { finish { actions.choosePlace(false) } }
            Option("فصل الفولدر") { show(LibraryPanel.Leave) }
        }
        LibraryPanel.Leave -> LibraryForm("تفصل الفولدر؟", dismiss) {
            Text("الملفات هتفضل في مكانها. تقدر تختار الفولدر تاني.")
            LibraryButton("افصل الفولدر", { finish(actions::leavePlace) }, Modifier.fillMaxWidth())
            Option("إلغاء", click = dismiss)
        }
        LibraryPanel.Filter -> LibrarySheet(dismiss) {
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                item { LibrarySheetTitle("ترتيب وفلترة", dismiss); SectionHeading("رتّب حسب") }
                items(LibrarySort.entries) { sort -> Option(sortNames[sort.ordinal], sort == state.sort) { actions.setSort(sort) } }
                item { SectionHeading("عرض") }
                items(LibraryFilter.entries) { filter -> Option(filterNames[filter.ordinal], filter == state.filter) { actions.setFilter(filter) } }
                if (state.tags.isNotEmpty()) {
                    item { SectionHeading("الوسوم"); Option("كل الوسوم", state.tag == null) { actions.setTag(null) } }
                    items(state.tags) { tag -> Option(tag, state.tag == tag) { actions.setTag(tag) } }
                }
                item { LibraryButton("تم", dismiss, Modifier.fillMaxWidth()) }
            }
        }
        is LibraryPanel.Item -> {
            val file = panel.item
            val folder = file.kind == DocKind.FOLDER
            val id = file.key
            LibraryForm(file.name, dismiss) {
                if (id in state.pending) { LibraryBusy("لحظة…"); return@LibraryForm }
                if (state.folder.showingHidden && !state.search.active) {
                    LibraryButton("رجّع للعرض", { finish { actions.hide(id, false) } }, Modifier.fillMaxWidth())
                    return@LibraryForm
                }
                Option(if (file.pinned) "فك التثبيت" else "ثبّت فوق") { finish { actions.setPinned(id, !file.pinned) } }
                Option(if (file.favourite) "شيل من المفضلة" else "ضيف للمفضلة") { finish { actions.setFavourite(id, !file.favourite) } }
                Option("الوسوم") { show(LibraryPanel.Tags(file)) }
                if (folder) Option("شكل الفولدر") { show(LibraryPanel.Look(file)) }
                else Option("افتح بتطبيق تاني") { finish { actions.openOutside(id) } }
                if (writable) {
                    Option("تغيير الاسم") { show(LibraryPanel.Name(NewEntry.MD, file)) }
                    Option("نقل إلى…") { show(LibraryPanel.Move(file)) }
                }
                LunarDivider()
                Text("إخفاء من المكتبة بس. هيفضل في مدير الملفات.", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
                LibraryButton("شيل من العرض", { finish { actions.hide(id, true) } }, Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
                if (writable) LibraryButton(if (folder) "احذف الفولدر…" else "احذف الملف…",
                    { finish { actions.askRemove(listOf(id)) } }, Modifier.fillMaxWidth(), NovaIcons.Delete, ButtonKind.Danger)
            }
        }
        is LibraryPanel.Name -> {
            val file = panel.item
            var name by remember(panel) { mutableStateOf(file?.name.orEmpty()) }
            var kind by remember(panel) { mutableStateOf(panel.type) }
            LibraryForm(when {
                file != null -> "تغيير الاسم"
                kind == NewEntry.FOLDER -> "فولدر جديد"
                else -> "ملف جديد"
            }, dismiss) {
                if (file == null && kind != NewEntry.FOLDER) {
                    Option("Markdown · md", kind == NewEntry.MD) { kind = NewEntry.MD }
                    Option("نص عادي · txt", kind == NewEntry.TXT) { kind = NewEntry.TXT }
                }
                LunarField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                LibraryButton(if (file == null) "إنشاء" else "احفظ الاسم", {
                    finish {
                        when {
                            file != null -> actions.rename(file.key, name.trim())
                            kind == NewEntry.FOLDER -> actions.newFolder(name.trim())
                            else -> actions.newFile(name.trim(), if (kind == NewEntry.MD) DocKind.MARKDOWN else DocKind.TEXT)
                        }
                    }
                }, Modifier.fillMaxWidth(), enabled = writable && name.isNotBlank() && name.trim() != file?.name && file?.key !in state.pending)
            }
        }
        is LibraryPanel.Move -> if (writable && panel.item.key !in state.pending) {
            LibraryDestination(state.folders, actions, dismiss, panel.item) { target ->
                finish { actions.move(listOf(panel.item.key), target) }
            }
        } else LaunchedEffect(Unit) { dismiss() }
        is LibraryPanel.Tags -> {
            val file = panel.item
            var text by remember(panel) { mutableStateOf(file.tags.joinToString("، ")) }
            LibraryForm("وسوم • ${file.name}", dismiss) {
                LunarField(text, { text = it }, label = { Text("افصل الوسوم بفاصلة") }, maxLines = 4)
                LibraryButton("احفظ الوسوم", {
                    finish { actions.setTags(file.key, text.split('،', ',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
                }, Modifier.fillMaxWidth(), enabled = file.key !in state.pending)
            }
        }
        is LibraryPanel.Look -> {
            val file = panel.item
            var tone by remember(panel) { mutableStateOf(file.color) }
            var icon by remember(panel) { mutableStateOf(file.icon) }
            LibraryForm("شكل الفولدر", dismiss) {
                Icon(folderIcons.getOrNull(icon ?: 0) ?: NovaIcons.Folder, null, Modifier.size(52.dp),
                    folderTones.getOrNull(tone ?: 0) ?: Lunar.colors.silver)
                SectionHeading("اللون")
                LibrarySwatches(tone ?: 0) { tone = it }
                SectionHeading("الأيقونة")
                FlowRow {
                    for ((i, glyph) in folderIcons.withIndex()) {
                        val current = i == (icon ?: 0)
                        LibraryTouch({ icon = i }, Modifier.semantics { selected = current }, filled = current) {
                            Icon(glyph, folderIconNames[i])
                        }
                    }
                }
                LibraryButton("احفظ الشكل", { finish { actions.setLook(file.key, tone, icon) } },
                    Modifier.fillMaxWidth(), enabled = file.key !in state.pending)
                Option("الشكل الأصلي") { tone = null; icon = null }
            }
        }
    }
}

@Composable
internal fun LibrarySwatches(selected: Int, choose: (Int) -> Unit) {
    FlowRow {
        folderTones.forEachIndexed { i, color ->
            LibraryTouch({ choose(i) }, Modifier.semantics {
                contentDescription = toneNames[i]; this.selected = i == selected
            }) {
                Box(Modifier.size(32.dp).background(color, Lunar.shapes.pill), contentAlignment = Alignment.Center) {
                    if (i == selected) Icon(NovaIcons.Check, null, tint = Lunar.colors.onLight)
                }
            }
        }
    }
}

@Composable
internal fun LibraryDestination(
    folders: List<FolderChoice>?, actions: LibraryActions, dismiss: () -> Unit,
    moving: LibraryItem? = null, choose: (String) -> Unit,
) {
    LaunchedEffect(Unit) { actions.loadFolders() }
    LibrarySheet(dismiss) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            item { LibrarySheetTitle(if (moving == null) "ضيف الملفات فين؟" else "انقل إلى", dismiss) }
            if (folders == null) item { LibraryBusy("بنفتح الفولدرات…") }
            else {
                if (folders.none { it.key.isEmpty() }) item { Option("مكتبتي", enabled = moving?.folder != "") { choose("") } }
                items(folders, key = { it.key }) { dest ->
                    val inside = moving != null && (dest.key == moving.key ||
                        dest.key.startsWith(moving.key + "/") || dest.key == moving.folder)
                    Box(Modifier.padding(start = (dest.depth.coerceIn(0, 5) * 12).dp)) {
                        LibraryButton(dest.name.ifBlank { "مكتبتي" }, { choose(dest.key) },
                            Modifier.fillMaxWidth(), NovaIcons.Folder, ButtonKind.Ghost, !inside)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryRemoval(plan: RemovalPlan, actions: LibraryActions, pending: Set<String>, writable: Boolean) {
    val busy = !plan.counting && plan.keys.any { it in pending }
    LibraryForm("حذف من الجهاز؟", actions::cancelRemove, locked = busy) {
        Text(plan.name, style = Lunar.type.headingSmall, literal = true)
        if (plan.counting) LibraryBusy("بنحسب اللي هيتحذف…")
        else {
            Text("ملفات ${plan.files}  ·  فولدرات ${plan.folders}  ·  علامات ${plan.marks}")
            Text("الحذف هيشيل المحتوى من مدير الملفات كمان. مفيش تراجع.", color = Lunar.colors.danger)
        }
        if (!writable) Text(problemText(com.myassistant.app.library.LibraryProblem.READ_ONLY))
        if (busy) LibraryBusy("جاري الحذف…")
        LibraryButton("تأكيد الحذف", actions::confirmRemove, Modifier.fillMaxWidth(), NovaIcons.Delete,
            ButtonKind.Danger, writable && !plan.counting && !busy && plan.keys.isNotEmpty())
        Option("إلغاء", enabled = !busy, click = actions::cancelRemove)
    }
}
