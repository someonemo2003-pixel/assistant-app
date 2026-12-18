package com.myassistant.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.myassistant.app.admin.DeviceOwner
import com.myassistant.app.control.Permissions
import com.myassistant.app.setup.Setup
import kotlinx.coroutines.launch

/** First-run wizard for a new phone: name → brain key → permissions → what protection means → device owner → done. */
@Composable
fun SetupScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("setup", Context.MODE_PRIVATE) }
    var step by remember { mutableIntStateOf(prefs.getInt("step", 0)) }
    fun go(s: Int) { step = s; prefs.edit().putInt("step", s).apply() }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val total = 6

    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("إعداد نوفا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(progress = { (step + 1f) / total }, modifier = Modifier.fillMaxWidth())
            when (step) {
                0 -> NameStep { go(1) }
                1 -> KeyStep(tick, onBack = { go(0) }) { go(2) }
                2 -> PermStep(vm, tick, onBack = { go(1) }) { go(3) }
                3 -> ProtectionStep(tick, onBack = { go(2) }) { go(4) }
                4 -> OwnerStep(tick, onBack = { go(3) }) { go(5) }
                else -> DoneStep(onBack = { go(4) }) {
                    Setup.finish(ctx)
                    runCatching { DeviceOwner.seedDefaults(ctx) }
                    com.myassistant.app.core.Background.run(ctx, "إعداد التحكم الكامل") {
                        runCatching { DeviceOwner.protectSelf(ctx); DeviceOwner.enforce(ctx) }
                            .onFailure { com.myassistant.app.update.Reporter.report(ctx, "التحكم الكامل ما اتطبقش في الإعداد", it) }
                        com.myassistant.app.admin.BrowserPolicy.apply(ctx)
                    }
                    vm.setupDone = true
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Nav(onBack: (() -> Unit)?, nextLabel: String = "التالي", nextEnabled: Boolean = true, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onBack != null) OutlinedButton(onClick = onBack) { Text("رجوع") }
        Spacer(Modifier.weight(1f))
        Button(onClick = onNext, enabled = nextEnabled) { Text(nextLabel) }
    }
}

@Composable
private fun NameStep(onNext: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Setup.name(ctx)) }
    Text("أهلاً 👋", style = MaterialTheme.typography.titleLarge)
    Hint("نوفا مساعد شخصي على موبايلك: بيرد عليك، بيتحكم في الموبايل لما تطلب، وبيحميك من المحتوى الوحش. هنجهّزه مع بعض في 5 دقايق.")
    OutlinedTextField(name, { name = it }, label = { Text("اسمك") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Nav(null, nextEnabled = name.isNotBlank()) { Setup.setName(ctx, name); onNext() }
}

@Composable
private fun KeyStep(tick: Int, onBack: () -> Unit, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<String?>(null) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var saved by remember(tick) { mutableIntStateOf(Setup.keyedCount(ctx)) }

    Text("عقل نوفا", style = MaterialTheme.typography.titleLarge)
    Hint("نوفا بيفكّر بموديل ذكاء اصطناعي، ومحتاج مفتاح (API key) واحد على الأقل باسمك إنت. " +
        "دوس «هات مفتاح» يفتحلك الموقع، اعمل المفتاح وانسخه، وارجع الصقه هنا. الأحسن تعمل اتنين (Gemini و Groq) عشان لو واحد وقف التاني يكمّل.")
    if (saved > 0) Text("✅ عندك $saved شغالين", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    for (o in Setup.KEY_OPTIONS) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(o.title, style = MaterialTheme.typography.titleMedium)
                Hint(o.note)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { FileActions.openLink(ctx, o.url) }) { Text("هات مفتاح") }
                    TextButton(onClick = { open = o.id; key = ""; msg = "" }) { Text("الصق المفتاح") }
                }
                if (open == o.id) {
                    OutlinedTextField(
                        key, { key = it }, label = { Text("المفتاح") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy && key.isNotBlank(), onClick = {
                            busy = true; msg = "بجرّبه…"
                            scope.launch {
                                val err = Setup.saveKey(ctx, o.id, key)
                                busy = false
                                if (err == null) { msg = "✅ اشتغل"; open = null; saved = Setup.keyedCount(ctx) } else msg = err
                            }
                        }) { Text("جرّب واحفظ") }
                        if (busy) CircularProgressIndicator(Modifier.padding(4.dp))
                    }
                    if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Nav(onBack, nextEnabled = saved > 0, onNext = onNext)
}

@Composable
private fun PermStep(vm: AppViewModel, tick: Int, onBack: () -> Unit, onNext: () -> Unit) {
    val ctx = LocalContext.current
    var local by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { local++ }
    val important = remember(tick, local) {
        Permissions.all.filter { it.id in setOf("screen", "notif_read", "usage", "battery") }.map { it to it.isGranted(ctx) }
    }
    Text("الصلاحيات", style = MaterialTheme.typography.titleLarge)
    Hint("دوس على كل واحدة وفعّلها. لو «التحكم في الشاشة» أو «قراءة الإشعارات» قالك إنه إعداد مقيّد: " +
        "افتح معلومات التطبيق ← ⋮ فوق ← «السماح بالإعدادات المقيّدة» وارجع فعّله.")
    Button(onClick = { launcher.launch(Permissions.allRuntime()) }, modifier = Modifier.fillMaxWidth()) { Text("فعّل الصلاحيات العادية مرة واحدة") }
    for ((p, ok) in important) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text((if (ok) "✅ " else "") + p.title, style = MaterialTheme.typography.titleSmall)
                    Text(p.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!ok) FilledTonalButton(onClick = {
                    p.settingsIntent?.let { runCatching { ctx.startActivity(it(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        ?: launcher.launch(p.runtime.toTypedArray())
                }) { Text("فعّل") }
            }
        }
    }
    TextButton(onClick = { runCatching { ctx.startActivity(Permissions.appDetails(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {
        Text("افتح معلومات التطبيق")
    }
    TextButton(onClick = { vm.screen = Screen.Permissions }) { Text("باقي الصلاحيات") }
    Nav(onBack, nextEnabled = important.first().second, onNext = onNext)
}

@Composable
private fun ProtectionStep(tick: Int, onBack: () -> Unit, onNext: () -> Unit) {
    val ctx = LocalContext.current
    var agree by remember { mutableStateOf(false) }
    Text("الحماية", style = MaterialTheme.typography.titleLarge)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("اقرا كويس: دي نهائية ومفيهاش رجوع", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                "• فلتر عائلي على النت كله يمنع المواقع الإباحية، ومينفعش تغيّر الـDNS ولا تشغّل VPN.\n" +
                    "• Edge Canary بس هو المتصفح، وكل اللينكات بتفتح فيه. مفيش تصفح خفي ولا بروفايل جديد.\n" +
                    "• لو بحثت عن حاجة إباحية، الوضع الحازم يشتغل نص ساعة.\n" +
                    "• مفيش إعادة ضبط مصنع، ولا وضع آمن، ولا خيارات المطور، ولا مساحة تانية أو نسخ تطبيقات.\n" +
                    "• السوشيال (فيسبوك، انستجرام، سناب، ثريدز) والريلز والفيديوهات القصيرة والبث المباشر (تيك توك، لايكي، بيجو، " +
                    "تطبيقات المسلسلات القصيرة) محظورين، ومينفعش يتفتحوا ولا ساعة.\n" +
                    "• أنغامي وسبوتيفاي والشطرنج (التطبيق وأي موقع فيه chess) محظورين كمان.\n" +
                    "• نوفا نفسه مينفعش يتمسح ولا يتقفل.",
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    val canary = remember(tick) {
        runCatching { ctx.packageManager.getPackageInfo("com.microsoft.emmx.canary", 0); true }.getOrDefault(false)
    }
    if (canary) Text("✅ Edge Canary متسطّب", color = MaterialTheme.colorScheme.primary)
    else Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("نزّل Edge Canary الأول", style = MaterialTheme.typography.titleSmall)
            Hint("ده المتصفح الوحيد اللي هيفضل. لحد ما تنزّله، متصفحك الحالي هيفضل شغال.")
        }
        FilledTonalButton(onClick = {
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.microsoft.emmx.canary"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }) { Text("نزّله") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(agree, { agree = it })
        Text("فاهم إن الحماية دي نهائية، وأنا عايزها")
    }
    Nav(onBack, nextEnabled = agree, onNext = onNext)
}

@Composable
private fun OwnerStep(tick: Int, onBack: () -> Unit, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val owner = remember(tick) { DeviceOwner.isOwner(ctx) }
    Text("تفعيل الحماية (مرة واحدة من كمبيوتر)", style = MaterialTheme.typography.titleLarge)
    if (owner) {
        Text("✅ نوفا بقى مسؤول الجهاز، والحماية اتفعّلت.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    } else {
        Hint(
            "أندرويد مش بيسمح لأي برنامج يقفل الحاجات دي غير لو بقى «مسؤول الجهاز»، وده بيتعمل بأمر من كمبيوتر:\n\n" +
                "1. من الإعدادات ← الحسابات: اشيل كل الحسابات مؤقتًا (جوجل، سامسونج، واتساب بيزنس لو ليه حساب). " +
                "متقلقش، بترجع تضيفها بعدها والبيانات مش بتتمسح.\n" +
                "2. على سامسونج: امسح «المجلد الآمن» (Secure Folder) واقفل «Dual Messenger» لو شغالين.\n" +
                "3. فعّل خيارات المطور ← تصحيح USB، ووصّل الموبايل بالكمبيوتر.\n" +
                "4. على الكمبيوتر نزّل Platform Tools من جوجل، وافتح الفولدر واكتب الأمر ده:",
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)) {
            SelectionContainer {
                Text(Setup.OWNER_CMD, Modifier.padding(12.dp), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("cmd", Setup.OWNER_CMD))
            }) { Text("انسخ الأمر") }
            TextButton(onClick = { FileActions.shareText(ctx, Setup.OWNER_CMD) }) { Text("ابعته لنفسك") }
        }
        Hint("5. لو كتب Success ارجع هنا. لو قال إن فيه حسابات أو مستخدمين، يبقى لسه فيه حساب أو مساحة تانية، شيلها وجرّب تاني.\n" +
            "6. ضيف حساباتك تاني، واقفل تصحيح USB (نوفا هيقفله لوحده بعد كده).")
    }
    Spacer(Modifier.height(4.dp))
    Nav(onBack, nextLabel = if (owner) "التالي" else "هكمّلها بعدين", onNext = onNext)
}

@Composable
private fun DoneStep(onBack: () -> Unit, onFinish: () -> Unit) {
    Text("خلصنا ✅", style = MaterialTheme.typography.titleLarge)
    Hint(
        "• نوفا بيحدّث نفسه وقطعه لوحده. التحديث الكبير بينزل على الواي فاي، ولو مفيش واي فاي هيسألك.\n" +
            "• لو حصل عطل، نوفا بيسجّله على موبايلك بس، وبيحطّه في التقرير اللي بيوصلك في الشات كل ٣ أيام (نوع العطل ونسخة الموبايل بس، من غير كلامك ولا رسايلك).\n" +
            "• كلامك مع نوفا بيروح لشركة الذكاء الاصطناعي اللي مفتاحها عندك عشان ترد.\n" +
            "• إضافة نوفا في Edge: قول لنوفا «حدّث إضافة Edge» ونوفا يركّبها.\n" +
            "• أي حاجة عايزها، اطلبها منه بالكلام. وزرار ⚡ فيه اختصارات.",
    )
    Nav(onBack, nextLabel = "ابدأ", onNext = onFinish)
}
