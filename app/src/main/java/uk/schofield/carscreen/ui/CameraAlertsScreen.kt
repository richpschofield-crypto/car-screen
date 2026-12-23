package uk.schofield.carscreen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.drive.CameraLog
import uk.schofield.carscreen.drive.Drive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The last camera warnings, so a wrong one can be switched off once you're parked. */
@Composable
fun CameraAlertsScreen(onBack: () -> Unit) {
    val p = LocalPalette.current
    val recent by CameraLog.recent.collectAsState()
    val hidden by CameraLog.hidden.collectAsState()
    val speed by Drive.speedKmh.collectAsState()
    val parked = (speed ?: 0.0) < 5.0
    val time = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK)
    Column(Modifier.fillMaxSize().background(p.bg).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Recent camera alerts", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ActionButton("Back", primary = true, onClick = onBack)
        }
        Text(
            if (parked) "If there was no camera, tap No camera here and it won't warn you there again."
            else "Changes can be made once you've stopped.",
            color = p.muted, fontSize = 16.sp,
        )
        Panel(Modifier.fillMaxSize()) {
            if (recent.isEmpty()) {
                Text("No camera alerts yet.", color = p.muted, fontSize = 18.sp, modifier = Modifier.padding(18.dp))
            } else LazyColumn(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                items(recent) { a ->
                    val off = a.id in hidden
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(a.road, color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text(
                                time.format(Instant.ofEpochMilli(a.at).atZone(ZoneId.systemDefault())) + if (off) "  ·  switched off" else "",
                                color = p.muted, fontSize = 15.sp,
                            )
                        }
                        ActionButton(if (off) "Turn back on" else "No camera here", enabled = parked) { CameraLog.setHidden(a.id, !off) }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                }
            }
        }
    }
}
