package com.myassistant.app.ui.daily

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.myassistant.app.streaks.StreakDay
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.tasks.Priority
import com.myassistant.app.tasks.TaskMath
import com.myassistant.app.ui.lunar.*
import java.time.LocalDate

// The plain version of the page: every feature and state, no design yet.

@Composable
fun DailyContent(state: DailyUiState, actions: DailyActions, modifier: Modifier = Modifier) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val (done, open) = state.tasks.partition { it.done }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.loading) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LunarSpinner() } }
            return@LazyColumn
        }
        state.loadError?.let { item { Problem(it, actions::refresh) } }

        item { Heading("العادات", "عادة جديدة", actions::newStreak) }
        if (state.streaks.isEmpty() && state.loadError == null) item { Quiet("لسه مفيش عادات. ضيف واحدة، أو قول لنوفا «عاوز ستريك قراية».") }
        items(state.streaks, key = { "habit-${it.id}" }) { StreakCard(it, it.id in state.pending, actions) }
        if (state.streaks.isNotEmpty()) item { ReminderRow(state.reminder, actions) }

        item { Heading("المهام", "مهمة جديدة", actions::newTask) }
        if (open.isEmpty() && state.loadError == null) item { Quiet(if (done.isEmpty()) "مفيش مهام. ضيف واحدة، أو قول لنوفا «ضيف مهمة»." else "خلصت كل المهام.") }
        items(open, key = { "task-${it.id}" }) { TaskCard(it, it.id in state.pending, actions) }
        if (done.isNotEmpty()) {
            item {
                LunarButton(onClick = { showDone = !showDone }, kind = ButtonKind.Ghost) {
                    Text(if (showDone) "اخفي اللي خلص" else "اللي خلص (${done.size})")
                }
            }
            if (showDone) items(done, key = { "task-${it.id}" }) { TaskCard(it, it.id in state.pending, actions) }
        }

        item { Text("مهام جوجل", style = Lunar.type.headingSmall) }
        when (val g = state.google) {
            GoogleState.Off -> item {
                Quiet("مش متوصلة. لو وصلتها هتشوفها هنا جنب مهامك.")
                LunarButton(onClick = actions::connectGoogle, kind = ButtonKind.Quiet) { Text("وصّل مهام جوجل") }
            }
            GoogleState.Loading -> item { LunarSpinner() }
            is GoogleState.Failed -> item { Problem(g.reason, actions::refresh) }
            is GoogleState.Ready -> {
                if (g.refreshing) item { Quiet("بحدّثها…") }
                if (g.tasks.isEmpty()) item { Quiet("مفيش مهام مفتوحة في جوجل.") }
                items(g.tasks, key = { it.id }) { TaskCard(it, false, actions) }
            }
        }
    }
    state.sheet?.let { Sheet(it, state, actions) }
}

@Composable
private fun Heading(title: String, add: String, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = Lunar.type.heading)
        LunarButton(onClick = onAdd, kind = ButtonKind.Soft) { Text(add) }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)

@Composable
private fun Problem(reason: String, retry: () -> Unit) {
    LunarCard(Modifier.fillMaxWidth(), tone = CardTone.Danger) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(reason)
            LunarButton(onClick = retry, kind = ButtonKind.Quiet) { Text("حاول تاني") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreakCard(s: StreakItem, busy: Boolean, actions: DailyActions) {
    LunarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = Lunar.type.headingSmall)
                    Quiet(StreakMath.daysText(s.current) + if (s.best > 0) " · أحسن رقم ${s.best}" else "")
                }
                More("خيارات ${s.title}", busy, listOf(
                    "تعديل" to { actions.editStreak(s.id) }, "الأيام اللي فاتت" to { actions.openHistory(s.id) }, "حذف" to { actions.askDeleteStreak(s.id) },
                ))
            }
            Text("النهارده ${StreakMath.number(s.today)} من ${StreakMath.amountText(s.goal, s.unit)}" + if (s.doneToday) " · تمّت" else "")
            LunarProgressBar({ s.progress }, Modifier.fillMaxWidth())
            val reached = s.week.count { it.reached }
            Text(
                s.week.asReversed().joinToString(" ") { if (it.reached) "●" else "○" }, color = Lunar.colors.textMuted,
                modifier = Modifier.semantics { contentDescription = "آخر ${s.week.size} أيام: $reached تمّوا" },
            )
            if (s.canLog) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!s.doneToday) LunarButton(onClick = { actions.completeToday(s.id) }, enabled = !busy) { Text("تمّت النهارده") }
                LunarButton(onClick = { actions.openLog(s.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("سجّل كمية") }
            } else Quiet("بتتحسب لما تأكد كل صلاة في وقتها.")
        }
    }
}

