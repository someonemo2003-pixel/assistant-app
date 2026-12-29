package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.myassistant.app.library.DocKind
import com.myassistant.app.library.LibraryProblem

internal val sortNames = listOf("الاسم", "الأحدث", "الأقدم", "الحجم")
internal val filterNames = listOf("الكل", "المثبّت", "المفضلة", "لسه بقرأه")

@Composable
internal fun LibraryHome(
    state: LibraryUiState, actions: LibraryActions, grid: LazyGridState,
    show: (LibraryPanel) -> Unit,
) {
    val folder = state.folder
    val search = state.search
    val filtered = state.tag != null || state.filter != LibraryFilter.ALL
    val extras = folder.key.isEmpty() && !folder.showingHidden && !filtered
    val tiles = state.layout == LibraryLayout.GRID && !search.active
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
        LibrarySearch(search.query, actions::search, "دوّر في كل الملفات", Modifier.padding(horizontal = 14.dp))
        LazyVerticalGrid(
            columns = if (tiles) GridCells.Adaptive(if (density.fontScale > 1.22f) 225.dp else 148.dp) else GridCells.Fixed(1),
            state = grid, modifier = Modifier.weight(1f), contentPadding = PaddingValues(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (search.active) {
                item(span = full, key = "results") {
                    Column {
                        SectionHeading("نتائج البحث · ${search.results.size}")
                        if (search.running) LibraryBusy("بندوّر…")
                        if (search.unread > 0) Text("لسه ${search.unread} ملف بيتجهزوا للبحث", style = Lunar.type.bodySmall)
                        if (!search.running && search.results.isEmpty()) QuietWater("ملقيناش الكلمة دي. جرّب كلمة تانية.")
                    }
                }
                items(search.results, key = { "hit:${it.offset}:${it.item.key}" }) { hit ->
                    LibraryCard(hit.item, hit.item.key in state.pending, false, {
                        focus.clearFocus()
                        when (hit.item.kind) {
                            DocKind.FOLDER -> actions.openFolder(hit.item.key)
                            DocKind.OTHER -> actions.openOutside(hit.item.key)
                            else -> actions.open(hit.item.key, hit.offset)
                        }
                    }, { show(LibraryPanel.Item(hit.item)) }, hit, true)
                }
                return@LazyVerticalGrid
            }
            item(key = "location", span = full) {
                Column {
                    LibraryTrail(state, actions)
                    if (state.place?.writable == false)
                        LibraryNotice(problemText(LibraryProblem.READ_ONLY), "اختار مكان تاني") { actions.choosePlace(false) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        LibraryButton(filterNames[state.filter.ordinal], { show(LibraryPanel.Filter) },
                            Modifier.weight(1f), NovaIcons.Filters, ButtonKind.Quiet)
                        LibraryIcon(if (tiles) NovaIcons.Contents else NovaIcons.Tiles, if (tiles) "عرض قايمة" else "عرض شبكة",
                            { actions.setLayout(if (tiles) LibraryLayout.LIST else LibraryLayout.GRID) })
                        LibraryIcon(NovaIcons.Refresh, "تحديث", actions::refresh, !folder.loading)
                    }
                    if (filtered) LibraryButton(listOfNotNull(state.tag, "إلغاء الفلتر").joinToString(" · "),
                        { actions.setTag(null); actions.setFilter(LibraryFilter.ALL) }, icon = NovaIcons.Close, kind = ButtonKind.Ghost)
                    if (folder.showingHidden || folder.hidden > 0) LibraryButton(
                        if (folder.showingHidden) "ارجع للملفات الظاهرة" else "المخفي (${folder.hidden})",
                        { actions.showHidden(!folder.showingHidden) }, kind = ButtonKind.Ghost)
                }
            }
            if (folder.loading) item(key = "loading", span = full) { LibraryBusy("بنجهّز الملفات…") }
            folder.problem?.let { problem ->
                item(key = "error", span = full) {
                    if (problem == LibraryProblem.NO_ACCESS) LibraryNotice(problemText(problem), "اختار تاني") { actions.choosePlace(false) }
                    else LibraryNotice(problemText(problem), "جرّب تاني", actions::refresh)
                }
                return@LazyVerticalGrid
            }
            fun group(id: String, name: String, entries: List<LibraryItem>, wide: Boolean = false) {
                if (entries.isEmpty()) return
                item(key = id, span = full) { SectionHeading(name) }
                items(entries, key = { "$id:${it.key}" }, span = if (wide) { _ -> GridItemSpan(maxLineSpan) } else null,
                    contentType = { it.kind == DocKind.FOLDER }) { file ->
                    LibraryCard(file, file.key in state.pending, tiles && !wide, {
                        focus.clearFocus()
                        when {
                            folder.showingHidden -> show(LibraryPanel.Item(file))
                            file.kind == DocKind.FOLDER -> actions.openFolder(file.key)
                            file.kind == DocKind.OTHER -> actions.openOutside(file.key)
                            else -> actions.open(file.key)
                        }
                    }, { show(LibraryPanel.Item(file)) }, showPath = wide)
                }
            }
            group("folders", "الفولدرات", folder.folders)
            if (extras) {
                group("continue", "كمّل قراءة", state.reading, true)
                group("recent", "آخر الملفات", state.recent, true)
            }
            group("files", "الملفات", folder.files)
            if (!folder.loading && folder.files.isEmpty() && folder.folders.isEmpty() &&
                (!extras || state.recent.isEmpty() && state.reading.isEmpty())) {
                item(key = "empty", span = full) {
                    QuietWater(when {
                        filtered -> "مفيش حاجة بالاختيارات دي."
                        folder.showingHidden -> "مفيش ملفات مخفية."
                        state.place?.writable == true -> "الفولدر فاضي. ابدأ بإضافة ملفاتك."
                        else -> "الفولدر فاضي."
                    })
                }
            }
        }
    }
}

@Composable
private fun LibraryTrail(state: LibraryUiState, actions: LibraryActions) {
    val trail = state.folder.trail
    val scroll = rememberScrollState()
    LaunchedEffect(trail, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        if (trail.none { it.key.isEmpty() }) LibraryButton(state.place?.name.orEmpty().ifBlank { "مكتبتي" },
            { actions.openFolder("") }, icon = NovaIcons.Folder, kind = ButtonKind.Ghost)
        for (part in trail) {
            if (part.key.isNotEmpty()) Text("/", color = Lunar.colors.textMuted)
            LibraryButton(part.name.ifBlank { "مكتبتي" }, { actions.openFolder(part.key) }, kind = ButtonKind.Ghost)
        }
    }
}

@Composable
internal fun LibrarySearch(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    LunarField(value, change, modifier.fillMaxWidth().semantics { contentDescription = hint },
        singleLine = true, placeholder = { Text(hint, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        leadingIcon = { Icon(NovaIcons.Search, null) },
        trailingIcon = if (value.isNotEmpty()) { { LibraryIcon(NovaIcons.Close, "امسح البحث", { change("") }) } } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
}
