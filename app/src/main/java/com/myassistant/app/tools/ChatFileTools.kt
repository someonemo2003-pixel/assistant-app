package com.myassistant.app.tools

import com.myassistant.app.core.Attachment
import com.myassistant.app.core.Attachments
import com.myassistant.app.core.FILE_MARK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Gives the user a text file (a report, a list, a summary …) as a card in the chat, with open and share. */
class MakeFileTool : Tool {
    override val name = "make_file"
    override val title = "ملف"
    override val description =
        "Give the user a text file they can open or share (it shows as a card with «شارك»). Use it for any report, summary, list, " +
            "plan, notes or long answer they'd keep or send (e.g. a weekly report, a diagnosis summary, a study plan), and when they ask for " +
            "a file / txt. Write the full content (plain text, Arabic is fine). Then say one short line; don't paste the content again."
    override val parameters = Schema.obj(
        "name" to Schema.string("File name, e.g. تقرير-الأسبوع.txt"),
        "content" to Schema.string("The whole text of the file"),
        required = listOf("name", "content"),
    )
    override fun describe(args: JSONObject) = "ملف ${args.str("name")}"
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) {
        val content = args.str("content")
        if (content.isBlank()) return@withContext "Error: empty content"
        val f = Attachments.writeReport(ctx.app, args.str("name"), content)
        "Made the file ${f.name} (also in Download/Nova).\n$FILE_MARK${f.absolutePath}"
    }
}

/** Reads more of a file the user attached (long files are cut in the message). */
class ReadAttachmentTool : Tool {
    override val name = "read_attachment"
    override val title = "قراية ملف"
    override val description = "Read more of a file the user attached in this chat (by its name), from a character position. Long files arrive cut; use this to read on."
    override val parameters = Schema.obj(
        "name" to Schema.string("The file name as shown"),
        "from" to Schema.integer("Character position to start at"),
        required = listOf("name"),
    )
    override val background = false
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = withContext(Dispatchers.IO) {
        val want = args.str("name")
        val files = Attachments.dir(ctx.app).listFiles().orEmpty().filter { !it.name.startsWith("img_") }
        val f = files.filter { it.name.substringAfter('_') == want }.maxByOrNull { it.lastModified() }
            ?: files.filter { it.name.contains(want, true) }.maxByOrNull { it.lastModified() }
            ?: return@withContext "Error: no attached file named $want"
        val a = Attachment(f.name.substringAfter('_'), f.absolutePath, Attachments.guessMime(f.name), f.length())
        val text = Attachments.fullText(a) ?: return@withContext "This file has no readable text."
        val from = (args.int("from") ?: 0).coerceIn(0, text.length)
        val part = text.substring(from, minOf(text.length, from + 30_000))
        part + if (from + part.length < text.length) "\n… (more: call again with from ${from + part.length} of ${text.length})" else "\n(end of file)"
    }
}