@Composable
private fun ReminderRow(r: ReminderState, actions: DailyActions) {
    LunarCard(Modifier.fillMaxWidth(), onClick = actions::openReminder) {
        Column(Modifier.padding(14.dp)) {
            Text(if (r.time == null) "تذكير بالليل: مقفول" else "تذكير بالليل: ${r.time}")
            if (r.time != null && r.blocked) Text("الإشعارات مقفولة، فالتذكير مش هيظهر", style = Lunar.type.bodySmall, color = Lunar.colors.danger)
        }
    }
}

@Composable
private fun TaskCard(t: TaskItem, busy: Boolean, actions: DailyActions) {
    LunarCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.editable) LunarCheck(t.done, { actions.setTaskDone(t.id, it) }, Modifier.semantics { contentDescription = t.title }, enabled = !busy)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(t.title)
                if (t.notes.isNotBlank()) Text(t.notes, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, maxLines = 2)
                val facts = listOfNotNull(
                    t.dueText?.let { if (t.overdue) "فات ميعادها: $it" else it },
                    t.priority.takeIf { it != Priority.NONE }?.let { "أولوية ${it.ar}" },
                    t.list,
                )
                if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = Lunar.type.bodySmall, color = if (t.overdue) Lunar.colors.danger else Lunar.colors.textMuted)
            }
            if (t.editable) More("خيارات ${t.title}", busy, listOf("تعديل" to { actions.editTask(t.id) }, "حذف" to { actions.askDeleteTask(t.id) }))
        }
    }
}

@Composable
private fun More(label: String, busy: Boolean, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        LunarIconButton(onClick = { open = true }, enabled = !busy) { Icon(NovaIcons.More, label) }
        LunarMenu(open, { open = false }) {
            options.forEach { (name, act) -> LunarMenuItem({ Text(name) }, onClick = { open = false; act() }) }
        }
    }
}

// ---------- what opens over the page ----------

@Composable
private fun Sheet(sheet: DailySheet, state: DailyUiState, actions: DailyActions) {
    when (sheet) {
        is DailySheet.DeleteStreak -> ConfirmDelete(
            "تحذف عادة «${sheet.title}»؟", if (sheet.current > 0) "هتخسر ${StreakMath.daysText(sheet.current)}، ومش هيرجعوا." else "مش هترجع.",
            sheet.id in state.pending, actions,
        )
        is DailySheet.DeleteTask -> ConfirmDelete("تحذف المهمة دي؟", "«${sheet.title}» مش هترجع.", sheet.id in state.pending, actions)
        is DailySheet.Log -> Form("سجّل في ${sheet.title}", sheet.id in state.pending, actions, save = "ضيف", extra = {
            if (sheet.today > 0) LunarButton(onClick = actions::subtractLogged, enabled = sheet.id !in state.pending, kind = ButtonKind.Quiet) { Text("نقّص") }
        }) {
            Quiet("المسجل النهارده ${StreakMath.amountText(sheet.today, sheet.unit)}" + if (sheet.left > 0) " · فاضل ${StreakMath.amountText(sheet.left, sheet.unit)}" else "")
            DraftField("الكمية (${DailyRules.unitName(sheet.unit)})", sheet.text, sheet.error, number = true) { actions.draft(sheet.copy(text = it, error = null)) }
        }
        is DailySheet.EditStreak -> EditStreak(sheet, state, actions)
        is DailySheet.EditTask -> EditTask(sheet, state, actions)
        is DailySheet.History -> LunarSheet(actions::dismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sheet.item.title, style = Lunar.type.heading)
                val days = sheet.days
                if (days == null) LunarSpinner() else days.forEach { HistoryLine(it, sheet.item.unit) }
            }
        }
        is DailySheet.Reminder -> ReminderForm(sheet, state, actions)
    }
}

@Composable
private fun HistoryLine(d: StreakDay, unit: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(TaskMath.dueText(d.day, TaskMath.today()), Modifier.weight(1f))
        Text((if (d.amount > 0) StreakMath.amountText(d.amount, unit) else "—") + if (d.reached) " · تمّت" else "", color = if (d.reached) Lunar.colors.success else Lunar.colors.textMuted)
    }
}

@Composable
private fun ConfirmDelete(title: String, text: String, busy: Boolean, actions: DailyActions) = LunarDialog(
    onDismissRequest = actions::dismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { LunarButton(onClick = actions::confirm, enabled = !busy, kind = ButtonKind.Danger) { Text("احذف") } },
    dismissButton = { LunarButton(onClick = actions::dismiss, kind = ButtonKind.Ghost) { Text("سيبها") } },
)

