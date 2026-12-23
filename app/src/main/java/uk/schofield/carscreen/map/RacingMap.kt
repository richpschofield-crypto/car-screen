package uk.schofield.carscreen.map

import android.content.Context
import android.location.Location
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.android.gms.maps.model.Marker
import com.google.android.libraries.navigation.NavigationView

/**
 * The Racing look's map style lives in Google Cloud (Car Screen project, map ID
 * "Car Screen Racing"): black land, dark blue water and orange roads, set as the
 * map ID's dark-mode style. Google picks dark mode two different ways: "force night" while a
 * route is running, and the map's own colour scheme when it isn't (which otherwise follows the
 * tablet's light/dark setting and shows the standard map). The Racing look sets both.
 */
object RacingMap {
    const val MAP_ID = "58b980fec25bf1d396171885"

    /** A navigation view using the Racing map ID, or Google's standard look otherwise. */
    fun view(context: Context, racing: Boolean): NavigationView =
        if (racing) {
            try { NavigationView(context, GoogleMapOptions().mapId(MAP_ID).mapColorScheme(MapColorScheme.DARK)) } catch (_: Exception) { NavigationView(context) }
        } else NavigationView(context)

    /** Keep the map in dark mode, where the Racing style lives, whether or not a route is running. */
    fun keepDark(map: GoogleMap) {
        try { map.setMapColorScheme(MapColorScheme.DARK) } catch (_: Exception) {}
    }

    /** The point [metres] from [pos] in the direction [bearing] (flat-earth, fine over short distances). */
    private fun ahead(pos: LatLng, bearing: Float, metres: Double): LatLng {
        if (metres == 0.0) return pos
        val b = Math.toRadians(bearing.toDouble())
        return LatLng(
            pos.latitude + metres * Math.cos(b) / 110_540.0,
            pos.longitude + metres * Math.sin(b) / (111_320.0 * Math.cos(Math.toRadians(pos.latitude))),
        )
    }

    /**
     * Put the silver Astra at [loc], pointing the way you're driving, and (when [follow]) keep the
     * tilted camera on it, centred [aheadM] in front so the car sits lower on the screen. Used instead of Google's blue dot, which is hidden in the Racing look.
     */
    fun place(map: GoogleMap, car: Marker?, loc: Location, follow: Boolean, initial: Boolean = false, aheadM: Double = 0.0) {
        try {
            val pos = LatLng(loc.latitude, loc.longitude)
            val moving = loc.hasBearing() && loc.hasSpeed() && loc.speed > 2f
            car?.position = pos
            if (moving) car?.rotation = loc.bearing
            if (!follow) return
            val bearing = if (moving) loc.bearing else (car?.rotation ?: map.cameraPosition.bearing)
            val camera = CameraPosition.Builder().target(ahead(pos, bearing, aheadM)).zoom(17f).bearing(bearing).tilt(50f).build()
            if (initial) map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
            else map.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 900, null)
        } catch (_: Exception) {}
    }
}

/**
 * A silver Astra seen from above, pointing up, with headlights, tail lights and an orange glow,
 * drawn in code so no car photo is needed.
 */
fun astraBitmap(context: Context): android.graphics.Bitmap {
    // Everything below is drawn in units of d, so this one number sizes the whole car.
    val d = context.resources.displayMetrics.density * CAR_SCALE
    val w = (64 * d).toInt(); val h = (92 * d).toInt()
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float) =
        cv.drawRoundRect(android.graphics.RectF(l * d, t * d, r * d, b * d), rad * d, rad * d, paint)

    // Orange glow underneath
    paint.shader = android.graphics.RadialGradient(32 * d, 48 * d, 40 * d,
        intArrayOf(0xA0FF3B1F.toInt(), 0x00FF3B1F), null, android.graphics.Shader.TileMode.CLAMP)
    cv.drawOval(android.graphics.RectF(0f, 2 * d, 64 * d, 92 * d), paint)
    paint.shader = null
    // Body with a metallic sheen across it
    paint.shader = android.graphics.LinearGradient(12 * d, 0f, 52 * d, 0f,
        intArrayOf(0xFF8F949C.toInt(), 0xFFE6E8EC.toInt(), 0xFF8F949C.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
    rr(12f, 6f, 52f, 86f, 16f)
    paint.shader = null
    // Windscreen, roof, rear screen
    paint.color = 0xFF141A24.toInt(); rr(16f, 24f, 48f, 38f, 5f)
    paint.color = 0xFFB9BDC4.toInt(); rr(17f, 40f, 47f, 64f, 4f)
    paint.color = 0xFF141A24.toInt(); rr(17f, 66f, 47f, 76f, 4f)
    // Headlights and tail lights
    paint.color = 0xFFFFF6D8.toInt(); rr(14f, 7f, 24f, 11f, 2f); rr(40f, 7f, 50f, 11f, 2f)
    paint.color = 0xFFFF2A14.toInt(); rr(14f, 81f, 24f, 85f, 2f); rr(40f, 81f, 50f, 85f, 2f)
    return bmp
}

/** Size of the car on the map: 0.7 makes it about 45 x 64 dp. */
private const val CAR_SCALE = 0.7f
