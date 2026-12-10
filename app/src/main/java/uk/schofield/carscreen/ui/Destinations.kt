package uk.schofield.carscreen.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.Prefs

/** Home, Work and a search box. Going anywhere opens Google Maps navigation. */
@Composable
fun DestinationBar(prefs: Prefs, onGo: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    var editing by remember { mutableStateOf<String?>(null) } // "home" or "work"
    var search by remember { mutableStateOf("") }

    fun goSearch() {
        val q = search.trim()
        if (q.isNotEmpty()) { onGo(q); search = "" }
    }

    Row(
        modifier
            .background(p.panel.copy(alpha = 0.95f), RoundedCornerShape(14.dp))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PlaceButton("Home", prefs.homeAddress.isNotBlank(),
            onTap = { if (prefs.homeAddress.isBlank()) editing = "home" else onGo(prefs.homeAddress) },
            onHold = { editing = "home" })
        PlaceButton("Work", prefs.workAddress.isNotBlank(),
            onTap = { if (prefs.workAddress.isBlank()) editing = "work" else onGo(prefs.workAddress) },
            onHold = { editing = "work" })
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .background(p.panel2, RoundedCornerShape(10.dp))
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (search.isEmpty()) Text("Where to?", color = p.muted.copy(alpha = 0.7f), fontSize = 17.sp)
            BasicTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                textStyle = TextStyle(color = p.text, fontSize = 17.sp),
                cursorBrush = SolidColor(p.text),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { goSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ActionButton("Go", primary = true, enabled = search.isNotBlank()) { goSearch() }
    }

    editing?.let { which ->
        val isHome = which == "home"
        AddressDialog(
            title = if (isHome) "Home address" else "Work address",
            initial = if (isHome) prefs.homeAddress else prefs.workAddress,
            onSave = { if (isHome) prefs.changeHome(it) else prefs.changeWork(it); editing = null },
            onCancel = { editing = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaceButton(label: String, set: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .background(p.accentBg, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onTap, onLongClick = onHold)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (set) label else "Set $label", color = p.accentText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AddressDialog(title: String, initial: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = p.panel,
        title = { Text(title, color = p.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Type the address or postcode. Hold the button later to change it.", color = p.muted, fontSize = 15.sp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(p.panel2, RoundedCornerShape(10.dp))
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = p.text, fontSize = 18.sp),
                        cursorBrush = SolidColor(p.text),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onSave(text.trim()) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { ActionButton("Save", primary = true) { onSave(text.trim()) } },
        dismissButton = { ActionButton("Cancel") { onCancel() } },
    )
}

/** Round UK speed-limit sign. */
@Composable
fun LimitSign(limit: Int, size: Dp = 72.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2f
            val ring = r * 0.24f
            drawCircle(Color.White, r)
            drawCircle(Color(0xFFD0021B), r - ring / 2f, Offset(r, r), style = Stroke(width = ring))
        }
        Text(
            limit.toString(),
            color = Color.Black,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * if (limit >= 100) 0.32f else 0.4f).sp,
        )
    }
}

/** Red banner when a speed camera is ahead. */
@Composable
fun CameraBanner(metres: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(Color(0xFFD0021B), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text("CAMERA  $metres m", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** One-tap favourite stations along the bottom of the driving screen. Tap the playing one to stop. */
@Composable
fun RadioBar(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val radio by uk.schofield.carscreen.radio.Radio.state.collectAsState()
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Radio", color = p.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        uk.schofield.carscreen.radio.Favourites.forEach { s ->
            val on = radio.station?.id == s.id
            Box(
                Modifier
                    .heightIn(min = 52.dp)
                    .background(if (on) p.accentBg else p.panel2, RoundedCornerShape(12.dp))
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .clickable { uk.schofield.carscreen.radio.Radio.toggle(context, s) }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(s.label, color = if (on) p.accentText else p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        val status = when (radio.status) {
            uk.schofield.carscreen.radio.RadioStatus.OFF -> ""
            uk.schofield.carscreen.radio.RadioStatus.FINDING -> "Finding station…"
            uk.schofield.carscreen.radio.RadioStatus.BUFFERING -> "Tuning in…"
            uk.schofield.carscreen.radio.RadioStatus.PLAYING -> "Playing · tap again to stop"
            uk.schofield.carscreen.radio.RadioStatus.RECONNECTING -> "Lost signal, reconnecting…"
            uk.schofield.carscreen.radio.RadioStatus.NOT_FOUND -> "No signal, trying again…"
        }
        if (status.isNotEmpty()) Text(status, color = p.muted, fontSize = 15.sp)
    }
}
