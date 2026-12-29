package com.myassistant.app.ui

import com.myassistant.app.ui.chat.universe.ChatScreen
import com.myassistant.app.ui.lunar.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.ui.universe.UniverseSky
import com.myassistant.app.ui.universe.UniverseMoonTouch

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    BackHandler(enabled = vm.screen != Screen.Chat) {
        vm.screen = when (vm.screen) {
            Screen.ModuleSettings -> Screen.Modules
            Screen.Permissions -> vm.permissionsFrom
            else -> Screen.Chat
        }
    }

    val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        // Pocket Universe hosts its living sky here, once, behind every screen, so it never restarts on navigation.
        val haze = androidx.compose.runtime.remember { dev.chrisbanes.haze.HazeState() }
        UniverseSky(vm, haze)
        AnimatedContent(
            targetState = vm.screen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Chat -> state.SaveableStateProvider("chat-universe") {
                    androidx.compose.runtime.CompositionLocalProvider(LocalHaze provides haze) { ChatScreen(vm) }
                }
                Screen.Settings -> SettingsScreen(vm)
                Screen.Memory -> MemoryScreen(vm)
                Screen.Learned -> LearnedScreen(vm)
                Screen.Permissions -> PermissionsScreen(vm)
                Screen.TelegramShield -> TelegramShieldScreen(vm)
                Screen.ModulePage -> ModulePageScreen(vm)
                Screen.Daily -> com.myassistant.app.ui.daily.DailyScreen(vm)
                Screen.Streaks -> com.myassistant.app.ui.cycles.CyclesScreen(vm)
                Screen.BlockApps -> BlockAppsScreen(vm)
                Screen.Browser -> BrowserScreen(vm)
                // Nova's browser was removed: anything for it opens in Edge Canary.
                Screen.Web -> {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        com.myassistant.app.ui.FileActions.openLink(ctx, (vm.webUrl ?: "").ifBlank { "https://www.google.com" })
                        vm.webUrl = null
                        vm.screen = Screen.Chat
                    }
                }
                Screen.Library -> com.myassistant.app.ui.library.LibraryHost(vm.libraryShare, { vm.libraryShare = null }) { vm.screen = Screen.Chat }
                Screen.Modules -> ModulesScreen(vm)
                Screen.ModuleSettings -> ModuleSettingsScreen(vm)
            }
        }
        // The moon's own touch target floats above the screens (only over the moon itself).
        UniverseMoonTouch()
    }

    // In the chat the question is a card; elsewhere (rare) a dialog.
    vm.confirmRequest?.takeIf { vm.screen != Screen.Chat }?.let { req ->
        LunarDialog(
            onDismissRequest = { req.answer(false) },
            title = { Text("موافقة مطلوبة") },
            text = {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                ) { Text("المساعد عايز ينفّذ: ${req.text}") }
            },
            confirmButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { req.answer(true) }) { Text("نفّذ") } },
            dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { req.answer(false) }) { Text("لا") } },
        )
    }
}