@Composable
private fun Form(
    title: String, busy: Boolean, actions: DailyActions, save: String = "احفظ", extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = LunarSheet(actions::dismiss) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = Lunar.type.heading)
        content()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LunarButton(onClick = actions::confirm, enabled = !busy) { Text(save) }
            extra()
            LunarButton(onClick = actions::dismiss, kind = ButtonKind.Ghost) { Text("إلغاء") }
        }
    }
}

/** Keeps what is being typed itself: text that goes round through the state can lose letters on Arabic keyboards. */
@Composable
private fun DraftField(label: String, value: String, error: String?, number: Boolean = false, lines: Int = 1, onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value) }
    LunarField(
        text, { text = it; onChange(it) }, Modifier.fillMaxWidth(), label = { Text(label) }, isError = error != null,
        supportingText = error?.let { { Text(it) } }, singleLine = lines == 1, maxLines = lines,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Quiet(label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, name) -> LunarChip(value == selected, { onSelect(value) }, { Text(name) }) }
    }
}

@Composable
private fun EditStreak(s: DailySheet.EditStreak, state: DailyUiState, actions: DailyActions) {
    Form(if (s.id == null) "عادة جديدة" else "تعديل العادة", (s.id ?: DailyModel.NEW_STREAK) in state.pending, actions) {
        DraftField("اسم العادة", s.title, s.titleError) { actions.draft(s.copy(title = it, titleError = null)) }
        DraftField("الهدف كل يوم", s.goal, s.goalError, number = true) { actions.draft(s.copy(goal = it, goalError = null)) }
        if (!s.unitLocked) Choice("بتتقاس بإيه؟", (DailyRules.units + s.unit).distinct().map { it to DailyRules.unitName(it) }, s.unit) { actions.draft(s.copy(unit = it)) }
    }
}

@Composable
private fun EditTask(s: DailySheet.EditTask, state: DailyUiState, actions: DailyActions) {
    val ctx = LocalContext.current
    val today = TaskMath.today()
    Form(if (s.id == null) "مهمة جديدة" else "تعديل المهمة", (s.id ?: DailyModel.NEW_TASK) in state.pending, actions) {
        DraftField("المهمة", s.title, s.titleError) { actions.draft(s.copy(title = it, titleError = null)) }
        DraftField("ملاحظات", s.notes, null, lines = 4) { actions.draft(s.copy(notes = it)) }
        Choice("الميعاد: ${s.dueText ?: "من غير"}", listOf(null to "من غير", today to "النهارده", today + 1 to "بكرة"), s.due) { actions.draft(s.copy(due = it)) }
        LunarButton(onClick = {
            val d = LocalDate.ofEpochDay(s.due ?: today)
            DatePickerDialog(ctx, { _, y, m, day -> actions.draft(s.copy(due = LocalDate.of(y, m + 1, day).toEpochDay())) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }, kind = ButtonKind.Quiet) { Text("يوم تاني") }
        Choice("الأولوية", Priority.entries.map { it to it.ar }, s.priority) { actions.draft(s.copy(priority = it)) }
    }
}

@Composable
private fun ReminderForm(s: DailySheet.Reminder, state: DailyUiState, actions: DailyActions) {
    val ctx = LocalContext.current
    Form("تذكير العادات", DailyModel.REMINDER in state.pending, actions) {
        Quiet("إشعار واحد بالليل بالعادات اللي لسه ماتمّتش.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("شغّال", Modifier.weight(1f))
            LunarSwitch(s.on, { actions.draft(s.copy(on = it, error = null)) }, Modifier.semantics { contentDescription = "تذكير العادات" })
        }
        if (s.on) LunarButton(onClick = {
            val (h, m) = (DailyRules.time(s.time) ?: "21:00").split(':').map { it.toInt() }
            TimePickerDialog(ctx, { _, hour, minute -> actions.draft(s.copy(time = "$hour:${minute.toString().padStart(2, '0')}", error = null)) }, h, m, false).show()
        }, kind = ButtonKind.Quiet) { Text("الساعة ${s.time}") }
        s.error?.let { Text(it, color = Lunar.colors.danger) }
        if (s.on && s.blocked) {
            Text("الإشعارات مقفولة لنوفا، فالتذكير مش هيظهر.", color = Lunar.colors.danger)
            LunarButton(onClick = actions::openPermissions, kind = ButtonKind.Quiet) { Text("افتح الأذونات") }
        }
    }
}
