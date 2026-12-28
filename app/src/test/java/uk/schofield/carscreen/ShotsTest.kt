package uk.schofield.carscreen
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import uk.schofield.carscreen.drive.RoadState
import uk.schofield.carscreen.obd.*
import uk.schofield.carscreen.ui.*
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1006dp-h600dp-land-213dpi", application = android.app.Application::class)
class ShotsTest {
    @get:Rule val c = createComposeRule()
    private fun prefs() = Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).apply { changeMovingBackground(false) }
    private val d = DashState("08:00", PlugStatus.CONNECTED, 2400.0, 62.0, false, 49.0, 85.0, 13.0, 14.1, 0.4, GearState(3, 1), null)
    private val lit = d.copy(gear = GearState(4), light = EngineLight(listOf("P0401", "P2463")))
    private fun shot(name: String, p: Prefs, body: @Composable () -> Unit) {
        c.setContent { CompositionLocalProvider(LocalPalette provides paletteFor(p.colourMode, p.look)) { body() } }
        c.onRoot().captureRoboImage("shots/$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
    }
    @Test fun home() { val p = prefs(); p.changeLook(Look.PHOTO); shot("home", p) { PhotoHomeScreen(p, d, false, {}, {}, {}, {}) } }
    @Test fun gauges() { val p = prefs(); p.changeLook(Look.RACING); p.changeLayout(Layout.GAUGES_ONLY); shot("gauges", p) { DrivingScreen(p, d, RoadState(), {}, {}) } }
    @Test fun mapgauges() { val p = prefs(); p.changeLayout(Layout.MAP_GAUGES); shot("mapgauges", p) { DrivingScreen(p, lit, RoadState(), {}, {}) } }
    @Test fun maponly() { val p = prefs(); p.changeLayout(Layout.MAP_ONLY); shot("maponly", p) { DrivingScreen(p, d, RoadState(), {}, {}) } }
    @Test fun digital() { val p = prefs(); p.changeGaugeStyle(GaugeStyle.DIGITAL); p.changeLayout(Layout.MAP_GAUGES); shot("digital", p) { DrivingScreen(p, d, RoadState(), {}, {}) } }
    @Test fun nav() { val p = prefs(); shot("nav", p) { NavigatingScreen(p, d, uk.schofield.carscreen.nav.NavState(), {}, {}, {}) } }
    @Test fun navfull() { val p = prefs(); p.changeNavFullMap(true); shot("navfull", p) { NavigatingScreen(p, d, uk.schofield.carscreen.nav.NavState(), {}, {}, {}) } }
    @Test fun check() { val p = prefs(); p.changeLook(Look.PHOTO); shot("check", p) { CarCheckScreen(p, lit, {}) } }
    @Test fun card() { val p = prefs(); shot("card", p) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EngineLightCard(lit.light!!) {} } } }
    @Test fun body() { val p = prefs(); shot("body", p) { BodyTestScreen(BodyState(progress = "Finished", tyres = listOf(228.0, 226.0, 219.0, null),
        runs = listOf(BodyRun(CarSetting.NORMAL, "10:02", mapOf(1 to "00", 2 to "05")), BodyRun(CarSetting.DOOR, "10:04", mapOf(1 to "01")))), true, {}, {}, {}) } }
}
