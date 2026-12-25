@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui.cycles

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleStatus
import com.myassistant.app.cycles.MarkResult
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.LiveSkyPreview
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CyclesContent(state: CyclesUiState, actions: CyclesActions, modifier: Modifier = Modifier) {
    val editor = state.editor
    val open = state.open
    val listPosition = rememberLazyListState()
    val detailsPosition = key(open?.id) { rememberLazyListState() }
    Box(modifier.fillMaxSize().navigationBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        val frame = Modifier.widthIn(max = 600.dp).fillMaxSize()
        when {
            state.loading -> Quiet("بجيب الستريكات…", Modifier.padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite })
            editor != null -> key(editor.id) {
                Editor(editor, (editor.id ?: CyclesModel.NEW) in state.pending, state.blocked, actions, frame)
            }
            else -> LazyColumn(
                frame, state = if (open == null) listPosition else detailsPosition,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.loadError?.let {
                    item { Pane(CardTone.Danger) { Text(it); LunarButton(actions::refresh, kind = ButtonKind.Quiet) { Text("جرّب تاني") } } }
                }
                if (state.blocked) item { Blocked(actions) }
                if (open != null) details(open, open.id in state.pending, actions)
                else list(state, actions)
            }
        }
    }
    state.dialog?.let { Question(it, state, actions) }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)

@Composable
private fun Pane(tone: CardTone = CardTone.Matte, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    LunarCard(onClick = onClick, tone = tone) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
    }

@Composable
private fun Blocked(actions: CyclesActions) = Pane(CardTone.Danger) {
    Text("الإشعارات مقفولة، فالتذكير مش هيظهر.")
    LunarButton(actions::openPermissions, kind = ButtonKind.Quiet) { Text("افتح الأذونات") }
}

@Composable
private fun StreakIcon() {
    IconWell(size = 46.dp, color = Lunar.colors.success) {
        Icon(NovaIcons.Streaks, null, Modifier.size(25.dp), tint = Lunar.colors.success)
    }
}

// ---------- list ----------

private fun LazyListScope.list(state: CyclesUiState, actions: CyclesActions) {
    if (state.items.isEmpty()) {
        if (state.loadError == null) item {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LiveSkyPreview(Modifier.size(156.dp), miniature = true)
                Text("عايز تكرّر إيه؟", style = Lunar.type.title)
                Text("زي سقي الزرع كل ٣ أيام. نوفا هيفكّرك في ميعادها ويحسب كام مرة ورا بعض.",
                    Modifier.padding(16.dp), style = Lunar.type.body, color = Lunar.colors.textMuted, textAlign = TextAlign.Center)
                LunarButton(actions::add) { Text("ضيف أول ستريك") }
                if (state.oldHabits) LunarButton(actions::openHabits, kind = ButtonKind.Ghost) {
                    Text("عاداتك اليومية في العادات والمهام")
                }
            }
        }
        return
    }
    item(key = "summary") {
        val due = state.items.count { it.status == CycleStatus.GRACE || it.status == CycleStatus.DUE }
        val date = remember(state.items.first().today) {
            LocalDate.ofEpochDay(state.items.first().today).format(DateTimeFormatter.ofPattern("EEEE، d MMMM", Locale.forLanguageTag("ar-EG")))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Quiet(date)
                Text(when (due) {
                    0 -> "مفيش حاجة مطلوبة دلوقتي"
                    1 -> "عندك واحدة النهارده"
                    2 -> "عندك اتنين النهارده"
                    else -> "عندك $due النهارده"
                }, Modifier.semantics { heading() }, style = Lunar.type.title)
            }
            LiveSkyPreview(Modifier.size(112.dp), miniature = true)
        }
    }
    // The model already supplies the order, including the last day of grace before today's entries.
    state.items.groupBy { it.status }.forEach { (status, group) ->
        val section = when (status) {
            CycleStatus.GRACE, CycleStatus.DUE -> null
            CycleStatus.BROKEN -> "ابدأ من جديد"
            CycleStatus.UPCOMING -> "اللي جاي"
            CycleStatus.DONE_TODAY -> "اتعملت النهارده"
            CycleStatus.PAUSED -> "موقوفة مؤقتًا"
        }
        if (section != null) item(key = status.name) {
            Text(section, Modifier.padding(top = 4.dp).semantics { heading() }, style = Lunar.type.heading)
        }
        items(group, key = { it.id }) { c -> StreakCard(c, c.id in state.pending, actions) }
    }
}

