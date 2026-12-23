package uk.schofield.carscreen.nav

import android.app.Activity
import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import com.google.android.libraries.navigation.NavigationApi
import com.google.android.libraries.navigation.Navigator
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.AlternateRoutesStrategy
import com.google.android.libraries.navigation.RoutingOptions
import com.google.android.libraries.navigation.Waypoint
import java.util.Locale

enum class NavStatus { IDLE, STARTING, FINDING, ROUTING, GUIDING, ARRIVED, FAILED }

data class NavState(
    val status: NavStatus = NavStatus.IDLE,
    val destination: String? = null,
    val message: String? = null,
)

/**
 * Google turn-by-turn navigation inside Car Screen (Google Navigation SDK).
 * Voice is off so it never talks over the radio.
 */
object GoogleNav {
    private val _state = MutableStateFlow(NavState())
    val state: StateFlow<NavState> = _state
    private var navigator: Navigator? = null
    private var arrivalAdded = false

    /** Get Google's navigator, showing Google's one-off terms screen the first time. */
    private fun withNavigator(activity: Activity, ready: (Navigator) -> Unit) {
        navigator?.let { TurnFeed.register(activity, it); ready(it); return }
        NavigationApi.getNavigator(activity, object : NavigationApi.NavigatorListener {
            override fun onNavigatorReady(nav: Navigator) {
                navigator = nav
                nav.setAudioGuidance(Navigator.AudioGuidance.SILENT)
                listenForSnappedLocation(activity)
                TurnFeed.register(activity, nav)
                if (!arrivalAdded) {
                    nav.addArrivalListener {
                        nav.stopGuidance()
                        _state.value = _state.value.copy(status = NavStatus.ARRIVED, message = "You have arrived")
                    }
                    arrivalAdded = true
                }
                ready(nav)
            }

            override fun onError(errorCode: Int) {
                val why = when (errorCode) {
                    NavigationApi.ErrorCode.NOT_AUTHORIZED -> "Google didn't accept the map key"
                    NavigationApi.ErrorCode.TERMS_NOT_ACCEPTED -> "Google's terms weren't accepted"
                    NavigationApi.ErrorCode.NETWORK_ERROR -> "No internet connection"
                    NavigationApi.ErrorCode.LOCATION_PERMISSION_MISSING -> "Location permission is off"
                    else -> "Navigation couldn't start (code $errorCode)"
                }
                _state.value = _state.value.copy(status = NavStatus.FAILED, message = why)
            }
        })
    }

    /** Find the place by address or postcode, then route there and start guidance. */
    suspend fun start(activity: Activity, destination: String) {
        _state.value = NavState(NavStatus.FINDING, destination)
        val place = withContext(Dispatchers.IO) { geocode(activity, destination) }
        if (place == null) {
            _state.value = NavState(NavStatus.FAILED, destination, "Couldn't find \"$destination\"")
            return
        }
        _state.value = NavState(NavStatus.STARTING, destination)
        withNavigator(activity) { nav ->
            _state.value = NavState(NavStatus.ROUTING, destination)
            val waypoint = Waypoint.builder()
                .setLatLng(place.first, place.second)
                .setTitle(destination)
                .build()
            // Only the route in use: no grey alternatives with their "quicker" or "slower" labels.
            val options = RoutingOptions().alternateRoutesStrategy(AlternateRoutesStrategy.SHOW_NONE)
            nav.setDestination(waypoint, options).setOnResultListener { status ->
                if (status == Navigator.RouteStatus.OK) {
                    nav.startGuidance()
                    _state.value = NavState(NavStatus.GUIDING, destination)
                } else {
                    _state.value = NavState(NavStatus.FAILED, destination, "No route found ($status)")
                }
            }
        }
    }

    private var snappedListening = false

    /** Google's road-snapped position, so the Racing car sits on the route line while navigating. */
    private fun listenForSnappedLocation(activity: Activity) {
        if (snappedListening) return
        try {
            NavigationApi.getRoadSnappedLocationProvider(activity.application)?.let { provider ->
                provider.addLocationListener(object : RoadSnappedLocationProvider.LocationListener {
                    override fun onLocationChanged(location: android.location.Location) {
                        uk.schofield.carscreen.drive.Drive.setSnapped(location)
                    }
                })
                snappedListening = true
            }
        } catch (_: Exception) {}
    }

    fun stop() {
        navigator?.let {
            it.stopGuidance()
            it.clearDestinations()
        }
        uk.schofield.carscreen.drive.Drive.setSnapped(null)
        TurnFeed.clear()
        _state.value = NavState()
    }

    private fun geocode(context: Context, text: String): Pair<Double, Double>? = try {
        @Suppress("DEPRECATION")
        val results = Geocoder(context, Locale.UK).getFromLocationName(text, 1, 49.8, -8.7, 60.9, 1.8)
        results?.firstOrNull()?.let { it.latitude to it.longitude }
    } catch (_: Exception) {
        null
    }
}
