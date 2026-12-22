package uk.schofield.carscreen.drive

import android.content.Context
import android.location.Location
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Speed limit of the road you're on, and the nearest speed camera ahead.
 * [cameraWarnM] is where the warning started (200 m in town, 400 m on 50 mph+ roads), so the
 * countdown bar can empty from it; [overNearCamera] is true while you're over the limit near one.
 */
data class RoadState(
    val limitMph: Int? = null,
    val cameraAheadM: Int? = null,
    val cameraWarnM: Int = 200,
    val overNearCamera: Boolean = false,
    /** True when the camera data for where you are couldn't be fetched, so no warning can be given. */
    val dataMissing: Boolean = false,
)

/**
 * Speed cameras come from the UK list stored in the app. Speed limits (and any newer cameras) come from
 * OpenStreetMap's road data (Overpass service), fetching the roads around you about once a kilometre
 * and matching your GPS position to them.
 */
object RoadInfo {

    private class Way(val pts: List<DoubleArray>, val limitMph: Int?)
    private class Camera(val id: Long, val lat: Double, val lon: Double)

    private val _state = MutableStateFlow(RoadState())
    val state: StateFlow<RoadState> = _state

    /** Called once per camera as you approach it, for the chime. */
    var onCameraAlert: (() -> Unit)? = null

    /** Called once per camera if you're over the limit as you approach it, for the second chime. */
    var onSpeedingAlert: (() -> Unit)? = null

    @Volatile private var ways: List<Way> = emptyList()
    @Volatile private var cameras: List<Camera> = emptyList()
    /** The UK list that comes with the app, so camera warnings need no signal. */
    @Volatile private var stored: List<Camera> = emptyList()
    private var fetchLat = Double.NaN
    private var fetchLon = Double.NaN
    private var lastFetchAt = 0L
    @Volatile private var fetching = false
    @Volatile private var failures = 0
    private var lastMatchAt = 0L
    private val alerted = mutableSetOf<Long>()
    private val speedingAlerted = mutableSetOf<Long>()

