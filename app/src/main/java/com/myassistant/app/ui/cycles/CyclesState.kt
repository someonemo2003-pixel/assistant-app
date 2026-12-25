package com.myassistant.app.ui.cycles

import androidx.compose.runtime.Immutable
import com.myassistant.app.cycles.Cycle
import com.myassistant.app.cycles.CycleEdit
import com.myassistant.app.cycles.CycleEdits
import com.myassistant.app.cycles.CycleEventKind
import com.myassistant.app.cycles.CycleInfo
import com.myassistant.app.cycles.CycleKind
import com.myassistant.app.cycles.CycleMark
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleReminders
import com.myassistant.app.cycles.CycleRule
import com.myassistant.app.cycles.CycleState
import com.myassistant.app.cycles.CycleStatus
import com.myassistant.app.cycles.CycleToken
import com.myassistant.app.cycles.MarkResult
import com.myassistant.app.ui.daily.DailyRules
import java.time.DayOfWeek
import java.time.ZoneId

// Everything "Streaks" shows and can do. The page itself (CyclesContent) only draws this state and calls the actions, so
// its look can change without touching the behaviour.

@Immutable
data class CyclesUiState(
    /** True only until the first load; later refreshes keep what's on screen. */
    val loading: Boolean = true,
    /** The phone's own data couldn't be read; [CyclesActions.refresh] tries again. */
    val loadError: String? = null,
    /** In the order to show them: see [CyclesRules.order]. */
    val items: List<CycleItem> = emptyList(),
    /** There are daily habits in "العادات والمهام" from before this page: for a pointer to them while it is empty. */
    val oldHabits: Boolean = false,
    /** Android doesn't let Nova show these notifications, so no reminder can appear. */
    val blocked: Boolean = false,
    /** Ids with a change still being saved ([CyclesModel.NEW] for one being added). */
    val pending: Set<Long> = emptySet(),
    /** The streak whose details are open, if any. The editor opens over it, or over the list. */
    val openId: Long? = null,
    val editor: CycleDraft? = null,
    /** Leaving the editor now would lose something. */
    val unsaved: Boolean = false,
    val dialog: CycleDialog? = null,
) {
    val open: CycleItem? get() = items.firstOrNull { it.id == openId }
}

@Immutable
data class CycleItem(
    val id: Long,
    val title: String,
    val notes: String,
    val status: CycleStatus,
    /** "كل 3 أيام". */
    val repeat: String,
    /** The dates stand still when the user is late; otherwise the next one counts from the last time. */
    val fixed: Boolean,
    val today: Long,
    /** The open date, and the last day it can still be done without breaking the run (epoch days), with their words. */
    val due: Long,
    val dueText: String,
    val graceEnd: Long,
    val graceEndText: String,
    val lastChance: Boolean,
    /** Today is a day it must be done on: there is no grace after it. */
    val mustToday: Boolean,
    /** The run is broken: doing it now starts a new one. */
    val restart: Boolean,
    /** "8:00 م"; null when it's off. */
    val remindAt: String?,
    /** The next notification, as a real calendar moment; null when there is none. */
    val nextReminder: String?,
    val count: Int,
    val countText: String,
    val best: Int,
    val total: Int,
    /** Times in all the user wants to reach; null for none. */
    val target: Int?,
    val lastDoneText: String?,
    /** The last 5 dates settled, oldest first. */
    val marks: List<CycleMark>,
    /** Newest first. */
    val history: List<CycleRecord>,
    val canDo: Boolean,
    /** Doing it now is ahead of its date, so [CyclesActions.done] shows what that changes first. */
    val early: Boolean,
    /** What was recorded today and can be taken back. */
    val undoId: Long?,
    val token: CycleToken,
)

enum class CycleRecordKind { DONE, SKIP, PAUSE, RESUME, /** A date that passed: nothing was recorded, so it can't be edited. */ MISSED }

/** One line of the record. [id] is negative for a missed date. */
@Immutable
data class CycleRecord(val id: Long, val kind: CycleRecordKind, val day: Long, val dayText: String, /** Only when it differs from the day. */ val dueText: String?, val editable: Boolean)

enum class CycleUnit(val ar: String) { DAY("يوم"), WEEK("أسبوع"), MONTH("شهر"), WEEKDAYS("أيام محددة") }

