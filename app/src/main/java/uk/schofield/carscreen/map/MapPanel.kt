package uk.schofield.carscreen.map

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import uk.schofield.carscreen.Crash
import uk.schofield.carscreen.drive.Drive
import uk.schofield.carscreen.ui.ActionButton
import uk.schofield.carscreen.ui.LocalPalette

/**
 * Holds a Google navigation view used as a plain map (no route, no turn banners).
 * It is the same map component the navigation screen uses, so the two never clash.
 */
private class MapHolder(context: Context, racing: Boolean) {
    val view = RacingMap.view(context, racing)
    private var started = false
    private var resumed = false
    private var destroyed = false

    init {
        view.onCreate(Bundle())
        try {
            view.setHeaderEnabled(false)
            view.setEtaCardEnabled(false)
            view.setTripProgressBarEnabled(false)
            view.setSpeedometerEnabled(false)
            view.setSpeedLimitIconEnabled(false)
            view.setRecenterButtonEnabled(false)
        } catch (_: Exception) {}
    }

    fun on(event: Lifecycle.Event) {
        if (destroyed) return
        try {
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { view.onStop(); started = false }
                else -> {}
            }
        } catch (_: Exception) {}
    }

    fun destroy() {
        if (destroyed) return
        on(Lifecycle.Event.ON_PAUSE)
        on(Lifecycle.Event.ON_STOP)
        try { view.onDestroy() } catch (_: Exception) {}
        destroyed = true
    }
}

/**
 * Google's map, following the car. Anything passed in [content] is drawn on top of it.
 * After a crash the map stays off for a few minutes (with a button to try again).
 */
@Composable
fun MapPanel(nightMode: Boolean, modifier: Modifier = Modifier, racing: Boolean = false, content: @Composable BoxScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) {
        if (true) { Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF8A9A8A))); content(); return@Box }
        if (Crash.recent()) {
            Column(
                Modifier.fillMaxSize().background(p.panel).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Map paused after a problem", color = p.text, fontSize = 16.sp, textAlign = TextAlign.Center)
                ActionButton("Try map again", primary = true) { Crash.mapRetried = true }
            }
        } else {
            LiveMap(nightMode, racing)
        }
        content()
    }
}

@Composable
private fun LiveMap(nightMode: Boolean, racing: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val holder = remember(racing) { MapHolder(context, racing) }
    var map by remember { mutableStateOf<GoogleMap?>(null) }
    var following by remember { mutableStateOf(true) }

    DisposableEffect(lifecycle, holder) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) holder.on(Lifecycle.Event.ON_START)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) holder.on(Lifecycle.Event.ON_RESUME)
        val observer = LifecycleEventObserver { _, event -> holder.on(event) }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.destroy()
        }
    }

    LaunchedEffect(holder) {
        map = null
        try {
            holder.view.getMapAsync { m ->
                mainThread.post {
                    if (racing) RacingMap.keepDark(m)
                    setUp(m, racing) { following = false }
                    map = m
                }
            }
        } catch (_: Exception) {}
    }

    LaunchedEffect(nightMode, holder) {
        try {
            holder.view.setForceNightMode(if (nightMode) ForceNightMode.FORCE_NIGHT else ForceNightMode.FORCE_DAY)
        } catch (_: Exception) {}
    }

    // In the Racing look your silver Astra is drawn over the location dot.
    val car = remember(map, racing) {
        val m = map
        if (m == null || !racing) null else try {
            m.addMarker(
                MarkerOptions()
                    .position(Drive.location.value?.let { LatLng(it.latitude, it.longitude) } ?: m.cameraPosition.target)
                    .icon(BitmapDescriptorFactory.fromBitmap(astraBitmap(context)))
                    .anchor(0.5f, 0.5f)
                    .flat(true)
                    .zIndex(10f)
            )
        } catch (_: Exception) { null }
    }
    DisposableEffect(car) { onDispose { try { car?.remove() } catch (_: Exception) {} } }

    LaunchedEffect(map, following, racing, car) {
        val m = map ?: return@LaunchedEffect
        if (racing) {
            // Racing look: Google's flashing blue dot is off, so the Astra and camera follow the tablet's GPS.
            try { m.setOnMyLocationChangeListener(null) } catch (_: Exception) {}
            Drive.location.value?.let { RacingMap.place(m, car, it, following, initial = true) }
            Drive.location.collect { loc -> if (loc != null) RacingMap.place(m, car, loc, following) }
        } else {
            try { followCar(m, following, racing, car) } catch (_: Exception) {}
        }
    }

    Box(Modifier.fillMaxSize()) {
        androidx.compose.runtime.key(holder) {
            AndroidView(factory = { holder.view }, modifier = Modifier.fillMaxSize())
        }
        if (!following) {
            Box(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                ActionButton("Re-centre", primary = true) { following = true }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun setUp(map: GoogleMap, racing: Boolean, onStoppedFollowing: () -> Unit) {
    try {
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isMapToolbarEnabled = false
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isCompassEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        map.isTrafficEnabled = true
        // In the Racing look the silver Astra shows where you are, so Google's pulsing blue dot is hidden.
        map.isMyLocationEnabled = !racing
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(51.410, -0.305), 15f))
        // A drag or pinch by hand stops following until Re-centre is tapped.
        map.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) mainThread.post { onStoppedFollowing() }
        }
    } catch (_: Exception) {}
}

private val mainThread = android.os.Handler(android.os.Looper.getMainLooper())

/** Keep the map centred on the car, pointing the way it is driving. */
@Suppress("DEPRECATION")
private fun followCar(map: GoogleMap, enabled: Boolean, racing: Boolean = false, car: Marker? = null) {
    val tilt = if (racing) 50f else 0f
    val zoom = if (racing) 17f else 16f
    if (!enabled) {
        // Still move the car marker when not following, so it stays on your position.
        map.setOnMyLocationChangeListener { loc -> mainThread.post { moveCar(car, loc) } }
        return
    }
    map.setOnMyLocationChangeListener { loc ->
        // Google's navigation map reports positions from a background thread, but the map
        // may only be moved from the main thread, so hand the move over to it.
        mainThread.post {
            try {
                val bearing = if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 2f) loc.bearing else map.cameraPosition.bearing
                moveCar(car, loc)
                val pos = CameraPosition.Builder().target(LatLng(loc.latitude, loc.longitude)).zoom(zoom).bearing(bearing).tilt(tilt).build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 900, null)
            } catch (_: Exception) {}
        }
    }
    val loc = map.myLocation
    val target = loc?.let { LatLng(it.latitude, it.longitude) } ?: map.cameraPosition.target
    map.moveCamera(CameraUpdateFactory.newCameraPosition(
        CameraPosition.Builder().target(target).zoom(zoom).bearing(map.cameraPosition.bearing).tilt(tilt).build()
    ))
    loc?.let { moveCar(car, it) }
}

private fun moveCar(car: Marker?, loc: android.location.Location) {
    if (car == null) return
    try {
        car.position = LatLng(loc.latitude, loc.longitude)
        if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 2f) car.rotation = loc.bearing
    } catch (_: Exception) {}
}
