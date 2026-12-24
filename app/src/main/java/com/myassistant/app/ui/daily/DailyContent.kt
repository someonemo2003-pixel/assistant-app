package com.myassistant.app.ui.daily

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.myassistant.app.streaks.StreakDay
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.tasks.Priority
import com.myassistant.app.tasks.TaskMath
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.UniverseSettings
import java.time.LocalDate

@Composable
fun DailyContent(state: DailyUiState, actions: DailyActions, modifier: Modifier = Modifier) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val (done, open) = remember(state.tasks) { state.tasks.partition { it.done } }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val columns = if (maxWidth >= 360.dp && LocalDensity.current.fontScale <= 1.15f) 2 else 1
        // Only habits share a row. Tasks, notices and an unpaired final habit get the full width.
        val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.loading) {
                item(span = full) { Loading("بجيب العادات والمهام…") }
                return@LazyVerticalGrid
            }
            state.loadError?.let { item(span = full) { Problem(it, actions::refresh) } }

            item(key = "habits", span = full) {
                val total = state.streaks.size
                Heading("عادات النهارده", if (total == 0) null else "${state.streaks.count { it.doneToday }} من $total",
                    "عادة جديدة", actions::newStreak)
            }
            if (state.streaks.isEmpty() && state.loadError == null) item(span = full) {
                Hint("ابدأ بعادة صغيرة", "اضغط على علامة الزائد، أو قول لنوفا «عاوز عادة يومية قراية ٥ صفحات كل يوم».")
            }
            itemsIndexed(
                state.streaks, key = { _, s -> "habit-${s.id}" },
                span = { index, _ -> GridItemSpan(if (index == state.streaks.lastIndex) maxCurrentLineSpan else 1) },
            ) { _, s -> StreakCard(s, s.id in state.pending, actions) }
            if (state.streaks.isNotEmpty()) item(key = "reminder", span = full) {
                ReminderRow(state.reminder, DailyModel.REMINDER in state.pending, actions)
            }

            item(key = "tasks", span = full) {
                Heading("المهام", open.size.takeIf { it > 0 }?.toString(), "مهمة جديدة", actions::newTask)
            }
            if (open.isEmpty() && state.loadError == null) item(span = full) {
                if (done.isEmpty()) Hint("لسه مفيش مهام", "اضغط على علامة الزائد، أو قول لنوفا «ضيف مهمة شراء اللبن بكرة».")
                else Hint("خلّصت كل مهامك", "هتلاقي اللي خلص تحت لو حبيت تفتحه تاني.")
            }
            items(open, key = { "task-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) {
                TaskCard(it, it.id in state.pending, actions)
            }
            if (done.isNotEmpty()) {
                item(key = "completed", span = full) {
                    LunarButton(
                        onClick = { showDone = !showDone }, modifier = Modifier.fillMaxWidth()
                            .semantics { stateDescription = if (showDone) "مفتوحة" else "مقفولة" },
                        kind = ButtonKind.Ghost,
                    ) {
                        Text("اللي خلص (${done.size})", Modifier.weight(1f))
                        Icon(if (showDone) NovaIcons.ChevronUp else NovaIcons.ChevronDown, null)
                    }
                }
                if (showDone) items(done, key = { "task-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) {
                    TaskCard(it, it.id in state.pending, actions)
                }
            }

            item(key = "google", span = full) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(NovaIcons.Globe, null, tint = Lunar.colors.nova)
                    Text("مهام جوجل", Modifier.weight(1f).semantics { heading() }, style = Lunar.type.heading)
                    if (state.google is GoogleState.Ready) {
                        LunarIconButton(onClick = actions::refresh, enabled = !state.google.refreshing) {
                            Icon(NovaIcons.Refresh, "تحديث مهام جوجل")
                        }
                    }
                }
            }
            when (val g = state.google) {
                GoogleState.Off -> item(span = full) {
                    LunarCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Quiet("وصّل حسابك عشان تشوف مهام جوجل المفتوحة هنا. التعديل من جوجل.")
                            LunarButton(onClick = actions::connectGoogle, kind = ButtonKind.Soft) { Text("وصّل مهام جوجل") }
                        }
                    }
                }
                GoogleState.Loading -> item(span = full) { Loading("بجيب مهام جوجل…") }
                is GoogleState.Failed -> item(span = full) { Problem(g.reason, actions::refresh) }
                is GoogleState.Ready -> {
                    if (g.refreshing) item(span = full) { Loading("بحدّث مهام جوجل…") }
                    item(span = full) {
                        Quiet(if (g.tasks.isEmpty()) "مفيش مهام مفتوحة في جوجل." else "للقراية بس. عدّل المهام دي من جوجل.")
                    }
                    items(g.tasks, key = { "google-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) {
                        TaskCard(it, false, actions)
                    }
                }
            }
        }
    }
    state.sheet?.let { Sheet(it, state, actions) }
}

