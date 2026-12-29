package uk.schofield.carscreen.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.VideoView
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import uk.schofield.carscreen.DueDate
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.schofield.carscreen.ColourMode
import uk.schofield.carscreen.Look
import uk.schofield.carscreen.Prefs
import uk.schofield.carscreen.R
import uk.schofield.carscreen.Season
import uk.schofield.carscreen.Sky
import uk.schofield.carscreen.Weather
import uk.schofield.carscreen.map.MapPanel
import uk.schofield.carscreen.media.MediaService
import uk.schofield.carscreen.obd.PlugStatus
import java.io.File
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Colours for the photo look: white text on dark frosted panels, amber accents. */
val PhotoPalette = Palette(
    bg = Color.Transparent,
    panel = Color(0xA6140E12),
    panel2 = Color(0xB3100A0C),
    border = Color(0x40FFFFFF),
    text = Color.White,
    muted = Color(0xFFF1E4DA),
    accentBg = Color(0xFFFFB020),
    accentText = Color(0xFF1A0A04),
    redZone = Color(0xFFFF4A2A),
    ok = Color(0xFF6BE38A),
    warn = Color(0xFFFF6A5A),
)

private val Sub = Color(0xFFF1E4DA)
private val Amber = Color(0xFFFFB020)

/** Which picture the photo look uses right now, plus its pre-blurred copy for the frosted panels. */
data class PhotoBackground(val image: Int, val blurred: Int, val label: String, val loop: Int)

fun isSummer(prefs: Prefs): Boolean = when (prefs.season) {
    Season.SUMMER -> true
    Season.EVERYDAY -> false
    Season.AUTO -> Calendar.getInstance().get(Calendar.MONTH) in Calendar.JUNE..Calendar.AUGUST
}

fun photoBackground(prefs: Prefs): PhotoBackground {
    val night = prefs.colourMode == ColourMode.NIGHT
    return if (isSummer(prefs)) {
        if (night) PhotoBackground(R.drawable.bg_summer_evening, R.drawable.bg_summer_evening_blur, "Summer · Evening", R.raw.loop_summer_evening)
        else PhotoBackground(R.drawable.bg_summer_day, R.drawable.bg_summer_day_blur, "Summer · Day", R.raw.loop_summer_day)
    } else {
        if (night) PhotoBackground(R.drawable.bg_everyday_night, R.drawable.bg_everyday_night_blur, "Everyday · Night", R.raw.loop_everyday_night)
        else PhotoBackground(R.drawable.bg_everyday_day, R.drawable.bg_everyday_day_blur, "Everyday · Day", R.raw.loop_everyday_day)
    }
}

// ---------------- Frosted panels ----------------

/** The blurred picture and the screen size, so each panel can show the part of the picture behind it. */
class GlassSource(val image: ImageBitmap?, val screen: IntSize)

val LocalGlass = staticCompositionLocalOf { GlassSource(null, IntSize.Zero) }

/** A panel that looks like frosted glass, using a pre-blurred copy of the background (cheap to draw). */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, corner: Int = 24, content: @Composable BoxScope.() -> Unit) {
    val glass = LocalGlass.current
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(corner.dp)
    Box(
        modifier
            .onGloballyPositioned { pos = it.positionInRoot() }
            .clip(shape)
            .drawBehind {
                val img = glass.image
                val sw = glass.screen.width.toFloat()
                val sh = glass.screen.height.toFloat()
                if (img != null && sw > 0f && sh > 0f) {
                    // Same "crop to fill" maths as the full-size background.
                    val scale = max(sw / img.width, sh / img.height)
                    val offX = (sw - img.width * scale) / 2f
                    val offY = (sh - img.height * scale) / 2f
                    val sx = ((pos.x - offX) / scale).toInt().coerceIn(0, img.width - 1)
                    val sy = ((pos.y - offY) / scale).toInt().coerceIn(0, img.height - 1)
                    val w = (size.width / scale).toInt().coerceIn(1, img.width - sx)
                    val h = (size.height / scale).toInt().coerceIn(1, img.height - sy)
                    drawImage(
                        img,
                        srcOffset = IntOffset(sx, sy),
                        srcSize = IntSize(w, h),
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        filterQuality = FilterQuality.Low,
                    )
                } else {
                    drawRect(Color(0xA6140E12))
                }
                drawRect(Brush.verticalGradient(listOf(Color(0x26FFFFFF), Color(0x14000000))))
            }
            .border(1.dp, Color(0x40FFFFFF), shape),
        content = content,
    )
}

