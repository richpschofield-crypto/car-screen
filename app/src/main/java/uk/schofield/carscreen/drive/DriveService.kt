package uk.schofield.carscreen.drive

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import uk.schofield.carscreen.MainActivity
import uk.schofield.carscreen.R

/** Shared driving state, read by the app screens and the floating panel. */
object Drive {
    /** True while Car Screen itself is on screen; the floating panel only shows when it isn't. */
    val appVisible = MutableStateFlow(true)
    private var screensShowing = 0
    fun screenStarted() { screensShowing++; appVisible.value = true }
    fun screenStopped() { screensShowing = maxOf(0, screensShowing - 1); appVisible.value = screensShowing > 0 }
    private val _speedKmh = MutableStateFlow<Double?>(null)
    val speedKmh: StateFlow<Double?> = _speedKmh
    internal fun setSpeed(v: Double?) { _speedKmh.value = v }

    /** Latest GPS fix, for drawing the car on the Racing map. */
    private val _location = MutableStateFlow<android.location.Location?>(null)
    val location: StateFlow<android.location.Location?> = _location
    internal fun setLocation(v: android.location.Location) { _location.value = v }

    /** Google's road-snapped position while navigating (keeps the car on the route line). */
    private val _snapped = MutableStateFlow<android.location.Location?>(null)
    val snapped: StateFlow<android.location.Location?> = _snapped
    fun setSnapped(v: android.location.Location?) { _snapped.value = v }

    fun start(context: Context) {
        try {
            context.startForegroundService(Intent(context, DriveService::class.java))
        } catch (_: Exception) {
            // Not allowed right now (e.g. started from the background); the app will try again next time it opens.
        }
    }
}

/**
 * Keeps GPS speed, speed limits and camera alerts running while you're in Google Maps,
 * and shows the small floating panel over other apps.
 */
class DriveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var lm: LocationManager
    private var panel: FloatingPanel? = null
    private var tone: ToneGenerator? = null
    private var lastFixAt = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastFixAt = SystemClock.elapsedRealtime()
            Drive.setSpeed(if (location.hasSpeed()) location.speed * 3.6 else null)
            Drive.setLocation(location)
            RoadInfo.onLocation(location, scope)
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { Drive.setSpeed(null) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        RoadInfo.loadStoredCameras(applicationContext, scope)
        startGps()
        uk.schofield.carscreen.trip.TripLog.run(applicationContext, scope)
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 100) } catch (_: Exception) { null }
        RoadInfo.onCameraAlert = { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 700) }
        // Over the limit near a camera: a quicker double beep.
        RoadInfo.onSpeedingAlert = {
            scope.launch {
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
                delay(350)
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
            }
        }

        scope.launch {
            combine(Drive.appVisible, Drive.speedKmh, RoadInfo.state) { visible, speed, road -> Triple(visible, speed, road) }
                .collect { (visible, speed, road) ->
                    if (!visible && Settings.canDrawOverlays(this@DriveService)) {
                        val p = panel ?: FloatingPanel(this@DriveService).also { panel = it }
                        p.show()
                        p.update(speed, road)
                    } else {
                        panel?.hide()
                    }
                }
        }
        // Forget a speed that has gone stale (no GPS fix for 5 seconds).
        scope.launch {
            while (true) {
                delay(2000)
                if (Drive.speedKmh.value != null && SystemClock.elapsedRealtime() - lastFixAt > 5000) Drive.setSpeed(null)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    @SuppressLint("MissingPermission")
    private fun startGps() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        } catch (_: Exception) {}
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Driving", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Car Screen")
            .setContentText("Showing your speed and speed limits")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try { lm.removeUpdates(listener) } catch (_: Exception) {}
        panel?.hide()
        panel = null
        RoadInfo.onCameraAlert = null
        RoadInfo.onSpeedingAlert = null
        tone?.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object { private const val CHANNEL = "driving" }
}
