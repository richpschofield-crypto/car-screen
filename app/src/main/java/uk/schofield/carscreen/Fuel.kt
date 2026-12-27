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
    fun calibrated(raw: Double?, prefs: Prefs): Double? {
        raw ?: return null
        val span = prefs.fuelFullRaw - prefs.fuelEmptyRaw
        if (span < 20f) return raw
        return ((raw - prefs.fuelEmptyRaw) / span * 100.0).coerceIn(0.0, 100.0)
    }

    fun litresLeft(pct: Double?, prefs: Prefs): Int? = pct?.let { (it / 100.0 * prefs.tankLitres).roundToInt() }

    /** The Astra's own empty and full readings. Another car would need its own two numbers here. */
    const val START_EMPTY = 9.7f
    const val START_FULL = 76.1f
    /** How far a fill-up may move those before the answer is put down to a bad reading. */
    private const val EMPTY_LEEWAY = 5f
    private const val FULL_LEEWAY = 3f

    data class Scale(val empty: Float, val full: Float)

    fun sensible(s: Scale) =
        s.empty in START_EMPTY - EMPTY_LEEWAY..START_EMPTY + EMPTY_LEEWAY && s.full in START_FULL - FULL_LEEWAY..START_FULL + FULL_LEEWAY

    /**
     * What one brim fill says the car's empty and full readings are. [full] is the reading with the tank
     * full; [before] is the one from before [litres] went in, or below 0 if not known. Null if the answer
     * makes no sense, which means one of the readings was wrong.
     */
    fun learn(full: Float, before: Float, litres: Float, tankLitres: Float, oldEmpty: Float): Scale? {
        // Fraction of the tank that was in it before the fill. A small top-up can't say much about empty.
        val left = (tankLitres - litres) / tankLitres
        val empty = if (before < 0f || left !in 0f..0.5f) oldEmpty else (before - full * left) / (1f - left)
        return Scale(empty, full).takeIf(::sensible)
    }

    /**
     * Filled to the brim with [litres] put in, and [full] the car's steady reading now. Works out the
     * calibration from it; later fills are averaged in so one odd fill can't throw the gauge out.
     * Returns a short line saying what changed, or why nothing did.
     */
    fun brimmed(litres: Float, full: Double?, prefs: Prefs): String {
        if (full == null) return "No fuel reading from the car yet. Start the engine, wait a few seconds and try again."
        if (litres <= 0f || litres > prefs.tankLitres * 1.1f) return "That's more than the ${prefs.tankLitres.roundToInt()}-litre tank holds. Check the litres."
        val now = learn(full.toFloat(), prefs.fuelBeforeFillRaw, litres.coerceAtMost(prefs.tankLitres), prefs.tankLitres, prefs.fuelEmptyRaw)
        prefs.fuelBeforeFillRaw = -1f
        if (now == null) return "Fuel gauge settings left alone: the car's readings around that fill-up don't fit a full tank."
        val n = prefs.fuelFills
        val empty = if (n == 0) now.empty else (prefs.fuelEmptyRaw * n + now.empty) / (n + 1)
        val newFull = if (n == 0) now.full else (prefs.fuelFullRaw * n + now.full) / (n + 1)
        prefs.changeFuelCalibration(empty, newFull, n + 1)
        return "Saved: the car's ${fmt(newFull)}% now shows as full and ${fmt(empty)}% as empty."
    }

    fun reset(prefs: Prefs) {
        prefs.changeFuelCalibration(START_EMPTY, START_FULL, 0)
    }

    fun fmt(v: Float) = String.format(java.util.Locale.UK, "%.1f", v)
}
