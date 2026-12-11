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
import uk.schofield.carscreen.drive.Drive
import uk.schofield.carscreen.drive.RoadInfo
import uk.schofield.carscreen.nav.GoogleNav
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Page { DRIVING, SETTINGS, PLUG_PICKER, CAR_SCAN }

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var obd: ObdManager
    private lateinit var gps: GpsSpeed
    private var started = false
    private var overlayAllowed by mutableStateOf(false)
    /** Where Google navigation inside Car Screen is taking us, if anywhere. */
    private var navTarget by mutableStateOf<String?>(null)

    private val neededPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPermissions() = neededPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Keep the screen on while the tablet is charging (i.e. the car is running). */
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = CarLink.prefs(this)
        obd = CarLink.obd(this)
        gps = CarLink.gps(this)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent { App() }
    }

    override fun onStart() {
        super.onStart()
        Drive.screenStarted()
        ContextCompat.registerReceiver(this, powerReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (hasPermissions()) startServices()
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed = Settings.canDrawOverlays(this)
    }

    override fun onStop() {
        super.onStop()
        Drive.screenStopped()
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
        var page by remember { mutableStateOf(Page.DRIVING) }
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

        CompositionLocalProvider(LocalPalette provides paletteFor(prefs.colourMode)) {
            BackHandler(enabled = permitted && page != Page.DRIVING) {
                page = if (page == Page.SETTINGS) Page.DRIVING else Page.SETTINGS
            }

            val navState by GoogleNav.state.collectAsState()
            if (!permitted) {
                PermissionScreen { launcher.launch(neededPermissions) }
            } else if (navTarget != null && page == Page.DRIVING) {
                val obdSpeed = if (status == PlugStatus.CONNECTED) live.speedKmh else null
                NavigatingScreen(
                    prefs = prefs,
                    dash = DashState(
                        time = now,
                        status = status,
                        rpm = if (status == PlugStatus.CONNECTED) live.rpm else null,
                        speedKmh = obdSpeed ?: gpsKmh,
                        speedFromGps = obdSpeed == null,
                        fuelPct = if (status == PlugStatus.CONNECTED) live.fuelPct else null,
                    ),
                    nav = navState,
                    onEnd = { GoogleNav.stop(); navTarget = null },
                    onRetry = { navTarget?.let { startInAppNav(it) } },
                    onGoogleMaps = { navTarget?.let { GoogleNav.stop(); navTarget = null; launchNavigation(it) } },
                )
            } else when (page) {
                Page.DRIVING -> {
                    val obdSpeed = if (status == PlugStatus.CONNECTED) live.speedKmh else null
                    DrivingScreen(
                        prefs = prefs,
                        dash = DashState(
                            time = now,
                            status = status,
                            rpm = if (status == PlugStatus.CONNECTED) live.rpm else null,
                            speedKmh = obdSpeed ?: gpsKmh,
                            speedFromGps = obdSpeed == null,
                            fuelPct = if (status == PlugStatus.CONNECTED) live.fuelPct else null,
                        ),
                        road = road,
                        onGo = { navigateTo(it) },
                        onSettings = { page = Page.SETTINGS },
                    )
                }
                Page.SETTINGS -> SettingsScreen(
                    prefs = prefs,
                    status = status,
                    fuelSupported = obd.fuelSupported(),
                    version = versionName(),
                    onBack = { page = Page.DRIVING },
                    onFindPlug = { obd.findPlugs(); page = Page.PLUG_PICKER },
                    onCarScan = { page = Page.CAR_SCAN },
                    onHomeSettings = { openSettings(Settings.ACTION_HOME_SETTINGS) },
                    onBluetoothSettings = { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
                    overlayAllowed = overlayAllowed,
                    onOverlaySettings = { openOverlaySettings() },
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
                Page.CAR_SCAN -> CarScanScreen(
                    scan = scan,
                    connected = status == PlugStatus.CONNECTED,
                    onRun = { obd.runCarScan() },
                    onShare = { shareScan() },
                    onBack = { page = Page.SETTINGS },
                )
            }
        }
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
        file.writeText(obd.carScanReport())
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
