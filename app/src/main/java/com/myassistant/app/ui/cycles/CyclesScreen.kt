package com.myassistant.app.ui.cycles

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.lunar.ButtonKind
import com.myassistant.app.ui.lunar.Icon
import com.myassistant.app.ui.lunar.Lunar
import com.myassistant.app.ui.lunar.LunarButton
import com.myassistant.app.ui.lunar.LunarIconButton
import com.myassistant.app.ui.lunar.LunarPage
import com.myassistant.app.ui.lunar.LunarTopBar
import com.myassistant.app.ui.lunar.NovaIcons
import com.myassistant.app.ui.lunar.Text
import com.myassistant.app.ui.Screen
import com.myassistant.app.ui.universe.UniverseSettings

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
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(model) {
        model.events.collect { e ->
            val text = when (e) {
                is CyclesEvent.Done -> if (e.reachedTarget) "وصلت لهدفك! ${e.text}" else e.text
                is CyclesEvent.Saved -> e.text
                is CyclesEvent.Failed -> e.reason
            }
            if (e is CyclesEvent.Done && UniverseSettings.haptics && !UniverseSettings.calm) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            Toast.makeText(ctx, text, if (e is CyclesEvent.Failed) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }
    val back = { if (!model.back()) vm.screen = Screen.Chat }
    BackHandler(onBack = back)
    StreaksPage(state, model, back)
}

@Composable
internal fun StreaksPage(state: CyclesUiState, actions: CyclesActions, back: () -> Unit) {
    val editor = state.editor
    val open = state.open
    LunarPage(
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        topBar = {
            val nav: @Composable () -> Unit = {
                LunarIconButton(onClick = back) { Icon(NovaIcons.Back, "رجوع") }
            }
            if (editor == null && open == null) {
                // The list keeps the moon beside today's summary instead of drawing a second one here.
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    nav()
                    Box(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Streaks", Modifier.semantics { heading() }, style = Lunar.type.title)
                    }
                    if (!state.loading) LunarButton(actions::add, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Icon(NovaIcons.Add, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إضافة")
                    }
                }
            } else {
                LunarTopBar(
                    navigationIcon = nav,
                    title = {
                        val title = when {
                            editor == null -> "التفاصيل"
                            editor.id == null -> "إضافة ستريك"
                            else -> "تعديل الستريك"
                        }
                        Text(title, Modifier.semantics { heading() })
                    },
                    actions = {
                        if (editor == null && open != null) {
                            val edit = { actions.edit(open.id) }
                            if (LocalDensity.current.fontScale > 1.15f) {
                                LunarIconButton(edit, enabled = open.id !in state.pending) { Icon(NovaIcons.Edit, "تعديل") }
                            } else {
                                LunarButton(edit, enabled = open.id !in state.pending, kind = ButtonKind.Quiet,
                                    contentPadding = PaddingValues(horizontal = 10.dp)) {
                                    Icon(NovaIcons.Edit, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تعديل")
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        CyclesContent(state, actions, Modifier.padding(top = padding.calculateTopPadding()))
    }
}
