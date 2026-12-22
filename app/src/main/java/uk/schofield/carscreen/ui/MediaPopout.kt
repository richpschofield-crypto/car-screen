package uk.schofield.carscreen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import uk.schofield.carscreen.media.Media
import uk.schofield.carscreen.media.MediaService
import uk.schofield.carscreen.radio.Favourites
import uk.schofield.carscreen.radio.Radio
import uk.schofield.carscreen.radio.RadioStatus

private val Glow = Color(0xFFFF9A3C)
private val OnGlow = Color(0xFF1A0A04)
private val PopBack = Color(0xF7150D0A)
private val Key = Color(0xFF3A2A22)
private val Soft = Color(0xFFF1E4DA)

/** The service that is playing now, if any: its tile is the one lit up. */
@Composable
fun playingService(): MediaService? {
    val radio by Radio.state.collectAsState()
    val apps by Media.apps.collectAsState()
    return if (radio.station != null) MediaService.RADIO
    else apps.entries.firstOrNull { it.value.playing }?.key
}

/** The three small tiles along the bottom of the driving screen. */
@Composable
fun MediaTileBar(onOpen: (MediaService) -> Unit, modifier: Modifier = Modifier) {
    val playing = playingService()
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MediaService.entries.forEach { s ->
            val on = playing == s
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .background(if (on) Glow else PopBack, RoundedCornerShape(14.dp))
                    .border(2.dp, if (on) Color.White else Key, RoundedCornerShape(14.dp))
                    .clickable { onOpen(s) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ServiceIcon(s, 40.dp)
                Text(s.tile, color = if (on) OnGlow else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** The same three tiles as icons, for the edge of the navigation map. */
@Composable
fun MediaTileColumn(onOpen: (MediaService) -> Unit, modifier: Modifier = Modifier) {
    val playing = playingService()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MediaService.entries.forEach { s ->
            Box(
                Modifier.size(60.dp)
                    .background(if (playing == s) Glow else PopBack, RoundedCornerShape(16.dp))
                    .clickable { onOpen(s) },
                contentAlignment = Alignment.Center,
            ) { ServiceIcon(s, if (playing == s) 46.dp else 50.dp) }
        }
    }
}

@Composable
private fun ServiceIcon(s: MediaService, size: Dp) {
    Image(
        ImageBitmap.imageResource(s.icon), contentDescription = s.title,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4)),
    )
}

/**
 * Controls for one service, over the current screen. Closes with the cross, or by itself after
 * ten seconds without a touch. [small] is the version for the navigation screen.
 */
@Composable
fun MediaPopout(
    service: MediaService,
    small: Boolean,
    onClose: () -> Unit,
    onOpenApp: () -> Unit,
    onAllow: () -> Unit,
    onAppInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val access by Media.access.collectAsState()
    val needsAccess = service != MediaService.RADIO && !access
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(touches, service, needsAccess) {
        // Stays put while the one-off permission steps are being read.
        if (!needsAccess) { delay(10_000); onClose() }
    }
    val gap = if (small) 10.dp else 18.dp
    Column(
        modifier
            .width(if (small) 340.dp else 640.dp)
            .background(PopBack, RoundedCornerShape(24.dp))
            .border(2.dp, Glow, RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touches++ } }
            }
            .padding(if (small) 14.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(service.title, color = Color.White, fontSize = if (small) 18.sp else 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundKey("Close", if (small) 48.dp else 56.dp, onClick = onClose) { cross(it) }
        }
        when {
            service == MediaService.RADIO -> RadioControls(small)
            needsAccess -> AccessSteps(small, onAllow, onAppInfo, onOpenApp)
            else -> AppControls(service, small, onOpenApp)
        }
    }
}

