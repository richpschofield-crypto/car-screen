package uk.schofield.carscreen

import org.junit.Assert.*
import org.junit.Test

class FuelTest {
    private val tank = 56f

    @Test fun aNormalFillKeepsTheUsualEmptyAndFull() {
        // From the car scans: 15.7% before 51 litres went in, 76.1% after.
        val s = Fuel.learn(76.1f, 15.7f, 51f, tank, Fuel.START_EMPTY)!!
        assertEquals(9.8f, s.empty, 0.2f)
        assertEquals(76.1f, s.full, 0f)
    }

    @Test fun theFillThatPutEmptyAt55IsRefused() {
        // 26 Dec 2026: 53 litres, 75.5% after, and a wrong "before" of about 56%.
        val before = 56.1f
        val left = (tank - 53f) / tank
        assertEquals(55f, (before - 75.5f * left) / (1 - left), 0.1f) // what the old version saved
        assertNull(Fuel.learn(75.5f, before, 53f, tank, Fuel.START_EMPTY))
        // A wrong calibration already on the tablet counts as not sensible, so it's put back at start-up.
        assertFalse(Fuel.sensible(Fuel.Scale(55f, 75.5f)))
        assertTrue(Fuel.sensible(Fuel.Scale(Fuel.START_EMPTY, Fuel.START_FULL)))
    }

    @Test fun notReallyFullIsRefused() = assertNull(Fuel.learn(68f, 15.7f, 51f, tank, Fuel.START_EMPTY))

    @Test fun withoutABeforeReadingEmptyStaysPut() {
        assertEquals(Fuel.Scale(9.7f, 75.7f), Fuel.learn(75.7f, -1f, 53f, tank, 9.7f))
        assertEquals(9.7f, Fuel.learn(76.1f, 60f, 12f, tank, 9.7f)!!.empty, 0f) // small top-up
    }

    /** A pretend car: the true level, plus whatever the slope and slosh add to the reading. */
    private class Car(var fuel: Double, val g: FuelSmoother = FuelSmoother(fuel)) {
        var t = 1_000_000L
        val fills = mutableListOf<Double>()
        val said = mutableListOf<String>()
        private val rnd = kotlin.random.Random(7)
        fun run(seconds: Int, slope: Double = 0.0, moving: Boolean = false, slosh: Double = 0.5, engine: Boolean = true) = repeat(seconds) {
            t += 1000
            g.sample(fuel + slope + rnd.nextDouble(-slosh, slosh), moving, engine, t)?.let { fills += it }
            g.takeRemark()?.let { said += it }
        }
        fun drive(seconds: Int, slope: Double = 0.0) = run(seconds, slope, moving = true, slosh = 5.0)
        fun off(seconds: Int, moving: Boolean = false) = repeat(seconds) { t += 1000; g.pause(moving, t) }
    }

    @Test fun hillsAndLightsAreNotFillUps() {
        val c = Car(50.0)
        repeat(8) {
            c.drive(240); c.run(90, slope = 10.0)                  // lights on a hill, longer than a minute
            c.drive(200, slope = -4.0); c.run(40, slope = 14.0)
        }
        assertEquals(emptyList<Double>(), c.fills)
        assertEquals(50.0, c.g.level!!, 6.0)
        assertTrue(c.said.any { "ignored" in it })
    }

    @Test fun stopStartAtLongLightsIsNotAFillUp() {
        val c = Car(50.0)
        c.drive(300); c.run(12, slope = 10.0); c.run(100, slope = 10.0, engine = false); c.run(40, slope = 10.0); c.drive(300)
        assertEquals(emptyList<Double>(), c.fills)
    }

    @Test fun parkingOnASlopeIsNotAFillUp() {
        for (slope in listOf(-10.0, -6.0, 6.0, 10.0)) {
            val c = Car(50.0)
            c.drive(600); c.run(20, slope); c.off(8 * 3600); c.run(60, slope); c.drive(900); c.run(60, slope)
            // Pulled up and switched off at once, too quick for a settled reading.
            c.run(3, slope); c.off(3600); c.run(60, slope); c.drive(900)
            assertEquals("slope $slope", emptyList<Double>(), c.fills)
        }
    }

    @Test fun plugDropoutsAreNotFillUps() {
        val c = Car(50.0)
        c.drive(300); c.off(5); c.drive(60); c.run(20, 9.0); c.off(8); c.run(60, 9.0)  // short ones, one on a hill
        c.drive(100); c.off(200, moving = true); c.run(60, 10.0); c.drive(300)          // a long one while driving
        assertEquals(emptyList<Double>(), c.fills)
    }

    @Test fun openingTheAppOnAHillIsNotAFillUp() {
        val c = Car(50.0); c.run(300, slope = 9.0); c.drive(600)
        assertEquals(emptyList<Double>(), c.fills)
    }

    @Test fun aRealFillIsSpottedAtThePump() {
        for (slope in listOf(-5.0, 0.0, 5.0)) {
            val c = Car(20.0)
            c.drive(600); c.run(20, slope); c.off(300); c.fuel = 74.0; c.run(40, slope)
            assertEquals("slope $slope", 1, c.fills.size)
            assertEquals(20.0, c.fills[0], 3.0)
            assertEquals(74.0, c.g.level!!, 3.0) // the slope doesn't end up in the gauge
            assertTrue(c.said.any { "same spot" in it })
            c.drive(900)
            assertEquals(1, c.fills.size)
        }
    }

    @Test fun drivingStraightOffIsSpottedOnTheRoad() {
        val c = Car(20.0)
        c.drive(600); c.run(3); c.off(300); c.fuel = 74.0; c.run(4); c.drive(200)
        assertEquals(1, c.fills.size); assertEquals(20.0, c.fills[0], 3.0); assertEquals(74.0, c.g.level!!, 3.0)
    }

    @Test fun aSmallTopUpOnTheSpotIsSpotted() {
        val c = Car(40.0); c.drive(300); c.run(20); c.off(180); c.fuel = 50.0; c.run(30)
        assertEquals(1, c.fills.size)
    }

    @Test fun closedAtThePumpAndOpenedLater() {
        val c = Car(20.0); c.fuel = 74.0; c.run(10); c.drive(200)
        assertEquals(1, c.fills.size)
    }

    @Test fun loggingAFullTankMovesTheGaugeStraightAway() {
        val g = FuelSmoother(12.0)
        var t = 0L
        fun drive() { t += 1000; g.sample(76.1, true, true, t) }
        repeat(20) { drive() } // drove straight off, so the rise wasn't spotted yet
        assertTrue(g.level!! < 13)
        g.jumpTo(g.steady()!!)
        assertEquals(76.1, g.level!!, 0.0)
        repeat(200) { drive() }
        assertEquals(76.1, g.level!!, 0.01)
    }
}
