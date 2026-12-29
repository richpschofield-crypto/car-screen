package uk.schofield.carscreen.obd

import kotlin.math.abs

/** Which tyres are low. Pressures are in kPa, in the order of [BodyTest.WHEELS]. */
object Tyres {
    /** Below this (26 psi) is low on any car like this, whatever else is known. */
    private const val FLOOR = 180.0

    /**
     * Once the usual pressures have been set, low is a fifth down on them. Until then a tyre is judged
     * against the others: 15% below the middle of the four.
     */
    fun low(now: List<Double?>, usual: List<Double>?): List<Int> {
        val known = now.filterNotNull().sorted()
        if (known.isEmpty()) return emptyList()
        val middle = (known[known.size / 2] + known[(known.size - 1) / 2]) / 2
        return now.indices.filter { i ->
            val k = now[i] ?: return@filter false
            k < FLOOR || (if (usual?.size == 4) k < usual[i] * 0.8 else known.size >= 3 && k < middle * 0.85)
        }
    }

    fun parse(saved: String?): List<Double>? = saved?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 4 }
}

/** Holds back a sudden jump until a second reading agrees, so one bad answer can't raise the alarm. */
class TyreSteadier {
    var shown: List<Double?> = emptyList()
        private set
    private var waiting: List<Double?>? = null
    val unsure: Boolean get() = waiting != null

    fun take(got: List<Double?>) {
        if (got.all { it == null }) return
        // A tyre that didn't answer this time keeps its last figure.
        val now = got.mapIndexed { i, v -> v ?: shown.getOrNull(i) }
        if (shown.isEmpty() || same(now, shown) || waiting?.let { same(now, it) } == true) { shown = now; waiting = null } else waiting = now
    }

    private fun same(a: List<Double?>, b: List<Double?>) = a.indices.all { i ->
        val x = a[i]; val y = b.getOrNull(i)
        if (x == null || y == null) x == y else abs(x - y) <= 20
    }
}