/** What is being typed in the editor. It lives in the state, so it survives rotation. */
@Immutable
data class CycleDraft(
    /** Null = a new streak. */
    val id: Long? = null,
    val title: String = "",
    val notes: String = "",
    val unit: CycleUnit = CycleUnit.DAY,
    val every: String = "3",
    val weekdays: Set<DayOfWeek> = emptySet(),
    val fixed: Boolean = false,
    /** Days it must also be done on. Kept while [canMust] is false, but not used. */
    val must: Set<DayOfWeek> = emptySet(),
    /** The reminder's own time on those days; null = the same as [remindAt]. */
    val mustAt: Int? = null,
    /** The first date for a new streak, the next one for an old one. */
    val start: Long = 0,
    val remindOn: Boolean = true,
    val remindAt: Int = 20 * 60,
    /** Null = the usual: one day, or none where there is no room for it. */
    val grace: Int? = null,
    val target: String = "",
    val titleError: String? = null,
    val everyError: String? = null,
    val targetError: String? = null,
    // ---- worked out from the above; what the page writes here is ignored ----
    val startText: String = "",
    val maxGrace: Int = 0,
    val shownGrace: Int = 0,
    /** The next three dates if each is done on its day. */
    val preview: List<String> = emptyList(),
    val firstReminder: String? = null,
    /** "الميعاد كان … هيبقى …", when an edit moves it. */
    val moved: String? = null,
) {
    /** Only dates counted from the last time can have [must] days. */
    val canMust: Boolean get() = !fixed && unit != CycleUnit.WEEKDAYS
}

/** A question over the page. */
sealed interface CycleDialog {
    /** Leaving the editor would lose what was typed. */
    data object Discard : CycleDialog
    data class Delete(val id: Long, val title: String, val total: Int) : CycleDialog
    /** [effect]: what doing it ahead of its date changes. */
    data class Early(val token: CycleToken, val title: String, val effect: String) : CycleDialog
    data class Resume(val id: Long, val title: String, val due: Long, val dueText: String) : CycleDialog
    /** A change to the record, with what it does to the count and the next date. */
    data class Correct(val id: Long, val edit: CycleEdit, val question: String, val effect: String) : CycleDialog
}

/** Happens once, after the change is really saved. For the message, motion and haptics. */
sealed interface CyclesEvent {
    data class Done(val id: Long, val text: String, val reachedTarget: Boolean) : CyclesEvent
    data class Saved(val id: Long, val text: String) : CyclesEvent
    /** [reason] is ready to show. */
    data class Failed(val id: Long, val reason: String) : CyclesEvent
}

interface CyclesActions {
    fun refresh()
    fun openDetails(id: Long)
    fun add()
    fun edit(id: Long)
    /** From the editor to the details to the list. False when there is nowhere left to go back to on this page. */
    fun back(): Boolean

    fun done(id: Long)
    /** Takes back what was recorded today. */
    fun undo(id: Long)
    fun pause(id: Long)
    fun askResume(id: Long)
    fun askDelete(id: Long)

    /** A forgotten day, a wrong one, or one that never happened. Each asks first. */
    fun askAdd(id: Long, day: Long)
    fun askMove(id: Long, record: Long, day: Long)
    fun askRemove(id: Long, record: Long)

    /** Typing in the editor: the whole draft, changed. */
    fun draft(d: CycleDraft)
    fun save()

    /** In [CycleDialog.Resume]. */
    fun resumeFrom(day: Long)
    fun confirm()
    fun dismiss()
    fun openPermissions()
    /** "العادات والمهام", for [CyclesUiState.oldHabits]. */
    fun openHabits()
}

/** Pure rules of the page, unit-tested. */
object CyclesRules {
    const val TITLE_MAX = 120
    const val MARKS = 5
    private const val TARGET_MAX = 100_000
    private val group = listOf(CycleStatus.GRACE, CycleStatus.DUE, CycleStatus.BROKEN, CycleStatus.UPCOMING, CycleStatus.DONE_TODAY, CycleStatus.PAUSED)

    /** What needs the user first: nearest end of grace, then what's due, broken, coming, done today, and paused last. */
    fun order(items: List<CycleItem>): List<CycleItem> =
        items.sortedWith(compareBy({ group.indexOf(it.status) }, { if (it.status == CycleStatus.GRACE) it.graceEnd else it.due }, { it.id }))

