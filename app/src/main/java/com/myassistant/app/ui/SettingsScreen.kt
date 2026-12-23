@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myassistant.app.ai.ProviderConfig
import com.myassistant.app.ai.ProviderType
import com.myassistant.app.core.newId

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val configs by vm.providerStore.configs.collectAsState()
    val keysVersion by vm.providerStore.keysVersion.collectAsState()
    val chatBrain by vm.settings.chatBrain.collectAsState()
    val actionBrain by vm.settings.actionBrain.collectAsState()
    var editing by remember { mutableStateOf<ProviderConfig?>(null) }

    var showHealth by remember { mutableStateOf(false) }
    if (showHealth) {
        BrainStatusScreen(vm) { showHealth = false }
        return
    }

    LunarPage(
        topBar = {
            LunarTopBar(
                title = {
                    Text(
                        when (vm.setupSection) { "gmail" -> "Gmail"; "backup" -> "نسخة احتياطية"; "theme" -> "المظهر"; "tasks" -> "Google Tasks"; else -> "المزوّدين" },
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    LunarIconButton(onClick = { vm.screen = Screen.Chat }) {
                        Icon(NovaIcons.Back, "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (vm.setupSection) {
            "gmail" -> item { MailCard(vm) }
            "backup" -> item { BackupCard(vm) }
            "tasks" -> item { GoogleTasksCard() }
            "theme" -> item { com.myassistant.app.ui.universe.UniverseSettingsPanel() }
            else -> {
            item {
                val ready = remember(configs, keysVersion) { configs.count { it.enabled && vm.providerStore.hasKey(it.id) } }
                HorizonCount(ready.toString(), "المزوّدين الجاهزين", "لو مزوّد ما ردّش، نوفا بتجرّب اللي بعده بالترتيب.")
                LunarButton(onClick = { showHealth = true }, modifier = Modifier.fillMaxWidth(), kind = ButtonKind.Quiet) {
                    Text("حالة العقول")
                }
                SectionHeading("مين يعمل إيه؟", Modifier.padding(top = 12.dp))
            }
            item {
                LunarCard {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        BrainPicker("الدردشة والأسئلة", "محتاج عقل فاهم عربي كويس (Gemini مثلاً)", chatBrain, configs) {
                            vm.settings.setChatBrain(it)
                        }
                        BrainPicker("تنفيذ الأوامر على الموبايل", "محتاج عقل سريع في الخطوات", actionBrain, configs) {
                            vm.settings.setActionBrain(it)
                        }
                        // The WhatsApp auto-reply module's brain (its own "model" setting), when the module is installed.
                        if (vm.modules.manifest("autoreply") != null) {
                            var replyBrain by remember {
                                mutableStateOf(runCatching { vm.modules.settingJson("autoreply", "model").trim('"') }.getOrDefault(""))
                            }
                            BrainPicker("الرد على الواتساب", "", replyBrain.takeUnless { it == "auto" || it == "null" }.orEmpty(), configs) {
                                val id = it.ifEmpty { "auto" }
                                runCatching { vm.modules.setSetting("autoreply", "model", "\"" + id + "\"") }
                                replyBrain = id
                            }
                        }
                    }
                }
            }
            item {
                SectionHeading("ترتيب المزوّدين")
            }
            itemsIndexed(configs, key = { _, c -> c.id }) { index, c ->
                val hasKey = remember(c.id, keysVersion) { vm.providerStore.hasKey(c.id) }
                ProviderCard(
                    config = c,
                    position = index + 1,
                    hasKey = hasKey,
                    canUp = index > 0,
                    canDown = index < configs.lastIndex,
                    onToggle = { if (c.trusted) vm.toggleProvider(c, it) else editing = c },
                    onUp = { vm.moveProvider(c.id, -1) },
                    onDown = { vm.moveProvider(c.id, 1) },
                    onEdit = { editing = c },
                    roles = listOfNotNull(
                        "الدردشة".takeIf { chatBrain == c.id },
                        "الأوامر".takeIf { actionBrain == c.id },
                        "الواتساب".takeIf { runCatching { vm.modules.settingJson("autoreply", "model").trim('"') }.getOrNull() == c.id },
                    ),
                )
            }
            item {
                LunarButton(kind = ButtonKind.Quiet, 
                    onClick = {
                        editing = ProviderConfig(
                            id = "custom-" + newId(), type = ProviderType.OPENAI_COMPATIBLE,
                            name = "", baseUrl = "https://", model = "", trusted = false,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(NovaIcons.Add, null)
                    Spacer(Modifier.size(8.dp))
                    Text("إضافة مزوّد تاني")
                }
            }
            }
            }
        }
    }

    editing?.let { cfg ->
        val isNew = configs.none { it.id == cfg.id }
        androidx.compose.runtime.key(cfg.id) { ProviderDialog(
            initial = cfg,
            isNew = isNew,
            hasKey = vm.providerStore.hasKey(cfg.id),
            onDismiss = { editing = null },
            onSave = { c, key -> vm.saveProvider(c, key); editing = null },
            onDelete = if (!cfg.builtIn && !isNew) ({ vm.deleteProvider(cfg.id); editing = null }) else null,
            fetchModels = { c, key -> vm.fetchModels(c, key) },
            test = { c, key, question -> vm.testProvider(c, key, question) },
            onDuplicate = if (!isNew) ({ c: ProviderConfig -> editing = vm.duplicateProvider(c) }) else null,
        ) }
    }
}
