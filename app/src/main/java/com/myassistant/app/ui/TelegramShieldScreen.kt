package com.myassistant.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("🛡️ حماية تليجرام", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "نوفا بيدخل على حساب تليجرام بتاعك (زي تليجرام الكمبيوتر) وكل ساعة:\n" +
                    "• يشغّل فلتر المحتوى الحساس على الحساب كله، حتى على الكمبيوتر.\n" +
                    "• يخرج من القنوات والجروبات اللي تليجرام عاملها +18 أو اسمها إباحي، ويحظر البوتات اللي زيها.\n" +
                    "• يشيل حزم الستيكرات الإباحية.\n" +
                    "مش بيقرا رسايل حد، والذكاء الاصطناعي ملوش دخل بالحساب. ولو الجلسة اتقفلت من تليجرام، تليجرام بيقف لحد ما تربطه تاني.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!hasApi) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("محتاج مفتاح تطبيق تليجرام (مرة واحدة)", style = MaterialTheme.typography.titleSmall)
                        Text("ادخل my.telegram.org برقمك ← API development tools ← اعمل تطبيق (أي اسم) ← انسخ api_id و api_hash.",
                            style = MaterialTheme.typography.bodySmall)
                        FilledTonalButton(onClick = { FileActions.openLink(ctx, "https://my.telegram.org/apps") }) { Text("افتح my.telegram.org") }
                        OutlinedTextField(apiId, { apiId = it }, label = { Text("api_id") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(apiHash, { apiHash = it }, label = { Text("api_hash") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
                        Button(enabled = apiId.toIntOrNull() != null && apiHash.length >= 20, onClick = {
                            TgShield.setApi(ctx, apiId.toInt(), apiHash); hasApi = true; TgShield.start(ctx)
                        }) { Text("حفظ") }
                    }
                }
            } else {
                remember { TgShield.start(ctx) }
                val linked = TgShield.linked(ctx)
                when (state) {
                    "ready" -> {
                        Text("✅ الحماية شغالة على حسابك", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        val st = remember(busy) { TgShield.statusJson(ctx) }
                        val last = st.optJSONObject("last")
                        if (last != null && last.has("at")) Text(
                            "آخر مراجعة: ${last.optInt("chats")} شات، خرج من ${last.optJSONArray("left")?.length() ?: 0}، " +
                                "وشال ${last.optJSONArray("packs")?.length() ?: 0} حزمة ستيكرات. (المجموع من الأول: ${st.optInt("removed_total")})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilledTonalButton(enabled = !busy, onClick = { run { TgShield.sweep(ctx).also { msg = it ?: "" }; null } }) { Text("راجع دلوقتي") }
                    }
                    "wait_phone", "wait_code" -> if (linked && TgShield.savedPhone(ctx).isNotBlank() && !TgShield.relinking(ctx) && state == "wait_phone") {
                        Text("⚠️ جلسة نوفا اتقفلت من تليجرام، فتليجرام واقف لحد ما ترجّعها.", color = MaterialTheme.colorScheme.error)
                        Button(onClick = { TgShield.relink(ctx); msg = "نوفا بيطلب الكود وهيكتبه لوحده أول ما يوصل…" }) { Text("رجّعها") }
                    } else if (TgShield.relinking(ctx) && state == "wait_code") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(); Text("مستني كود تليجرام ونوفا هيكتبه لوحده…")
                        }
                        OutlinedTextField(input, { input = it }, label = { Text("أو اكتب الكود بنفسك") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Button(enabled = !busy && input.length >= 4, onClick = { run { TgShield.sendCode(input) } }) { Text("تأكيد") }
                    } else if (state == "wait_code") {
                        Text("تليجرام بعتلك كود (غالبًا جوه تليجرام نفسه). اكتبه هنا:")
                        OutlinedTextField(input, { input = it }, label = { Text("الكود") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Button(enabled = !busy && input.length >= 4, onClick = { run { TgShield.sendCode(input) } }) { Text("تأكيد") }
                    } else {
                        OutlinedTextField(input, { input = it }, label = { Text("رقم تليجرام (+20…)") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                        Button(enabled = !busy && input.length >= 8, onClick = { run { TgShield.sendPhone(input) } }) { Text("ابعت الكود") }
                    }
                    "wait_password" -> {
                        Text("حسابك عليه كلمة سر (التحقق بخطوتين). اكتبها إنت هنا" +
                            (TgShield.codeHint.takeIf { it.isNotBlank() }?.let { " — التلميح: $it" } ?: ""))
                        OutlinedTextField(input, { input = it }, label = { Text("كلمة سر تليجرام") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            visualTransformation = PasswordVisualTransformation())
                        Button(enabled = !busy && input.isNotEmpty(), onClick = { run { TgShield.sendPassword(input) } }) { Text("دخول") }
                    }
                    "wait_other" -> Text("وافق على الدخول من جهاز تاني عليه تليجرام، وبعدين ارجع هنا.")
                    "error" -> Text("مشكلة: ${TgShield.lastError}", color = MaterialTheme.colorScheme.error)
                    else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(); Text("بيوصل لتليجرام…")
                    }
                }
            }
            if (busy) CircularProgressIndicator()
            if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { vm.screen = Screen.Chat }) { Text("رجوع للشات") }
            remember { if (TgShield.linked(ctx)) TgShieldWorker.schedule(ctx); 0 }
        }
    }
}
