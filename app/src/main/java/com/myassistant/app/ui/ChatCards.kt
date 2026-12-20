package com.myassistant.app.ui

import androidx.core.net.toUri
import com.myassistant.app.ui.lunar.*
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
import androidx.compose.foundation.verticalScroll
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
    LunarCard(Modifier.fillMaxWidth(), tone = CardTone.Accent, shape = if (com.myassistant.app.ui.lunar.Themes.harbor) Lunar.shapes.card else Lunar.shapes.panel) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconWell(size = 34.dp, color = Lunar.colors.novaDeep.copy(alpha = 0.28f)) {
                    Icon(NovaIcons.ShieldCheck, null, tint = Lunar.colors.nova, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.size(12.dp))
                Text(if (com.myassistant.app.ui.lunar.Themes.harbor) "تسمح لنوفا تنفّذ ده؟" else "نوفا محتاج إذنك", style = Lunar.type.heading)
            }
            Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(top = 10.dp)) {
                Text(text, style = Lunar.type.bodyMid, color = Lunar.colors.textMuted)
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LunarButton(onClick = { onAnswer(true) }, modifier = Modifier.weight(1f)) { Text("اسمح") }
                LunarButton(kind = ButtonKind.Quiet, onClick = { onAnswer(false) }, modifier = Modifier.weight(1f)) { Text(if (com.myassistant.app.ui.lunar.Themes.harbor) "رفض" else "لأ") }
            }
        }
    }
}

/** A switched-off phone permission a step needed: one tap to the permissions page. */
@Composable
fun PermissionCard(what: String, onOpen: () -> Unit) {
    LunarCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconWell(size = 36.dp) { Icon(NovaIcons.Lock, null, modifier = Modifier.size(19.dp)) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("صلاحية مقفولة", style = Lunar.type.headingSmall, color = Lunar.colors.text)
                Text(what, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, maxLines = 2)
            }
            LunarButton(kind = ButtonKind.Soft, onClick = onOpen) { Text("افتحها") }
        }
    }
}

private fun iconFor(name: String, mime: String) = when {
    mime.startsWith("image/") -> NovaIcons.Image
    name.endsWith(".pdf", true) -> NovaIcons.Pdf
    else -> NovaIcons.Document
}

