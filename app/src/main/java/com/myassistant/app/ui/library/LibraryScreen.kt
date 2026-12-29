package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import com.myassistant.app.ui.universe.UniverseSettings

/** The host owns navigation and data. Overlays here only hold unfinished UI choices. */
@Composable
internal fun LibraryScreen(
    state: LibraryUiState,
    actions: LibraryActions,
    editor: EditorController,
    onExit: () -> Unit,
) {
    val back = { if (!actions.back()) onExit() }
    BackHandler(onBack = back)
    // Keep each scroll position through a reader/editor round trip. Only a new result set starts at the top.
    val mainGrid = key(state.place?.path, state.folder.key, state.folder.showingHidden, state.sort, state.filter, state.tag) {
        rememberLazyGridState()
    }
    val searchGrid = key(state.search.query) { rememberLazyGridState() }
    var panel by remember(state.stage, state.place?.path, state.folder.key, state.reader?.key, state.editor != null) {
        mutableStateOf<LibraryPanel?>(null)
    }
    val home = state.stage == LibraryStage.READY
    val writable = state.place?.writable == true
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Box(Modifier.fillMaxSize().windowInsetsPadding(horizontal)) {
        if (home && state.editor != null) key(state.editor.key) {
            LibraryEditor(state.editor, actions, editor, state.reader?.style ?: ReaderStyle(), back)
        } else if (home && state.reader != null) key(state.reader.key) {
            LibraryReader(state.reader, actions, back)
        } else LibraryBrowser(state, actions, back, home, writable, mainGrid, searchGrid) { panel = it }
        val dismiss = { panel = null }
        when {
            home && state.import != null -> LibraryImportSheet(state.import, state, actions)
            home && state.removal != null -> LibraryRemoval(state.removal, actions, state.pending, writable)
            panel != null -> LibraryDialogs(panel!!, state, actions, { panel = it }, dismiss)
        }
    }
}

@Composable
private fun LibraryBrowser(
    state: LibraryUiState, actions: LibraryActions, back: () -> Unit,
    home: Boolean, writable: Boolean, mainGrid: LazyGridState, searchGrid: LazyGridState,
    show: (LibraryPanel) -> Unit,
) {
    val folder = state.folder
    val keyboard = WindowInsets.isImeVisible
    val compact = LocalConfiguration.current.screenHeightDp < 460
    val canAdd = home && writable && !folder.showingHidden && folder.problem == null && !folder.loading
    LunarPage(
        modifier = Modifier.imePadding(),
        topBar = {
            if (!home || !compact || !keyboard) LibraryBar("مكتبتي", back) {
                if (home) {
                    if (canAdd && compact) {
                        LibraryIcon(NovaIcons.Add, "إضافة ملفات", actions::pickFiles, filled = true)
                    }
                    LibraryIcon(NovaIcons.More, "اختيارات المكتبة", { show(LibraryPanel.Options) })
                }
            }
        },
        bottomBar = {
            if (canAdd && !keyboard && !compact) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Row(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LibraryButton("إضافة ملفات", actions::pickFiles, Modifier.weight(1f), NovaIcons.Add)
                        LibraryIcon(NovaIcons.Edit, "ملف جديد", { show(LibraryPanel.Name(NewEntry.MD)) }, filled = true)
                        LibraryIcon(NovaIcons.Folder, "فولدر جديد", { show(LibraryPanel.Name(NewEntry.FOLDER)) }, filled = true)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (home) {
                LibraryHome(state, actions, if (state.search.active) searchGrid else mainGrid, show)
            } else LibrarySetup(state, actions)
        }
    }
}

@Composable
internal fun LibraryBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    LunarTopBar(
        title = {
            Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = if (LocalDensity.current.fontScale > 1.2f) Lunar.type.headingSmall else Lunar.type.title, literal = true)
        },
        navigationIcon = { LibraryIcon(NovaIcons.Back, "رجوع", back) },
        actions = actions,
    )
}

@Composable
internal fun LibraryIcon(
    icon: ImageVector, label: String, click: () -> Unit, enabled: Boolean = true, filled: Boolean = false,
) {
    LibraryTouch(click, enabled = enabled, filled = filled) { Icon(icon, label) }
}

// Lunar's shared pressScale always springs. In calm mode retain its tokens and semantics without scaling.
@Composable
internal fun LibraryTouch(
    click: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, filled: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!UniverseSettings.calm) {
        LunarIconButton(click, modifier, size = 48.dp, enabled = enabled, filled = filled, content = content)
    } else {
        Box(modifier.size(48.dp).alpha(if (enabled) 1f else .5f).clip(Lunar.shapes.pill)
            .background(if (filled) Lunar.colors.panelHigh else Color.Transparent)
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled,
                role = Role.Button, onClick = click), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
internal fun LibraryButton(
    label: String, click: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, kind: ButtonKind = ButtonKind.Primary, enabled: Boolean = true,
) {
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, literal = true)
    }
    val padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    if (!UniverseSettings.calm) {
        LunarButton(click, modifier.heightIn(min = 48.dp), enabled = enabled, kind = kind,
            contentPadding = padding, content = content)
    } else {
        val surface = when (kind) {
            ButtonKind.Primary -> Modifier.background(Lunar.brush.moonstone)
            ButtonKind.Danger -> Modifier.background(Lunar.colors.dangerDeep)
            ButtonKind.Ghost -> Modifier
            else -> Modifier.background(Lunar.colors.panelHigh)
        }
        CompositionLocalProvider(LocalContentColor provides
            (if (kind == ButtonKind.Primary) Lunar.colors.onLight else Lunar.colors.text),
            LocalTextStyle provides Lunar.type.headingSmall) {
            Row(modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .5f)
                .clip(Lunar.shapes.small).then(surface)
                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled,
                    role = Role.Button, onClick = click).padding(padding),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                content = content)
        }
    }
}

@Composable
internal fun LibraryBusy(message: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!UniverseSettings.calm) LunarSpinner(size = 20.dp)
        Text(message, color = Lunar.colors.textMuted, style = Lunar.type.bodySmall)
    }
}

@Composable
internal fun LibraryNotice(message: String, action: String? = null, click: () -> Unit = {}) {
    LunarCard(tone = CardTone.Raised) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Lunar.type.bodyMid)
            if (action != null) LibraryButton(action, click, kind = ButtonKind.Quiet)
        }
    }
}

/** Keep document progress in the draw phase. No repeating transition behind a determinate line. */
@Composable
internal fun LibraryProgress(progress: () -> Float) {
    val track = Lunar.colors.dusk
    val color = Lunar.colors.success
    Spacer(Modifier.fillMaxWidth().height(4.dp).clip(Lunar.shapes.pill)
        .drawBehind {
            drawRect(track)
            val w = size.width * progress().coerceIn(0f, 1f)
            drawRect(color, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f, 0f), Size(w, size.height))
        })
}
