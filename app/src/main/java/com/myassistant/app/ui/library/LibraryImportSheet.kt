package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.*
import com.myassistant.app.library.LibraryProblem

private val ImportItem.conflict get() = status == ImportStatus.DUPLICATE || status == ImportStatus.NAME_TAKEN
private val ImportItem.unresolved get() = when (choice) {
    ImportChoice.ADD -> conflict
    ImportChoice.SKIP -> false
    ImportChoice.RENAME -> newName.isBlank() || (conflict && newName.trim() == name)
}

@Composable
internal fun LibraryImportSheet(batch: ImportState, state: LibraryUiState, actions: LibraryActions) {
    var choosing by remember { mutableStateOf(false) }
    val busy = batch.receiving || batch.running
    val editable = !busy && !batch.finished
    val writable = state.place?.writable == true
    if (choosing && editable && writable) {
        LibraryDestination(state.folders, actions, { choosing = false }) {
            choosing = false
            actions.setImportTarget(it)
        }
        return
    }
    val candidates = batch.items.filter { it.status == ImportStatus.READY || it.conflict }
    val count = candidates.count { it.choice != ImportChoice.SKIP }
    val missing = candidates.count { it.unresolved }
    val skipped = batch.items.count { it.status == ImportStatus.SKIPPED }
    val total = batch.items.size
    LibrarySheet(actions::closeImport, locked = busy) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "summary") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibrarySheetTitle(if (batch.finished) "نتيجة الإضافة" else "إضافة ملفات",
                        if (busy) null else actions::closeImport)
                    when {
                        batch.receiving -> LibraryBusy("بنستلم الملفات…")
                        batch.running -> {
                            val n = batch.done + batch.failed + skipped
                            LibraryBusy("خلصنا $n من $total")
                            LibraryProgress { n.toFloat() / total.coerceAtLeast(1) }
                        }
                        batch.finished -> Text("اتضاف ${batch.done}  ·  اتخطّى $skipped  ·  فشل ${batch.failed}",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Lunar.type.bodyMid)
                        total == 0 -> QuietWater("مفيش ملفات للإضافة.")
                        else -> {
                            Text("الوجهة", style = Lunar.type.label, color = Lunar.colors.textMuted)
                            LibraryButton(batch.target.name.ifBlank { state.place?.name ?: "مكتبتي" },
                                { choosing = true }, Modifier.fillMaxWidth(), NovaIcons.Folder, ButtonKind.Quiet, writable)
                            if (missing > 0) Text("اختار تخطّي أو اسم جديد لعدد $missing من الملفات.", color = Lunar.colors.danger)
                        }
                    }
                    if (!writable && !busy) LibraryNotice(problemText(LibraryProblem.READ_ONLY), "تغيير المكان") {
                        actions.choosePlace(false)
                    }
                }
            }
            if (!batch.receiving) items(batch.items, key = { it.id }) { file ->
                ImportCard(file, editable && writable, actions, batch.finished)
            }
            if (!busy) item(key = "finish") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (batch.finished && batch.failed > 0)
                        LibraryButton("جرّب الفاشل بس (${batch.failed})", actions::retryImport,
                            Modifier.fillMaxWidth(), NovaIcons.Refresh, enabled = writable)
                    if (editable && candidates.isNotEmpty()) LibraryButton(
                        if (count == 0) "تخطّي الكل" else "إضافة ($count)", actions::startImport,
                        Modifier.fillMaxWidth(), enabled = writable && missing == 0)
                    LibraryButton(if (batch.finished) "تم" else "إلغاء", actions::closeImport,
                        Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
                }
            }
        }
    }
}

@Composable
private fun ImportCard(file: ImportItem, editable: Boolean, actions: LibraryActions, finished: Boolean) {
    val status = when (file.status) {
        ImportStatus.READY -> "جاهز للإضافة"
        ImportStatus.DUPLICATE -> "نفس المحتوى موجود في المكتبة"
        ImportStatus.NAME_TAKEN -> problemText(LibraryProblem.NAME_TAKEN)
        ImportStatus.COPYING -> "بنسخ الملف…"
        ImportStatus.DONE -> "اتضاف"
        ImportStatus.SKIPPED -> "اتخطّى"
        ImportStatus.FAILED -> problemText(file.problem ?: LibraryProblem.FAILED)
    }
    val renamed = file.choice == ImportChoice.RENAME
    val skipped = file.choice == ImportChoice.SKIP
    LunarCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (renamed && file.status == ImportStatus.DONE) file.newName else file.name,
                style = Lunar.type.headingSmall, literal = true)
            if (file.size > 0) Text(librarySize(file.size), style = Lunar.type.micro, color = Lunar.colors.textMuted)
            Text(status, style = Lunar.type.bodySmall, color = when {
                file.status == ImportStatus.FAILED -> Lunar.colors.danger
                file.status == ImportStatus.DONE -> Lunar.colors.success
                else -> Lunar.colors.textMuted
            })
            if (editable && (file.conflict || file.status == ImportStatus.READY)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fun choose(c: ImportChoice) = actions.setImportChoice(file.id, c, if (c == ImportChoice.RENAME) file.newName else null)
                    if (!file.conflict) LibraryButton("إضافة", { choose(ImportChoice.ADD) },
                        kind = if (!skipped && !renamed) ButtonKind.Quiet else ButtonKind.Ghost,
                        icon = if (!skipped && !renamed) NovaIcons.Check else null)
                    LibraryButton("تخطّي", { choose(ImportChoice.SKIP) }, icon = if (skipped) NovaIcons.Check else null,
                        kind = if (skipped) ButtonKind.Quiet else ButtonKind.Ghost)
                    LibraryButton("اسم جديد", { choose(ImportChoice.RENAME) }, icon = if (renamed) NovaIcons.Check else null,
                        kind = if (renamed) ButtonKind.Quiet else ButtonKind.Ghost)
                }
                if (renamed) LunarField(file.newName, { actions.setImportChoice(file.id, ImportChoice.RENAME, it) },
                    label = { Text("الاسم الجديد بالامتداد") }, singleLine = true, isError = file.unresolved)
            }
            if (finished && file.status == ImportStatus.DONE && file.key != null)
                Option("افتح الملف") {
                    actions.closeImport()
                    if (file.kind == com.myassistant.app.library.DocKind.OTHER) actions.openOutside(file.key)
                    else actions.open(file.key)
                }
        }
    }
}
