package com.myassistant.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.myassistant.app.core.Attachment
import com.myassistant.app.core.Attachments
import java.io.File

/** Nova asks before it does something: a card in the chat (like Claude's), not a pop-up. */
@Composable
fun ConfirmCard(text: String, onAnswer: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(8.dp))
            Text("نوفا محتاج إذنك", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onAnswer(true) }, modifier = Modifier.weight(1f)) { Text("اسمح") }
            OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.weight(1f)) { Text("لأ") }
        }
    }
}

/** A switched-off phone permission a step needed: one tap to the permissions page. */
@Composable
fun PermissionCard(what: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text("صلاحية مقفولة", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 2)
        }
        FilledTonalButton(onClick = onOpen) { Text("افتحها") }
    }
}

private fun iconFor(name: String, mime: String) = when {
    mime.startsWith("image/") -> Icons.Filled.Image
    name.endsWith(".pdf", true) -> Icons.Filled.PictureAsPdf
    else -> Icons.Filled.Description
}

/** A file in the chat: name, size, open and share. */
@Composable
fun FileCard(file: File, title: String = file.name) {
    val ctx = LocalContext.current
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { FileActions.open(ctx, file) }
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(iconFor(file.name, Attachments.guessMime(file.name)), null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(file.extension.uppercase().ifBlank { "FILE" } + " · " + Attachments.human(file.length()),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { FileActions.open(ctx, file) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "افتح") }
        IconButton(onClick = { FileActions.share(ctx, file) }) { Icon(Icons.Filled.Share, "شارك", tint = MaterialTheme.colorScheme.primary) }
    }
}

/** Files on a message the user sent. */
@Composable
fun SentFiles(list: List<Attachment>) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        list.forEach { a -> FileCard(File(a.path), a.name) }
    }
}

