package uk.schofield.carscreen.obd

import java.util.Locale

/** Standard OBD-II mode 01 readings, with how to turn the raw bytes into a value. */
data class PidInfo(val name: String, val unit: String, val decode: (IntArray) -> Double?)

object Pids {
    const val RPM = 0x0C
    const val SPEED = 0x0D
    const val FUEL_LEVEL = 0x2F
    const val MAP_SCALE = 0x4F

    /**
     * Top of the manifold pressure range in kPa, from reading 014F (byte D x 10).
     * When the car gives one, reading 010B is a fraction of it (raw x max / 255)
     * rather than plain kPa. The Astra reports 300 kPa.
     */
    @Volatile var mapMaxKpa: Int? = null
    const val COOLANT = 0x05
    const val LOAD = 0x04
    const val AIR = 0x10
    const val DISTANCE = 0x31
    const val MAP = 0x0B
    const val BARO = 0x33
    const val VOLTS = 0x42
    const val OUTSIDE = 0x46

    private fun a(b: IntArray) = b.getOrNull(0)?.toDouble()
    private fun ab(b: IntArray): Double? {
        if (b.size < 2) return null
        return (b[0] * 256 + b[1]).toDouble()
    }

    val table: Map<Int, PidInfo> = mapOf(
        0x04 to PidInfo("Engine load", "%") { b -> a(b)?.let { it * 100 / 255 } },
        0x05 to PidInfo("Coolant temperature", "°C") { b -> a(b)?.let { it - 40 } },
        0x0B to PidInfo("Intake manifold pressure (boost)", "kPa") { b ->
            a(b)?.let { raw -> mapMaxKpa?.let { max -> raw * max / 255 } ?: raw }
        },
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

    /** Readings that are several values in one, shown as text in the car scan. */
    private val textNames: Map<Int, String> = mapOf(
        0x01 to "Warning light and checks",
        0x02 to "Code that froze the data",
        0x13 to "Oxygen sensors fitted",
        0x1C to "OBD standard",
        0x41 to "Checks this drive",
        0x4F to "Sensor ranges (boost scale)",
        0x68 to "Intake air temperature sensors",
        0x6A to "Diesel intake throttle",
        0x7F to "Engine run time",
    )

    fun describe(pid: Int): String =
        table[pid]?.name ?: textNames[pid] ?: "Reading 01%02X".format(Locale.UK, pid)

    /** Bytes expected after "41xx" for a PID, so we don't read past the answer. */
    fun byteCount(pid: Int): Int = when (pid) {
        0x0C, 0x10, 0x1F, 0x21, 0x23, 0x31, 0x42, 0x43, 0x4D, 0x4E, 0x5E, 0x63, 0x7C, 0x02 -> 2
        0x6A -> 5
        0x7F -> 13
        0x68 -> 7
        0xA6, 0x4F -> 4
        0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0, 0x01, 0x41 -> 4
        else -> 1
    }

    // Readiness checks, bit by bit, in byte C (supported) and byte D (not finished yet).
    private val dieselChecks = mapOf(0 to "catalyst", 1 to "NOx/SCR", 3 to "boost", 5 to "exhaust sensor", 6 to "DPF", 7 to "EGR")
    private val petrolChecks = mapOf(0 to "catalyst", 1 to "heated catalyst", 2 to "evap", 3 to "secondary air", 5 to "oxygen sensor", 6 to "oxygen heater", 7 to "EGR")
    private val baseChecks = mapOf(0 to "misfire", 1 to "fuel system", 2 to "components")

    private fun readiness(b: IntArray, sinceCleared: Boolean): String? {
        if (b.size < 4) return null
        val names = if (b[1] and 0x08 != 0) dieselChecks else petrolChecks
        val notDone = mutableListOf<String>()
        for ((bit, name) in baseChecks) if (b[1] and (1 shl bit) != 0 && b[1] and (0x10 shl bit) != 0) notDone.add(name)
        for ((bit, name) in names) if (b[2] and (1 shl bit) != 0 && b[3] and (1 shl bit) != 0) notDone.add(name)
        val checks = if (notDone.isEmpty()) "all checks done" else "still running: " + notDone.joinToString(", ")
        if (!sinceCleared) return checks.replaceFirstChar { it.uppercase() }
        val light = if (b[0] and 0x80 != 0) "Light ON" else "Light off"
        return "$light, ${b[0] and 0x7F} codes; $checks"
    }

    private fun secs(b: IntArray, at: Int): Long? {
        if (b.size < at + 4) return null
        return (b[at].toLong() shl 24) + (b[at + 1] shl 16) + (b[at + 2] shl 8) + b[at + 3]
    }

    private fun hours(s: Long) = "%dh %02dm".format(Locale.UK, s / 3600, (s % 3600) / 60)

    /** Text for the several-in-one readings; null for ordinary numeric ones. */
    fun describeValue(pid: Int, b: IntArray): String? = when (pid) {
        0x01 -> readiness(b, sinceCleared = true)
        0x41 -> readiness(b, sinceCleared = false)
        0x02 -> if (b.size < 2) null
            else if (b[0] == 0 && b[1] == 0) "None"
            else "%c%04X".format(Locale.UK, "PCBU"[b[0] shr 6], ((b[0] and 0x3F) shl 8) + b[1])
        0x13 -> b.getOrNull(0)?.let { m ->
            (0 until 8).filter { m and (1 shl it) != 0 }
                .joinToString(", ") { "bank ${it / 4 + 1} sensor ${it % 4 + 1}" }.ifEmpty { "None" }
        }
        0x1C -> b.getOrNull(0)?.let { when (it) {
            1 -> "OBD-II (California)"; 2 -> "EPA OBD"; 3 -> "OBD and OBD-II"; 6 -> "EOBD (Europe)"
            7 -> "EOBD and OBD-II"; 8 -> "EOBD and OBD"; 9 -> "EOBD, OBD and OBD-II"; else -> "Code $it"
        } }
        0x4F -> if (b.size < 4) null else "Boost scale ${b[3] * 10} kPa"
        0x68 -> b.getOrNull(0)?.let { m ->
            val parts = mutableListOf<String>()
            if (m and 1 != 0) b.getOrNull(1)?.let { parts.add("sensor 1 ${it - 40} °C") }
            if (m and 2 != 0) b.getOrNull(2)?.let { parts.add("sensor 2 ${it - 40} °C") }
            parts.joinToString(", ").ifEmpty { null }
        }
        0x6A -> b.getOrNull(0)?.let { m ->
            val parts = mutableListOf<String>()
            if (m and 1 != 0) b.getOrNull(1)?.let { parts.add("asked ${it * 100 / 255}% open") }
            if (m and 2 != 0) b.getOrNull(2)?.let { parts.add("actual ${it * 100 / 255}% open") }
            parts.joinToString(", ").ifEmpty { null }
        }
        0x7F -> {
            val total = secs(b, 1)
            val idle = secs(b, 5)
            if (total == null) "Reply cut short" else buildString {
                append("total ${hours(total)}")
                if (idle != null) append(", idling ${hours(idle)}")
            }
        }
        else -> null
    }
}
