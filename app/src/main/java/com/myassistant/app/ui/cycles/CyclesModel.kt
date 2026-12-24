package com.myassistant.app.ui.cycles

import android.app.Application
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myassistant.app.cycles.CycleEdit
import com.myassistant.app.cycles.CycleInfo
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleOutcome
import com.myassistant.app.cycles.CycleReminders
import com.myassistant.app.cycles.CycleStore
import com.myassistant.app.cycles.CycleToken
import com.myassistant.app.cycles.Cycles
import com.myassistant.app.prayer.HabitStore
import com.myassistant.app.ui.UiRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs "Streaks" over the same store the notifications (and later the chat) use, so neither side keeps a copy. */
@OptIn(FlowPreview::class)
class CyclesModel(app: Application) : AndroidViewModel(app), CyclesActions {
    private val ctx get() = getApplication<Application>()
    private val _state = MutableStateFlow(CyclesUiState())
    val state: StateFlow<CyclesUiState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<CyclesEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<CyclesEvent> = _events.asSharedFlow()

    private val loading = Mutex()
    /** What the items on screen were made from, for previews that must not wait. */
    @Volatile private var infos: Map<Long, CycleInfo> = emptyMap()
    /** The editor as it was opened. */
    private var untouched: CycleDraft? = null
    /** Asked for by a notification while the editor was open: shown once it closes. */
    private var openNext: Long? = null

    init {
        viewModelScope.launch { CycleStore.changes.debounce(80).collect { load() } }
    }

    // ---------- loading ----------

    override fun refresh() { viewModelScope.launch { load() } }

    private suspend fun load() = loading.withLock {
        try {
            val now = System.currentTimeMillis()
            val (all, blocked) = withContext(Dispatchers.IO) { Cycles.all(ctx) to (!NotificationManagerCompat.from(ctx).areNotificationsEnabled() || CycleReminders.channelOff(ctx)) }
            val oldHabits = all.isEmpty() && withContext(Dispatchers.IO) { runCatching { HabitStore.get(ctx).streaks().isNotEmpty() }.getOrDefault(false) }
            infos = all.associateBy { it.cycle.id }
            val items = CyclesRules.order(all.map { CyclesRules.item(it, now) })
            _state.update { s -> s.copy(loading = false, loadError = null, items = items, blocked = blocked, oldHabits = oldHabits, openId = s.openId?.takeIf { it in infos },
                // The streak may have changed under an open editor (done from its notification): what was typed stays, its preview follows.
                editor = s.editor?.let { d -> CyclesRules.fill(d, d.id?.let { infos[it] }, now, opened = untouched) }) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(loading = false, loadError = "مقدرتش أقرا الستريكات من الموبايل") }
        }
    }

    // ---------- moving around ----------

    /** Also from a notification, maybe before the first load. One that was deleted meanwhile just shows the list. */
    override fun openDetails(id: Long) {
        viewModelScope.launch {
            if (id !in infos) load()
            if (id !in infos) return@launch
            if (_state.value.editor != null) openNext = id else _state.update { it.copy(openId = id, dialog = null) }
        }
    }

    override fun back(): Boolean {
        val s = _state.value
        when {
            s.dialog != null -> dismiss()
            s.editor != null -> if (s.unsaved) ask(CycleDialog.Discard) else closeEditor()
            s.openId != null -> _state.update { it.copy(openId = null) }
            else -> return false
        }
        return true
    }

    private fun ask(d: CycleDialog) = _state.update { it.copy(dialog = d) }
    override fun dismiss() = _state.update { it.copy(dialog = null) }
    private fun closeEditor() {
        val next = openNext?.takeIf { it in infos }
        openNext = null
        _state.update { it.copy(editor = null, unsaved = false, dialog = null, openId = next ?: it.openId) }
    }

    // ---------- the editor ----------

    private fun edit(d: CycleDraft, info: CycleInfo?) {
        untouched = CyclesRules.typed(d)
        _state.update { it.copy(editor = CyclesRules.fill(d, info, System.currentTimeMillis()), unsaved = false, dialog = null) }
    }

    override fun add() = edit(CycleDraft(start = CycleMath.today()), null)
    override fun edit(id: Long) { infos[id]?.let { edit(CyclesRules.draft(it), it) } }

    override fun draft(d: CycleDraft) = _state.update { s ->
        // A late keystroke must not bring back an editor that was closed.
        if (s.editor == null || s.editor.id != d.id) s else s.copy(
            editor = CyclesRules.fill(d, d.id?.let { infos[it] }, System.currentTimeMillis(), opened = untouched), unsaved = CyclesRules.typed(d) != untouched,
        )
    }

    override fun save() {
        val d = _state.value.editor ?: return
        val opened = untouched ?: d
        val (cycle, checked) = CyclesRules.check(d, CycleMath.today())
        if (cycle == null) { _state.update { it.copy(editor = checked) }; return }
        change(d.id ?: NEW, then = ::closeEditor) {
            if (d.id == null) {
                val rule = checkNotNull(CyclesRules.rule(d, CycleMath.today()))
                CyclesEvent.Saved(Cycles.add(ctx, cycle, rule), "اتضافت")
            } else {
                val info = Cycles.get(ctx, d.id) ?: throw Gone()
                ok(Cycles.update(ctx, cycle, CyclesRules.changedRule(d, opened, info)))
                CyclesEvent.Saved(d.id, "التعديل اتحفظ")
            }
        }
    }

    // ---------- each time ----------

    override fun done(id: Long) {
        val item = _state.value.items.firstOrNull { it.id == id }?.takeIf { it.canDo } ?: return
        val info = infos[id] ?: return
        if (item.early) ask(CycleDialog.Early(item.token, item.title, CyclesRules.earlyEffect(info))) else record(item.token)
    }

