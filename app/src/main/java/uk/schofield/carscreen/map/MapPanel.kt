package uk.schofield.carscreen.map

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import uk.schofield.carscreen.ui.ActionButton
import uk.schofield.carscreen.ui.LocalPalette

/** Holds Google's map view and passes the screen's start/stop events on to it. */
private class MapHolder(context: Context) {
    val mapView: MapView
    private var started = false
    private var resumed = false
    private var destroyed = false

    init {
        try { MapsInitializer.initialize(context) } catch (_: Exception) {}
        mapView = MapView(context)
        mapView.onCreate(Bundle())
    }

    fun on(event: Lifecycle.Event) {
        if (destroyed) return
        when (event) {
            Lifecycle.Event.ON_START -> if (!started) { mapView.onStart(); started = true }
            Lifecycle.Event.ON_RESUME -> if (!resumed) { mapView.onResume(); resumed = true }
            Lifecycle.Event.ON_PAUSE -> if (resumed) { mapView.onPause(); resumed = false }
            Lifecycle.Event.ON_STOP -> if (started) { mapView.onStop(); started = false }
            else -> {}
        }
    }

    fun destroy() {
        if (destroyed) return
        on(Lifecycle.Event.ON_PAUSE)
        on(Lifecycle.Event.ON_STOP)
        mapView.onDestroy()
        destroyed = true
    }
}

/**
 * Google's map, following the car (the same map Google navigation uses).
 * Anything passed in [content] is drawn on top of it.
 */
@Composable
fun MapPanel(nightMode: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val holder = remember { MapHolder(context) }
    var map by remember { mutableStateOf<GoogleMap?>(null) }
    var following by remember { mutableStateOf(true) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> holder.on(event) }
        lifecycle.addObserver(observer)
        // Catch up if the screen is already running when the map appears.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) holder.on(Lifecycle.Event.ON_START)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) holder.on(Lifecycle.Event.ON_RESUME)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.destroy()
        }
    }

    LaunchedEffect(Unit) {
        holder.mapView.getMapAsync { m ->
            setUp(m) { following = false }
            map = m
        }
    }

    LaunchedEffect(map, nightMode) {
        map?.let { m ->
            try { m.setMapStyle(if (nightMode) MapStyleOptions(NIGHT_STYLE) else null) } catch (_: Exception) {}
        }
    }

    LaunchedEffect(map, following) {
        map?.let { m -> followCar(m, enabled = following) }
    }

    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) {
        AndroidView(factory = { holder.mapView }, modifier = Modifier.fillMaxSize())
        content()
        if (!following) {
            Box(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                ActionButton("Re-centre", primary = true) { following = true }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun setUp(map: GoogleMap, onStoppedFollowing: () -> Unit) {
    try {
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isMapToolbarEnabled = false
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isCompassEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        map.isTrafficEnabled = true
        map.isBuildingsEnabled = true
        map.isMyLocationEnabled = true
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(51.410, -0.305), 15f))
    } catch (_: Exception) {}
    // A drag or pinch by hand stops following until Re-centre is tapped.
    map.setOnCameraMoveStartedListener { reason ->
        if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) onStoppedFollowing()
    }
}

/** Keep the map centred on the car, pointing the way it is driving. */
@Suppress("DEPRECATION")
private fun followCar(map: GoogleMap, enabled: Boolean) {
    if (!enabled) { map.setOnMyLocationChangeListener(null); return }
    map.setOnMyLocationChangeListener { loc ->
        val pos = CameraPosition.Builder()
            .target(LatLng(loc.latitude, loc.longitude))
            .zoom(16f)
            .bearing(if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 2f) loc.bearing else map.cameraPosition.bearing)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 900, null)
    }
    map.myLocation?.let { loc ->
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16f))
    }
}

/** Google's standard dark map, for night mode. */
private const val NIGHT_STYLE = """
[
  {"elementType":"geometry","stylers":[{"color":"#242f3e"}]},
  {"elementType":"labels.text.fill","stylers":[{"color":"#d0d6de"}]},
  {"elementType":"labels.text.stroke","stylers":[{"color":"#1a222c"}]},
  {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#2b3644"}]},
  {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#263c3f"}]},
  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#38414e"}]},
  {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#212a37"}]},
  {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#746855"}]},
  {"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#1f2835"}]},
  {"featureType":"transit","elementType":"geometry","stylers":[{"color":"#2f3948"}]},
  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#17263c"}]},
  {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#7f93a8"}]}
]
"""