private fun headline(c: CycleItem): String = when (c.status) {
    CycleStatus.GRACE -> if (c.lastChance && !c.restart) "آخر فرصة النهارده" else "كان ميعادها ${c.dueText}، والسماح لحد ${c.graceEndText}"
    CycleStatus.DUE -> if (c.restart) "النهارده · بداية جديدة" else if (c.mustToday) "لازم النهارده" else "النهارده"
    CycleStatus.BROKEN -> "السلسلة وقفت · الجاية ${c.dueText}"
    CycleStatus.UPCOMING -> "الجاية ${c.dueText}"
    CycleStatus.DONE_TODAY -> "اتعملت · الجاية ${c.dueText}"
    CycleStatus.PAUSED -> "واقفة مؤقتًا"
}

@Composable
private fun Status(c: CycleItem) {
    val color = when (c.status) {
        CycleStatus.GRACE, CycleStatus.BROKEN -> Lunar.colors.danger
        CycleStatus.DONE_TODAY -> Lunar.colors.success
        else -> Lunar.colors.accent
    }
    Row(Modifier.background(color.copy(alpha = .10f), Lunar.shapes.chip).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(when (c.status) {
            CycleStatus.DONE_TODAY -> NovaIcons.CheckCircle
            CycleStatus.GRACE, CycleStatus.BROKEN -> NovaIcons.Warning
            else -> NovaIcons.Dawn
        }, null, Modifier.size(16.dp), tint = color)
        Text(headline(c), style = Lunar.type.label, color = color)
    }
}

@Composable
private fun StreakCard(c: CycleItem, busy: Boolean, actions: CyclesActions) {
    val open = { actions.openDetails(c.id) }
    Pane(if (c.status == CycleStatus.GRACE) CardTone.Accent else CardTone.Raised, open) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StreakIcon()
            Column(Modifier.weight(1f)) {
                Text(c.title, style = Lunar.type.heading, literal = true)
                Quiet(c.repeat)
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                LunarIconButton({ menu = true }, enabled = !busy) { Icon(NovaIcons.More, "خيارات ${c.title}") }
                LunarMenu(menu, { menu = false }) {
                    LunarMenuItem({ Text("تعديل") }, onClick = { menu = false; actions.edit(c.id) })
                    LunarMenuItem({ Text("التفاصيل والسجل") }, onClick = { menu = false; open() })
                    if (c.status != CycleStatus.PAUSED) LunarMenuItem({ Text("وقّفها مؤقتًا") }, onClick = { menu = false; actions.pause(c.id) })
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Status(c)
            if (c.status != CycleStatus.PAUSED) Row(
                Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NovaIcons.Bell, null, Modifier.size(16.dp), tint = Lunar.colors.textMuted)
                Text(c.remindAt ?: "من غير تذكير", style = Lunar.type.label, color = Lunar.colors.textMuted)
            }
        }
        LunarDivider()
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Sequence(c)
            when {
                busy -> Quiet("بحفظ…", Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite })
                c.status == CycleStatus.PAUSED -> LunarButton({ actions.askResume(c.id) }) { Text("كمّل") }
                c.undoId != null -> LunarButton({ actions.undo(c.id) }, kind = ButtonKind.Quiet) { Text("تراجع") }
                c.canDo && !c.early -> LunarButton({ actions.done(c.id) }) {
                    Icon(NovaIcons.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (c.restart) "ابدأ من جديد" else "عملتها")
                }
                else -> LunarButton(open, kind = ButtonKind.Quiet) { Text("التفاصيل") }
            }
        }
    }
}

