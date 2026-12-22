package uk.schofield.carscreen.nav

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import com.google.android.libraries.mapsplatform.turnbyturn.TurnByTurnManager
import com.google.android.libraries.mapsplatform.turnbyturn.model.Maneuver
import com.google.android.libraries.mapsplatform.turnbyturn.model.NavInfo
import com.google.android.libraries.mapsplatform.turnbyturn.model.NavState as FeedState
import com.google.android.libraries.mapsplatform.turnbyturn.model.StepInfo
import com.google.android.libraries.navigation.Navigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.schofield.carscreen.drive.Drive

/** One lane at the coming junction: its arrow, and whether it's a lane you want. */
data class LaneHint(val icon: Int, val wanted: Boolean)

/** What's left of the whole trip. */
data class TripInfo(val seconds: Int, val metres: Int)

/** What the slim direction strip shows. */
data class TurnInfo(
    val rerouting: Boolean = false,
    val icon: Int = 0,
    val metres: Int? = null,
    val road: String = "",
    val thenIcon: Int? = null,
    val lanes: List<LaneHint> = emptyList(),
    val trip: TripInfo? = null,
)

/** Google's live turn-by-turn directions, used to draw Car Screen's own slim strip. */
object TurnFeed {
    private val _turn = MutableStateFlow<TurnInfo?>(null)
    val turn: StateFlow<TurnInfo?> = _turn
    @Volatile private var lastAt = 0L
    @Volatile private var registered = false

    /** Ask Google to send its directions to [TurnFeedService]. If it won't, Google's own box stays on screen. */
    fun register(context: Context, nav: Navigator) {
        if (registered) return
        registered = try {
            nav.registerServiceForNavUpdates(context.packageName, TurnFeedService::class.java.name, 1)
        } catch (_: Throwable) { false }
    }

    /**
     * True while directions are arriving. While driving they come about once a second, so a gap means the
     * distances can't be trusted; standing still, a longer gap is fine.
     */
    fun isLive(): Boolean {
        if (_turn.value == null) return false
        val gap = SystemClock.elapsedRealtime() - lastAt
        val moving = (Drive.speedKmh.value ?: 0.0) > 7.0
        return gap < if (moving) 6_000 else 30_000
    }

    fun clear() { _turn.value = null }

    internal fun lost() { registered = false; clear() }

    internal fun onInfo(info: NavInfo?) {
        lastAt = SystemClock.elapsedRealtime()
        _turn.value = if (info == null) null else when (info.navState) {
            // Keep the last trip figures while a new route is found, so the bottom strip doesn't blink.
            FeedState.REROUTING -> TurnInfo(rerouting = true, trip = _turn.value?.trip)
            FeedState.ENROUTE -> info.currentStep?.let { describe(info, it) }
            else -> null
        }
    }

    private fun describe(info: NavInfo, step: StepInfo): TurnInfo {
        val metres = info.distanceToCurrentStepMeters
        val next = info.remainingSteps?.firstOrNull()
        val nextGap = next?.distanceFromPrevStepMeters
        val near = metres != null && metres <= NEAR_M
        val secondsLeft = info.timeToFinalDestinationSeconds
        val metresLeft = info.distanceToFinalDestinationMeters
        return TurnInfo(
            trip = if (secondsLeft != null && metresLeft != null) TripInfo(secondsLeft, metresLeft) else null,
            icon = turnIcon(step.maneuver),
            metres = metres,
            road = label(step),
            // Only worth showing when the following turn comes soon after this one.
            thenIcon = if (next != null && nextGap != null && nextGap <= NEAR_M) turnIcon(next.maneuver) else null,
            lanes = if (!near) emptyList() else step.lanes.orEmpty().mapNotNull { lane ->
                val ways = lane.laneDirections()
                val pick = ways.firstOrNull { it.isRecommended } ?: ways.firstOrNull()
                pick?.let { LaneHint(laneIcon(it.laneShape()), it.isRecommended) }
            },
        )
    }

    /** The road to take, with the roundabout exit or motorway junction in front when there is one. */
    private fun label(step: StepInfo): String {
        val name = listOf(step.simpleRoadName, step.fullRoadName).firstOrNull { !it.isNullOrBlank() }
        val instruction = step.fullInstructionText
        when (step.maneuver) {
            Maneuver.DEPART, Maneuver.DESTINATION, Maneuver.DESTINATION_LEFT, Maneuver.DESTINATION_RIGHT ->
                if (!instruction.isNullOrBlank()) return instruction
        }
        val exit = step.roundaboutTurnNumber?.takeIf { it > 0 }?.let { "${ordinal(it)} exit" }
            ?: step.exitNumber?.takeIf { it.isNotBlank() }?.let { "Junction $it" }
        val parts = listOfNotNull(exit, name)
        return if (parts.isNotEmpty()) parts.joinToString(" \u00b7 ") else instruction.orEmpty()
    }

    private fun ordinal(n: Int) = when (n) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" }

    private const val NEAR_M = 800
}

/** Receives Google's directions, about once a second while navigating. */
class TurnFeedService : Service() {
    private var thread: HandlerThread? = null
    private var messenger: Messenger? = null

    private class Incoming(looper: Looper) : Handler(looper) {
        private val manager = TurnByTurnManager.createInstance()
        override fun handleMessage(msg: Message) {
            if (msg.what != TurnByTurnManager.MSG_NAV_INFO) return
            try { TurnFeed.onInfo(manager.readNavInfoFromBundle(msg.data)) } catch (_: Exception) { TurnFeed.clear() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val t = HandlerThread("TurnFeed").also { it.start() }
        thread = t
        messenger = Messenger(Incoming(t.looper))
    }

    override fun onBind(intent: Intent?): IBinder? = messenger?.binder

    override fun onUnbind(intent: Intent?): Boolean {
        TurnFeed.lost()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        thread?.quitSafely()
        super.onDestroy()
    }
}
