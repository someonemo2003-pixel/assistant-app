package com.myassistant.app.tasks

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The one task [said] means among [tasks], or what to tell the model instead. */
private fun one(tasks: List<Task>, said: String, today: Long): Pair<Task?, String> {
    val found = TaskMath.match(tasks, said)
    return when {
        said.isBlank() -> null to "Missing task"
        found.isEmpty() -> null to "No such task: $said. See tasks_list."
        found.size > 1 -> null to "Which task? Ask the user, then use its number:\n" + found.take(8).joinToString("\n") { TaskMath.line(it, today) }
        else -> found.first() to ""
    }
}

class TaskSaveTool : Tool {
    override val name = "task_save"
    override val title = "حفظ مهمة"
    override val description =
        "Add a task (مهمة) to the user's to-do list, or change one: a task that is still open with the same title is changed, not repeated. " +
            "For something to be told about at a set time use add_reminder instead."
    override val parameters = Schema.obj(
        "title" to Schema.string("The task in the user's words, e.g. أجيب العيش"),
        "id" to Schema.string("Only to change a task: its number from tasks_list, e.g. #12"),
        "due" to Schema.string("today | tomorrow | yyyy-MM-dd | none"),
        "priority" to Schema.string("none | low | medium | high"),
        "notes" to Schema.string("Optional details"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val store = TaskStore.get(ctx.app)
        val today = TaskMath.today()
        val title = args.str("title").trim()
        val id = args.str("id").trim()
        val old = if (id.isNotEmpty()) {
            val number = id.removePrefix("#").toLongOrNull() ?: return@withContext "Invalid id: $id"
            store.get(number) ?: return@withContext "No such task: #$number. See tasks_list."
        } else {
            if (title.isEmpty()) return@withContext "Missing title"
            store.open().firstOrNull { TaskMath.sameTitle(it.title, title) }
        }
        val base = old ?: Task(0, title)
        val due = when (val d = args.str("due").trim().lowercase()) {
            "" -> base.due
            "none" -> null
            else -> TaskMath.day(d, today) ?: return@withContext "Invalid due date: $d. Use yyyy-MM-dd."
        }
        val priority = args.str("priority").trim().let { p -> if (p.isEmpty()) base.priority else Priority.of(p) ?: return@withContext "Invalid priority: $p" }
        val task = base.copy(title = title.ifEmpty { base.title }, due = due, priority = priority, notes = args.str("notes").ifBlank { base.notes })
        when {
            old == null -> "Added: " + TaskMath.line(store.add(task), today)
            store.update(task) -> "Changed: " + TaskMath.line(task, today)
            else -> "No such task: it was deleted."
        }
    }
}

class TaskDoneTool : Tool {
    override val name = "task_done"
    override val title = "إنهاء مهمة"
    override val description = "The user finished a task from their to-do list (\"خلصت …\"): marks it done. With done=false it is opened again."
    override val parameters = Schema.obj(
        "task" to Schema.string("Its title, or its number from tasks_list, e.g. #12"),
        "done" to Schema.string("true (default) | false"),
        required = listOf("task"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val store = TaskStore.get(ctx.app)
        val today = TaskMath.today()
        val done = args.str("done").trim().lowercase() != "false"
        val (task, problem) = one(if (done) store.open() else store.recentlyDone(200), args.str("task"), today)
        if (task == null) return@withContext problem
        if (!store.setDone(task.id, done)) return@withContext "No such task: it was deleted."
        (if (done) "Done: " else "Open again: ") + task.title + ". Still open: ${store.open().size}"
    }
}

class TaskDeleteTool : Tool {
    override val name = "task_delete"
    override val title = "حذف مهمة"
    override val description = "Delete a task from the user's to-do list for good. If they finished it, use task_done instead."
    override val parameters = Schema.obj(
        "title" to Schema.string("The task's full title, as tasks_list shows it: the user is asked about these words"),
        "id" to Schema.string("Its number, when two tasks have the same title"),
        required = listOf("title"),
    )
    override val requiresConfirmation = true
    override fun describe(args: JSONObject) = "حذف المهمة «${args.str("title")}»"

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val store = TaskStore.get(ctx.app)
        val title = args.str("title").trim()
        if (title.isEmpty()) return@withContext "Missing title"
        // Only the very title the user said yes to: never a task that merely looks like it.
        val same = (store.open() + store.recentlyDone(200)).filter { TaskMath.sameTitle(it.title, title) }
        val id = args.str("id").trim().removePrefix("#")
        val found = if (id.isEmpty()) same else same.filter { it.id == id.toLongOrNull() }
        if (found.isEmpty()) return@withContext "No such task: $title. See tasks_list."
        val task = found.singleOrNull()
            ?: return@withContext "Which task? Ask the user, then pass its id:\n" + found.take(8).joinToString("\n") { TaskMath.line(it, TaskMath.today()) }
        if (store.delete(task.id)) "Deleted: ${task.title}" else "No such task: it was already deleted."
    }
}
