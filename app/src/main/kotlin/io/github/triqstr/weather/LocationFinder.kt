package io.github.triqstr.weather

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.annotation.TargetApi

private const val RECENT_ENOUGH_NANOS = 60 * 60 * 1_000_000_000L // one hour

/** Asks the phone where it is, once. It never follows the person around. */
@TargetApi(Build.VERSION_CODES.R)
class LocationFinder(private val activity: Activity) {
    private val manager = activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val cancel = CancellationSignal()

    val allowed: Boolean
        get() = activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    val turnedOn: Boolean get() = manager.isLocationEnabled

    /** Calls [found] with the approximate location, or with null if the phone cannot tell. */
    fun find(found: (Location?) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) return found(null)

        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER).firstOrNull { it in manager.allProviders }
            ?: return found(null)
        // Android gives up by itself after about 30 seconds.
        manager.getCurrentLocation(provider, cancel, activity.mainExecutor) { location ->
            found(location ?: manager.getLastKnownLocation(provider)?.takeIf(::isRecent))
        }
    }

    fun stop() = cancel.cancel()

    private fun isRecent(location: Location) =
        SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < RECENT_ENOUGH_NANOS
}
