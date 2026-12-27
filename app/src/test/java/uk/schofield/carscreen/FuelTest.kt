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

    @Test fun loggingAFullTankMovesTheGaugeStraightAway() {
        val g = FuelSmoother(12.0)
        repeat(20) { g.sample(76.1, moving = true) } // drove straight off, so the rise wasn't spotted
        assertTrue(g.level!! < 13)
        g.jumpTo(g.steady()!!)
        assertEquals(76.1, g.level!!, 0.0)
        g.sample(76.1, moving = true)
        assertEquals(76.1, g.level!!, 0.01)
        g.pause()
        assertNull(g.steady())
    }
}
