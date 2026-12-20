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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.myassistant.app.core.Role
import dev.chrisbanes.haze.hazeSource

/**
 * The Pocket Universe chat. The living sky, the moon and the Voyager are drawn by the scene behind every screen
 * (AppRoot); this screen lays the chat over them and tells the scene what it occupies, so the moon floats only in
 * free sky. Every feature of Lunar Soul's chat is wired the same way; only how it looks changes.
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
    val beat by vm.speaker.beat.collectAsState()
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
    LaunchedEffect(vm.messages.lastOrNull()?.id, vm.busy, vm.error) { listState.animateScrollToItem(0) }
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

    // Tell the scene how this screen wants the moon, and when the user is reading or typing (the sky calms down).
    val empty = vm.messages.isEmpty() && vm.error == null
    val voice = listen.listening || speaking
    LaunchedEffect(empty, voice) {
        UniverseScene.setChatMood(if (voice) MoonMood.Voice else if (empty) MoonMood.Hero else MoonMood.Companion)
    }
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.isScrollInProgress || ime.getBottom(density) > 0 || input.isNotEmpty()
        }.collect { UniverseScene.reading = it }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { UniverseScene.reading = false } }

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    // In voice mode the conversation steps back so the moon can take centre stage (it stays there, readable on return).
    val listAlpha by animateFloatAsState(if (voice) 0.18f else 1f, tween(420), label = "listAlpha")

    CompositionLocalProvider(LocalHaze provides haze) {
    Box(Modifier.fillMaxSize()) {
    LunarPage(
        topBar = {
            val sChat by vm.settings.sessionChat.collectAsState()
            val dChat by vm.settings.chatBrain.collectAsState()
            UniverseTopBar(
                model = configs.firstOrNull { it.id == sChat.ifEmpty { dChat } }?.name ?: "Nova",
                noKey = readyCount == 0,
                onModel = { pickerOpen = true },
                onMenu = { navOpen = true },
            )
        },
        bottomBar = {
            Column(Modifier.occupies("composer")) {
                vm.notice?.let { n ->
                    Text(
                        n, style = Lunar.type.label, color = Lunar.colors.success,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        textAlign = TextAlign.Center,
                    )
                }
                com.myassistant.app.ui.chat.lunar.SlashSuggestions(input) { cmd -> input = ""; vm.runCommand(cmd) }
                PendingFiles(vm.attachments) { vm.attachments.remove(it) }
                vm.replyTo?.let { r -> com.myassistant.app.ui.chat.lunar.ReplyBar(vm.quoteOf(r)) { vm.replyTo = null } }
                com.myassistant.app.ui.chat.lunar.ModeBadge(vm)
                VoiceStage(
                    listening = listen.listening,
                    partial = listen.partial,
                    speaking = speaking,
                    voiceMode = vm.voiceMode,
                    onStop = { vm.stopVoice() },
                )
                InputBar(
                    value = input,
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
            EmptyState(
                modifier = Modifier.padding(padding),
                needsKey = readyCount == 0,
                openSettings = { vm.setupSection = "providers"; vm.screen = Screen.Settings },
            )
        } else {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = listAlpha; compositingStrategy = CompositingStrategy.Offscreen }
                    .fadeUnderTop(padding.calculateTopPadding())
                    .hazeSource(haze),
                contentPadding = PaddingValues(
                    start = 18.dp, end = 18.dp,
                    top = padding.calculateTopPadding() + 14.dp,
                    bottom = padding.calculateBottomPadding() + 14.dp,
                ),
                // A short chat sits just above the composer, leaving the sky above it open for the moon.
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
            ) {
                vm.confirmRequest?.let { req -> item(key = "confirm") { Box(Modifier.occupiesUnlessVoice("confirm", voice)) { ConfirmCard(req.text) { req.answer(it) } } } }
                vm.error?.let { err -> item(key = "error") { Box(Modifier.occupiesUnlessVoice("error", voice)) { com.myassistant.app.ui.chat.lunar.ErrorCard(err) } } }
                if (vm.busy && vm.streaming.isNotBlank()) item(key = "stream") { Box(Modifier.occupiesUnlessVoice("stream", voice)) { NovaText(vm.streaming) } }
                else if (vm.busy) item(key = "typing") { Box(Modifier.occupiesUnlessVoice("typing", voice)) { WorkingLine() } }
                items(rows, key = { it.first().id }) { group ->
                    val msg = group.first()
                    Box(Modifier.fillMaxWidth().occupiesUnlessVoice("m-" + msg.id, voice).animateItem(
                        fadeInSpec = tween(320),
                        placementSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.85f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                            visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold,
                        ),
                    )) {
                    when (msg.role) {
                        Role.USER -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val files = com.myassistant.app.core.Attachments.filesOf(msg)
                            if (files.isNotEmpty()) SentFiles(files)
                            val shown = msg.raw[com.myassistant.app.core.SHOWN_KEY] ?: msg.text
                            if (shown.isNotBlank()) {
                                var menu by remember { mutableStateOf(false) }
                                Box(Modifier.fillMaxWidth().combinedClickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                                    onClick = {}, onLongClick = { if (!vm.busy) menu = true },
                                )) {
                                    UserPanel(shown, quote = com.myassistant.app.core.ReplyQuote.parse(msg.raw[com.myassistant.app.core.REPLY_KEY]))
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
                        Role.ASSISTANT -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val (words, videos) = splitVideos(msg.text)
                            if (words.isNotBlank()) NovaText(words, footer = msg.providerName, thinking = msg.raw[com.myassistant.app.core.THINKING_KEY])
                            videos.forEach { VideoCard(it) { v, why, ch -> vm.excludeVideo(v, why, ch) } }
                            com.myassistant.app.core.Attachments.filesOf(msg).map { java.io.File(it.path) }.filter { it.exists() }.forEach { FileCard(it) }
                            val isLast = msg.id == vm.messages.lastOrNull { it.role == Role.ASSISTANT }?.id
                            if (words.isNotBlank() && (!vm.busy || msg.id != vm.messages.lastOrNull()?.id))
                                AnswerActions(words, onAgain = if (isLast && !vm.busy && vm.messages.lastOrNull()?.id == msg.id) ({ vm.regenerate() }) else null,
                                    onReply = { vm.reply(msg) })
                        }
                        Role.TOOL -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val texts = group.map { it.text }
                            com.myassistant.app.ui.chat.lunar.StepsChip(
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
        }
    }
    NavPanel(open = navOpen, onClose = { navOpen = false }, vm = vm)
    }
    }
}

/** Marks a chat element as occupied space for the moon, except in voice mode (when the chat steps back). */
@Composable
private fun Modifier.occupiesUnlessVoice(key: String, voice: Boolean): Modifier {
    if (voice) {
        LaunchedEffect(key) { UniverseScene.occupy(key, null) }
        return this
    }
    return occupies(key)
}

