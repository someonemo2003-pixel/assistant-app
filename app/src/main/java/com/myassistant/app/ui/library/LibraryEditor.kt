package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myassistant.app.library.DocKind
import com.myassistant.app.library.LibraryProblem
import com.myassistant.app.library.MarkdownDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class EditPanel { OPTIONS, PREVIEW, PROBLEM, RESTORED, DROP, HEADING }

/** The EditText owns the live text. Only an explicit preview takes a snapshot. */
@Composable
internal fun LibraryEditor(
    model: EditorState, actions: LibraryActions, controller: EditorController, style: ReaderStyle, back: () -> Unit,
) {
    var panel by remember(model.key) { mutableStateOf<EditPanel?>(null) }
    val dismiss = { panel = null }
    val focus = LocalFocusManager.current
    val ready = !model.loading && !model.saving
    val md = model.kind == DocKind.MARKDOWN
    val problem = model.problem
    val compact = LocalConfiguration.current.screenHeightDp < 460
    val originalSafe = problem == null || problem == LibraryProblem.FAILED || problem == LibraryProblem.NO_SPACE
    LaunchedEffect(problem, model.restored, ready) {
        if (ready) {
            if (problem != null) panel = EditPanel.PROBLEM
            else if (model.restored) panel = EditPanel.RESTORED
        }
    }
    fun save(mode: SaveMode) {
        if (!ready) return
        focus.clearFocus()
        dismiss()
        actions.save(mode)
    }
    Column(Modifier.fillMaxSize().background(Lunar.colors.obsidian).navigationBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!compact) {
            LibraryBar(model.title.ifBlank { "ملف جديد" }, back) {
                LibraryIcon(NovaIcons.More, "اختيارات التحرير", { panel = EditPanel.OPTIONS }, ready)
            }
        }
        if (model.loading) {
            Box(Modifier.padding(16.dp)) { LibraryBusy("بنفتح الملف…") }
            return@Column
        }
        Row(Modifier.fillMaxWidth().then(if (compact) Modifier.statusBarsPadding() else Modifier)
            .background(Lunar.colors.navy).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (compact) LibraryIcon(NovaIcons.Back, "رجوع", back)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                LibraryIcon(NovaIcons.Undo, "تراجع", controller::undo, ready && controller.canUndo)
                LibraryIcon(NovaIcons.Redo, "إعادة", controller::redo, ready && controller.canRedo)
                LibraryIcon(NovaIcons.Book, "معاينة", { focus.clearFocus(); panel = EditPanel.PREVIEW }, ready)
                if (md) {
                    LibraryButton("عنوان", { panel = EditPanel.HEADING }, kind = ButtonKind.Ghost, enabled = ready)
                    LibraryButton("عريض", controller::strong, kind = ButtonKind.Ghost, enabled = ready)
                    LibraryButton("مائل", controller::emphasis, kind = ButtonKind.Ghost, enabled = ready)
                    LibraryButton("نقط", controller::bullets, kind = ButtonKind.Ghost, enabled = ready)
                    LibraryButton("ترقيم", controller::numbers, kind = ButtonKind.Ghost, enabled = ready)
                    LibraryButton("اقتباس", controller::quote, kind = ButtonKind.Ghost, enabled = ready)
                }
            }
            if (compact) LibraryIcon(NovaIcons.More, "اختيارات التحرير", { panel = EditPanel.OPTIONS }, ready)
            LibraryButton(if (model.saving) "بيحفظ…" else "حفظ", {
                if (originalSafe) save(SaveMode.ORIGINAL) else panel = EditPanel.PROBLEM
            }, enabled = ready)
        }
        if (problem != null && ready) {
            LibraryButton("مشكلة في الملف • عرض الحلول", { panel = EditPanel.PROBLEM }, Modifier.fillMaxWidth(),
                NovaIcons.Warning, ButtonKind.Quiet)
        } else if (!compact && (model.draftAt != null || model.dirty || model.restored)) {
            Text(when {
                model.saving -> "جاري الحفظ…"
                model.dirty -> "تعديلات لسه متحفظتش في الملف"
                model.draftAt != null -> "آخر مسودة  ·  ${libraryDate(model.draftAt, true)}"
                else -> "مسودة مسترجعة"
            }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = Lunar.type.label, color = Lunar.colors.textMuted)
        }
        LibraryEditorBody(controller, libraryLook, style, Modifier.widthIn(max = 740.dp).weight(1f).fillMaxWidth(),
            hint = "اكتب براحتك…")
    }
    if (model.saving) {
        LibrarySheet({}, locked = true) { Box(Modifier.padding(18.dp)) { LibraryBusy("بنحفظ التعديلات…") } }
        return
    }
    when (panel) {
        EditPanel.HEADING -> LibraryForm("مستوى العنوان", dismiss) {
            for (level in 1..6) Option("عنوان $level") { controller.heading(level); dismiss() }
        }
        EditPanel.OPTIONS -> LibraryForm(model.title.ifBlank { "ملف جديد" }, dismiss) {
            Text(model.draftAt?.let { "آخر مسودة  ·  ${libraryDate(it, true)}" }
                ?: "الحفظ بيكتب التغييرات في الملف. الرجوع بيسيب التعديلات كمسودة.", style = Lunar.type.bodySmall)
            Option("معاينة") { focus.clearFocus(); panel = EditPanel.PREVIEW }
            Option("حفظ نسخة جديدة") { save(SaveMode.COPY) }
            if (model.key != null || model.restored || model.dirty)
                Option(if (model.key == null) "تجاهل المسودة…" else "ارجع للأصل…") { panel = EditPanel.DROP }
        }
        EditPanel.RESTORED -> LibraryForm("رجّعنا مسودتك", dismiss) {
            Text("اللي كتبته آخر مرة موجود هنا. الملف الأصلي لسه زي ما هو.")
            LibraryButton("كمّل كتابة", dismiss, Modifier.fillMaxWidth())
            Option(if (model.key == null) "تجاهل المسودة…" else "افتح الأصل…") { panel = EditPanel.DROP }
        }
        EditPanel.PROBLEM -> if (problem != null) LibraryForm("مشكلة في الملف", dismiss) {
            Text(problemText(problem), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            val retry = problem == LibraryProblem.NO_SPACE || problem == LibraryProblem.FAILED
            if (retry) LibraryButton("جرّب الحفظ تاني", { save(SaveMode.ORIGINAL) }, Modifier.fillMaxWidth())
            LibraryButton("حفظ نسخة جديدة", { save(SaveMode.COPY) }, Modifier.fillMaxWidth(),
                kind = if (retry) ButtonKind.Quiet else ButtonKind.Primary)
            if (problem == LibraryProblem.NO_ACCESS || problem == LibraryProblem.READ_ONLY)
                Option("اختار فولدر للكتابة") { dismiss(); actions.choosePlace(false) }
            if (model.key != null && problem != LibraryProblem.NOT_FOUND)
                Option("افتح الملف من جديد…") { panel = EditPanel.DROP }
            Option("ارجع للمسودة", click = dismiss)
        }
        EditPanel.DROP -> LibraryForm("تتجاهل المسودة؟", dismiss) {
            Text(if (model.key == null) "هتفقد اللي كتبته في المسودة."
                else "هنفتح الملف من مكانه وهتفقد التعديلات اللي لسه متحفظتش.")
            LibraryButton(if (model.key == null) "تجاهل المسودة" else "تجاهل وافتح الملف",
                { dismiss(); actions.dropDraft() }, Modifier.fillMaxWidth(), kind = ButtonKind.Danger)
            Option("إلغاء", click = dismiss)
        }
        EditPanel.PREVIEW -> EditorPreview(controller, model, style, dismiss)
        null -> Unit
    }
}