    private fun record(t: CycleToken) = change(t.id, then = ::dismiss) {
        ok(Cycles.done(ctx, t))
        val info = Cycles.get(ctx, t.id) ?: throw Gone()
        CyclesEvent.Done(t.id, "اتسجّلت · الجاية ${CycleMath.dayText(info.state.due, info.state.today)}", info.state.total == info.cycle.target)
    }

    override fun undo(id: Long) {
        val record = _state.value.items.firstOrNull { it.id == id }?.undoId ?: return
        change(id) { ok(Cycles.correct(ctx, id, CycleEdit.Remove(record))); CyclesEvent.Saved(id, "اتراجعت عنها") }
    }

    override fun skip(id: Long) {
        val t = infos[id]?.token ?: return
        change(id) { ok(Cycles.skip(ctx, t)); CyclesEvent.Saved(id, "عدّينا المرة دي") }
    }

    override fun pause(id: Long) = change(id) { ok(Cycles.pause(ctx, id)); CyclesEvent.Saved(id, "وقفت مؤقتًا") }

    override fun askResume(id: Long) { infos[id]?.let { ask(resume(it, CycleMath.earliest(it.state))) } }
    override fun resumeFrom(day: Long) {
        val d = _state.value.dialog as? CycleDialog.Resume ?: return
        infos[d.id]?.let { ask(resume(it, maxOf(day, CycleMath.earliest(it.state)))) }
    }

    /** Standing dates only offer their own days. */
    private fun resume(info: CycleInfo, day: Long) = CycleMath.first(info.state.rule, day).let {
        CycleDialog.Resume(info.cycle.id, info.cycle.title, it, CycleMath.dayText(it, CycleMath.today()))
    }

    override fun askDelete(id: Long) { infos[id]?.let { ask(CycleDialog.Delete(id, it.cycle.title, it.state.total)) } }

    // ---------- the record ----------

    override fun askAdd(id: Long, day: Long) = correct(id, CycleEdit.Add(day), "تسجّل إنك عملتها ${CycleMath.dayText(day, CycleMath.today())}؟")
    override fun askMove(id: Long, record: Long, day: Long) = correct(id, CycleEdit.Move(record, day), "تنقل التسجيل لـ${CycleMath.dayText(day, CycleMath.today())}؟")
    override fun askRemove(id: Long, record: Long) = correct(id, CycleEdit.Remove(record), "تشيل التسجيل ده؟")

    private fun correct(id: Long, edit: CycleEdit, question: String) {
        val info = infos[id] ?: return
        val effect = CyclesRules.effect(info, edit)
        if (effect == null) _events.tryEmit(CyclesEvent.Failed(id, "اليوم ده متسجل قبل كده، أو لسه مجاش"))
        else ask(CycleDialog.Correct(id, edit, question, effect))
    }

    override fun confirm() {
        when (val d = _state.value.dialog) {
            null -> Unit
            CycleDialog.Discard -> closeEditor()
            is CycleDialog.Early -> record(d.token)
            is CycleDialog.Resume -> change(d.id, then = ::dismiss) { ok(Cycles.resume(ctx, d.id, d.due)); CyclesEvent.Saved(d.id, "كمّلنا") }
            is CycleDialog.Correct -> change(d.id, then = ::dismiss) { ok(Cycles.correct(ctx, d.id, d.edit)); CyclesEvent.Saved(d.id, "السجل اتعدّل") }
            is CycleDialog.Delete -> change(d.id, then = { _state.update { it.copy(openId = null, editor = null, unsaved = false, dialog = null) } }) {
                Cycles.delete(ctx, d.id) // already gone is fine: that's what was asked
                CyclesEvent.Saved(d.id, "اتحذفت")
            }
        }
    }

    override fun openPermissions() {
        if (NotificationManagerCompat.from(ctx).areNotificationsEnabled() && CycleReminders.channelOff(ctx)) runCatching { ctx.startActivity(CycleReminders.channelSettings(ctx)) }
        else UiRequests.open("permissions")
    }

    override fun openHabits() = UiRequests.open("daily")

    // ---------- saving ----------

    private class Gone : Exception()
    private class Stale : Exception()

    private fun ok(o: CycleOutcome) { when (o) { CycleOutcome.SAVED -> Unit; CycleOutcome.STALE -> throw Stale(); CycleOutcome.GONE -> throw Gone() } }

    /**
     * Saves one change off the main thread, reloads, then says what happened. [id] is marked as being saved, and a second
     * tap on it meanwhile does nothing. [then] closes what asked for it, only once it is saved: a failure loses no typing.
     */
    private fun change(id: Long, then: () -> Unit = {}, block: () -> CyclesEvent) {
        if (id in _state.value.pending) return
        _state.update { it.copy(pending = it.pending + id) }
        viewModelScope.launch {
            try {
                val event = withContext(Dispatchers.IO) { block() }
                then()
                load()
                _events.emit(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is Gone) closeEditor()
                if (e is Gone || e is Stale) { dismiss(); load() }
                _events.emit(CyclesEvent.Failed(id, when (e) {
                    is Gone -> "دي اتحذفت قبل كده"
                    is Stale -> "الميعاد ده اتغيّر أو اتسجّل قبل كده"
                    else -> "متحفظش. جرّب تاني"
                }))
            } finally {
                _state.update { it.copy(pending = it.pending - id) }
            }
        }
    }

    companion object {
        /** Stands for a streak being added, which has no id yet. */
        const val NEW = 0L
    }
}
