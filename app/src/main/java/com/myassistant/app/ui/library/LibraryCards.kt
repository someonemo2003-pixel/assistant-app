package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.myassistant.app.library.DocKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val folderIcons = listOf(NovaIcons.Folder, NovaIcons.Book, NovaIcons.Moon, NovaIcons.Journal, NovaIcons.Spark, NovaIcons.Dawn)
internal val folderIconNames = listOf("فولدر", "كتاب", "قمر", "دفتر", "نجمة", "شروق")
internal val folderTones = with(Lunar.colors) { listOf(silver, success, nova, danger, text) }
internal val toneNames = listOf("فضي", "أخضر", "بنفسجي", "وردي", "لؤلؤي")

internal fun libraryDate(ms: Long, withTime: Boolean = false): String =
    if (ms <= 0L) "" else Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(
        DateTimeFormatter.ofPattern(if (withTime) "d MMM، h:mm a" else "d MMM yyyy", Locale.forLanguageTag("ar-EG"))
    )

internal fun librarySize(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    bytes > 0 -> "$bytes B"
    else -> ""
}

@Composable
internal fun LibraryCard(
    item: LibraryItem, pending: Boolean, grid: Boolean, open: () -> Unit, more: () -> Unit,
    hit: SearchHit? = null, showPath: Boolean = false,
) {
    val folder = item.kind == DocKind.FOLDER
    val tone = folderTones.getOrNull(item.color ?: 0) ?: Lunar.colors.silver
    val title = item.title.ifBlank { item.name }
    val glyph = if (folder) folderIcons.getOrNull(item.icon ?: 0) ?: NovaIcons.Folder else NovaIcons.Document
    val details = remember(item.modified, item.size, item.kind, item.name, item.count) {
        if (folder) item.count?.let { "عدد الملفات $it" } ?: "فولدر"
        else listOf(item.name.substringAfterLast('.', "").uppercase(Locale.ROOT).take(10),
            librarySize(item.size), libraryDate(item.modified)).filter { it.isNotBlank() }.joinToString("  ·  ")
    }
    LunarCard(onClick = if (pending) null else open,
        color = if (folder) lerp(Lunar.colors.navy, tone, .18f) else null) {
        Column(Modifier.padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(glyph, if (folder) "فولدر" else "ملف", Modifier.size(if (folder) 30.dp else 21.dp),
                    if (folder) tone else Lunar.colors.textMuted)
                Spacer(Modifier.width(8.dp))
                if (!grid) Text(title, Modifier.weight(1f), style = Lunar.type.headingSmall,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, literal = true)
                else Spacer(Modifier.weight(1f))
                LibraryIcon(NovaIcons.More, "اختيارات $title", more, !pending)
            }
            if (grid) Text(title, style = Lunar.type.headingSmall, maxLines = 3, overflow = TextOverflow.Ellipsis, literal = true)
            if (item.pinned || item.favourite) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.pinned) Icon(NovaIcons.Pinned, "مثبّت", Modifier.size(17.dp), Lunar.colors.success)
                if (item.favourite) Icon(NovaIcons.Star, "في المفضلة", Modifier.size(17.dp), Lunar.colors.nova)
            }
            if (hit != null && hit.snippet.isNotBlank()) {
                val snippet = remember(hit) {
                    buildAnnotatedString {
                        append(hit.snippet)
                        for (span in hit.hits) if (span.start >= 0 && span.end in (span.start + 1)..length)
                            addStyle(SpanStyle(background = Lunar.colors.successDeep, color = Lunar.colors.success,
                                fontWeight = FontWeight.Bold), span.start, span.end)
                    }
                }
                Text(snippet, style = Lunar.type.bodySmall, overflow = TextOverflow.Ellipsis, maxLines = 4, literal = true)
            } else if (!item.preview.isNullOrBlank()) {
                Text(item.preview, style = Lunar.type.bodySmall, color = Lunar.colors.textMuted,
                    maxLines = if (grid) 3 else 2, overflow = TextOverflow.Ellipsis, literal = true)
            }
            if (showPath && item.folder.isNotBlank()) Text(item.folder, style = Lunar.type.label, color = Lunar.colors.success,
                maxLines = 2, overflow = TextOverflow.Ellipsis, literal = true)
            if (item.tags.isNotEmpty()) Text(item.tags.joinToString("  ") { "#$it" },
                color = Lunar.colors.nova, style = Lunar.type.label, maxLines = 2, overflow = TextOverflow.Ellipsis, literal = true)
            if (details.isNotEmpty()) Text(details, style = Lunar.type.micro, color = Lunar.colors.textMuted, literal = true)
            item.progress?.let { amount ->
                Text("قريت ${(amount.coerceIn(0f, 1f) * 100).toInt()}٪", style = Lunar.type.label, color = Lunar.colors.success)
                LibraryProgress { amount }
            }
            if (pending) LibraryBusy("لحظة…")
        }
    }
}
