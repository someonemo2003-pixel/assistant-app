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
    /**
     * [UNSURE]: pressed, but the store never showed that it started. [NEEDS_USER]: nothing was pressed. [LEFT]: the owner
     * went to another app before the press.
     */
    enum class Result { STARTED, NOTHING_TO_DO, UNSURE, NEEDS_USER, LEFT, STOPPED }

    /** What happened, and whether a page of the store is still [open] in front of the owner. */
    class Done(val result: Result, val open: Boolean = false)

    private val INSTALL = listOf("تثبيت", "Install")
    private val OPEN = listOf("فتح", "Open")
    private val CANCEL = listOf("إلغاء", "Cancel")
    private val UPDATE_ALL = listOf("تحديث الكل", "Update all")
    private val CANCEL_ALL = listOf("إلغاء الكل", "Cancel all")

    private const val DRIVE_MS = 60_000L

    /** [newRequest]: nothing asked for this app before, so if it is stopped before the press nothing is on its way. */
    suspend fun install(ctx: Context, app: StoreApp, newRequest: Boolean): Done {
        val page = Intent(Intent.ACTION_VIEW, "market://details?id=${app.pkg}".toUri())
        return drive(ctx, listOf(page), INSTALL, CANCEL, done = OPEN, app = app, newRequest = newRequest) { root, words ->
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

    suspend fun updateAll(ctx: Context): Done {
        // Play has no documented link to its updates page. This one is long-lived but not promised; without it, or if the
        // page looks different, nothing is pressed and the owner is told.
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
        app: StoreApp? = null, newRequest: Boolean = false,
        find: (AccessibilityNodeInfo, List<String>) -> List<AccessibilityNodeInfo>?,
    ): Done {
        val cover = ScreenService.current?.storeCover ?: return Done(Result.STOPPED)
        var pressedAt = 0L
        cover.begin()
        try {
            return withContext(Dispatchers.Default) {
                fun unfinished(notPressed: Result) = Done(if (pressedAt > 0) Result.UNSURE else notPressed)

                StoreGate.openFor(ctx, DRIVE_MS)
                val opened = pages.any { i ->
                    runCatching { ctx.startActivity(i.setPackage(StoreRules.PLAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                }
                if (!opened) return@withContext Done(Result.STOPPED)

                val openedAt = SystemClock.uptimeMillis()
                var seen = false
                var away = 0
                while (!StoreRules.outOfTime(openedAt, pressedAt, SystemClock.uptimeMillis())) {
                    delay(400)
                    if (StoreGate.notNow(ctx) != null) {
                        // Usually the phone locked: the store is still there behind the lock screen.
                        cover.leaveWhenBack()
                        return@withContext unfinished(Result.STOPPED)
                    }
                    val s = ScreenService.current ?: continue
                    s.detailed(true)
                    val look = cover.windows
                    val root = s.rootInActiveWindow ?: continue
                    val front = root.packageName?.toString()
                    if (front != StoreRules.PLAY) {
                        // Another app is in front. Twice in a row after the store was there: the owner left it.
                        cover.set(false, look)
                        if (seen && front != "com.android.systemui" && ++away >= 2) return@withContext unfinished(Result.LEFT)
                        continue
                    }
                    seen = true
                    away = 0
                    val buttons = find(root, button)
                    val on = pressedAt > 0 && app != null && startedUnderName(root, app)
                    val already = buttons != null && buttons.isEmpty() && !find(root, started).isNullOrEmpty()
                    val ready = buttons != null && buttons.isEmpty() && done.isNotEmpty() && !find(root, done).isNullOrEmpty()
                    // The button itself proves the page. A window that came up while this was being read makes it out of date.
                    if (!cover.ifStill(look) { if (!buttons.isNullOrEmpty()) cover.ownPage = true; cover.ownPage }) {
                        cover.set(false, look)
                        continue
                    }
                    cover.set(true, look)
                    // "Cancel" in place of the button: the download is on (from this press or an earlier one).
                    if (already || on) {
                        if (pressedAt == 0L) pressedAt = SystemClock.uptimeMillis() // Keep an earlier download's notice too.
                        cover.ifStill(look) { leave(ctx) }
                        return@withContext Done(Result.STARTED)
                    }
                    if (ready) {
                        cover.ifStill(look) { leave(ctx) }
                        return@withContext Done(if (pressedAt > 0) Result.STARTED else Result.NOTHING_TO_DO)
                    }
                    if (buttons == null || pressedAt > 0) continue
                    // Two install buttons means an advert or another app is on the page too: never guess between them.
                    if (buttons.size == 1) {
                        ensureActive()
                        // Noted with the press itself: "Stop" can arrive before this gets back here.
                        cover.ifStill(look) { (StoreGate.notNow(ctx) == null && press(buttons.first())).also { if (it) pressedAt = SystemClock.uptimeMillis() } }
                    }
                }
                if (!seen) return@withContext Done(Result.STOPPED)
                val left = StoreRules.leavesAfter(pressedAt > 0, StoreGate.locked(ctx)) &&
                    withContext(Dispatchers.Main.immediate) { leave(ctx) }
                Done(if (pressedAt > 0) Result.UNSURE else Result.NEEDS_USER, open = !left && front() == StoreRules.PLAY)
            }
        } catch (e: Exception) {
            // Cancellation can also arrive as withContext hands the result back to the UI.
            if (pressedAt == 0L && app != null && newRequest) StoreGate.forget(ctx, app.pkg)
            leave(ctx) // "Stop" must not leave him in the store either.
            throw e
        } finally {
            StoreGate.close(ctx)
            cover.end(afterMs = 400)
        }
    }

    /** While it downloads, Play may show the progress where the publisher's name was: then "Cancel" is under the app's name. */
    private fun startedUnderName(root: AccessibilityNodeInfo, app: StoreApp): Boolean {
        val name = labelled(root, app.name).minByOrNull { bounds(it).bottom } ?: return false
        fun under(words: List<String>) = ScreenNodes.exact(root, words)
            .any { StoreRules.isOwnButton(bounds(name).bottom, bounds(it).top, bounds(root).height()) }
        // With "Install" still there, a "Cancel" belongs to a question and not to a download.
        return under(CANCEL) && !under(INSTALL)
    }

    private fun front(): String? = runCatching { ScreenService.current?.rootInActiveWindow?.packageName?.toString() }.getOrNull()

    private fun labelled(root: AccessibilityNodeInfo, words: String) =
        root.findAccessibilityNodeInfosByText(words).filter { ScreenNodes.nodeLabel(it).equals(words, true) }

    private fun bounds(n: AccessibilityNodeInfo) = Rect().also { n.getBoundsInScreen(it) }

    private fun clickable(n: AccessibilityNodeInfo) =
        generateSequence(n) { it.parent }.take(4).firstOrNull { it.isClickable && it.isEnabled }

    private fun press(n: AccessibilityNodeInfo): Boolean =
        clickable(n)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

    /**
     * Back to Nova's chat; the store goes on downloading behind it. The front window is looked at again first: only a page
     * of the store is ever left, never another app. False when it wasn't one.
     */
    private fun leave(ctx: Context): Boolean {
        val now = front()
        if (!StoreRules.mayReturn(now, ScreenService.current?.storeCover?.ownPage == true)) return false
        return openNova(ctx)
    }

    fun openNova(ctx: Context): Boolean = runCatching {
        ctx.startActivity(
            Intent(ctx, com.myassistant.app.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }.isSuccess
}