    // Fetch 1.6 km around you and refresh every 700 m, so at least 900 m ahead is always known
    // (plenty for the 400 m warning).
    private const val RADIUS_M = 1600
    private const val REFETCH_AFTER_M = 700.0
    // Beyond this from the last good fetch, cameras ahead may not be known.
    private const val COVERED_M = 1200.0
    private val SERVERS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    )
    private const val MATCH_WITHIN_M = 30.0
    private const val CAMERA_WARN_TOWN_M = 200.0
    private const val CAMERA_WARN_FAST_M = 400.0
    private const val FAST_ROAD_MPH = 50

    /** Read the UK speed cameras packed into the app (made from OpenStreetMap when the app is built). */
    fun loadStoredCameras(context: Context, scope: CoroutineScope) {
        if (stored.isNotEmpty()) return
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                try {
                    context.assets.open("cameras.csv").bufferedReader().useLines { lines ->
                        lines.mapNotNull { line ->
                            val f = line.split(',')
                            val id = f.getOrNull(0)?.toLongOrNull()
                            val lat = f.getOrNull(1)?.toDoubleOrNull()
                            val lon = f.getOrNull(2)?.toDoubleOrNull()
                            if (id != null && lat != null && lon != null) Camera(id, lat, lon) else null
                        }.toList()
                    }
                } catch (_: Exception) { emptyList() }
            }
            stored = list
            if (cameras.isEmpty()) cameras = list
        }
    }

    fun onLocation(loc: Location, scope: CoroutineScope) {
        maybeFetch(loc, scope)

        val moving = loc.hasSpeed() && loc.speed > 2f
        val heading = if (loc.hasBearing() && moving) loc.bearing.toDouble() else null
        val now = SystemClock.elapsedRealtime()

        // Which road are we on?
        var best: Way? = null
        var bestScore = Double.MAX_VALUE
        for (w in ways) {
            for (i in 0 until w.pts.size - 1) {
                val a = w.pts[i]
                val b = w.pts[i + 1]
                val d = distanceToSegment(loc.latitude, loc.longitude, a, b)
                if (d > MATCH_WITHIN_M) continue
                var score = d
                if (heading != null) {
                    val seg = bearing(a[0], a[1], b[0], b[1])
                    var diff = abs(seg - heading) % 180.0
                    if (diff > 90) diff = 180 - diff
                    if (diff > 40) score += 50
                }
                if (score < bestScore) { bestScore = score; best = w }
            }
        }
        var limit = _state.value.limitMph
        if (best != null) {
            limit = best.limitMph
            lastMatchAt = now
        } else if (now - lastMatchAt > 8000) {
            limit = null
        }

        // Nearest camera ahead. Warn from 200 m in town, 400 m on 50 mph+ roads (going by your speed
        // where the road's limit isn't known).
        val speedMph = if (loc.hasSpeed()) loc.speed * 2.2369363 else null
        val fast = (limit?.toDouble() ?: speedMph ?: 0.0) >= FAST_ROAD_MPH
        val warnM = if (fast) CAMERA_WARN_FAST_M else CAMERA_WARN_TOWN_M
        val over = limit != null && speedMph != null && speedMph > limit + 1
        var aheadM: Double? = null
        var aheadId: Long? = null
        for (c in cameras) {
            val d = metres(loc.latitude, loc.longitude, c.lat, c.lon)
            if (d > CAMERA_WARN_FAST_M + 400) { alerted.remove(c.id); speedingAlerted.remove(c.id) }
            if (heading == null || d > warnM) continue
            var diff = abs(bearing(loc.latitude, loc.longitude, c.lat, c.lon) - heading) % 360.0
            if (diff > 180) diff = 360 - diff
            if (diff > 35) continue
            if (aheadM == null || d < aheadM) { aheadM = d; aheadId = c.id }
            if (alerted.add(c.id)) onCameraAlert?.invoke()
        }
        if (aheadId != null && over && speedingAlerted.add(aheadId)) onSpeedingAlert?.invoke()

        _state.value = RoadState(
            limitMph = limit,
            cameraAheadM = aheadM?.let { ((it / 10).roundToInt() * 10) },
            cameraWarnM = warnM.toInt(),
            overNearCamera = aheadM != null && over,
            dataMissing = stored.isEmpty() && failures > 0 && (fetchLat.isNaN() ||
                metres(loc.latitude, loc.longitude, fetchLat, fetchLon) > COVERED_M),
        )
    }

    private fun maybeFetch(loc: Location, scope: CoroutineScope) {
        if (fetching) return
        val now = SystemClock.elapsedRealtime()
        if (lastFetchAt != 0L && now - lastFetchAt < retryAfterMs()) return
        val far = fetchLat.isNaN() || metres(loc.latitude, loc.longitude, fetchLat, fetchLon) > REFETCH_AFTER_M
        val old = now - lastFetchAt > 15 * 60_000
        if (!far && !old) return
        fetching = true
        lastFetchAt = now
        val lat = loc.latitude
        val lon = loc.longitude
        scope.launch {
            try {
                // Take turns between the two services, so one being busy doesn't stop the warnings.
                val server = SERVERS[failures % SERVERS.size]
                withContext(Dispatchers.IO) { parse(query(server, lat, lon)) }
                fetchLat = lat
                fetchLon = lon
                failures = 0
            } catch (_: Exception) {
                // No signal or the service is busy: the screen says so, and a later fix tries again.
                failures++
            } finally {
                fetching = false
            }
        }
    }

    /** Wait longer after repeated failures, so a struggling free service isn't hammered. */
    private fun retryAfterMs(): Long = if (failures < 4) 20_000L else 60_000L

    private fun query(server: String, lat: Double, lon: Double): String {
        val roads = "motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|" +
            "tertiary|tertiary_link|unclassified|residential|living_street|service"
        val q = """
            [out:json][timeout:20];
            (
              way(around:$RADIUS_M,$lat,$lon)[highway~"^($roads)$"];
              node(around:$RADIUS_M,$lat,$lon)[highway=speed_camera];
            );
            out tags geom;
        """.trimIndent()
        val conn = URL(server).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "CarScreen/1 (personal dashboard app; +https://github.com/richpschofield-crypto/car-screen)")
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
        try {
            if (conn.responseCode != 200) throw IllegalStateException("Road data ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(text: String) {
        val root = JSONObject(text)
        // A busy server can answer "OK" with part or none of the data plus a remark. Don't let that
        // wipe the cameras already known.
        if (root.optString("remark").contains("error", ignoreCase = true)) throw IllegalStateException("Road data incomplete")
        val elements = root.getJSONArray("elements")
        val newWays = ArrayList<Way>()
        val newCams = ArrayList<Camera>()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: JSONObject()
            when (e.optString("type")) {
                "way" -> {
                    val geom = e.optJSONArray("geometry") ?: continue
                    val pts = ArrayList<DoubleArray>(geom.length())
                    for (j in 0 until geom.length()) {
                        val g = geom.getJSONObject(j)
                        pts.add(doubleArrayOf(g.getDouble("lat"), g.getDouble("lon")))
                    }
                    if (pts.size >= 2) newWays.add(Way(pts, limitMph(tags)))
                }
                "node" -> newCams.add(Camera(e.getLong("id"), e.getDouble("lat"), e.getDouble("lon")))
            }
        }
        ways = newWays
        // Add anything newer from the server to the stored list.
        val known = stored
        val ids = known.mapTo(HashSet()) { it.id }
        cameras = known + newCams.filter { it.id !in ids }
    }

    /** UK limits as mapped in OpenStreetMap. Unknown roads show no limit rather than a guess. */
    private fun limitMph(tags: JSONObject): Int? {
        val raw = (tags.optString("maxspeed").ifEmpty { tags.optString("maxspeed:forward") }).trim().lowercase()
        if (raw.isEmpty()) {
            return when (tags.optString("highway")) {
                "motorway", "motorway_link" -> 70
                else -> null
            }
        }
        when (raw) {
            "gb:nsl_single", "uk:nsl_single", "national" -> return 60
            "gb:nsl_dual", "uk:nsl_dual", "gb:motorway", "uk:motorway" -> return 70
            "gb:nsl_restricted", "uk:nsl_restricted" -> return 30
        }
        Regex("""^(\d+)\s*mph""").find(raw)?.let { return it.groupValues[1].toInt() }
        Regex("""^(\d+)$""").find(raw)?.let { return (it.groupValues[1].toInt() / 1.609344).roundToInt() }
        return null
    }

    // ---- Geometry, flat-earth approximation (fine over a few hundred metres) ----

    private fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * 110_540.0
        val dx = (lon2 - lon1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2))
        return sqrt(dx * dx + dy * dy)
    }

    private fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * 110_540.0
        val dx = (lon2 - lon1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2))
        return (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
    }

    private fun distanceToSegment(lat: Double, lon: Double, a: DoubleArray, b: DoubleArray): Double {
        val k = cos(Math.toRadians(lat))
        val ax = (a[1] - lon) * 111_320.0 * k
        val ay = (a[0] - lat) * 110_540.0
        val bx = (b[1] - lon) * 111_320.0 * k
        val by = (b[0] - lat) * 110_540.0
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        return sqrt(px * px + py * py)
    }
}