/** Each link represents a scheduled occurrence, never an intervening day. */
@Composable
private fun Sequence(c: CycleItem) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (c.marks.isNotEmpty()) {
            val spoken = c.marks.joinToString("، ") {
                when (it.result) {
                    MarkResult.DONE -> "تمّت"
                    MarkResult.SKIPPED -> "اتعدّت"
                    MarkResult.MISSED -> "فاتت"
                }
            }
            Row(Modifier.semantics { contentDescription = "آخر المواعيد، $spoken" }, verticalAlignment = Alignment.CenterVertically) {
                c.marks.forEachIndexed { index, mark ->
                    if (index != 0) Link()
                    val (color, symbol) = when (mark.result) {
                        MarkResult.DONE -> Lunar.colors.success to NovaIcons.Check
                        MarkResult.MISSED -> Lunar.colors.danger to NovaIcons.Close
                        MarkResult.SKIPPED -> Lunar.colors.textMuted to NovaIcons.Minus
                    }
                    Box(Modifier.size(21.dp).background(color.copy(alpha = .14f), CircleShape)
                        .border(1.dp, color.copy(alpha = .38f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(symbol, null, Modifier.size(15.dp), tint = color)
                    }
                }
                if (c.status != CycleStatus.PAUSED) {
                    Link()
                    Box(Modifier.size(21.dp).border(1.dp, Lunar.colors.nova, CircleShape), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(6.dp).background(Lunar.colors.nova, CircleShape))
                    }
                }
            }
        }
        Text(c.countText, style = Lunar.type.label, color = Lunar.colors.textMuted)
    }
}

@Composable
private fun Link() = Box(Modifier.size(8.dp, 1.dp).background(Lunar.colors.textMuted.copy(alpha = .5f)))

// ---------- details and history ----------

private fun LazyListScope.details(c: CycleItem, busy: Boolean, actions: CyclesActions) {
    item {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StreakIcon()
            Text(c.title, Modifier.semantics { heading() }, style = Lunar.type.title, literal = true, textAlign = TextAlign.Center)
            Quiet("${c.repeat} · " + if (c.fixed) "مواعيد ثابتة" else "بيتحسب من آخر مرة")
            if (c.notes.isNotBlank()) Text(c.notes, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted, literal = true)
        }
    }
    item {
        Pane(CardTone.Raised) {
            Status(c)
            Sequence(c)
            LunarDivider()
            val total = if (c.target == null) "${c.total}" else "${c.total} من ${c.target}"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("السلسلة الحالية" to "${c.count}", "أحسن رقم" to "${c.best}", "الإجمالي" to total).forEach { (label, value) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        Quiet(label)
                        Text(value, style = Lunar.type.heading)
                    }
                }
            }
            c.lastDoneText?.let { Quiet("آخر مرة $it") }
            Quiet(when {
                c.remindAt == null -> "من غير تذكير"
                c.nextReminder == null -> "التذكير ${c.remindAt}"
                else -> "التذكير الجاي ${c.nextReminder}"
            })
            if (c.canDo) LunarButton({ actions.done(c.id) }, Modifier.fillMaxWidth(), enabled = !busy) {
                Text(if (c.early) "عملتها بدري" else if (c.restart) "ابدأ من جديد" else "عملتها")
            }
            if (c.status == CycleStatus.PAUSED) LunarButton({ actions.askResume(c.id) }, Modifier.fillMaxWidth(), enabled = !busy) { Text("كمّل") }
            if (c.undoId != null) LunarButton({ actions.undo(c.id) }, Modifier.fillMaxWidth(), enabled = !busy, kind = ButtonKind.Quiet) { Text("تراجع") }
        }
    }
    if (c.status != CycleStatus.PAUSED) item {
        LunarButton({ actions.pause(c.id) }, enabled = !busy, kind = ButtonKind.Quiet) { Text("وقّفها مؤقتًا") }
    }
    item {
        val ctx = LocalContext.current
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("سجل التنفيذ", Modifier.padding(vertical = 10.dp).semantics { heading() }, style = Lunar.type.heading)
            LunarButton({ pickDay(ctx, c.today, max = c.today) { actions.askAdd(c.id, it) } }, enabled = !busy,
                kind = ButtonKind.Ghost, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(NovaIcons.Add, null, Modifier.size(18.dp))
                Text(" تسجيل قديم")
            }
        }
    }
    if (c.history.isEmpty()) item { Quiet("لسه مفيش حاجة متسجلة.") }
    items(c.history, key = { "r${it.id}" }) { r -> Record(c, r, busy, actions) }
    item {
        LunarButton({ actions.askDelete(c.id) }, Modifier.fillMaxWidth(), enabled = !busy, kind = ButtonKind.Ghost) {
            Icon(NovaIcons.Delete, null, Modifier.size(18.dp), tint = Lunar.colors.danger)
            Text(" حذف الستريك", color = Lunar.colors.danger)
        }
    }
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
                if (r.kind == CycleRecordKind.DONE) LunarMenuItem({ Text("انقله ليوم تاني") }, onClick = { menu = false; pickDay(ctx, r.day, max = c.today) { actions.askMove(c.id, r.id, it) } })
                LunarMenuItem({ Text("شيله") }, onClick = { menu = false; actions.askRemove(c.id, r.id) })
            }
        }
    }
}

