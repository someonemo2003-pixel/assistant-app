package com.myassistant.app.tools

import com.myassistant.app.memory.addOnce
import com.myassistant.app.memory.forget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class RememberTool : Tool {
    override val name = "remember"
    override val title = "حفظ في الذاكرة"
    override val description =
        "Save a lasting fact about the user (name, people in their life, preferences, important dates) " +
            "to long-term memory on the phone. Write it as one clear sentence."
    override val parameters = Schema.obj(
        "fact" to Schema.string("The fact to remember, one sentence"),
        "category" to Schema.string("One of: " + com.myassistant.app.memory.MemoryCategories.all.keys.joinToString(" | ")),
        required = listOf("fact"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val fact = args.str("fact")
        if (fact.isEmpty()) return "Nothing to save"
        val cat = com.myassistant.app.memory.MemoryCategories.normalize(args.str("category"))
        val folder = withContext(Dispatchers.IO) { ctx.memory.addOnce(fact, cat) } ?: return "Error: the fact could not be saved"
        return "$SAVED ($folder)"
    }

    companion object {
        private const val SAVED = "Saved"
        /** Whether a result of this tool means the fact is stored. */
        fun isSaved(result: String) = result.startsWith(SAVED)
    }
}

class ForgetMemoryTool : Tool {
    override val name = "forget_memory"
    override val title = "نسيان معلومة"
    override val description =
        "Delete a fact from the user's long-term memory, or correct it (replace_with), when the user asks to forget or change " +
            "something. fact must be the saved sentence word for word: find it with search_memory first."
    override val parameters = Schema.obj(
        "fact" to Schema.string("The saved fact, exactly as search_memory shows it (without the [category])"),
        "replace_with" to Schema.string("Optional: the corrected fact, one sentence. Empty = only forget it"),
        required = listOf("fact"),
    )
    override val requiresConfirmation = true
    override fun describe(args: JSONObject): String {
        val new = args.str("replace_with")
        return "أنسى «${fact(args)}»" + if (new.isEmpty()) "" else " وأحفظ بدالها «$new»"
    }

    /** The sentence alone: models copy the "- [folder]" and the day that stand around it in the prompt. */
    private fun fact(args: JSONObject) =
        args.str("fact").replace(Regex("^(?:- )?\\[[a-z]+]\\s*"), "").replace(Regex("\\s*\\(\\d{4}-\\d\\d-\\d\\d\\)$"), "").trim()

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val fact = fact(args)
        if (fact.isEmpty()) return "Error: missing fact"
        return when (withContext(Dispatchers.IO) { ctx.memory.forget(fact, args.str("replace_with")) }) {
            true -> if (args.str("replace_with").isEmpty()) "Forgotten" else "Corrected"
            false -> "Error: the fact could not be changed"
            null -> {
                val close = ctx.recall.memories(fact, 5)
                "Error: no saved fact says exactly that. " +
                    if (close.isEmpty()) "Nothing similar is saved." else "The closest saved facts:\n" + close.joinToString("\n") { "- ${it.text}" }
            }
        }
    }
}

class SearchMemoryTool : Tool {
    override val name = "search_memory"
    override val readOnly = true
    override val title = "بحث في الذاكرة"
    override val description = "Search the user's long-term memory for facts related to a query, optionally only in one category."
    override val parameters = Schema.obj(
        "query" to Schema.string("Keywords to search for (or empty to list a whole category)"),
        "category" to Schema.string("Optional: " + com.myassistant.app.memory.MemoryCategories.all.keys.joinToString(" | ")),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val cat = args.str("category").takeIf { it.isNotEmpty() }?.let { com.myassistant.app.memory.MemoryCategories.normalize(it) }
        val found = if (args.str("query").isBlank() && cat != null) {
            withContext(Dispatchers.IO) { ctx.memory.recent(2000).filter { it.category == cat }.take(40) }
        } else {
            ctx.recall.memories(args.str("query"), 12).filter { cat == null || it.category == cat }
        }
        return if (found.isEmpty()) "No matching memories" else found.joinToString("\n") { "- [${it.category}] ${it.text}" }
    }
}
