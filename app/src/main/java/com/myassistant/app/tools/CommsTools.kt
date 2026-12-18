package com.myassistant.app.tools

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import com.myassistant.app.memory.ArabicText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun normName(s: String) = ArabicText.words(s).joinToString(" ")

/** Looks up contacts by (part of) name, Arabic-aware. */
internal suspend fun findContacts(ctx: ToolContext, query: String, limit: Int = 8): List<Pair<String, String>> =
    withContext(Dispatchers.IO) {
        val q = normName(query)
        val out = mutableListOf<Pair<String, String>>()
        ctx.app.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                val n = normName(name)
                if (q.isEmpty() || n.contains(q) || q.split(' ').all { w -> n.contains(w) }) out += name to number
            }
        }
        out.distinctBy { it.second.filter(Char::isDigit).takeLast(9) }.sortedBy { it.first.length }.take(limit)
    }

class FindContactTool : Tool {
    override val name = "find_contact"
    override val title = "جهات الاتصال"
    override val description =
        "The phone's contacts (the same ones Truecaller and the dialer show). Give a name to find someone's number, " +
            "or leave it empty to list all contacts. Use this instead of opening Truecaller or the contacts app."
    override val parameters = Schema.obj("name" to Schema.string("Contact name or part of it; empty = all contacts"))
    override val permissions = listOf(Manifest.permission.READ_CONTACTS)

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val q = args.str("name")
        if (q.isBlank()) {
            val all = findContacts(ctx, "", limit = 5000).sortedBy { it.first }
            if (all.isEmpty()) return "No contacts on the phone"
            return "${all.size} contacts:\n" + all.take(300).joinToString("\n") { "${it.first}: ${it.second}" } +
                (if (all.size > 300) "\n… and ${all.size - 300} more (ask for a name to find one)" else "")
        }
        val list = findContacts(ctx, q)
        return if (list.isEmpty()) "No contact matches \"$q\"" else list.joinToString("\n") { "${it.first}: ${it.second}" }
    }
}

