package com.myassistant.app.ui.universe

/** All five surfaces are unit spheres. The projected orbit and ship set the outer limit. */
enum class CelestialBody(val id: String, val label: String) {
    Moon("moon", "القمر"),
    Ice("ice", "جليد"),
    Copper("copper", "نحاس"),
    Giant("giant", "عملاق"),
    Ocean("ocean", "محيط");

    fun extent(orbit: Float = 1.55f) = maxOf(1.95f, orbit + 0.4f)

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Moon
    }
}
