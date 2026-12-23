package com.myassistant.app.ui.daily

import android.app.Application
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myassistant.app.google.GoogleAuth
import com.myassistant.app.gtasks.GoogleTasks
import com.myassistant.app.prayer.HabitStore
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.streaks.StreakState
import com.myassistant.app.streaks.Streaks
import com.myassistant.app.tasks.Priority
import com.myassistant.app.tasks.Task
import com.myassistant.app.tasks.TaskMath
import com.myassistant.app.tasks.TaskStore
import com.myassistant.app.ui.UiRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs "العادات والمهام" over the same habit log and task list the chat uses, so neither side keeps a copy. */
@OptIn(FlowPreview::class)
class DailyModel(app: Application) : AndroidViewModel(app), DailyActions {
    private val ctx get() = getApplication<Application>()
    private val _state = MutableStateFlow(DailyUiState())
    val state: StateFlow<DailyUiState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<DailyEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<DailyEvent> = _events.asSharedFlow()

    private val loading = Mutex()
    private var googleJob: Job? = null
    private var googleAt = 0L

    init {
        viewModelScope.launch {
            // What the chat or a notification changes shows up here by itself. One change can be several writes.
            merge(HabitStore.changes, TaskStore.changes).debounce(120).collect { load() }
        }
    }

    // ---------- loading ----------

    override fun refresh() {
        viewModelScope.launch { load() }
        loadGoogle(force = _state.value.google is GoogleState.Failed)
    }

    private suspend fun load() = loading.withLock {
        try {
            val fresh = withContext(Dispatchers.IO) {
                val today = TaskMath.today()
                val tasks = TaskStore.get(ctx)
                Triple(
                    Streaks.states(ctx).map { DailyRules.item(it, Streaks.history(ctx, it.streak, 7)) },
                    (tasks.open() + tasks.recentlyDone()).map { DailyRules.item(it, today) },
                    ReminderState(Streaks.reminderTime(ctx).takeIf { it != "off" }, !NotificationManagerCompat.from(ctx).areNotificationsEnabled()),
                )
            }
            _state.update {
                // Back from allowing notifications: the open reminder sheet must not keep saying they are off.
                val sheet = (it.sheet as? DailySheet.Reminder)?.copy(blocked = fresh.third.blocked) ?: it.sheet
                it.copy(loading = false, loadError = null, streaks = fresh.first, tasks = fresh.second, reminder = fresh.third, sheet = sheet)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(loading = false, loadError = "مقدرتش أقرا العادات والمهام من الموبايل") }
        }
    }

    private fun loadGoogle(force: Boolean) {
        if (!GoogleAuth.connected(ctx, GoogleAuth.Service.TASKS)) {
            googleJob?.cancel()
            _state.update { it.copy(google = GoogleState.Off) }
            return
        }
        val now = System.currentTimeMillis()
        val before = _state.value.google
        if (googleJob?.isActive == true || (!force && before is GoogleState.Ready && now - googleAt < GOOGLE_EVERY_MS)) return
        _state.update { it.copy(google = if (before is GoogleState.Ready) before.copy(refreshing = true) else GoogleState.Loading) }
        googleJob = viewModelScope.launch {
            val result = try {
                val today = TaskMath.today()
                val items = GoogleTasks.lists(ctx).flatMap { list -> GoogleTasks.tasks(ctx, list).map { it to list.title } }.map { (t, list) ->
                    val due = t.due?.let { TaskMath.day(it, today) }
                    TaskItem("google-${t.listId}-${t.id}", t.title, t.notes, due, due?.let { TaskMath.dueText(it, today) },
                        TaskMath.overdue(due, t.done, today), Priority.NONE, t.done, TaskSource.GOOGLE, list)
                }
                googleAt = System.currentTimeMillis()
                GoogleState.Ready(items.sortedBy { it.due ?: Long.MAX_VALUE })
            } catch (e: CancellationException) {
                throw e
            } catch (_: GoogleTasks.NotConnected) {
                GoogleState.Off
            } catch (_: java.io.IOException) {
                GoogleState.Failed("مفيش نت، فمهام جوجل مظهرتش")
            } catch (_: Exception) {
                GoogleState.Failed("جوجل مردش بالمهام")
            }
            _state.update { it.copy(google = result) }
        }
    }

    // ---------- habits ----------