// ---------- the editor ----------


@Composable
private fun Editor(d: CycleDraft, busy: Boolean, blocked: Boolean, actions: CyclesActions, modifier: Modifier) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    var more by remember { mutableStateOf(false) }
    val expanded = more || d.targetError != null
    LaunchedEffect(d.titleError, d.everyError, d.targetError) {
        when {
            d.titleError != null || d.everyError != null -> scroll.scrollTo(0)
            d.targetError != null -> { more = true; scroll.scrollTo(scroll.maxValue) }
        }
    }
    Column(modifier.padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DraftField("اسم الستريك", d.title, d.titleError, icon = NovaIcons.Streaks) {
                actions.draft(d.copy(title = it, titleError = null))
            }
            RepeatPanel(d, actions)
            Column {
                LunarButton({
                    pickDay(ctx, d.start, min = CycleMath.today()) { actions.draft(d.copy(start = it)) }
                }, Modifier.fillMaxWidth(), kind = ButtonKind.Ghost, contentPadding = PaddingValues(vertical = 6.dp)) {
                    Icon(NovaIcons.Calendar, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (d.id == null) "أول ميعاد" else "الميعاد الجاي", Modifier.weight(1f), style = Lunar.type.bodyMid)
                    Text(d.startText, Modifier.weight(1.5f), color = Lunar.colors.nova, textAlign = TextAlign.End)
                    Spacer(Modifier.width(6.dp))
                    Icon(NovaIcons.OpenOut, null, Modifier.size(16.dp))
                }
                LunarDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(d.remindOn, role = Role.Switch, onValueChange = { actions.draft(d.copy(remindOn = it)) }),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(NovaIcons.Bell, null, Modifier.size(20.dp), tint = Lunar.colors.textMuted)
                    Text(if (d.remindOn) "فكّرني · ${CycleMath.clock(d.remindAt)}" else "فكّرني",
                        Modifier.weight(1f), style = Lunar.type.bodyMid)
                    LunarSwitch(d.remindOn, null)
                }
                if (d.remindOn) {
                    ReminderTimes(d.remindAt, listOf(18 * 60, 20 * 60, 21 * 60)) { actions.draft(d.copy(remindAt = it)) }
                    if (d.canMust && d.must.isNotEmpty()) {
                        Text("تذكير ${CycleMath.daysText(d.must)}", Modifier.padding(top = 10.dp, bottom = 6.dp), style = Lunar.type.bodyMid)
                        ReminderTimes(d.mustAt, listOf(9 * 60, 11 * 60), same = { actions.draft(d.copy(mustAt = null)) }) { actions.draft(d.copy(mustAt = it)) }
                    }
                    if (blocked) Blocked(actions)
                }
            }
            d.moved?.let {
                Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(NovaIcons.Warning, null, Modifier.size(18.dp), tint = Lunar.colors.danger)
                    Text(it, style = Lunar.type.bodySmall, color = Lunar.colors.danger)
                }
            }
            if (d.preview.isNotEmpty()) PreviewDates(d)
            LunarButton({ more = !expanded }, Modifier.fillMaxWidth().semantics {
                stateDescription = if (expanded) "مفتوحة" else "مقفولة"
            }, kind = ButtonKind.Ghost, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(NovaIcons.Settings, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("تفاصيل أكتر", Modifier.weight(1f))
                Icon(if (expanded) NovaIcons.ChevronUp else NovaIcons.ChevronDown, null)
            }
            if (expanded) {
                if (d.maxGrace > 0) {
                    Text("السماح لو اتأخرت", style = Lunar.type.headingSmall)
                    Choices {
                        (0..d.maxGrace).forEach { n ->
                            Choice(when (n) { 0 -> "من غير"; 1 -> "يوم"; 2 -> "يومين"; else -> "$n أيام" },
                                d.shownGrace == n) { actions.draft(d.copy(grace = n)) }
                        }
                    }
                }
                DraftField("هدف لعدد المرات (اختياري)", d.target, d.targetError, number = true) {
                    actions.draft(d.copy(target = it, targetError = null))
                }
                DraftField("ملاحظات (اختياري)", d.notes, null, lines = 4) { actions.draft(d.copy(notes = it)) }
            }
            LunarButton({ actions.back() }, Modifier.fillMaxWidth(), kind = ButtonKind.Ghost) { Text("إلغاء") }
        }
        LunarButton({ focus.clearFocus(); actions.save() }, Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = !busy) {
            Icon(NovaIcons.Check, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(when { busy -> "بحفظ…"; d.id == null -> "إضافة الستريك"; else -> "حفظ التعديلات" })
        }
    }
}

