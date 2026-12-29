package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.text.style.TextOverflow
import com.myassistant.app.library.Mark
import com.myassistant.app.library.MarkKind
import com.myassistant.app.library.TextSpan

internal data class MarkEntry(
    val kind: MarkKind, val words: String, val span: TextSpan?, val existing: Mark? = null,
)

private fun markLabel(kind: MarkKind) = when (kind) {
    MarkKind.HIGHLIGHT -> "تظليل"
    MarkKind.NOTE -> "تعليق"
    MarkKind.BOOKMARK -> "علامة مرجعية"
}

@Composable
internal fun LibraryMarks(
    reader: ReaderState, scroller: ReaderScroller, edit: (Mark) -> Unit, dismiss: () -> Unit,
) {
    LibrarySheet(dismiss) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { LibrarySheetTitle("العلامات والتعليقات", dismiss) }
            if (reader.marks.isEmpty() && reader.loose.isEmpty()) item {
                QuietWater("حدّد كلام في الملف عشان تظلّله أو تضيف تعليق أو علامة.")
            }
            items(reader.marks, key = { it.id }) { mark ->
                MarkCard(mark, { edit(mark) }) { mark.at?.let { dismiss(); scroller.jumpTo(it.start) } }
            }
            if (reader.loose.isNotEmpty()) {
                item {
                    SectionHeading("محتاجة مكان جديد")
                    Text("النص اتغيّر. اختار العلامة وحدّد مكانها بنفسك.", color = Lunar.colors.textMuted, style = Lunar.type.bodySmall)
                }
                items(reader.loose, key = { it.id }) { mark -> MarkCard(mark, { edit(mark) }, null) }
            }
        }
    }
}

@Composable
private fun MarkCard(mark: Mark, edit: () -> Unit, jump: (() -> Unit)?) {
    LunarCard(onClick = jump ?: edit) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(markLabel(mark.kind), Modifier.weight(1f), color = folderTones.getOrNull(mark.color) ?: Lunar.colors.silver,
                    style = Lunar.type.label)
                LibraryIcon(NovaIcons.More, "اختيارات العلامة", edit)
            }
            Text(mark.quote, maxLines = 3, overflow = TextOverflow.Ellipsis, literal = true)
            if (mark.note.isNotBlank()) Text(mark.note, color = Lunar.colors.textMuted,
                style = Lunar.type.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, literal = true)
        }
    }
}

@Composable
internal fun LibraryMarkForm(entry: MarkEntry, actions: LibraryActions, dismiss: () -> Unit) {
    val original = entry.existing
    var note by remember(entry) { mutableStateOf(original?.note.orEmpty()) }
    var color by remember(entry) { mutableIntStateOf(original?.color ?: 1) }
    var removing by remember(entry) { mutableStateOf(false) }
    LibraryForm(if (removing) "تمسح العلامة؟" else markLabel(entry.kind), dismiss) {
        Text(entry.words, maxLines = 5, overflow = TextOverflow.Ellipsis, literal = true, style = Lunar.type.bodyMid)
        if (removing && original != null) {
            Text("هيتمسح التعليق المرتبط بيها كمان. النص الأصلي هيفضل زي ما هو.", style = Lunar.type.bodySmall)
            LibraryButton("امسح العلامة", { actions.removeMark(original.id); dismiss() },
                Modifier.fillMaxWidth(), kind = ButtonKind.Danger)
            Option("إلغاء") { removing = false }
            return@LibraryForm
        }
        if (entry.kind != MarkKind.BOOKMARK) LibrarySwatches(color) { color = it }
        LunarField(note, { note = it }, label = { Text(if (entry.kind == MarkKind.NOTE) "تعليقك" else "تعليق اختياري") },
            minLines = 2, maxLines = 5)
        LibraryButton("حفظ", {
            if (original != null) actions.changeMark(original.id, note, color)
            else entry.span?.let { actions.addMark(entry.kind, it, note, color) }
            dismiss()
        }, Modifier.fillMaxWidth(), enabled = entry.kind != MarkKind.NOTE || note.isNotBlank())
        if (original != null) {
            if (original.at == null) Option("اختار مكان جديد") { actions.placeMark(original.id); dismiss() }
            Option("مسح العلامة…") { removing = true }
        }
    }
}
