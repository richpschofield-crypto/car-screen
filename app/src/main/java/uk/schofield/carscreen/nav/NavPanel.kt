package uk.schofield.carscreen.nav

import androidx.compose.foundation.background
import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.StylingOptions
import uk.schofield.carscreen.ui.LocalPalette
import uk.schofield.carscreen.drive.Drive
import uk.schofield.carscreen.map.RacingMap
import uk.schofield.carscreen.map.astraBitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import kotlinx.coroutines.flow.combine

/** Holds Google's navigation view and passes the screen's start/stop events on to it. */
private class NavHolder(context: Context, racing: Boolean) {
    val view = uk.schofield.carscreen.map.RacingMap.view(context, racing)
    private var started = false
    private var resumed = false
    private var destroyed = false

    init { view.onCreate(Bundle()) }

    fun on(event: Lifecycle.Event) {
        if (destroyed) return
        when (event) {
            Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
            Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
            Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
            Lifecycle.Event.ON_STOP -> if (started) { view.onStop(); started = false }
            else -> {}
        }
    }

    fun destroy() {
        if (destroyed) return
        on(Lifecycle.Event.ON_PAUSE)
        on(Lifecycle.Event.ON_STOP)
        view.onDestroy()
        destroyed = true
    }
}

/** Google's turn-by-turn map, with turn banners in Car Screen's orange and black. */
@Composable
fun NavPanel(modifier: Modifier = Modifier, ownDirections: Boolean = false, ownTrip: Boolean = false) {
    if (true) { androidx.compose.foundation.layout.Box(modifier.background(androidx.compose.ui.graphics.Color(0xFF8A9A8A))); return }
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val holder = remember(p.racing) { NavHolder(context, p.racing) }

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
        try {
            holder.view.setStylingOptions(
                StylingOptions()
                    .primaryDayModeThemeColor(android.graphics.Color.parseColor("#1A0A04"))
                    .secondaryDayModeThemeColor(android.graphics.Color.parseColor("#2A1408"))
                    .primaryNightModeThemeColor(android.graphics.Color.parseColor("#1A0A04"))
                    .secondaryNightModeThemeColor(android.graphics.Color.parseColor("#2A1408"))
                    .headerInstructionsTextColor(android.graphics.Color.parseColor("#FF6A2E"))
                    .headerDistanceValueTextColor(android.graphics.Color.parseColor("#FF6A2E"))
                    // Smaller writing, so Google's direction box (sized to fit it) covers less of the route.
                    .headerInstructionsFirstRowTextSize(20f)
                    .headerInstructionsSecondRowTextSize(15f)
                    .headerDistanceValueTextSize(18f)
                    .headerDistanceUnitsTextSize(13f)
                    .headerNextStepTextSize(14f)
            )
            if (p.racing) holder.view.setForceNightMode(com.google.android.libraries.navigation.ForceNightMode.FORCE_NIGHT)
            // Google's speedometer only showed km/h here; Car Screen shows its own speed instead.
            holder.view.setSpeedometerEnabled(false)
            holder.view.setSpeedLimitIconEnabled(true)
        } catch (_: Exception) {}
    }

    // Google's big direction box is hidden only while Car Screen's slim strip has live directions to show.
    LaunchedEffect(holder, ownDirections) {
        try { holder.view.setHeaderEnabled(!ownDirections) } catch (_: Exception) {}
    }
    // The same for Google's time and distance box at the bottom.
    LaunchedEffect(holder, ownTrip) {
        try { holder.view.setEtaCardEnabled(!ownTrip) } catch (_: Exception) {}
    }

    // Racing look: hide Google's flashing location dot and draw the silver Astra instead,
    // on Google's road-snapped position so it sits on the route line (GPS until that arrives).
    var map by remember(holder) { mutableStateOf<GoogleMap?>(null) }
    LaunchedEffect(holder) {
        if (!p.racing) return@LaunchedEffect
        try { holder.view.getMapAsync { m -> mainThread.post { RacingMap.keepDark(m); map = m } } } catch (_: Exception) {}
    }
    val car = remember(map) {
        val m = map
        if (m == null) null else try {
            m.isMyLocationEnabled = false
            holder.view.setRecenterButtonEnabled(false)
            val start = (Drive.snapped.value ?: Drive.location.value)?.let { LatLng(it.latitude, it.longitude) } ?: m.cameraPosition.target
            m.addMarker(
                MarkerOptions()
                    .position(start)
                    .icon(BitmapDescriptorFactory.fromBitmap(astraBitmap(context)))
                    .anchor(0.5f, 0.5f)
                    .flat(true)
                    .zIndex(10f)
            )
        } catch (_: Exception) { null }
    }
    DisposableEffect(car) { onDispose { try { car?.remove() } catch (_: Exception) {} } }
    LaunchedEffect(map, car) {
        val m = map ?: return@LaunchedEffect
        var first = true
        combine(Drive.snapped, Drive.location) { snapped, gps -> snapped ?: gps }.collect { loc ->
            // Google may switch its dot back on when guidance starts, so keep it off.
            try { if (m.isMyLocationEnabled) m.isMyLocationEnabled = false } catch (_: Exception) {}
            if (loc != null) { RacingMap.place(m, car, loc, follow = true, initial = first, aheadM = LOOK_AHEAD_M); first = false }
        }
    }

    androidx.compose.runtime.key(holder) { AndroidView(
        factory = { holder.view },
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) }
}

/** Centre the map this far ahead of the car, so it sits low on the screen with more road clear of the direction box. */
private const val LOOK_AHEAD_M = 110.0

private val mainThread = android.os.Handler(android.os.Looper.getMainLooper())
