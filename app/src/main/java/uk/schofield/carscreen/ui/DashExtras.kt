package uk.schofield.carscreen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.obd.BodyState
import uk.schofield.carscreen.obd.BodyTest
import uk.schofield.carscreen.obd.CarSetting
import uk.schofield.carscreen.obd.EngineLight
import uk.schofield.carscreen.obd.FaultCodes
import uk.schofield.carscreen.obd.GearState

/** The gear you're in, with an arrow when it's time to change. Draws nothing while the gear isn't known. */
@Composable
fun GearBadge(state: GearState, modifier: Modifier = Modifier, small: Boolean = false) {
    val gear = state.gear ?: return
    val size = if (small) 26.sp else 38.sp
    val nudge = state.shift != 0
    Row(
        modifier
            .background(if (nudge) Color(0xFFFFB020) else Color(0xE6150D0A), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0x66FFB020), RoundedCornerShape(12.dp))
            .padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = if (nudge) Color(0xFF1A0A04) else Color.White
        Text("$gear", color = ink, fontSize = size, fontWeight = FontWeight.Bold)
        if (nudge) Text(if (state.shift > 0) "▲" else "▼", color = ink, fontSize = size * 0.8f, fontWeight = FontWeight.Bold)
    }
}

/** What the engine light means, shown when stopped. */
@Composable
fun EngineLightCard(light: EngineLight, onClose: () -> Unit) {
    val red = Color(0xFFFF6A5A)
    Column(
        Modifier.width(560.dp)
            .background(Color(0xFA150D0A), RoundedCornerShape(24.dp))
            .border(2.dp, red, RoundedCornerShape(24.dp))
            .pointerInput(Unit) {}
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Engine warning light", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (light.codes.isEmpty()) Text("The light is on, but the car didn't give a code.", color = Color(0xFFF1E4DA), fontSize = 18.sp)
        light.codes.take(4).forEach { c ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(c, color = red, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(FaultCodes.meaning(c) + ".", color = Color(0xFFF1E4DA), fontSize = 18.sp)
            }
        }
        if (light.codes.size > 4) Text("And ${light.codes.size - 4} more, listed on Car Check.", color = Color(0xFFF1E4DA), fontSize = 18.sp)
        Text(
            if (light.codes.any { FaultCodes.serious(it) }) "Don't drive on. Switch the engine off and get help."
            else "Get it checked soon. If the light on your dash is flashing, or the car feels wrong, stop when it's safe.",
            color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
        )
        WideKey("OK", Modifier.fillMaxWidth(), lit = true, onClick = onClose)
    }
}

@Composable
fun BodyTestScreen(body: BodyState, ready: Boolean, onRun: (CarSetting) -> Unit, onShare: () -> Unit, onBack: () -> Unit) {
    val p = LocalPalette.current
    var setting by remember { mutableStateOf(CarSetting.NORMAL) }
    val baseDone = body.runs.any { it.setting == CarSetting.NORMAL }
    val chosen = if (baseDone) setting else CarSetting.NORMAL
    Column(
        Modifier.fillMaxSize().background(p.bg).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Tyre and body test", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        body.progress.isNotEmpty() -> body.progress
                        ready -> "Parked, everything shut and off. The first run takes a minute or two."
                        else -> "Park, with the ignition on and the plug connected."
                    },
                    color = p.muted, fontSize = 15.sp,
                )
            }
            ActionButton(if (body.running) "Running…" else "Run test", enabled = ready && !body.running) { onRun(chosen) }
            ActionButton("Save & share", enabled = !body.running && (body.runs.isNotEmpty() || body.notes.isNotEmpty()), onClick = onShare)
            ActionButton("Back", primary = true, onClick = onBack)
        }
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // In the order you'd read them round the car: fronts, then rears.
                listOf(0, 1, 3, 2).forEach { i ->
                    Column(Modifier.weight(1f)) {
                        Text(BodyTest.WHEELS[i], color = p.muted, fontSize = 15.sp)
                        val k = body.tyres.getOrNull(i)
                        Text(k?.let { "%.1f psi".format(BodyTest.psi(it)) } ?: "–", color = p.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        if (k != null) Text("%.2f bar".format(k / 100), color = p.muted, fontSize = 15.sp)
                    }
                }
            }
        }
        if (baseDone) {
            Text("Now change one thing in the car, pick it here and run it again. These runs are quicker.", color = p.text, fontSize = 17.sp)
            Segmented(CarSetting.entries.map { it.label to (it == chosen) }) { setting = CarSetting.entries[it] }
            if (chosen == CarSetting.HANDBRAKE) Text("On level ground, in gear, with your foot on the brake.", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        val first = body.runs.firstOrNull { it.setting == CarSetting.NORMAL }
        body.runs.forEach { r ->
            val n = if (first != null && r !== first) BodyTest.changes(first, r).size else null
            Text("${r.time}  ${r.setting.label}: " + (n?.let { "$it changed" } ?: "${r.answers.size} answers"), color = p.text, fontSize = 17.sp)
        }
    }
}
