package uk.schofield.carscreen.obd

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DashReadingsTest {
    private val rnd = Random(4)
    private var t = 0L

    /** Drive in [gear] from [from] to [to] km/h with the car's real rounding, returning the last state. */
    private fun GearTracker.drive(real: Double, gear: Int, from: Double, to: Double, n: Int, load: Double = 40.0): GearState {
        var s = GearState()
        for (i in 0 until n) {
            val v = from + (to - from) * i / n
            val rpm = v * GearTracker.TYPICAL[gear - 1] * real + rnd.nextDouble(-8.0, 8.0)
            t += 250
            s = sample(rpm, Math.round(v).toDouble(), load, t)
        }
        return s
    }
    /** Clutch down while changing. */
    private fun GearTracker.clutch(v: Double) { for (r in listOf(1500.0, 1200.0, 950.0)) { t += 250; sample(r, v, 0.0, t) } }

    private fun GearTracker.town(real: Double) {
        repeat(6) {
            drive(real, 1, 8.0, 18.0, 10); clutch(18.0)
            drive(real, 2, 18.0, 32.0, 24); clutch(32.0)
            drive(real, 3, 32.0, 48.0, 60); clutch(48.0)
            drive(real, 4, 48.0, 50.0, 80); clutch(50.0)
            drive(real, 3, 40.0, 30.0, 20); drive(real, 2, 25.0, 15.0, 20)
        }
    }

    @Test fun learnsTheGearsFromATownDrive() {
        for (real in listOf(21.5, 25.5, 28.0, 30.5, 34.0, 38.0)) {
            val g = GearTracker()
            assertNull(g.drive(real, 3, 40.0, 45.0, 100).gear) // one gear isn't enough to go on
            g.town(real)
            assertEquals("scale $real", real, g.gears!![3] / 0.96, real * 0.02)
            for (gear in 2..6) assertEquals(gear, g.drive(real, gear, 30.0 + gear * 11, 32.0 + gear * 11, 8).gear)
            assertArrayEquals(g.gears, GearTracker(g.save()).gears, 1e-9)
        }
    }

    @Test fun motorwayFirstDoesNotGuessWrong() {
        for (real in listOf(21.5, 25.5, 28.0, 30.5, 34.0, 38.0)) {
            val g = GearTracker()
            g.drive(real, 6, 100.0, 113.0, 2000); g.drive(real, 5, 90.0, 100.0, 60)
            assertNull(g.gears)
            g.town(real); g.town(real)
            g.gears?.let { assertEquals(real, it[3] / 0.96, real * 0.02) }
        }
    }

    @Test fun aDifferentGearboxShowsNothingWrong() {
        // Revs with no fixed link to speed, as in an automatic: never claims to know the gear.
        val g = GearTracker()
        repeat(5000) { i -> t += 250; g.sample(1200.0 + (i * 7 % 1500), 30.0 + i % 60, 40.0, t) }
        assertNull(g.gears)
    }

    @Test fun arrows() {
        val real = 30.0
        val g = GearTracker().apply { town(real) }
        assertEquals(1, g.drive(real, 3, 62.0, 64.0, 12).shift)          // 2,450 rpm in third
        assertEquals(0, g.drive(real, 4, 50.0, 51.0, 12).shift)          // comfortable
        assertEquals(-1, g.drive(real, 6, 50.0, 51.0, 12, 60.0).shift)   // labouring in sixth
        assertEquals(0, g.drive(real, 6, 128.0, 130.0, 12).shift)        // no seventh
        assertEquals(0, g.drive(real, 3, 64.0, 50.0, 12).shift)          // slowing down
        assertEquals(0, g.drive(real, 3, 62.0, 64.0, 12, 100.0).shift)   // pulling hard
        g.clutch(60.0); assertNull(g.sample(900.0, 60.0, 0.0, t + 250).gear)
        assertNull(g.sample(800.0, 0.0, 10.0, t + 500).gear)
    }

    @Test fun faultCodes() {
        assertEquals(emptyList<String>(), FaultCodes.parse("4300\r\r"))
        assertEquals(listOf("P0401"), FaultCodes.parse("43 01 04 01 \r\r"))
        assertEquals(listOf("P0401", "U0100"), FaultCodes.parse("43020401C100\r4300\r"))
        assertEquals(listOf("P0401", "P2463", "P0299"), FaultCodes.parse("008\r0:430304012463\r1:02990000000000\r"))
        assertNull(FaultCodes.parse("NO DATA\r"))
        assertTrue(FaultCodes.meaning("P0401").contains("EGR"))
        assertTrue(FaultCodes.meaning("P1234").contains("Vauxhall"))
        assertTrue(FaultCodes.serious("P0524"))
    }

    @Test fun bodyAnswers() {
        assertEquals("0E10", BodyTest.answer(0x5005, "62 50 05 0E 10 \r\r"))
        assertEquals(225.0, BodyTest.tyreKpa("0E10")!!, 0.0)
        assertEquals(32.6, BodyTest.psi(225.0), 0.05)
        assertNull(BodyTest.answer(0x5005, "7F2231\r"))
        assertNull(BodyTest.answer(0x5005, "NO DATA\r"))
        assertNull(BodyTest.tyreKpa("0000")); assertNull(BodyTest.tyreKpa("FFFF"))
        assertEquals("0102030405060708", BodyTest.answer(0x4001, "00B\r0:624001010203\r1:0405060708AAAA\r"))
        assertTrue(BodyTest.someoneThere("7F 22 31")); assertFalse(BodyTest.someoneThere("NO DATA"))
        assertTrue((BodyTest.SEARCH + BodyTest.TYRES).all { BodyTest.ask(it).matches(Regex("22[0-9A-F]{4}")) }) // reads only
    }

    @Test fun findsWhatChanged() {
        val first = BodyRun(CarSetting.NORMAL, "10:00", mapOf(1 to "00", 2 to "11", 3 to "AA"), restless = setOf(3))
        val door = BodyRun(CarSetting.DOOR, "10:01", mapOf(1 to "01", 2 to "11", 3 to "AB"))
        assertEquals(listOf(Triple(1, "00", "01")), BodyTest.changes(first, door))
        assertTrue(BodyTest.report(BodyState(runs = listOf(first, door))).contains("220001  00 -> 01"))
    }

    @Test fun aLongMotorwayRunDoesNotDrownTheOtherGears() {
        // Like the first real drive: over 2,000 steady readings, nearly all in sixth.
        for (real in listOf(21.5, 25.5, 28.0, 30.5, 34.0, 38.0)) {
            val g = GearTracker()
            repeat(2) {
                g.drive(real, 2, 20.0, 32.0, 20); g.clutch(32.0); g.drive(real, 3, 32.0, 50.0, 30); g.clutch(50.0)
                g.drive(real, 4, 50.0, 70.0, 40); g.clutch(70.0); g.drive(real, 5, 70.0, 90.0, 40); g.clutch(90.0)
                g.drive(real, 6, 100.0, 113.0, 1000)
            }
            assertEquals("scale $real", real, g.gears!![3] / 0.96, real * 0.02)
            // Readings saved by the last version, before it could work them out, are enough by themselves.
            assertEquals(real, GearTracker(g.save()).gears!![3] / 0.96, real * 0.02)
        }
    }

    @Test fun tyresFromTheRealCar() {
        // 29 Dec 2026 car scan.
        val t = listOf("6250051080", "62500610D8", "62500710D8", "62500810D8").mapIndexed { i, r -> BodyTest.tyreKpa(BodyTest.answer(BodyTest.TYRES[i], r + "\r\r")) }
        assertEquals(listOf(264.0, 269.5, 269.5, 269.5), t)
        assertEquals(emptyList<Int>(), Tyres.low(t, null))
        val usual = Tyres.parse("264.0,269.5,269.5,269.5")
        assertEquals(emptyList<Int>(), Tyres.low(listOf(240.0, 240.0, 240.0, 240.0), usual))   // a cold morning
        assertEquals(listOf(2), Tyres.low(listOf(264.0, 269.5, 210.0, 269.5), usual))
        assertEquals(listOf(2), Tyres.low(listOf(264.0, 269.5, 210.0, 269.5), null))
        assertEquals(listOf(0, 1, 2, 3), Tyres.low(listOf(170.0, 170.0, 170.0, 170.0), null))
        assertEquals(emptyList<Int>(), Tyres.low(listOf(null, null, null, null), usual))
    }

    @Test fun oneBadTyreReadingIsHeldBack() {
        val s = TyreSteadier(); val ok = listOf<Double?>(264.0, 269.5, 269.5, 269.5); val bad = listOf<Double?>(264.0, 100.0, 269.5, 269.5)
        s.take(ok); s.take(bad); assertEquals(ok, s.shown); assertTrue(s.unsure)
        s.take(ok); assertFalse(s.unsure); assertEquals(ok, s.shown)
        s.take(bad); s.take(bad); assertEquals(bad, s.shown)
        s.take(listOf(null, null, null, null)); assertEquals(bad, s.shown)
    }

    @Test fun gearsFromTheRealCar() {
        // The heaps in the 29 Dec 2026 19:49 car scan, which the last version couldn't make sense of.
        val scan = "28.4:6 28.7:48 28.9:529 29.2:678 29.5:215 29.8:14 40.2:18 40.6:250 41.0:462 41.4:371 41.8:140 42.3:26 " +
            "64.2:16 64.8:56 65.5:186 66.1:212 66.8:193 67.4:94 68.1:23 68.8:8 114.3:6"
        val heaps = IntArray(260)
        scan.split(' ').map { it.split(':') }.forEach { (r, n) -> heaps[Math.floor(Math.log(r.toDouble() / 12.0) / Math.log(1.01)).toInt()] += n.toInt() }
        val g = GearTracker("|" + heaps.joinToString(","))
        val k = g.gears!!
        println("REAL CAR " + g.report())
        assertEquals(66.4, k[1], 1.0); assertEquals(41.0, k[2], 0.6); assertEquals(29.1, k[3], 0.4)
        fun at(rpm: Double, kmh: Double): GearState { g.pause(); var s = GearState(); repeat(10) { t += 250; s = g.sample(rpm, kmh, 40.0, t) }; return s }
        assertEquals(1, at(114.3 * 15, 15.0).gear)
        assertEquals(2, at(66.4 * 25, 25.0).gear)
        assertEquals(3, at(41.0 * 45, 45.0).gear)
        assertEquals(4, at(29.1 * 60, 60.0).gear)
        assertEquals(GearState(4, 1), at(29.1 * 75, 75.0))
    }

    @Test fun lateTyreAnswersGoToTheRightTyre() = kotlinx.coroutines.runBlocking {
        // As it happened on 29 Dec: the first question timed out and its answer came back to the second.
        val said = ArrayDeque(listOf("NO DATA", "6250051028", "62500710AC", "62500810AC", "62500610AC"))
        val asked = mutableListOf<String>()
        val got = BodyTest.askTyres { asked += it; said.removeFirst() }
        assertEquals(mapOf(0x5005 to "1028", 0x5006 to "10AC", 0x5007 to "10AC", 0x5008 to "10AC"), got)
        assertEquals("225006", asked.last())
        assertTrue(BodyTest.askTyres { null }.isEmpty())
    }
}
