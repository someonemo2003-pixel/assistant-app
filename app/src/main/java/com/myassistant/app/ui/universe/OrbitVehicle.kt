package com.myassistant.app.ui.universe

import com.myassistant.app.R
import kotlin.math.PI
import kotlin.math.floor

/** This choice is independent of the saved moon, sky and spacecraft motion switch. */
enum class OrbitVehicle(val id: String, val label: String, val thumbnail: Int, internal val exhaust: Exhaust? = null) {
    Rocket("rocket", "الصاروخ", R.drawable.orb_rocket),
    Station("iss", "محطة الفضاء الدولية", R.drawable.orb_iss),
    Hubble("hubble", "تلسكوب هابل", R.drawable.orb_hubble),
    Discovery("discovery", "مكوك ديسكفري", R.drawable.orb_discovery),
    Rahhal("rahhal", "الرحّال", R.drawable.orb_rahhal, Exhaust(1f, 1f, 0f)),
    Shaheen("shaheen", "شاهين", R.drawable.orb_shaheen, Exhaust(0.6f, 0.5f, 1f));

    /** The red rockets are real meshes that turn freely. The others are the original rocket or a sheet of views. */
    internal val mesh get() = exhaust != null

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Rocket
    }
}

/** A red rocket's flame next to the original one: its length, its width and how blue it burns, 0..1. */
internal class Exhaust(val length: Float, val width: Float, val cool: Float) {
    /** What the flame throws on the tail. */
    val light get() = floatArrayOf(1f - 0.7f * cool, 0.62f + 0.13f * cool, 0.36f + 0.64f * cool)
}

/** A cycle contains 48 different views. Interpolate the closing interval back to view zero. */
internal object OrbitViews {
    const val SIZE = 320
    const val COLUMNS = 8
    const val COUNT = 48

    fun position(angle: Float): Float {
        val turns = angle.toDouble() / (2.0 * PI)
        return ((turns - floor(turns)) * COUNT).toFloat() % COUNT
    }

    fun left(index: Int) = (index % COLUMNS * SIZE).toFloat()
    fun top(index: Int) = (index / COLUMNS * SIZE).toFloat()
}
