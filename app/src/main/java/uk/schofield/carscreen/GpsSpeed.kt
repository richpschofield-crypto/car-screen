package uk.schofield.carscreen

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Speed from the tablet's own GPS, used when the OBD plug isn't connected. */
class GpsSpeed(context: Context) {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val _kmh = MutableStateFlow<Double?>(null)
    val kmh: StateFlow<Double?> = _kmh
    private var lastFixAt = 0L
    private var started = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastFixAt = SystemClock.elapsedRealtime()
            _kmh.value = if (location.hasSpeed()) location.speed * 3.6 else null
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { _kmh.value = null }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            started = true
        } catch (e: Exception) {
            _kmh.value = null
        }
    }

    /** Current GPS speed in km/h if there has been a fix in the last 5 seconds, else null. */
    fun freshKmh(): Double? =
        if (SystemClock.elapsedRealtime() - lastFixAt <= 5000) _kmh.value else null

    /** Forget a reading that has gone stale (no fix for 5 seconds). */
    fun expireIfStale() {
        if (_kmh.value != null && SystemClock.elapsedRealtime() - lastFixAt > 5000) _kmh.value = null
    }

    fun stop() {
        if (started) lm.removeUpdates(listener)
        started = false
    }
}
