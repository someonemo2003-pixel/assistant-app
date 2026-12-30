package com.myassistant.app.ui

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.myassistant.app.admin.DeviceOwner
import com.myassistant.app.admin.StoreApp
import com.myassistant.app.admin.StoreGate
import com.myassistant.app.admin.StoreRules
import com.myassistant.app.control.StoreInstaller
import com.myassistant.app.control.StoreInstaller.Result
import com.myassistant.app.tools.hasUsageAccess
import com.myassistant.app.update.AppUpdates
import com.myassistant.app.update.Reporter
import com.myassistant.app.update.UpdateFailed
import com.myassistant.app.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// /download and /update. Only the owner's own typing gets here: neither is a tool the AI can call, so words planted in an
// email or a page can't install anything.

private const val STORE = "🛍️ المتجر"
private const val UPDATE = Updater.LABEL
private const val CHOICES_MS = 10 * 60_000L

/** The apps the last /download asked about, so "/download 2" can answer it. */
internal class StoreChoices(val apps: List<StoreApp>, private val at: Long = System.currentTimeMillis()) {
    fun get(answer: String): StoreApp? =
        if (System.currentTimeMillis() - at > CHOICES_MS) null else answer.toIntOrNull()?.let { apps.getOrNull(it - 1) }
}

/** Runs one store job; while Nova is busy with anything else it is told to wait. False when it didn't run or was stopped. */
private suspend fun AppViewModel.storeJob(from: String, work: suspend (Application) -> Unit): Boolean {
    if (!StoreGate.job.tryLock()) { say("لسه شغال في المتجر على اللي قبلها، استنى تخلص.", from); return false }
    try {
        if (!alone("شغال في المتجر…") { work(getApplication()) }) { say("نوفا لسه شغال على اللي قبلها، استنى يخلص.", from); return false }
    } catch (e: CancellationException) {
        say("وقفت الشغل في المتجر.", from)
        throw e
    } catch (e: Exception) {
        say("ما كملتش: ${e.message ?: e.javaClass.simpleName}", from)
    } finally {
        StoreGate.job.unlock()
    }
    return true
}

/** "/download <app>": finds it, asks if there's any doubt, and has the store install it. Alone, it locks or unlocks the store. */
internal fun AppViewModel.download(words: String) {
    // The lock question waits for an answer, so it must not hold up the store.
    viewModelScope.launch { if (words.isBlank()) storeLock(getApplication()) else find(words.trim()) }
}

private suspend fun AppViewModel.find(query: String) = storeJob(STORE) { app ->
    val chosen = storeChoices?.get(query)
    storeChoices = null
    if (chosen != null) { install(app, chosen); return@storeJob }
    if (query.length == 1 && query[0].isDigit()) { say("الاختيارات دي قدمت. اكتب /download واسم التطبيق تاني.", STORE); return@storeJob }

    val pkg = StoreRules.packageIn(query)
    if (DeviceOwner.refuses(app, pkg, query)) { say("«$query» ممنوع على الموبايل ده، فمش هنزّله.", STORE); return@storeJob }
    say("بدوّر على «$query» في المتجر…", STORE)
    val found = runCatching { StoreGate.search(pkg ?: query) }.getOrElse {
        if (it is CancellationException) throw it
        say("مقدرتش أدوّر في المتجر دلوقتي. اتأكد من النت، أو ابعتلي /download ولينك التطبيق من Google Play.", STORE)
        return@storeJob
    }.filter { pkg == null || it.pkg == pkg }.filterNot { DeviceOwner.refuses(app, it.pkg, it.name) }

    when (val p = if (pkg != null && found.isNotEmpty()) StoreRules.Pick.One(found.first()) else StoreRules.pick(query, found)) {
        is StoreRules.Pick.One -> install(app, p.app)
        is StoreRules.Pick.Ask -> {
            storeChoices = StoreChoices(p.apps)
            say(
                "تقصد أنهي تطبيق؟\n" + p.apps.mapIndexed { i, a -> "${i + 1}. ${a.name} (${a.publisher})" }.joinToString("\n") +
                    "\n\nاكتب /download ورقمه، زي: /download 1", STORE,
            )
        }
        StoreRules.Pick.None -> say("مالقيتش «$query» في المتجر.", STORE)
    }
}

/** How the owner gets to the store himself. */
private fun byHand(app: Application) =
    if (StoreGate.locked(app)) "عشان تكمّل بإيدك، اكتب /download لوحدها وافتح المتجر." else "افتح المتجر وكمّل بإيدك."