/** The full-screen photo with the glass source set up for everything drawn on it. */
@Composable
fun PhotoBackdrop(prefs: Prefs, dim: Float, moving: Boolean = true, content: @Composable () -> Unit) {
    val bg = photoBackground(prefs)
    val image = ImageBitmap.imageResource(bg.image)
    val blurred = ImageBitmap.imageResource(bg.blurred)
    var screen by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { screen = it }) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        // The moving version sits over the still picture; until its first frame is ready the still shows through.
        if (moving && prefs.movingBackground) {
            key(bg.loop) { LoopingVideo(bg.loop, Modifier.fillMaxSize()) }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f + dim),
                    0.2f to Color.Black.copy(alpha = dim),
                    0.65f to Color.Black.copy(alpha = dim),
                    1f to Color.Black.copy(alpha = 0.5f + dim),
                )
            )
        )
        CompositionLocalProvider(LocalGlass provides GlassSource(blurred, screen), LocalPalette provides PhotoPalette) {
            content()
        }
    }
}

/**
 * Plays a short clip on repeat with no sound, cropped to fill like the still picture.
 * Uses a TextureView so the panels can be drawn over it. Pauses when the app is in the background.
 */
@Composable
fun LoopingVideo(resId: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val holder = remember { LoopHolder(context.applicationContext, resId) }
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> holder.pause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> holder.resume()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); holder.release() }
    }
    AndroidView(factory = { ctx -> TextureView(ctx).also { holder.attach(it) } }, modifier = modifier)
}

class LoopHolder(private val context: Context, private val resId: Int) : TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var view: TextureView? = null
    private var videoW = 0
    private var videoH = 0

    fun attach(v: TextureView) {
        view = v
        v.isOpaque = false
        v.surfaceTextureListener = this
        v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        release()
        val mp = MediaPlayer()
        try {
            context.resources.openRawResourceFd(resId).use { afd -> mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length) }
            val s = Surface(st)
            surface = s
            mp.setSurface(s)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, w, h -> videoW = w; videoH = h; fit() }
            mp.setOnPreparedListener { it.start() }
            mp.setOnErrorListener { _, _, _ -> true }
            mp.prepareAsync()
            player = mp
        } catch (e: Exception) {
            try { mp.release() } catch (_: Exception) {}
        }
    }

    /** Crop to fill, the same as the still picture. */
    private fun fit() {
        val v = view ?: return
        val vw = v.width.toFloat(); val vh = v.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val s = max(vw / videoW, vh / videoH)
        val m = android.graphics.Matrix()
        m.setScale(videoW * s / vw, videoH * s / vh, vw / 2f, vh / 2f)
        v.setTransform(m)
    }

    fun pause() { try { player?.takeIf { it.isPlaying }?.pause() } catch (_: Exception) {} }
    fun resume() { try { player?.start() } catch (_: Exception) {} }

    fun release() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        surface?.release()
        surface = null
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = fit()
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
}

// ---------------- Photo home screen ----------------

