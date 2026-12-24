package com.myassistant.app.ui.cycles

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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

/** "Streaks": connects the page to its data, the way back and the messages. The page is [CyclesContent]. */
@Composable
fun CyclesScreen(vm: AppViewModel, model: CyclesModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    // Back from the notification permission, or on a new day.
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    // A notification asks for one streak's details.
    val wanted = vm.openCycle
    LaunchedEffect(wanted) {
        if (wanted != null) { model.openDetails(wanted); vm.openCycle = null }
    }
    LaunchedEffect(model) {
        model.events.collect { e ->
            val text = when (e) {
                is CyclesEvent.Done -> if (e.reachedTarget) "وصلت لهدفك! ${e.text}" else e.text
                is CyclesEvent.Saved -> e.text
                is CyclesEvent.Failed -> e.reason
            }
            Toast.makeText(ctx, text, if (e is CyclesEvent.Failed) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }
    val back = { if (!model.back()) vm.screen = Screen.Chat }
    BackHandler(onBack = back)
    LunarPage(
        topBar = {
            LunarTopBar(
                title = {
                    val editor = state.editor
                    Text(if (editor == null) "Streaks" else if (editor.id == null) "ستريك جديدة" else "تعديل", Modifier.semantics { heading() })
                },
                navigationIcon = { LunarIconButton(onClick = back) { Icon(NovaIcons.Back, "رجوع") } },
                actions = {
                    if (state.editor == null && state.open == null && !state.loading) LunarIconButton(onClick = model::add) { Icon(NovaIcons.Add, "ستريك جديدة") }
                },
            )
        },
    ) { padding -> CyclesContent(state, model, Modifier.padding(padding)) }
}
