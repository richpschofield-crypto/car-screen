package uk.schofield.carscreen.trip

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import uk.schofield.carscreen.*
import uk.schofield.carscreen.drive.RoadState
import uk.schofield.carscreen.media.MediaService
import uk.schofield.carscreen.obd.PlugStatus
import uk.schofield.carscreen.ui.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1006dp-h600dp-land-213dpi", application = android.app.Application::class)
class ShotsTest {
    @get:Rule val c = createComposeRule()
    private val opts = RoborazziOptions(taskType = RoborazziTaskType.Record)
    private fun prefs() = Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).apply { changeMovingBackground(false); changeHome("1 A Street"); changeWork("2 B Street") }
    private val d = DashState("08:00", PlugStatus.CONNECTED, 800.0, 0.0, false, 49.0, 85.0, 13.0, 14.8, 0.1)
    private fun shot(name: String, p: Prefs, body: @Composable () -> Unit) {
        c.setContent { CompositionLocalProvider(LocalPalette provides paletteFor(p.colourMode, p.look)) { body() } }
        c.onRoot().captureRoboImage("shots/$name.png", opts)
    }
    @Test fun home() { val p = prefs(); p.changeLook(Look.PHOTO); p.saveRoute("Bath Christmas Market, Bath BA1 1LT"); shot("home", p) { PhotoHomeScreen(p, d, false, {}, {}, {}, {}) } }
    @Test fun map() { val p = prefs(); p.changeLayout(Layout.MAP_GAUGES); p.saveRoute("Bath")
        var went: String? = null
        shot("map", p) { DrivingScreen(p, d, RoadState(limitMph = 30), { went = it }, {}) }
        c.onNodeWithText("Resume: Bath").performClick(); Assert.assertEquals("Bath", went)
        c.onNodeWithText("Resume: Bath").performTouchInput { longClick() }
        c.onNodeWithText("Resume: Bath").assertDoesNotExist(); Assert.assertNull(p.routeTo)
    }
    @Test fun mapRacing() { val p = prefs(); p.changeLook(Look.RACING); p.changeLayout(Layout.MAP_ONLY); p.saveRoute("1 A Street"); shot("racing", p) { DrivingScreen(p, d, RoadState(), {}, {}) } }
    @Test fun survivesRestart() { prefs().saveRoute("Bath"); Assert.assertEquals("Bath", Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).routeTo) }
    @Test fun pop() { val p = prefs(); uk.schofield.carscreen.media.Media.access.let { f -> (f as kotlinx.coroutines.flow.MutableStateFlow).value = true }
        shot("pop", p) { Column { MediaPopout(MediaService.SOUNDS, false, {}, {}, {}, {}); MediaPopout(MediaService.SOUNDS, true, {}, {}, {}, {}) } } }
}
