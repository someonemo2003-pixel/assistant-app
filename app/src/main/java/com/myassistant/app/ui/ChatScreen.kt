package com.myassistant.app.ui

import androidx.compose.runtime.Composable
import com.myassistant.app.ui.lunar.NovaTheme
import com.myassistant.app.ui.lunar.Themes

/** The chat in the look picked in Settings: each look lays the chat out its own way. */
@Composable
fun ChatScreen(vm: AppViewModel) = when (Themes.current) {
    NovaTheme.LunarSoul -> com.myassistant.app.ui.chat.lunar.ChatScreen(vm)
    NovaTheme.Harbor -> com.myassistant.app.ui.chat.harbor.ChatScreen(vm)
    NovaTheme.Universe -> if (Themes.universe) com.myassistant.app.ui.chat.universe.ChatScreen(vm) else com.myassistant.app.ui.chat.lunar.ChatScreen(vm)
}
