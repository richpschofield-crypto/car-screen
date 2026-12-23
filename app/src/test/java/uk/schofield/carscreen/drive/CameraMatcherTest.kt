package uk.schofield.carscreen.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos

class CameraMatcherTest {
    private val lat0 = 51.4
    private val lon0 = -0.3
    private fun lat(y: Double) = lat0 + y / 110_540.0
    private fun lon(x: Double) = lon0 + x / (111_320.0 * cos(Math.toRadians(lat0)))
    private fun path(id: Long, vararg p: Pair<Int, Int>) =
        "$id|A1 Test Road|" + p.joinToString(",") { "${lat(it.second.toDouble())} ${lon(it.first.toDouble())}" }
    /** Drive in a straight line, a fix every [step] metres, and return every warning given. */
    private fun drive(m: CameraMatcher, x0: Double, y0: Double, x1: Double, y1: Double, step: Double = 13.0, warn: Double = 200.0, hidden: Set<Long> = emptySet()): List<CameraHit> {
        val len = Math.hypot(x1 - x0, y1 - y0)
        val head = (Math.toDegrees(atan2(x1 - x0, y1 - y0)) + 360) % 360
        return (0..(len / step).toInt()).mapNotNull { i ->
            val f = i * step / len
            m.update(lat(y0 + (y1 - y0) * f), lon(x0 + (x1 - x0) * f), head, 5.0, warn, hidden)
        }
    }
    private fun north() = CameraMatcher(sequenceOf(path(1, 0 to -520, 0 to 0)))

    @Test fun warnsOnTheCamerasRoadAndStopsAfterIt() {
        val hits = drive(north(), 3.0, -600.0, 3.0, 300.0)
        assertTrue(hits.first().aheadM in 185.0..200.0)
        assertTrue(hits.last().aheadM < 14)
        assertEquals(hits.map { it.aheadM }.sortedDescending(), hits.map { it.aheadM })
    }
    @Test fun warnsFurtherOutOnFastRoads() = assertTrue(drive(north(), 0.0, -600.0, 0.0, 100.0, step = 31.0, warn = 400.0).first().aheadM > 365)
    @Test fun quietTheOtherWay() = assertTrue(drive(north(), 5.0, 300.0, 5.0, -600.0).isEmpty())
    @Test fun quietOnAParallelRoad() = assertTrue(drive(north(), 40.0, -600.0, 40.0, 300.0).isEmpty())
    @Test fun quietWhenCrossing() = assertTrue(drive(north(), -300.0, -100.0, 300.0, -100.0).isEmpty())
    @Test fun quietWhenCrossingAtAnAngle() = assertTrue(drive(north(), -300.0, -350.0, 300.0, 100.0).isEmpty())
    @Test fun quietOnceSwitchedOff() = assertTrue(drive(north(), 0.0, -600.0, 0.0, 100.0, hidden = setOf(1L)).isEmpty())
    @Test fun distanceFollowsTheBend() {
        val m = CameraMatcher(sequenceOf(path(1, -300 to 0, 0 to 0, 0 to 100)))
        val hits = drive(m, -290.0, 0.0, -5.0, 0.0)
        assertTrue(hits.first().aheadM in 185.0..200.0)
    }
    @Test fun keepsWarningWhileStopped() {
        val m = north()
        assertNull(m.update(lat(-60.0), lon0, 0.0, 5.0, 200.0, emptySet()))
        assertNotNull(m.update(lat(-50.0), lon0, 0.0, 5.0, 200.0, emptySet()))
        assertNotNull(m.update(lat(-50.0), lon0, null, 5.0, 200.0, emptySet()))
    }

    /** Real roads: compares the old rule with the new one. Only runs when the pretend drives are there. */
    @Test fun compareOnRealDrives() {
        val dir = System.getenv("DRIVES")?.let { File(it) }
        assumeTrue(dir != null)
        class Cam(val id: Long, val lat: Double, val lon: Double)
        val lines = File(dir, "approaches.csv").readLines()
        val roads = lines.groupBy({ it.substringBefore('|').toLong() }, { it.split('|')[1] })
        val cams = File(dir, "all.csv").readLines().map { l -> l.split(',').let { Cam(it[0].toLong(), it[1].toDouble(), it[2].toDouble()) } }
        val out = StringBuilder()
        for (f in dir!!.listFiles()!!.filter { " to " in it.name }.sorted()) {
            val matcher = CameraMatcher(lines.asSequence())
            val old = LinkedHashSet<Long>()
            val new = LinkedHashMap<Long, Double>()
            val passed = LinkedHashMap<Long, Double>()
            for (l in f.readLines()) {
                val (la, lo, h, mph) = l.split(',').map { it.toDouble() }
                val warn = if (mph >= 49) 400.0 else 200.0
                for (c in cams) {
                    if (abs(c.lat - la) > 0.005 || abs(c.lon - lo) > 0.008) continue
                    val d = CameraMatcher.metres(la, lo, c.lat, c.lon)
                    if (d < 40) passed[c.id] = minOf(d, passed[c.id] ?: 999.0)
                    if (d > warn) continue
                    val b = Math.toDegrees(atan2((c.lon - lo) * 111_320.0 * cos(Math.toRadians(la)), (c.lat - la) * 110_540.0))
                    var diff = abs(b - h) % 360.0
                    if (diff > 180) diff = 360 - diff
                    if (diff <= 35) old.add(c.id)
                }
                matcher.update(la, lo, h, 5.0, warn, emptySet())?.let { new.putIfAbsent(it.id, it.aheadM) }
            }
            out.append("== ${f.nameWithoutExtension}: old rule ${old.size} alerts, new rule ${new.size}\n")
            new.forEach { (id, m) -> out.append("  WARNS ${roads[id]!!.first()} at ${m.toInt()} m (node $id, ${roads[id]!!.size} directions)\n") }
            (passed.keys - new.keys).forEach { out.append("  within ${passed[it]!!.toInt()} m, no warning: node $it on ${roads[it] ?: "no road"}\n") }
            (old - new.keys - passed.keys).forEach { out.append("  old rule only: node $it on ${roads[it]?.first() ?: "no road"}\n") }
        }
        File(dir, "report.txt").writeText(out.toString())
    }
}