    private fun streak(id: String) = _state.value.streaks.firstOrNull { it.id == id }
    private fun open(sheet: DailySheet) = _state.update { it.copy(sheet = sheet) }

    override fun newStreak() = open(DailySheet.EditStreak(null))

    override fun editStreak(id: String) {
        val s = streak(id) ?: return
        open(DailySheet.EditStreak(s.id, s.title, DailyRules.exact(s.goal), s.unit, unitLocked = s.unit == StreakMath.PRAYERS))
    }

    override fun askDeleteStreak(id: String) { streak(id)?.let { open(DailySheet.DeleteStreak(it.id, it.title, it.current)) } }

    override fun openHistory(id: String) {
        val item = streak(id) ?: return
        open(DailySheet.History(item))
        viewModelScope.launch {
            val days = try {
                withContext(Dispatchers.IO) { Streaks.find(ctx, id)?.let { Streaks.history(ctx, it, HISTORY_DAYS) } }.orEmpty()
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                _events.tryEmit(DailyEvent.OperationFailed(id, "مقدرتش أجيب الأيام اللي فاتت"))
                emptyList()
            }
            _state.update { st -> if ((st.sheet as? DailySheet.History)?.item?.id == id) st.copy(sheet = DailySheet.History(item, days)) else st }
        }
    }

    override fun openLog(id: String) {
        val s = streak(id)?.takeIf { it.canLog } ?: return
        val left = (s.goal - s.today).coerceAtLeast(0.0)
        open(DailySheet.Log(s.id, s.title, s.unit, s.today, left, if (s.doneToday) "" else DailyRules.exact(left)))
    }

    override fun completeToday(id: String) {
        if (streak(id)?.canLog != true) return
        // What's left is read again when it's saved: the chat may have logged some meanwhile.
        change(id) { logged(id) { if (it.doneToday) null else it.streak.goal - it.today } }
    }

    /** Logs what [amount] says for the habit as it stands now (null = nothing) and returns what to celebrate. */
    private fun logged(id: String, amount: (StreakState) -> Double?): List<DailyEvent> {
        val s = Streaks.find(ctx, id) ?: throw Gone()
        val before = Streaks.state(ctx, s)
        val n = amount(before) ?: return emptyList()
        val after = Streaks.log(ctx, s, n)
        return listOfNotNull(
            DailyEvent.ProgressLogged(id, before.today, after.today),
            DailyEvent.GoalReached(id).takeIf { !before.doneToday && after.doneToday },
            DailyRules.milestone(before.current, after.current)?.let { DailyEvent.StreakMilestone(id, it) },
        )
    }

    override fun openReminder() {
        val r = _state.value.reminder
        open(DailySheet.Reminder(r.time != null, r.time ?: "21:00", r.blocked))
    }

    // ---------- tasks ----------

    private fun task(id: String) = _state.value.tasks.firstOrNull { it.id == id }

    override fun newTask() = open(DailySheet.EditTask(null))

    override fun editTask(id: String) {
        val t = task(id) ?: return
        open(DailySheet.EditTask(t.id, t.title, t.notes, t.due, t.dueText, t.priority))
    }

    override fun askDeleteTask(id: String) { task(id)?.let { open(DailySheet.DeleteTask(it.id, it.title)) } }

    override fun setTaskDone(id: String, done: Boolean) {
        val number = DailyRules.taskNumber(id) ?: return
        change(id) {
            if (!TaskStore.get(ctx).setDone(number, done)) throw Gone()
            if (done) listOf(DailyEvent.TaskCompleted(id)) else emptyList()
        }
    }

    // ---------- the open sheet ----------

    override fun draft(sheet: DailySheet) = _state.update { st ->
        // A late keystroke must not bring back a sheet that was closed.
        if (st.sheet == null || st.sheet::class != sheet::class) st else st.copy(
            sheet = if (sheet is DailySheet.EditTask) sheet.copy(dueText = sheet.due?.let { TaskMath.dueText(it, TaskMath.today()) }) else sheet,
        )
    }

    override fun dismiss() = _state.update { it.copy(sheet = null) }

