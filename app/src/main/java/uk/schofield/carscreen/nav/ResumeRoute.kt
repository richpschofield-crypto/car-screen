package uk.schofield.carscreen.nav

import kotlin.math.abs

/** When a route that stopped early can still be picked up again. No Android in here, so the rules can be tested. */
object ResumeRoute {
    private const val KEEP_MS = 12 * 3600_000L

    /** [to] if it was under way in the last 12 hours, otherwise null. */
    fun current(to: String?, at: Long, now: Long): String? = to?.takeIf { it.isNotBlank() && abs(now - at) < KEEP_MS }

    fun label(to: String, home: String, work: String) = when (to) { home -> "Home"; work -> "Work"; else -> to }

    /** What a change in navigation means for the saved route. A place that was never found or routed to isn't kept. */
    enum class Action { SAVE, CLEAR, LEAVE }
    fun onStatus(s: NavStatus) = when (s) {
        NavStatus.GUIDING -> Action.SAVE
        NavStatus.ARRIVED -> Action.CLEAR
        else -> Action.LEAVE
    }
}
