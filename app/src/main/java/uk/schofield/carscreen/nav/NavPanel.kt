package uk.schofield.carscreen.nav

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
fun NavPanel(modifier: Modifier = Modifier) {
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
            )
            if (p.racing) holder.view.setForceNightMode(com.google.android.libraries.navigation.ForceNightMode.FORCE_NIGHT)
            holder.view.setSpeedometerEnabled(true)
            holder.view.setSpeedLimitIconEnabled(true)
        } catch (_: Exception) {}
    }

    androidx.compose.runtime.key(holder) { AndroidView(
        factory = { holder.view },
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) }
}
