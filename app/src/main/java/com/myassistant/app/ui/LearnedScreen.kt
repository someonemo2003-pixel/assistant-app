package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun LearnedScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadExperiences() }

    LunarPage(
        topBar = {
            LunarTopBar(
                title = { Text("الاختصارات المحفوظة", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                HorizonCount(vm.experiences.size.toString(), "اختصارات من غير نت",
                    "جرّب تقول لنوفا «لما أقول وضع النوم اعمل منبّه ٧ الصبح».")
            }
            if (vm.experiences.isEmpty()) item { QuietWater("لسّه مفيش اختصارات") }
            items(vm.experiences, key = { it.id }) { e ->
                LunarCard {
                    Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (e.source == "user") "منك" else "من نوفا", style = Lunar.type.micro, color = Lunar.colors.nova)
                            Text(
                                "\"${e.phrase}\"",
                                style = Lunar.type.headingSmall,
                            )
                            Text(
                                "${vm.tools[e.tool]?.title ?: e.tool} · ${e.args} · استُخدم ${e.uses} مرة",
                                style = Lunar.type.micro,
                                color = Lunar.colors.textMuted,
                                maxLines = 2,
                            )
                        }
                        LunarIconButton(onClick = { vm.deleteExperience(e.id) }) {
                            Icon(NovaIcons.Delete, "حذف", tint = Lunar.colors.danger)
                        }
                    }
                }
            }
        }
    }
}
