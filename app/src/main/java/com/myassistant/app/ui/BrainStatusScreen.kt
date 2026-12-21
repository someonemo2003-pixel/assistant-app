package com.myassistant.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ai.BrainStats
import com.myassistant.app.ui.lunar.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun BrainStatusScreen(vm: AppViewModel, back: () -> Unit) {
    BackHandler(onBack = back)
    val store = vm.providerStore
    val configs by store.configs.collectAsState()
    val version by store.keysVersion.collectAsState()
    val stats by store.health.stats.collectAsState()
    val running by store.health.running.collectAsState()
    val withKeys = remember(configs, version) { configs.filter { store.hasKey(it.id) }.map { it.id } }
    val active = remember(configs, withKeys) { configs.filter { it.enabled && it.id in withKeys }.map { it.id } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(stats) {
        now = System.currentTimeMillis()
        while (stats.values.any { maxOf(it.retryAt, it.expires) > now }) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val scope = rememberCoroutineScope()
    LunarPage(topBar = {
        LunarTopBar(title = { Text("حالة العقول") }, navigationIcon = {
            LunarIconButton(onClick = back) { Icon(NovaIcons.Back, "رجوع") }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val fastest = remember(active, stats, now) { store.health.fastest(active) }
                val name = configs.firstOrNull { it.id == fastest }?.name
                SectionHeading(if (name != null) "أسرع بداية رد حاليًا · $name" else "لسه مفيش قياس لعقل متاح")
                Text("القياسات من استخدامك. التجربة بتستهلك طلب. الحصة حسب آخر رد، وممكن تكون مشتركة بين الموديلات.",
                    style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
            }
            items(configs, key = { it.id }) { c ->
                val s = stats[c.id] ?: BrainStats()
                var result by remember(c) { mutableStateOf("") }
                var busy by remember(c) { mutableStateOf(false) }
                val status = when {
                    !c.trusted -> "للتجربة بس"
                    !c.enabled -> "متوقّف"
                    c.id !in withKeys -> "محتاج مفتاح"
                    c.id in running -> "شغّال على طلب دلوقتي"
                    s.retryAt > now -> "انتظار مؤقت"
                    s.lastFailure.isNotEmpty() -> "آخر محاولة فشلت · ${s.lastFailure}"
                    else -> "جاهز"
                }
                LunarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c.name, style = Lunar.type.heading)
                        Text(status, style = Lunar.type.label, color = Lunar.colors.accent)
                        if (s.attempts > 0) {
                            Text("نجاح الردود ${100L * s.successes / s.attempts}% من ${s.attempts} محاولة", style = Lunar.type.bodySmall)
                            s.startupMs?.let { Text("متوسط بداية الرد $it ملّي ثانية", style = Lunar.type.bodySmall) }
                            if (s.tools > 0) Text("نجاح الأدوات ${s.toolsOk} من ${s.tools}", style = Lunar.type.bodySmall)
                        }
                        if (c.id in active) {
                            Text(s.quotaText(now), style = Lunar.type.bodySmall)
                            LunarButton(onClick = {
                                busy = true
                                scope.launch {
                                    try { result = vm.testProvider(c, null) } finally { busy = false }
                                }
                            }, enabled = !busy && c.id !in running && now >= s.retryAt, kind = ButtonKind.Quiet) {
                                Text(if (busy) "بيجرّب…" else "جرّب بالمصري")
                            }
                            if (result.isNotEmpty()) Text(result, style = Lunar.type.bodySmall)
                            if (s.successes > 0) {
                                Text("تقييمك للمصري بيأثّر على اختيار عقل الدردشة", style = Lunar.type.micro)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (vote in listOf(1, -1)) {
                                        LunarChip(selected = s.egyptian == vote,
                                            onClick = { store.health.rateEgyptian(c.id, if (s.egyptian == vote) 0 else vote) },
                                            label = { Text(if (vote > 0) "مظبوط" else "محتاج تحسين") })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
