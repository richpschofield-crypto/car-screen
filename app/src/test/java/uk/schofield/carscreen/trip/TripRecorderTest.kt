package uk.schofield.carscreen.trip

import org.junit.Assert.*
import org.junit.Test

class TripRecorderTest {
    private val tank = 56.0
    private val min = 60_000L

    private fun TripRecorder.drive(from: Long, seconds: Int, r: Reading): Long {
        for (i in 1..seconds) tick(from + i * 1000L, 1.0, r)
        return from + seconds * 1000L
    }
    private val idle = Reading(true, rpm = 771.0, obdKmh = 0.0, airGps = 6.9, loadPct = 29.0, counterKm = 1000.0)
    private val cruise = Reading(true, rpm = 1900.0, obdKmh = 96.0, airGps = 25.0, loadPct = 60.0, counterKm = 1000.0)

    /** A log with one finished tank in it that agreed with the engine estimate. The newest price is £1.50. */
    private fun checked() = TripRecorder(TripState(
        totals = Totals(1000.0, 1000.0, 800.0, 40.0),
        fills = listOf(Fill(-2, 50.0, 1.40, true, 100.0, 200.0), Fill(-1, 40.0, 1.50, true, 100.0, 1000.0, 800.0, 40.0)),
    ))

    @Test fun engineEstimateIsSensible() {
        // The Astra's own idle reading; a warm 1.6 diesel idles on roughly half a litre an hour.
        assertEquals(0.5, TripMaths.litresPerHour(6.9, 29.0), 0.05)
        assertEquals(0.0, TripMaths.litresPerHour(20.0, 0.0), 0.0) // coasting in gear
    }

    @Test fun tankFiguresMatchTheCarScans() {
        // Brimmed at 18938 km; later the car read 19395 km and 42.4%, which is 49.2% on the gauge.
        val r = TripRecorder()
        r.addFill(9_000_000, 50.0, 1.50, true, null, tank, at = 1000, counterThen = 18938.0)
        r.tick(10_000_000, 1.0, idle.copy(counterKm = 19395.0))
        val v = r.view((42.4 - 9.7) / (76.1 - 9.7) * 100, tank)
        assertEquals(284.0, v.tankKm!! / TripMaths.KM_PER_MILE, 0.5)
        assertEquals(28.4, v.tankLitres!!, 0.1)
        assertEquals(45.4, v.tankEconomy!!.mpg, 0.3)
        assertEquals(42.6, v.tankCost!!, 0.2)
        assertEquals(276.0, v.rangeKm!! / TripMaths.KM_PER_MILE, 3.0)
    }

