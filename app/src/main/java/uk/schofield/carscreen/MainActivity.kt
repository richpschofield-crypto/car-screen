package uk.schofield.carscreen

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import uk.schofield.carscreen.drive.Drive
import uk.schofield.carscreen.drive.RoadInfo
import uk.schofield.carscreen.media.Media
import uk.schofield.carscreen.media.MediaService
import uk.schofield.carscreen.ui.MediaPopout
import uk.schofield.carscreen.ui.Reminder
import uk.schofield.carscreen.ui.ReminderCard
import uk.schofield.carscreen.nav.GoogleNav
import uk.schofield.carscreen.trip.Fill
import uk.schofield.carscreen.trip.TripLog
import uk.schofield.carscreen.ui.FillUpDialog
import uk.schofield.carscreen.ui.TripFuelScreen
import uk.schofield.carscreen.ui.NavigatingScreen
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import uk.schofield.carscreen.obd.ObdManager
import uk.schofield.carscreen.obd.PlugStatus
import uk.schofield.carscreen.ui.CarScanScreen
import uk.schofield.carscreen.ui.DashState
import uk.schofield.carscreen.ui.DrivingScreen
import uk.schofield.carscreen.ui.LocalPalette
import uk.schofield.carscreen.ui.PermissionScreen
import uk.schofield.carscreen.ui.PlugPickerScreen
import uk.schofield.carscreen.ui.SettingsScreen
import uk.schofield.carscreen.ui.paletteFor
import uk.schofield.carscreen.ui.PhotoHomeScreen
import uk.schofield.carscreen.ui.PhotoBackdrop
import uk.schofield.carscreen.ui.CarCheckScreen
import uk.schofield.carscreen.ui.StartupAnimation
import uk.schofield.carscreen.ui.DockItem
import uk.schofield.carscreen.ui.carPhotoFile
import androidx.activity.result.PickVisualMediaRequest
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Page { HOME, DRIVING, SETTINGS, PLUG_PICKER, CAR_SCAN, CAR_CHECK, CAMERA_ALERTS, BODY_TEST, TRIP_FUEL, PAST_TRIPS }

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var obd: ObdManager
    private lateinit var gps: GpsSpeed
    private var started = false
    private var overlayAllowed by mutableStateOf(false)
    /** Where Google navigation inside Car Screen is taking us, if anywhere. */
    private var navTarget by mutableStateOf<String?>(null)
    /** True while the start-up animation should be showing. */
    private var startupPending by mutableStateOf(false)
    /** Which car photo ("front" or "rear") the photo picker is choosing. */
    private var pickingCarPhoto: String? = null

    private val neededPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPermissions() = neededPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Keep the screen on while the tablet is charging (i.e. the car is running). */
    private var wasPlugged: Boolean? = null
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // (The OBD plug listens for the charger itself, so it wakes even with the screen off.)
            wasPlugged = plugged
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Crash.install(this)
        prefs = CarLink.prefs(this)
        obd = CarLink.obd(this)
        gps = CarLink.gps(this)
        TripLog.load(this)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // Remember where the route is going until we get there, so Resume can pick it up after a stop or a restart.
        lifecycleScope.launch {
            GoogleNav.state.collectLatest { nav ->
                when (uk.schofield.carscreen.nav.ResumeRoute.onStatus(nav.status)) {
                    uk.schofield.carscreen.nav.ResumeRoute.Action.SAVE -> nav.destination?.let { to -> while (true) { prefs.saveRoute(to); delay(5 * 60_000L) } }
                    uk.schofield.carscreen.nav.ResumeRoute.Action.CLEAR -> prefs.clearRoute()
                    uk.schofield.carscreen.nav.ResumeRoute.Action.LEAVE -> {}
                }
            }
        }

        setContent { App() }
    }

    override fun onStart() {
        super.onStart()
        Drive.screenStarted()
        if (uk.schofield.carscreen.ui.shouldPlayStartup(prefs)) startupPending = true
        ContextCompat.registerReceiver(this, powerReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (hasPermissions()) startServices()
        obd.wakeUp("Car Screen opened")
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed = Settings.canDrawOverlays(this)
        Media.refresh(this)
    }

    override fun onStop() {
        super.onStop()
        Drive.screenStopped()
        prefs.lastLeftAt = System.currentTimeMillis()
        try { unregisterReceiver(powerReceiver) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        // The plug and GPS are shared (CarLink) and keep running for the other screen.
    }

    private fun startServices() {
        if (started) return
        started = true
        CarLink.startOnce(this)
        Drive.start(this)
    }

    @Composable
    private fun App() {
        var permitted by remember { mutableStateOf(hasPermissions()) }
        var page by remember { mutableStateOf(if (prefs.look == Look.PHOTO) Page.HOME else Page.DRIVING) }
        val photo = prefs.look == Look.PHOTO
        // The home page only exists in the photo look.
        if (page == Page.HOME && !photo) page = Page.DRIVING
        val mainPage = if (photo) Page.HOME else Page.DRIVING
        var problemReport by remember { mutableStateOf(Crash.report()) }
        var safeStart by remember { mutableStateOf(Crash.needsSafeStart()) }
        if (safeStart) {
            SafeStartScreen(
                report = problemReport ?: "",
                onShare = { shareProblem() },
                onClassic = {
                    prefs.changeLook(Look.CLASSIC)
                    Crash.safeStartDone = true
                    startupPending = false
                    safeStart = false
                },
                onContinue = {
                    Crash.safeStartDone = true
                    startupPending = false
                    safeStart = false
                },
            )
            return
        }
        val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            val which = pickingCarPhoto
            if (uri != null && which != null) saveCarPhoto(which, uri)
            pickingCarPhoto = null
        }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permitted = hasPermissions()
            if (permitted) startServices()
        }

        val status by obd.status.collectAsState()
        val live by obd.live.collectAsState()
        val gpsKmh by gps.kmh.collectAsState()
        val found by obd.found.collectAsState()
        val findingPlugs by obd.scanningForPlugs.collectAsState()
        val scan by obd.carScan.collectAsState()
        val road by RoadInfo.state.collectAsState()

        var now by remember { mutableStateOf(clock()) }
        LaunchedEffect(Unit) {
            while (true) { now = clock(); gps.expireIfStale(); delay(1000) }
        }

        // Once a second, steady the fuel reading so hills and bends don't swing the gauge.
        var fuelLevel by remember { mutableStateOf<Double?>(null) }
        val smoother = remember { FuelSmoother(prefs.fuelLastRaw.takeIf { it >= 0f }?.toDouble()) }
        // The tank has just been filled to the brim: put the gauge right now, and check its calibration.
        // Returns a line saying what happened.
        val brimmed = { litres: Double ->
            val steady = smoother.steady()
            val note = Fuel.brimmed(litres.toFloat(), steady, prefs)
            // With the engine off there's no reading, and just after a fill-up it can still be rising. The tank is full either way.
            val full = prefs.fuelFullRaw.toDouble()
            val level = steady?.takeIf { it >= full - 3 } ?: full
            smoother.jumpTo(level); fuelLevel = level; prefs.fuelLastRaw = level.toFloat()
            if (steady == null) prefs.fuelBeforeFillRaw = -1f
            note
        }
        LaunchedEffect(Unit) {
            var ticks = 0
            var jumpedAt = 0L
            while (true) {
                val raw = obd.live.value.fuelPct
                val at = System.currentTimeMillis()
                if (obd.status.value == PlugStatus.CONNECTED && raw != null) {
                    val kmh = obd.live.value.speedKmh ?: gps.kmh.value ?: 0.0
                    val beforeFill = smoother.sample(raw, moving = kmh > 1.0, engineOn = (obd.live.value.rpm ?: 0.0) > 300, atMs = at)
                    fuelLevel = smoother.level
                    if (beforeFill != null) {
                        // The gauge can rise in more than one step: the level before the first is the one that counts.
                        val t = android.os.SystemClock.elapsedRealtime()
                        if (jumpedAt == 0L || t - jumpedAt > 30 * 60_000L || prefs.fuelBeforeFillRaw < 0f) prefs.fuelBeforeFillRaw = beforeFill.toFloat()
                        jumpedAt = t
                        val was = Fuel.calibrated(beforeFill, prefs)
                        val now = Fuel.calibrated(smoother.level, prefs)
                        if (was != null && now != null) TripLog.fillSpotted(was, now)
                    }
                    // Remember the level every so often, so the gauge starts from it next time.
                    if (beforeFill != null || ticks++ % 15 == 0) smoother.level?.let { prefs.fuelLastRaw = it.toFloat() }
                } else smoother.pause(moving = (gps.kmh.value ?: 0.0) > 8.0, atMs = at)
                smoother.takeRemark()?.let { obd.remark(it) }
                delay(1000)
            }
        }

        val dash = run {
            val obdSpeed = if (status == PlugStatus.CONNECTED) live.speedKmh else null
            DashState(
                time = now,
                status = status,
                rpm = if (status == PlugStatus.CONNECTED) live.rpm else null,
                speedKmh = obdSpeed ?: gpsKmh,
                speedFromGps = obdSpeed == null,
                fuelPct = if (status == PlugStatus.CONNECTED) Fuel.calibrated(fuelLevel, prefs) else null,
                coolantC = if (status == PlugStatus.CONNECTED) live.coolantC else null,
                outsideC = if (status == PlugStatus.CONNECTED) live.outsideC else null,
                volts = if (status == PlugStatus.CONNECTED) live.volts else null,
                boostBar = if (status == PlugStatus.CONNECTED) live.boostBar else null,
                gear = if (status == PlugStatus.CONNECTED) live.gear else uk.schofield.carscreen.obd.GearState(),
                light = if (status == PlugStatus.CONNECTED) live.light else null,
                tyres = if (status == PlugStatus.CONNECTED) live.tyres else emptyList(),
                lowTyres = if (status == PlugStatus.CONNECTED) uk.schofield.carscreen.obd.Tyres.low(live.tyres, uk.schofield.carscreen.obd.Tyres.parse(prefs.tyresUsual)) else emptyList(),
            )
        }

        CompositionLocalProvider(LocalPalette provides paletteFor(prefs.colourMode, prefs.look)) {
            BackHandler(enabled = permitted && page != mainPage) {
                page = when (page) {
                    Page.SETTINGS, Page.CAR_CHECK, Page.DRIVING, Page.TRIP_FUEL -> mainPage
                    Page.PAST_TRIPS -> Page.TRIP_FUEL
                    else -> Page.SETTINGS
                }
            }

            val navState by GoogleNav.state.collectAsState()
            val navigating = navTarget != null
            // Which service's controls are popped out, if any. Changing screen closes them.
            var mediaOpen by remember { mutableStateOf<MediaService?>(null) }
            LaunchedEffect(page, navigating) { mediaOpen = null }
            val trips by TripLog.view.collectAsState()
            val parked = (dash.speedKmh ?: 0.0) < 3.0
            var addingFill by remember { mutableStateOf(false) }
            var editingFill by remember { mutableStateOf<Fill?>(null) }
            LaunchedEffect(page) { addingFill = false; editingFill = null }
            BackHandler(enabled = mediaOpen != null) { mediaOpen = null }
            if (!permitted) {
                PermissionScreen { launcher.launch(neededPermissions) }
            } else if (navTarget != null && (page == Page.DRIVING || page == Page.HOME)) {
                MaybePhoto(photo, moving = false) { NavigatingScreen(
                    prefs = prefs,
                    dash = dash,
                    nav = navState,
                    onEnd = { GoogleNav.stop(); navTarget = null },
                    onRetry = { navTarget?.let { startInAppNav(it) } },
                    onGoogleMaps = { navTarget?.let { GoogleNav.stop(); navTarget = null; prefs.saveRoute(it); launchNavigation(it) } },
                    road = road,
                    onMedia = { mediaOpen = it },
                ) }
            } else if (page == Page.HOME) {
                PhotoHomeScreen(
                    prefs = prefs,
                    dash = dash,
                    nightMap = prefs.colourMode == ColourMode.NIGHT,
                    onGoHome = { navigateTo(prefs.homeAddress) },
                    onResume = { navigateTo(it) },
                    onSetHome = { prefs.changeLayout(Layout.MAP_ONLY); page = Page.DRIVING },
                    onDock = { item ->
                        when (item) {
                            DockItem.MAPS -> { prefs.changeLayout(Layout.MAP_ONLY); page = Page.DRIVING }
                            DockItem.GAUGES -> { prefs.changeLayout(Layout.GAUGES_ONLY); page = Page.DRIVING }
                            DockItem.CAR -> page = Page.CAR_CHECK
                            DockItem.RADIO -> mediaOpen = MediaService.RADIO
                            DockItem.SOUNDS -> mediaOpen = MediaService.SOUNDS
                            DockItem.AUDIBLE -> mediaOpen = MediaService.AUDIBLE
                        }
                    },
                    onSettings = { page = Page.SETTINGS },
                )
            } else if (page == Page.CAR_CHECK) {
                CarCheckScreen(prefs = prefs, dash = dash, onBack = { page = mainPage }, onTripFuel = { page = Page.TRIP_FUEL })
            } else MaybePhoto(photo) { when (page) {
                Page.HOME, Page.CAR_CHECK -> {}
                Page.DRIVING -> {
                    DrivingScreen(
                        prefs = prefs,
                        dash = dash,
                        road = road,
                        onGo = { navigateTo(it) },
                        onSettings = { page = Page.SETTINGS },
                        onHome = if (photo) ({ page = Page.HOME }) else null,
                        onMedia = { mediaOpen = it },
                        onTripFuel = { page = Page.TRIP_FUEL },
                    )
                }
                Page.TRIP_FUEL -> TripFuelScreen(
                    v = trips,
                    miles = prefs.unit == SpeedUnit.MPH,
                    parked = parked,
                    onBack = { page = mainPage },
                    onResetTrip = { TripLog.resetTrip() },
                    onAdd = { addingFill = true },
                    onOpenFill = { editingFill = it },
                    onPastTrips = { page = Page.PAST_TRIPS },
                )
                Page.PAST_TRIPS -> uk.schofield.carscreen.ui.PastTripsScreen(trips.trips, prefs.unit == SpeedUnit.MPH, onBack = { page = Page.TRIP_FUEL })
                Page.SETTINGS -> SettingsScreen(
                    prefs = prefs,
                    status = status,
                    fuelSupported = obd.fuelSupported(),
                    fuelRaw = if (status == PlugStatus.CONNECTED) fuelLevel else null,
                    onBrimmed = { brimmed(it) },
                    version = versionName(),
                    onBack = { page = mainPage },
                    onFindPlug = { obd.findPlugs(); page = Page.PLUG_PICKER },
                    onCarScan = { page = Page.CAR_SCAN },
                    onHomeSettings = { openSettings(Settings.ACTION_HOME_SETTINGS) },
                    onBluetoothSettings = { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
                    onCameraAlerts = { page = Page.CAMERA_ALERTS },
                    onBodyTest = { page = Page.BODY_TEST },
                    onCarCheck = { page = Page.CAR_CHECK },
                    onTripFuel = { page = Page.TRIP_FUEL },
                    overlayAllowed = overlayAllowed,
                    onOverlaySettings = { openOverlaySettings() },
                    onMediaAccess = { openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                    customCarPhotos = hasCustomCarPhotos(),
                    onPickCarPhoto = { which ->
                        pickingCarPhoto = which
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onStandardCarPhotos = { clearCarPhotos() },
                    problemReport = problemReport,
                    onPlayStartup = { page = mainPage; startupPending = true },
                    onShareProblem = { shareProblem() },
                    onClearProblem = { Crash.clear(); problemReport = null },
                )
                Page.PLUG_PICKER -> PlugPickerScreen(
                    found = found,
                    scanning = findingPlugs,
                    currentAddress = prefs.plugAddress,
                    onRescan = { obd.findPlugs() },
                    onPick = { d ->
                        obd.stopFindingPlugs()
                        prefs.setPlug(d.address, d.name)
                        obd.stop()
                        obd.start(d.address)
                        page = Page.SETTINGS
                    },
                    onBack = { obd.stopFindingPlugs(); page = Page.SETTINGS },
                )
                Page.CAMERA_ALERTS -> uk.schofield.carscreen.ui.CameraAlertsScreen(onBack = { page = Page.SETTINGS })
                Page.BODY_TEST -> {
                    val body by obd.body.collectAsState()
                    uk.schofield.carscreen.ui.BodyTestScreen(
                        body = body,
                        ready = status == PlugStatus.CONNECTED && parked,
                        onRun = { obd.runBodyTest(it) },
                        onShare = { shareScan() },
                        onBack = { page = Page.SETTINGS },
                    )
                }
                Page.CAR_SCAN -> CarScanScreen(
                    scan = scan,
                    connected = status == PlugStatus.CONNECTED,
                    onRun = { obd.runCarScan() },
                    onShare = { shareScan() },
                    onBack = { page = Page.SETTINGS },
                )
            } }

            val onMain = permitted && (page == Page.HOME || page == Page.DRIVING)
            // Road tax and MOT reminders, one at a time: only when not navigating and not moving.
            val today = java.time.LocalDate.now()
            // The engine light comes first: the red strip shows it at once, and this explains it when stopped.
            LaunchedEffect(dash.status, dash.rpm != null, dash.light) {
                // Give a cleared light a minute of reading the car before forgetting it was seen.
                if (dash.rpm != null && dash.light == null) { delay(60_000); prefs.sawLight(null) }
            }
            // Pumped up again: warn afresh next time.
            LaunchedEffect(dash.tyres, dash.lowTyres) { if (dash.tyres.size == 4 && dash.tyres.none { it == null } && dash.lowTyres.isEmpty() && prefs.tyresSeen != null) prefs.sawTyres(null) }
            val light = dash.light?.takeIf { prefs.lightSeen != it.codes.joinToString(",") }
            if (onMain && !navigating && mediaOpen == null && parked && light != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    uk.schofield.carscreen.ui.EngineLightCard(light) { prefs.sawLight(light.codes.joinToString(",")) }
                }
            } else if (onMain && !navigating && mediaOpen == null && parked && dash.lowTyres.isNotEmpty() && prefs.tyresSeen != dash.lowTyres.joinToString(",")) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    uk.schofield.carscreen.ui.TyreCard(dash.tyres, dash.lowTyres) { prefs.sawTyres(dash.lowTyres.joinToString(",")) }
                }
            } else if (onMain && !navigating && mediaOpen == null && (dash.speedKmh ?: 0.0) < 3.0) {
                Reminder.entries.firstOrNull { it.showNow(prefs, today) }?.let {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ReminderCard(it, prefs, today) }
                }
            }
            // Fill-ups: asked about once when the gauge jumps, or opened from the Trip and fuel page. Only while stopped.
            val asked = trips.pending?.takeIf { onMain && !it.later && !navigating && mediaOpen == null }
            val tank = prefs.tankLitres.toDouble()
            val opened = editingFill
            if (parked && opened != null) {
                androidx.compose.runtime.key(opened) {
                    FillUpDialog(
                        pending = null, editing = opened, tankLitres = tank,
                        onSave = { l, p, b, _, _ -> TripLog.changeFill(opened, l, p, b); editingFill = null },
                        onLater = { editingFill = null },
                        onRemove = { TripLog.removeFill(opened); editingFill = null },
                    )
                }
            } else if (parked && !startupPending && (addingFill || asked != null)) {
                androidx.compose.runtime.key(trips.pending?.at) {
                    FillUpDialog(
                        pending = trips.pending, tankLitres = tank,
                        onSave = { l, p, b, at, km ->
                            // Logged a good while after filling, the car's reading is no longer that of a full tank.
                            if (b && at == null && TripLog.justFilled())
                                android.widget.Toast.makeText(this@MainActivity, brimmed(l), android.widget.Toast.LENGTH_LONG).show()
                            TripLog.addFill(l, p, b, at, km); addingFill = false
                        },
                        onLater = { if (trips.pending != null) TripLog.later(); addingFill = false },
                        onNoFill = { TripLog.noFill(); prefs.fuelBeforeFillRaw = -1f; obd.remark("You said: didn't fill up"); addingFill = false },
                    )
                }
            }
            // Music, radio or Audible controls over the screen. While navigating they sit low on the
            // right, clear of the directions, the route and the camera warning.
            if (onMain) mediaOpen?.let { service ->
                Box(
                    Modifier.fillMaxSize().padding(
                        top = if (navigating) 0.dp else 66.dp,
                        bottom = if (navigating) 16.dp else 0.dp,
                        end = if (!navigating) 0.dp else if (prefs.navFullMap) 104.dp else 16.dp,
                    ),
                    contentAlignment = if (navigating) Alignment.BottomEnd else Alignment.TopCenter,
                ) {
                    MediaPopout(
                        service = service,
                        small = navigating,
                        onClose = { mediaOpen = null },
                        onOpenApp = { service.pkg?.let { openApp(it, service.title) } },
                        onAllow = { openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                        onAppInfo = { openAppInfo() },
                    )
                }
            }

            // Speed camera warning: across the very top, over whichever Car Screen page is showing.
            if (permitted) road.cameraAheadM?.let {
                uk.schofield.carscreen.ui.CameraBanner(
                    it,
                    warnM = road.cameraWarnM,
                    over = road.overNearCamera,
                    limitShown = road.limitMph?.let { l ->
                        if (prefs.unit == SpeedUnit.MPH) l else Math.round(l * 1.609344 / 10).toInt() * 10
                    },
                )
            }

            if (startupPending && permitted && photo) {
                StartupAnimation(clip = uk.schofield.carscreen.ui.startupClip(prefs), onDone = { startupPending = false })
            }
        }
    }

    /** Draws the photo background behind a screen in the photo look; does nothing in the classic look. */
    @Composable
    private fun MaybePhoto(photo: Boolean, moving: Boolean = true, content: @Composable () -> Unit) {
        if (photo) PhotoBackdrop(prefs, dim = 0.35f, moving = moving, content = content) else content()
    }

    /** Shown instead of the normal screens straight after a crash, so the report can always be sent. */
    @Composable
    private fun SafeStartScreen(report: String, onShare: () -> Unit, onClassic: () -> Unit, onContinue: () -> Unit) {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Color(0xFF1A0A04))
                .padding(32.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            androidx.compose.material3.Text("Car Screen closed because of a problem", color = androidx.compose.ui.graphics.Color.White, fontSize = 30.sp)
            androidx.compose.material3.Text(
                "Please tap Share and send the report to yourself by Gmail, so it can be fixed. Then pick how to carry on.",
                color = androidx.compose.ui.graphics.Color(0xFFF1E4DA), fontSize = 18.sp,
            )
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                uk.schofield.carscreen.ui.ActionButton("Share report", primary = true, onClick = onShare)
                uk.schofield.carscreen.ui.ActionButton("Carry on in Classic look", onClick = onClassic)
                uk.schofield.carscreen.ui.ActionButton("Try again as before", onClick = onContinue)
            }
            androidx.compose.material3.Text(
                report.take(4000),
                color = androidx.compose.ui.graphics.Color(0xB3FFFFFF), fontSize = 12.sp,
                modifier = androidx.compose.ui.Modifier.weight(1f)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            )
        }
    }

    private fun shareProblem() {
        val text = Crash.report() ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Car Screen problem report")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Share problem report"))
    }

    private fun openApp(pkg: String, name: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else Toast.makeText(this, "$name isn't installed on this tablet", Toast.LENGTH_LONG).show()
    }

    private fun hasCustomCarPhotos(): Boolean {
        prefs.carPhotosVersion // re-read when photos change
        return carPhotoFile(this, "front").exists() || carPhotoFile(this, "rear").exists()
    }

    /** Copy the chosen picture onto the tablet, shrunk to a sensible size. It never leaves the tablet. */
    private fun saveCarPhoto(which: String, uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1600) sample *= 2
            val bmp = android.graphics.BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return
            carPhotoFile(this, which).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            prefs.carPhotosChanged()
            Toast.makeText(this, "Car photo saved", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't use that photo", Toast.LENGTH_LONG).show()
        }
    }

    private fun clearCarPhotos() {
        listOf("front", "rear", "side", "top").forEach { carPhotoFile(this, it).delete() }
        prefs.carPhotosChanged()
    }

    /** Navigate inside Car Screen with Google's turn-by-turn directions. */
    private fun navigateTo(destination: String) {
        navTarget = destination
        startInAppNav(destination)
    }

    private fun startInAppNav(destination: String) {
        lifecycleScope.launch { GoogleNav.start(this@MainActivity, destination) }
    }

    /** Fallback: open the Google Maps app instead. */
    private fun launchNavigation(destination: String) {
        val uri = Uri.parse("google.navigation:q=" + Uri.encode(destination) + "&mode=d")
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage("com.google.android.apps.maps")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(destination)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Google Maps isn't installed", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) { openSettings(Settings.ACTION_SETTINGS) }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            openSettings(Settings.ACTION_SETTINGS)
        }
    }

    private fun clock(): String = SimpleDateFormat("HH:mm", Locale.UK).format(Date())

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }

    private fun openSettings(action: String) {
        try { startActivity(Intent(action)) } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) {}
        }
    }

    /** Save the car scan as a text file and open the share sheet (email, Drive, etc.). */
    private fun shareScan() {
        val dir = File(cacheDir, "scans").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.UK).format(Date())
        val file = File(dir, "car-scan-$stamp.txt")
        file.writeText(obd.carScanReport() + "\n\nConnection diary\n" + obd.connectionLog())
        val uri = FileProvider.getUriForFile(this, "uk.schofield.carscreen.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Car scan $stamp")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Share car scan"))
    }
}
