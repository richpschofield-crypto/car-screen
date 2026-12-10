package uk.schofield.carscreen.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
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
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import uk.schofield.carscreen.ui.ActionButton
import uk.schofield.carscreen.ui.LocalPalette

/** Holds the map view and passes the screen's start/stop events on to it. */
private class MapHolder(context: Context) {
    val mapView: MapView
    private var started = false
    private var resumed = false
    private var destroyed = false
    var locationActive = false

    init {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
        mapView = MapView(context, options)
        mapView.onCreate(null)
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
 * The OpenStreetMap map that follows the car. Anything passed in [content] is drawn on top of it.
 */
@Composable
fun MapPanel(nightMode: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val holder = remember { MapHolder(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var following by remember { mutableStateOf(true) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> holder.on(event) }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.destroy()
        }
    }

    LaunchedEffect(nightMode) {
        holder.mapView.getMapAsync { m ->
            map = m
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.setStyle(Style.Builder().fromJson(MapStyle.json(nightMode))) { style ->
                followCar(context, holder, m, style, nightMode) { following = false }
                following = true
            }
        }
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
                ActionButton("Re-centre", primary = true) {
                    map?.locationComponent?.cameraMode = CameraMode.TRACKING_GPS
                    following = true
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun followCar(
    context: Context,
    holder: MapHolder,
    map: MapLibreMap,
    style: Style,
    nightMode: Boolean,
    onStoppedFollowing: () -> Unit,
) {
    try {
        val puck = Color.parseColor(MapStyle.puckColour(nightMode))
        val options = LocationComponentOptions.builder(context)
            .foregroundTintColor(puck)
            .foregroundStaleTintColor(puck)
            .bearingTintColor(puck)
            .accuracyAlpha(0f)
            .build()
        val lc = map.locationComponent
        if (!holder.locationActive) {
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationComponentOptions(options)
                    .useDefaultLocationEngine(true)
                    .build()
            )
            lc.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                override fun onCameraTrackingDismissed() { onStoppedFollowing() }
                override fun onCameraTrackingChanged(currentMode: Int) {}
            })
            holder.locationActive = true
            map.moveCamera(CameraUpdateFactory.zoomTo(16.0))
        } else {
            lc.applyStyle(options)
        }
        lc.isLocationComponentEnabled = true
        lc.cameraMode = CameraMode.TRACKING_GPS
        lc.renderMode = RenderMode.GPS
    } catch (_: Exception) {
        // Location not available yet; the map still shows.
    }
}
