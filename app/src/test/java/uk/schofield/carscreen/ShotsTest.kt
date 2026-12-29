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
import uk.schofield.carscreen.obd.*
import uk.schofield.carscreen.ui.*
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1006dp-h600dp-land-213dpi", application = android.app.Application::class)
class ShotsTest {
    @get:Rule val c = createComposeRule()
    private fun prefs() = Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).apply { changeMovingBackground(false); changeLook(Look.PHOTO) }
    private val d = DashState("08:00", PlugStatus.CONNECTED, 2400.0, 62.0, false, 49.0, 85.0, 13.0, 14.1, 0.4, GearState(3, 1), null, listOf(264.0, 269.5, 269.5, 269.5))
    private val low = d.copy(tyres = listOf(264.0, 269.5, 195.0, 269.5), lowTyres = listOf(2))
    private fun shot(name: String, body: @Composable (Prefs) -> Unit) { val p = prefs()
        c.setContent { CompositionLocalProvider(LocalPalette provides paletteFor(p.colourMode, p.look)) { body(p) } }
        c.onRoot().captureRoboImage("shots/$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
    }
    @Test fun ok() = shot("ok") { CarCheckScreen(it, d, {}) }
    @Test fun low() = shot("low") { CarCheckScreen(it, low, {}) }
    @Test fun card() = shot("card") { Box(Modifier.fillMaxSize()) { CarAlertStrip(low); Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TyreCard(low.tyres, low.lowTyres) {} } } }
}
