package com.myassistant.app.ui.lunar

import android.content.Context
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * Nova's ready-made looks. Each one is complete in itself and is picked, not edited: Settings → المظهر.
 * The choice is saved and switches the whole app at once. A new look is one more entry here, one more
 * [Palette]/[TypeSet]/[ShapeSet] in Lunar.kt and, where its layout differs, its own branch in the components.
 */
enum class NovaTheme(val id: String, val label: String, val blurb: String) {
    LunarSoul("lunar", "Lunar Soul", "ليل فضي وقمر هادي، ورسايل في فقاعات تحت سما فيها نجوم."),
    Harbor("harbor", "الميناء", "ميناء تحت قمر دهبي، والمحادثة شكلها دفتر عربي."),
    /** Needs Android 13 (its moon and spacecraft are drawn with AGSL shaders): hidden and refused below that. */
    Universe("universe", "كون صغير", "كون صغير في جيبك: قمر حقيقي الطور وصاروخ صغير بيلف حواليه، وزجاج مطفي."),
}

object Themes {
    private const val PREFS = "ui"
    private const val KEY = "theme"

    private var state by mutableStateOf(NovaTheme.LunarSoul)

    /** The look in use. Reading it inside a composable recomposes when it changes. */
    val current: NovaTheme get() = state

    /** True while the Harbor look is in use: the components that are drawn differently branch on it. */
    val harbor: Boolean get() = state == NovaTheme.Harbor

    /** True while the Pocket Universe look is in use (never below Android 13, which it needs). */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    val universe: Boolean get() = state == NovaTheme.Universe && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** Whether this phone can show [theme] (Pocket Universe needs Android 13). */
    fun available(theme: NovaTheme): Boolean =
        theme != NovaTheme.Universe || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** Reads the saved choice; call once at start-up. A look this phone can't show falls back to Lunar Soul. */
    fun load(ctx: Context) {
        val id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        state = NovaTheme.entries.firstOrNull { it.id == id }?.takeIf { available(it) } ?: NovaTheme.LunarSoul
        if (state == NovaTheme.Universe) com.myassistant.app.ui.universe.UniverseSettings.load(ctx)
    }

    fun set(ctx: Context, theme: NovaTheme) {
        if (!available(theme)) return
        if (theme == NovaTheme.Universe) com.myassistant.app.ui.universe.UniverseSettings.load(ctx)
        state = theme
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, theme.id) }
    }
}
