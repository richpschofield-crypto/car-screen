package uk.schofield.carscreen.trip

import org.junit.Assert.assertEquals
import org.junit.Test

class TripStoreTest {
    @Test fun whatIsSavedComesBackTheSame() {
        val full = TripState(
            Totals(1234.0, 1200.0, 300.5, 14.2),
            listOf(Fill(1, 40.0, 1.459, true, 100.0, 1000.0), Fill(2, 20.5, 1.5, false, null, null, 3.0, 4.0)),
            Trip(5, 6, 7.0, 6.5, 0.4),
            listOf(Trip(1, 2, 3.0, 3.0, 0.2, 0.21, 1.459), Trip(1, 2, 3.0)),
            PendingFill(9, 20.0, 80.0, null, 1.0, 2.0, true),
        )
        assertEquals(full, TripStore.read(TripStore.write(full)))
        assertEquals(TripState(), TripStore.read(TripStore.write(TripState())))
    }

    @Test fun tripsFromOlderVersionsAreJoinedOnce() {
        val s = TripState(past = listOf(Trip(1_800_000, 2_000_000, 5.0), Trip(1, 2, 3.0)))
        val text = TripStore.write(s)
        assertEquals(s, TripStore.read(text))
        val old = org.json.JSONObject(text).apply { remove("joined") }.toString()
        assertEquals(listOf(Trip(1, 2_000_000, 8.0)), TripStore.read(old).past)
    }
}
