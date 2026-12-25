package com.myassistant.app.ui.universe

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * "كوني": the Pocket Universe look's own preferences, kept apart from the rest of Nova (prefs file `universe`).
 * Every value is Compose state, so the scene and the glass follow a change at once.
 */
@SuppressLint("StaticFieldLeak") // ctx is only ever the application context
object UniverseSettings {
    private const val PREFS = "universe"
    private var ctx: Context? = null

    /** How many stars, 0.4..1.6 (1 = the designed sky). */
    var starDensity by mutableFloatStateOf(1f); private set
    /** Scene and moon brightness, 0.6..1.3. */
    var brightness by mutableFloatStateOf(1f); private set
    /** Motion intensity, 0..1 (scales drift, parallax and orbit speed). */
    var motion by mutableFloatStateOf(0.8f); private set
    /** Glass opacity, 0.5..1 (1 = the most solid smoked glass). */
    var glassOpacity by mutableFloatStateOf(0.8f); private set
    /** Moon size, 0.7..1.4. */
    var moonSize by mutableFloatStateOf(1f); private set
    var body by mutableStateOf(CelestialBody.Moon); private set
    var background by mutableStateOf(SkyBackground.Classic); private set
    var pinMoon by mutableStateOf(false); private set
    var vehicle by mutableStateOf(OrbitVehicle.Rocket); private set
    var spacecraft by mutableStateOf(true); private set
    var spacecraftSpeed by mutableFloatStateOf(1f); private set
    var parallax by mutableStateOf(true); private set
    var gyroscope by mutableStateOf(false); private set
    var haptics by mutableStateOf(true); private set
    var reducedMotion by mutableStateOf(false); private set
    var batterySaver by mutableStateOf(false); private set

    /** The phone's animation scale is 0: nothing moves at all. */
    var systemStill by mutableStateOf(false); private set
    /** The phone's own battery saver is on. */
    var systemSaver by mutableStateOf(false); private set

    /** Effects are lowered (static matte glass, no animation loop): this look's saver or the phone's. */
    val saving: Boolean get() = batterySaver || systemSaver
    /** Direct gestures still work while the frame clock is stopped. */
    val still: Boolean get() = systemStill || saving || motion == 0f
    val calm: Boolean get() = reducedMotion || still

    // The retired ui/theme preference is deliberately ignored. Keep every Universe control in place.
    fun load(context: Context) {
        val c = context.applicationContext
        ctx = c
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        starDensity = p.getFloat("stars", 1f)
        brightness = p.getFloat("brightness", 1f)
        motion = p.getFloat("motion", 0.8f)
        glassOpacity = p.getFloat("glass", 0.8f)
        moonSize = p.getFloat("moonSize", 1f)
        body = CelestialBody.fromId(p.getString("body", null))
        background = SkyBackground.fromId(p.getString("background", null))
        pinMoon = p.getBoolean("pin", false)
        vehicle = OrbitVehicle.fromId(p.getString("orbitVehicle", null))
        spacecraft = p.getBoolean("craft", true)
        spacecraftSpeed = p.getFloat("craftSpeed", 1f)
        parallax = p.getBoolean("parallax", true)
        gyroscope = p.getBoolean("gyro", false)
        haptics = p.getBoolean("haptics", true)
        reducedMotion = p.getBoolean("reduced", false)
        batterySaver = p.getBoolean("saver", false)
        refreshSystem(c)
    }

    /** Reads the phone's animation scale and battery saver again (on start and on every resume). */
    fun refreshSystem(context: Context) {
        systemStill = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        systemSaver = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }

    private fun save(block: android.content.SharedPreferences.Editor.() -> Unit) {
        ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit(action = block)
    }

    fun changeStarDensity(v: Float) { starDensity = v.coerceIn(0.4f, 1.6f); save { putFloat("stars", starDensity) } }
    fun changeBrightness(v: Float) { brightness = v.coerceIn(0.6f, 1.3f); save { putFloat("brightness", brightness) } }
    fun changeMotion(v: Float) { motion = v.coerceIn(0f, 1f); save { putFloat("motion", motion) } }
    fun changeGlassOpacity(v: Float) { glassOpacity = v.coerceIn(0.5f, 1f); save { putFloat("glass", glassOpacity) } }
    fun changeMoonSize(v: Float) { moonSize = v.coerceIn(0.7f, 1.4f); save { putFloat("moonSize", moonSize) } }
    fun changeBody(value: CelestialBody) { body = value; save { putString("body", value.id) } }
    fun changeBackground(value: SkyBackground) {
        background = value
        save { putString("background", value.id) }
    }
    fun changePinMoon(v: Boolean) { pinMoon = v; save { putBoolean("pin", v) } }
    fun changeVehicle(value: OrbitVehicle) {
        vehicle = value
        save { putString("orbitVehicle", value.id) }
    }
    fun changeSpacecraft(v: Boolean) { spacecraft = v; save { putBoolean("craft", v) } }
    fun changeSpacecraftSpeed(v: Float) { spacecraftSpeed = v.coerceIn(0.25f, 3f); save { putFloat("craftSpeed", spacecraftSpeed) } }
    fun changeParallax(v: Boolean) { parallax = v; save { putBoolean("parallax", v) } }
    fun changeGyroscope(v: Boolean) { gyroscope = v; save { putBoolean("gyro", v) } }
    fun changeHaptics(v: Boolean) { haptics = v; save { putBoolean("haptics", v) } }
    fun changeReducedMotion(v: Boolean) { reducedMotion = v; save { putBoolean("reduced", v) } }
    fun changeBatterySaver(v: Boolean) { batterySaver = v; save { putBoolean("saver", v) } }
}
