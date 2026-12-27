package uk.schofield.carscreen.trip

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import uk.schofield.carscreen.CarLink
import uk.schofield.carscreen.Fuel
import uk.schofield.carscreen.Prefs
import uk.schofield.carscreen.drive.Drive
import uk.schofield.carscreen.obd.PlugStatus

/** Feeds the car's readings to the [TripRecorder] and keeps the trips and fuel log. Stored on the tablet only. */
object TripLog {
    private var sp: SharedPreferences? = null
    private var prefs: Prefs? = null
    private val recorder = TripRecorder()
    private val _view = MutableStateFlow(recorder.view(null, 56.0))
    val view: StateFlow<TripView> = _view

    fun load(context: Context) {
        if (sp != null) return
        prefs = CarLink.prefs(context)
        val s = context.applicationContext.getSharedPreferences("trip_log", Context.MODE_PRIVATE)
        sp = s
        s.getString("state", null)?.let { text -> try { recorder.state = TripStore.read(text) } catch (_: Exception) {} }
        refresh()
    }

    /** Once a second for as long as the driving service runs, including while Google Maps is in front. */
    fun run(context: Context, scope: CoroutineScope) {
        load(context)
        scope.launch {
            val obd = CarLink.obd(context)
            var last = SystemClock.elapsedRealtime()
            var n = 0
            while (true) {
                delay(1000)
                val t = SystemClock.elapsedRealtime()
                val live = obd.live.value
                val changed = recorder.tick(System.currentTimeMillis(), (t - last) / 1000.0, Reading(
                    connected = obd.status.value == PlugStatus.CONNECTED,
                    rpm = live.rpm, obdKmh = live.speedKmh, gpsKmh = Drive.speedKmh.value,
                    airGps = live.airGps, loadPct = live.loadPct,
                    counterKm = live.distanceKm, hasCounter = obd.distanceSupported(),
                ))
                last = t
                if (changed || (n++ % 15 == 0 && recorder.state.trip != null)) save()
                refresh()
            }
        }
    }

    private fun level(): Double? = prefs?.let { p -> Fuel.calibrated(p.fuelLastRaw.takeIf { it >= 0f }?.toDouble(), p) }
    private fun tank(): Double = prefs?.tankLitres?.toDouble() ?: 56.0

    private fun refresh() { _view.value = recorder.view(level(), tank()) }
    private fun save() { sp?.edit()?.putString("state", TripStore.write(recorder.state))?.apply() }
    private fun change(what: TripRecorder.() -> Unit) { recorder.what(); save(); refresh() }

    fun fillSpotted(beforePct: Double, afterPct: Double) = change { fillSpotted(System.currentTimeMillis(), beforePct, afterPct) }
    /** Whether the fill-up being logged was within the last few miles. One the gauge didn't spot counts as now. */
    fun justFilled(): Boolean = recorder.justFilled()
    fun later() = change { later() }
    fun noFill() = change { noFill() }
    fun resetTrip() = change { finishTrip() }
    fun addFill(litres: Double, price: Double, brim: Boolean, at: Long?, counterThen: Double?) =
        change { addFill(System.currentTimeMillis(), litres, price, brim, level(), tank(), at, counterThen) }
    fun changeFill(old: Fill, litres: Double, price: Double, brim: Boolean) = change { changeFill(old, litres, price, brim) }
    fun removeFill(f: Fill) = change { removeFill(f) }
}

/** Saves and loads a [TripState] as text. */
internal object TripStore {
    private fun JSONObject.dbl(k: String): Double? = if (has(k)) getDouble(k) else null
    private fun <T> JSONArray.map(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }

    // "fixed" replaces the old "litres", which was saved before the engine estimate was checked against real
    // fuel. Leaving the old one unread means those trips are worked out again.
    // JSONObject.put leaves a key out when the value is null.
    private fun trip(t: Trip) = JSONObject().put("start", t.startAt).put("last", t.lastActive).put("km", t.km)
        .put("mKm", t.modelKm).put("mL", t.modelL).put("fixed", t.litres as Any?).put("price", t.price as Any?)
    private fun trip(o: JSONObject) = Trip(o.getLong("start"), o.getLong("last"), o.getDouble("km"), o.getDouble("mKm"), o.getDouble("mL"), o.dbl("fixed"), o.dbl("price"))

    private fun fill(f: Fill) = JSONObject().put("at", f.at).put("litres", f.litres).put("price", f.price).put("brim", f.brim)
        .put("level", f.levelPct as Any?).put("odo", f.odoKm as Any?).put("mKm", f.modelKm).put("mL", f.modelL)
    private fun fill(o: JSONObject) = Fill(o.getLong("at"), o.getDouble("litres"), o.getDouble("price"), o.getBoolean("brim"), o.dbl("level"), o.dbl("odo"), o.getDouble("mKm"), o.getDouble("mL"))

    fun write(s: TripState): String = JSONObject().apply {
        put("odo", s.totals.odoKm as Any?); put("counter", s.totals.counterKm as Any?)
        put("joined", true) // trips with breaks of up to an hour are already one
        put("mKm", s.totals.modelKm); put("mL", s.totals.modelL)
        put("fills", JSONArray(s.fills.map(::fill)))
        put("past", JSONArray(s.past.map(::trip)))
        s.trip?.let { put("trip", trip(it)) }
        s.pending?.let { p ->
            put("pending", JSONObject().put("at", p.at).put("before", p.beforePct).put("after", p.afterPct)
                .put("odo", p.odoKm as Any?).put("mKm", p.modelKm).put("mL", p.modelL).put("later", p.later))
        }
    }.toString()

    fun read(text: String): TripState {
        val o = JSONObject(text)
        val s = TripState(
            Totals(o.dbl("odo"), o.dbl("counter"), o.getDouble("mKm"), o.getDouble("mL")),
            o.getJSONArray("fills").map(::fill),
            o.optJSONObject("trip")?.let(::trip),
            o.getJSONArray("past").map(::trip),
            o.optJSONObject("pending")?.let { p ->
                PendingFill(p.getLong("at"), p.getDouble("before"), p.getDouble("after"), p.dbl("odo"), p.getDouble("mKm"), p.getDouble("mL"), p.getBoolean("later"))
            },
        )
        return if (o.has("joined")) s else TripRecorder.joinBreaks(s)
    }
}
