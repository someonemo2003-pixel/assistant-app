package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myassistant.app.admin.BrowserPolicy
import com.myassistant.app.admin.DeviceOwner

/**
 * "/extension": website rules for Chrome and Edge. Blocked sites are for good (confirm first, no unblock);
 * the switches can be changed, turning one off asks first.
 */
@Composable
fun BrowserScreen(vm: AppViewModel) {
    val ctx = vm.getApplication<android.app.Application>()
    var tick by remember { mutableIntStateOf(0) } // re-read after every change
    val owner = remember { DeviceOwner.isOwner(ctx) }
    val sites = remember(tick) { BrowserPolicy.sites(ctx) }
    var typed by rememberSaveable { mutableStateOf("") }
    var confirmSites by remember { mutableStateOf<Pair<String, List<String>>?>(null) } // title to sites
    var confirmOff by remember { mutableStateOf<Pair<String, String>?>(null) } // key to label
    var error by remember { mutableStateOf<String?>(null) }

    LunarPage(
        topBar = {
            LunarTopBar(
                title = { Text("المتصفح والمواقع") },
                navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "summary") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                        .background(Lunar.colors.panelTop).padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Text("${sites.size}", style = Lunar.type.display, fontWeight = FontWeight.Bold,
                        color = Lunar.colors.text)
                    Text("موقع محظور نهائيًا", style = Lunar.type.heading, color = Lunar.colors.text)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        if (owner) "القواعد بتتحط جوه Chrome وEdge نفسهم، ومينفعش تتشال من المتصفح."
                        else "التحكم الكامل مش شغال، فالقواعد دي مش هتتطبق دلوقتي.",
                        style = Lunar.type.bodySmall,
                        color = Lunar.colors.text.copy(alpha = 0.8f),
                    )
                }
            }

            item(key = "h-browsers") { SectionTitle("المتصفحات") }
            items(BrowserPolicy.BROWSERS, key = { "br-" + it.first }) { (pkg, name) ->
                val installed = remember(tick) { BrowserPolicy.isInstalled(ctx, pkg) }
                val applied = remember(tick) { BrowserPolicy.applied(ctx, pkg) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Lunar.colors.panel).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Lunar.colors.panelTop),
                        contentAlignment = Alignment.Center,
                    ) { Icon(NovaIcons.Globe, null, tint = Lunar.colors.text, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = Lunar.type.body)
                        Text(
                            when {
                                !installed -> "مش متثبّت، القواعد هتتحط أول ما يتثبّت"
                                applied -> "القواعد شغالة"
                                sites.isEmpty() && !BrowserPolicy.noIncognito(ctx) -> "مفيش قواعد لسه"
                                else -> "القواعد لسه ما اتحطتش"
                            },
                            style = Lunar.type.label, color = Lunar.colors.textMuted,
                        )
                    }
                    if (installed && applied) Icon(NovaIcons.Check, "شغال", tint = Lunar.colors.accent)
                }
            }

            item(key = "h-switches") { SectionTitle("إعدادات") }
            item(key = "switches") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Lunar.colors.panel),
                ) {
                    listOf(
                        Triple("ad_block", "مانع الإعلانات", "يمنع الإعلانات في كل البرامج والمتصفحات عن طريق AdGuard DNS" +
                            BrowserPolicy.adBlockStatus(ctx).let { if (it.isNotBlank() && BrowserPolicy.adBlock(ctx)) " · $it" else "" }) to BrowserPolicy.adBlock(ctx),
                        Triple("no_incognito", "اقفل التصفح المتخفي", "علشان المواقع المحظورة متتفتحش من Incognito أو InPrivate") to BrowserPolicy.noIncognito(ctx),
                        Triple("safe_search", "البحث الآمن في جوجل", "يخفي النتايج الخادشة من البحث") to BrowserPolicy.safeSearch(ctx),
                        Triple("yt_restrict", "يوتيوب الوضع المقيّد", "يخفي الفيديوهات غير المناسبة على يوتيوب من المتصفح") to BrowserPolicy.youtubeRestricted(ctx),
                    ).forEach { (info, on) ->
                        val (key, title, hint) = info
                        val checked = remember(tick) { on }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = Lunar.type.body)
                                Text(hint, style = Lunar.type.label, color = Lunar.colors.textMuted)
                            }
                            Spacer(Modifier.width(12.dp))
                            LunarSwitch(
                                checked = checked,
                                enabled = owner,
                                onCheckedChange = { v ->
                                    if (v) { BrowserPolicy.setSwitch(ctx, key, true); tick++ } else confirmOff = key to title
                                },
                            )
                        }
                    }
                }
            }

            item(key = "h-presets") { SectionTitle("احظر مجموعة مرة واحدة") }
            items(BrowserPolicy.PRESETS, key = { "p-" + it.title }) { p ->
                val left = p.sites.filter { it !in sites }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Lunar.colors.panel).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title, style = Lunar.type.body)
                        Text(p.sites.take(4).joinToString(" · ") + if (p.sites.size > 4) " …" else "",
                            style = Lunar.type.label, color = Lunar.colors.textMuted, maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp))
                    if (left.isEmpty()) Icon(NovaIcons.Lock, "محظور", tint = Lunar.colors.danger)
                    else LunarButton(kind = ButtonKind.Soft, onClick = { confirmSites = p.title to left }, enabled = owner,
                        contentPadding = PaddingValues(horizontal = 16.dp)) { Text("احظر") }
                }
            }

            item(key = "add") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(28.dp))
                        .background(Lunar.colors.panel).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("احظر موقع", style = Lunar.type.heading)
                    Text(
                        "اكتب الموقع، زي tiktok.com. ولو عايز صفحة معيّنة بس اكتبها كاملة، زي youtube.com/shorts.",
                        style = Lunar.type.bodySmall, color = Lunar.colors.textMuted,
                    )
                    LunarField(
                        value = typed, onValueChange = { typed = it; error = null }, singleLine = true,
                        placeholder = { Text("example.com") }, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(),
                        isError = error != null, supportingText = error?.let { { Text(it) } },
                    )
                    LunarButton(
                        onClick = {
                            val s = BrowserPolicy.normalize(typed)
                            when {
                                s == null -> error = "ده مش شكل موقع"
                                s in sites -> error = "محظور أصلًا"
                                else -> confirmSites = s to listOf(s)
                            }
                        },
                        enabled = typed.isNotBlank() && owner,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("احظر") }
                }
            }

            if (sites.isNotEmpty()) {
                item(key = "h-sites") { SectionTitle("محظور نهائيًا · ${sites.size}") }
                items(sites, key = { "s-$it" }) { s ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(Lunar.colors.panel).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s, style = Lunar.type.body, modifier = Modifier.weight(1f), maxLines = 1)
                        Icon(NovaIcons.Lock, "محظور", tint = Lunar.colors.danger, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    confirmSites?.let { (title, list) ->
        LunarDialog(
            onDismissRequest = { confirmSites = null },
            icon = { Icon(NovaIcons.Lock, null) },
            title = { Text("حظر $title؟") },
            text = {
                Text((if (list.size > 1) list.joinToString("\n") + "\n\n" else "") + "الحظر نهائي، ومش هتقدر ترجّعه من Nova.")
            },
            confirmButton = {
                LunarButton(
                    onClick = { BrowserPolicy.block(ctx, list); confirmSites = null; typed = ""; tick++ },
                    kind = ButtonKind.Danger,
                ) { Text("احظر") }
            },
            dismissButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { confirmSites = null }) { Text("لا") } },
        )
    }

    confirmOff?.let { (key, title) ->
        LunarDialog(
            onDismissRequest = { confirmOff = null },
            title = { Text("تقفل \"$title\"؟") },
            confirmButton = { LunarButton(kind = ButtonKind.Ghost, onClick = { BrowserPolicy.setSwitch(ctx, key, false); confirmOff = null; tick++ }) { Text("اقفله") } },
            dismissButton = { LunarButton(onClick = { confirmOff = null }) { Text("سيبه شغال") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = Lunar.type.headingSmall, color = Lunar.colors.textMuted,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp),
    )
}
