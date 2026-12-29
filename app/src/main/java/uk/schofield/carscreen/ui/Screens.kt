package uk.schofield.carscreen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import uk.schofield.carscreen.ColourMode
import uk.schofield.carscreen.GaugeStyle
import uk.schofield.carscreen.Layout
import uk.schofield.carscreen.Look
import uk.schofield.carscreen.Season
import uk.schofield.carscreen.Prefs
import uk.schofield.carscreen.SpeedUnit
import uk.schofield.carscreen.drive.RoadState
import uk.schofield.carscreen.map.MapPanel
import uk.schofield.carscreen.media.Media
import uk.schofield.carscreen.media.MediaService
import uk.schofield.carscreen.nav.NavPanel
import uk.schofield.carscreen.nav.NavState
import uk.schofield.carscreen.nav.NavStatus
import uk.schofield.carscreen.nav.SpeedBadge
import uk.schofield.carscreen.nav.TripStrip
import uk.schofield.carscreen.nav.TurnFeed
import uk.schofield.carscreen.nav.TurnStrip
import uk.schofield.carscreen.obd.CarScan
import uk.schofield.carscreen.obd.EngineLight
import uk.schofield.carscreen.obd.FoundDevice
import uk.schofield.carscreen.obd.GearState
import uk.schofield.carscreen.obd.PlugStatus

/** What the driving screen needs to show. */
data class DashState(
    val time: String,
    val status: PlugStatus,
    val rpm: Double?,
    val speedKmh: Double?,
    val speedFromGps: Boolean,
    val fuelPct: Double?,
    val coolantC: Double? = null,
    val outsideC: Double? = null,
    val volts: Double? = null,
    val boostBar: Double? = null,
    val gear: GearState = GearState(),
    val light: EngineLight? = null,
    /** Tyre pressures in kPa, and which of them are low. */
    val tyres: List<Double?> = emptyList(),
    val lowTyres: List<Int> = emptyList(),
)

/** Short warnings worked out from the car's readings. Empty when all is well. */
fun carAlerts(dash: DashState): List<String> {
    if (dash.status != PlugStatus.CONNECTED) return emptyList()
    val out = mutableListOf<String>()
    dash.light?.let { l -> out += "Engine light" + (l.codes.firstOrNull()?.let { " · $it" } ?: " on") }
    dash.lowTyres.firstOrNull()?.let { i ->
        out += if (dash.lowTyres.size > 1) "Tyres low · ${dash.lowTyres.size} of them" else "Tyre low · ${uk.schofield.carscreen.obd.BodyTest.WHEELS[i].lowercase()} ${psiText(dash.tyres.getOrNull(i))}"
    }
    val running = (dash.rpm ?: 0.0) > 500
    dash.volts?.let { v ->
        if (running && v < 12.6) out += "Battery not charging · %.1f V".format(v)
        else if (v > 15.3) out += "Charging voltage high · %.1f V".format(v)
    }
    dash.outsideC?.let { t -> if (t <= 3.0) out += "Ice risk · ${Math.round(t)}°C outside" }
    dash.coolantC?.let { c -> if (running && c < 60.0) out += "Engine warming up · ${Math.round(c)}°C · go easy" }
    return out
}