private suspend fun AppViewModel.install(app: Application, a: StoreApp) {
    if (DeviceOwner.refuses(app, a.pkg, a.name)) { say("«${a.name}» ممنوع على الموبايل ده، فمش هنزّله.", STORE); return }
    if (StoreGate.has(app, a.pkg)) { say("«${a.name}» متسطب عندك بالفعل.", STORE); return }
    StoreGate.notNow(app)?.let { say(it, STORE); return }
    val new = StoreGate.expect(app, a)
    // Nothing was pressed this time. An earlier download of the same app may still be on, and its notice stays.
    fun nothingPressed() { if (new) StoreGate.forget(app, a.pkg) }
    val done = StoreInstaller.install(app, a, new)
    when (done.result) {
        Result.STARTED -> say("«${a.name}» بينزل دلوقتي. هقولك أول ما يتسطب.", STORE)
        Result.UNSURE -> say(
            if (done.open) "دوست «تثبيت» لـ«${a.name}» بس المتجر ما أكدش إنه بدأ. بص عليه قدامك، يمكن بيسأل على حاجة."
            else "دوست «تثبيت» لـ«${a.name}» بس المتجر ما أكدش إنه بدأ. هقولك أول ما يتسطب. لو ما نزلش، شوفه بإيدك في المتجر.", STORE,
        )
        Result.NEEDS_USER -> {
            val why = "يا إما بفلوس، يا إما المتجر بيسأل على حاجة، يا إما الصفحة مش واضحة"
            if (!done.open) nothingPressed()
            say(
                if (done.open) "فتحتلك صفحة «${a.name}» بس مادوستش: $why. كمّلها إنت."
                else "ما نزّلتش «${a.name}»: $why. ${byHand(app)}", STORE,
            )
        }
        Result.LEFT -> { nothingPressed(); say("خرجت من المتجر قبل ما أدوس «تثبيت» لـ«${a.name}». اكتب /download تاني لما تحب.", STORE) }
        Result.NOTHING_TO_DO -> { StoreGate.forget(app, a.pkg); say("«${a.name}» متسطب عندك بالفعل.", STORE) }
        Result.STOPPED -> { nothingPressed(); say(StoreGate.notNow(app) ?: "مقدرتش أفتح Google Play.", STORE) }
    }
}

private suspend fun AppViewModel.storeLock(app: Application) {
    // One question at a time: a second one would take the first one's place.
    if (busy || confirmRequest != null) { say("استنى أخلّص اللي في إيدي، وبعدها اكتب /download تاني.", STORE); return }
    if (StoreGate.locked(app)) {
        if (askConfirm("المتجر مقفول. تحب تفتحه تاني وتستخدمه بإيدك عادي؟")) {
            StoreGate.setLocked(app, false)
            say("المتجر اتفتح. عشان تقفله تاني اكتب /download لوحدها.", STORE)
        } else say("تمام، المتجر لسه مقفول. اكتب /download واسم التطبيق لما تعوز تنزّل.", STORE)
        return
    }
    // Without it Nova can't tell a store opened by hand from one a payment app opened, so the lock would do nothing.
    if (!hasUsageAccess(app)) {
        say("القفل محتاج إذن «الوصول إلى بيانات الاستخدام» لنوفا من إعدادات الموبايل. فعّله واكتب /download تاني.", STORE)
        return
    }
    val yes = askConfirm(
        "أقفل Google Play؟ لو فتحته بإيدك هخرّجك منه، وتنزّل بـ /download واسم التطبيق. الأيقونة هتفضل ظاهرة، " +
            "والمتجر هيفضل شغال في الخلفية عشان التحديثات وتطبيقات الدفع. تقدر ترجّعه في أي وقت بـ /download لوحدها.",
    )
    if (!yes) { say("تمام، المتجر مفتوح زي ما هو. للتنزيل اكتب /download واسم التطبيق.", STORE); return }
    StoreGate.setLocked(app, true)
    say("المتجر اتقفل 🔒 جرّب دلوقتي تطبيقات الدفع بتاعتك. لو أي واحد فيهم اتأثر، اكتب /download لوحدها وافتح المتجر.", STORE)
}

/**
 * "/update": every app through the store, then Nova itself. Nova is last because installing its update closes it, and
 * outside the store job because that install waits for the job to end.
 */
internal fun AppViewModel.updateEverything() {
    viewModelScope.launch {
        val app: Application = getApplication()
        val ran = storeJob(UPDATE) {
            withContext(Dispatchers.IO) { AppUpdates.rememberOnce(app) }
            val busyNow = StoreGate.notNow(app)
            if (busyNow != null) { say(busyNow, UPDATE); return@storeJob }
            val done = StoreInstaller.updateAll(app)
            say(
                when (done.result) {
                    Result.STARTED -> "المتجر بدأ يحدّث كل التطبيقات. هقولك الصبح إيه اللي اتحدّث."
                    Result.NOTHING_TO_DO -> "كل التطبيقات متحدّثة."
                    Result.UNSURE -> if (done.open) "دوست «تحديث الكل» بس المتجر ما أكدش إنه بدأ. بص عليه قدامك، يمكن بيسأل على حاجة."
                    else "دوست «تحديث الكل» بس المتجر ما أكدش إنه بدأ. هقولك الصبح إيه اللي اتحدّث."
                    Result.NEEDS_USER -> "مالقيتش زرار «تحديث الكل». ممكن يكون كله متحدّث أصلًا، أو المتجر سأل على حاجة. " +
                        if (done.open) "شوف المتجر قدامك." else byHand(app)
                    Result.LEFT -> "خرجت من المتجر قبل ما أدوس «تحديث الكل». اكتب /update تاني لما تحب."
                    Result.STOPPED -> StoreGate.notNow(app) ?: "مقدرتش أفتح Google Play."
                },
                UPDATE,
            )
        }
        if (!ran || StoreGate.isNovaUpdating) return@launch
        awaitSaved()
        say("بدوّر على تحديث لنوفا…", UPDATE)
        say(
            runCatching { Updater.checkAndInstall(app, tellChat = true) }.getOrElse {
                if (it is CancellationException) throw it
                Reporter.report(app, "تحديث نوفا فشل", it)
                "ما قدرتش أحدّث نوفا. " + ((it as? UpdateFailed)?.message ?: "حصل خطأ ومقدرتش أحدد سببه.")
            },
            UPDATE,
        )
    }
}
