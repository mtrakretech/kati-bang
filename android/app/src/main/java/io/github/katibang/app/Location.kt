package io.github.katibang.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.location.LocationManagerCompat

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

object Locator {
    fun allowed(context: Context) =
        LOCATION_PERMISSIONS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Ask every enabled provider at once and take the first answer; fall back to the last
     * known place. Answers on the main thread, once.
     */
    @SuppressLint("MissingPermission")
    fun find(context: Context, done: (Location?, String) -> Unit) {
        if (!allowed(context)) return done(null, "Location permission is needed.")
        val manager = context.getSystemService(LocationManager::class.java)
        if (!LocationManagerCompat.isLocationEnabled(manager)) return done(null, "Turn on location in your phone, then try again.")
        val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        val last = manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        val handler = Handler(Looper.getMainLooper())
        val cancel = CancellationSignal()
        var finished = false
        var waiting = providers.size
        fun finish(location: Location?) {
            if (finished) return
            finished = true
            cancel.cancel()
            handler.removeCallbacksAndMessages(null)
            val found = location ?: last
            done(found, if (found == null) "Could not find your location. Try near a window." else "")
        }
        // GPS indoors can take very long.
        handler.postDelayed({ finish(null) }, 15_000)
        if (providers.isEmpty()) return finish(null)
        for (provider in providers) {
            runCatching {
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, context.mainExecutor) { location ->
                    waiting--
                    if (location != null || waiting == 0) finish(location)
                }
            }.onFailure {
                waiting--
                if (waiting == 0) finish(null)
            }
        }
    }

    /** Move to the nearest city; returns it through `done`, or a message. */
    fun apply(context: Context, done: (City?, String) -> Unit) = find(context) { location, message ->
        val city = location?.let { nearest(Repository.cities(context), it.latitude, it.longitude) }
        if (city != null) Prefs(context).city = city.id
        done(city, message)
    }
}
