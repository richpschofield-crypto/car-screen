package uk.schofield.carscreen.trip

/** What the car is doing this second. */
data class Reading(
    val connected: Boolean,
    val rpm: Double? = null,
    val obdKmh: Double? = null,
    val gpsKmh: Double? = null,
    val airGps: Double? = null,
    val loadPct: Double? = null,
    val counterKm: Double? = null,
    /** False when the car has no distance counter, so the total has to be built from speed. */
    val hasCounter: Boolean = true,
)

data class TripState(
    val totals: Totals = Totals(),
    val fills: List<Fill> = emptyList(),
    val trip: Trip? = null,
    val past: List<Trip> = emptyList(),
    val pending: PendingFill? = null,
)

/** One line of the Past trips page. [running] is the trip still going, or on a break that could yet carry on. */
data class PastTrip(val trip: Trip, val litres: Double?, val cost: Double?, val running: Boolean = false)

/** Everything the Trip and fuel page shows, worked out from a [TripState]. */
data class TripView(
    val trip: Trip?,
    val tripRunning: Boolean,
    val tripLitres: Double?,
    val tripCost: Double?,
    val lastFiveMpg: Double?,
    val price: Double?,
    val tankKm: Double?,
    val tankLitres: Double?,
    val tankEconomy: Economy?,
    val tankCost: Double?,
    val rangeKm: Double?,
    /** Newest first, each with the economy of the tank that followed it. */
    val fills: List<Pair<Fill, Economy?>>,
    val pending: PendingFill?,
    /** Newest first. */
    val trips: List<PastTrip> = emptyList(),
)

/** Turns once-a-second readings into trips and totals. No Android in here, so the rules can be tested. */
class TripRecorder(var state: TripState = TripState()) {
    private var lastObdAt = 0L

    /** Returns true when something worth saving straight away has changed. */
    fun tick(now: Long, seconds: Double, r: Reading): Boolean {
        val before = state.trip
        val dt = seconds.coerceIn(0.0, 3.0)
        endTripIfOver(now)
        if (r.connected && r.rpm != null) lastObdAt = now
        // With the plug missing for a moment, GPS carries the trip on. It never starts one, so
        // taking the tablet on a train doesn't count as a drive.
        val inCar = r.connected || (now - lastObdAt < OBD_GAP_MS && state.trip != null)
        val running = r.connected && (r.rpm ?: 0.0) > 300
        val kmh = (if (r.connected) r.obdKmh else r.gpsKmh?.takeIf { it >= 3.0 }) ?: 0.0
        val km = if (inCar) kmh * dt / 3600.0 else 0.0
        val modelled = r.connected && r.airGps != null && r.loadPct != null && r.rpm != null
        val litres = if (modelled && running) TripMaths.litresPerHour(r.airGps!!, r.loadPct!!) * dt / 3600.0 else 0.0
        val modelKm = if (modelled) km else 0.0

        var t = state.totals
        if (r.hasCounter) r.counterKm?.takeIf { r.connected }?.let { c ->
            val last = t.counterKm
            val odo = t.odoKm
            t = when {
                odo == null -> t.copy(odoKm = c, counterKm = c)
                // Going backwards, or a huge jump, means the car's counter was reset: carry on from here.
                last == null || c < last || c - last > 5000 -> t.copy(counterKm = c)
                else -> t.copy(odoKm = odo + (c - last), counterKm = c)
            }
        } else t = t.copy(odoKm = (t.odoKm ?: 0.0) + km)
        t = t.copy(modelKm = t.modelKm + modelKm, modelL = t.modelL + litres)

        var trip = state.trip
        if (running || km > 0) {
            trip = trip ?: Trip(now, now)
            trip = trip.copy(lastActive = now, km = trip.km + km, modelKm = trip.modelKm + modelKm, modelL = trip.modelL + litres)
        }
        state = state.copy(totals = t, trip = trip)
        return (before == null) != (trip == null)
    }

    /** A break of over an hour ends the trip; anything shorter (fuel, a meal) stays part of it. */
    private fun endTripIfOver(now: Long) {
        val t = state.trip ?: return
        if (now - t.lastActive > TRIP_GAP_MS) finishTrip()
    }

    fun finishTrip() {
        val t = state.trip ?: return
        val keep = t.km >= 0.3
        val done = t.copy(litres = litresFor(t, null), price = price())
        state = state.copy(trip = null, past = if (keep) (listOf(done) + state.past).take(100) else state.past)
    }

    /** The gauge spotted fuel going in. Ignored when a fill-up has just been typed in by hand. */
    fun fillSpotted(now: Long, beforePct: Double, afterPct: Double) {
        if (state.fills.any { now - it.at in 0..JUST_FILLED_MS }) return
        // The gauge can rise in more than one step. A second rise soon after belongs to the same fill-up.
        state.pending?.takeIf { now - it.at in 0..SAME_FILL_MS }?.let {
            state = state.copy(pending = it.copy(afterPct = afterPct)); return
        }
        val t = state.totals
        state = state.copy(pending = PendingFill(now, beforePct, afterPct, t.odoKm, t.modelKm, t.modelL))
    }

    /** False once the car has done more than a few miles since the gauge spotted the fill-up. */
    fun justFilled(): Boolean {
        val then = (state.pending ?: return true).odoKm ?: return true
        return (state.totals.odoKm ?: return true) - then <= 10.0
    }

    fun later() { state = state.copy(pending = state.pending?.copy(later = true)) }
    fun noFill() { state = state.copy(pending = null) }

