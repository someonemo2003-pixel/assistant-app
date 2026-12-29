package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*

@Composable
internal fun LibraryContents(
    reader: ReaderState, scroller: ReaderScroller, dismiss: () -> Unit,
) {
    val index = remember(reader.outline) { reader.outline.indexOfLast { it.offset <= scroller.offset } }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = (index - 2).coerceAtLeast(0))
    LibrarySheet(dismiss) {
        LazyColumn(Modifier.fillMaxWidth(), state = scroll, contentPadding = PaddingValues(16.dp)) {
            item { LibrarySheetTitle("فهرس الملف", dismiss) }
            itemsIndexed(reader.outline, key = { _, entry -> entry.offset }) { i, entry ->
                Row(Modifier.fillMaxWidth().clip(Lunar.shapes.small)
                    .background(if (i == index) Lunar.colors.panelHigh else Lunar.colors.navy)
                    .clickable(role = Role.Button) { dismiss(); scroller.jumpTo(entry.offset) }
                    .heightIn(min = 48.dp).semantics { selected = i == index }
                    .padding(start = (10 + (entry.level - 1).coerceIn(0, 5) * 10).dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (i == index) Icon(NovaIcons.Book, "مكان القراءة", Modifier.size(18.dp), Lunar.colors.success)
                    Text(entry.title, style = if (entry.level <= 2) Lunar.type.headingSmall else Lunar.type.bodySmall, literal = true)
                }
            }
        }
    }
}
