package com.myassistant.app.ui.theme

import androidx.compose.runtime.Composable
import com.myassistant.app.ui.lunar.LunarTheme
import com.myassistant.app.ui.lunar.SkyBackdrop

/** Nova's look: always the Lunar Soul night theme (see ui/lunar), never the phone's wallpaper colours. */
@Composable
fun AssistantTheme(content: @Composable () -> Unit) = LunarTheme(content)

/** The night sky behind every screen. */
@Composable
fun AppBackdrop() = SkyBackdrop()
