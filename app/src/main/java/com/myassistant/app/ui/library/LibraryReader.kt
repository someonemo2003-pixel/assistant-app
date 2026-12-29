package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.myassistant.app.ui.universe.UniverseSettings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.*
import com.myassistant.app.library.Mark
import com.myassistant.app.library.MarkKind

private enum class ReadingPanel { CONTENTS, MARKS, STYLE, MORE, RELOAD }

@Composable
internal fun LibraryReader(reader: ReaderState, actions: LibraryActions, back: () -> Unit) {
    val scroller = remember(reader.key) { ReaderScroller() }
    var panel by remember(reader.key) { mutableStateOf<ReadingPanel?>(null) }
    var mark by remember(reader.key) { mutableStateOf<MarkEntry?>(null) }
    val close = { panel = null }
    val editingMark: (Mark) -> Unit = { mark = MarkEntry(it.kind, it.quote, it.at, it); close() }
    val active = !reader.loading && reader.problem == null
    val focus = active && reader.focus && reader.find == null && reader.placing == null && !reader.changedOutside
    val find = reader.find
    val hit = find?.hits?.getOrNull(find.current)
    LaunchedEffect(find?.query, hit, active) {
        if (active && hit != null) scroller.jumpTo(hit.start)
    }
    val compact = LocalConfiguration.current.screenHeightDp < 460
    val calm = UniverseSettings.calm
    val entry = remember(reader.key) { Animatable(if (calm) 1f else 0f) }
    LaunchedEffect(calm, active) {
        if (calm) entry.snapTo(1f)
        else if (active) entry.animateTo(1f, tween(160))
    }
    Column(Modifier.fillMaxSize().background(Lunar.colors.obsidian).navigationBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (focus) {
            Row(Modifier.statusBarsPadding().fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                LibraryIcon(NovaIcons.Focus, "إظهار أدوات القراءة", { actions.setFocus(false) })
            }
        } else if (find != null && active) {
            FindBar(find, actions)
        } else {
            LibraryBar(reader.title, back) {
                if (active) LibraryIcon(NovaIcons.More, "اختيارات القراءة", { panel = ReadingPanel.MORE })
            }
        }
        if (reader.loading) {
            Box(Modifier.padding(20.dp)) { LibraryBusy("بنفتح الملف…") }
            return@Column
        }
        if (reader.problem != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                LibraryNotice(problemText(reader.problem), "جرّب تاني", actions::reloadReader)
                Option("افتح بتطبيق تاني") { actions.openOutside(reader.key) }
            }
            return@Column
        }
        if (reader.changedOutside || reader.placing != null) {
            Row(Modifier.fillMaxWidth().background(Lunar.colors.panelHigh).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (reader.changedOutside) {
                    Text("الملف اتغيّر من برّه", Modifier.weight(1f), style = Lunar.type.label)
                    LibraryButton("تحديث", { panel = ReadingPanel.RELOAD }, kind = ButtonKind.Ghost)
                } else {
                    Text("حدّد النص الجديد للعلامة", Modifier.weight(1f), style = Lunar.type.label)
                    LibraryButton("إلغاء", { actions.placeMark(null) }, kind = ButtonKind.Ghost)
                }
            }
        }
        // Offset changes every line. Only publish coarse steps to accessibility.
        val step = remember(scroller) { derivedStateOf { (scroller.progress * 20).toInt().coerceIn(0, 20) } }
        Box(Modifier.semantics {
            contentDescription = "تقدّم القراءة"
            progressBarRangeInfo = ProgressBarRangeInfo(step.value / 20f, 0f..1f)
        }) { LibraryProgress { scroller.progress } }
        if (reader.sections.isEmpty()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { QuietWater("الملف ده فاضي.") }
        } else {
            LibraryReaderBody(reader, libraryLook, scroller,
                onSelection = { wish, span, words ->
                    if (!reader.changedOutside) {
                        when (wish) {
                            MarkWish.PLACE -> reader.placing?.let { actions.addMark(it.kind, span, it.note, it.color) }
                            MarkWish.BOOKMARK -> actions.addMark(MarkKind.BOOKMARK, span)
                            MarkWish.HIGHLIGHT -> mark = MarkEntry(MarkKind.HIGHLIGHT, words, span)
                            MarkWish.NOTE -> mark = MarkEntry(MarkKind.NOTE, words, span)
                        }
                    } else panel = ReadingPanel.RELOAD
                },
                onMark = editingMark,
                onTap = { if (focus) actions.setFocus(false) },
                onReadAt = actions::readAt,
                modifier = Modifier.weight(1f).widthIn(max = 740.dp).fillMaxWidth().graphicsLayer {
                    alpha = entry.value
                    translationY = 6.dp.toPx() * (1f - entry.value)
                },
                header = {
                    Column(Modifier.padding(bottom = 12.dp)) {
                        if (reader.outline.firstOrNull()?.title != reader.title)
                            Text(reader.title, style = Lunar.type.title, literal = true)
                        Text(listOf(reader.folder, "${reader.words} كلمة").filter { it.isNotBlank() }.joinToString("  ·  "),
                            color = Lunar.colors.textMuted, style = Lunar.type.label, literal = true)
                    }
                })
        }
        if (!focus && find == null && !compact && reader.placing == null) {
            Row(Modifier.widthIn(max = 540.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                if (reader.outline.isNotEmpty()) LibraryIcon(NovaIcons.Contents, "الفهرس", { panel = ReadingPanel.CONTENTS })
                LibraryIcon(NovaIcons.Search, "بحث في الملف", { actions.find("") })
                LibraryIcon(NovaIcons.Bookmark, "العلامات والتعليقات", { panel = ReadingPanel.MARKS },
                    filled = reader.loose.isNotEmpty())
                LibraryIcon(NovaIcons.Filters, "الخط والمسافات", { panel = ReadingPanel.STYLE })
                LibraryIcon(NovaIcons.Focus, "وضع التركيز", { actions.setFocus(true) })
                if (reader.editable && !reader.changedOutside) LibraryIcon(NovaIcons.Edit, "تعديل", actions::edit, filled = true)
            }
        }
    }
    if (!active) return
    when (panel) {
        ReadingPanel.CONTENTS -> LibraryContents(reader, scroller, close)
        ReadingPanel.MARKS -> LibraryMarks(reader, scroller, editingMark, close)
        ReadingPanel.STYLE -> ReadingPreferences(reader.style, actions::setReaderStyle, close)
        ReadingPanel.MORE -> LibraryForm(reader.title, close) {
            if (reader.editable && !reader.changedOutside)
                LibraryButton("تعديل", { close(); actions.edit() }, Modifier.fillMaxWidth(), NovaIcons.Edit)
            Option(if (reader.favourite) "شيل من المفضلة" else "ضيف للمفضلة") {
                actions.setFavourite(reader.key, !reader.favourite); close()
            }
            if (reader.outline.isNotEmpty()) Option("الفهرس") { panel = ReadingPanel.CONTENTS }
            Option("بحث في الملف") { close(); actions.find("") }
            Option("العلامات والتعليقات (${reader.marks.size + reader.loose.size})") { panel = ReadingPanel.MARKS }
            Option("الخط والمسافات") { panel = ReadingPanel.STYLE }
            Option("وضع التركيز", enabled = !reader.changedOutside && reader.placing == null) { close(); actions.setFocus(true) }
            Option("افتح بتطبيق تاني") { close(); actions.openOutside(reader.key) }
        }
        ReadingPanel.RELOAD -> LibraryForm("الملف اتغيّر من برّه", close) {
            Text("افتح النسخة الجديدة عشان تقدر تضيف علامات أو تعدّل النص.")
            LibraryButton("افتح النسخة الجديدة", { close(); actions.reloadReader() }, Modifier.fillMaxWidth())
            Option("كمّل قراءة", click = close)
        }
        null -> Unit
    }
    mark?.let { LibraryMarkForm(it, actions) { mark = null } }
}

@Composable
private fun FindBar(find: FindState, actions: LibraryActions) {
    val total = find.hits.size
    val wide = LocalConfiguration.current.screenWidthDp >= 560
    val count = when {
        total == 0 -> "مفيش نتائج"
        find.current !in find.hits.indices -> "$total نتيجة"
        else -> "${find.current + 1} من $total"
    }
    val steps: @Composable RowScope.() -> Unit = {
        Text(count, Modifier.widthIn(max = 140.dp).padding(horizontal = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, style = Lunar.type.label)
        LibraryIcon(NovaIcons.ChevronUp, "النتيجة السابقة", { actions.findStep(false) }, total > 1)
        LibraryIcon(NovaIcons.ChevronDown, "النتيجة التالية", { actions.findStep(true) }, total > 1)
    }
    Column(Modifier.statusBarsPadding().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LibraryIcon(NovaIcons.Back, "اقفل البحث", { actions.find(null) })
            LibrarySearch(find.query, actions::find, "دوّر في الملف", Modifier.weight(1f))
            if (wide && find.query.isNotEmpty()) steps()
        }
        if (!wide && find.query.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center, content = steps)
    }
}
