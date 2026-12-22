package uk.schofield.carscreen.nav

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val stripBg = Color(0xF21A0A04)
private val stripEdge = Color(0xFF5A2412)
private val orange = Color(0xFFFF6A2E)
private val soft = Color(0xFFC9B3A7)
private val stripShape = RoundedCornerShape(10.dp)

/** The next direction on one slim line, with a second thin line of lane arrows near junctions. */
@Composable
fun TurnStrip(turn: TurnInfo, miles: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .widthIn(max = 440.dp)
                .height(44.dp)
                .background(stripBg, stripShape)
                .border(1.dp, stripEdge, stripShape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (turn.rerouting) {
                Text("Finding a new route\u2026", color = orange, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            } else {
                Arrow(turn.icon, Color.White, 34.dp)
                turn.metres?.let {
                    Text(distanceText(it, miles), color = orange, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                // Long names are cut short, so the strip never crosses the whole map.
                if (turn.road.isNotBlank()) Text(
                    turn.road, color = Color.White, fontSize = 18.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                turn.thenIcon?.let {
                    Box(Modifier.width(1.dp).height(24.dp).background(stripEdge))
                    Text("then", color = soft, fontSize = 15.sp, maxLines = 1)
                    Arrow(it, soft, 26.dp)
                }
            }
        }
        if (turn.lanes.isNotEmpty()) Row(
            Modifier
                .height(34.dp)
                .background(stripBg, stripShape)
                .border(1.dp, stripEdge, stripShape)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            turn.lanes.forEach { Arrow(it.icon, if (it.wanted) Color.White else Color(0xFF6B5148), 26.dp) }
        }
    }
}

/** Time left, distance left and arrival time on one line, all the same size, to match the direction strip. */
@Composable
fun TripStrip(trip: TripInfo, miles: Boolean, modifier: Modifier = Modifier) {
    val arrive = java.time.LocalTime.now().plusSeconds(trip.seconds.toLong())
    Row(
        modifier
            .height(44.dp)
            .background(stripBg, stripShape)
            .border(1.dp, stripEdge, stripShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TripText(timeText(trip.seconds), orange)
        TripDivider()
        TripText(distanceText(trip.metres, miles), Color.White)
        TripDivider()
        TripText("%02d:%02d".format(java.util.Locale.UK, arrive.hour, arrive.minute), Color.White)
    }
}

@Composable
private fun TripText(text: String, colour: Color) {
    Text(text, color = colour, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
private fun TripDivider() {
    Box(Modifier.width(1.dp).height(24.dp).background(stripEdge))
}

internal fun timeText(seconds: Int): String {
    val mins = Math.round(seconds.coerceAtLeast(0) / 60.0).toInt()
    return when {
        mins < 1 -> "1 min"
        mins < 60 -> "$mins min"
        mins % 60 == 0 -> "${mins / 60} hr"
        else -> "${mins / 60} hr ${mins % 60} min"
    }
}

/** Your speed in a small circle, for the full map (Google's own one only showed km/h). */
@Composable
fun SpeedBadge(speed: Int?, unit: String, modifier: Modifier = Modifier) {
    Column(
        modifier.size(64.dp).background(Color(0xF207080B), CircleShape).border(1.dp, stripEdge, CircleShape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(speed?.toString() ?: "--", color = Color.White, fontSize = 24.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(unit, color = soft, fontSize = 12.sp, lineHeight = 13.sp, maxLines = 1)
    }
}

@Composable
private fun Arrow(icon: Int, colour: Color, size: Dp) {
    Image(painterResource(icon), contentDescription = null, colorFilter = ColorFilter.tint(colour), modifier = Modifier.size(size))
}

/** Yards then miles (or metres then km), rounded the way road signs and sat navs do. */
internal fun distanceText(metres: Int, miles: Boolean): String {
    val m = metres.coerceAtLeast(0)
    fun step(v: Double): Int { val by = if (v < 100) 10 else 50; return Math.round(v / by).toInt() * by }
    if (miles) {
        val mi = m / 1609.344
        if (mi < 0.25) return step(m * 1.09361).let { if (it == 0) "Now" else "$it yd" }
        return if (mi < 9.95) "%.1f mi".format(java.util.Locale.UK, mi) else "${Math.round(mi)} mi"
    }
    if (m < 975) return step(m.toDouble()).let { if (it == 0) "Now" else "$it m" }
    return if (m < 9950) "%.1f km".format(java.util.Locale.UK, m / 1000.0) else "${Math.round(m / 1000.0)} km"
}