    fun item(info: CycleInfo, now: Long, zone: ZoneId = ZoneId.systemDefault()): CycleItem {
        val s = info.state
        val c = info.cycle
        return CycleItem(
            id = c.id, title = c.title, notes = c.notes, status = s.status, repeat = CycleMath.repeatText(s.rule), fixed = s.rule.stands,
            today = s.today, due = s.due, dueText = CycleMath.dayText(s.due, s.today), graceEnd = s.graceEnd, graceEndText = CycleMath.dayText(s.graceEnd, s.today),
            lastChance = s.lastChance, mustToday = s.mustToday, restart = s.restart,
            remindAt = c.remindAt?.let { CycleMath.clock(CycleMath.minutesOn(s.rule, maxOf(s.due, s.today), it, c.mustAt)) },
            nextReminder = CycleReminders.next(info, now)?.let { CycleMath.momentText(it, now, zone) },
            count = s.count, countText = CycleMath.countText(s.count), best = s.best, total = s.total, target = c.target,
            lastDoneText = s.lastDone?.let { CycleMath.dayText(it, s.today) }, marks = s.marks.takeLast(MARKS),
            history = (info.events.asReversed().map { e ->
                CycleRecord(e.id, CycleRecordKind.valueOf(e.kind.name), e.day, CycleMath.dayText(e.day, s.today), e.due?.takeIf { it != e.day }?.let { CycleMath.dayText(it, s.today) },
                    e.kind == CycleEventKind.DONE || e.kind == CycleEventKind.SKIP)
            } + s.marks.filter { it.result == MarkResult.MISSED }.map { CycleRecord(-it.due, CycleRecordKind.MISSED, it.due, CycleMath.dayText(it.due, s.today), null, false) })
                .sortedByDescending { it.day },
            canDo = s.canDo, early = s.due > s.today,
            undoId = info.events.lastOrNull { it.day == s.today && (it.kind == CycleEventKind.DONE || it.kind == CycleEventKind.SKIP) }?.id,
            token = info.token,
        )
    }

    /** "العدد 4 ← 5 · الميعاد الجاي الخميس 7/1". */
    fun effect(before: CycleState, after: CycleState): String {
        val count = if (before.count == after.count) "العدد يفضل ${after.count}" else "العدد كان ${before.count} وهيبقى ${after.count}"
        val due = CycleMath.dayText(after.due, after.today)
        return "$count. " + if (before.due == after.due) "الميعاد الجاي زي ما هو: $due." else "الميعاد الجاي هيبقى $due."
    }

    fun effect(info: CycleInfo, edit: CycleEdit): String? =
        CycleEdits.apply(info.events, edit, info.state.today)?.let { effect(info.state, CycleMath.state(info.rules, it, info.state.today)) }

    fun earlyEffect(info: CycleInfo): String = effect(info, CycleEdit.Add(info.state.today)).orEmpty()

    // ---------- the editor ----------

    fun draft(info: CycleInfo): CycleDraft {
        val r = info.state.rule
        val weeks = r.kind == CycleKind.DAYS && r.every % 7 == 0
        return CycleDraft(
            id = info.cycle.id, title = info.cycle.title, notes = info.cycle.notes,
            unit = when { r.kind == CycleKind.WEEKDAYS -> CycleUnit.WEEKDAYS; r.kind == CycleKind.MONTHS -> CycleUnit.MONTH; weeks -> CycleUnit.WEEK; else -> CycleUnit.DAY },
            every = (if (weeks) r.every / 7 else r.every).toString(), weekdays = r.weekdays, fixed = r.fixed, start = info.state.due,
            remindOn = info.cycle.remindAt != null, remindAt = info.cycle.remindAt ?: (20 * 60), grace = r.grace, target = info.cycle.target?.toString().orEmpty(),
            must = r.must, mustAt = info.cycle.mustAt,
        )
    }

    private fun number(text: String, max: Int): Int? = DailyRules.digits(text).trim().takeIf { it.length <= 6 }?.toIntOrNull()?.takeIf { it in 1..max }

    /** The schedule [d] describes, or null while the number in it can't be read. */
    fun rule(d: CycleDraft, today: Long): CycleRule? {
        val kind = when (d.unit) { CycleUnit.WEEKDAYS -> CycleKind.WEEKDAYS; CycleUnit.MONTH -> CycleKind.MONTHS; else -> CycleKind.DAYS }
        val step = if (d.unit == CycleUnit.WEEK) 7 else 1
        val every = if (kind == CycleKind.WEEKDAYS) 1 else (number(d.every, CycleMath.MAX_EVERY / step) ?: return null) * step
        val days = if (kind == CycleKind.WEEKDAYS) d.weekdays else emptySet()
        if (kind == CycleKind.WEEKDAYS && days.isEmpty()) return null
        val max = CycleMath.maxGrace(kind, every, days)
        return CycleRule(kind, every, days, d.fixed && kind != CycleKind.WEEKDAYS, d.start, (d.grace ?: 1).coerceIn(0, max), from = today, must = if (d.canMust) d.must else emptySet())
            .let { it.copy(start = CycleMath.first(it)) }
    }

    /** Whether the two ask for the same dates from here on. */
    private fun same(a: CycleRule, due: Long, b: CycleRule) =
        a.kind == b.kind && a.every == b.every && a.weekdays == b.weekdays && a.fixed == b.fixed && a.grace == b.grace && a.must == b.must && due == b.start

