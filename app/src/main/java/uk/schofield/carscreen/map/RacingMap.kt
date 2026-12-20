package uk.schofield.carscreen.map

import android.content.Context
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.libraries.navigation.NavigationView

/**
 * The Racing look's map style lives in Google Cloud (Car Screen project, map ID
 * "Car Screen Racing"): black land, dark blue water and orange roads, set as the
 * map ID's dark-mode style. The Racing look always forces night, so that style is
 * what shows on both the glance map and the navigation map.
 */
object RacingMap {
    const val MAP_ID = "58b980fec25bf1d396171885"

    /** A navigation view using the Racing map ID, or Google's standard look otherwise. */
    fun view(context: Context, racing: Boolean): NavigationView =
        if (racing) {
            try { NavigationView(context, GoogleMapOptions().mapId(MAP_ID)) } catch (_: Exception) { NavigationView(context) }
        } else NavigationView(context)
}
