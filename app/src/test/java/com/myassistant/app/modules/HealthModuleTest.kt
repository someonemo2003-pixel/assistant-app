package com.myassistant.app.modules

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Runs the real modules/health/main.js with empty, partial and broken data: nothing it returns may print
 *  "undefined", "null" or "NaN", averages skip empty days, and old saves still load. */
class HealthModuleTest {

    private val source = File("../modules/health/main.js").readText()

    /** A fake app: module storage as JSON strings (like SharedPreferences), settings and the phone's nights. */
    private class FakeApp(var days: String? = null, var nights: String = "[]") {
        val notified = mutableListOf<String>()
        fun bridge() = ModuleScript.Bridge { _, name, json ->
            val a = JSONObject(json)
            when (name) {
                "storage.get" -> if (a.optString("key") == "days") days ?: "null" else "null"
                "storage.set" -> { if (a.optString("key") == "days") days = a.opt("value")?.toString(); "true" }
                "settings.get" -> when (a.optString("key")) { "ask" -> "true"; "time" -> "\"00:00\""; else -> "null" }
                "phone.nights" -> nights
                "notify" -> { notified += a.optString("title"); "true" }
                else -> "{}"
            }
        }
    }

    private fun day(back: Long): String = LocalDate.now().minusDays(back).toString()
    private fun ms(back: Long, hour: Int, minute: Int = 0): Long =
        LocalDate.now().minusDays(back).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val readers = listOf(
        "statusText" to "{}", "weekTool" to "{}", "page_data" to "{}",
        "checkinTool" to "{}", "page_meals" to "{}", "page_full" to "{}", "page_full" to "{\"value\":\"bogus\"}",
    )

    private fun assertClean(app: FakeApp, case: String) {
        fun undefinedSaved() = Regex("undefined").findAll(app.days.orEmpty()).count()
        val before = undefinedSaved() // old broken saves are kept as they are, just never shown
        val s = ModuleScript("health", source, app.bridge())
        for ((fn, args) in readers) {
            val out = s.invoke(fn, args)
            for (bad in listOf("undefined", "null", "NaN")) {
                assertFalse("$case: $fn($args) printed $bad: $out", out.contains(bad))
            }
        }
        s.invoke("tick")
        assertEquals("$case: saved a new undefined", before, undefinedSaved())
    }

    @Test fun emptyStorageNeverPrintsUndefined() {
        assertClean(FakeApp(days = null), "no key")
        assertClean(FakeApp(days = "{}"), "empty object")
        assertClean(FakeApp(days = "[]", nights = "{\"error\":\"no usage access\"}"), "array + nights error")
        assertClean(FakeApp(days = "\"broken\"", nights = "null"), "string")
        val s = ModuleScript("health", source, FakeApp().bridge())
        assertEquals("آخر 7 أيام: لسه مفيش بيانات", s.invoke("statusText"))
        val w = JSONObject(s.invoke("page_data")).getJSONObject("week")
        assertEquals("—", w.getString("avgMeals"))
        assertEquals(0, w.getInt("light") + w.getInt("full") + w.getInt("heavy"))
    }

    @Test fun partialDataNeverPrintsUndefined() {
        val days = JSONObject()
            .put(day(1), JSONObject().put("fullness", "heavy"))                       // fullness only
            .put(day(2), JSONObject().put("meals", "2").put("at", 1))                  // meals only (old save)
            .put(day(3), JSONObject().put("asked", 1))                                 // asked, never answered
            .put(day(4), JSONObject().put("meals", "undefined").put("fullness", "x"))  // broken old values
            .put(day(5), JSONObject().put("meals", 3).put("fullness", "light"))        // number, not text
            .put(day(6), "nonsense")
        val nights = JSONArray()
            .put(JSONObject().put("start", ms(1, 23)).put("end", ms(0, 6, 30)))        // last night: 7.5 h
            .put(JSONObject().put("start", ms(2, 23)))                                 // no end
            .put(JSONObject().put("end", ms(2, 7)))                                    // no start
            .put(JSONObject().put("start", "x").put("end", "y"))
            .put(JSONObject.NULL)
        val app = FakeApp(days.toString(), nights.toString())
        assertClean(app, "partial")

        val s = ModuleScript("health", source, FakeApp(days.toString(), nights.toString()).bridge())
        val page = JSONObject(s.invoke("page_data"))
        val w = page.getJSONObject("week")
        assertEquals(1, w.getInt("heavy"))
        assertEquals(1, w.getInt("light"))
        assertEquals(0, w.getInt("full"))
        assertEquals("2.5", w.getString("avgMeals")) // (2 + 3) / 2: the days with no meals are skipped
        val sleep = page.getJSONObject("sleep")
        assertEquals("7.5", sleep.getJSONObject("last").getString("h"))
        assertEquals("7.5", sleep.getString("avg"))   // only the one real night counts
        assertEquals("آخر 7 أيام: جاوبت 2 · زيادة 1 مرات", s.invoke("statusText"))
        val week = s.invoke("weekTool")
        assertTrue(week, week.contains("\"meals\":2") && week.contains("\"sleep_hours\":7.5"))
    }

    @Test fun savedKeysStillLoadAndSaveCleanly() {
        val old = JSONObject().put(day(2), JSONObject().put("meals", "3").put("fullness", "full").put("at", 1)).toString()
        val app = FakeApp(old)
        val s = ModuleScript("health", source, app.bridge())
        val d = JSONObject(s.invoke("page_data")).getJSONArray("days")
        val two = (0 until d.length()).map { d.getJSONObject(it) }.first { it.getString("day") == day(2).substring(5) }
        assertEquals("3", two.getString("meals"))
        assertEquals("🟡", two.getString("dot"))
        // A tap with no value used to save the text "undefined"; now it saves nothing.
        s.invoke("page_meals", "{}")
        assertFalse(app.days.orEmpty().contains("undefined"))
        s.invoke("page_meals", "{\"value\":\"4\"}")
        assertTrue(JSONObject(app.days!!).toString().contains("\"meals\":\"4\""))
        assertTrue(JSONObject(app.days!!).has(day(2))) // the old day is kept
    }
}