/** Messages fade out softly as they pass under the top bar, so the sky up there stays clear for the moon. */
private fun Modifier.fadeUnderTop(top: androidx.compose.ui.unit.Dp): Modifier = this.drawWithContent {
    drawContent()
    val end = top.toPx() + 18.dp.toPx()
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, (top.toPx() * 0.7f / end) to Color.Transparent, 1f to Color.Black, startY = 0f, endY = end),
        blendMode = BlendMode.DstIn,
        size = androidx.compose.ui.geometry.Size(size.width, end),
    )
}

/**
 * The top: the NOVA wordmark in the middle (clean, no sparkle), the brain answering now under it (tap to switch),
 * and the way to every page on the start side. The end corner is left as open sky for the moon.
 */
@Composable
private fun UniverseTopBar(model: String, noKey: Boolean, onModel: () -> Unit, onMenu: () -> Unit) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 76.dp).padding(horizontal = 6.dp)) {
        Box(Modifier.align(Alignment.CenterStart).occupies("menu")) {
            LunarIconButton(onClick = onMenu, size = 48.dp) { Icon(NovaIcons.More, "القايمة والصفحات", tint = Lunar.colors.textMuted) }
        }
        Column(
            Modifier.align(Alignment.Center).occupies("wordmark").clip(Lunar.shapes.small).clickable(onClickLabel = "اختار العقل") { onModel() }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("NOVA", style = Lunar.type.title.copy(letterSpacing = 0.42.em, fontWeight = androidx.compose.ui.text.font.FontWeight.Light),
                color = Lunar.colors.text, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (noKey) "مفيش مفتاح" else model,
                    style = Lunar.type.micro, maxLines = 1,
                    color = if (noKey) Lunar.colors.danger else Lunar.colors.textMuted,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 170.dp),
                )
                Icon(NovaIcons.ChevronDown, null, tint = Lunar.colors.textMuted, modifier = Modifier.size(13.dp))
            }
        }
    }
}

/** Empty chat: the moon takes the open sky above (drawn by the scene); a quiet greeting sits below it. */
@Composable
private fun EmptyState(modifier: Modifier, needsKey: Boolean, openSettings: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Column(
            Modifier.occupies("greeting").padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("أهلًا، أنا Nova", style = Lunar.type.display, color = Lunar.colors.text, textAlign = TextAlign.Center)
            Spacer(Modifier.size(6.dp))
            Text("رفيقك الشخصي، هنا كل ما تحتاجني.", style = Lunar.type.bodyMid, color = Lunar.colors.textMuted, textAlign = TextAlign.Center)
            if (needsKey) {
                Spacer(Modifier.size(20.dp))
                LunarButton(kind = ButtonKind.Quiet, onClick = openSettings) { Text("حط مفتاح API الأول") }
            }
        }
    }
}
