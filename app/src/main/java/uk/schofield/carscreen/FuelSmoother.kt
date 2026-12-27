package uk.schofield.carscreen

/**
 * Steadies the car's fuel reading. Fuel sloshes on hills, bends and braking, so the raw level jumps
 * about, but the true level only falls slowly while driving. Call [sample] once a second.
 *
 * - The middle value of the last 30 seconds throws away short slops.
 * - The gauge then drifts gently towards that, never faster than [MAX_PER_MIN] points a minute.
 * - Filling up is spotted while standing still, and the gauge jumps straight to the new level.
 *
 * Works in the car's own units; the calibration in [Fuel] is applied afterwards.
 */
class FuelSmoother(start: Double?) {
    /** The steadied level, or null until there's a first reading. */
    var level: Double? = start
        private set

    private val recent = ArrayDeque<Double>()
    private var stillFor = 0
    private var risenFor = 0

    /** Returns the level from before a fill-up when one has just been spotted, otherwise null. */
    fun sample(raw: Double, moving: Boolean): Double? {
        recent.addLast(raw)
        if (recent.size > WINDOW) recent.removeFirst()
        stillFor = if (moving) 0 else stillFor + 1
        val middle = recent.sorted()[recent.size / 2]

        val now = level
        if (now == null) {
            // First ever reading: show it once there's enough to trust.
            if (recent.size >= FIRST) level = middle
            return null
        }

        // Tank filled: well above the old level for a good while without moving.
        risenFor = if (stillFor > 0 && raw - now >= FILL_RISE) risenFor + 1 else 0
        if (risenFor >= FILL_SECONDS) {
            risenFor = 0
            val settled = recent.toList().takeLast(FILL_SECONDS).sorted()[FILL_SECONDS / 2]
            level = settled
            return now
        }

        val maxStep = MAX_PER_MIN / 60.0
        level = now + ((middle - now) / SLOWNESS_S).coerceIn(-maxStep, maxStep)
        return null
    }

    /** The middle of the latest readings, or null without enough of them to trust. */
    fun steady(): Double? = if (recent.size < FIRST) null else recent.sorted()[recent.size / 2]

    /** Go straight to [to], when we've been told the tank is full rather than having to spot it. */
    fun jumpTo(to: Double) { level = to; risenFor = 0 }

    /** The car has been disconnected: old readings no longer say anything about the level now. */
    fun pause() {
        recent.clear(); stillFor = 0; risenFor = 0
    }

    private companion object {
        const val WINDOW = 30
        const val FIRST = 5
        const val SLOWNESS_S = 120.0
        const val MAX_PER_MIN = 1.0
        const val FILL_RISE = 6.0
        const val FILL_SECONDS = 15
    }
}