@Composable
private fun Heading(title: String, count: String?, add: String, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Lunar.type.heading)
        if (count != null) Text(count, style = Lunar.type.label, color = Lunar.colors.accent)
        LunarIconButton(onClick = onAdd, filled = true) { Icon(NovaIcons.Add, add, tint = Lunar.colors.accent) }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)

@Composable
private fun Hint(title: String, text: String) {
    LunarCard {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconWell { Icon(NovaIcons.Orbit, null) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = Lunar.type.headingSmall)
                Quiet(text)
            }
        }
    }
}

@Composable
private fun Loading(label: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!UniverseSettings.calm) LunarSpinner(size = 22.dp)
        Quiet(label)
    }
}

@Composable
private fun Problem(reason: String, retry: () -> Unit) {
    LunarCard(tone = CardTone.Danger) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(NovaIcons.Warning, null, tint = Lunar.colors.danger)
            Text(reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LunarButton(onClick = retry, kind = ButtonKind.Quiet) { Text("حاول تاني") }
        }
    }
}

// A pearl marks today's amount. The seven marks below it stay discrete, even for decimal goals.
@Composable
private fun HabitDial(s: StreakItem) {
    val tint = if (s.doneToday) Lunar.colors.success else Lunar.colors.accent
    val pearl = Lunar.colors.text
    val target = if (s.doneToday) 1f else s.progress
    val progress = animateFloatAsState(target, if (UniverseSettings.calm) snap() else tween(380), label = "habit")
    Box(
        Modifier.size(94.dp).clearAndSetSemantics {
            contentDescription = if (s.doneToday) "تمّت النهارده" else "تقدّم النهارده"
            progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f)
        }.drawWithCache {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension * .4f
            val edge = Offset(c.x - r, c.y - r)
            val bounds = Size(2 * r, 2 * r)
            val track = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
            val glow = Brush.radialGradient(listOf(tint.copy(alpha = .18f), Color.Transparent), c, r)
            val arc = Brush.linearGradient(listOf(tint, pearl), edge, c + Offset(r, r))
            onDrawBehind {
                drawCircle(glow, r)
                drawCircle(tint.copy(alpha = .16f), r, style = track)
                repeat(12) {
                    rotate(30f * it) {
                        drawLine(tint.copy(alpha = .5f), Offset(c.x, 2.dp.toPx()), Offset(c.x, 4.dp.toPx()), 1.dp.toPx())
                    }
                }
                val sweep = progress.value * 360f
                if (sweep > 0f) {
                    drawArc(arc, -90f, sweep, false, edge, bounds, style = track)
                    rotate(sweep) {
                        val tip = Offset(c.x, c.y - r)
                        drawCircle(tint.copy(alpha = .24f), 7.dp.toPx(), tip)
                        drawCircle(pearl, 3.5.dp.toPx(), tip)
                    }
                }
            }
        }, contentAlignment = Alignment.Center,
    ) {
        when {
            s.doneToday -> Icon(NovaIcons.Check, null, Modifier.size(30.dp), tint = tint)
            LocalDensity.current.fontScale > 1.5f -> Icon(NovaIcons.Orbit, null, tint = tint)
            else -> Text("${(target * 100).toInt()}٪", style = Lunar.type.headingSmall, color = pearl)
        }
    }
}