/** The car warnings as amber pills; draws nothing when there are none. Battery warnings show in red. */
@Composable
fun CarAlertStrip(dash: DashState, modifier: Modifier = Modifier) {
    val alerts = carAlerts(dash)
    if (alerts.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        alerts.forEach { a ->
            val serious = a.startsWith("Battery") || a.startsWith("Charging") || a.startsWith("Engine light") || a.startsWith("Tyre")
            Box(
                Modifier
                    .background(if (serious) Color(0xFFE5332A) else Color(0xFFFFB020), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(a, color = if (serious) Color.White else Color(0xFF1A0A04), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** Turbo boost as a bar, 0 to 2 bar, in the same style as the fuel bar. */
@Composable
fun BoostBar(boostBar: Double?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(
        modifier
            .background(p.panel, RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Boost", color = p.muted, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(boostBar?.let { "%.1f bar".format(it) } ?: "–", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(16.dp).background(p.border, RoundedCornerShape(8.dp))) {
            val frac = ((boostBar ?: 0.0) / 2.0).toFloat().coerceIn(0f, 1f)
            if (frac > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.accentBg, RoundedCornerShape(8.dp)))
        }
    }
}

// ---------------- Building blocks ----------------

@Composable
fun Segmented(options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .background(p.panel, RoundedCornerShape(10.dp))
            .border(1.dp, p.border, RoundedCornerShape(10.dp))
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, (label, on) ->
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .background(if (on) p.accentBg else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { onPick(i) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) p.accentText else p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun ActionButton(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = 52.dp)
            .then(
                when {
                    p.racing && primary -> Modifier.background(racingAccentBrush(), RoundedCornerShape(12.dp))
                    p.racing -> Modifier.background(racingPanelBrush(), RoundedCornerShape(12.dp))
                    else -> Modifier.background(if (primary) p.accentBg else p.panel2, RoundedCornerShape(12.dp))
                }
            )
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = when { !enabled && primary -> p.accentText.copy(alpha = 0.55f); !enabled -> p.muted.copy(alpha = 0.5f); primary -> p.accentText; else -> p.text },
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StatusLight(status: PlugStatus) {
    val p = LocalPalette.current
    val (colour, text) = when (status) {
        PlugStatus.CONNECTED -> p.ok to "Car connected"
        PlugStatus.STARTING -> p.text to "Connecting…"
        PlugStatus.SEARCHING -> p.muted to "Looking for plug"
        PlugStatus.BLUETOOTH_OFF -> p.warn to "Bluetooth off"
        PlugStatus.NO_PLUG_CHOSEN -> p.warn to "No plug chosen"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(12.dp).background(colour, CircleShape).border(1.dp, p.text.copy(alpha = 0.4f), CircleShape))
        Text(text, color = p.muted, fontSize = 14.sp)
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .then(
                if (p.racing) Modifier.background(racingPanelBrush(), RoundedCornerShape(16.dp))
                else Modifier.background(p.panel, RoundedCornerShape(16.dp))
            )
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) { content() }
}

// ---------------- Driving screen ----------------

@Composable
fun DrivingScreen(
    prefs: Prefs,
    dash: DashState,
    road: RoadState,
    onGo: (String) -> Unit,
    onSettings: () -> Unit,
    onHome: (() -> Unit)? = null,
    onMedia: (MediaService) -> Unit = {},
    onTripFuel: () -> Unit = {},
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < 900.dp) CompactDrivingScreen(prefs, dash, road, onSettings)
        else FullDrivingScreen(prefs, dash, road, onGo, onSettings, onHome, onMedia, onTripFuel)
    }
}

/** Narrow layout for split screen beside Google Maps: big dials, the speed limit and camera warnings. */
@Composable
private fun CompactDrivingScreen(prefs: Prefs, dash: DashState, road: RoadState, onSettings: () -> Unit) {
    val p = LocalPalette.current
    val unitLabel = if (prefs.unit == SpeedUnit.MPH) "mph" else "km/h"
    val speedShown = dash.speedKmh?.let { if (prefs.unit == SpeedUnit.MPH) it / 1.609344 else it }?.let { Math.round(it).toInt() }
    val limit = road.limitMph?.let { if (prefs.unit == SpeedUnit.MPH) it else Math.round(it * 1.609344 / 10).toInt() * 10 }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(dash.time, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            StatusLight(dash.status)
            Spacer(Modifier.weight(1f))
            GearBadge(dash.gear, small = true)
            ActionButton("Settings", onClick = onSettings)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (prefs.gaugeStyle == GaugeStyle.CLASSIC) {
                SpeedDial(speedShown, prefs.unit, unitLabel, Modifier.weight(1.2f))
                RevDial(dash.rpm, Modifier.weight(1f))
            } else {
                DigitalGauges(speedShown, unitLabel, dash.rpm, dash.fuelPct, Modifier.weight(1f).fillMaxWidth(), boostBar = dash.boostBar, gear = dash.gear)
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                limit?.let { LimitSign(it, flashing = road.overNearCamera) }
                if (road.dataMissing && road.cameraAheadM == null) NoCameraData()
                Spacer(Modifier.weight(1f))
                if (prefs.gaugeStyle == GaugeStyle.CLASSIC) FuelBar(dash.fuelPct, Modifier.width(180.dp))
            }
            CarAlertStrip(dash)
        }
    }
}

/** Google navigation inside Car Screen: the route on the left, your dials on the right, the music tiles at the edge of the map. */
@Composable
fun NavigatingScreen(
    prefs: Prefs,
    dash: DashState,
    nav: NavState,
    onEnd: () -> Unit,
    onRetry: () -> Unit,
    onGoogleMaps: () -> Unit,
    road: RoadState = RoadState(),
    onMedia: (MediaService) -> Unit = {},
) {
    val p = LocalPalette.current
    val unitLabel = if (prefs.unit == SpeedUnit.MPH) "mph" else "km/h"
    val speedShown = dash.speedKmh?.let { if (prefs.unit == SpeedUnit.MPH) it / 1.609344 else it }?.let { Math.round(it).toInt() }
    val limitShown = road.limitMph?.let { if (prefs.unit == SpeedUnit.MPH) it else Math.round(it * 1.609344 / 10).toInt() * 10 }

    // The slim direction strip shows only while Google's live directions keep arriving; otherwise Google's box returns.
    val turn by TurnFeed.turn.collectAsState()
    val feedLive by produceState(TurnFeed.isLive(), turn) {
        while (true) { value = TurnFeed.isLive(); delay(1000) }
    }
    val showStrip = nav.status == NavStatus.GUIDING && feedLive && turn != null

    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(dash.time, color = p.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            StatusLight(dash.status)
            Text(
                when (nav.status) {
                    NavStatus.FINDING -> "Finding ${nav.destination}…"
                    NavStatus.STARTING, NavStatus.ROUTING -> "Working out the route…"
                    NavStatus.GUIDING -> "To ${nav.destination}"
                    NavStatus.ARRIVED -> "Arrived at ${nav.destination}"
                    NavStatus.FAILED -> nav.message ?: "Navigation stopped"
                    NavStatus.IDLE -> ""
                },
                color = p.text, fontSize = 18.sp, maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (road.dataMissing) NoCameraData()
            ActionButton(if (prefs.navFullMap) "Show dials" else "Full map") { prefs.changeNavFullMap(!prefs.navFullMap) }
            ActionButton(if (nav.status == NavStatus.ARRIVED) "Done" else "End route", primary = true, onClick = onEnd)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        CarAlertStrip(dash, Modifier.padding(start = 16.dp, top = 12.dp))
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1.8f).fillMaxHeight()) {
                val trip = turn?.trip?.takeIf { showStrip }
                NavPanel(Modifier.fillMaxSize(), ownDirections = showStrip, ownTrip = trip != null)
                // Set in from the corner so Google's logo and speed limit sign stay clear.
                trip?.let {
                    TripStrip(it, miles = prefs.unit == SpeedUnit.MPH, modifier = Modifier.align(Alignment.BottomStart).padding(start = 120.dp, bottom = 10.dp))
                }
                turn?.takeIf { showStrip }?.let {
                    TurnStrip(it, miles = prefs.unit == SpeedUnit.MPH, modifier = Modifier.align(Alignment.TopStart).padding(10.dp))
                }
                // With the dials hidden, a small speed readout under Google's compass.
                if (prefs.navFullMap) Row(
                    Modifier.align(Alignment.TopEnd).padding(top = 88.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    GearBadge(dash.gear, small = true)
                    SpeedBadge(speedShown, unitLabel)
                }
                MediaTileColumn(onMedia, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, top = if (prefs.navFullMap) 140.dp else 0.dp))
                if (nav.status == NavStatus.FAILED) {
                    Column(
                        Modifier.align(Alignment.Center)
                            .background(p.panel, RoundedCornerShape(16.dp))
                            .border(1.dp, p.border, RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(nav.message ?: "Navigation stopped", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ActionButton("Try again", primary = true, onClick = onRetry)
                            ActionButton("Use Google Maps app", onClick = onGoogleMaps)
                            ActionButton("Back", onClick = onEnd)
                        }
                    }
                }
            }
            if (!prefs.navFullMap) Box(Modifier.weight(1f).fillMaxHeight()) { Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (prefs.gaugeStyle == GaugeStyle.CLASSIC) {
                    SpeedDial(speedShown, prefs.unit, unitLabel, Modifier.weight(1.1f))
                    RevDial(dash.rpm, Modifier.weight(1f))
                } else {
                    DigitalGauges(speedShown, unitLabel, dash.rpm, dash.fuelPct, Modifier.weight(1f).fillMaxWidth(), boostBar = dash.boostBar, gear = dash.gear)
                }
            }
                GearBadge(dash.gear, Modifier.align(Alignment.TopEnd), small = true)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun FullDrivingScreen(
    prefs: Prefs,
    dash: DashState,
    road: RoadState,
    onGo: (String) -> Unit,
    onSettings: () -> Unit,
    onHome: (() -> Unit)?,
    onMedia: (MediaService) -> Unit,
    onTripFuel: () -> Unit,
) {
    val p = LocalPalette.current
    val unitLabel = if (prefs.unit == SpeedUnit.MPH) "mph" else "km/h"
    val speedShown = dash.speedKmh?.let { if (prefs.unit == SpeedUnit.MPH) it / 1.609344 else it }?.let { Math.round(it).toInt() }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        // Header
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(dash.time, color = p.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            StatusLight(dash.status)
            Spacer(Modifier.weight(1f))
            Segmented(
                listOf("Classic" to (prefs.gaugeStyle == GaugeStyle.CLASSIC), "Digital" to (prefs.gaugeStyle == GaugeStyle.DIGITAL))
            ) { prefs.changeGaugeStyle(if (it == 0) GaugeStyle.CLASSIC else GaugeStyle.DIGITAL) }
            Segmented(
                listOf("mph" to (prefs.unit == SpeedUnit.MPH), "km/h" to (prefs.unit == SpeedUnit.KMH))
            ) { prefs.changeUnit(if (it == 0) SpeedUnit.MPH else SpeedUnit.KMH) }
            Segmented(
                listOf(
                    "Map" to (prefs.layout == Layout.MAP_ONLY),
                    "Map + gauges" to (prefs.layout == Layout.MAP_GAUGES),
                    "Gauges" to (prefs.layout == Layout.GAUGES_ONLY),
                )
            ) { prefs.changeLayout(Layout.entries[it]) }
            if (onHome != null) ActionButton("Home", primary = true, onClick = onHome)
            ActionButton("Settings", onClick = onSettings)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        CarAlertStrip(dash, Modifier.padding(start = 16.dp, top = 12.dp))

        Box(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            when (prefs.layout) {
                Layout.MAP_ONLY -> MapArea(prefs, road, onGo, onTripFuel, Modifier.fillMaxSize()) {
                    Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        GearBadge(dash.gear, small = true)
                        SpeedPill(speedShown, unitLabel)
                    }
                }
                Layout.MAP_GAUGES -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MapArea(prefs, road, onGo, onTripFuel, Modifier.weight(1.25f).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (prefs.gaugeStyle == GaugeStyle.CLASSIC) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RevDial(dash.rpm, Modifier.weight(1f))
                                    SpeedDial(speedShown, prefs.unit, unitLabel, Modifier.weight(1f))
                                }
                                GearBadge(dash.gear, Modifier.align(Alignment.TopCenter))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                FuelBar(dash.fuelPct, Modifier.weight(1f).clickable { onTripFuel() })
                                BoostBar(dash.boostBar, Modifier.weight(1f))
                            }
                        } else {
                            DigitalGauges(speedShown, unitLabel, dash.rpm, dash.fuelPct, Modifier.fillMaxSize(), boostBar = dash.boostBar, gear = dash.gear)
                        }
                    }
                }
                Layout.GAUGES_ONLY -> {
                    if (prefs.gaugeStyle == GaugeStyle.CLASSIC) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            RevDial(dash.rpm, Modifier.weight(1f))
                            Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                GearBadge(dash.gear)
                                FuelBar(dash.fuelPct, Modifier.fillMaxWidth().clickable { onTripFuel() })
                                BoostBar(dash.boostBar, Modifier.fillMaxWidth())
                            }
                            SpeedDial(speedShown, prefs.unit, unitLabel, Modifier.weight(1f))
                        }
                    } else {
                        DigitalGauges(speedShown, unitLabel, dash.rpm, dash.fuelPct, Modifier.fillMaxSize(), boostBar = dash.boostBar, gear = dash.gear)
                    }
                }
            }
            if (dash.speedFromGps && dash.speedKmh != null) {
                Text(
                    "Speed from GPS",
                    color = p.muted, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                )
            }
        }
        MediaTileBar(onMedia, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RevDial(rpm: Double?, modifier: Modifier) {
    ClassicDial(
        value = rpm?.div(1000.0), max = 6.0, labelEvery = 1.0, minorEvery = 0.5, labelScale = 1.0,
        redFrom = 5.0, title = "x1000 rpm", reading = rpm?.let { "%,d".format(it.toInt()) } ?: "–",
        modifier = modifier,
    )
}

@Composable
private fun SpeedDial(speed: Int?, unit: SpeedUnit, unitLabel: String, modifier: Modifier) {
    val max = if (unit == SpeedUnit.MPH) 140.0 else 220.0
    val label = if (unit == SpeedUnit.MPH) 20.0 else 20.0
    val minor = if (unit == SpeedUnit.MPH) 10.0 else 10.0
    ClassicDial(
        value = speed?.toDouble(), max = max, labelEvery = label, minorEvery = minor, labelScale = 1.0,
        redFrom = null, title = unitLabel, reading = speed?.toString() ?: "–",
        modifier = modifier,
    )
}

/** The map with Home/Work/search across the top, and the speed limit and camera warnings on it. */
@Composable
private fun MapArea(
    prefs: Prefs,
    road: RoadState,
    onGo: (String) -> Unit,
    onTripFuel: () -> Unit,
    modifier: Modifier,
    extra: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val limit = road.limitMph?.let { if (prefs.unit == SpeedUnit.MPH) it else Math.round(it * 1.609344 / 10).toInt() * 10 }
    MapPanel(nightMode = prefs.colourMode == ColourMode.NIGHT || prefs.look == Look.RACING, racing = prefs.look == Look.RACING, modifier = modifier) {
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DestinationBar(prefs, onGo, Modifier.fillMaxWidth(), onCar = onTripFuel)
            ResumeButton(prefs, onGo)
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (road.dataMissing && road.cameraAheadM == null) NoCameraData()
            limit?.let { LimitSign(it, flashing = road.overNearCamera) }
        }
        extra()
    }
}

