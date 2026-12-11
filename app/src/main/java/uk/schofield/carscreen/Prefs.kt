package uk.schofield.carscreen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Layout { MAP_ONLY, MAP_GAUGES, GAUGES_ONLY }
enum class GaugeStyle { CLASSIC, DIGITAL }
enum class SpeedUnit { MPH, KMH }
enum class ColourMode { DAY, NIGHT }

/** Settings that are remembered between trips. Stored on the tablet only. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("car_screen", Context.MODE_PRIVATE)

    var layout by mutableStateOf(enumOr(sp.getString("layout", null), Layout.MAP_GAUGES))
        private set
    var gaugeStyle by mutableStateOf(enumOr(sp.getString("gaugeStyle", null), GaugeStyle.CLASSIC))
        private set
    var unit by mutableStateOf(enumOr(sp.getString("unit", null), SpeedUnit.MPH))
        private set
    var colourMode by mutableStateOf(enumOr(sp.getString("colourMode", null), ColourMode.DAY))
        private set
    var plugAddress by mutableStateOf(sp.getString("plugAddress", null))
        private set
    var plugName by mutableStateOf(sp.getString("plugName", null))
        private set
    var navFullMap by mutableStateOf(sp.getBoolean("navFullMap", false))
        private set
    fun changeNavFullMap(v: Boolean) { navFullMap = v; sp.edit().putBoolean("navFullMap", v).apply() }
    var homeAddress by mutableStateOf(sp.getString("homeAddress", "") ?: "")
        private set
    var workAddress by mutableStateOf(sp.getString("workAddress", "") ?: "")
        private set
    var overlayAsked: Boolean
        get() = sp.getBoolean("overlayAsked", false)
        set(v) { sp.edit().putBoolean("overlayAsked", v).apply() }

    fun changeLayout(v: Layout) { layout = v; sp.edit().putString("layout", v.name).apply() }
    fun changeGaugeStyle(v: GaugeStyle) { gaugeStyle = v; sp.edit().putString("gaugeStyle", v.name).apply() }
    fun changeUnit(v: SpeedUnit) { unit = v; sp.edit().putString("unit", v.name).apply() }
    fun changeColourMode(v: ColourMode) { colourMode = v; sp.edit().putString("colourMode", v.name).apply() }
    fun changeHome(v: String) { homeAddress = v; sp.edit().putString("homeAddress", v).apply() }
    fun changeWork(v: String) { workAddress = v; sp.edit().putString("workAddress", v).apply() }
    fun setPlug(address: String?, name: String?) {
        plugAddress = address
        plugName = name
        sp.edit().putString("plugAddress", address).putString("plugName", name).apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        try { if (name == null) fallback else enumValueOf<T>(name) } catch (e: IllegalArgumentException) { fallback }
}
