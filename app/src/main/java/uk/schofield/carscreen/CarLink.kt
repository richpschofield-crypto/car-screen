package uk.schofield.carscreen

import android.content.Context
import uk.schofield.carscreen.obd.ObdManager

/**
 * One OBD connection, GPS reader and set of settings for the whole app, shared by the full screen
 * and the split-screen view so they never fight over the Bluetooth plug.
 */
object CarLink {
    private var obd: ObdManager? = null
    private var gps: GpsSpeed? = null
    private var prefs: Prefs? = null
    private var started = false

    fun obd(context: Context): ObdManager = obd ?: ObdManager(context.applicationContext).also { obd = it }
    fun gps(context: Context): GpsSpeed = gps ?: GpsSpeed(context.applicationContext).also { gps = it }
    fun prefs(context: Context): Prefs = prefs ?: Prefs(context.applicationContext).also { prefs = it }

    /** Start the plug and GPS once; later calls do nothing. */
    fun startOnce(context: Context) {
        if (started) return
        started = true
        gps(context).start()
        obd(context).start(prefs(context).plugAddress)
    }
}
