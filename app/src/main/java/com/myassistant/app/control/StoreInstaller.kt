package com.myassistant.app.control

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import com.myassistant.app.admin.StoreApp
import com.myassistant.app.admin.StoreGate
import com.myassistant.app.admin.StoreRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Presses "Install" or "Update all" in Google Play for the owner. It knows only those two buttons: a price, terms, a
 * sign-in or anything it doesn't recognise is left on screen for him. Presses go to the button itself, never to a point on
 * the screen, so nothing else can be hit by mistake.
 */
internal object StoreInstaller {
    /** [UNSURE]: pressed, but the store never showed that it started. [NEEDS_USER]: nothing was pressed. */
    enum class Result { STARTED, NOTHING_TO_DO, UNSURE, NEEDS_USER, STOPPED }

    private val INSTALL = listOf("تثبيت", "Install")
    private val OPEN = listOf("فتح", "Open")
    private val CANCEL = listOf("إلغاء", "Cancel")
    private val UPDATE_ALL = listOf("تحديث الكل", "Update all")
    private val CANCEL_ALL = listOf("إلغاء الكل", "Cancel all")

    private const val DRIVE_MS = 60_000L
    /** How long the store stays open when the owner has to finish something himself. */
    private const val BY_HAND_MS = 10 * 60_000L

    suspend fun install(ctx: Context, app: StoreApp): Result {
        val page = Intent(Intent.ACTION_VIEW, "market://details?id=${app.pkg}".toUri())
        return drive(ctx, listOf(page), INSTALL, CANCEL, done = OPEN, app = app) { root, words ->
            // The app's own page (its name and publisher), and only the buttons in its own place on it.
            val publisher = labelled(root, app.publisher).minByOrNull { bounds(it).bottom }
            if (publisher == null || labelled(root, app.name).isEmpty()) null
            else ScreenNodes.exact(root, words).filter {
                val under = bounds(publisher).bottom
                StoreRules.isOwnButton(under, bounds(it).top, bounds(root).height()) && (words !== INSTALL || isMain(root, it, under))
            }
        }
    }

    /**
     * [button] is the page's main one: wide, with no other wide button (a price) and no advert label between it and the
     * publisher's name ([under]).
     */
    private fun isMain(root: AccessibilityNodeInfo, button: AccessibilityNodeInfo, under: Int): Boolean {
        val width = bounds(root).width()
        val own = bounds(clickable(button) ?: button)
        fun inTheWay(n: AccessibilityNodeInfo): Boolean {
            val b = bounds(n)
            if (b.bottom <= under || b.top >= own.top) return false
            val between = b.top >= under && b.bottom <= own.top
            if (between && n.isClickable && StoreRules.isMainButton(b.width(), width)) return true
            if (between && StoreRules.isAdLabel(ScreenNodes.nodeLabel(n))) return true
            return (0 until n.childCount).any { i -> n.getChild(i)?.let(::inTheWay) == true }
        }
        return StoreRules.isMainButton(own.width(), width) && !inTheWay(root)
    }

    suspend fun updateAll(ctx: Context): Result {
        // Play has no documented link to its updates page. This one is long-lived but not promised; without it, or if the
        // page looks different, the store is left open for the owner.
        val updates = Intent("com.google.android.finsky.VIEW_MY_DOWNLOADS")
        val home = ctx.packageManager.getLaunchIntentForPackage(StoreRules.PLAY)
        return drive(ctx, listOfNotNull(updates, home), UPDATE_ALL, CANCEL_ALL, done = emptyList(), find = ScreenNodes::exact)
    }

    /**
     * Opens the first page that works, presses the one [button] on it, and checks that [started] took its place. [find]
     * gives the buttons with one of the words, or null when this isn't the right page.
     */
    private suspend fun drive(
        ctx: Context, pages: List<Intent>, button: List<String>, started: List<String>, done: List<String>,
        app: StoreApp? = null,
        find: (AccessibilityNodeInfo, List<String>) -> List<AccessibilityNodeInfo>?,
    ): Result {
        var pressed = false
        try {
            return withContext(Dispatchers.Default) {
                StoreGate.openFor(ctx, DRIVE_MS)
                val opened = pages.any { i ->
                    runCatching { ctx.startActivity(i.setPackage(StoreRules.PLAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                }
                if (!opened) { StoreGate.close(ctx); return@withContext Result.STOPPED }

                val end = SystemClock.uptimeMillis() + 20_000
                while (SystemClock.uptimeMillis() < end) {
                    delay(400)
                    if (StoreGate.notNow(ctx) != null) { StoreGate.close(ctx); return@withContext if (pressed) Result.UNSURE else Result.STOPPED }
                    val s = ScreenService.current ?: continue
                    s.detailed(true)
                    val root = s.rootInActiveWindow?.takeIf { it.packageName?.toString() == StoreRules.PLAY } ?: continue
                    val buttons = find(root, button) ?: continue
                    // "Cancel" in place of the button: the download is on (from this press or an earlier one).
                    if (buttons.isEmpty() && !find(root, started).isNullOrEmpty()) {
                        pressed = true // Play already shows an active download. Keep its completion notice.
                        back(ctx)
                        return@withContext Result.STARTED
                    }
                    if (buttons.isEmpty() && done.isNotEmpty() && !find(root, done).isNullOrEmpty()) {
                        back(ctx)
                        return@withContext if (pressed) Result.STARTED else Result.NOTHING_TO_DO
                    }
                    if (pressed) continue
                    // Two install buttons means an advert or another app is on the page too: never guess between them.
                    if (buttons.size == 1) {
                        ensureActive()
                        pressed = press(buttons.first())
                    }
                }
                StoreGate.openFor(ctx, BY_HAND_MS)
                if (pressed) Result.UNSURE else Result.NEEDS_USER
            }
        } catch (e: Exception) {
            // Cancellation can also arrive as withContext hands the result back to the UI.
            StoreGate.close(ctx)
            if (!pressed && app != null) StoreGate.forget(ctx, app.pkg)
            throw e
        }
    }

    private fun labelled(root: AccessibilityNodeInfo, words: String) =
        root.findAccessibilityNodeInfosByText(words).filter { ScreenNodes.nodeLabel(it).equals(words, true) }

    private fun bounds(n: AccessibilityNodeInfo) = Rect().also { n.getBoundsInScreen(it) }

    private fun clickable(n: AccessibilityNodeInfo) =
        generateSequence(n) { it.parent }.take(4).firstOrNull { it.isClickable && it.isEnabled }

    private fun press(n: AccessibilityNodeInfo): Boolean =
        clickable(n)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

    /** Back to Nova's chat; the store goes on downloading behind it. */
    private fun back(ctx: Context) {
        StoreGate.close(ctx)
        runCatching {
            ctx.startActivity(
                Intent(ctx, com.myassistant.app.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }
}