    @Test fun brimToBrimUsesTheRealLitres() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(1, 50.0, 1.5, true, 100.0, tank)
        r.tick(100 * min, 1.0, idle.copy(counterKm = 1700.0))
        r.fillSpotted(200 * min, 20.0, 98.0)
        r.addFill(210 * min, 42.0, 1.6, true, 98.0, tank)
        val (_, e) = r.view(98.0, tank).fills[1]
        assertTrue(e!!.exact)
        assertEquals(TripMaths.mpg(700.0, 42.0), e.mpg, 0.001)
        assertEquals(1.6, r.price()!!, 0.0)
        assertNull(r.state.pending)
    }

    @Test fun partFillAllowsForTheGauge() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(1, 50.0, 1.5, true, 100.0, tank)
        r.tick(100 * min, 1.0, idle.copy(counterKm = 1500.0))
        r.fillSpotted(200 * min, 40.0, 75.0)
        r.addFill(200 * min, 19.6, 1.5, false, 75.0, tank)
        val e = r.view(75.0, tank).fills[1].second!!
        assertFalse(e.exact)
        assertEquals(33.6, e.litres, 0.001) // 100% down to 40% of 56 litres
    }

    @Test fun aTripAddsUpAndUsesTheNewestPrice() {
        val r = checked()
        r.drive(10 * min, 1800, cruise)
        val v = r.view(90.0, tank)
        assertEquals(48.0, v.trip!!.km, 0.01)
        val expected = TripMaths.litresPerHour(25.0, 60.0) / 2
        assertEquals(expected, v.tripLitres!!, 0.01)
        assertEquals(expected * 1.5, v.tripCost!!, 0.01)
        r.addFill(41 * min, 10.0, 1.80, false, 90.0, tank)
        assertEquals(expected * 1.8, r.view(90.0, tank).tripCost!!, 0.01)
    }

    @Test fun shortStopsStayInTheTripLongOnesEndIt() {
        val r = TripRecorder()
        var t = r.drive(0, 600, cruise)
        val start = r.state.trip!!.startAt
        val off = Reading(false)
        t = r.drive(t, 59 * 60, off)
        t = r.drive(t, 60, cruise)
        assertEquals(start, r.state.trip!!.startAt)
        t = r.drive(t, 61 * 60, off)
        assertNull(r.state.trip)
        assertEquals(1, r.state.past.size)
        assertFalse(r.view(null, tank).tripRunning)
        r.drive(t, 60, cruise)
        assertTrue(r.state.trip!!.startAt > start)
    }

    @Test fun oldTripsKeepTheirPrice() {
        val r = checked()
        val t = r.drive(10 * min, 600, cruise)
        r.drive(t, 61 * 60, Reading(false))
        val cost = r.view(90.0, tank).tripCost!!
        r.addFill(90 * min, 10.0, 1.80, false, 90.0, tank)
        assertEquals(cost, r.view(90.0, tank).tripCost!!, 0.0001)
    }

    @Test fun gpsBridgesAGapButNeverStartsATrip() {
        val r = checked()
        val train = Reading(false, gpsKmh = 100.0)
        var t = r.drive(0, 600, train)
        assertNull(r.state.trip)
        t = r.drive(t, 600, cruise)
        val km = r.state.trip!!.km
        r.drive(t, 60, train)
        assertEquals(km + 100.0 / 60, r.state.trip!!.km, 0.01)
        assertTrue(r.view(null, tank).tripLitres!! > r.state.trip!!.modelL)
    }

    @Test fun tabletLeftBehindOnATrainStopsCounting() {
        val r = TripRecorder()
        val t = r.drive(0, 60, cruise)
        r.drive(t, 3600, Reading(false, gpsKmh = 100.0))
        assertTrue(r.state.past.sumOf { it.km } + (r.state.trip?.km ?: 0.0) < 20)
    }

    @Test fun drivingWithTheScreenOffStillCountsForTheTank() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(1, 50.0, 1.5, true, 100.0, tank)
        r.tick(1000 * min, 1.0, idle.copy(counterKm = 1200.0))
        assertEquals(200.0, r.view(70.0, tank).tankKm!!, 0.0)
        r.tick(1001 * min, 1.0, idle.copy(counterKm = 0.0))   // garage cleared the codes
        r.tick(1002 * min, 1.0, idle.copy(counterKm = 30.0))
        assertEquals(230.0, r.view(70.0, tank).tankKm!!, 0.0)
    }

    @Test fun aFillTypedByHandIsNotAskedForAgain() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(min, 28.0, 1.5, false, 20.0, tank)
        assertEquals(70.0, r.state.fills[0].levelPct!!, 0.001)
        r.fillSpotted(5 * min, 20.0, 70.0)
        assertNull(r.state.pending)
        r.fillSpotted(500 * min, 20.0, 70.0)
        assertNotNull(r.state.pending)
    }

    @Test fun estimateIsCorrectedAgainstRealFuel() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(1, 50.0, 1.5, true, 100.0, tank)
        r.drive(min, 7200, cruise)                             // 192 km, estimated ~7.6 litres
        val seen = r.state.totals.modelL
        r.tick(300 * min, 1.0, cruise.copy(counterKm = 1192.0))
        r.addFill(301 * min, seen * 1.2, 1.5, true, 100.0, tank)
        assertEquals(1.2, TripMaths.correction(r.state.fills, r.state.totals, null, null, tank)!!, 0.01)
    }

    @Test fun pricesInPenceOrPounds() {
        assertEquals(1.459, TripMaths.pricePerLitre(145.9), 1e-9)
        assertEquals(1.459, TripMaths.pricePerLitre(1.459), 1e-9)
    }

    @Test fun nothingKnownShowsNothing() {
        val v = TripRecorder().view(null, tank)
        assertNull(v.trip); assertNull(v.tripCost); assertNull(v.tankKm); assertNull(v.rangeKm)
    }

    /** The drive of 24 December: 34.3 miles showed 82.7 mpg, when the tank was averaging about 45. */
    private fun christmasEve() = TripRecorder(TripState(
        totals = Totals(19506.0, 19506.0, 55.2, 1.885),
        past = listOf(Trip(1000, 2000, 55.2, 55.2, 1.885)),
    ))
    private val gaugeThen = (33.7 - 9.7) / (76.1 - 9.7) * 100

    @Test fun nothingIsClaimedBeforeAFillUp() {
        val v = christmasEve().view(gaugeThen, tank)
        assertNotNull(v.trip)
        assertNull(v.tripLitres); assertNull(v.tripCost); assertNull(v.lastFiveMpg)
    }

    @Test fun theChristmasEveTripComesOutRight() {
        val r = christmasEve()
        r.addFill(3000, 51.0, 1.79, true, gaugeThen, tank, at = 500, counterThen = 18938.0)
        val v = r.view(gaugeThen, tank)
        assertEquals(44.9, v.tankEconomy!!.mpg, 0.2)
        assertEquals(44.9, TripMaths.mpg(v.trip!!.km, v.tripLitres!!), 0.2)
        assertEquals(44.9, v.lastFiveMpg!!, 0.2)
        assertEquals(6.22, v.tripCost!!, 0.05)
    }

    @Test fun aThriftyTripStillBeatsAThirstyOne() {
        val r = christmasEve()
        r.addFill(3000, 51.0, 1.79, true, gaugeThen, tank, at = 500, counterThen = 18938.0)
        r.drive(10 * min, 1800, cruise.copy(loadPct = 80.0, counterKm = 19506.0))
        val thirsty = r.view(gaugeThen, tank)
        r.finishTrip()
        r.drive(60 * min, 1800, cruise.copy(loadPct = 40.0, counterKm = 19506.0))
        val thrifty = r.view(gaugeThen, tank)
        assertTrue(thrifty.tripLitres!! < thirsty.tripLitres!! * 0.7)
    }

    /** Soon after a brim fill the gauge has barely moved, which made the cost too low and the range too high. */
    private fun justFilled(kmSince: Double) = TripRecorder(TripState(
        totals = Totals(1878.0 + kmSince, 1878.0 + kmSince),
        fills = listOf(Fill(1, 50.0, 1.50, true, 100.0, 1000.0), Fill(2, 53.0, 1.60, true, 100.0, 1878.0)),
    ))

    @Test fun aGaugeStuckAtFullIsNotBelieved() {
        for (gauge in listOf(94.4, 100.0)) {
            val v = justFilled(74.0).view(gauge, tank)
            assertNull(v.tankCost); assertNull(v.tankEconomy)
            assertEquals(46.0, v.tankKm!! / TripMaths.KM_PER_MILE, 0.1)
            assertEquals(46.8, v.fills[1].second!!.mpg, 0.1)
            assertEquals(530.5, v.rangeKm!! / TripMaths.KM_PER_MILE, 1.0)
        }
    }

    @Test fun theGaugeTakesOverOnceItHasMoved() {
        val v = justFilled(300.0).view(70.0, tank)
        assertEquals(16.8, v.tankLitres!!, 0.01)
        assertEquals(16.8 * 1.60, v.tankCost!!, 0.01)
        assertEquals(300.0 / 16.8 * 39.2, v.rangeKm!!, 0.1)
    }

    @Test fun savedTripsWithShortBreaksAreJoined() {
        fun trip(from: Long, to: Long, litres: Double? = 1.0) = Trip(from * min, to * min, 10.0, 9.0, 0.5, litres, 1.5)
        // Oldest to newest: a 40-minute break, a 61-minute one, a 5-minute gap (Reset trip), a 20-minute break to now.
        val s = TripState(trip = trip(261, 270, null).copy(price = null), past = listOf(trip(235, 241), trip(200, 230), trip(100, 139), trip(30, 60)))
        val j = TripRecorder.joinBreaks(s)
        assertEquals(listOf(200L to 230L, 30L to 139L), j.past.map { it.startAt / min to it.lastActive / min })
        assertEquals(Trip(30 * min, 139 * min, 20.0, 18.0, 1.0, 2.0, 1.5), j.past[1])
        assertEquals(235 * min, j.trip!!.startAt); assertEquals(20.0, j.trip!!.km, 0.0); assertNull(j.trip!!.litres)
        assertEquals(TripState(), TripRecorder.joinBreaks(TripState()))
    }

    @Test fun pastTripsAreListedNewestFirst() {
        val r = checked()
        val t = r.drive(10 * min, 1800, cruise)
        r.drive(t, 61 * 60, Reading(false))
        r.drive(200 * min, 600, cruise)
        val v = r.view(90.0, tank)
        assertEquals(listOf(true, false), v.trips.map { it.running })
        assertEquals(48.0, v.trips[1].trip.km, 0.01)
        assertEquals(v.trips[1].litres!! * 1.5, v.trips[1].cost!!, 0.001)
        assertEquals(v.tripCost!!, v.trips[0].cost!!, 0.001)
    }

    @Test fun gaugeRisingInTwoStepsIsOneFillUp() {
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.fillSpotted(1 * min, 5.0, 70.0)
        r.fillSpotted(5 * min, 70.0, 99.0)
        assertEquals(5.0, r.state.pending!!.beforePct, 0.0)
        assertEquals(99.0, r.state.pending!!.afterPct, 0.0)
        assertTrue(r.justFilled())
        r.tick(6 * min, 1.0, idle.copy(counterKm = 1050.0))
        assertFalse(r.justFilled())
    }

    @Test fun sinceFillUpIsRightWithTheUsualCalibration() {
        // 27 Dec 2026: 67 miles after 53 litres at 175.9p, with the car reading 68%.
        val r = TripRecorder()
        r.tick(0, 1.0, idle)
        r.addFill(1, 53.0, 1.759, true, 100.0, tank)
        r.tick(100 * min, 1.0, idle.copy(counterKm = 1000.0 + 67 * TripMaths.KM_PER_MILE))
        val v = r.view((68.0 - 9.7) / (76.1 - 9.7) * 100, tank)
        assertEquals(6.8, v.tankLitres!!, 0.1)
        assertEquals(44.6, v.tankEconomy!!.mpg, 0.5)
        assertEquals(12.0, v.tankCost!!, 0.2)
        assertEquals(480.0, v.rangeKm!! / TripMaths.KM_PER_MILE, 10.0)
    }
}