/** Files picked for the next message, above the input (× removes one). */
@Composable
fun PendingFiles(list: List<Attachment>, onRemove: (Attachment) -> Unit) {
    if (list.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        list.forEach { a ->
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(iconFor(a.name, a.mime), null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.size(6.dp))
                Text(a.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                IconButton(onClick = { onRemove(a) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, "شيل", modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

/** Copy and share under Nova's answer. */
@Composable
fun AnswerActions(text: String, onAgain: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    Row(Modifier.padding(top = 2.dp)) {
        if (onAgain != null) IconButton(onClick = onAgain, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Refresh, "رد تاني", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { FileActions.copy(ctx, text) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.ContentCopy, "انسخ", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { FileActions.shareText(ctx, text) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Share, "شارك", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

object FileActions {
    private fun uri(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    fun open(ctx: Context, f: File) = runCatching {
        val u = uri(ctx, f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(u, Attachments.guessMime(f.name).let {
            if (it == "application/octet-stream") "text/plain" else it
        }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "افتح بـ").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(ctx: Context, f: File) = runCatching {
        val u = uri(ctx, f)
        val send = Intent(Intent.ACTION_SEND).setType(Attachments.guessMime(f.name)).putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(f.name, u)
        ctx.startActivity(Intent.createChooser(send, "شارك ${f.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Links open in Edge (where the protection is), or whatever opens them. */
    fun openLink(ctx: Context, url: String) {
        val u = android.net.Uri.parse(url)
        for (pkg in listOf("com.microsoft.emmx.canary", "com.microsoft.emmx", null)) {
            val ok = runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, u).apply { pkg?.let { setPackage(it) } }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (ok) return
        }
    }

    fun shareText(ctx: Context, text: String) = runCatching {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "شارك")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Nova", text))
        if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(ctx, "اتنسخ", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** A video Nova picked: "VIDEO:{json}" lines in a reply or a step's result. */
data class VideoPick(val n: Int, val title: String, val channel: String, val length: String, val why: String, val url: String, val id: String = "")

fun splitVideos(text: String): Pair<String, List<VideoPick>> {
    if (!text.contains("VIDEO:")) return text to emptyList()
    val picks = mutableListOf<VideoPick>()
    val words = text.lines().filter { line ->
        val i = line.indexOf("VIDEO:{")
        if (i < 0) true else {
            runCatching {
                val o = org.json.JSONObject(line.substring(i + 6))
                picks += VideoPick(o.optInt("n"), o.optString("title"), o.optString("channel"), o.optString("length"), o.optString("why"), o.optString("url"), o.optString("id"))
            }
            false
        }
    }.joinToString("\n").trim()
    return words to picks
}

/** Reasons to say no to a pick, one tap each (the user can also write their own). */
private val EXCLUDE_REASONS = listOf("مش مهتم بالموضوع", "القناة مش عاجباني", "طويل أوي", "شفته قبل كده", "مش مفيد", "شكله معمول بالذكاء الاصطناعي")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun VideoCard(v: VideoPick, onExclude: ((VideoPick, String, Boolean) -> Unit)? = null) {
    val ctx = LocalContext.current
    var excluded by androidx.compose.runtime.saveable.rememberSaveable(v.url) { androidx.compose.runtime.mutableStateOf(false) }
    var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text(if (v.n > 0) v.n.toString() else "▶", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (excluded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                Text(listOf(v.channel, v.length).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (v.why.isNotBlank() && !excluded) Text(v.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
            }
            IconButton(onClick = { FileActions.shareText(ctx, v.title + "\n" + v.url) }) { Icon(Icons.Filled.Share, "شارك", modifier = Modifier.size(20.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (excluded) {
                Text("اتستبعد — مش هيتقترح تاني", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 4.dp))
            } else {
                Button(onClick = { FileActions.openLink(ctx, v.url) }, modifier = Modifier.weight(1f)) { Text("فتح") }
                if (onExclude != null) OutlinedButton(onClick = { asking = true }, modifier = Modifier.weight(1f)) { Text("استبعاد") }
            }
        }
    }
    if (asking && onExclude != null) {
        var reason by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
        var wholeChannel by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("ليه مش عايزه؟") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(v.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EXCLUDE_REASONS.forEach { r ->
                            androidx.compose.material3.FilterChip(selected = reason == r, onClick = { reason = if (reason == r) "" else r }, label = { Text(r) })
                        }
                    }
                    androidx.compose.material3.OutlinedTextField(value = reason, onValueChange = { reason = it.take(300) },
                        placeholder = { Text("أو اكتب السبب…") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                    if (v.channel.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { wholeChannel = !wholeChannel }) {
                        androidx.compose.material3.Checkbox(checked = wholeChannel, onCheckedChange = { wholeChannel = it })
                        Text("ومتقترحش من «${v.channel}» تاني", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = { Button(onClick = { asking = false; excluded = true; onExclude(v, reason.trim(), wholeChannel) }) { Text("استبعد") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = false }) { Text("إلغاء") } },
        )
    }
}

/** Light markdown for Nova's answers: **bold**, `code`, # headings, - bullets. */
fun richText(text: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val bold = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)
    val code = androidx.compose.ui.text.SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    text.lines().forEachIndexed { li, raw ->
        if (li > 0) append('\n')
        var line = raw
        val heading = Regex("^\\s{0,3}#{1,6}\\s+").find(line)
        if (heading != null) line = line.substring(heading.range.last + 1)
        Regex("^(\\s*)[-*•]\\s+").find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
        val start = length
        var i = 0
        val parts = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`").findAll(line)
        for (m in parts) {
            append(line.substring(i, m.range.first))
            when {
                m.groupValues[3].isNotEmpty() -> withStyle(code) { append(m.groupValues[3]) }
                else -> withStyle(bold) { append(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
            }
            i = m.range.last + 1
        }
        append(line.substring(i).replace(Regex("(?<![*\\w])\\*(?!\\s)([^*\\n]+?)\\*(?!\\w)"), "$1"))
        if (heading != null) addStyle(bold, start, length)
    }
}

/** Pick how long the strict mode lasts (ready lengths or your own), then it starts and can't be stopped early. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun StrictModeDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val S = com.myassistant.app.focus.StrictMode
    var minutes by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(60) }
    var custom by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val chosen = custom.toIntOrNull()?.takeIf { it in 1..S.MAX_MINUTES } ?: minutes
    val active = S.active(ctx)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Shield, null) },
        title = { Text(if (active) "الوضع الحازم شغال" else "الوضع الحازم") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (active) "فاضل ${S.leftMs(ctx) / 60000 + 1} دقيقة. تقدر تزوّد الوقت، بس مينفعش تقلّله أو تلغيه."
                    else "الموبايل هيتقفل زي قفل الصلاة، ومش هيشتغل غير المكالمات والواتساب والتليجرام والقرآن وHonor Docs (والمسموح تغيّره من موديول الوضع الحازم). مينفعش يتلغي قبل ما الوقت يخلص.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    S.PRESETS.forEach { (m, label) ->
                        androidx.compose.material3.FilterChip(selected = custom.isBlank() && minutes == m, onClick = { minutes = m; custom = "" }, label = { Text(label) })
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = custom, onValueChange = { custom = it.filter(Char::isDigit).take(3) },
                    label = { Text("أو عدد دقايق") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            Button(onClick = { S.start(ctx, chosen); onDismiss() }) { Text((if (active) "زوّد " else "ابدأ ") + S.label(chosen)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}


/** One tap instead of typing: a tool run directly ([tool]), or a message to Nova ([ask]). */
data class QuickAction(val id: String, val emoji: String, val label: String, val tool: String? = null, val ask: String? = null, val command: String? = null)

val QUICK_ACTIONS = listOf(
    QuickAction("edge", "🧩", "حدّث إضافة Edge", tool = "edge_update_extension"),
    QuickAction("teach_edge", "🎓", "علّم نوفا طريق تحديث Edge", tool = "edge_teach_update"),
    QuickAction("strict", "🔒", "الوضع الحازم"),
    QuickAction("watch", "🎬", "أتفرج على إيه", tool = "watch_suggestions"),
    QuickAction("week", "📊", "تقرير وقتي الأسبوع ده", ask = "اعملي تقرير وقتي الأسبوع ده في ملف"),
    QuickAction("history", "📺", "اتفرجت على إيه الأسبوع ده", ask = "اتفرجت على إيه الأسبوع ده؟"),
    QuickAction("pair", "🔑", "كود ربط Edge", tool = "edge_pair_code"),
    QuickAction("diag", "🩺", "تشخيص نوفا (ملف)", ask = "اعمل تشخيص لنوفا"),
    QuickAction("tools", "🧰", "تقرير الأدوات", ask = "اعملي تقرير الأدوات"),
    QuickAction("backup", "💾", "نسخة احتياطية", command = "/backup"),
    QuickAction("update", "⬇️", "شوف فيه تحديث لنوفا", command = "/update"),
    QuickAction("setup", "🧭", "إعداد نوفا (مفاتيح وصلاحيات)", command = "/setup"),
    QuickAction("telegram", "🛡️", "حماية تليجرام", command = "/telegram"),
    QuickAction("health", "💚", "الصحة (الأكل والنوم)", command = "/health"),
)
