package uk.schofield.carscreen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Layout { MAP_ONLY, MAP_GAUGES, GAUGES_ONLY }
enum class GaugeStyle { CLASSIC, DIGITAL }
enum class SpeedUnit { MPH, KMH }
enum class ColourMode { DAY, NIGHT }
enum class Look { CLASSIC, PHOTO, RACING }
enum class Season { AUTO, EVERYDAY, SUMMER }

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
    var look by mutableStateOf(enumOr(sp.getString("look", null), Look.CLASSIC))
        private set
    var season by mutableStateOf(enumOr(sp.getString("season", null), Season.AUTO))
        private set
    var startupAnimation by mutableStateOf(sp.getBoolean("startupAnimation", true))
        private set
    /** Bumped when the car photos change, so screens reload them. */
    var carPhotosVersion by mutableStateOf(sp.getInt("carPhotosVersion", 0))
        private set
    fun changeLook(v: Look) { look = v; sp.edit().putString("look", v.name).apply() }
    fun changeSeason(v: Season) { season = v; sp.edit().putString("season", v.name).apply() }
    var movingBackground by mutableStateOf(sp.getBoolean("movingBackground", true))
    fun changeMovingBackground(v: Boolean) { movingBackground = v; sp.edit().putBoolean("movingBackground", v).apply() }
    fun changeStartupAnimation(v: Boolean) { startupAnimation = v; sp.edit().putBoolean("startupAnimation", v).apply() }
    fun carPhotosChanged() { carPhotosVersion += 1; sp.edit().putInt("carPhotosVersion", carPhotosVersion).apply() }
    /** When the screen was last left, to decide whether the start-up animation plays again. */
    var lastLeftAt: Long
        get() = sp.getLong("lastLeftAt", 0L)
        set(v) { sp.edit().putLong("lastLeftAt", v).apply() }
    var overlayAsked: Boolean
        get() = sp.getBoolean("overlayAsked", false)
        set(v) { sp.edit().putBoolean("overlayAsked", v).apply() }

    /**
     * Fuel calibration. The Astra's fuel reading doesn't use the full 0–100%: brimmed it
     * reports about 76%, and nearly empty about 10%. These are the car's readings that mean
     * empty and full; the gauges show the level stretched between them.
     */
    var fuelEmptyRaw by mutableStateOf(sp.getFloat("fuelEmptyRaw", Fuel.START_EMPTY))
        private set
    var fuelFullRaw by mutableStateOf(sp.getFloat("fuelFullRaw", Fuel.START_FULL))
        private set
    var tankLitres by mutableStateOf(sp.getFloat("tankLitres", 56f))
        private set
    /** How many brim fills have refined the calibration (the first one counts fully, later ones are averaged in). */
    var fuelFills by mutableStateOf(sp.getInt("fuelFills", 0))
        private set
    fun changeFuelCalibration(empty: Float, full: Float, fills: Int) {
        fuelEmptyRaw = empty; fuelFullRaw = full; fuelFills = fills
        sp.edit().putFloat("fuelEmptyRaw", empty).putFloat("fuelFullRaw", full).putInt("fuelFills", fills).apply()
    }
    init {
        // Older versions could save a wrong calibration from a bad reading. Put that right by itself.
        if (!Fuel.sensible(Fuel.Scale(fuelEmptyRaw, fuelFullRaw))) Fuel.reset(this)
    }
    /** The car's last fuel reading, and the reading just before the last fill-up (-1 if not known). */
    var fuelLastRaw: Float
        get() = sp.getFloat("fuelLastRaw", -1f)
        set(v) { sp.edit().putFloat("fuelLastRaw", v).apply() }
    var fuelBeforeFillRaw: Float
        get() = sp.getFloat("fuelBeforeFillRaw", -1f)
        set(v) { sp.edit().putFloat("fuelBeforeFillRaw", v).apply() }

    /** The fault codes on the last engine light warning that was read and closed. */
    var lightSeen by mutableStateOf(sp.getString("lightSeen", null))
        private set
    fun sawLight(codes: String?) { lightSeen = codes; sp.edit().putString("lightSeen", codes).apply() }

    /** The tyre pressures you've said are right (kPa), and the low tyres last warned about. */
    var tyresUsual by mutableStateOf(sp.getString("tyresUsual", null))
        private set
    var tyresSeen by mutableStateOf(sp.getString("tyresSeen", null))
        private set
    fun changeTyresUsual(v: List<Double>) { tyresUsual = v.joinToString(","); sp.edit().putString("tyresUsual", tyresUsual).apply() }
    fun sawTyres(low: String?) { tyresSeen = low; sp.edit().putString("tyresSeen", low).apply() }

    /** When the road tax is due (yyyy-mm-dd), and the day the reminder was last put off. */
    var taxDue by mutableStateOf(sp.getString("taxDue", null))
        private set
    var taxSnoozed by mutableStateOf(sp.getString("taxSnoozed", null))
        private set
    fun changeTaxDue(v: String?) { taxDue = v; sp.edit().putString("taxDue", v).apply() }
    fun snoozeTax(day: String) { taxSnoozed = day; sp.edit().putString("taxSnoozed", day).apply() }

    /** The same for the MOT. */
    var motDue by mutableStateOf(sp.getString("motDue", null))
        private set
    var motSnoozed by mutableStateOf(sp.getString("motSnoozed", null))
        private set
    fun changeMotDue(v: String?) { motDue = v; sp.edit().putString("motDue", v).apply() }
    fun snoozeMot(day: String) { motSnoozed = day; sp.edit().putString("motSnoozed", day).apply() }

    fun changeLayout(v: Layout) { layout = v; sp.edit().putString("layout", v.name).apply() }
    fun changeGaugeStyle(v: GaugeStyle) { gaugeStyle = v; sp.edit().putString("gaugeStyle", v.name).apply() }
    fun changeUnit(v: SpeedUnit) { unit = v; sp.edit().putString("unit", v.name).apply() }
    fun changeColourMode(v: ColourMode) { colourMode = v; sp.edit().putString("colourMode", v.name).apply() }
    fun changeHome(v: String) { homeAddress = v; sp.edit().putString("homeAddress", v).apply() }
    fun changeWork(v: String) { workAddress = v; sp.edit().putString("workAddress", v).apply() }
    /** Where the last route was going, and when it was last under way. Cleared on arrival. Kept on this tablet only. */
    var routeTo by mutableStateOf(sp.getString("routeTo", null))
        private set
    var routeAt by mutableStateOf(sp.getLong("routeAt", 0L))
        private set
    fun saveRoute(to: String, at: Long = System.currentTimeMillis()) {
        routeTo = to; routeAt = at
        sp.edit().putString("routeTo", to).putLong("routeAt", at).apply()
    }
    fun clearRoute() { routeTo = null; sp.edit().remove("routeTo").remove("routeAt").apply() }

    fun setPlug(address: String?, name: String?) {
        plugAddress = address
        plugName = name
        sp.edit().putString("plugAddress", address).putString("plugName", name).apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        try { if (name == null) fallback else enumValueOf<T>(name) } catch (e: IllegalArgumentException) { fallback }
}
