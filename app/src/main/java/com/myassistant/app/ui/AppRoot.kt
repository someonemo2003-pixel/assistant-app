package com.myassistant.app.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.ui.theme.AppBackdrop

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    BackHandler(enabled = vm.screen != Screen.Chat) {
        vm.screen = if (vm.screen == Screen.ModuleSettings) Screen.Modules else Screen.Chat
    }

    Box(Modifier.fillMaxSize()) {
        AppBackdrop()
        AnimatedContent(
            targetState = vm.screen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Chat -> if (vm.setupDone) ChatScreen(vm) else SetupScreen(vm)
                Screen.Settings -> SettingsScreen(vm)
                Screen.Memory -> MemoryScreen(vm)
                Screen.Chats -> ChatsScreen(vm)
                Screen.Learned -> LearnedScreen(vm)
                Screen.Permissions -> PermissionsScreen(vm)
                Screen.TelegramShield -> TelegramShieldScreen(vm)
                Screen.ModulePage -> ModulePageScreen(vm)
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
                Screen.Modules -> ModulesScreen(vm)
                Screen.ModuleSettings -> ModuleSettingsScreen(vm)
            }
        }
    }

    // In the chat the question is a card; elsewhere (rare) a dialog.
    vm.confirmRequest?.takeIf { vm.screen != Screen.Chat }?.let { req ->
        AlertDialog(
            onDismissRequest = { req.answer(false) },
            title = { Text("موافقة مطلوبة") },
            text = {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                ) { Text("المساعد عايز ينفّذ: ${req.text}") }
            },
            confirmButton = { TextButton(onClick = { req.answer(true) }) { Text("نفّذ") } },
            dismissButton = { TextButton(onClick = { req.answer(false) }) { Text("لا") } },
        )
    }
}