// ---------------- Settings ----------------

@Composable
fun SettingsScreen(
    prefs: Prefs,
    status: PlugStatus,
    fuelSupported: Boolean,
    fuelRaw: Double? = null,
    onBrimmed: (Double) -> String = { "" },
    version: String,
    onBack: () -> Unit,
    onFindPlug: () -> Unit,
    onCarScan: () -> Unit,
    onHomeSettings: () -> Unit,
    onBluetoothSettings: () -> Unit,
    overlayAllowed: Boolean,
    onOverlaySettings: () -> Unit,
    onMediaAccess: () -> Unit = {},
    onCameraAlerts: () -> Unit = {},
    onTripFuel: () -> Unit = {},
    onBodyTest: () -> Unit = {},
    onCarCheck: () -> Unit = {},
    customCarPhotos: Boolean = false,
    onPickCarPhoto: (String) -> Unit = {},
    onStandardCarPhotos: () -> Unit = {},
    problemReport: String? = null,
    onPlayStartup: () -> Unit = {},
    onShareProblem: () -> Unit = {},
    onClearProblem: () -> Unit = {},
) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().background(p.bg)
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ActionButton("Back to driving", primary = true, onClick = onBack)
        }
        SettingRow("Look", when (prefs.look) {
            Look.PHOTO -> "Photo: the Kingston riverside with frosted panels and the icon bar."
            Look.RACING -> "Racing: black and orange glow, racing dials and a tilted map with your Astra. Always dark."
            Look.CLASSIC -> "Classic: orange to match the dash."
        }) {
            Segmented(
                listOf("Classic" to (prefs.look == Look.CLASSIC), "Photo" to (prefs.look == Look.PHOTO), "Racing" to (prefs.look == Look.RACING))
            ) { prefs.changeLook(Look.entries[it]) }
        }
        SettingRow("Day and night", "Night uses darker colours (or the evening picture in the Photo look). Switches automatically in a later stage.") {
            Segmented(
                listOf("Day" to (prefs.colourMode == ColourMode.DAY), "Night" to (prefs.colourMode == ColourMode.NIGHT))
            ) { prefs.changeColourMode(if (it == 0) ColourMode.DAY else ColourMode.NIGHT) }
        }
        if (prefs.look == Look.PHOTO) {
            SettingRow("Photo theme", "Auto uses Summer from June to August and Everyday the rest of the year.") {
                Segmented(
                    listOf(
                        "Auto" to (prefs.season == Season.AUTO),
                        "Everyday" to (prefs.season == Season.EVERYDAY),
                        "Summer" to (prefs.season == Season.SUMMER),
                    )
                ) { prefs.changeSeason(Season.entries[it]) }
            }
            SettingRow("Moving background", "The riverside gently moves behind the panels. It stays still while navigating so the map stays smooth.") {
                Segmented(
                    listOf("On" to prefs.movingBackground, "Off" to !prefs.movingBackground)
                ) { prefs.changeMovingBackground(it == 0) }
            }
            SettingRow("Start-up animation", "Plays when Car Screen starts, or after the car has been off for 30 minutes: the sunset clip by day, the night clip after dark, and the summer clip in June to August. Tap to skip.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionButton("Play now", onClick = onPlayStartup)
                    Segmented(
                        listOf("On" to prefs.startupAnimation, "Off" to !prefs.startupAnimation)
                    ) { prefs.changeStartupAnimation(it == 0) }
                }
            }
        }
        SettingRow(
            "Car photos",
            if (customCarPhotos) "Using your own photos on the Car Check screen." else "Using the standard photos. Add your own front and rear photos (with your number plate) here; they stay on this tablet.",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Front photo") { onPickCarPhoto("front") }
                ActionButton("Rear photo") { onPickCarPhoto("rear") }
                if (customCarPhotos) ActionButton("Use standard", onClick = onStandardCarPhotos)
            }
        }
        SettingRow(
            "OBD plug",
            (prefs.plugName?.let { "$it · " } ?: "No plug chosen · ") + when (status) {
                PlugStatus.CONNECTED -> "connected" + if (fuelSupported) " · fuel level available" else " · no fuel reading from this car"
                PlugStatus.STARTING -> "connecting"
                PlugStatus.SEARCHING -> "looking for it (engine needs to be running)"
                PlugStatus.BLUETOOTH_OFF -> "Bluetooth is off"
                PlugStatus.NO_PLUG_CHOSEN -> "choose your plug"
            },
        ) {
            ActionButton("Find plug", onClick = onFindPlug)
        }
        if (fuelSupported) {
            var brimDialog by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            var fuelNote by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val shown = uk.schofield.carscreen.Fuel.calibrated(fuelRaw, prefs)
            SettingRow(
                "Fuel gauge",
                (fuelNote?.let { "$it\n" } ?: "") +
                    "The car's ${uk.schofield.carscreen.Fuel.fmt(prefs.fuelEmptyRaw)}% counts as empty and ${uk.schofield.carscreen.Fuel.fmt(prefs.fuelFullRaw)}% as full (${prefs.tankLitres.toInt()}-litre tank). " +
                    (if (fuelRaw != null && shown != null) "Now: car says ${Math.round(fuelRaw)}%, shown as ${Math.round(shown)}% (about ${uk.schofield.carscreen.Fuel.litresLeft(shown, prefs)} litres). " else "") +
                    "Saving a full tank in Fuelled up does this for you. Only use Brimmed it if you aren't logging the fill-up.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Brimmed it", primary = true, enabled = status == PlugStatus.CONNECTED) { brimDialog = true }
                    ActionButton("Reset") { uk.schofield.carscreen.Fuel.reset(prefs); fuelNote = "Back to the starting calibration." }
                }
            }
            if (brimDialog) {
                BrimDialog(
                    onSave = { litres -> fuelNote = onBrimmed(litres.toDouble()); brimDialog = false },
                    onCancel = { brimDialog = false },
                )
            }
        }
        SettingRow("Trip and fuel", "Your trip, what it cost, and your fuel log. You can also tap Car on the map, or the fuel bar.") {
            ActionButton("Open", onClick = onTripFuel)
        }
        SettingRow("Car Check", "Tyre pressures, the engine light, and how the car is doing.") {
            ActionButton("Open", onClick = onCarCheck)
        }
        SettingRow("Car scan", "Lists every reading your car reports. Run it parked with the engine running.") {
            ActionButton("Open car scan", enabled = status == PlugStatus.CONNECTED, onClick = onCarScan)
        }
        SettingRow("Tyre and body test", "Asks the car for the tyre pressures, and looks for doors, lights and the handbrake. Parked only. It only reads.") {
            ActionButton("Open test", enabled = status == PlugStatus.CONNECTED, onClick = onBodyTest)
        }
        SettingRow("Tablet home screen", "Car Screen is set up to be the home screen. Change it here if you need the normal one.") {
            ActionButton("Home screen settings", onClick = onHomeSettings)
        }
        SettingRow(
            "Floating panel over Google Maps",
            if (overlayAllowed) "On: your speed, the speed limit and camera warnings float over Google Maps. Drag it to move it, tap it to come back here."
            else "Off: allow Car Screen to \"display over other apps\" to see your speed and limits over Google Maps.",
        ) {
            ActionButton(if (overlayAllowed) "Change" else "Allow", primary = !overlayAllowed, onClick = onOverlaySettings)
        }
        SettingRow("Speed cameras", "See the latest camera alerts, and switch off any where there's no camera.") {
            ActionButton("Recent alerts", onClick = onCameraAlerts)
        }
        val mediaAccess by Media.access.collectAsState()
        val library by Media.library.collectAsState()
        val here = androidx.compose.ui.platform.LocalContext.current
        SettingRow(
            "Music controls",
            (if (mediaAccess) "On: Car Screen can control BBC Sounds and Audible."
            else "Off: allow notification access so Car Screen can control BBC Sounds and Audible. It doesn't read your notifications.") +
                (library?.let { "\nLibraries: $it" } ?: ""),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Check libraries") { Media.checkLibraries(here) }
                ActionButton(if (mediaAccess) "Change" else "Allow", primary = !mediaAccess, onClick = onMediaAccess)
            }
        }
        Reminder.entries.forEach { r ->
            val due = r.date(prefs)
            SettingRow(
                r.title,
                if (due != null) "Due ${uk.schofield.carscreen.DueDate.text(due)}. Reminds you once a day from four weeks before."
                else "Set the date it's due and Car Screen will remind you from four weeks before. The date stays on this tablet.",
            ) {
                ActionButton(if (due == null) "Set date" else "Change date", primary = due == null) { r.pick(here, prefs) }
            }
        }
        SettingRow("Bluetooth", "Turn Bluetooth on if the plug status says it's off.") {
            ActionButton("Bluetooth settings", onClick = onBluetoothSettings)
        }
        if (problemReport != null) {
            SettingRow("Problem report", problemReport.lineSequence().firstOrNull() ?: "Car Screen had a problem.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Share", primary = true, onClick = onShareProblem)
                    ActionButton("Clear", onClick = onClearProblem)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Background photos based on \"River Thames, looking south from Kingston Bridge\" by Paul Gillett (Geograph), CC BY-SA 2.0, changed (sky, light and season).",
            color = p.muted, fontSize = 13.sp,
        )
        Text("Car Screen version $version", color = p.muted, fontSize = 13.sp)
    }
}

