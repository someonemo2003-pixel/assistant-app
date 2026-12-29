package com.myassistant.app.control

import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.myassistant.app.R
import com.myassistant.app.admin.StoreRules
import com.myassistant.app.ui.lunar.Lunar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Nova's own screen over Google Play for the seconds it presses a button there, so the store isn't seen or touched. It
 * is only ever over Play's own full pages: any other app, a payment window or a call takes it down at once. It leaves the
 * status and navigation bars free, and it goes by itself after [MAX_MS] whatever happens.
 */
internal class StoreCover(private val service: ScreenService) {
    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null // main thread only

    @Volatile private var working = false

    /** The window in front is a page of the store Nova knows, not a question or a payment. */
    @Volatile var ownPage = false

    /** Goes up with every window that comes to the front, so a look at the screen can tell that it is out of date. */
    @Volatile var windows = 0
        private set

    /** The phone locked over the store in the middle of a job: leave the store when it is back, if nothing else comes first. */
    @Volatile private var leaveWhenBack = false

    fun begin() {
        ownPage = false
        leaveWhenBack = false
        working = true
    }

    fun leaveWhenBack() { leaveWhenBack = true }

    /**
     * Does [act] only if nothing came to the front since the look numbered [look] (false otherwise). On the main thread,
     * where windows are announced, so none can slip in between the check and the press.
     */
    suspend fun ifStill(look: Int, act: () -> Boolean): Boolean =
        withContext(Dispatchers.Main.immediate) { look == windows && act() }

    /** The job is over. [afterMs] lets Nova's chat come up first, so the store doesn't flash in between. */
    fun end(afterMs: Long) {
        working = false
        ownPage = false
        main.postDelayed({ if (!working) remove() }, afterMs)
    }

    /** A window came to the front (every one, before any other guard has its say). */
    fun onWindow(pkg: String?, className: String?, paneChange: Boolean) {
        if (pkg == null || pkg == "com.android.systemui") return
        // A part of the same page changed, or a short message passed: still the same window.
        if (paneChange || className?.startsWith("android.widget.Toast") == true) return
        // Nova's own screens (its prayer lock, focus) count like any other app's; this cover isn't one of them.
        if (pkg == service.packageName && className?.startsWith("com.myassistant.") != true) return
        windows++
        if (pkg != StoreRules.PLAY) { ownPage = false; leaveWhenBack = false; remove(); return }
        val page = StoreRules.isStorePage(className)
        if (working) {
            ownPage = page
            if (page) show() else remove()
        } else if (leaveWhenBack) {
            leaveWhenBack = false
            if (StoreRules.mayReturn(front(), page)) StoreInstaller.openNova(service)
        }
    }

    /** From the job's own look at the screen, taken when [windows] was [look]. */
    fun set(on: Boolean, look: Int) = main.post { if (!on) remove() else if (look == windows) show() }

    /** A call is on or ringing: nothing of Nova's covers the screen. */
    private fun calling() = service.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL

    fun remove() {
        val v = view ?: return
        view = null
        runCatching { service.getSystemService(WindowManager::class.java).removeViewImmediate(v) }
    }

    // Window events may arrive after another app has already taken focus.
    private fun front() = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()

    private fun show() {
        if (!working || !StoreRules.mayCover(front(), ownPage, calling())) { remove(); return }
        if (view != null) return
        val v = runCatching { build() }.getOrNull() ?: return
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Without focus, Back, Home and Nova's reading of the store go on working under it.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE,
        )
        if (runCatching { service.getSystemService(WindowManager::class.java).addView(v, lp) }.isFailure) return
        view = v
        main.postDelayed({ if (view === v) remove() }, MAX_MS)
        watchForCalls(v)
    }

    /** A call can ring without any window of its own coming to the front. */
    private fun watchForCalls(v: View) {
        main.postDelayed({ if (view === v) { if (calling()) remove() else watchForCalls(v) } }, 200)
    }

    private fun build(): View {
        val density = service.resources.displayMetrics.density
        fun line(words: String, size: Float, color: Color) = TextView(service).apply {
            text = words
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color.toArgb())
            typeface = ResourcesCompat.getFont(service, R.font.plex_arabic_medium)
        }
        return LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Lunar.colors.sky.toArgb())
            isClickable = true // swallows taps, so nothing in the store is pressed by accident
            val icon = (40 * density).toInt()
            addView(ImageView(service).apply { setImageResource(R.drawable.ic_store_download); setColorFilter(Lunar.colors.silver.toArgb()) }, LinearLayout.LayoutParams(icon, icon))
            addView(
                line("نوفا بتجهّز التنزيل", 20f, Lunar.colors.text),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = (16 * density).toInt() },
            )
            addView(line("ثواني وهرجعك للشات", 15f, Lunar.colors.textMuted))
        }
    }

    private companion object {
        const val MAX_MS = 30_000L
    }
}
