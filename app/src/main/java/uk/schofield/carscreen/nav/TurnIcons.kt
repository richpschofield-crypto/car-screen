package uk.schofield.carscreen.nav

import com.google.android.libraries.mapsplatform.turnbyturn.model.LaneDirection.LaneShape
import com.google.android.libraries.mapsplatform.turnbyturn.model.Maneuver
import uk.schofield.carscreen.R

/** The arrow for each kind of turn (Google's sample artwork, see CREDITS.md). */
private val icons: Map<Int, Int> = mapOf(
    Maneuver.UNKNOWN to R.drawable.nav_road,
    Maneuver.DEPART to R.drawable.nav_depart,
    Maneuver.DESTINATION to R.drawable.nav_destination,
    Maneuver.DESTINATION_LEFT to R.drawable.nav_destination_left,
    Maneuver.DESTINATION_RIGHT to R.drawable.nav_destination_right,
    Maneuver.STRAIGHT to R.drawable.nav_straight,
    Maneuver.TURN_LEFT to R.drawable.nav_turn_left,
    Maneuver.TURN_RIGHT to R.drawable.nav_turn_right,
    Maneuver.TURN_KEEP_LEFT to R.drawable.nav_fork_left,
    Maneuver.TURN_KEEP_RIGHT to R.drawable.nav_fork_right,
    Maneuver.TURN_SLIGHT_LEFT to R.drawable.nav_turn_slight_left,
    Maneuver.TURN_SLIGHT_RIGHT to R.drawable.nav_turn_slight_right,
    Maneuver.TURN_SHARP_LEFT to R.drawable.nav_turn_sharp_left,
    Maneuver.TURN_SHARP_RIGHT to R.drawable.nav_turn_sharp_right,
    Maneuver.TURN_U_TURN_CLOCKWISE to R.drawable.nav_turn_u_turn_clockwise,
    Maneuver.TURN_U_TURN_COUNTERCLOCKWISE to R.drawable.nav_turn_u_turn_counterclockwise,
    Maneuver.MERGE_UNSPECIFIED to R.drawable.nav_merge,
    Maneuver.MERGE_LEFT to R.drawable.nav_merge_left,
    Maneuver.MERGE_RIGHT to R.drawable.nav_merge_right,
    Maneuver.FORK_LEFT to R.drawable.nav_fork_left,
    Maneuver.FORK_RIGHT to R.drawable.nav_fork_right,
    Maneuver.ON_RAMP_UNSPECIFIED to R.drawable.nav_straight,
    Maneuver.ON_RAMP_LEFT to R.drawable.nav_turn_left,
    Maneuver.ON_RAMP_RIGHT to R.drawable.nav_turn_right,
    Maneuver.ON_RAMP_KEEP_LEFT to R.drawable.nav_fork_left,
    Maneuver.ON_RAMP_KEEP_RIGHT to R.drawable.nav_fork_right,
    Maneuver.ON_RAMP_SLIGHT_LEFT to R.drawable.nav_turn_slight_left,
    Maneuver.ON_RAMP_SLIGHT_RIGHT to R.drawable.nav_turn_slight_right,
    Maneuver.ON_RAMP_SHARP_LEFT to R.drawable.nav_turn_sharp_left,
    Maneuver.ON_RAMP_SHARP_RIGHT to R.drawable.nav_turn_sharp_right,
    Maneuver.ON_RAMP_U_TURN_CLOCKWISE to R.drawable.nav_turn_u_turn_clockwise,
    Maneuver.ON_RAMP_U_TURN_COUNTERCLOCKWISE to R.drawable.nav_turn_u_turn_counterclockwise,
    Maneuver.OFF_RAMP_UNSPECIFIED to R.drawable.nav_straight,
    Maneuver.OFF_RAMP_LEFT to R.drawable.nav_merge_left,
    Maneuver.OFF_RAMP_RIGHT to R.drawable.nav_merge_right,
    Maneuver.OFF_RAMP_KEEP_LEFT to R.drawable.nav_fork_left,
    Maneuver.OFF_RAMP_KEEP_RIGHT to R.drawable.nav_fork_right,
    Maneuver.OFF_RAMP_SLIGHT_LEFT to R.drawable.nav_turn_slight_left,
    Maneuver.OFF_RAMP_SLIGHT_RIGHT to R.drawable.nav_turn_slight_right,
    Maneuver.OFF_RAMP_SHARP_LEFT to R.drawable.nav_turn_sharp_left,
    Maneuver.OFF_RAMP_SHARP_RIGHT to R.drawable.nav_turn_sharp_right,
    Maneuver.OFF_RAMP_U_TURN_CLOCKWISE to R.drawable.nav_turn_u_turn_clockwise,
    Maneuver.OFF_RAMP_U_TURN_COUNTERCLOCKWISE to R.drawable.nav_turn_u_turn_counterclockwise,
    Maneuver.ROUNDABOUT_CLOCKWISE to R.drawable.nav_roundabout_clockwise,
    Maneuver.ROUNDABOUT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_counterclockwise,
    Maneuver.ROUNDABOUT_STRAIGHT_CLOCKWISE to R.drawable.nav_roundabout_straight_clockwise,
    Maneuver.ROUNDABOUT_STRAIGHT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_straight_counterclockwise,
    Maneuver.ROUNDABOUT_LEFT_CLOCKWISE to R.drawable.nav_roundabout_left_clockwise,
    Maneuver.ROUNDABOUT_LEFT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_left_counterclockwise,
    Maneuver.ROUNDABOUT_RIGHT_CLOCKWISE to R.drawable.nav_roundabout_right_clockwise,
    Maneuver.ROUNDABOUT_RIGHT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_right_counterclockwise,
    Maneuver.ROUNDABOUT_SLIGHT_LEFT_CLOCKWISE to R.drawable.nav_roundabout_slight_left_clockwise,
    Maneuver.ROUNDABOUT_SLIGHT_LEFT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_slight_left_counterclockwise,
    Maneuver.ROUNDABOUT_SLIGHT_RIGHT_CLOCKWISE to R.drawable.nav_roundabout_slight_right_clockwise,
    Maneuver.ROUNDABOUT_SLIGHT_RIGHT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_slight_right_counterclockwise,
    Maneuver.ROUNDABOUT_SHARP_LEFT_CLOCKWISE to R.drawable.nav_roundabout_sharp_left_clockwise,
    Maneuver.ROUNDABOUT_SHARP_LEFT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_sharp_left_counterclockwise,
    Maneuver.ROUNDABOUT_SHARP_RIGHT_CLOCKWISE to R.drawable.nav_roundabout_sharp_right_clockwise,
    Maneuver.ROUNDABOUT_SHARP_RIGHT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_sharp_right_counterclockwise,
    Maneuver.ROUNDABOUT_U_TURN_CLOCKWISE to R.drawable.nav_roundabout_u_turn_clockwise,
    Maneuver.ROUNDABOUT_U_TURN_COUNTERCLOCKWISE to R.drawable.nav_roundabout_u_turn_counterclockwise,
    Maneuver.ROUNDABOUT_EXIT_CLOCKWISE to R.drawable.nav_roundabout_exit_clockwise,
    Maneuver.ROUNDABOUT_EXIT_COUNTERCLOCKWISE to R.drawable.nav_roundabout_exit_counterclockwise,
    Maneuver.FERRY_BOAT to R.drawable.nav_ferry_boat,
    Maneuver.FERRY_TRAIN to R.drawable.nav_ferry_train,
    Maneuver.NAME_CHANGE to R.drawable.nav_straight,
)

fun turnIcon(maneuver: Int): Int = icons[maneuver] ?: R.drawable.nav_road

fun laneIcon(shape: Int): Int = when (shape) {
    LaneShape.SLIGHT_LEFT -> R.drawable.nav_turn_slight_left
    LaneShape.SLIGHT_RIGHT -> R.drawable.nav_turn_slight_right
    LaneShape.NORMAL_LEFT -> R.drawable.nav_turn_left
    LaneShape.NORMAL_RIGHT -> R.drawable.nav_turn_right
    LaneShape.SHARP_LEFT -> R.drawable.nav_turn_sharp_left
    LaneShape.SHARP_RIGHT -> R.drawable.nav_turn_sharp_right
    LaneShape.U_TURN_LEFT -> R.drawable.nav_turn_u_turn_counterclockwise
    LaneShape.U_TURN_RIGHT -> R.drawable.nav_turn_u_turn_clockwise
    else -> R.drawable.nav_straight
}