private fun amount(value: Double, unit: String) = "${DailyRules.exact(value)} ${StreakMath.unitText(unit, value)}"

@Composable
private fun StreakCard(s: StreakItem, busy: Boolean, actions: DailyActions) {
    LunarCard(tone = if (s.doneToday) CardTone.Success else CardTone.Raised) {
        Row(Modifier.padding(start = 14.dp, top = 4.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.title, Modifier.weight(1f), style = Lunar.type.headingSmall, literal = true)
            More("خيارات ${s.title}", busy, listOf(
                "تعديل" to { actions.editStreak(s.id) },
                "الأيام اللي فاتت" to { actions.openHistory(s.id) },
                "حذف" to { actions.askDeleteStreak(s.id) },
            ))
        }
        Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            HabitDial(s)
            Text("${DailyRules.exact(s.today)} من ${amount(s.goal, s.unit)}",
                style = Lunar.type.bodyMid, textAlign = TextAlign.Center)
            val reached = s.week.count { it.reached }
            Column(
                Modifier.fillMaxWidth().clip(Lunar.shapes.small)
                    .clickable(enabled = !busy, role = Role.Button, onClickLabel = "عرض سجل ${s.title}") { actions.openHistory(s.id) }
                    .heightIn(min = 48.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.widthIn(max = 160.dp).fillMaxWidth().padding(vertical = 3.dp)
                        .semantics { contentDescription = "حققت الهدف في $reached من آخر ${s.week.size} أيام" },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    s.week.asReversed().forEach { day ->
                        val color = if (day.reached) Lunar.colors.success else Lunar.colors.mist.copy(alpha = .24f)
                        Box(Modifier.weight(1f).height(5.dp).background(color, Lunar.shapes.pill))
                    }
                }
                Text(StreakMath.daysText(s.current), style = Lunar.type.label, color = Lunar.colors.accent, textAlign = TextAlign.Center)
                Quiet("أحسن رقم ${s.best}")
            }
            if (s.canLog) {
                Row(Modifier.widthIn(max = 320.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    LunarButton(
                        onClick = { actions.openLog(s.id) }, enabled = !busy,
                        modifier = Modifier.weight(1f).semantics {
                            contentDescription = "سجّل كمية في ${s.title}"
                        }, kind = if (s.doneToday) ButtonKind.Quiet else ButtonKind.Primary,
                        contentPadding = PaddingValues(6.dp),
                    ) { Text("سجّل", textAlign = TextAlign.Center) }
                    if (!s.doneToday) LunarIconButton(onClick = { actions.completeToday(s.id) }, enabled = !busy, filled = true) {
                        Icon(NovaIcons.Check, "كمّل هدف ${s.title} النهارده", tint = Lunar.colors.success)
                    }
                }
            } else Text("بتتحسب لما تأكّد كل صلاة في وقتها.", style = Lunar.type.bodySmall,
                color = Lunar.colors.textMuted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ReminderRow(r: ReminderState, busy: Boolean, actions: DailyActions) {
    LunarCard {
        Row(Modifier.fillMaxWidth().clickable(enabled = !busy, role = Role.Button, onClick = actions::openReminder)
            .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(NovaIcons.Bell, null, tint = Lunar.colors.accent)
            Text("تذكير بالليل", Modifier.weight(1f), style = Lunar.type.bodyMid)
            Text(if (busy) "بحفظ…" else r.time ?: "مقفول", color = Lunar.colors.accent, style = Lunar.type.label)
            Icon(NovaIcons.Edit, null, Modifier.size(18.dp), tint = Lunar.colors.textMuted)
        }
        if (r.time != null && r.blocked) PermissionWarning(actions)
    }
}

@Composable
private fun PermissionWarning(actions: DailyActions) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("الإشعارات مقفولة لنوفا، فالتذكير مش هيظهر.", color = Lunar.colors.danger)
        LunarButton(onClick = actions::openPermissions, kind = ButtonKind.Quiet) { Text("افتح الأذونات") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(t: TaskItem, busy: Boolean, actions: DailyActions) {
    LunarCard {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
            if (t.editable) {
                LunarCheck(t.done, { actions.setTaskDone(t.id, it) }, Modifier.semantics {
                    contentDescription = if (t.done) "افتح ${t.title} تاني" else "خلّص ${t.title}"
                }, enabled = !busy)
            } else {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(NovaIcons.Lock, "للقراية بس", Modifier.size(18.dp), tint = Lunar.colors.textMuted)
                }
            }
            Column(Modifier.weight(1f).padding(vertical = 10.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(t.title, style = Lunar.type.bodyMid, literal = true,
                    color = if (t.done) Lunar.colors.textMuted else Lunar.colors.text,
                    textDecoration = if (t.done) TextDecoration.LineThrough else null)
                if (t.notes.isNotBlank()) Text(t.notes, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, literal = true)
                if (t.dueText != null || t.priority != Priority.NONE || t.list != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        t.dueText?.let {
                            Text(if (t.overdue) "فات ميعادها · $it" else it, style = Lunar.type.label,
                                color = if (t.overdue) Lunar.colors.danger else Lunar.colors.accent)
                        }
                        if (t.priority != Priority.NONE) {
                            val tint = if (t.priority == Priority.HIGH) Lunar.colors.nova else Lunar.colors.silver
                            Text("أولوية ${t.priority.ar}", Modifier.background(tint.copy(alpha = .1f), Lunar.shapes.chip)
                                .padding(horizontal = 8.dp, vertical = 2.dp), color = tint, style = Lunar.type.label)
                        }
                        t.list?.let { Text(it, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, literal = true) }
                    }
                }
            }
            if (t.editable) More("خيارات ${t.title}", busy, listOf(
                "تعديل" to { actions.editTask(t.id) }, "حذف" to { actions.askDeleteTask(t.id) },
            ))
        }
    }
}

@Composable
private fun More(label: String, busy: Boolean, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (busy) {
            Box(Modifier.size(48.dp).semantics { contentDescription = "بحفظ التغيير" }, contentAlignment = Alignment.Center) {
                if (UniverseSettings.calm) Icon(NovaIcons.Orbit, null) else LunarSpinner(size = 20.dp)
            }
        } else {
            LunarIconButton(onClick = { open = true }) { Icon(NovaIcons.More, label, tint = Lunar.colors.textMuted) }
            LunarMenu(open, { open = false }) {
                options.forEach { (name, act) -> LunarMenuItem({ Text(name) }, onClick = { open = false; act() }) }
            }
        }
    }
}

// ---------- what opens over the page ----------

@Composable
private fun Sheet(sheet: DailySheet, state: DailyUiState, actions: DailyActions) {
    when (sheet) {
        is DailySheet.DeleteStreak -> ConfirmDelete(
            "تحذف العادة دي؟", sheet.title,
            if (sheet.current > 0) "هتخسر ${StreakMath.daysText(sheet.current)}، ومش هيرجعوا." else "مش هترجع.",
            sheet.id in state.pending, actions,
        )
        is DailySheet.DeleteTask -> ConfirmDelete("تحذف المهمة دي؟", sheet.title, "مش هترجع.", sheet.id in state.pending, actions)
        is DailySheet.Log -> Form("سجّل كمية", sheet.id in state.pending, actions, save = "ضيف", extra = {
            if (sheet.today > 0) LunarButton(onClick = actions::subtractLogged, enabled = sheet.id !in state.pending,
                kind = ButtonKind.Quiet) { Text("نقّص") }
        }) {
            LunarCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(sheet.title, style = Lunar.type.headingSmall, literal = true)
                    Quiet("المسجّل النهارده ${amount(sheet.today, sheet.unit)}")
                    if (sheet.left > 0) Text("فاضل ${amount(sheet.left, sheet.unit)}", color = Lunar.colors.accent)
                }
            }
            DraftField("الكمية (${DailyRules.unitName(sheet.unit)})", sheet.text, sheet.error, number = true) {
                actions.draft(sheet.copy(text = it, error = null))
            }
        }
        is DailySheet.EditStreak -> EditStreak(sheet, state, actions)
        is DailySheet.EditTask -> EditTask(sheet, state, actions)
        is DailySheet.History -> History(sheet, actions)
        is DailySheet.Reminder -> ReminderForm(sheet, state, actions)
    }
}

