package uk.schofield.carscreen.trip

/** A fill-up. The totals are what the car had done when the fuel went in, so later figures are measured from there. */
data class Fill(
    val at: Long,
    val litres: Double,
    /** Pounds per litre. */
    val price: Double,
    val brim: Boolean,
    /** Tank level straight after, 0-100, or null if not known. A brim fill is always 100. */
    val levelPct: Double?,
    val odoKm: Double?,
    val modelKm: Double = 0.0,
    val modelL: Double = 0.0,
) {
    val total get() = litres * price
}

/** The fuel level has jumped while standing still, and we haven't been told what was paid yet. */
data class PendingFill(
    val at: Long, val beforePct: Double, val afterPct: Double,
    val odoKm: Double?, val modelKm: Double, val modelL: Double, val later: Boolean = false,
)

/**
 * Running totals that only ever go up. [odoKm] follows the car's own distance counter, so it includes
 * driving done while Car Screen was off. The model totals cover only what Car Screen saw.
 */
data class Totals(val odoKm: Double? = null, val counterKm: Double? = null, val modelKm: Double = 0.0, val modelL: Double = 0.0)

data class Trip(
    val startAt: Long, val lastActive: Long,
    val km: Double = 0.0, val modelKm: Double = 0.0, val modelL: Double = 0.0,
    /** Fixed once the trip is over, if the estimate could be checked by then. Until it can be, litres stays null. */
    val litres: Double? = null, val price: Double? = null,
)

/** Fuel used over a distance. [exact] when it's from brim to brim, otherwise it leans on the gauge. */
data class Economy(val km: Double, val litres: Double, val exact: Boolean) {
    val lPerKm get() = litres / km
    val mpg get() = TripMaths.mpg(km, litres)
}

object TripMaths {
    const val KM_PER_MILE = 1.609344
    const val L_PER_GALLON = 4.54609

    /** A diesel's load reading is how much of its smoke limit it is using, and that limit is about 17 parts air to 1 of fuel. */
    private const val AIR_TO_FUEL = 17.0
    private const val GRAMS_PER_LITRE = 835.0

    /** Below these the gauge isn't fine enough to say anything sensible. */
    private const val MIN_TANK_L = 5.0
    private const val MIN_TANK_KM = 50.0
    private const val MIN_MODEL_KM = 150.0
    private const val MIN_FIRST_KM = 5.0

    fun mpg(km: Double, litres: Double) = (km / KM_PER_MILE) / (litres / L_PER_GALLON)

    /** Estimated fuel flow in litres an hour, from the air going in (g/s) and the engine load (%). */
    fun litresPerHour(airGps: Double, loadPct: Double) = airGps * (loadPct / 100.0) / AIR_TO_FUEL * 3600.0 / GRAMS_PER_LITRE

    /** Economy between fill [i] and the one after it. Fills must be oldest first. */
    fun between(fills: List<Fill>, i: Int, tankL: Double): Economy? {
        val a = fills.getOrNull(i) ?: return null
        val b = fills.getOrNull(i + 1) ?: return null
        val km = (b.odoKm ?: return null) - (a.odoKm ?: return null)
        val used = ((a.levelPct ?: return null) - (b.levelPct ?: return null)) / 100.0 * tankL + b.litres
        return if (km < MIN_TANK_KM || used < MIN_TANK_L) null else Economy(km, used, a.brim && b.brim)
    }

    /** Litres and distance since the last fill, by the gauge. */
    fun sinceFill(last: Fill?, odoKm: Double?, levelPct: Double?, tankL: Double): Pair<Double, Double>? {
        val km = (odoKm ?: return null) - (last?.odoKm ?: return null)
        val used = ((last.levelPct ?: return null) - (levelPct ?: return null)) / 100.0 * tankL
        return if (km < 0) null else km to used.coerceAtLeast(0.0)
    }

    fun tankEconomy(last: Fill?, odoKm: Double?, levelPct: Double?, tankL: Double): Economy? =
        sinceFill(last, odoKm, levelPct, tankL)?.let { (km, l) -> if (km < MIN_TANK_KM || l < MIN_TANK_L) null else Economy(km, l, false) }

    /**
     * Fuel left in litres. After a fill-up the car's gauge sits at full for a while, so until it has dropped by
     * about 5 litres this goes by the miles driven and the [usual] economy. After that it's the gauge.
     */
    fun litresLeft(last: Fill?, odoKm: Double?, levelPct: Double?, usual: Economy?, tankL: Double): Double? {
        val byGauge = (levelPct ?: return null) / 100.0 * tankL
        val (km, used) = sinceFill(last, odoKm, levelPct, tankL) ?: return byGauge
        if (used >= MIN_TANK_L || usual == null) return byGauge
        return ((last?.levelPct ?: return byGauge) / 100.0 * tankL - km * usual.lPerKm).coerceAtLeast(0.0)
    }

    /** The latest finished tank we can work out. */
    fun lastFullTank(fills: List<Fill>, tankL: Double): Economy? =
        (fills.size - 2 downTo 0).firstNotNullOfOrNull { between(fills, it, tankL) }

    /**
     * How far the engine estimate is out, judged by real litres where there are any, else by the gauge.
     * Until there's enough driving recorded alongside a tank to compare like with like, everything recorded
     * so far is set against [usual], the economy of this tank or the last. Null when there's nothing to judge by.
     */
    fun correction(fills: List<Fill>, totals: Totals, tank: Economy?, usual: Economy?, tankL: Double): Double? {
        fun ratio(e: Economy, km: Double, l: Double, minKm: Double) =
            if (km < minKm || l <= 0) null else (e.lPerKm / (l / km)).coerceIn(0.4, 3.0)
        for (i in fills.size - 2 downTo 0) {
            val e = between(fills, i, tankL) ?: continue
            ratio(e, fills[i + 1].modelKm - fills[i].modelKm, fills[i + 1].modelL - fills[i].modelL, MIN_MODEL_KM)?.let { return it }
        }
        val last = fills.lastOrNull()
        if (tank != null && last != null && tank.litres >= 10)
            ratio(tank, totals.modelKm - last.modelKm, totals.modelL - last.modelL, MIN_MODEL_KM)?.let { return it }
        return usual?.let { ratio(it, totals.modelKm, totals.modelL, MIN_FIRST_KM) }
    }

    /** Litres for a trip: the corrected engine estimate, plus the usual economy for any stretch the plug missed. */
    fun tripLitres(t: Trip, correction: Double?, usual: Economy?): Double? {
        t.litres?.let { return it }
        val seen = t.modelL * (correction ?: return null)
        val missed = (t.km - t.modelKm).coerceAtLeast(0.0)
        if (missed < 0.05) return seen
        val rate = usual?.lPerKm ?: if (t.modelKm > 1) seen / t.modelKm else return null
        return seen + missed * rate
    }

    /** Accepts pounds (1.459) or pence (145.9) per litre. */
    fun pricePerLitre(typed: Double) = if (typed > 10) typed / 100.0 else typed
}
