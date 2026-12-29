package uk.schofield.carscreen.obd

import java.util.Locale

/** What the car is set to when a tyre and body test is run, so runs can be compared with the first. */
enum class CarSetting(val label: String) {
    NORMAL("Shut and off"), DOOR("Driver's door open"), LIGHTS("Lights on"), HANDBRAKE("Handbrake off")
}

data class BodyRun(val setting: CarSetting, val time: String, val answers: Map<Int, String>, val restless: Set<Int> = emptySet())

data class BodyState(
    val running: Boolean = false,
    val progress: String = "",
    /** Pressures in kPa: front left, front right, rear right, rear left. */
    val tyres: List<Double?> = emptyList(),
    val runs: List<BodyRun> = emptyList(),
    val notes: List<String> = emptyList(),
)

/** The rules for the tyre and body test. It only ever asks questions ("22": read a value), never changes anything. */
object BodyTest {
    /** Tyre pressures as found on the closely related Chevrolet Cruze (OBDb). */
    val TYRES = listOf(0x5005, 0x5006, 0x5007, 0x5008)
    val WHEELS = listOf("Front left", "Front right", "Rear right", "Rear left")
    /** Where to look for tyres, doors, lights and handbrake in the first, longer run. */
    val SEARCH: List<Int> = ((0x5000..0x50FF) + (0x4000..0x401F) + (0x2800..0x281F) + (0xC900..0xC90F)).filter { it !in TYRES }

    fun ask(did: Int): String = "22%04X".format(Locale.UK, did)

    /** The value in a reply as hex, or null if the car refused or said nothing. */
    fun answer(did: Int, reply: String): String? {
        val lines = reply.uppercase(Locale.UK).replace(" ", "").split('\r', '\n').filter { it.isNotEmpty() }
        val marker = "62%04X".format(Locale.UK, did)
        val framed = lines.filter { Regex("^[0-9A-F]:").containsMatchIn(it) }
        if (framed.isNotEmpty()) {
            val all = framed.joinToString("") { it.substring(2) }
            val size = lines.firstOrNull { Regex("^[0-9A-F]{3}$").matches(it) }?.toInt(16)
            if (all.startsWith(marker)) return (if (size != null) all.take(size * 2) else all).drop(6).ifEmpty { null }
        }
        return lines.firstOrNull { it.startsWith(marker) }?.drop(6)?.takeIf { v -> v.isNotEmpty() && v.all { it.isDigit() || it in 'A'..'F' } }
    }

    /**
     * Ask for all four tyres. An answer can arrive late, in reply to the next question, so each one is
     * filed by the tyre it names rather than by which question was asked, and any still missing are asked for again.
     */
    suspend fun askTyres(heard: MutableList<String> = mutableListOf(), send: suspend (String) -> String?): Map<Int, String> {
        val got = mutableMapOf<Int, String>()
        repeat(3) {
            for (d in TYRES.filter { it !in got }) {
                if (d in got) continue
                val r = send(ask(d))
                heard += r?.trim()?.replace(Regex("\\s+"), " ") ?: "no reply"
                if (r != null) TYRES.forEach { t -> answer(t, r)?.let { got[t] = it } }
            }
        }
        return got
    }

    /** True if the computer answered at all, even to say no. */
    fun someoneThere(reply: String?): Boolean = reply != null && reply.uppercase(Locale.UK).replace(" ", "").let { "7F22" in it || Regex("62[0-9A-F]{4}").containsMatchIn(it) }

    /** Two bytes, sixteenths of a kPa. Anything that couldn't be a car tyre comes back as null. */
    fun tyreKpa(hex: String?): Double? = hex?.takeIf { it.length >= 4 }?.take(4)?.toIntOrNull(16)?.div(16.0)?.takeIf { it in 80.0..500.0 }

    fun psi(kpa: Double) = kpa * 0.1450377

    /** Values that differ from the first run, leaving out those that change by themselves. */
    fun changes(first: BodyRun, other: BodyRun): List<Triple<Int, String, String>> =
        other.answers.filter { (d, v) -> d !in first.restless && first.answers[d] != null && first.answers[d] != v }
            .map { (d, v) -> Triple(d, first.answers.getValue(d), v) }

    fun report(s: BodyState): String {
        if (s.runs.isEmpty() && s.notes.isEmpty()) return "Tyre and body test: not run\n"
        val sb = StringBuilder("Tyre and body test\n")
        s.notes.forEach { sb.append("$it\n") }
        WHEELS.forEachIndexed { i, w ->
            val k = s.tyres.getOrNull(i)
            sb.append("%-12s %s\n".format(Locale.UK, w, k?.let { "%.1f psi  %.0f kPa".format(Locale.UK, psi(it), it) } ?: "no reading"))
        }
        val first = s.runs.firstOrNull { it.setting == CarSetting.NORMAL }
        for (r in s.runs) {
            sb.append("\n${r.time}  ${r.setting.label}: ${r.answers.size} answers\n")
            if (r === first || first == null) r.answers.toSortedMap().forEach { (d, v) -> sb.append("22%04X  %s%s\n".format(Locale.UK, d, v, if (d in r.restless) "  (changes by itself)" else "")) }
            else changes(first, r).forEach { (d, a, b) -> sb.append("22%04X  %s -> %s\n".format(Locale.UK, d, a, b)) }
        }
        return sb.toString()
    }
}
