package com.myassistant.app.ui.cycles

import com.myassistant.app.cycles.Cycle
import com.myassistant.app.cycles.CycleEdit
import com.myassistant.app.cycles.CycleEvent
import com.myassistant.app.cycles.CycleEventKind
import com.myassistant.app.cycles.CycleEventKind.DONE
import com.myassistant.app.cycles.CycleEventKind.PAUSE
import com.myassistant.app.cycles.CycleInfo
import com.myassistant.app.cycles.CycleKind
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleRule
import java.time.DayOfWeek
import java.time.ZoneId

/** Made-up data for every state of "Streaks", for designing it. Debug builds only. Every number comes from the real rules. */
object CyclesSamples {
    /** Wednesday 6 January 2027. */
    const val TODAY = 20_824L
    private val zone = ZoneId.of("Africa/Cairo")
    val now = CycleMath.time(TODAY, 12 * 60, zone)

    private fun info(id: Long, title: String, rule: CycleRule, vararg events: Pair<Int, CycleEventKind>, notes: String = "", target: Int? = null, remindAt: Int? = 20 * 60): CycleInfo {
        val e = events.mapIndexed { i, (ago, kind) -> CycleEvent(id * 1000 + i, TODAY - ago, kind, null, i + 1L) }
        val dues = CycleMath.run(listOf(rule), e, TODAY).dues
        val linked = e.map { if (it.kind == PAUSE) it else it.copy(due = dues[it.id]) }
        return CycleInfo(Cycle(id, title, notes, remindAt, target), listOf(rule), linked, CycleMath.state(listOf(rule), linked, TODAY))
    }
    private fun days(n: Int, startedAgo: Int, grace: Int = 1) = CycleRule(CycleKind.DAYS, n, start = TODAY - startedAgo, grace = grace)

    val infos = listOf(
        info(1, "أسقي الزرع", days(3, 10), 10 to DONE, 7 to DONE, 4 to DONE, notes = "البلكونة والصالة"),
        info(2, "أكلم جدتي", days(7, 14), 14 to DONE, 7 to DONE),
        info(3, "أنضف فلتر الـ AC وأغير الفلتر الداخلي لو شكله قديم قبل الصيف", days(3, 12), 12 to DONE, 9 to DONE, 2 to DONE, 5 to CycleEventKind.SKIP),
        info(4, "Backup للصور", CycleRule(CycleKind.MONTHS, 1, fixed = true, start = TODAY - 40, grace = 3), 40 to DONE, 9 to DONE, target = 12),
        info(5, "جيم", CycleRule(CycleKind.WEEKDAYS, weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY), start = TODAY - 10, grace = 1), 10 to DONE, 7 to DONE, 3 to DONE, 0 to DONE, target = 100),
        info(6, "أغير الملايات", days(14, 30), 30 to DONE, 16 to DONE, 10 to PAUSE, remindAt = null),
        info(7, "أفحص كاوتش العربية", days(5, 12), 12 to DONE, 7 to DONE),
        info(8, "الاستحمام", days(3, 8).copy(must = setOf(DayOfWeek.FRIDAY)), 8 to DONE, 5 to DONE, 2 to DONE, 0 to DONE),
    )
    val items = CyclesRules.order(infos.map { CyclesRules.item(it, now, zone) })
    private val full = CyclesUiState(loading = false, items = items)
    private fun filled(d: CycleDraft, info: CycleInfo? = null) = CyclesRules.fill(d, info, now, zone)
    private val new = CycleDraft(start = TODAY)

    /** What the page is told once: a save that failed keeps the editor open as it was. */
    val events: List<CyclesEvent> = listOf(
        CyclesEvent.Done(1, "اتسجّلت · الجاية السبت 9/1", reachedTarget = false),
        CyclesEvent.Done(5, "اتسجّلت · الجاية الأحد 10/1", reachedTarget = true),
        CyclesEvent.Saved(1, "التعديل اتحفظ"),
        CyclesEvent.Failed(1, "متحفظش. جرّب تاني"),
    )

    val states: Map<String, CyclesUiState> = linkedMapOf(
        "loading" to CyclesUiState(),
        "empty" to CyclesUiState(loading = false),
        "empty, with old habits" to CyclesUiState(loading = false, oldHabits = true),
        "full" to full,
        "read error" to CyclesUiState(loading = false, loadError = "مقدرتش أقرا الستريكات من الموبايل"),
        "notifications blocked" to full.copy(blocked = true),
        "saving" to full.copy(pending = setOf(1)),
        "details" to full.copy(openId = 1),
        "details with a target" to full.copy(openId = 5),
        "details paused" to full.copy(openId = 6),
        "new" to full.copy(editor = filled(new)),
        "new, weekdays" to full.copy(editor = filled(new.copy(title = "جيم", unit = CycleUnit.WEEKDAYS, weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY)))),
        "new, a day it must be done on" to full.copy(editor = filled(new.copy(title = "الاستحمام", must = setOf(DayOfWeek.FRIDAY), mustAt = 9 * 60))),
        "details, a day it must be done on" to full.copy(openId = 8),
        "new, errors" to full.copy(editor = CyclesRules.check(filled(new.copy(every = "0", target = "x")), TODAY).second),
        "edit" to full.copy(openId = 1, editor = filled(CyclesRules.draft(infos[0]), infos[0])),
        "edit that moves the date" to full.copy(openId = 1, unsaved = true, editor = filled(CyclesRules.draft(infos[0]).copy(start = TODAY + 2), infos[0])),
        "edit that ends the run" to full.copy(openId = 1, unsaved = true, editor = filled(CyclesRules.draft(infos[0]).copy(grace = 0), infos[0])),
        "saving an edit" to full.copy(openId = 1, unsaved = true, pending = setOf(1), editor = filled(CyclesRules.draft(infos[0]).copy(title = "أروي الزرع"), infos[0])),
        "details, target reached" to full.copy(items = items.map { if (it.id == 5L) it.copy(target = it.total) else it }, openId = 5),
        "discard" to full.copy(unsaved = true, editor = filled(new.copy(title = "أس")), dialog = CycleDialog.Discard),
        "delete" to full.copy(openId = 1, dialog = CycleDialog.Delete(1, "أسقي الزرع", 3)),
        "early" to full.copy(openId = 4, dialog = CycleDialog.Early(infos[3].token, "Backup للصور", CyclesRules.earlyEffect(infos[3]))),
        "resume" to full.copy(openId = 6, dialog = CycleDialog.Resume(6, "أغير الملايات", TODAY, "النهارده")),
        "correct" to full.copy(openId = 1, dialog = CycleDialog.Correct(1, CycleEdit.Add(TODAY - 2), "تسجّل إنك عملتها؟", CyclesRules.effect(infos[0], CycleEdit.Add(TODAY - 2)).orEmpty())),
    )
}
