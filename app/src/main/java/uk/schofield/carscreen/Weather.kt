package uk.schofield.carscreen

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM }

data class WeatherNow(val tempC: Int, val sky: Sky, val isDay: Boolean, val text: String)

/** Current weather from the free Open-Meteo service (no key needed). */
object Weather {
    private val _now = MutableStateFlow<WeatherNow?>(null)
    val now: StateFlow<WeatherNow?> = _now
    private var lastFetch = 0L

    /** Fetch if the last reading is more than 20 minutes old. Safe to call often. */
    suspend fun refresh(context: Context) {
        if (System.currentTimeMillis() - lastFetch < 20 * 60_000L && _now.value != null) return
        val (lat, lon) = lastPlace(context)
        val result = withContext(Dispatchers.IO) {
            try {
                val url = URL(
                    String.format(
                        Locale.UK,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day",
                        lat, lon,
                    )
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val cur = JSONObject(body).getJSONObject("current")
                val code = cur.getInt("weather_code")
                val sky = skyFor(code)
                WeatherNow(
                    tempC = Math.round(cur.getDouble("temperature_2m")).toInt(),
                    sky = sky,
                    isDay = cur.optInt("is_day", 1) == 1,
                    text = textFor(sky),
                )
            } catch (e: Exception) { null }
        }
        if (result != null) { _now.value = result; lastFetch = System.currentTimeMillis() }
    }

    @SuppressLint("MissingPermission")
    private fun lastPlace(context: Context): Pair<Double, Double> {
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val loc = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }
                .maxByOrNull { it.time }
            if (loc != null) return loc.latitude to loc.longitude
        } catch (_: Exception) {}
        return 51.410 to -0.305 // Kingston upon Thames
    }

    private fun skyFor(code: Int): Sky = when (code) {
        0 -> Sky.CLEAR
        1, 2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.STORM
        else -> Sky.RAIN
    }

    private fun textFor(sky: Sky): String = when (sky) {
        Sky.CLEAR -> "Clear"
        Sky.PARTLY -> "Partly cloudy"
        Sky.CLOUDY -> "Cloudy"
        Sky.FOG -> "Fog"
        Sky.RAIN -> "Rain"
        Sky.SNOW -> "Snow"
        Sky.STORM -> "Thunder"
    }
}
