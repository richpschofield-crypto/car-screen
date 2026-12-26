package uk.schofield.carscreen.nav

import org.junit.Assert.*
import org.junit.Test

class ResumeRouteTest {
    private val hour = 3600_000L
    private val at = 1000 * hour

    @Test fun staysForTwelveHours() {
        assertEquals("Bath", ResumeRoute.current("Bath", at, at))
        assertEquals("Bath", ResumeRoute.current("Bath", at, at + 11 * hour))
        assertNull(ResumeRoute.current("Bath", at, at + 12 * hour))
        assertNull(ResumeRoute.current(null, at, at)); assertNull(ResumeRoute.current(" ", at, at))
    }

    @Test fun homeAndWorkShowByName() {
        assertEquals("Home", ResumeRoute.label("1 A Street", "1 A Street", "2 B Street"))
        assertEquals("Work", ResumeRoute.label("2 B Street", "1 A Street", "2 B Street"))
        assertEquals("Bath", ResumeRoute.label("Bath", "", ""))
    }

    @Test fun onlyRoutesThatStartedAreKeptAndArrivingClearsThem() {
        assertEquals(ResumeRoute.Action.SAVE, ResumeRoute.onStatus(NavStatus.GUIDING))
        assertEquals(ResumeRoute.Action.CLEAR, ResumeRoute.onStatus(NavStatus.ARRIVED))
        for (s in NavStatus.entries - NavStatus.GUIDING - NavStatus.ARRIVED) assertEquals(ResumeRoute.Action.LEAVE, ResumeRoute.onStatus(s))
    }
}
