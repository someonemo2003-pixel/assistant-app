package com.myassistant.app.health

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

object Health {
    private const val LIGHT_WORK = "light_tracking"

    fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    /** Every ~15 minutes: make sure blocking, focus, place tracking and prayer times are running. */
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SampleWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(LIGHT_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** One current location fix (network/GPS), or null. */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(ctx: Context, timeoutMs: Long = 20_000): Location? {
        if (!granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) && !granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        if (Build.VERSION.SDK_INT >= 30) {
            val d = CompletableDeferred<Location?>()
            lm.getCurrentLocation(provider, null, ctx.mainExecutor) { d.complete(it) }
            return withTimeoutOrNull(timeoutMs) { d.await() } ?: lm.getLastKnownLocation(provider)
        }
        return lm.getLastKnownLocation(provider)
    }
}

class SampleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        runCatching { com.myassistant.app.admin.DeviceOwner.enforce(ctx) }
        runCatching { com.myassistant.app.focus.Focus.apply(ctx) }
        runCatching { com.myassistant.app.places.PlaceTracker.start(ctx) } // restarts it if the system stopped it
        runCatching { com.myassistant.app.prayer.Prayers.scheduleNext(ctx) }
        return Result.success()
    }
}