/** A file in the chat: name, size, open and share. */
@Composable
fun FileCard(file: File, title: String = file.name) {
    val ctx = LocalContext.current
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(Lunar.shapes.card)
            .background(Lunar.colors.panel).border(0.8.dp, Lunar.colors.rim, Lunar.shapes.card)
            .clickable { FileActions.open(ctx, file) }
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(Lunar.shapes.small).background(Lunar.colors.panelTop),
            contentAlignment = Alignment.Center,
        ) { Icon(iconFor(file.name, Attachments.guessMime(file.name)), null, tint = Lunar.colors.text) }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Lunar.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(file.extension.uppercase().ifBlank { "FILE" } + " · " + Attachments.human(file.length()),
                style = Lunar.type.micro, color = Lunar.colors.textMuted)
        }
        LunarIconButton(onClick = { FileActions.open(ctx, file) }) { Icon(NovaIcons.OpenOut, "افتح") }
        LunarIconButton(onClick = { FileActions.share(ctx, file) }) { Icon(NovaIcons.Share, "شارك", tint = Lunar.colors.accent) }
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
                Modifier.glass(Lunar.shapes.pill)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(iconFor(a.name, a.mime), null, modifier = Modifier.size(18.dp), tint = Lunar.colors.text)
                Spacer(Modifier.size(6.dp))
                Text(a.name, style = Lunar.type.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp), color = Lunar.colors.text)
                LunarIconButton(onClick = { onRemove(a) }, modifier = Modifier.size(32.dp)) { Icon(NovaIcons.Close, "شيل", modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

/** Copy and share under Nova's answer. */
@Composable
fun AnswerActions(text: String, onAgain: (() -> Unit)? = null, onReply: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    // Lunar Soul: small bare icons. Harbor: bigger targets on a pill.
    val harbor = com.myassistant.app.ui.lunar.Themes.harbor
    val btn = if (harbor) 44.dp else 36.dp
    Row(if (harbor) Modifier.padding(start = 4.dp).clip(Lunar.shapes.pill).background(Lunar.colors.panel) else Modifier.padding(start = 8.dp)) {
        if (onReply != null) LunarIconButton(onClick = onReply, modifier = Modifier.size(btn)) {
            Icon(NovaIcons.Reply, "رد", modifier = Modifier.size(18.dp), tint = Lunar.colors.textMuted)
        }
        if (onAgain != null) LunarIconButton(onClick = onAgain, modifier = Modifier.size(btn)) {
            Icon(NovaIcons.Refresh, "رد تاني", modifier = Modifier.size(18.dp), tint = Lunar.colors.textMuted)
        }
        LunarIconButton(onClick = { FileActions.copy(ctx, text) }, modifier = Modifier.size(btn)) {
            Icon(NovaIcons.Copy, "انسخ", modifier = Modifier.size(18.dp), tint = Lunar.colors.textMuted)
        }
        LunarIconButton(onClick = { FileActions.shareText(ctx, text) }, modifier = Modifier.size(btn)) {
            Icon(NovaIcons.Share, "شارك", modifier = Modifier.size(18.dp), tint = Lunar.colors.textMuted)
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
        val u = url.toUri()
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
        Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(Lunar.shapes.card)
            .background(Lunar.colors.panel).border(0.8.dp, Lunar.colors.rim, Lunar.shapes.card)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(Lunar.shapes.small).background(Lunar.colors.panelTop),
                contentAlignment = Alignment.Center,
            ) { Text(if (v.n > 0) v.n.toString() else "▶", style = Lunar.type.heading, color = Lunar.colors.text) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, style = Lunar.type.body, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (excluded) Lunar.colors.textMuted else Lunar.colors.text)
                Text(listOf(v.channel, v.length).filter { it.isNotBlank() }.joinToString(" · "),
                    style = Lunar.type.label, color = Lunar.colors.textMuted)
                if (v.why.isNotBlank() && !excluded) Text(v.why, style = Lunar.type.bodySmall, color = Lunar.colors.accent, modifier = Modifier.padding(top = 2.dp))
            }
            LunarIconButton(onClick = { FileActions.shareText(ctx, v.title + "\n" + v.url) }) { Icon(NovaIcons.Share, "شارك", modifier = Modifier.size(20.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (excluded) {
                Text("اتستبعد — مش هيتقترح تاني", style = Lunar.type.label, color = Lunar.colors.textMuted,
                    modifier = Modifier.weight(1f).padding(start = 4.dp))
            } else {
                LunarButton(onClick = { FileActions.openLink(ctx, v.url) }, modifier = Modifier.weight(1f)) { Text("فتح") }
                if (onExclude != null) LunarButton(kind = ButtonKind.Quiet, onClick = { asking = true }, modifier = Modifier.weight(1f)) { Text("استبعاد") }
            }
        }
    }
    if (asking && onExclude != null) {
        var reason by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
        var wholeChannel by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        LunarDialog(
            onDismissRequest = { asking = false },
            title = { Text("ليه مش عايزه؟") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(v.title, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted, maxLines = 2)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EXCLUDE_REASONS.forEach { r ->
                            LunarChip(selected = reason == r, onClick = { reason = if (reason == r) "" else r }, label = { Text(r) })
                        }
                    }
                    LunarField(value = reason, onValueChange = { reason = it.take(300) },
                        placeholder = { Text("أو اكتب السبب…") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                    if (v.channel.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { wholeChannel = !wholeChannel }) {
                        LunarCheck(checked = wholeChannel, onCheckedChange = { wholeChannel = it })
                        Text("ومتقترحش من «${v.channel}» تاني", style = Lunar.type.bodyMid)
                    }
                }
            },
            confirmButton = { LunarButton(onClick = { asking = false; excluded = true; onExclude(v, reason.trim(), wholeChannel) }) { Text("استبعد") } },
            dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { asking = false }) { Text("إلغاء") } },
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
    LunarDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(NovaIcons.Shield, null) },
        title = { Text(if (active) "الوضع الحازم شغال" else "الوضع الحازم") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (active) "فاضل ${S.leftMs(ctx) / 60000 + 1} دقيقة. تقدر تزوّد الوقت، بس مينفعش تقلّله أو تلغيه."
                    else "الموبايل هيتقفل زي قفل الصلاة، ومش هيشتغل غير المكالمات والواتساب والتليجرام والقرآن وHonor Docs (والمسموح تغيّره من موديول الوضع الحازم). مينفعش يتلغي قبل ما الوقت يخلص.",
                    style = Lunar.type.bodyMid, color = Lunar.colors.textMuted,
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    S.PRESETS.forEach { (m, label) ->
                        LunarChip(selected = custom.isBlank() && minutes == m, onClick = { minutes = m; custom = "" }, label = { Text(label) })
                    }
                }
                LunarField(
                    value = custom, onValueChange = { custom = it.filter(Char::isDigit).take(3) },
                    label = { Text("أو عدد دقايق") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            LunarButton(onClick = { S.start(ctx, chosen); onDismiss() }) { Text((if (active) "زوّد " else "ابدأ ") + S.label(chosen)) }
        },
        dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = onDismiss) { Text("إلغاء") } },
    )
}


/** One tap instead of typing: a tool run directly ([tool]), or a message to Nova ([ask]). */
data class QuickAction(val id: String, val emoji: String, val label: String, val tool: String? = null, val ask: String? = null, val command: String? = null)

val QUICK_ACTIONS = listOf(
    QuickAction("strict", "🔒", "الوضع الحازم"),
    QuickAction("watch", "🎬", "أتفرج على إيه", tool = "watch_suggestions"),
    QuickAction("update", "⬇️", "شوف فيه تحديث لنوفا", command = "/update"),
    QuickAction("telegram", "🛡️", "حماية تليجرام", command = "/telegram"),
    QuickAction("health", "💚", "الصحة (الأكل والنوم)", command = "/health"),
)
