package com.myassistant.app.ui.lunar

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Nova's ready-made looks. Each one is complete in itself and is picked, not edited: Settings → المظهر.
 * The choice is saved and switches the whole app at once. A new look is one more entry here, one more
 * [Palette]/[TypeSet]/[ShapeSet] in Lunar.kt and, where its layout differs, its own branch in the components.
 */
enum class NovaTheme(val id: String, val label: String, val blurb: String) {
    LunarSoul("lunar", "Lunar Soul", "ليل فضي وقمر هادي، ورسايل في فقاعات تحت سما فيها نجوم."),
    Harbor("harbor", "الميناء", "ميناء تحت قمر دهبي، والمحادثة شكلها دفتر عربي."),
}

object Themes {
    private const val PREFS = "ui"
    private const val KEY = "theme"

    private var state by mutableStateOf(NovaTheme.LunarSoul)

    /** The look in use. Reading it inside a composable recomposes when it changes. */
    val current: NovaTheme get() = state

    /** True while the Harbor look is in use: the components that are drawn differently branch on it. */
    val harbor: Boolean get() = state == NovaTheme.Harbor

    /** Reads the saved choice; call once at start-up. */
    fun load(ctx: Context) {
        val id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        state = NovaTheme.entries.firstOrNull { it.id == id } ?: NovaTheme.LunarSoul
    }

    fun set(ctx: Context, theme: NovaTheme) {
        state = theme
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.id).apply()
    }
}