@Composable
private fun History(sheet: DailySheet.History, actions: DailyActions) = LunarSheet(actions::dismiss) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetTitle("الأيام اللي فاتت", actions)
        val s = sheet.item
        val days = sheet.days
        Text(s.title, style = Lunar.type.heading, literal = true)
        Quiet("${StreakMath.daysText(s.current)} · أحسن رقم ${s.best}")
        when {
            days == null -> Loading("بجيب السجل…")
            days.isEmpty() -> Quiet("مفيش أيام للعرض.")
            else -> {
                val today = TaskMath.today()
                Text("حققت الهدف في ${days.count { it.reached }} من آخر ${days.size} يوم", color = Lunar.colors.accent)
                days.forEachIndexed { i, day ->
                    if (i % 7 == 0) LunarDivider()
                    HistoryLine(day, s.unit, today)
                }
            }
        }
    }
}

@Composable
private fun HistoryLine(d: StreakDay, unit: String, today: Long) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (d.reached) NovaIcons.CheckCircle else NovaIcons.Orbit, if (d.reached) "تمّت" else "لسه",
            Modifier.size(18.dp), tint = if (d.reached) Lunar.colors.success else Lunar.colors.textFaint)
        Text(TaskMath.dueText(d.day, today), Modifier.weight(1f), style = Lunar.type.bodyMid)
        Text(if (d.amount > 0) amount(d.amount, unit) else "—", Modifier.weight(1f), textAlign = TextAlign.End,
            color = if (d.reached) Lunar.colors.success else Lunar.colors.textMuted)
    }
}

