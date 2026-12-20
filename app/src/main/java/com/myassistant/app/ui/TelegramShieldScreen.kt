package com.myassistant.app.ui

import androidx.compose.runtime.LaunchedEffect
import com.myassistant.app.ui.lunar.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.myassistant.app.telegram.TgShield
import com.myassistant.app.telegram.TgShieldWorker
import kotlinx.coroutines.launch

/** Linking Nova's Telegram shield: the user types their own phone, code and (if set) Telegram password. */
@Composable
fun TelegramShieldScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { vm.screen = Screen.Chat }
    val state by TgShield.state.collectAsState()
    var input by remember { mutableStateOf("") }
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var hasApi by remember { mutableStateOf(TgShield.hasApi(ctx)) }

    fun run(block: suspend () -> String?) {
        busy = true; msg = ""
        scope.launch {
            val e = runCatching { block() }.getOrElse { it.message }
            busy = false
            if (e != null) msg = e else input = ""
        }
    }

    LunarPage(topBar = {
        LunarTopBar(
            title = { Text("حماية تليجرام") },
            navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "نوفا بيدخل على حساب تليجرام بتاعك (زي تليجرام الكمبيوتر) وكل ساعة:\n" +
                    "• يشغّل فلتر المحتوى الحساس على الحساب كله، حتى على الكمبيوتر.\n" +
                    "• يخرج من القنوات والجروبات اللي تليجرام عاملها +18 أو اسمها إباحي، ويحظر البوتات اللي زيها.\n" +
                    "• يشيل حزم الستيكرات الإباحية.\n" +
                    "مش بيقرا رسايل حد، والذكاء الاصطناعي ملوش دخل بالحساب. ولو الجلسة اتقفلت من تليجرام، تليجرام بيقف لحد ما تربطه تاني.",
                style = Lunar.type.bodyMid, color = Lunar.colors.textMuted,
                modifier = if (Themes.universe) Modifier.panelSurface().padding(16.dp) else Modifier,
            )

            if (!hasApi) {
                LunarCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("محتاج مفتاح تطبيق تليجرام (مرة واحدة)", style = Lunar.type.headingSmall)
                        Text("ادخل my.telegram.org برقمك ← API development tools ← اعمل تطبيق (أي اسم) ← انسخ api_id و api_hash.",
                            style = Lunar.type.bodySmall)
                        LunarButton(kind = ButtonKind.Soft, onClick = { FileActions.openLink(ctx, "https://my.telegram.org/apps") }) { Text("افتح my.telegram.org") }
                        LunarField(apiId, { apiId = it }, label = { Text("api_id") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        LunarField(apiHash, { apiHash = it }, label = { Text("api_hash") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            textStyle = Lunar.type.bodyMid.copy(textDirection = TextDirection.Ltr))
                        LunarButton(enabled = apiId.toIntOrNull() != null && apiHash.length >= 20, onClick = {
                            TgShield.setApi(ctx, apiId.toInt(), apiHash); hasApi = true; TgShield.start(ctx)
                        }) { Text("حفظ") }
                    }
                }
            } else {
                remember { TgShield.start(ctx) }
                val linked = TgShield.linked(ctx)
                when (state) {
                    "ready" -> {
                        Text("الحماية شغّالة على حسابك", color = Lunar.colors.accent, fontWeight = FontWeight.Bold)
                        val st = remember(busy) { TgShield.statusJson(ctx) }
                        val last = st.optJSONObject("last")
                        if (last != null && last.has("at")) Text(
                            "آخر مراجعة: ${last.optInt("chats")} شات، خرج من ${last.optJSONArray("left")?.length() ?: 0}، " +
                                "وشال ${last.optJSONArray("packs")?.length() ?: 0} حزمة ستيكرات. (المجموع من الأول: ${st.optInt("removed_total")})",
                            style = Lunar.type.bodySmall,
                        )
                        LunarButton(kind = ButtonKind.Soft, enabled = !busy, onClick = { run { TgShield.sweep(ctx).also { msg = it ?: "" }; null } }) { Text("راجع دلوقتي") }
                    }
                    "wait_phone", "wait_code" -> if (linked && TgShield.savedPhone(ctx).isNotBlank() && !TgShield.relinking(ctx) && state == "wait_phone") {
                        Text("⚠️ جلسة نوفا اتقفلت من تليجرام، فتليجرام واقف لحد ما ترجّعها.", color = Lunar.colors.danger)
                        LunarButton(onClick = { TgShield.relink(ctx); msg = "نوفا بيطلب الكود وهيكتبه لوحده أول ما يوصل…" }) { Text("رجّعها") }
                    } else if (TgShield.relinking(ctx) && state == "wait_code") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LunarSpinner(); Text("مستني كود تليجرام ونوفا هيكتبه لوحده…")
                        }
                        LunarField(input, { input = it }, label = { Text("أو اكتب الكود بنفسك") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        LunarButton(enabled = !busy && input.length >= 4, onClick = { run { TgShield.sendCode(input) } }) { Text("تأكيد") }
                    } else if (state == "wait_code") {
                        Text("تليجرام بعتلك كود (غالبًا جوه تليجرام نفسه). اكتبه هنا:")
                        LunarField(input, { input = it }, label = { Text("الكود") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        LunarButton(enabled = !busy && input.length >= 4, onClick = { run { TgShield.sendCode(input) } }) { Text("تأكيد") }
                    } else {
                        LunarField(input, { input = it }, label = { Text("رقم تليجرام (+20…)") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = Lunar.type.body.copy(textDirection = TextDirection.Ltr))
                        LunarButton(enabled = !busy && input.length >= 8, onClick = { run { TgShield.sendPhone(input) } }) { Text("ابعت الكود") }
                    }
                    "wait_password" -> {
                        Text("حسابك عليه كلمة سر (التحقق بخطوتين). اكتبها إنت هنا" +
                            (TgShield.codeHint.takeIf { it.isNotBlank() }?.let { " — التلميح: $it" } ?: ""))
                        LunarField(input, { input = it }, label = { Text("كلمة سر تليجرام") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            visualTransformation = PasswordVisualTransformation())
                        LunarButton(enabled = !busy && input.isNotEmpty(), onClick = { run { TgShield.sendPassword(input) } }) { Text("دخول") }
                    }
                    "wait_other" -> Text("وافق على الدخول من جهاز تاني عليه تليجرام، وبعدين ارجع هنا.")
                    "error" -> Text("مشكلة: ${TgShield.lastError}", color = Lunar.colors.danger)
                    else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LunarSpinner(); Text("بيوصل لتليجرام…")
                    }
                }
            }
            if (busy) LunarSpinner()
            if (msg.isNotEmpty()) Text(msg, style = Lunar.type.bodyMid)
            LaunchedEffect(Unit) { if (TgShield.linked(ctx)) TgShieldWorker.schedule(ctx) }
        }
    }
}