@Composable
private fun Choices(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

@Composable
private fun Choice(label: String, chosen: Boolean, modifier: Modifier = Modifier, choose: () -> Unit) =
    LunarButton(choose, modifier.semantics { selected = chosen }, kind = if (chosen) ButtonKind.Primary else ButtonKind.Quiet,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp)) {
        if (chosen) {
            Icon(NovaIcons.Check, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = Lunar.type.bodySmall, textAlign = TextAlign.Center)
    }

@Composable
private fun RepeatPanel(d: CycleDraft, actions: CyclesActions) {
    var unitMenu by remember { mutableStateOf(false) }
    Pane(CardTone.Raised) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (d.unit == CycleUnit.WEEKDAYS) "التكرار" else "يتكرّر كل", Modifier.weight(1f),
                style = Lunar.type.headingSmall, color = Lunar.colors.nova)
            Box {
                LunarButton({ unitMenu = true }, kind = ButtonKind.Ghost, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(d.unit.ar)
                    Icon(NovaIcons.ChevronDown, null, Modifier.size(18.dp))
                }
                LunarMenu(unitMenu, { unitMenu = false }) {
                    CycleUnit.entries.forEach { unit ->
                        LunarMenuItem({ Text(unit.ar) }, onClick = {
                            unitMenu = false
                            actions.draft(d.copy(unit = unit, everyError = null))
                        }, modifier = Modifier.semantics { selected = d.unit == unit },
                            trailingIcon = { if (d.unit == unit) Icon(NovaIcons.Check, null) })
                    }
                }
            }
        }
        if (d.unit == CycleUnit.WEEKDAYS) {
            Choices {
                CycleMath.week.forEach { w ->
                    Choice(CycleMath.dayName(w), w in d.weekdays) {
                        actions.draft(d.copy(weekdays = if (w in d.weekdays) d.weekdays - w else d.weekdays + w, everyError = null))
                    }
                }
            }
        } else {
            Interval(d, actions)
            if (LocalDensity.current.fontScale > 1.15f) {
                Choices {
                    Choice("من آخر مرة", !d.fixed) { actions.draft(d.copy(fixed = false)) }
                    Choice("مواعيد ثابتة", d.fixed) { actions.draft(d.copy(fixed = true)) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choice("من آخر مرة", !d.fixed, Modifier.weight(1f)) { actions.draft(d.copy(fixed = false)) }
                    Choice("مواعيد ثابتة", d.fixed, Modifier.weight(1f)) { actions.draft(d.copy(fixed = true)) }
                }
            }
        }
        if (d.canMust) MustDays(d, actions)
        d.everyError?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Lunar.colors.danger, style = Lunar.type.bodySmall) }
        Quiet(if (d.fixed || d.unit == CycleUnit.WEEKDAYS) "المواعيد ثابتة حتى لو اتأخرت" else "الميعاد الجاي بيتحسب من آخر مرة عملتها")
    }
}