@Composable
private fun EditorPreview(controller: EditorController, model: EditorState, style: ReaderStyle, dismiss: () -> Unit) {
    val preview by produceState<ReaderState?>(null, controller, model.kind) {
        // Take the EditText snapshot on the UI thread once. Parse only the snapshot off the UI thread.
        val raw = controller.text
        value = withContext(Dispatchers.Default) {
            val blocks = MarkdownDoc.blocks(raw, model.kind)
            ReaderState("preview", model.title, model.kind, loading = false,
                sections = MarkdownDoc.sections(blocks), style = style)
        }
    }
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Lunar.colors.obsidian).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(horizontal = 16.dp)) { LibrarySheetTitle("معاينة قبل الحفظ", dismiss) }
            val reader = preview
            var explain by remember { mutableStateOf(false) }
            if (explain) Text("العلامات متاحة في القارئ بعد حفظ الملف.", style = Lunar.type.label)
            when {
                reader == null -> LibraryBusy("بنجهّز المعاينة…")
                reader.sections.isEmpty() -> QuietWater("لسه مفيش نص للمعاينة.")
                else -> LibraryReaderBody(reader, libraryLook, remember { ReaderScroller() },
                    onSelection = { _, _, _ -> explain = true }, onMark = {}, onTap = {}, onReadAt = { _, _ -> },
                    modifier = Modifier.weight(1f).widthIn(max = 740.dp).fillMaxWidth())
            }
        }
    }
}