    /** Standing dates keep where they are counted from when they don't move, so the 31st stays the 31st. */
    private fun anchored(r: CycleRule, info: CycleInfo): CycleRule = info.state.rule.let { old ->
        if (r.stands && r.start == info.state.due && same(old.copy(grace = r.grace), info.state.due, r)) r.copy(start = old.start) else r
    }

    private fun schedule(d: CycleDraft) = listOf(d.unit, d.every, d.weekdays, d.fixed, d.start, d.grace, d.must)

    /**
     * The rule [d] asks for. [opened]: the draft as the editor opened. The streak may have been done from its
     * notification since, so a date nobody touched is the one open now: by the count, as must days are put in after it.
     */
    private fun proposed(d: CycleDraft, opened: CycleDraft, info: CycleInfo): CycleRule? =
        rule(if (d.start == opened.start) d.copy(start = info.state.plain) else d, info.state.today)

    /** The rule to write for an edited streak; null when its schedule wasn't touched. */
    fun changedRule(d: CycleDraft, opened: CycleDraft, info: CycleInfo): CycleRule? =
        if (schedule(d) == schedule(opened)) null
        else proposed(d, opened, info)?.takeUnless { same(info.state.rule, info.state.plain, it) }?.let { anchored(it, info) }

    /** [d] with its previews, as the page shows it. [info]: the streak being edited, [opened] as in [changedRule]. */
    fun fill(d: CycleDraft, info: CycleInfo?, now: Long, zone: ZoneId = ZoneId.systemDefault(), opened: CycleDraft? = null): CycleDraft {
        val today = CycleMath.today(now, zone)
        val r = (if (info == null) rule(d, today) else proposed(d, opened ?: draft(info), info))
            ?: return d.copy(startText = CycleMath.dayText(d.start, today), preview = emptyList(), firstReminder = null, moved = null)
        // Worked out exactly as it will be once saved: the whole record again, with the new rule after it.
        val s = if (info == null) CycleMath.state(listOf(r), emptyList(), minOf(today, r.start)) else changedRule(d, opened ?: draft(info), info).let { new ->
            CycleMath.state(if (new == null) info.rules else info.rules + new.copy(from = info.state.today, at = Long.MAX_VALUE), info.events, info.state.today)
        }
        val before = info?.state
        return d.copy(
            startText = CycleMath.dayText(s.due, today), maxGrace = CycleMath.maxGrace(r.kind, r.every, r.weekdays), shownGrace = r.grace,
            preview = CycleMath.preview(s.rule, day = s.due).map { CycleMath.dayText(it, today) },
            firstReminder = if (!d.remindOn) null else CycleMath.nextReminder(s, d.remindAt, now, zone, d.mustAt)?.let { CycleMath.momentText(it, now, zone) },
            moved = before?.takeIf { it.due != s.due }?.let {
                "الميعاد كان ${CycleMath.dayText(it.due, today)}، وهيبقى ${CycleMath.dayText(s.due, today)}" + if (s.count < it.count) ". السلسلة الحالية هتقف" else ""
            },
        )
    }

    /** What the user can change, to tell whether leaving would lose anything. */
    fun typed(d: CycleDraft) = d.copy(
        titleError = null, everyError = null, targetError = null, startText = "", maxGrace = 0, shownGrace = 0, preview = emptyList(), firstReminder = null, moved = null,
    )

    /** Checks the draft: the streak to save, or the draft with what's wrong in it. */
    fun check(d: CycleDraft, today: Long): Pair<Cycle?, CycleDraft> {
        val title = d.title.trim()
        val target = d.target.trim()
        val goal = number(target, TARGET_MAX)
        val checked = d.copy(
            titleError = when { title.isEmpty() -> "اكتب الاسم"; title.length > TITLE_MAX -> "الاسم طويل. حط التفاصيل في الملاحظات"; else -> null },
            everyError = when {
                rule(d, today) != null -> null
                d.unit == CycleUnit.WEEKDAYS -> "اختار يوم على الأقل"
                else -> "اكتب رقم من 1 لـ${CycleMath.MAX_EVERY / if (d.unit == CycleUnit.WEEK) 7 else 1}"
            },
            targetError = if (target.isNotEmpty() && goal == null) "اكتب رقم أكبر من صفر، أو سيبه فاضي" else null,
        )
        if (checked.titleError != null || checked.everyError != null || checked.targetError != null) return null to checked
        return Cycle(d.id ?: 0, title, d.notes.trim(), d.remindAt.takeIf { d.remindOn }, goal, mustAt = d.mustAt.takeIf { d.remindOn && d.canMust && d.must.isNotEmpty() }) to checked
    }
}
