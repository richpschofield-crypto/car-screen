package uk.schofield.carscreen.obd

import java.util.Locale

/** Standard OBD-II mode 01 readings, with how to turn the raw bytes into a value. */
data class PidInfo(val name: String, val unit: String, val decode: (IntArray) -> Double?)

object Pids {
    const val RPM = 0x0C
    const val SPEED = 0x0D
    const val FUEL_LEVEL = 0x2F

    private fun a(b: IntArray) = b.getOrNull(0)?.toDouble()
    private fun ab(b: IntArray): Double? {
        if (b.size < 2) return null
        return (b[0] * 256 + b[1]).toDouble()
    }

    val table: Map<Int, PidInfo> = mapOf(
        0x04 to PidInfo("Engine load", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x05 to PidInfo("Coolant temperature", "°C") { b -> a(b)?.let { it - 40 } },
        0x0B to PidInfo("Intake manifold pressure (boost)", "kPa") { b -> a(b) },
        0x0C to PidInfo("Engine speed (revs)", "rpm") { b -> ab(b)?.let { it / 4 } },
        0x0D to PidInfo("Vehicle speed", "km/h") { b -> a(b) },
        0x0F to PidInfo("Intake air temperature", "°C") { b -> a(b)?.let { it - 40 } },
        0x10 to PidInfo("Air flow rate (MAF)", "g/s") { b -> ab(b)?.let { it / 100 } },
        0x11 to PidInfo("Throttle position", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x1F to PidInfo("Time since engine start", "s") { b -> ab(b) },
        0x21 to PidInfo("Distance with warning light on", "km") { b -> ab(b) },
        0x23 to PidInfo("Fuel rail pressure", "kPa") { b -> ab(b)?.let { it * 10 } },
        0x2C to PidInfo("Commanded EGR", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x2D to PidInfo("EGR error", "%") { b -> a(b)?.let { it * 100 / 128 - 100 } },
        0x2F to PidInfo("Fuel tank level", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x30 to PidInfo("Warm-ups since codes cleared", "") { b -> a(b) },
        0x31 to PidInfo("Distance since codes cleared", "km") { b -> ab(b) },
        0x33 to PidInfo("Barometric pressure", "kPa") { b -> a(b) },
        0x42 to PidInfo("Control module voltage", "V") { b -> ab(b)?.let { it / 1000 } },
        0x43 to PidInfo("Absolute load", "%") { b -> ab(b)?.let { it * 100 / 255 } },
        0x45 to PidInfo("Relative throttle position", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x46 to PidInfo("Outside air temperature", "°C") { b -> a(b)?.let { it - 40 } },
        0x49 to PidInfo("Accelerator pedal position D", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x4A to PidInfo("Accelerator pedal position E", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x4C to PidInfo("Commanded throttle", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x4D to PidInfo("Time run with warning light on", "min") { b -> ab(b) },
        0x4E to PidInfo("Time since codes cleared", "min") { b -> ab(b) },
        0x51 to PidInfo("Fuel type", "code") { b -> a(b) },
        0x5C to PidInfo("Engine oil temperature", "°C") { b -> a(b)?.let { it - 40 } },
        0x5E to PidInfo("Engine fuel rate", "L/h") { b -> ab(b)?.let { it / 20 } },
        0x62 to PidInfo("Actual engine torque", "%") { b -> a(b)?.let { it - 125 } },
        0x63 to PidInfo("Engine reference torque", "Nm") { b -> ab(b) },
        0x7C to PidInfo("DPF temperature", "°C") { b -> ab(b)?.let { it / 10 - 40 } },
        0xA6 to PidInfo("Odometer", "km") { b ->
            if (b.size < 4) null else ((b[0].toLong() shl 24) + (b[1] shl 16) + (b[2] shl 8) + b[3]).toDouble() / 10
        },
    )

    fun describe(pid: Int): String = table[pid]?.name ?: "Reading 01%02X".format(Locale.UK, pid)

    /** Bytes expected after "41xx" for a PID, so we don't read past the answer. */
    fun byteCount(pid: Int): Int = when (pid) {
        0x0C, 0x10, 0x1F, 0x21, 0x23, 0x31, 0x42, 0x43, 0x4D, 0x4E, 0x5E, 0x63, 0x7C -> 2
        0xA6 -> 4
        0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0, 0x01, 0x41 -> 4
        else -> 1
    }
}
