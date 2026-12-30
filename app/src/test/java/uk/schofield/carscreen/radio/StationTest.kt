package uk.schofield.carscreen.radio

import org.junit.Assert.*
import org.junit.Test

class StationTest {
    private fun station(id: String) = Favourites.first { it.id == id }

    @Test fun nationIsTheWelshOne() {
        val s = station("nation")
        for (n in listOf("Nation Radio Wales", "nation radio - Wales", "Nation Radio Wales 106.8 FM")) assertTrue(n, s.matches(n))
        for (n in listOf("Nation Radio", "Nation Radio UK", "Nation Radio London", "Nation Radio Yorkshire", "Nation Radio North Wales",
            "Nation Radio West Wales", "Nation Radio Scotland", "International Radio Wales")) assertFalse(n, s.matches(n))
    }

    @Test fun theOthersAreUnchanged() {
        assertTrue(station("jackie").matches("Radio Jackie")); assertTrue(station("abs90s").matches("Absolute Radio 90s"))
        assertTrue(station("dragon").matches("Dragon Radio")); assertFalse(station("dragon").matches("Dragon Radio North Wales"))
        assertEquals(listOf("jackie", "dragon", "abs90s", "nation"), Favourites.map { it.id })
    }
}
