package com.myassistant.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.alpha
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.myassistant.app.core.Role
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(vm: AppViewModel) {
    val configs by vm.providerStore.configs.collectAsState()
    val keysVersion by vm.providerStore.keysVersion.collectAsState()
    val readyCount = remember(configs, keysVersion) {
        configs.count { it.enabled && vm.providerStore.hasKey(it.id) }
    }

    var input by rememberSaveable { mutableStateOf("") }
    // «عدّل» on a message puts it back here.
    LaunchedEffect(vm.draft) { vm.draft?.let { input = it; vm.draft = null } }
    val listen by vm.listener.state.collectAsState()
    val speaking by vm.speaker.speaking.collectAsState()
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
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.modelPickerRequest) { if (vm.modelPickerRequest) { pickerOpen = true; vm.modelPickerRequest = false } }
    if (pickerOpen) ModelPicker(vm, configs.filter { it.enabled && vm.providerStore.hasKey(it.id) }) { pickerOpen = false }

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    val glass = dev.chrisbanes.haze.HazeStyle(
        backgroundColor = MaterialTheme.colorScheme.surface,
        tint = dev.chrisbanes.haze.HazeTint(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
        blurRadius = 24.dp,
        noiseFactor = 0.04f,
    )
    Box(Modifier.fillMaxSize()) {
    val wash = MaterialTheme.colorScheme.primaryContainer
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.verticalGradient(
                0f to Color.Transparent, 0.55f to Color.Transparent, 1f to wash.copy(alpha = 0.55f),
            ))
        },
    )
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            androidx.compose.material3.TopAppBar(
                modifier = Modifier.hazeEffect(state = haze, style = glass),
                title = {
                    // Tap the model's name to switch (like Gemini's model menu).
                    val sChat by vm.settings.sessionChat.collectAsState()
                    val dChat by vm.settings.chatBrain.collectAsState()
                    val current = configs.firstOrNull { it.id == sChat.ifEmpty { dChat } }?.name ?: "Nova"
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).clickable { pickerOpen = true }.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(current, style = MaterialTheme.typography.titleLarge, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp))
                        Icon(Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp))
                        if (readyCount == 0) {
                            Spacer(Modifier.size(6.dp))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, "القايمة", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("بياناتي") }, leadingIcon = { Icon(Icons.Filled.AccountCircle, null) },
                                onClick = { menuOpen = false; vm.screen = Screen.Memory })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        bottomBar = {
            Column {
            vm.notice?.let { n ->
                Text(
                    n,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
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
            )
            InputBar(
                value = input,
                onValueChange = { input = it },
                busy = vm.busy,
                listening = listen.listening,
                level = listen.level,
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
        if (vm.messages.isEmpty() && vm.error == null) {
            EmptyState(
                modifier = Modifier.padding(padding),
                active = listen.listening || speaking || vm.busy,
                needsKey = readyCount == 0,
                openSettings = { vm.setupSection = "providers"; vm.screen = Screen.Settings },
            )
        } else {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                // Messages scroll under the glass bars.
                modifier = Modifier.fillMaxSize().hazeSource(haze),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 14.dp,
                    bottom = padding.calculateBottomPadding() + 14.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                    Bubble(shown, mine = true, quote = com.myassistant.app.core.ReplyQuote.parse(msg.raw[com.myassistant.app.core.REPLY_KEY]))
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text("عدّل وابعت تاني") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                            onClick = { menu = false; vm.editMessage(msg) })
                                        DropdownMenuItem(text = { Text("انسخ") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                                            onClick = { menu = false; FileActions.copy(context, shown) })
                                        DropdownMenuItem(text = { Text("رد") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) },
                                            onClick = { menu = false; vm.reply(msg) })
                                    }
                                }
                            }
                        }
                        Role.ASSISTANT -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val (words, videos) = splitVideos(msg.text)
                            if (words.isNotBlank()) Bubble(words, mine = false, footer = msg.providerName, thinking = msg.raw[com.myassistant.app.core.THINKING_KEY])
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
        }
    }
    }
}
