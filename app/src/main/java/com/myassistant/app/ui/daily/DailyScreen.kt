package com.myassistant.app.ui.daily

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.Screen
import com.myassistant.app.ui.lunar.Icon
import com.myassistant.app.ui.lunar.LunarIconButton
import com.myassistant.app.ui.lunar.LunarPage
import com.myassistant.app.ui.lunar.LunarTopBar
import com.myassistant.app.ui.lunar.NovaIcons
import com.myassistant.app.ui.lunar.Text

/** "العادات والمهام": connects the page to its data, the way back and the messages. The page is [DailyContent]. */
@Composable
fun DailyScreen(vm: AppViewModel, model: DailyModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    // Back from the notification permission, from connecting Google, or on a new day.
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(model) {
        model.events.collect { if (it is DailyEvent.OperationFailed) Toast.makeText(ctx, it.reason, Toast.LENGTH_LONG).show() }
    }
    LunarPage(
        topBar = {
            LunarTopBar(
                title = { Text("العادات والمهام") },
                navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
            )
        },
    ) { padding -> DailyContent(state, model, Modifier.padding(padding)) }
}
