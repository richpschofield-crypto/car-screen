package uk.schofield.carscreen.obd

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/** The gear the car is in (null when not known, such as with the clutch down) and a nudge: 1 change up, -1 change down. */
data class GearState(val gear: Int? = null, val shift: Int = 0)

/**
 * Works out the gear from revs and speed. Each gear has its own revs per km/h, so steady readings pile up in
 * one heap per gear. The heaps are numbered by comparing their spacing with a typical six-speed diesel box;
 * the car's real ratios can be several percent different, so the heaps themselves are what the gear is judged by.
 * Nothing is shown until at least three gears line up and no other numbering comes close.
 */
class GearTracker(saved: String? = null) {
    /** Revs per km/h in each gear, first to sixth, once worked out. */
    var gears: DoubleArray? = null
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
        // Saved as "|heaps"; older versions put a number before the bar, which is no longer needed.
        val v = saved?.substringAfter('|')?.split(',')?.mapNotNull { it.toIntOrNull() }
        if (v?.size == BINS) { v.forEachIndexed { i, n -> heaps[i] = n }; gears = fit() }
    }

    fun save(): String = "|" + heaps.joinToString(",")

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
        val known = gears ?: return GearState()
        val near = known.indices.minBy { abs(ln(ratio / known[it])) }
        if (abs(ln(ratio / known[near])) > 0.08) { gear = null; wish = 0; return GearState() }
        if (steady >= 1) gear = near + 1
        val g = gear ?: return GearState()
        val now = advice(g, rpm, load, known)
        if (now != wish) { wish = now; wishSince = atMs }
        return GearState(g, if (wish != 0 && atMs - wishSince >= HOLD_MS) wish else 0)
    }

    private fun advice(g: Int, rpm: Double, load: Double?, known: DoubleArray): Int {
        val l = load ?: 40.0
        // Working hard, hold on to the gear for longer; cruising, change up early.
        val upAt = 1900.0 + (l - 40).coerceIn(0.0, 60.0) / 60 * 900
        if (g < 6 && l > 5 && trend > -0.15 && rpm > upAt && rpm * known[g] / known[g - 1] > 1250) return 1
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
        fit()?.let { gears = it }
    }

    /** The middle of each clear heap, lowest revs per km/h (highest gear) first. */
    private fun peaks(): List<Double> {
        fun near(i: Int) = (i - 2..i + 2).sumOf { heaps.getOrElse(it) { 0 } }
        val sizes = IntArray(BINS) { near(it) }
        val enough = maxOf(40, sizes.max() / 50)
        val out = mutableListOf<Double>()
        for (i in heaps.indices) {
            if (sizes[i] < enough) continue
            val best = (maxOf(0, i - 6)..minOf(BINS - 1, i + 6)).maxBy { sizes[it] }
            if (best != i) continue
            var sum = 0.0; var n = 0
            for (j in i - 3..i + 3) heaps.getOrNull(j)?.let { sum += ln(centre(j)) * it; n += it }
            out += exp(sum / n)
        }
        return out
    }

    /** Number the heaps, or null while it's still a guess. */
    private fun fit(): DoubleArray? {
        val p = peaks()
        if (p.size !in 3..6) return null
        // Every way of calling these heaps gears, highest gear first, with how badly each one fits.
        val tries = choose(p.size).map { set ->
            val off = p.indices.map { ln(p[it] / TYPICAL[set[it]]) }
            val mid = (off.max() + off.min()) / 2
            Triple(set, exp(mid), off.max() - mid)
        }.filter { it.second in MIN_SCALE..MAX_SCALE }.sortedBy { it.third }
        val best = tries.firstOrNull() ?: return null
        val rival = tries.getOrNull(1)?.third ?: 1.0
        if (best.third > 0.06 || rival < maxOf(0.045, best.third * 1.6)) return null
        // A gear not driven in yet is guessed from the nearest one that has been.
        return DoubleArray(6) { g ->
            val seen = best.first.indexOf(g)
            if (seen >= 0) p[seen] else {
                val next = best.first.indices.minBy { abs(best.first[it] - g) }
                TYPICAL[g] * p[next] / TYPICAL[best.first[next]]
            }
        }
    }

    private fun choose(n: Int): List<List<Int>> =
        (0 until 64).filter { Integer.bitCount(it) == n }.map { m -> (5 downTo 0).filter { m shr it and 1 == 1 } }

    /** Lines for the car scan report. */
    fun report(): String {
        val uk = java.util.Locale.UK
        val g = gears
        return "Gears: " + (if (g == null) "still learning" else "learned, revs per km/h in 1-6: " + g.joinToString(" ") { "%.1f".format(uk, it) }) +
            " (${heaps.sum()} steady readings)\nRevs per km/h: " +
            heaps.indices.filter { heaps[it] >= 5 }.joinToString(" ") { "%.1f:%d".format(uk, centre(it), heaps[it]) }
    }

    companion object {
        /** A typical six-speed diesel box, first to sixth. */
        val TYPICAL = doubleArrayOf(3.82, 2.05, 1.30, 0.96, 0.74, 0.61)
        // Revs per km/h in a 1:1 gear, for any likely final drive and tyre size.
        const val MIN_SCALE = 20.0
        const val MAX_SCALE = 40.0
        const val HOLD_MS = 1200L
        private const val BINS = 260
        private const val LOW = 12.0
        private val STEP = ln(1.01)
        private fun bin(r: Double) = Math.floor(ln(r / LOW) / STEP).toInt()
        private fun centre(i: Int) = LOW * exp((i + 0.5) * STEP)
    }
}
