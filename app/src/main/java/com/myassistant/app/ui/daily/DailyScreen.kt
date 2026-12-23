package com.myassistant.app.ui.daily

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.Screen
import com.myassistant.app.ui.lunar.Icon
import com.myassistant.app.ui.lunar.Lunar
import com.myassistant.app.ui.lunar.LunarIconButton
import com.myassistant.app.ui.lunar.LunarPage
import com.myassistant.app.ui.lunar.LunarTopBar
import com.myassistant.app.ui.lunar.NovaIcons
import com.myassistant.app.ui.lunar.Text
import com.myassistant.app.ui.universe.UniverseSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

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
    val haptics = LocalHapticFeedback.current
    var feedback by remember { mutableStateOf<String?>(null) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(model, haptics) {
        model.events.collectLatest { event ->
            val message = when (event) {
                is DailyEvent.OperationFailed -> {
                    feedback = null
                    // A sheet may still be open above the page.
                    Toast.makeText(ctx, event.reason, Toast.LENGTH_LONG).show()
                    return@collectLatest
                }
                is DailyEvent.ProgressLogged -> if (event.to < event.from) "الكمية اتعدّلت" else "الكمية اتسجّلت"
                is DailyEvent.GoalReached -> "حققت هدف النهارده"
                is DailyEvent.StreakMilestone -> StreakMath.daysText(event.days)
                is DailyEvent.TaskCompleted -> "المهمة خلصت"
                is DailyEvent.ItemCreated -> "اتضافت"
                is DailyEvent.ItemRemoved -> "اتحذفت"
            }
            // A single save can emit progress, goal and milestone together. Announce just the last.
            delay(70)
            if (UniverseSettings.haptics && !UniverseSettings.calm) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            opacity.snapTo(if (UniverseSettings.calm) 1f else .6f)
            feedback = message
            if (!UniverseSettings.calm) opacity.animateTo(1f, tween(160))
            delay(2300)
            feedback = null
        }
    }
    LunarPage(
        topBar = {
            LunarTopBar(
                title = {
                    val message = feedback
                    if (message == null) Text("العادات والمهام", Modifier.semantics { heading() })
                    else Text(
                        message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            .graphicsLayer { alpha = opacity.value },
                        color = Lunar.colors.success, style = Lunar.type.heading,
                    )
                },
                navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
            )
        },
    ) { padding -> DailyContent(state, model, Modifier.padding(padding)) }
}
