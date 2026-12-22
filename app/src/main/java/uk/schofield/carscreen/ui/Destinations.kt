package uk.schofield.carscreen.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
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
fun LimitSign(limit: Int, size: Dp = 72.dp, modifier: Modifier = Modifier, flashing: Boolean = false) {
    val flash = rememberFlash(flashing)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2f
            val ring = r * 0.24f
            drawCircle(if (flash) Color(0xFFFF2A14) else Color.White, r)
            drawCircle(Color(0xFFD0021B), r - ring / 2f, Offset(r, r), style = Stroke(width = ring))
        }
        Text(
            limit.toString(),
            color = if (flash) Color.White else Color.Black,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * if (limit >= 100) 0.32f else 0.4f).sp,
        )
    }
}

/** Shown when camera data couldn't be fetched, so silence is never mistaken for "no cameras". */
@Composable
fun NoCameraData(modifier: Modifier = Modifier) {
    Text(
        "No camera data",
        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .background(Color(0xE61A0A04), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFFFB020), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * Speed camera warning: a red strip across the very top of the screen, with the distance and a bar
 * that empties as you close in. If you're over the limit near the camera it flashes and says SLOW DOWN.
 */
@Composable
fun CameraBanner(
    metres: Int,
    modifier: Modifier = Modifier,
    warnM: Int = 200,
    over: Boolean = false,
    limitShown: Int? = null,
) {
    val flash = rememberFlash(over)
    val bg = if (over && flash) Color(0xFFFF2A14) else Color(0xFFD0021B)
    val left = (metres.toFloat() / warnM.coerceAtLeast(1)).coerceIn(0f, 1f)
    Row(
        modifier.fillMaxWidth().height(64.dp).background(bg).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CameraIcon(Modifier.size(34.dp))
        Text(
            if (over) "SLOW DOWN" else "SPEED CAMERA",
            color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        )
        // Countdown bar: full when the warning starts, empty at the camera.
        Box(Modifier.weight(1f).height(10.dp).background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(5.dp))) {
            Box(Modifier.fillMaxWidth(left).height(10.dp).background(Color.White, RoundedCornerShape(5.dp)))
        }
        Text(
            if (over && limitShown != null) "$metres m  ·  limit $limitShown" else "$metres m",
            color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

/** A simple camera drawn in code: body, lens and the flash box on top. */
@Composable
private fun CameraIcon(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.White, topLeft = Offset(w * 0.08f, h * 0.30f), size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.56f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f))
        drawRect(Color.White, topLeft = Offset(w * 0.30f, h * 0.16f), size = androidx.compose.ui.geometry.Size(w * 0.26f, h * 0.16f))
        drawCircle(Color(0xFFD0021B), radius = w * 0.17f, center = Offset(w * 0.5f, h * 0.58f))
        drawCircle(Color.White, radius = w * 0.08f, center = Offset(w * 0.5f, h * 0.58f))
    }
}

/** True/false flipping about three times a second while [on]; always false when off. */
@Composable
fun rememberFlash(on: Boolean): Boolean {
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(on) {
        flash = false
        while (on) { delay(330); flash = !flash }
        flash = false
    }
    return flash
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