enum class DockItem { MAPS, SOUNDS, RADIO, AUDIBLE, GAUGES, CAR }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PhotoHomeScreen(
    prefs: Prefs,
    dash: DashState,
    nightMap: Boolean,
    onGoHome: () -> Unit,
    onSetHome: () -> Unit,
    onDock: (DockItem) -> Unit,
    onSettings: () -> Unit,
    onResume: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val weather by Weather.now.collectAsState()
    LaunchedEffect(Unit) {
        while (true) { Weather.refresh(context); delay(5 * 60_000L) }
    }
    val bg = photoBackground(prefs)
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when (hour) { in 4..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }

    PhotoBackdrop(prefs, dim = 0f) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            // Header
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(dash.time, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(14.dp))
                Text(
                    dateText() + (weather?.let { " · ${it.tempC}°" } ?: ""),
                    color = Sub, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                GlassPanel(corner = 999) {
                    Text(bg.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                Spacer(Modifier.weight(1f))
                PlugDot(dash.status)
                Spacer(Modifier.width(14.dp))
                GlassPanel(Modifier.clickable { onSettings() }, corner = 14) {
                    Text("Settings", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                }
            }

            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                // Left: clock and weather
                Column(Modifier.width(300.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    GlassPanel(Modifier.weight(1f).fillMaxWidth()) {
                        AnalogueClock(Modifier.align(Alignment.Center).padding(18.dp).fillMaxHeight().aspectRatio(1f))
                    }
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            SkyIcon(weather?.sky ?: Sky.PARTLY, weather?.isDay ?: true, Modifier.size(56.dp))
                            Column {
                                Text(weather?.let { "${it.tempC}°" } ?: "–", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                                Text(weather?.text ?: "Weather when online", color = Sub, fontSize = 15.sp)
                            }
                        }
                    }
                }
                // Centre: greeting and the way home
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CarAlertStrip(dash)
                    Text("$greeting, Richard", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold)
                    resumableRoute(prefs)?.let { to ->
                        GlassPanel(Modifier.combinedClickable(onClick = { onResume(to) }, onLongClick = { prefs.clearRoute() }), corner = 999) {
                            Row(
                                Modifier.padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(uk.schofield.carscreen.nav.ResumeRoute.label(to, prefs.homeAddress, prefs.workAddress), color = Color.White, fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Box(Modifier.background(Amber, RoundedCornerShape(999.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    Text("Resume", color = Color(0xFF1A0A04), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    val homeSet = prefs.homeAddress.isNotBlank()
                    GlassPanel(Modifier.clickable { if (homeSet) onGoHome() else onSetHome() }, corner = 999) {
                        Row(
                            Modifier.padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(if (homeSet) "Home" else "Set your Home address", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Box(Modifier.background(Amber, RoundedCornerShape(999.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text(if (homeSet) "Go" else "Set", color = Color(0xFF1A0A04), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                // Right: map, revs and fuel
                Column(Modifier.width(340.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    GlassPanel(Modifier.fillMaxWidth().height(190.dp)) {
                        MapPanel(nightMode = nightMap, modifier = Modifier.fillMaxSize())
                        Box(Modifier.matchParentSize().clickable { onDock(DockItem.MAPS) })
                    }
                    GlassPanel(Modifier.weight(1f).fillMaxWidth()) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ClassicDial(
                                value = dash.rpm?.div(1000.0), max = 6.0, labelEvery = 1.0, minorEvery = 0.5, labelScale = 1.0,
                                redFrom = 5.0, title = "x1000 rpm", reading = dash.rpm?.let { "%,d".format(it.toInt()) } ?: "–",
                                modifier = Modifier.fillMaxHeight().padding(vertical = 10.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("FUEL", color = Sub, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(dash.fuelPct?.let { "${Math.round(it)}%" } ?: "–", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                                if (dash.boostBar != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Text("BOOST", color = Sub, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text("%.1f bar".format(dash.boostBar), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        GearBadge(dash.gear, Modifier.align(Alignment.TopEnd).padding(12.dp), small = true)
                    }
                }
            }

            // Dock: the service that's playing is lit up.
            val playing = playingService()
            GlassPanel(Modifier.fillMaxWidth().height(116.dp)) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    DockButton(R.drawable.icon_maps, "Maps") { onDock(DockItem.MAPS) }
                    DockButton(R.drawable.icon_sounds, "BBC Sounds", on = playing == MediaService.SOUNDS) { onDock(DockItem.SOUNDS) }
                    DockButton(R.drawable.icon_radio, "Radio", on = playing == MediaService.RADIO) { onDock(DockItem.RADIO) }
                    DockButton(R.drawable.icon_audible, "Audible", on = playing == MediaService.AUDIBLE) { onDock(DockItem.AUDIBLE) }
                    DockButton(R.drawable.icon_gauges, "Gauges") { onDock(DockItem.GAUGES) }
                    DockButton(R.drawable.icon_car, "Car") { onDock(DockItem.CAR) }
                }
            }
        }
    }
}

@Composable
private fun DockButton(icon: Int, label: String, on: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(18.dp))
            .background(if (on) Color(0x8CFF9A3C) else Color.Transparent)
            .border(3.dp, if (on) Color(0xFFFF9A3C) else Color.Transparent, RoundedCornerShape(18.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            ImageBitmap.imageResource(icon), contentDescription = label,
            modifier = Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)),
        )
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlugDot(status: PlugStatus) {
    val (colour, text) = when (status) {
        PlugStatus.CONNECTED -> Color(0xFF6BE38A) to "OBD"
        PlugStatus.STARTING -> Amber to "Connecting"
        PlugStatus.SEARCHING -> Sub to "No car"
        PlugStatus.BLUETOOTH_OFF -> Color(0xFFFF6A5A) to "Bluetooth off"
        PlugStatus.NO_PLUG_CHOSEN -> Color(0xFFFF6A5A) to "No plug"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).background(colour, CircleShape))
        Text(text, color = Sub, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AnalogueClock(modifier: Modifier) {
    var now by remember { mutableStateOf(Calendar.getInstance()) }
    LaunchedEffect(Unit) { while (true) { now = Calendar.getInstance(); delay(1000) } }
    Canvas(modifier) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF1E4D3A), Color(0xFF06140E)), center = Offset(c.x - r * 0.2f, c.y - r * 0.3f), radius = r * 1.4f), r, c)
        drawCircle(Color(0x80FFFFFF), r, c, style = Stroke(r * 0.03f))
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val outer = r * 0.88f
            val inner = if (i % 3 == 0) r * 0.72f else r * 0.78f
            drawLine(
                Color.White,
                Offset(c.x + outer * sin(a).toFloat(), c.y - outer * cos(a).toFloat()),
                Offset(c.x + inner * sin(a).toFloat(), c.y - inner * cos(a).toFloat()),
                strokeWidth = if (i % 3 == 0) r * 0.04f else r * 0.02f, cap = StrokeCap.Round,
            )
        }
        val h = now.get(Calendar.HOUR) + now.get(Calendar.MINUTE) / 60.0
        val m = now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60.0
        val s = now.get(Calendar.SECOND).toDouble()
        fun hand(deg: Double, len: Float, w: Float, col: Color) {
            val a = Math.toRadians(deg)
            drawLine(col, c, Offset(c.x + len * sin(a).toFloat(), c.y - len * cos(a).toFloat()), strokeWidth = w, cap = StrokeCap.Round)
        }
        hand(h * 30, r * 0.48f, r * 0.07f, Color.White)
        hand(m * 6, r * 0.72f, r * 0.05f, Color.White)
        hand(s * 6, r * 0.78f, r * 0.02f, Color(0xFF7CFFB2))
        drawCircle(Color(0xFF7CFFB2), r * 0.06f, c)
    }
}

@Composable
private fun SkyIcon(sky: Sky, day: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sun = Color(0xFFFFC93C)
        val cloud = Color(0xFFE6EEF8)
        fun cloudAt(cx: Float, cy: Float, s: Float, col: Color = cloud) {
            drawCircle(col, s * 0.32f, Offset(cx - s * 0.22f, cy))
            drawCircle(col, s * 0.42f, Offset(cx + s * 0.08f, cy - s * 0.14f))
            drawCircle(col, s * 0.3f, Offset(cx + s * 0.36f, cy + s * 0.02f))
            drawRect(col, Offset(cx - s * 0.22f, cy), androidx.compose.ui.geometry.Size(s * 0.58f, s * 0.32f))
        }
        when (sky) {
            Sky.CLEAR -> if (day) drawCircle(sun, w * 0.3f, Offset(w / 2, h / 2)) else drawCircle(Color(0xFFF4E3B0), w * 0.28f, Offset(w / 2, h / 2))
            Sky.PARTLY -> {
                drawCircle(if (day) sun else Color(0xFFF4E3B0), w * 0.22f, Offset(w * 0.62f, h * 0.36f))
                cloudAt(w * 0.42f, h * 0.62f, w * 0.6f)
            }
            Sky.CLOUDY, Sky.FOG -> cloudAt(w * 0.45f, h * 0.55f, w * 0.7f)
            Sky.RAIN, Sky.STORM, Sky.SNOW -> {
                cloudAt(w * 0.45f, h * 0.42f, w * 0.65f)
                val drop = when (sky) { Sky.SNOW -> Color.White; Sky.STORM -> sun; else -> Color(0xFF7CC4FF) }
                for (i in 0..2) drawLine(drop, Offset(w * (0.3f + i * 0.18f), h * 0.72f), Offset(w * (0.26f + i * 0.18f), h * 0.9f), strokeWidth = w * 0.05f, cap = StrokeCap.Round)
            }
        }
    }
}

private fun dateText(): String {
    val c = Calendar.getInstance()
    val days = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return "${days[c.get(Calendar.DAY_OF_WEEK) - 1]} ${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]}"
}

// ---------------- Car Check ----------------

/** The tablet's own copy of a car photo (with the real number plate), if one has been added. */
fun carPhotoFile(context: Context, which: String): File = File(context.filesDir, "car_$which.jpg")

@Composable
private fun carPhoto(which: String, fallback: Int, version: Int): ImageBitmap {
    val context = LocalContext.current
    val standard = ImageBitmap.imageResource(fallback)
    return remember(which, version) {
        val f = carPhotoFile(context, which)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() ?: standard else standard
    }
}

@Composable
fun CarCheckScreen(prefs: Prefs, dash: DashState, onBack: () -> Unit, onTripFuel: () -> Unit = {}) {
    val photos = listOf(
        carPhoto("front", R.drawable.car_front, prefs.carPhotosVersion) to "Front",
        carPhoto("rear", R.drawable.car_rear, prefs.carPhotosVersion) to "Rear",
        carPhoto("side", R.drawable.car_side, prefs.carPhotosVersion) to "Side",
        carPhoto("top", R.drawable.car_top, prefs.carPhotosVersion) to "Top",
    )
    val pager = rememberPagerState(pageCount = { photos.size })
    val scope = rememberCoroutineScope()
    val connected = dash.status == PlugStatus.CONNECTED

    PhotoBackdrop(prefs, dim = 0.35f) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Car Check", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(14.dp))
                Text("Astra Sports Tourer", color = Sub, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                GlassPanel(Modifier.clickable { onTripFuel() }, corner = 14) {
                    Text("Trip and fuel", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
                }
                Spacer(Modifier.width(12.dp))
                GlassPanel(Modifier.clickable { onBack() }, corner = 14) {
                    Text("Back", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                GlassPanel(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
                            Image(photos[i].first, contentDescription = "${photos[i].second} view of the car",
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x59000000)).padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        ) {
                            photos.forEachIndexed { i, (img, label) ->
                                Image(
                                    img, contentDescription = "$label view",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(140.dp).height(78.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(if (pager.currentPage == i) 3.dp else 1.dp, if (pager.currentPage == i) Amber else Color(0x40FFFFFF), RoundedCornerShape(12.dp))
                                        .clickable { scope.launch { pager.animateScrollToPage(i) } },
                                )
                            }
                        }
                    }
                }
                GlassPanel(Modifier.width(400.dp).fillMaxHeight()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val today = java.time.LocalDate.now()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Reminder.entries.forEach { r ->
                                val due = r.date(prefs)
                                Column(Modifier.weight(1f).background(Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text("${r.title} due", color = Sub, fontSize = 14.sp)
                                    Text(
                                        due?.let { DueDate.short(it) } ?: "Not set",
                                        color = if (due != null && DueDate.soon(due, today)) Amber else Color.White,
                                        fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                    )
                                }
                            }
                        }
                        TyrePanel(dash.tyres, dash.lowTyres, prefs.tyresUsual != null, onSetUsual = { prefs.changeTyresUsual(dash.tyres.filterNotNull()) })
                        CheckRow(if (connected) Color(0xFF6BE38A) else Amber, "Car connection", if (connected) "Connected" else "Not connected", if (connected) "OBD plug talking to the car" else "Start the engine to connect")
                        CheckRow(if (dash.rpm != null) Color(0xFF6BE38A) else Color(0x80FFFFFF), "Revs", dash.rpm?.let { "%,d".format(it.toInt()) } ?: "–", "From the car")
                        CheckRow(
                            if (dash.fuelPct != null) Color(0xFF6BE38A) else Color(0x80FFFFFF), "Fuel",
                            dash.fuelPct?.let { "${Math.round(it)}%" } ?: "–",
                            if (dash.fuelPct != null) "From the car" else "Not reported yet",
                        )
                        val green = Color(0xFF6BE38A); val grey = Color(0x80FFFFFF); val red = Color(0xFFFF6A5A)
                        CheckRow(
                            when { !connected -> grey; dash.light != null -> red; else -> green }, "Engine light",
                            when { !connected -> "–"; dash.light != null -> "On"; else -> "Off" },
                            when {
                                !connected -> "Start the engine to check"
                                dash.light == null -> "No warning from the car"
                                dash.light.codes.isEmpty() -> "The car didn't give a code"
                                else -> dash.light.codes.joinToString("\n") { "$it: ${uk.schofield.carscreen.obd.FaultCodes.meaning(it)}" }
                            },
                        )
                        CheckRow(
                            when { dash.coolantC == null -> grey; dash.coolantC < 60 -> Amber; else -> green }, "Coolant",
                            dash.coolantC?.let { "${Math.round(it)}°C" } ?: "–",
                            when { dash.coolantC == null -> "Not reported yet"; dash.coolantC < 60 -> "Warming up, go easy"; else -> "Warm" },
                        )
                        CheckRow(
                            when { dash.volts == null -> grey; carAlerts(dash).any { it.startsWith("Battery") || it.startsWith("Charging") } -> red; else -> green }, "Battery",
                            dash.volts?.let { "%.1f V".format(it) } ?: "–",
                            when { dash.volts == null -> "Not reported yet"; carAlerts(dash).any { it.startsWith("Battery") || it.startsWith("Charging") } -> "Check the charging"; else -> "Charging normally" },
                        )
                        CheckRow(
                            when { dash.outsideC == null -> grey; dash.outsideC <= 3 -> Amber; else -> green }, "Outside",
                            dash.outsideC?.let { "${Math.round(it)}°C" } ?: "–",
                            when { dash.outsideC == null -> "Not reported yet"; dash.outsideC <= 3 -> "Ice risk"; else -> "From the car's sensor" },
                        )
                        CheckRow(if (dash.boostBar != null) green else grey, "Boost", dash.boostBar?.let { "%.1f bar".format(it) } ?: "–", "Turbo, above outside air pressure")
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(dot: Color, title: String, value: String, sub: String) {
    Row(
        Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(12.dp).background(dot, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = Sub, fontSize = 14.sp)
        }
        Text(value, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

// ---------------- Start-up animation ----------------

/** Which start-up clip suits now: night after dark, summer in June to August, otherwise the sunset clip. */
fun startupClip(prefs: Prefs): Int = when {
    prefs.colourMode == ColourMode.NIGHT -> R.raw.startup_night
    isSummer(prefs) -> R.raw.startup_summer
    else -> R.raw.startup
}

/** Plays a 6-second start-up clip full screen. A tap skips it. */
@Composable
fun StartupAnimation(clip: Int = R.raw.startup, onDone: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(Uri.parse("android.resource://${ctx.packageName}/$clip"))
                    setOnPreparedListener { mp -> mp.setVolume(0f, 0f); start() }
                    setOnCompletionListener { onDone() }
                    setOnErrorListener { _, _, _ -> onDone(); true }
                }
            },
            modifier = Modifier.align(Alignment.Center).fillMaxSize(),
        )
        // On top of the video so a tap anywhere skips it.
        Box(Modifier.matchParentSize().clickable { onDone() })
        Text("Tap to skip", color = Color(0x99FFFFFF), fontSize = 14.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp))
    }
}

/** Whether the photo look should show the start-up animation now. */
fun shouldPlayStartup(prefs: Prefs): Boolean =
    prefs.look == Look.PHOTO && prefs.startupAnimation &&
        System.currentTimeMillis() - prefs.lastLeftAt > 30 * 60_000L
