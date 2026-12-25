package com.myassistant.app.ui.universe

import com.myassistant.app.R
import kotlin.math.PI
import kotlin.math.floor

/** This choice is independent of the saved moon, sky and spacecraft motion switch. */
enum class OrbitVehicle(val id: String, val label: String, val thumbnail: Int) {
    Rocket("rocket", "الصاروخ", R.drawable.orb_rocket),
    Station("iss", "محطة الفضاء الدولية", R.drawable.orb_iss),
    Hubble("hubble", "تلسكوب هابل", R.drawable.orb_hubble),
    Discovery("discovery", "مكوك ديسكفري", R.drawable.orb_discovery);

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Rocket
    }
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
