package com.myassistant.app.ui.chat.harbor

import com.myassistant.app.ui.*
import com.myassistant.app.ui.lunar.*
import com.myassistant.app.ui.chat.lunar.ErrorCard
import com.myassistant.app.ui.chat.lunar.ReplyBar
import com.myassistant.app.ui.chat.lunar.SlashSuggestions
import com.myassistant.app.ui.chat.lunar.WorkingLine
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import dev.chrisbanes.haze.hazeSource
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myassistant.app.core.Role
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ChatScreen(vm: AppViewModel) {
    val configs by vm.providerStore.configs.collectAsState()
    val keysVersion by vm.providerStore.keysVersion.collectAsState()
    val readyCount = remember(configs, keysVersion) {
        configs.count { it.enabled && vm.providerStore.hasKey(it.id) }
    }

    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var input by rememberSaveable { mutableStateOf("") }
    // «عدّل» on a message puts it back here.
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
    // Worked out again only when the messages change (not on every streamed word), so a long chat stays smooth.
    val rows by remember {
        androidx.compose.runtime.derivedStateOf {
            val visible = vm.messages.filter {
                (it.role != Role.ASSISTANT || it.text.isNotBlank()) &&
                    !(it.role == Role.TOOL && vm.tools[it.toolName.orEmpty()]?.background == true)
            }.asReversed()
            // Steps the assistant ran are folded into one small line per task (tap to see them).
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
    // Down to the newest when something new arrives (not when older messages load above).
    LaunchedEffect(vm.messages.lastOrNull()?.id, vm.busy, vm.error) { listState.animateScrollToItem(0) }
    // Scrolled up near the oldest loaded message: load the 100 before it.
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 15 && info.totalItemsCount > 0
        }.collect { nearTop -> if (nearTop && vm.hasOlder) vm.loadOlder() }
    }

    var sendFlashKey by remember { mutableIntStateOf(0) }
    var atlasOpen by remember { mutableStateOf(false) }
    var folded by rememberSaveable { mutableStateOf(false) }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val foldThreshold = with(LocalDensity.current) { 48.dp.roundToPx() }
    val browsing by remember(listState, foldThreshold) { androidx.compose.runtime.derivedStateOf {
        listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > foldThreshold
    } }
    val empty = vm.messages.isEmpty() && vm.error == null && vm.confirmRequest == null && !vm.busy
    val scope = rememberCoroutineScope()
    var pickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.modelPickerRequest) { if (vm.modelPickerRequest) { pickerOpen = true; vm.modelPickerRequest = false } }
    if (pickerOpen) ModelPicker(vm, configs.filter { it.enabled && vm.providerStore.hasKey(it.id) }) { pickerOpen = false }

    if (atlasOpen) Atlas(vm, { atlasOpen = false }, { pickerOpen = true })

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    CompositionLocalProvider(LocalHaze provides haze) {
        Box(Modifier.fillMaxSize()) {
            LunarPage(
                topBar = {
                    val session by vm.settings.sessionChat.collectAsState()
                    val default by vm.settings.chatBrain.collectAsState()
                    val current = configs.firstOrNull { it.id == session.ifEmpty { default } }?.name
                    Harbor(
                        compact = folded || typing || browsing || vm.busy || listen.listening || speaking,
                        empty = empty,
                        model = if (readyCount == 0) "إعداد المزوّد" else current ?: "تلقائي",
                        state = when {
                            listen.listening -> OrbState.Listening
                            speaking -> OrbState.Speaking
                            vm.busy -> OrbState.Thinking
                            else -> OrbState.Idle
                        },
                        level = { listen.level }, beat = beat,
                        onModel = {
                            if (readyCount == 0) { vm.setupSection = "providers"; vm.screen = Screen.Settings }
                            else pickerOpen = true
                        },
                        onAtlas = { atlasOpen = true },
                        onMemory = { vm.screen = Screen.Memory },
                        allowExpand = !typing && !browsing && !vm.busy && !listen.listening && !speaking,
                        onToggle = { folded = !folded },
                    )
                },
                bottomBar = {
                    Column {
                        // Measure the editor first so suggestions and long notices never push it off-screen.
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            vm.notice?.let { n ->
                                Text(
                                    n,
                                    style = Lunar.type.label,
                                    color = Lunar.colors.success,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                            SlashSuggestions(input) { cmd -> input = ""; vm.runCommand(cmd) }
                            PendingFiles(vm.attachments) { vm.attachments.remove(it) }
                            vm.replyTo?.let { r -> ReplyBar(vm.quoteOf(r)) { vm.replyTo = null } }
                            ModeBadge(vm)
                            VoiceBar(
                                listening = listen.listening,
                                partial = listen.partial,
                                level = listen.level,
                                speaking = speaking,
                                voiceMode = vm.voiceMode,
                                onStop = { vm.stopVoice() },
                                beat = beat,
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
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        FirstLight(
                            needsKey = readyCount == 0,
                            openSettings = { vm.setupSection = "providers"; vm.screen = Screen.Settings },
                            drafting = input.isNotEmpty(),
                            onDraft = { prompt -> input = prompt; focus.requestFocus() },
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        // The header stays fixed while the journal scrolls.
                        modifier = Modifier.fillMaxSize().hazeSource(haze),
                        contentPadding = PaddingValues(
                            start = 20.dp, end = 20.dp,
                            top = padding.calculateTopPadding() + 14.dp,
                            bottom = padding.calculateBottomPadding() + 14.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        vm.confirmRequest?.let { req -> item(key = "confirm") { ConfirmCard(req.text) { req.answer(it) } } }
                        vm.error?.let { err -> item(key = "error") { ErrorCard(err) } }
                        if (vm.busy && vm.streaming.isNotBlank()) item(key = "stream") { Bubble(vm.streaming, mine = false) }
                        else if (vm.busy) item(key = "typing") { WorkingLine() }
                        items(rows, key = { it.first().id }) { group ->
                            val msg = group.first()
                            Box(Modifier.fillMaxWidth().animateItem(
                                fadeInSpec = androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                                placementSpec = androidx.compose.animation.core.spring(
                                    dampingRatio = 0.72f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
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
                                                Bubble(shown, mine = true, at = msg.createdAt, quote = com.myassistant.app.core.ReplyQuote.parse(msg.raw[com.myassistant.app.core.REPLY_KEY]))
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
                                        if (words.isNotBlank()) Bubble(words, mine = false, at = msg.createdAt, footer = msg.providerName, thinking = msg.raw[com.myassistant.app.core.THINKING_KEY])
                                        videos.forEach { VideoCard(it) { v, why, ch -> vm.excludeVideo(v, why, ch) } }
                                        // Files Nova posted on its own (e.g. the 3-day report).
                                        com.myassistant.app.core.Attachments.filesOf(msg).map { java.io.File(it.path) }.filter { it.exists() }.forEach { FileCard(it) }
                                        val isLast = msg.id == vm.messages.lastOrNull { it.role == Role.ASSISTANT }?.id
                                        if (words.isNotBlank() && (!vm.busy || msg.id != vm.messages.lastOrNull()?.id))
                                            AnswerActions(words, onAgain = if (isLast && !vm.busy && vm.messages.lastOrNull()?.id == msg.id) ({ vm.regenerate() }) else null,
                                                onReply = { vm.reply(msg) })
                                    }
                                    Role.TOOL -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    if (browsing) Box(Modifier.fillMaxSize().padding(padding).padding(bottom = 8.dp),
                        contentAlignment = Alignment.BottomCenter) {
                        LunarIconButton(onClick = { scope.launch { listState.animateScrollToItem(0) } },
                            filled = true, size = 48.dp) {
                            Icon(NovaIcons.ChevronDown, "آخر رسالة", tint = Lunar.colors.nova)
                        }
                    }
                }
            }
        }
    }
}
