package com.myassistant.app.ui.cycles

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleStatus
import com.myassistant.app.cycles.MarkResult
import com.myassistant.app.ui.lunar.*
import java.time.LocalDate

/** The plain working version of the page: it shows and does everything in [CyclesUiState]. Its look comes later. */
@Composable
fun CyclesContent(state: CyclesUiState, actions: CyclesActions, modifier: Modifier = Modifier) {
    val editor = state.editor
    val open = state.open
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        // Each view keeps its own scroll position.
        key(editor != null, open?.id) {
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    state.loading -> item { Quiet("بجيب الستريكات…") }
                    editor != null -> item { Editor(editor, (editor.id ?: CyclesModel.NEW) in state.pending, state.blocked, actions) }
                    open != null -> details(open, open.id in state.pending, actions)
                    else -> list(state, actions)
                }
            }
        }
    }
    state.dialog?.let { Question(it, state, actions) }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)

@Composable
private fun Pane(tone: CardTone = CardTone.Matte, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    LunarCard(onClick = onClick, tone = tone) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

// ---------- the list ----------

private fun LazyListScope.list(state: CyclesUiState, actions: CyclesActions) {
    state.loadError?.let {
        item { Pane(CardTone.Danger) { Text(it); LunarButton(actions::refresh, kind = ButtonKind.Quiet) { Text("جرّب تاني") } } }
    }
    if (state.blocked) item { Blocked(actions) }
    if (state.items.isEmpty() && state.loadError == null) item {
        Pane {
            Text("حاجة بتعملها كل فترة؟", style = Lunar.type.heading)
            Quiet("زي سقي الزرع كل 3 أيام. نوفا هيفكّرك في ميعادها ويحسب كام مرة ورا بعض.")
            LunarButton(actions::add) { Text("ضيف أول واحدة") }
            if (state.oldHabits) LunarButton(actions::openHabits, kind = ButtonKind.Ghost) { Text("عاداتك اليومية في العادات والمهام") }
        }
    }
    items(state.items, key = { it.id }) { c ->
        Pane(onClick = { actions.openDetails(c.id) }) {
            Text(c.title, style = Lunar.type.headingSmall, literal = true)
            Text(headline(c), color = tint(c.status), style = Lunar.type.bodyMid)
            Quiet("${c.repeat} · ${c.countText}")
            // One ahead of its date is only recorded from its details, where what it changes is shown first.
            if (c.canDo && !c.early) LunarButton({ actions.done(c.id) }, enabled = c.id !in state.pending) { Text(if (c.restart) "ابدأ من جديد" else "عملتها") }
        }
    }
}

@Composable
private fun Blocked(actions: CyclesActions) = Pane(CardTone.Danger) {
    Text("الإشعارات مقفولة، فالتذكير مش هيظهر.")
    LunarButton(actions::openPermissions, kind = ButtonKind.Quiet) { Text("افتح الأذونات") }
}

private fun headline(c: CycleItem): String = when (c.status) {
    CycleStatus.GRACE -> if (c.lastChance && !c.restart) "آخر فرصة النهارده" else "كان ميعادها ${c.dueText}، والسماح لحد ${c.graceEndText}"
    CycleStatus.DUE -> if (c.restart) "ميعادها النهارده، وتبدأ سلسلة جديدة" else "ميعادها النهارده"
    CycleStatus.BROKEN -> "السلسلة وقفت. الميعاد الجاي ${c.dueText}"
    CycleStatus.UPCOMING -> "الجاية ${c.dueText}"
    CycleStatus.DONE_TODAY -> "اتسجّلت النهارده · الجاية ${c.dueText}"
    CycleStatus.PAUSED -> "واقفة مؤقتًا"
}

@Composable
private fun tint(s: CycleStatus) = when (s) {
    CycleStatus.GRACE, CycleStatus.BROKEN -> Lunar.colors.danger
    CycleStatus.DUE -> Lunar.colors.accent
    CycleStatus.DONE_TODAY -> Lunar.colors.success
    else -> Lunar.colors.textMuted
}

// ---------- one streak ----------

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.details(c: CycleItem, busy: Boolean, actions: CyclesActions) {
    item {
        Pane {
            Text(c.title, Modifier.semantics { heading() }, style = Lunar.type.heading, literal = true)
            if (c.notes.isNotBlank()) Text(c.notes, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted, literal = true)
            Text(headline(c), color = tint(c.status))
            Quiet("${c.repeat} · " + if (c.fixed) "مواعيد ثابتة" else "بيتحسب من آخر مرة")
            Text("${c.countText} · أحسن رقم ${c.best}")
            Text(if (c.target == null) "الإجمالي ${c.total}" else "الإجمالي ${c.total} من ${c.target}")
            c.lastDoneText?.let { Quiet("آخر مرة $it") }
            if (c.marks.isNotEmpty()) Quiet("آخر المواعيد: " + c.marks.joinToString("، ") {
                when (it.result) { MarkResult.DONE -> "تمّت"; MarkResult.SKIPPED -> "اتعدّت"; MarkResult.MISSED -> "فاتت" }
            })
            Quiet(when {
                c.remindAt == null -> "من غير تذكير"
                c.nextReminder == null -> "التذكير ${c.remindAt}"
                else -> "التذكير الجاي ${c.nextReminder}"
            })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (c.canDo) LunarButton({ actions.done(c.id) }, enabled = !busy) { Text(if (c.early) "عملتها بدري" else if (c.restart) "ابدأ من جديد" else "عملتها") }
                if (c.undoId != null) LunarButton({ actions.undo(c.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("تراجع") }
                if (c.status == CycleStatus.PAUSED) LunarButton({ actions.askResume(c.id) }, enabled = !busy) { Text("كمّل") }
                else {
                    if (c.canDo) LunarButton({ actions.skip(c.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("عدّي المرة دي") }
                    LunarButton({ actions.pause(c.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("وقّفها مؤقتًا") }
                }
                LunarButton({ actions.edit(c.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("تعديل") }
                LunarButton({ actions.askDelete(c.id) }, enabled = !busy, kind = ButtonKind.Danger) { Text("حذف") }
            }
        }
    }
    item {
        val ctx = LocalContext.current
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("السجل", Modifier.weight(1f).semantics { heading() }, style = Lunar.type.heading)
            LunarButton({ pickDay(ctx, c.today, max = c.today) { actions.askAdd(c.id, it) } }, enabled = !busy, kind = ButtonKind.Ghost) { Text("ضيف يوم نسيته") }
        }
    }
    if (c.history.isEmpty()) item { Quiet("لسه مفيش حاجة متسجلة.") }
    items(c.history, key = { "r${it.id}" }) { r -> Record(c, r, busy, actions) }
}

@Composable
private fun Record(c: CycleItem, r: CycleRecord, busy: Boolean, actions: CyclesActions) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.dayText, style = Lunar.type.bodyMid)
            val what = when (r.kind) {
                CycleRecordKind.DONE -> "اتعملت"; CycleRecordKind.SKIP -> "اتعدّت"; CycleRecordKind.PAUSE -> "وقفت مؤقتًا"; CycleRecordKind.RESUME -> "كمّلت"
                CycleRecordKind.MISSED -> "فاتت"
            }
            Quiet(if (r.dueText == null) what else "$what · الميعاد ${r.dueText}")
        }
        if (r.editable) Box {
            LunarIconButton({ menu = true }, enabled = !busy) { Icon(NovaIcons.More, "تعديل تسجيل ${r.dayText}", tint = Lunar.colors.textMuted) }
            LunarMenu(menu, { menu = false }) {
                LunarMenuItem({ Text("انقله ليوم تاني") }, onClick = { menu = false; pickDay(ctx, r.day, max = c.today) { actions.askMove(c.id, r.id, it) } })
                LunarMenuItem({ Text("شيله") }, onClick = { menu = false; actions.askRemove(c.id, r.id) })
            }
        }
    }
}

// ---------- the editor ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Editor(d: CycleDraft, busy: Boolean, blocked: Boolean, actions: CyclesActions) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DraftField("الاسم", d.title, d.titleError) { actions.draft(d.copy(title = it, titleError = null)) }

        Text("كل قد إيه؟", style = Lunar.type.headingSmall)
        Chips {
            CycleUnit.entries.forEach { u -> LunarChip(d.unit == u, { actions.draft(d.copy(unit = u, everyError = null)) }, { Text(u.ar) }) }
        }
        if (d.unit == CycleUnit.WEEKDAYS) {
            Chips {
                CycleMath.week.forEach { w ->
                    LunarChip(w in d.weekdays, { actions.draft(d.copy(weekdays = if (w in d.weekdays) d.weekdays - w else d.weekdays + w, everyError = null)) }, { Text(CycleMath.dayName(w)) })
                }
            }
            d.everyError?.let { Text(it, color = Lunar.colors.danger, style = Lunar.type.bodySmall) }
        } else {
            DraftField("كل كام ${d.unit.ar}", d.every, d.everyError, number = true) { actions.draft(d.copy(every = it, everyError = null)) }
            Chips {
                LunarChip(!d.fixed, { actions.draft(d.copy(fixed = false)) }, { Text("من آخر مرة") })
                LunarChip(d.fixed, { actions.draft(d.copy(fixed = true)) }, { Text("مواعيد ثابتة") })
            }
            Quiet(if (d.fixed) "المواعيد ثابتة حتى لو اتأخرت" else "الميعاد الجاي بيتحسب من آخر مرة عملتها")
        }

        Line(if (d.id == null) "أول ميعاد: ${d.startText}" else "الميعاد الجاي: ${d.startText}") {
            LunarButton({ pickDay(ctx, d.start, min = CycleMath.today()) { actions.draft(d.copy(start = it)) } }, kind = ButtonKind.Quiet) { Text("غيّره") }
        }
        d.moved?.let { Quiet(it) }

        Line("تذكير") { LunarSwitch(d.remindOn, { actions.draft(d.copy(remindOn = it)) }, Modifier.semantics { contentDescription = "تذكير" }) }
        if (d.remindOn) {
            LunarButton({
                TimePickerDialog(ctx, { _, h, m -> actions.draft(d.copy(remindAt = h * 60 + m)) }, d.remindAt / 60, d.remindAt % 60, false).show()
            }, kind = ButtonKind.Quiet) { Text("الساعة ${CycleMath.clock(d.remindAt)}") }
            if (blocked) Blocked(actions)
        }

        if (d.preview.isNotEmpty()) Pane {
            Text("المواعيد الجاية", style = Lunar.type.headingSmall)
            d.preview.forEach { Text(it, style = Lunar.type.bodyMid) }
            d.firstReminder?.let { Quiet("أول تذكير $it") }
        }

        if (d.maxGrace > 0) {
            Text("السماح لو اتأخرت", style = Lunar.type.headingSmall)
            Chips {
                (0..d.maxGrace).forEach { n -> LunarChip(d.shownGrace == n, { actions.draft(d.copy(grace = n)) }, { Text(if (n == 0) "من غير" else if (n == 1) "يوم" else if (n == 2) "يومين" else "$n أيام") }) }
            }
        }
        DraftField("هدف لعدد المرات (اختياري)", d.target, d.targetError, number = true) { actions.draft(d.copy(target = it, targetError = null)) }
        DraftField("ملاحظات (اختياري)", d.notes, null, lines = 4) { actions.draft(d.copy(notes = it)) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LunarButton(actions::save, enabled = !busy) { Text(if (busy) "بحفظ…" else "احفظ") }
            LunarButton({ actions.back() }, kind = ButtonKind.Ghost) { Text("إلغاء") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Line(text: String, end: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f))
    end()
}

/** Keeps what is being typed itself: text that goes round through the state can lose letters on Arabic keyboards. */
@Composable
private fun DraftField(label: String, value: String, error: String?, number: Boolean = false, lines: Int = 1, onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value) }
    LunarField(
        text, { text = it; onChange(it) }, Modifier.fillMaxWidth(), label = { Text(label) }, isError = error != null,
        supportingText = error?.let { { Text(it) } }, singleLine = lines == 1, maxLines = lines,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
}

/** The phone's own date picker, between [min] and [max] (epoch days). */
private fun pickDay(ctx: Context, day: Long, min: Long? = null, max: Long? = null, then: (Long) -> Unit) {
    fun millis(d: Long) = LocalDate.ofEpochDay(d).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val d = LocalDate.ofEpochDay(day)
    DatePickerDialog(ctx, { _, y, m, n -> then(LocalDate.of(y, m + 1, n).toEpochDay()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
        min?.let { datePicker.minDate = millis(it) }
        max?.let { datePicker.maxDate = millis(it) }
    }.show()
}

// ---------- questions ----------

@Composable
private fun Question(q: CycleDialog, state: CyclesUiState, actions: CyclesActions) {
    val ctx = LocalContext.current
    val id = when (q) {
        CycleDialog.Discard -> null
        is CycleDialog.Delete -> q.id
        is CycleDialog.Early -> q.token.id
        is CycleDialog.Resume -> q.id
        is CycleDialog.Correct -> q.id
    }
    val busy = id in state.pending
    val (title, body, yes) = when (q) {
        CycleDialog.Discard -> Triple("تسيب التعديل؟", "اللي كتبته مش هيتحفظ.", "سيبه")
        is CycleDialog.Delete -> Triple("تحذف «${q.title}»؟", if (q.total == 0) "مش هترجع." else "سجلها كله (${q.total} مرة) هيتحذف ومش هيرجع.", "احذف")
        is CycleDialog.Early -> Triple("تسجّل «${q.title}» قبل ميعادها؟", q.effect, "سجّل")
        is CycleDialog.Resume -> Triple("تكمّل «${q.title}»؟", "أول ميعاد: ${q.dueText}. العدد زي ما هو.", "كمّل")
        is CycleDialog.Correct -> Triple(q.question, q.effect, "تمام")
    }
    LunarDialog(
        onDismissRequest = actions::dismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                if (q is CycleDialog.Resume) LunarButton({ pickDay(ctx, q.due, min = CycleMath.today()) { actions.resumeFrom(it) } }, kind = ButtonKind.Quiet) { Text("يوم تاني") }
            }
        },
        confirmButton = {
            LunarButton(actions::confirm, enabled = !busy, kind = if (q is CycleDialog.Delete || q == CycleDialog.Discard) ButtonKind.Danger else ButtonKind.Primary) { Text(yes) }
        },
        dismissButton = { LunarButton(actions::dismiss, kind = ButtonKind.Ghost) { Text("إلغاء") } },
    )
}
