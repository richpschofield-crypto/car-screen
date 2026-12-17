package uk.schofield.carscreen

import kotlin.math.roundToInt

/**
 * Turns the car's own fuel reading into a true 0–100% using the calibration in [Prefs].
 *
 * Seen on the Astra (Dec 2026): about 15.7% reported with ~5 litres left, and 76.1%
 * reported after 51 litres brimmed the 56-litre tank. So the car's "empty" is about 10%
 * and its "full" about 76%.
 */
object Fuel {
    /** A rise this big between two readings means the tank was filled. */
    private const val FILL_JUMP = 10f

    fun calibrated(raw: Double?, prefs: Prefs): Double? {
        raw ?: return null
        val span = prefs.fuelFullRaw - prefs.fuelEmptyRaw
        if (span < 20f) return raw
        return ((raw - prefs.fuelEmptyRaw) / span * 100.0).coerceIn(0.0, 100.0)
    }

    fun litresLeft(pct: Double?, prefs: Prefs): Int? = pct?.let { (it / 100.0 * prefs.tankLitres).roundToInt() }

    /** Call with each new reading from the car; remembers the level from before a fill-up. */
    fun noteReading(raw: Double, prefs: Prefs) {
        val last = prefs.fuelLastRaw
        if (last >= 0f && raw - last >= FILL_JUMP) prefs.fuelBeforeFillRaw = last
        prefs.fuelLastRaw = raw.toFloat()
    }

    /**
     * "Brimmed it" with [litres] put in. The car's reading now becomes full, and the reading
     * from before the fill-up tells us where empty is. Later fills are averaged in so one
     * odd fill can't throw the gauge out.
     * Returns a short line saying what changed, or why nothing did.
     */
    fun brimmed(litres: Float, prefs: Prefs): String {
        val full = prefs.fuelLastRaw
        if (full < 0f) return "No fuel reading from the car yet. Start the engine and try again."
        if (litres <= 0f || litres > prefs.tankLitres) return "That's more than the ${prefs.tankLitres.roundToInt()}-litre tank holds. Check the litres."

        var empty = prefs.fuelEmptyRaw
        val before = prefs.fuelBeforeFillRaw
        if (before in 0f..(full - 5f)) {
            // Fraction of the tank that was in it before the fill.
            val leftFrac = (prefs.tankLitres - litres) / prefs.tankLitres
            empty = if (leftFrac < 0.999f) (before - full * leftFrac) / (1f - leftFrac) else empty
        }
        empty = empty.coerceIn(0f, full - 20f)

        val fills = prefs.fuelFills
        val newFull = if (fills == 0) full else (prefs.fuelFullRaw * fills + full) / (fills + 1)
        val newEmpty = if (fills == 0 || before < 0f) empty else (prefs.fuelEmptyRaw * fills + empty) / (fills + 1)
        prefs.changeFuelCalibration(newEmpty, newFull, fills + 1)
        prefs.fuelBeforeFillRaw = -1f
        return "Saved: the car's ${fmt(newFull)}% now shows as full and ${fmt(newEmpty)}% as empty."
    }

    fun reset(prefs: Prefs) {
        prefs.changeFuelCalibration(9.7f, 76.1f, 0)
    }

    fun fmt(v: Float) = String.format(java.util.Locale.UK, "%.1f", v)
}