@Composable
private fun RadioControls(small: Boolean) {
    val context = LocalContext.current
    val radio by Radio.state.collectAsState()
    val shown = radio.station ?: Radio.last(context)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!small) ServiceIcon(MediaService.RADIO, 84.dp)
        Titles(
            shown.label,
            when (radio.status) {
                RadioStatus.OFF -> "Stopped"
                RadioStatus.FINDING -> "Finding station…"
                RadioStatus.BUFFERING -> "Tuning in…"
                RadioStatus.PLAYING -> "Playing"
                RadioStatus.RECONNECTING -> "Lost signal, reconnecting…"
                RadioStatus.NOT_FOUND -> "No signal, trying again…"
            },
            small, Modifier.weight(1f),
        )
        val on = radio.station != null
        RoundKey(if (on) "Stop" else "Play", if (small) 60.dp else 80.dp, lit = true, onClick = { Radio.toggle(context, shown) }) {
            if (on) drawRect(it, Offset(size.width * .15f, size.height * .15f), Size(size.width * .7f, size.height * .7f)) else triangle(it)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (small) 6.dp else 12.dp)) {
        Favourites.forEach { f ->
            val on = radio.station?.id == f.id
            Box(
                Modifier.weight(1f).heightIn(min = if (small) 52.dp else 68.dp)
                    .background(if (on) Glow else Key, RoundedCornerShape(14.dp))
                    // Tapping the station that's already on leaves it playing; the round button stops it.
                    .clickable { if (!on) Radio.toggle(context, f) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(f.label, color = if (on) OnGlow else Color.White, fontSize = if (small) 13.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AppControls(service: MediaService, small: Boolean, onOpenApp: () -> Unit) {
    val context = LocalContext.current
    val apps by Media.apps.collectAsState()
    val notes by Media.notes.collectAsState()
    val info = apps[service]
    val playing = info?.playing == true
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val side = if (small) 56.dp else 84.dp
        val art = remember(info?.art) { info?.art?.asImageBitmap() }
        if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(side).clip(RoundedCornerShape(12.dp)))
        else ServiceIcon(service, side)
        Titles(
            info?.title ?: "Nothing playing",
            notes[service] ?: info?.subtitle ?: if (info == null) "Press play to carry on where you left off" else "",
            small, Modifier.weight(1f),
        )
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (small) 14.dp else 28.dp, Alignment.CenterHorizontally),
    ) {
        val book = service == MediaService.AUDIBLE
        val side = if (small) 56.dp else 72.dp
        if (book) TextKey("−30", "Back 30 seconds", side) { Media.skip(service, forward = false) }
        else RoundKey("Previous track", side, onClick = { Media.skip(service, forward = false) }) { skipMark(it, forward = false) }
        RoundKey(if (playing) "Pause" else "Play", if (small) 68.dp else 92.dp, lit = true, onClick = { Media.playPause(context, service) }) {
            if (playing) pauseMark(it) else triangle(it)
        }
        if (book) TextKey("+30", "Forward 30 seconds", side) { Media.skip(service, forward = true) }
        else RoundKey("Next track", side, onClick = { Media.skip(service, forward = true) }) { skipMark(it, forward = true) }
    }
    WideKey("Open full app", Modifier.fillMaxWidth(), onClick = onOpenApp)
}

/** The one-off permission Android needs before Car Screen can control another app. */
@Composable
private fun AccessSteps(small: Boolean, onAllow: () -> Unit, onAppInfo: () -> Unit, onOpenApp: () -> Unit) {
    Text(
        "Android needs your OK once. Tap Allow and switch Car Screen on.\n" +
            "If it says \"Restricted setting\": tap App info, then the three dots at the top, then Allow restricted settings. Then tap Allow again.",
        color = Soft, fontSize = if (small) 14.sp else 18.sp,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WideKey("Allow", Modifier.weight(1f), lit = true, onClick = onAllow)
        WideKey("App info", Modifier.weight(1f), onClick = onAppInfo)
        if (!small) WideKey("Open full app", Modifier.weight(1f), onClick = onOpenApp)
    }
}

@Composable
private fun Titles(title: String, sub: String, small: Boolean, modifier: Modifier) {
    Column(modifier) {
        Text(title, color = Color.White, fontSize = if (small) 18.sp else 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, color = Soft, fontSize = if (small) 14.sp else 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun WideKey(label: String, modifier: Modifier = Modifier, lit: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 52.dp)
            .background(if (lit) Glow else Key, RoundedCornerShape(14.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (lit) OnGlow else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
private fun TextKey(label: String, says: String, side: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(side).clip(CircleShape).background(Key).clickable { onClick() }.semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RoundKey(says: String, side: Dp, lit: Boolean = false, onClick: () -> Unit, mark: DrawScope.(Color) -> Unit) {
    Box(
        Modifier.size(side).clip(CircleShape).background(if (lit) Glow else Key).clickable { onClick() }.semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(side * 0.31f)) { mark(if (lit) OnGlow else Color.White) }
    }
}

// ---------------- Button marks ----------------

private fun DrawScope.triangle(c: Color) {
    drawPath(Path().apply { moveTo(size.width * .15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * .15f, size.height); close() }, c)
}

private fun DrawScope.pauseMark(c: Color) {
    drawRect(c, Offset(size.width * .14f, 0f), Size(size.width * .26f, size.height))
    drawRect(c, Offset(size.width * .6f, 0f), Size(size.width * .26f, size.height))
}

private fun DrawScope.skipMark(c: Color, forward: Boolean) {
    fun x(f: Float) = size.width * if (forward) f else 1f - f
    drawPath(Path().apply { moveTo(x(0f), 0f); lineTo(x(.75f), size.height / 2); lineTo(x(0f), size.height); close() }, c)
    drawLine(c, Offset(x(.88f), 0f), Offset(x(.88f), size.height), strokeWidth = size.width * .18f)
}

private fun DrawScope.cross(c: Color) {
    val w = size.width * .16f
    drawLine(c, Offset(0f, 0f), Offset(size.width, size.height), w, StrokeCap.Round)
    drawLine(c, Offset(size.width, 0f), Offset(0f, size.height), w, StrokeCap.Round)
}
