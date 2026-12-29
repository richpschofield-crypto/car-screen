package uk.schofield.carscreen.obd

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/** The gear the car is in (null when not known, such as with the clutch down) and a nudge: 1 change up, -1 change down. */
data class GearState(val gear: Int? = null, val shift: Int = 0)

/**
 * Works out the gear from revs and speed. The spacing between the Astra's six gears is known; what isn't
 * is the final drive and exact tyre size, which scale all six together. That one number ([scale]) is learned
 * by driving: steady readings pile up in up to six heaps, and the scale is the one that lines the gears up with them.
 * Nothing is shown until at least three gears line up clearly.
 */
class GearTracker(saved: String? = null) {
    var scale: Double? = null
        private set
    private val heaps = IntArray(BINS)
    private var lastRatio = 0.0
    private var steady = 0
    private var gear: Int? = null
    private var sinceLearn = 0
    private var wish = 0
    private var wishSince = 0L
    private var lastKmh = 0.0
    private var trend = 0.0

    init {
        saved?.split('|')?.takeIf { it.size == 2 }?.let { (s, h) ->
            val v = h.split(',').mapNotNull { it.toIntOrNull() }
            if (v.size == BINS) v.forEachIndexed { i, n -> heaps[i] = n }
            scale = s.toDoubleOrNull()?.takeIf { it in MIN_SCALE..MAX_SCALE } ?: fit()
        }
    }

    fun save(): String = "${scale ?: ""}|${heaps.joinToString(",")}"

    /** Forget what gear we were in, when the car stops answering. */
    fun pause() { steady = 0; gear = null; wish = 0; lastRatio = 0.0; trend = 0.0; lastKmh = 0.0 }

    fun sample(rpm: Double, kmh: Double, load: Double?, atMs: Long): GearState {
        trend = trend * 0.8 + (kmh - lastKmh) * 0.2
        lastKmh = kmh
        if (kmh < 8 || rpm < 700) { pause(); lastKmh = kmh; return GearState() }
        val ratio = rpm / kmh
        steady = if (lastRatio > 0 && abs(ln(ratio / lastRatio)) < 0.03) steady + 1 else 0
        lastRatio = ratio
        if (steady >= 2 && kmh >= 20 && rpm >= 1000) learn(ratio)
        val s = scale ?: return GearState()
        val near = RATIOS.indices.minBy { abs(ln(ratio / (RATIOS[it] * s))) }
        val fits = abs(ln(ratio / (RATIOS[near] * s))) < 0.06
        if (!fits) { gear = null; wish = 0; return GearState() }
        if (steady >= 1) gear = near + 1
        val g = gear ?: return GearState()
        val now = advice(g, rpm, load)
        if (now != wish) { wish = now; wishSince = atMs }
        return GearState(g, if (wish != 0 && atMs - wishSince >= HOLD_MS) wish else 0)
    }

    private fun advice(g: Int, rpm: Double, load: Double?): Int {
        val l = load ?: 40.0
        // Working hard, hold on to the gear for longer; cruising, change up early.
        val upAt = 1900.0 + (l - 40).coerceIn(0.0, 60.0) / 60 * 900
        if (g < 6 && l > 5 && trend > -0.15 && rpm > upAt && rpm * RATIOS[g] / RATIOS[g - 1] > 1250) return 1
        if (g > 1 && trend > -0.15 && l > 15 && (rpm < 1000 || (rpm < 1250 && l > 75))) return -1
        return 0
    }

    private fun learn(ratio: Double) {
        val b = bin(ratio)
        if (b !in 0 until BINS) return
        heaps[b]++
        if (++sinceLearn < 40) return
        sinceLearn = 0
        if (heaps.sum() > 8000) for (i in heaps.indices) heaps[i] /= 2
        fit()?.let { scale = it }
    }

    /** The scale that best lines the six gears up with the heaps, or null while it's still a guess. */
    private fun fit(): Double? {
        if (heaps.sum() < 200) return null
        val total = heaps.sumOf { minOf(it, ENOUGH) }
        val tries = generateSequence(MIN_SCALE) { it * 1.003 }.takeWhile { it <= MAX_SCALE }.map { it to closeness(it) }.toList()
        val best = tries.maxBy { it.second }
        val rival = tries.filter { abs(ln(it.first / best.first)) > 0.06 }.maxOfOrNull { it.second } ?: 0.0
        if (inGears(best.first).count { it >= 40 } < 3 || best.second < total * 0.4 || best.second < rival * 1.2) return null
        // Settle on the middle of the heaps rather than the first scale that touches them all.
        var sum = 0.0; var n = 0
        for (i in heaps.indices) for (r in RATIOS) {
            val off = ln(centre(i) / (r * best.first))
            if (abs(off) < 0.035) { sum += off * minOf(heaps[i], ENOUGH); n += minOf(heaps[i], ENOUGH) }
        }
        return best.first * exp(sum / n)
    }

    /** How well the heaps sit on the gears: a reading dead on a gear counts 1, falling away within a few percent. */
    private fun closeness(s: Double): Double {
        var sum = 0.0
        for (i in heaps.indices) if (heaps[i] > 0) {
            val off = RATIOS.minOf { abs(ln(centre(i) / (it * s))) } / 0.015
            sum += minOf(heaps[i], ENOUGH) * exp(-off * off / 2)
        }
        return sum
    }

    private fun inGears(s: Double): IntArray = IntArray(6) { g ->
        val lo = bin(RATIOS[g] * s * 0.97).coerceAtLeast(0); val hi = bin(RATIOS[g] * s * 1.03).coerceAtMost(BINS - 1)
        var n = 0
        for (i in lo..hi) n += heaps[i]
        n
    }

    /** A line for the car scan report. */
    fun report(): String {
        val s = scale
        val piles = "\nRevs per km/h: " + heaps.indices.filter { heaps[it] >= 5 }.joinToString(" ") { "%.1f:%d".format(java.util.Locale.UK, centre(it), heaps[it]) }
        return (if (s == null) "Gears: still learning (${heaps.sum()} steady readings so far)"
        else "Gears: learned, scale %.2f; steady readings in gears 1-6: %s of %d".format(java.util.Locale.UK, s, inGears(s).joinToString(" "), heaps.sum())) + piles
    }

    companion object {
        /** Astra J six-speed manual behind the 1.6 diesel. */
        val RATIOS = doubleArrayOf(3.82, 2.05, 1.30, 0.96, 0.74, 0.61)
        // Revs per km/h in a 1:1 gear: final drives from about 2.4 to 4.7 on the Astra's tyres.
        const val MIN_SCALE = 20.0
        const val MAX_SCALE = 40.0
        // A long motorway run piles thousands of readings on one gear. Past this many they add nothing,
        // so the other gears still get their say.
        private const val ENOUGH = 40
        const val HOLD_MS = 1200L
        private const val BINS = 260
        private const val LOW = 12.0
        private val STEP = ln(1.01)
        private fun bin(r: Double) = Math.floor(ln(r / LOW) / STEP).toInt()
        private fun centre(i: Int) = LOW * exp((i + 0.5) * STEP)
    }
}