@Composable
private fun ConfirmDelete(title: String, item: String, warning: String, busy: Boolean, actions: DailyActions) = LunarDialog(
    onDismissRequest = actions::dismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item, literal = true, color = Lunar.colors.text)
            Text(warning)
        }
    },
    confirmButton = {
        LunarButton(onClick = actions::confirm, enabled = !busy, kind = ButtonKind.Danger, contentPadding = PaddingValues(10.dp)) {
            Text(if (busy) "بحذف…" else "احذف")
        }
    },
    dismissButton = { LunarButton(onClick = actions::dismiss, kind = ButtonKind.Ghost, contentPadding = PaddingValues(10.dp)) { Text("سيبها") } },
)

@Composable
private fun SheetTitle(title: String, actions: DailyActions) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Lunar.type.heading)
        LunarIconButton(onClick = actions::dismiss) { Icon(NovaIcons.Close, "اقفل") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Form(
    title: String, busy: Boolean, actions: DailyActions, save: String = "احفظ",
    extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = LunarSheet(actions::dismiss) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetTitle(title, actions)
        content()
        LunarDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LunarButton(onClick = actions::confirm, enabled = !busy) { Text(if (busy) "بحفظ…" else save) }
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
        if (s.unitLocked || (s.id == null && StreakMath.key(s.title.trim()) == StreakMath.PRAYERS)) {
            Quiet("الوحدة صلوات، وبتأكّد كل صلاة في وقتها.")
        } else {
            Choice("بتتقاس بإيه؟", (DailyRules.units + s.unit).distinct().map { it to DailyRules.unitName(it) }, s.unit) {
                actions.draft(s.copy(unit = it))
            }
        }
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
        if (s.on && s.blocked) PermissionWarning(actions)
    }
}
