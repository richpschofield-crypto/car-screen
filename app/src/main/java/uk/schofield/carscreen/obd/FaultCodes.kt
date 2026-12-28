package uk.schofield.carscreen.obd

import java.util.Locale

/** The engine light and the fault codes behind it. */
data class EngineLight(val codes: List<String> = emptyList())

object FaultCodes {
    /**
     * The codes in the car's answer to request 03. On a CAN car that is 43, how many codes, then two bytes each,
     * on one line per computer, or split over numbered lines when there are more than two. Null if there's no answer.
     */
    fun parse(reply: String): List<String>? {
        val lines = reply.uppercase(Locale.UK).replace(" ", "").split('\r', '\n').filter { it.isNotEmpty() }
        val framed = lines.filter { Regex("^[0-9A-F]:").containsMatchIn(it) }
        val whole = lines.filter { it.startsWith("43") && it.length % 2 == 0 } +
            listOf(framed.joinToString("") { it.substring(2) }).filter { it.startsWith("43") }
        if (whole.isEmpty()) return null
        return whole.flatMap { m ->
            val n = m.drop(2).take(2).toIntOrNull(16) ?: 0
            m.drop(4).chunked(4).take(n).filter { it.length == 4 && it != "0000" }.map(::name)
        }.distinct()
    }

    private fun name(hex: String): String {
        val v = hex.toInt(16)
        return "%c%04X".format(Locale.UK, "PCBU"[v shr 14], v and 0x3FFF)
    }

    private val known = mapOf(
        "P0016" to "The crankshaft and camshaft sensors disagree. The timing chain may need looking at",
        "P0087" to "Fuel pressure too low. Often a blocked fuel filter",
        "P0088" to "Fuel pressure too high",
        "P0093" to "Large fuel leak suspected",
        "P0100" to "Fault with the air flow sensor", "P0101" to "Air flow sensor reading looks wrong",
        "P0102" to "Air flow sensor reading too low", "P0103" to "Air flow sensor reading too high",
        "P0112" to "Intake air temperature reading too low", "P0113" to "Intake air temperature reading too high",
        "P0116" to "Coolant temperature reading looks wrong", "P0117" to "Coolant temperature sensor signal too low",
        "P0118" to "Coolant temperature sensor signal too high",
        "P0128" to "Engine not warming up as it should. Often the thermostat",
        "P0130" to "Fault with the exhaust oxygen sensor", "P0131" to "Exhaust oxygen sensor reading too low",
        "P0132" to "Exhaust oxygen sensor reading too high", "P0135" to "Exhaust oxygen sensor heater fault",
        "P0171" to "Fuel mixture too lean", "P0172" to "Fuel mixture too rich",
        "P0191" to "Fuel pressure sensor reading looks wrong", "P0192" to "Fuel pressure sensor reading too low",
        "P0193" to "Fuel pressure sensor reading too high",
        "P0201" to "Injector 1 wiring fault", "P0202" to "Injector 2 wiring fault",
        "P0203" to "Injector 3 wiring fault", "P0204" to "Injector 4 wiring fault",
        "P0217" to "Engine too hot",
        "P0234" to "Turbo boost too high", "P0299" to "Turbo boost too low. Often a split hose or a sticking turbo",
        "P0300" to "Engine misfiring", "P0301" to "Cylinder 1 misfiring", "P0302" to "Cylinder 2 misfiring",
        "P0303" to "Cylinder 3 misfiring", "P0304" to "Cylinder 4 misfiring",
        "P0335" to "Fault with the crankshaft sensor", "P0340" to "Fault with the camshaft sensor",
        "P0380" to "Glow plug circuit fault", "P0670" to "Glow plug control unit fault",
        "P0671" to "Glow plug 1 fault", "P0672" to "Glow plug 2 fault", "P0673" to "Glow plug 3 fault", "P0674" to "Glow plug 4 fault",
        "P0400" to "Fault with the exhaust gas recirculation (EGR) flow", "P0401" to "Not enough exhaust gas recirculation. Often a clogged EGR valve",
        "P0402" to "Too much exhaust gas recirculation. Often a sticking EGR valve", "P0403" to "EGR valve circuit fault",
        "P0404" to "EGR valve not moving as it should",
        "P0420" to "Catalytic converter not working as well as it should",
        "P0470" to "Fault with the exhaust pressure sensor",
        "P0500" to "Fault with the speed sensor", "P0504" to "Brake pedal switches disagree",
        "P0521" to "Oil pressure sensor reading looks wrong", "P0522" to "Oil pressure sensor reading too low",
        "P0524" to "Oil pressure too low",
        "P0562" to "Battery voltage too low", "P0563" to "Battery voltage too high",
        "P0606" to "Fault inside the engine computer",
        "P2002" to "Diesel particulate filter (DPF) not cleaning as well as it should",
        "P2263" to "Turbo boost not behaving as it should",
        "P242F" to "Diesel particulate filter (DPF) full of ash",
        "P2452" to "Fault with the DPF pressure sensor", "P2453" to "DPF pressure sensor reading looks wrong",
        "P2458" to "DPF cleaning cycle took too long", "P2459" to "DPF cleaning itself too often",
        "P2463" to "Diesel particulate filter (DPF) filling with soot",
    )
    private val stopNow = setOf("P0217", "P0524", "P0093")

    /** Oil pressure, overheating or a fuel leak: not ones to drive on with. */
    fun serious(code: String) = code in stopNow

    fun meaning(code: String): String = known[code] ?: when {
        code.length == 5 && code[0] == 'P' && code[1] in "13" -> "A code of Vauxhall's own. A garage can look it up"
        code.startsWith("P01") || code.startsWith("P02") -> "Something in the fuel or air supply"
        code.startsWith("P03") -> "Something in the ignition or a misfire"
        code.startsWith("P04") -> "Something in the emissions system"
        code.startsWith("P05") -> "Something in the speed, idle or electrical supply"
        code.startsWith("P06") -> "Something in the engine computer or its circuits"
        code.startsWith("P07") || code.startsWith("P08") -> "Something in the gearbox"
        code.startsWith("P") -> "Something in the engine or gearbox"
        code.startsWith("C") -> "Something in the brakes, steering or suspension"
        code.startsWith("B") -> "Something in the body electrics"
        else -> "One of the car's computers has lost touch with another"
    }
}
