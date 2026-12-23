package com.myassistant.app.ui.chat.universe

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.universe.MoonMood
import com.myassistant.app.ui.universe.UniverseScene
import com.myassistant.app.ui.universe.occupies
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalWindowInfo
import com.myassistant.app.ui.universe.LiveSkyPreview
import kotlinx.coroutines.launch
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myassistant.app.core.Role

/**
 * The Pocket Universe chat. The living sky, the moon and the Voyager are drawn by the scene behind every screen
 * (AppRoot); this screen lays the chat over them and tells the scene what it occupies, so the moon floats only in
 * free sky.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ChatScreen(vm: AppViewModel) {
    val configs by vm.providerStore.configs.collectAsState()
    val keysVersion by vm.providerStore.keysVersion.collectAsState()
    val readyCount = remember(configs, keysVersion) {
        configs.count { it.enabled && vm.providerStore.hasKey(it.id) }
    }

    var input by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(vm.draft) { vm.draft?.let { input = it; vm.draft = null } }
    val listen by vm.listener.state.collectAsState()
    val speaking by vm.speaker.speaking.collectAsState()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) vm.startListening() else vm.notice = "محتاج صلاحية الميكروفون عشان أسمعك." }
    val onMic: () -> Unit = {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            vm.startListening()
        } else {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(vm.listenRequest) { if (vm.listenRequest > 0) onMic() }
    LaunchedEffect(listen.error) { listen.error?.let { vm.notice = it } }
    val rows by remember {
        androidx.compose.runtime.derivedStateOf {
            val visible = vm.messages.filter {
                (it.role != Role.ASSISTANT || it.text.isNotBlank()) &&
                    !(it.role == Role.TOOL && vm.tools[it.toolName.orEmpty()]?.background == true)
            }.asReversed()
            val out = ArrayList<MutableList<com.myassistant.app.core.ChatMessage>>()
            for (m in visible) {
                val lastGroup = out.lastOrNull()
                if (m.role == Role.TOOL && lastGroup != null && lastGroup.first().role == Role.TOOL) lastGroup += m
                else out += mutableListOf(m)
            }
            out.map { it.toList() }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.messages.lastOrNull()?.id, vm.busy, vm.error, vm.confirmRequest) { listState.animateScrollToItem(0) }
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 15 && info.totalItemsCount > 0
        }.collect { nearTop -> if (nearTop && vm.hasOlder) vm.loadOlder() }
    }

    var sendFlashKey by remember { mutableIntStateOf(0) }
    var pickerOpen by remember { mutableStateOf(false) }
    var navOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.modelPickerRequest) { if (vm.modelPickerRequest) { pickerOpen = true; vm.modelPickerRequest = false } }
    if (pickerOpen) ModelPicker(vm, configs.filter { it.enabled && vm.providerStore.hasKey(it.id) }) { pickerOpen = false }

    if (navOpen) CompassSheet(vm, { navOpen = false }, { pickerOpen = true })

    val empty = vm.messages.isEmpty() && vm.error == null && vm.confirmRequest == null && !vm.busy
    val voice = listen.listening || speaking
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val screenHeight = with(density) { window.height.toDp() }
    val ime = WindowInsets.ime
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 || input.isNotEmpty() } }
    val threshold = with(density) { 48.dp.roundToPx() }
    val browsing by remember(listState, threshold) { derivedStateOf {
        listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > threshold
    } }
    var folded by rememberSaveable { mutableStateOf(false) }
    // Folding can make a short conversation fit and clamp its offset to zero. That is
    // not a scroll back to the latest message. Keep it folded until explicitly expanded.
    var readingFold by rememberSaveable { mutableStateOf(false) }
    val returnedToLatest by remember(listState) { derivedStateOf {
        !listState.isScrollInProgress && !listState.canScrollBackward && listState.canScrollForward
    } }
    LaunchedEffect(browsing, returnedToLatest, empty) {
        if (empty || returnedToLatest) readingFold = false
        else if (browsing) readingFold = true
    }
    val scope = rememberCoroutineScope()
    val autoFold = typing || screenHeight < 510.dp || vm.confirmRequest != null ||
        vm.replyTo != null || vm.attachments.isNotEmpty()
    val compact = autoFold || folded || readingFold
    LaunchedEffect(empty, voice, compact) {
        UniverseScene.reading = compact
        UniverseScene.setChatMood(when {
            compact -> MoonMood.Compact
            voice -> MoonMood.Voice
            empty -> MoonMood.Hero
            else -> MoonMood.Companion
        })
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { UniverseScene.reading = false } }

    // During voice mode the conversation steps back so the moon can take centre stage (it stays there, readable on return).
    val listAlpha by animateFloatAsState(if (voice && vm.confirmRequest == null && vm.error == null) 0.48f else 1f, tween(420), label = "listAlpha")

    LunarPage(
        topBar = {
            val sChat by vm.settings.sessionChat.collectAsState()
            val dChat by vm.settings.chatBrain.collectAsState()
            Column {
                UniverseTopBar(
                    model = configs.firstOrNull { it.id == sChat.ifEmpty { dChat } }?.name ?: "Nova",
                    noKey = readyCount == 0,
                    compact = compact,
                    canToggle = !autoFold && !browsing,
                    onToggle = { folded = !compact; readingFold = false },
                    onMemory = { vm.screen = Screen.Memory },
                    onModel = {
                        if (readyCount == 0) { vm.setupSection = "providers"; vm.screen = Screen.Settings }
                        else pickerOpen = true
                    },
                    onMenu = { navOpen = true },
                )
                // Leave room for the interactive moon even when the conversation fills the screen.
                androidx.compose.animation.AnimatedVisibility(
                    visible = !compact && !empty,
                    enter = androidx.compose.animation.expandVertically(tween(260)),
                    exit = androidx.compose.animation.shrinkVertically(tween(180)),
                ) {
                    Spacer(Modifier.height(minOf(220.dp, screenHeight * (if (voice) .28f else .21f))))
                }
            }
        },
        bottomBar = {
            Column(Modifier.occupies("composer")) {
                // Measure the editor first so attachments or long notices can scroll independently.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    vm.notice?.let { n ->
                        Text(
                            n, style = Lunar.type.label, color = Lunar.colors.success,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                    SlashSuggestions(input) { cmd -> input = ""; vm.runCommand(cmd) }
                    PendingFiles(vm.attachments) { vm.attachments.remove(it) }
                    vm.replyTo?.let { r -> ReplyBar(vm.quoteOf(r)) { vm.replyTo = null } }
                    ModeBadge(vm)
                    VoiceStage(
                        listening = listen.listening,
                        partial = listen.partial,
                        speaking = speaking,
                        voiceMode = vm.voiceMode,
                        onStop = { vm.stopVoice() },
                    )
                }
                InputBar(
                    value = input,
                    focus = focus,
                    onValueChange = { input = it },
                    busy = vm.busy,
                    listening = listen.listening,
                    speaking = speaking,
                    onSend = { val wasBusy = vm.busy; vm.send(input); if (!wasBusy) { input = ""; sendFlashKey++ } },
                    hasFiles = vm.attachments.isNotEmpty(),
                    sendFlashKey = sendFlashKey,
                    onStop = { vm.stop() },
                    onMic = { if (listen.listening || speaking) vm.stopVoice() else onMic() },
                    vm = vm,
                )
            }
        },
    ) { padding ->
        if (empty) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.BottomCenter) {
                FirstLight(
                    needsKey = readyCount == 0,
                    openSettings = { vm.setupSection = "providers"; vm.screen = Screen.Settings },
                    drafting = typing,
                    onDraft = { input = it; focus.requestFocus() },
                )
            }
        } else {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .fillMaxSize().padding(top = padding.calculateTopPadding())
                    .graphicsLayer { alpha = listAlpha; compositingStrategy = CompositingStrategy.Offscreen },
                contentPadding = PaddingValues(
                    start = 18.dp, end = 18.dp,
                    top = 14.dp,
                    bottom = padding.calculateBottomPadding() + 14.dp,
                ),
                // A short chat sits just above the composer, leaving the sky above it open for the moon.
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
            ) {
                vm.confirmRequest?.let { req -> item(key = "confirm") { Box(Modifier.occupies("confirm")) { ConfirmCard(req.text) { req.answer(it) } } } }
                vm.error?.let { err -> item(key = "error") { Box(Modifier.occupies("error")) { ErrorCard(err) } } }
                if (vm.busy && vm.streaming.isNotBlank()) item(key = "stream") { Box(Modifier.occupies("stream")) { NovaText(vm.streaming) } }
                else if (vm.busy) item(key = "typing") { Box(Modifier.occupies("typing")) { WorkingLine() } }
                items(rows, key = { it.first().id }) { group ->
                    val msg = group.first()
                    val boundsKey = "m-" + msg.id
                    Box(Modifier.fillMaxWidth().animateItem(
                        fadeInSpec = tween(320),
                        placementSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.85f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                            visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold,
                        ),
                    )) {
                    when (msg.role) {
                        Role.USER -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val files = com.myassistant.app.core.Attachments.filesOf(msg)
                            if (files.isNotEmpty()) Box(Modifier.occupies("files-" + msg.id)) { SentFiles(files) }
                            val shown = msg.raw[com.myassistant.app.core.SHOWN_KEY] ?: msg.text
                            if (shown.isNotBlank()) {
                                var menu by remember { mutableStateOf(false) }
                                Box(Modifier.fillMaxWidth().combinedClickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                                    onClick = {}, onLongClick = { if (!vm.busy) menu = true },
                                )) {
                                    UserPanel(shown, Modifier.occupies(boundsKey), at = msg.createdAt, quote = com.myassistant.app.core.ReplyQuote.parse(msg.raw[com.myassistant.app.core.REPLY_KEY]))
                                    LunarMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        LunarMenuItem(text = { Text("عدّل وابعت تاني") }, leadingIcon = { Icon(NovaIcons.Edit, null) },
                                            onClick = { menu = false; vm.editMessage(msg) })
                                        LunarMenuItem(text = { Text("انسخ") }, leadingIcon = { Icon(NovaIcons.Copy, null) },
                                            onClick = { menu = false; FileActions.copy(context, shown) })
                                        LunarMenuItem(text = { Text("رد") }, leadingIcon = { Icon(NovaIcons.Reply, null) },
                                            onClick = { menu = false; vm.reply(msg) })
                                    }
                                }
                            }
                        }
                        Role.ASSISTANT -> Column(Modifier.occupies(boundsKey), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val (words, videos) = splitVideos(msg.text)
                            if (words.isNotBlank()) NovaText(words, at = msg.createdAt, footer = msg.providerName, thinking = msg.raw[com.myassistant.app.core.THINKING_KEY])
                            videos.forEach { VideoCard(it) { v, why, ch -> vm.excludeVideo(v, why, ch) } }
                            com.myassistant.app.core.Attachments.filesOf(msg).map { java.io.File(it.path) }.filter { it.exists() }.forEach { FileCard(it) }
                            val isLast = msg.id == vm.messages.lastOrNull { it.role == Role.ASSISTANT }?.id
                            if (words.isNotBlank() && (!vm.busy || msg.id != vm.messages.lastOrNull()?.id))
                                AnswerActions(words, onAgain = if (isLast && !vm.busy && vm.messages.lastOrNull()?.id == msg.id) ({ vm.regenerate() }) else null,
                                    onReply = { vm.reply(msg) })
                        }
                        Role.TOOL -> Column(Modifier.occupies(boundsKey), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val texts = group.map { it.text }
                            StepsChip(
                                id = msg.id,
                                steps = group.asReversed().map { (vm.tools[it.toolName.orEmpty()]?.title ?: it.toolName.orEmpty()) to splitVideos(it.text.substringBefore("\n" + com.myassistant.app.core.FILE_MARK)).first },
                            )
                            texts.firstOrNull { it.startsWith("Permission not granted") }?.let { t ->
                                PermissionCard(t.substringAfter("(").substringBefore(")")) { vm.screen = Screen.Permissions }
                            }
                            com.myassistant.app.core.Attachments.madeFiles(texts.asReversed()).forEach { FileCard(it) }
                            texts.asReversed().flatMap { splitVideos(it).second }.distinctBy { it.url }.forEach { VideoCard(it) { v, why, ch -> vm.excludeVideo(v, why, ch) } }
                        }
                    }
                    }
                }
            }
            if (browsing) Box(
                Modifier.fillMaxSize().padding(padding).padding(bottom = 8.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                LunarIconButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }, filled = true) {
                    Icon(NovaIcons.ChevronDown, "آخر رسالة", tint = Lunar.colors.nova)
                }
            }
        }
    }
}

/** The compact header keeps the real phase, model picker, compass and journal in reach. */
@Composable
private fun UniverseTopBar(
    model: String, noKey: Boolean, compact: Boolean, canToggle: Boolean,
    onToggle: () -> Unit, onMemory: () -> Unit, onModel: () -> Unit, onMenu: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().occupies("toolbar")
            .heightIn(min = if (compact) 54.dp else 74.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LunarIconButton(onClick = onMenu) { Icon(NovaIcons.Compass, "دليل نوفا") }
        if (compact) LiveSkyPreview(Modifier.size(48.dp), miniature = true)
        Column(
            Modifier.weight(1f).clip(Lunar.shapes.small).clickable(onClickLabel = "اختار العقل", onClick = onModel)
                .heightIn(min = 48.dp).padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (!compact) Text("نوفا", style = Lunar.type.title)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (noKey) "إعداد المزوّد" else model,
                    style = Lunar.type.label, maxLines = 1,
                    color = if (noKey) Lunar.colors.danger else Lunar.colors.textMuted,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(NovaIcons.ChevronDown, null, tint = Lunar.colors.textMuted, modifier = Modifier.size(16.dp))
            }
        }
        if (canToggle) LunarIconButton(onClick = onToggle) {
            Icon(if (compact) NovaIcons.Dawn else NovaIcons.ChevronUp, if (compact) "إظهار القمر" else "تصغير القمر")
        }
        LunarIconButton(onClick = onMemory) { Icon(NovaIcons.Journal, "الذاكرة والتذكيرات") }
    }
}
