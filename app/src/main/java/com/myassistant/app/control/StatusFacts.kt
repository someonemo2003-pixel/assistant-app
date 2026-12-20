package com.myassistant.app.control

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.myassistant.app.places.PlaceTracker
import com.myassistant.app.prayer.Prayer
import com.myassistant.app.prayer.Prayers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * True things about the user right now, read from the phone (calendar, prayer times, saved place, moving fast),
 * so a reply can say "in a meeting until 3" instead of inventing. Only facts, nothing guessed. Blocking.
 */
object StatusFacts {

    fun now(ctx: Context): List<String> {
        val out = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val tf = SimpleDateFormat("h:mm a", Locale.forLanguageTag("ar"))

        // Asleep (screen off for a while at night) — so replies can say so instead of guessing.
        SleepDetector.asleepSince(ctx, now)?.let { out += "The user is asleep (since ${tf.format(it)}) and will answer when they wake up" }

        // Calendar: what's on now, or starting within 90 minutes.
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            runCatching {
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                    ContentUris.appendId(it, now - 6 * 3_600_000L)
                    ContentUris.appendId(it, now + 90 * 60_000L)
                }.build()
                ctx.contentResolver.query(
                    uri,
                    arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY),
                    null, null, CalendarContract.Instances.BEGIN + " ASC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        if (c.getInt(3) == 1) continue
                        val title = c.getString(0).orEmpty().ifBlank { "ميعاد" }
                        val begin = c.getLong(1); val end = c.getLong(2)
                        when {
                            now in begin until end -> out += "In \"$title\" until ${tf.format(Date(end))}"
                            begin in now..(now + 90 * 60_000L) -> out += "\"$title\" starts at ${tf.format(Date(begin))}"
                        }
                    }
                }
            }
        }

        // Prayer: within the usual time it takes after the adhan.
        runCatching {
            val t = Prayers.times(ctx)
            Prayer.entries.forEach { p ->
                val at = t.at(p)
                if (now in at..(at + 20 * 60_000L)) out += "It's ${p.ar} time (adhan at ${tf.format(Date(at))}); the user may be praying"
            }
        }

        // Where: a saved place, or on the move.
        runCatching { PlaceTracker.currentPlace(ctx) }.getOrNull()?.let { out += "At their saved place \"$it\"" }
        if (runCatching { PlaceTracker.movingFast(ctx) }.getOrDefault(false)) out += "Moving fast right now (probably driving or on the road)"

        return out
    }
}