@Composable
private fun SettingRow(title: String, detail: String, control: @Composable () -> Unit) {
    val p = LocalPalette.current
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(detail, color = p.muted, fontSize = 15.sp)
            }
            control()
        }
    }
}

// ---------------- Choosing the plug ----------------

@Composable
fun PlugPickerScreen(
    found: List<FoundDevice>,
    scanning: Boolean,
    currentAddress: String?,
    onRescan: () -> Unit,
    onPick: (FoundDevice) -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Find your OBD plug", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (scanning) "Searching… make sure the plug is in the car and the ignition is on."
                    else "Tap your plug. The Vgate iCar Pro usually shows as IOS-Vlink or Vgate.",
                    color = p.muted, fontSize = 15.sp,
                )
            }
            ActionButton(if (scanning) "Searching…" else "Search again", enabled = !scanning, onClick = onRescan)
            ActionButton("Back", primary = true, onClick = onBack)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(found, key = { it.address }) { d ->
                Panel(Modifier.fillMaxWidth().clickable { onPick(d) }) {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("Signal ${d.rssi} dBm", color = p.muted, fontSize = 14.sp)
                        }
                        if (d.address == currentAddress) Text("Current plug", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// ---------------- Car scan ----------------

@Composable
fun CarScanScreen(scan: CarScan, connected: Boolean, onRun: () -> Unit, onShare: () -> Unit, onBack: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Car scan", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        scan.running -> scan.progress
                        scan.lines.isNotEmpty() -> "${scan.lines.size} readings · fuel level ${if (scan.supported.contains(0x2F)) "available" else "not reported"}"
                        connected -> "Park with the engine running, then tap Run scan."
                        else -> "Waiting for the plug to connect."
                    },
                    color = p.muted, fontSize = 15.sp,
                )
            }
            ActionButton("Run scan", enabled = connected && !scan.running, onClick = onRun)
            ActionButton("Save & share", enabled = scan.lines.isNotEmpty() && !scan.running, onClick = onShare)
            ActionButton("Back", primary = true, onClick = onBack)
        }
        if (scan.adapterVoltage != null || scan.protocol != null) {
            Text("Battery at plug: ${scan.adapterVoltage ?: "–"}   ·   Protocol: ${scan.protocol ?: "–"}", color = p.text, fontSize = 15.sp)
        }
        Panel(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                items(scan.lines, key = { it.pid }) { l ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("01%02X".format(l.pid), color = p.muted, fontSize = 14.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(64.dp))
                        Text(l.name, color = p.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        Text(l.value, color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().background(p.bg).padding(40.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Car Screen needs two permissions", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(
            "Nearby devices, to talk to the OBD plug.\nLocation, for GPS speed now and the map later.",
            color = p.muted, fontSize = 18.sp, textAlign = TextAlign.Center,
        )
        ActionButton("Allow", primary = true, onClick = onGrant)
    }
}
