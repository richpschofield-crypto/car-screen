package uk.schofield.carscreen.drive

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/** A camera you're driving towards, on the road it watches. */
data class CameraHit(val id: Long, val road: String, val aheadM: Double, val lat: Double, val lon: Double)

/**
 * Decides whether a speed camera really is ahead of you. Each camera comes with the stretch of road
 * leading up to it (worked out by scripts/cameras.py), one per direction. You're approaching a camera
 * only when you're on that stretch and heading along it, so cameras on side roads, bridges, parallel
 * roads and the other carriageway stay quiet.
 */
class CameraMatcher(lines: Sequence<String>) {

    private class Path(val id: Long, val road: String, val lat: DoubleArray, val lon: DoubleArray) {
        /** Metres left to the camera from each point. */
        val left = DoubleArray(lat.size)
        /** GPS fixes in a row on this stretch. */
        var streak = 0
        init { for (i in lat.size - 2 downTo 0) left[i] = left[i + 1] + metres(lat[i], lon[i], lat[i + 1], lon[i + 1]) }
    }

    private val grid = HashMap<Long, MutableList<Path>>()
    private var following: Set<Path> = emptySet()
    var size = 0
        private set

    init {
        for (line in lines) {
            val f = line.split('|')
            val id = f.getOrNull(0)?.toLongOrNull() ?: continue
            val pts = f.getOrNull(2)?.split(',')?.mapNotNull { p ->
                val c = p.split(' ')
                val a = c.getOrNull(0)?.toDoubleOrNull()
                val b = c.getOrNull(1)?.toDoubleOrNull()
                if (a != null && b != null) a to b else null
            } ?: continue
            if (pts.size < 2) continue
            val path = Path(id, f[1], DoubleArray(pts.size) { pts[it].first }, DoubleArray(pts.size) { pts[it].second })
            grid.getOrPut(key(cell(path.lat.last()), cell(path.lon.last()))) { ArrayList() }.add(path)
            size++
        }
    }

    /**
     * Call for every GPS fix. Returns the nearest camera within [warnM] metres by road, or null.
     * [heading] is null when stopped, which keeps the current warning rather than dropping it.
     */
    fun update(lat: Double, lon: Double, heading: Double?, accuracyM: Double, warnM: Double, hidden: Set<Long>): CameraHit? {
        val off = OFF_ROAD_M + (accuracyM - 5).coerceIn(0.0, 10.0)
        val on = HashSet<Path>()
        var best: CameraHit? = null
        val cy = cell(lat)
        val cx = cell(lon)
        for (y in cy - 1..cy + 1) for (x in cx - 1..cx + 1) for (path in grid[key(y, x)].orEmpty()) {
            if (path.id in hidden) continue
            val left = metresLeft(path, lat, lon, heading, off) ?: continue
            on.add(path)
            if (heading != null) path.streak++
            // Two fixes in a row, so crossing over a road doesn't count.
            if (path.streak < 2 || left > warnM) continue
            if (best == null || left < best.aheadM) best = CameraHit(path.id, path.road, left, path.lat.last(), path.lon.last())
        }
        for (p in following) if (p !in on) p.streak = 0
        following = on
        return best
    }

    /** Metres to the camera along the road, or null if you're not on this stretch going that way. */
    private fun metresLeft(path: Path, lat: Double, lon: Double, heading: Double?, off: Double): Double? {
        val kx = 111_320.0 * cos(Math.toRadians(lat))
        var bestD = off
        var result: Double? = null
        for (i in 0 until path.lat.size - 1) {
            val ax = (path.lon[i] - lon) * kx
            val ay = (path.lat[i] - lat) * 110_540.0
            val dx = (path.lon[i + 1] - path.lon[i]) * kx
            val dy = (path.lat[i + 1] - path.lat[i]) * 110_540.0
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val along = -(ax * dx + ay * dy) / len2
            // Level with the camera or past it: finished with this one.
            if (i == path.lat.size - 2 && along >= 1.0) continue
            val t = along.coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val d = sqrt(px * px + py * py)
            if (d > bestD) continue
            if (heading != null) {
                var diff = abs(Math.toDegrees(atan2(dx, dy)) - heading) % 360.0
                if (diff > 180) diff = 360 - diff
                if (diff > MAX_TURN) continue
            }
            bestD = d
            result = path.left[i + 1] + (1 - t) * sqrt(len2)
        }
        return result
    }

    companion object {
        private const val OFF_ROAD_M = 18.0
        private const val MAX_TURN = 40.0
        private fun cell(v: Double) = floor(v * 100).toInt()
        private fun key(y: Int, x: Int) = y.toLong() * 100_000L + x
        internal fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dy = (lat2 - lat1) * 110_540.0
            val dx = (lon2 - lon1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2))
            return sqrt(dx * dx + dy * dy)
        }
    }
}