/** "And always on Friday": closed until it's wanted, so the usual form stays short. */
@Composable
private fun MustDays(d: CycleDraft, actions: CyclesActions) {
    var asked by remember { mutableStateOf(false) }
    val open = asked || d.must.isNotEmpty()
    if (!open) {
        LunarButton({ asked = true }, Modifier.fillMaxWidth(), kind = ButtonKind.Ghost, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(NovaIcons.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("ولازم كمان يوم معيّن", Modifier.weight(1f), style = Lunar.type.bodyMid)
        }
        return
    }
    Text("ولازم كمان يوم", style = Lunar.type.headingSmall)
    Choices {
        CycleMath.week.forEach { w ->
            Choice(CycleMath.dayName(w), w in d.must) { actions.draft(d.copy(must = if (w in d.must) d.must - w else d.must + w)) }
        }
    }
    if (d.must.isNotEmpty()) Quiet("من غير سماح: لو ${if (d.must.size == 1) "اليوم ده" else "يوم منهم"} عدّى من غير ما تعملها السلسلة تقف، حتى لو عملتها قبله بيوم")
}

@Composable
private fun Interval(d: CycleDraft, actions: CyclesActions) {
    val n = d.every.toIntOrNull() ?: 0
    val max = if (d.unit == CycleUnit.WEEK) CycleMath.MAX_EVERY / 7 else CycleMath.MAX_EVERY
    fun set(value: String) = actions.draft(d.copy(every = value, everyError = null))
    val plural = when (d.unit) {
        CycleUnit.DAY -> "أيام"
        CycleUnit.WEEK -> "أسابيع"
        CycleUnit.MONTH -> "شهور"
        CycleUnit.WEEKDAYS -> return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        LunarIconButton({ set((n.coerceAtLeast(0) + 1).toString()) }, enabled = n < max, filled = true) {
            Icon(NovaIcons.Add, "زوّد الفاصل")
        }
        LunarField(d.every, ::set, Modifier.weight(1f).semantics { contentDescription = "عدد الفترات، ${d.unit.ar}" },
            singleLine = true, isError = d.everyError != null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = Lunar.type.title.copy(textAlign = TextAlign.Center),
            trailingIcon = { Text(if (n in 3..10) plural else d.unit.ar, style = Lunar.type.headingSmall) })
        LunarIconButton({ set((n - 1).toString()) }, enabled = n > 1, filled = true) {
            Icon(NovaIcons.Minus, "قلّل الفاصل")
        }
    }
}

@Composable
private fun ReminderTimes(chosen: Int?, times: List<Int>, same: (() -> Unit)? = null, pick: (Int) -> Unit) {
    val ctx = LocalContext.current
    Choices {
        if (same != null) Choice("نفس الميعاد", chosen == null, choose = same)
        // The usual times, and the user's own when it isn't one of them.
        (if (same == null || chosen == null || chosen in times) times else times + chosen).forEach { time ->
            Choice(CycleMath.clock(time), chosen == time) { pick(time) }
        }
        LunarIconButton({
            val from = chosen ?: times.first()
            TimePickerDialog(ctx, { _, h, m -> pick(h * 60 + m) }, from / 60, from % 60, false).show()
        }, filled = true) { Icon(NovaIcons.Edit, "اختار وقت تاني") }
    }
}

@Composable
private fun PreviewDates(d: CycleDraft) {
    LunarCard(color = Lunar.colors.panelHigh) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("المواعيد الجاية", Modifier.weight(1f).semantics { heading() }, style = Lunar.type.headingSmall)
                Icon(NovaIcons.Calendar, null, Modifier.size(18.dp), tint = Lunar.colors.silver)
            }
            if (LocalDensity.current.fontScale > 1.15f) {
                d.preview.forEach { Quiet(it) }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.preview.forEachIndexed { i, day ->
                        Text(day, Modifier.weight(1f)
                            .then(if (i == 0) Modifier.background(Lunar.colors.dusk.copy(alpha = .55f), Lunar.shapes.chip) else Modifier)
                            .padding(horizontal = 3.dp, vertical = 7.dp), textAlign = TextAlign.Center, style = Lunar.type.bodyMid)
                    }
                }
            }
            d.firstReminder?.let {
                LunarDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(NovaIcons.Bell, null, Modifier.size(16.dp), tint = Lunar.colors.textMuted)
                    Quiet("أول تذكير $it")
                }
            }
        }
    }
}

/** Keep Arabic IME composition local while the model refreshes the preview. Not saveable: the draft lives in the model, and
 * saved text would come back alone, into another form, after Android closes the app. */
@Composable
private fun DraftField(label: String, value: String, error: String?, number: Boolean = false, lines: Int = 1,
    icon: ImageVector? = null, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    LunarField(
        text, { text = it; onChange(it) }, Modifier.fillMaxWidth().semantics { contentDescription = label },
        label = { Text(label) }, isError = error != null,
        leadingIcon = icon?.let { { Icon(it, null, Modifier.size(21.dp)) } },
        supportingText = error?.let { { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
        singleLine = lines == 1, maxLines = lines,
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