    /**
     * Save a fill-up. With one spotted by the gauge, it belongs to that moment; otherwise to now, or to [at]
     * for an earlier one, where [counterThen] is the car's distance reading that day if known.
     */
    fun addFill(now: Long, litres: Double, price: Double, brim: Boolean, levelPct: Double?, tankL: Double, at: Long? = null, counterThen: Double? = null) {
        val t = state.totals
        val p = state.pending
        val f = when {
            at != null -> {
                val shift = if (t.odoKm != null && t.counterKm != null) t.odoKm - t.counterKm else 0.0
                Fill(at, litres, price, brim, if (brim) 100.0 else null, counterThen?.plus(shift), t.modelKm, t.modelL)
            }
            p != null -> Fill(p.at, litres, price, brim, if (brim) 100.0 else p.afterPct, p.odoKm, p.modelKm, p.modelL)
            // The gauge hasn't seen it yet, so add the litres to what it last showed.
            else -> Fill(now, litres, price, brim, if (brim) 100.0 else levelPct?.let { (it + litres / tankL * 100).coerceAtMost(100.0) }, t.odoKm, t.modelKm, t.modelL)
        }
        state = state.copy(fills = (state.fills + f).sortedBy { it.at }, pending = if (at == null) null else p)
    }

    fun changeFill(old: Fill, litres: Double, price: Double, brim: Boolean) {
        val level = if (brim) 100.0 else if (old.brim) null else old.levelPct
        state = state.copy(fills = state.fills.map { if (it == old) it.copy(litres = litres, price = price, brim = brim, levelPct = level) else it })
    }

    fun removeFill(f: Fill) { state = state.copy(fills = state.fills - f) }

    /** Trips always use the newest price paid. */
    fun price(): Double? = state.fills.lastOrNull()?.price

    private var tankLitres = 56.0

    private fun litresFor(t: Trip, tank: Economy?): Double? {
        val usual = tank ?: TripMaths.lastFullTank(state.fills, tankLitres)
        return TripMaths.tripLitres(t, TripMaths.correction(state.fills, state.totals, tank, usual, tankLitres), usual)
    }

    fun view(levelPct: Double?, tankL: Double): TripView {
        tankLitres = tankL
        val s = state
        val last = s.fills.lastOrNull()
        val since = TripMaths.sinceFill(last, s.totals.odoKm, levelPct, tankL)
        val tank = TripMaths.tankEconomy(last, s.totals.odoKm, levelPct, tankL)
        val usual = tank ?: TripMaths.lastFullTank(s.fills, tankL)
        val trip = s.trip ?: s.past.firstOrNull()
        val litres = trip?.let { litresFor(it, tank) }
        val five = s.past.take(5).mapNotNull { t -> litresFor(t, tank)?.takeIf { it > 0 }?.let { t.km to it } }
        return TripView(
            trip = trip, tripRunning = s.trip != null, tripLitres = litres,
            tripCost = litres?.let { l -> (trip.price ?: price())?.times(l) },
            lastFiveMpg = if (five.isEmpty()) null else TripMaths.mpg(five.sumOf { it.first }, five.sumOf { it.second }),
            price = price(),
            tankKm = since?.first, tankLitres = since?.second, tankEconomy = tank,
            // Like the average, this waits until the gauge has moved enough to mean something.
            tankCost = tank?.let { last?.price?.times(it.litres) },
            rangeKm = usual?.let { u -> TripMaths.litresLeft(last, s.totals.odoKm, levelPct, u, tankL)?.div(u.lPerKm) },
            fills = s.fills.mapIndexed { i, f -> f to (if (i == s.fills.lastIndex) tank else TripMaths.between(s.fills, i, tankL)) }.reversed(),
            pending = s.pending,
            trips = listOfNotNull(s.trip?.let { line(it, tank, true) }) + s.past.map { line(it, tank, false) },
        )
    }

    private fun line(t: Trip, tank: Economy?, running: Boolean): PastTrip {
        val l = litresFor(t, tank)
        return PastTrip(t, l, l?.let { (t.price ?: price())?.times(it) }, running)
    }

    companion object {
        private const val TRIP_GAP_MS = 60 * 60_000L
        /** Trips used to end after this long. */
        private const val OLD_GAP_MS = 15 * 60_000L

        /**
         * Joins up trips saved when a 15-minute stop ended them, so breaks of up to an hour count as one trip.
         * Trips closer together than 15 minutes were split on purpose with Reset trip, and stay split.
         */
        fun joinBreaks(s: TripState): TripState {
            val out = ArrayList<Trip>()
            for (t in s.past.reversed() + listOfNotNull(s.trip)) {
                val a = out.lastOrNull()
                if (a != null && t.startAt - a.lastActive in OLD_GAP_MS..TRIP_GAP_MS) out[out.lastIndex] = Trip(
                    a.startAt, t.lastActive, a.km + t.km, a.modelKm + t.modelKm, a.modelL + t.modelL,
                    if (a.litres != null && t.litres != null) a.litres + t.litres else null, t.price,
                ) else out.add(t)
            }
            val trip = if (s.trip != null) out.removeAt(out.lastIndex) else null
            return s.copy(trip = trip, past = out.reversed())
        }

        private const val OBD_GAP_MS = 10 * 60_000L
        private const val SAME_FILL_MS = 30 * 60_000L
        private const val JUST_FILLED_MS = 2 * 3600_000L
    }
}
