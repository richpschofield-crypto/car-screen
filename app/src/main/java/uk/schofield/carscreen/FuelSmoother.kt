package uk.schofield.carscreen

/**
 * Steadies the car's fuel reading. Fuel sloshes on hills, bends and braking, so the raw level jumps
 * about, but the true level only falls slowly while driving. Call [sample] once a second while the car
 * is answering and [pause] while it isn't.
 *
 * - The middle value of the last 30 seconds throws away short slops.
 * - The gauge then drifts gently towards that, never faster than [MAX_PER_MIN] points a minute.
 * - A fill-up only counts after the engine has been off for a minute without the car moving. Then either
 *   the reading has gone up on the very same spot, where the slope can't be the reason, or it stays a
 *   good deal higher for two minutes of driving. Stopping on a hill is neither.
 *
 * Works in the car's own units; the calibration in [Fuel] is applied afterwards.
 */
class FuelSmoother(start: Double?) {
    /** The steadied level, or null until there's a first reading. */
    var level: Double? = start
        private set
    /** Something worth writing in the car scan's diary, once. */
    private var remark: String? = null
    fun takeRemark(): String? = remark.also { remark = null }

    private val recent = ArrayDeque<Double>()
    private val long = ArrayDeque<Double>()
    /** Readings since the car last stopped, with the engine running. */
    private val still = ArrayDeque<Double>()

    // The engine being off: since when, and for how long the car has stood still like that.
    private var offSince: Long? = null
    private var offStill = 0L
    private var movedWhileOff = false

    /** After a proper stop: the level before it, the reading on that spot (if it had settled), and until when to look. */
    private class Stop(var before: Double, var spot: Double?, var moved: Boolean, val until: Long)
    // The app may have been closed at the pump, so opening it counts as a stop too, but with nothing known about the spot.
    private var stop: Stop? = start?.let { Stop(it, null, moved = true, until = Long.MAX_VALUE) }
    private var firstAt: Long? = null
    private var ignored = false

    /** Returns the level from before a fill-up when one has just been spotted, otherwise null. */
    fun sample(raw: Double, moving: Boolean, engineOn: Boolean, atMs: Long): Double? {
        if (!engineOn && !moving) { off(false, atMs); return null }
        engineBack(atMs)
        val opened = firstAt ?: atMs.also { firstAt = it }

        recent.addLast(raw); if (recent.size > WINDOW) recent.removeFirst()
        long.addLast(raw); if (long.size > LONG) long.removeFirst()
        if (moving) { still.clear(); stop?.moved = true; ignored = false } else { still.addLast(raw); if (still.size > WINDOW) still.removeFirst() }
        val middle = middle(recent)

        val now = level
        if (now == null) {
            // First ever reading: show it once there's enough to trust.
            if (recent.size >= FIRST) level = middle
            return null
        }

        val s = stop
        if (s != null && atMs > (if (s.until == Long.MAX_VALUE) opened + LOOK_MS else s.until)) stop = null
        else if (s != null) {
            val spot = s.spot
            if (!s.moved && spot != null && still.size >= SETTLE) {
                val last = still.takeLast(SETTLE)
                val here = middle(last)
                if (here - spot >= RISE_ON_SPOT && last.max() - last.min() <= 4) {
                    // Same slope before and after, so the difference is all fuel.
                    val after = (now + here - spot).coerceIn(0.0, 100.0)
                    level = after
                    // Keep looking, as the reading can rise in steps, but don't count this fuel twice.
                    s.spot = here; s.before = after
                    remark = "Fill-up spotted: fuel ${f(spot)} before switching off, ${f(here)} after, on the same spot"
                    return now
                }
            }
            if (long.size >= LONG) {
                val far = middle(long)
                if (far - s.before >= RISE_AFTER_MOVING) {
                    remark = "Fill-up spotted: fuel ${f(s.before)} before switching off, ${f(far)} over two minutes since"
                    val was = s.before
                    level = far; stop = null
                    return was
                }
            }
        }
        if (stop == null && !ignored && still.size >= SETTLE && middle(still.takeLast(SETTLE)) - now >= RISE_ON_SPOT) {
            ignored = true
            remark = "Fuel reads ${f(middle(still.takeLast(SETTLE)))} standing here against ${f(now)} on the gauge: ignored, the engine wasn't switched off"
        }

        val maxStep = MAX_PER_MIN / 60.0
        level = now + ((middle - now) / SLOWNESS_S).coerceIn(-maxStep, maxStep)
        return null
    }

    /** The middle of the latest readings, or null without enough of them to trust. */
    fun steady(): Double? = if (recent.size < FIRST) null else middle(recent)

    /** Go straight to [to], when we've been told the tank is full rather than having to spot it. */
    fun jumpTo(to: Double) { level = to; stop = null }

    /** The car isn't answering: engine off, or the plug has dropped out. [moving] is from GPS. */
    fun pause(moving: Boolean, atMs: Long) = off(moving, atMs)

    private fun off(moving: Boolean, atMs: Long) {
        val since = offSince ?: atMs.also { offSince = it; offStill = 0; movedWhileOff = false }
        if (moving) movedWhileOff = true
        if (!movedWhileOff) offStill = atMs - since
    }

    /** Readings are back. Was that a proper stop, or just the plug or a set of lights? */
    private fun engineBack(atMs: Long) {
        val since = offSince ?: return
        if (!movedWhileOff) offStill = atMs - since
        offSince = null
        val before = level
        if (offStill >= OFF_MS && before != null) {
            // The last few readings before the engine went off, leaving out the slosh of pulling up.
            val spot = if (still.size >= 8) middle(still.takeLast(minOf(still.size / 2, SETTLE))) else null
            // Pulled up, off, on, off again at one pump: keep the first level until the car has moved.
            val s = stop
            stop = if (s != null && !s.moved && !movedWhileOff) Stop(s.before, s.spot ?: spot, false, atMs + LOOK_MS)
                   else Stop(before, spot, movedWhileOff, atMs + LOOK_MS)
        } else if (movedWhileOff) stop?.moved = true
        // Old readings no longer say anything about the level now.
        recent.clear(); long.clear(); still.clear()
    }

    private fun middle(v: Collection<Double>): Double = v.sorted()[v.size / 2]
    private fun f(v: Double) = String.format(java.util.Locale.UK, "%.1f", v)

    private companion object {
        const val WINDOW = 30
        const val LONG = 120
        const val FIRST = 5
        const val SETTLE = 15
        const val SLOWNESS_S = 120.0
        const val MAX_PER_MIN = 1.0
        /** In the car's units: about 5 litres. */
        const val RISE_ON_SPOT = 6.0
        /** About 10 litres. */
        const val RISE_AFTER_MOVING = 12.0
        const val OFF_MS = 60_000L
        const val LOOK_MS = 10 * 60_000L
    }
}