    override fun confirm() {
        when (val s = _state.value.sheet) {
            null -> Unit
            is DailySheet.History -> dismiss()
            is DailySheet.Log -> submitLog(s, 1)
            is DailySheet.EditStreak -> {
                val (streak, draft) = DailyRules.check(s, _state.value.streaks.mapTo(HashSet()) { it.id })
                if (streak == null) return open(draft)
                change(s.id ?: NEW_STREAK, closing = s) {
                    val existing = Streaks.find(ctx, streak.habit)
                    if (s.id != null && existing == null) throw Gone()
                    if (s.id == null && existing != null) throw Refused("العادة دي موجودة عندك")
                    Streaks.save(ctx, streak)
                    if (s.id == null) listOf(DailyEvent.ItemCreated(streak.habit)) else emptyList()
                }
            }
            is DailySheet.EditTask -> {
                val draft = DailyRules.check(s)
                if (draft.titleError != null) return open(draft)
                change(s.id ?: NEW_TASK, closing = s) {
                    val store = TaskStore.get(ctx)
                    val t = Task(s.id?.let(DailyRules::taskNumber) ?: 0, s.title.trim(), s.notes.trim(), s.due, s.priority)
                    if (s.id == null) listOf(DailyEvent.ItemCreated(DailyRules.taskId(store.add(t).id)))
                    else if (store.update(t)) emptyList() else throw Gone()
                }
            }
            is DailySheet.Reminder -> {
                val time = DailyRules.time(s.time)
                if (s.on && time == null) return open(s.copy(error = "اكتب الوقت كده: 21:00"))
                change(REMINDER, closing = s) {
                    if (!Streaks.setReminder(ctx, if (s.on) time.orEmpty() else "off")) throw Refused("الوقت مش مظبوط")
                    emptyList()
                }
            }
            is DailySheet.DeleteStreak -> change(s.id, closing = s) {
                Streaks.remove(ctx, s.id)
                listOf(DailyEvent.ItemRemoved(s.id))
            }
            is DailySheet.DeleteTask -> change(s.id, closing = s) {
                DailyRules.taskNumber(s.id)?.let { TaskStore.get(ctx).delete(it) } // already gone is fine: that's what was asked
                listOf(DailyEvent.ItemRemoved(s.id))
            }
        }
    }

    override fun subtractLogged() { (_state.value.sheet as? DailySheet.Log)?.let { submitLog(it, -1) } }

    private fun submitLog(s: DailySheet.Log, sign: Int) {
        val n = DailyRules.amount(s.text) ?: return open(s.copy(error = "اكتب رقم أكبر من صفر"))
        if (sign < 0 && n > s.today + 0.001) return open(s.copy(error = "المسجل النهارده ${StreakMath.amountText(s.today, s.unit)} بس"))
        change(s.id, closing = s) { logged(s.id) { before -> if (sign > 0) n else -n.coerceAtMost(before.today) } }
    }

    override fun connectGoogle() = UiRequests.open("tasks")
    override fun openPermissions() = UiRequests.open("permissions")

    // ---------- saving ----------

    private class Gone : Exception()
    private class Refused(val why: String) : Exception()

    /**
     * Saves one change off the main thread, then reloads and says what happened. [id] is marked as being saved, and a
     * second tap on it meanwhile does nothing. [closing] is closed only once it is saved, so a failure loses no typing.
     */
    private fun change(id: String, closing: DailySheet? = null, block: () -> List<DailyEvent>) {
        if (id in _state.value.pending) return
        _state.update { it.copy(pending = it.pending + id) }
        viewModelScope.launch {
            try {
                val events = withContext(Dispatchers.IO) { block() }
                if (closing != null) _state.update { if (it.sheet != null && it.sheet::class == closing::class) it.copy(sheet = null) else it }
                load()
                events.forEach { _events.emit(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is Gone) { dismiss(); load() }
                _events.emit(DailyEvent.OperationFailed(id, when (e) {
                    is Gone -> "دي اتشالت قبل كده"
                    is Refused -> e.why
                    else -> "متحفظش. جرّب تاني"
                }))
            } finally {
                _state.update { it.copy(pending = it.pending - id) }
            }
        }
    }

    companion object {
        /** Ids of things being created or changed that have none of their own. */
        const val NEW_STREAK = "new-streak"
        const val NEW_TASK = "new-task"
        const val REMINDER = "reminder"
        const val HISTORY_DAYS = 35
        private const val GOOGLE_EVERY_MS = 60_000L
    }
}
