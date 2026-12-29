package uk.schofield.carscreen.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

enum class PlugStatus { NO_PLUG_CHOSEN, BLUETOOTH_OFF, SEARCHING, STARTING, CONNECTED }

data class FoundDevice(val name: String, val address: String, val rssi: Int)

data class LiveData(
    val rpm: Double? = null,
    val speedKmh: Double? = null,
    val fuelPct: Double? = null,
    val coolantC: Double? = null,
    val outsideC: Double? = null,
    val volts: Double? = null,
    /** Turbo boost above outside air pressure, in bar (0 when not boosting). */
    val boostBar: Double? = null,
    /** Air going into the engine (g/s) and engine load (%), for working out fuel use. */
    val airGps: Double? = null,
    val loadPct: Double? = null,
    /** The car's own distance counter, in whole km. */
    val distanceKm: Double? = null,
    val gear: GearState = GearState(),
    /** The engine warning light: null when it's off. */
    val light: EngineLight? = null,
    /** Tyre pressures in kPa, in the order of [BodyTest.WHEELS]; empty until read. */
    val tyres: List<Double?> = emptyList(),
)

data class ScanLine(val pid: Int, val name: String, val value: String, val raw: String)

data class CarScan(
    val running: Boolean = false,
    val progress: String = "",
    val supported: List<Int> = emptyList(),
    val lines: List<ScanLine> = emptyList(),
    val adapterVoltage: String? = null,
    val protocol: String? = null,
)

/**
 * Talks to a Bluetooth Low Energy ELM327-type OBD plug (Vgate iCar Pro BLE and similar):
 * finds it, connects, sets it up, then reads revs, speed and fuel level in a loop.
 */
@SuppressLint("MissingPermission")
class ObdManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? get() = btManager.adapter

    private val _status = MutableStateFlow(PlugStatus.NO_PLUG_CHOSEN)
    val status: StateFlow<PlugStatus> = _status
    private val _live = MutableStateFlow(LiveData())
    val live: StateFlow<LiveData> = _live
    private val _found = MutableStateFlow<List<FoundDevice>>(emptyList())
    val found: StateFlow<List<FoundDevice>> = _found
    private val _scanningForPlugs = MutableStateFlow(false)
    val scanningForPlugs: StateFlow<Boolean> = _scanningForPlugs
    private val _carScan = MutableStateFlow(CarScan())
    val carScan: StateFlow<CarScan> = _carScan

    private var targetAddress: String? = null
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var sessionJob: Job? = null
    private val commandLock = Mutex()
    private val rx = StringBuilder()
    private var waiter: CompletableDeferred<String>? = null
    private var supportedPids: Set<Int> = emptySet()
    @Volatile private var pausePolling = false
    /** True while the reading loop is standing still, so a test can change the plug's settings safely. */
    @Volatile private var pollingPaused = false
    private val _body = MutableStateFlow(BodyState())
    val body: StateFlow<BodyState> = _body
    /** The last tyre reading while driving, for the report. */
    @Volatile private var lastTyres = "none yet"
    private val gears by lazy { GearTracker(obdPrefs.getString("gears", null)) }

    // A short diary of the plug connection, added to the car scan report.
    // The same message repeated back to back is kept as one line with a count, so a long
    // wait while parked doesn't push the useful driving lines out of the diary.
    private class LogEntry(val first: String, var last: String, val msg: String, var count: Int = 1)
    private val log = ArrayDeque<LogEntry>()
    private var connectedAt = 0L
    private var droppedAt = 0L
    private fun note(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", Locale.UK).format(java.util.Date())
        synchronized(log) {
            val prev = log.lastOrNull()
            if (prev != null && prev.msg == msg) { prev.last = t; prev.count++; return }
            log.addLast(LogEntry(t, t, msg))
            while (log.size > 300) log.removeFirst()
        }
    }
    /** Something from elsewhere in the app that belongs in the car scan's diary. */
    fun remark(msg: String) = note(msg)
    fun connectionLog(): String = synchronized(log) {
        log.joinToString("\n") { e ->
            if (e.count == 1) "${e.first}  ${e.msg}" else "${e.first}-${e.last}  ${e.msg}  (x${e.count})"
        }
    }

    // ---------------- Retry timing ----------------
    // Straight after losing the car mid-drive, try again at once. While parked, try every
    // 5 seconds for the first 2 minutes, then every minute, then every 2 minutes.
    // After 30 minutes, if the tablet isn't charging (car off overnight), stop looking
    // altogether until the tablet starts charging or Car Screen is opened.
    private var waitingSince = 0L
    @Volatile private var quickRetry = false
    @Volatile private var asleep = false

    private fun retryDelayMs(): Long? {
        if (quickRetry) { quickRetry = false; return 300 }
        if (waitingSince == 0L) waitingSince = System.currentTimeMillis()
        val waited = System.currentTimeMillis() - waitingSince
        return when {
            waited < 2 * 60_000 -> 5_000
            waited < 10 * 60_000 -> 60_000
            waited < 30 * 60_000 -> 120_000
            isCharging() -> 120_000
            else -> null
        }
    }

    private fun isCharging(): Boolean = try {
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i = if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(null, f, Context.RECEIVER_NOT_EXPORTED)
                else context.registerReceiver(null, f)
        (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    } catch (_: Exception) { true }

    /** Look for the plug now: the tablet started charging (car switched on) or Car Screen was opened. */
    fun wakeUp(why: String = "Tablet charging") {
        main.post {
            if (targetAddress == null || _status.value == PlugStatus.CONNECTED || _status.value == PlugStatus.STARTING) return@post
            waitingSince = System.currentTimeMillis()
            asleep = false
            main.removeCallbacks(retryRunnable)
            note("$why - looking for the car now")
            connect()
        }
    }

    // Listens for the charger itself, so the plug wakes even while the screen is off.
    private val chargerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) { wakeUp() }
    }
    init {
        try {
            ContextCompat.registerReceiver(context, chargerReceiver, IntentFilter(Intent.ACTION_POWER_CONNECTED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Exception) {}
    }

    // The car's protocol, remembered after the first good connection (6 = CAN 11-bit 500k).
    // Fixing it stops the plug going back into "auto search" after a glitch.
    private val obdPrefs = context.getSharedPreferences("obd", Context.MODE_PRIVATE)
    private var knownProtocol: String?
        get() = obdPrefs.getString("protocol", null)
        set(v) { obdPrefs.edit().putString("protocol", v).apply() }

    // What the last question to the plug was, and what came back, for the diary.
    @Volatile private var lastWhy = ""
    private fun short(reply: String) = reply.replace("\r", " ").replace("\n", " ").trim().take(40)

    /** The plug's own reading of the car battery (works even when the car isn't answering). */
    private suspend fun plugVolts(): Double? {
        val r = send("ATRV", 2000) ?: return null
        return Regex("""(\d{1,2}\.\d)""").find(r)?.value?.toDoubleOrNull()
    }
    /** True if the last reply was the plug saying the car isn't answering (engine off). */
    @Volatile private var lastNoData = false

    // ---------------- Finding plugs ----------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = result.device
            val name = d.name ?: result.scanRecord?.deviceName ?: return
            val list = _found.value.filterNot { it.address == d.address } +
                FoundDevice(name, d.address, result.rssi)
            _found.value = list.sortedByDescending { it.rssi }
        }
    }

    fun findPlugs() {
        val a = adapter ?: return
        if (!a.isEnabled) { _status.value = PlugStatus.BLUETOOTH_OFF; return }
        val scanner = a.bluetoothLeScanner ?: return
        _found.value = emptyList()
        _scanningForPlugs.value = true
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        } catch (e: Exception) {
            _scanningForPlugs.value = false
            return
        }
        main.postDelayed({ stopFindingPlugs() }, 15_000)
    }

    fun stopFindingPlugs() {
        if (!_scanningForPlugs.value) return
        try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
        _scanningForPlugs.value = false
    }

    // ---------------- Connecting ----------------

    /** Connect to the chosen plug and keep trying whenever the link drops. */
    fun start(address: String?) {
        targetAddress = address
        if (address == null) { _status.value = PlugStatus.NO_PLUG_CHOSEN; return }
        connect()
    }

    fun stop() {
        targetAddress = null
        main.removeCallbacksAndMessages(null)
        closeGatt()
        _status.value = PlugStatus.NO_PLUG_CHOSEN
    }

    private fun connect() {
        val address = targetAddress ?: return
        val a = adapter
        if (a == null || !a.isEnabled) {
            _status.value = PlugStatus.BLUETOOTH_OFF
            retryLater()
            return
        }
        closeGatt()
        _status.value = PlugStatus.SEARCHING
        val device: BluetoothDevice = try { a.getRemoteDevice(address) } catch (e: Exception) { return }
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        // If nothing happens within 12 seconds (car off, plug asleep) try again.
        main.postDelayed(connectTimeout, 12_000)
    }

    private val connectTimeout = Runnable {
        if (_status.value == PlugStatus.SEARCHING) {
            closeGatt()
            retryLater()
        }
    }

    private fun retryLater() {
        main.removeCallbacks(retryRunnable)
        if (targetAddress == null) return
        val d = retryDelayMs()
        if (d == null) {
            if (!asleep) note("Car off 30 min and tablet not charging - stopped looking until it charges or Car Screen is opened")
            asleep = true
            return
        }
        main.postDelayed(retryRunnable, d)
    }

    private val retryRunnable = Runnable { connect() }

    private fun closeGatt() {
        sessionJob?.cancel()
        sessionJob = null
        main.removeCallbacks(connectTimeout)
        try { gatt?.disconnect() } catch (_: Exception) {}
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
        writeChar = null
        _live.value = LiveData()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                main.removeCallbacks(connectTimeout)
                _status.value = PlugStatus.STARTING
                note("Bluetooth connected")
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) {}
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasReading = _status.value == PlugStatus.CONNECTED
                note(if (wasReading) "Bluetooth link lost while reading (code $status) - trying again at once"
                     else "Bluetooth link lost (code $status)")
                main.post {
                    if (gatt === g || gatt == null) {
                        if (wasReading) { quickRetry = true; droppedAt = System.currentTimeMillis(); waitingSince = droppedAt }
                        closeGatt()
                        if (targetAddress != null) _status.value = PlugStatus.SEARCHING
                        retryLater()
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val pair = pickCharacteristics(g)
            if (pair == null) { g.disconnect(); return }
            val (notifyChar, wChar) = pair
            writeChar = wChar
            g.setCharacteristicNotification(notifyChar, true)
            val cccd = notifyChar.getDescriptor(CCCD)
            if (cccd == null) { startSession(); return }
            val useIndicate = notifyChar.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0
            @Suppress("DEPRECATION")
            cccd.value = if (useIndicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            startSession()
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            characteristic.value?.let { received(it) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            received(value)
        }
    }

    /** Find a notify characteristic and a write characteristic in the same (non-standard) service. */
    private fun pickCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        val standard = setOf(0x1800, 0x1801, 0x180A, 0x180F)
        val services = g.services.sortedBy { s ->
            val short = shortUuid(s.uuid)
            when (short) { 0xFFF0 -> 0; 0xFFE0 -> 1; 0x18F0 -> 2; else -> 3 }
        }
        for (s in services) {
            if (shortUuid(s.uuid) in standard) continue
            val n = s.characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            } ?: continue
            val w = s.characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            } ?: continue
            return n to w
        }
        return null
    }

    private fun shortUuid(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFF).toInt()

    // ---------------- Talking to the plug ----------------

    private fun received(bytes: ByteArray) {
        val text = String(bytes, Charsets.US_ASCII)
        synchronized(rx) {
            rx.append(text)
            if (rx.contains('>')) {
                val reply = rx.substring(0, rx.indexOf('>'))
                rx.setLength(0)
                waiter?.complete(reply)
            }
        }
    }

    /** Send one command and wait for the plug's ">" prompt. Returns null on timeout. */
    private suspend fun send(cmd: String, timeoutMs: Long = 2500): String? = commandLock.withLock {
        val g = gatt ?: return null
        val c = writeChar ?: return null
        val w = CompletableDeferred<String>()
        synchronized(rx) { rx.setLength(0); waiter = w }
        c.writeType = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION")
        c.value = (cmd + "\r").toByteArray(Charsets.US_ASCII)
        @Suppress("DEPRECATION")
        val ok = g.writeCharacteristic(c)
        if (!ok) { delay(100); return null }
        val reply = withTimeoutOrNull(timeoutMs) { w.await() }
        if (reply == null) {
            // The plug was slow. Wait for its late answer and throw it away, so the next
            // question doesn't get this one's answer and the conversation stays in step.
            val late = CompletableDeferred<String>()
            synchronized(rx) { waiter = late }
            withTimeoutOrNull(1500) { late.await() }
            delay(50)
            lastNoData = false
        }
        synchronized(rx) { waiter = null; rx.setLength(0) }
        if (reply != null) {
            val c2 = clean(reply)
            lastNoData = c2.contains("NODATA") || c2.contains("UNABLETOCONNECT") || c2.contains("CANERROR") || c2.contains("BUSINIT")
        }
        reply
    }

    private fun startSession() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch {
            delay(300)
            if (send("ATZ", 4000) == null) send("ATZ", 4000)
            setUpPlug()
            // First request makes the plug search for the car's protocol, which can take a while.
            var first = send("0100", 12_000)
            if (first == null || !clean(first).contains("4100")) first = send("0100", 12_000)
            supportedPids = readSupportedPids(first)
            if (supportedPids.isEmpty()) {
                // The plug answered but the car didn't (ignition off). Say so in the diary,
                // hang up so the plug can sleep, and try again later (sooner if the tablet
                // starts charging).
                val v = plugVolts()
                val vText = v?.let { "%.1fV".format(Locale.UK, it) } ?: "battery not read"
                val what = if (first == null) "no reply" else short(clean(first))
                note("Plug answered, car didn't ($what, $vText) - ignition off?")
                main.post { closeGatt(); _status.value = PlugStatus.SEARCHING; retryLater() }
                return@launch
            }
            readMapScale()
            rememberProtocol()
            connectedAt = System.currentTimeMillis()
            note(if (droppedAt > 0) "Reading the car again after ${(connectedAt - droppedAt) / 1000}s" else "Reading the car")
            droppedAt = 0
            waitingSince = 0
            _status.value = PlugStatus.CONNECTED
            pollLoop()
        }
    }

    /** Plug settings: no echo, no spaces, no headers, and the car's protocol (fixed once known). */
    private suspend fun setUpPlug() {
        val proto = knownProtocol ?: "0"
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP$proto")) send(cmd)
    }

    /** After a good connection, ask the plug which protocol it used and keep it for next time. */
    private suspend fun rememberProtocol() {
        if (knownProtocol != null) return
        val r = send("ATDPN", 2000)?.let { clean(it).trim('\r').trim() } ?: return
        val n = r.removePrefix("A").takeLast(1)
        if (n.length == 1 && n[0] in "123456789ABC") {
            knownProtocol = n
            note("Car protocol $n remembered - fixed from now on")
        }
    }

    /**
     * Full soft restart of the plug without dropping Bluetooth: warm start, settings again,
     * then ask the car what it supports. True if the car answers.
     */
    private suspend fun warmRestart(): Boolean {
        send("ATWS", 3000)
        delay(200)
        setUpPlug()
        val r = send("0100", 5000) ?: return false
        return clean(r).contains("4100")
    }

    private suspend fun readSupportedPids(first: String?): Set<Int> {
        val result = mutableSetOf<Int>()
        var reply = first
        var base = 0x00
        while (base <= 0xC0) {
            val bytes = if (reply == null) null else bytesFor(reply, base)
            if (bytes == null || bytes.size < 4) break
            for (i in 0 until 32) {
                val byte = bytes[i / 8]
                if (byte and (0x80 shr (i % 8)) != 0) result.add(base + i + 1)
            }
            val next = base + 0x20
            if (next !in result || next > 0xC0) break
            base = next
            reply = send("01%02X".format(Locale.UK, base), 3000)
        }
        return result
    }

    /** Reading 014F says how to scale the manifold pressure reading. */
    private suspend fun readMapScale() {
        if (Pids.MAP_SCALE !in supportedPids) { Pids.mapMaxKpa = null; return }
        val bytes = send("014F", 3000)?.let { bytesFor(it, Pids.MAP_SCALE) } ?: return
        val d = bytes.getOrNull(3) ?: return
        Pids.mapMaxKpa = if (d > 0) d * 10 else null
    }

    private suspend fun pollLoop() {
        var n = 0
        var failures = 0
        var slow = 0
        var resetAt = 0L
        var resetKind = ""
        var baro: Double? = null
        var lightReads = 0
        val steadier = TyreSteadier()
        var tyresAt = 0L
        var tyreTrouble = 0
        gears.pause()
        while (scope.isActive && gatt != null) {
            if (pausePolling) { pollingPaused = true; delay(100); continue }
            pollingPaused = false
            lastWhy = ""
            val rpm = readPid(Pids.RPM)
            val whyRpm = if (rpm == null) lastWhy else ""
            val speed = readPid(Pids.SPEED)
            val whySpeed = if (speed == null) lastWhy else ""
            val carSilent = lastNoData
            if (rpm == null && speed == null) {
                // Neither main reading came back: skip the slower ones this pass.
                lastWhy = listOf(whyRpm, whySpeed).filter { it.isNotEmpty() }.joinToString("; ")
                lastNoData = carSilent
            }
            // Fuel changes slowly: read it every 10th pass once we have it, but every pass
            // until the first good reading, and never blank a good reading after one missed answer.
            val prev = _live.value
            var fuel = prev.fuelPct
            var coolant = prev.coolantC
            var outside = prev.outsideC
            var volts = prev.volts
            var boost = prev.boostBar
            var air = prev.airGps
            var load = prev.loadPct
            var distance = prev.distanceKm
            var light = prev.light
            if (rpm != null || speed != null) {
                if (Pids.FUEL_LEVEL in supportedPids && (fuel == null || n % 10 == 0)) {
                    readPid(Pids.FUEL_LEVEL)?.let { fuel = it }
                }
                // Boost changes quickly, so read it often; the rest change slowly.
                if (Pids.MAP in supportedPids && n % 2 == 0) {
                    if (baro == null || n % 60 == 0) baro = if (Pids.BARO in supportedPids) readPid(Pids.BARO) ?: baro else 101.3
                    readPid(Pids.MAP)?.let { map -> boost = ((map - (baro ?: 101.3)) / 100.0).coerceAtLeast(0.0) }
                }
                // Fuel use needs these about once a second; taken in turns to keep the dials quick.
                if (n % 4 == 1 && Pids.LOAD in supportedPids) load = readPid(Pids.LOAD) ?: load
                if (n % 4 == 3 && Pids.AIR in supportedPids) air = readPid(Pids.AIR) ?: air
                if (Pids.DISTANCE in supportedPids && (n % 150 == 8 || (distance == null && n % 10 == 8))) distance = readPid(Pids.DISTANCE) ?: distance
                if (n % 15 == 5) {
                    if (Pids.COOLANT in supportedPids) coolant = readPid(Pids.COOLANT) ?: coolant
                    if (Pids.OUTSIDE in supportedPids) outside = readPid(Pids.OUTSIDE) ?: outside
                    if (Pids.VOLTS in supportedPids) volts = readPid(Pids.VOLTS) ?: volts
                }
                // The engine light: believed once two looks in a row say it's on.
                if (LIGHT_PID in supportedPids && (n % 60 == 12 || (lightReads == 1 && n % 15 == 12))) {
                    send("0101")?.let { bytesFor(it, LIGHT_PID) }?.firstOrNull()?.let { a ->
                        lightReads = if (a and 0x80 != 0) minOf(lightReads + 1, 2) else 0
                        if (lightReads == 0) light = null
                        else if (lightReads == 2) light = EngineLight(send("03", 3000)?.let { FaultCodes.parse(it) } ?: light?.codes.orEmpty())
                    }
                }
            }
            if (rpm == null && speed == null) {
                if (lastNoData) {
                    // The plug is answering but the car isn't. On this car that's almost
                    // always the plug's own link to the car getting stuck after a glitch
                    // (it starts with CAN ERROR / NO DATA and lasts until the plug is reset).
                    // So: a quick reset after 2 misses, a warm restart after 4, and only then
                    // decide. GPS tells "engine off" apart from "still driving".
                    failures++
                    note("Car missed revs and speed: $lastWhy")
                    if (failures == 2) {
                        send("ATPC", 1500)
                        resetAt = System.currentTimeMillis(); resetKind = "quick reset"
                        note("Quick reset of the plug's link to the car")
                    } else if (failures >= 4) {
                        note("Still quiet - warm restart of the plug")
                        val t0 = System.currentTimeMillis()
                        if (warmRestart()) {
                            note("Car answering again after warm restart (${System.currentTimeMillis() - t0}ms)")
                            failures = 0
                            resetAt = 0
                        } else {
                            val v = plugVolts()
                            val vText = v?.let { "%.1fV".format(Locale.UK, it) } ?: "battery not read"
                            val kmh = uk.schofield.carscreen.CarLink.gps(context).freshKmh()
                            droppedAt = System.currentTimeMillis()
                            waitingSince = droppedAt
                            if (kmh != null && kmh >= 8.0) {
                                note("Car still silent but GPS says ${kmh.toInt()} km/h ($vText) - reconnecting Bluetooth at once")
                                quickRetry = true
                            } else {
                                val gpsText = kmh?.let { "GPS ${it.toInt()} km/h" } ?: "no GPS speed"
                                note("Car not answering, not moving ($gpsText, $vText) - engine off, waiting for it")
                            }
                            main.post { closeGatt(); _status.value = PlugStatus.SEARCHING; retryLater() }
                            return
                        }
                    }
                } else {
                    // The plug itself went quiet. Check it's still there before giving up.
                    slow++
                    note("Plug slow: $lastWhy")
                    if (slow >= 3) {
                        note("Plug slow to answer - checking it")
                        val alive = send("ATI", 2000) ?: send("ATI", 2000)
                        if (alive == null) {
                            note("Plug not answering - reconnecting at once")
                            droppedAt = System.currentTimeMillis()
                            waitingSince = droppedAt
                            quickRetry = true
                            main.post { closeGatt(); _status.value = PlugStatus.SEARCHING; retryLater() }
                            return
                        }
                        note("Plug fine - carrying on")
                        slow = 0
                    }
                }
            } else {
                if (resetAt > 0) note("Car answering again after $resetKind (${System.currentTimeMillis() - resetAt}ms)")
                resetAt = 0; failures = 0; slow = 0
            }
            val gear = if (rpm != null && speed != null) gears.sample(rpm, speed, load, System.currentTimeMillis())
                       else if (failures >= 2) { gears.pause(); GearState() } else prev.gear
            if (n % 300 == 299) saveGears()
            // Tyres live in another of the car's computers, so the dials pause for about a second. Every two minutes is plenty.
            val wait = if (steadier.unsure) 10_000L else 120_000L
            if (rpm != null && speed != null && n > 20 && tyreTrouble < 2 && System.currentTimeMillis() - tyresAt > wait) {
                val got = readTyres()
                tyresAt = System.currentTimeMillis()
                if (got != null) {
                    steadier.take(got)
                    lastTyres = java.text.SimpleDateFormat("HH:mm", Locale.UK).format(java.util.Date()) + "  " + got.joinToString("  ") { k -> k?.let { "%.1f".format(Locale.UK, BodyTest.psi(it)) } ?: "-" }
                }
                else {
                    tyreTrouble++
                    note("Tyre reading upset the plug" + if (tyreTrouble >= 2) " again - no more until it reconnects" else "")
                    warmRestart()
                }
            }
            _live.value = LiveData(
                gear = gear, light = light, tyres = steadier.shown,
                rpm = rpm ?: prev.rpm, speedKmh = speed ?: prev.speedKmh, fuelPct = fuel,
                coolantC = coolant, outsideC = outside, volts = volts, boostBar = boost,
                airGps = air, loadPct = load, distanceKm = distance,
            )
            n++
        }
    }

    private fun saveGears() { obdPrefs.edit().putString("gears", gears.save()).apply() }

    private suspend fun readPid(pid: Int): Double? {
        val cmd = "01%02X".format(Locale.UK, pid)
        val t0 = System.currentTimeMillis()
        val reply = send(cmd)
        if (reply == null) {
            lastWhy = "$cmd no reply after ${"%.1f".format(Locale.UK, (System.currentTimeMillis() - t0) / 1000.0)}s"
            return null
        }
        val bytes = bytesFor(reply, pid)
        if (bytes == null) {
            lastWhy = "$cmd answered '${short(reply)}' after ${System.currentTimeMillis() - t0}ms"
            return null
        }
        return Pids.table[pid]?.decode?.invoke(bytes.take(Pids.byteCount(pid)).toIntArray())
    }

    private fun clean(s: String) = s.uppercase(Locale.UK).replace("SEARCHING...", "")
        .replace(" ", "").replace("\n", "\r")

    private val frameLine = Regex("^[0-9A-F]:")
    private val lengthLine = Regex("^[0-9A-F]{3}$")

    private fun hexToBytes(hex: String): IntArray {
        val h = hex.filter { it.isDigit() || it in 'A'..'F' }
        return IntArray(h.length / 2) { k -> h.substring(k * 2, k * 2 + 2).toInt(16) }
    }

    /**
     * The data bytes after "41xx" in a reply. Long answers (such as 017F) come back
     * from a CAN car in several numbered lines: a length line ("011"), then "0:", "1:", "2:"...
     * Those are joined back together first.
     */
    private fun bytesFor(reply: String, pid: Int): IntArray? {
        val marker = "41%02X".format(Locale.UK, pid)
        val lines = clean(reply).split('\r').map { it.trim() }.filter { it.isNotEmpty() }

        val framed = lines.filter { frameLine.containsMatchIn(it) }
        if (framed.isNotEmpty()) {
            val joined = framed.joinToString("") { it.substring(2) }
            val i = joined.indexOf(marker)
            if (i >= 0) {
                var bytes = hexToBytes(joined.substring(i + marker.length))
                // The length line counts the "41xx" too; anything past it is padding.
                val total = lines.firstOrNull { lengthLine.matches(it) }?.toInt(16)
                if (total != null && total - 2 in 1 until bytes.size) bytes = bytes.copyOf(total - 2)
                if (bytes.isNotEmpty()) return bytes
            }
        }

        for (line in lines) {
            val i = line.indexOf(marker)
            if (i < 0) continue
            val bytes = hexToBytes(line.substring(i + marker.length))
            if (bytes.isEmpty()) continue
            return bytes
        }
        return null
    }

    // ---------------- Car scan ----------------

    /** Read every reading the car says it supports, for the "what does my car report" list. */
    fun runCarScan() {
        if (_status.value != PlugStatus.CONNECTED || _carScan.value.running || _body.value.running) return
        scope.launch {
            pausePolling = true
            try {
                _carScan.value = CarScan(running = true, progress = "Checking the plug")
                val volts = send("ATRV")?.let { clean(it).trim('\r') }
                val proto = send("ATDP")?.let { it.trim().replace("\r", " ") }
                val pids = supportedPids.filter { it % 0x20 != 0 }.sorted()
                val lines = mutableListOf<ScanLine>()
                pids.forEachIndexed { i, pid ->
                    _carScan.value = _carScan.value.copy(progress = "Reading ${i + 1} of ${pids.size}", supported = pids)
                    val reply = send("01%02X".format(Locale.UK, pid), 3000)
                    val bytes = reply?.let { bytesFor(it, pid) }
                    val raw = bytes?.joinToString(" ") { "%02X".format(Locale.UK, it) } ?: "no answer"
                    if (pid == Pids.MAP_SCALE) bytes?.getOrNull(3)?.let { if (it > 0) Pids.mapMaxKpa = it * 10 }
                    val info = Pids.table[pid]
                    val text = bytes?.let { Pids.describeValue(pid, it.take(Pids.byteCount(pid)).toIntArray()) }
                    val value = if (text != null) text else if (info != null && bytes != null) {
                        info.decode(bytes.take(Pids.byteCount(pid)).toIntArray())
                            ?.let { "%.1f %s".format(Locale.UK, it, info.unit).trim() } ?: raw
                    } else raw
                    lines.add(ScanLine(pid, Pids.describe(pid), value, raw))
                    _carScan.value = _carScan.value.copy(lines = lines.toList())
                }
                _carScan.value = CarScan(
                    running = false, progress = "Finished", supported = pids, lines = lines.toList(),
                    adapterVoltage = volts, protocol = proto,
                )
            } finally {
                pausePolling = false
            }
        }
    }

    fun carScanReport(): String {
        val s = _carScan.value
        val sb = StringBuilder()
        sb.append("Car Screen - car scan\n")
        sb.append("Plug battery reading: ${s.adapterVoltage ?: "-"}\n")
        sb.append("Protocol: ${s.protocol ?: "-"}\n")
        sb.append("Readings supported: ${s.supported.size}\n")
        sb.append("Fuel level reported: ${if (Pids.FUEL_LEVEL in s.supported) "yes" else "no"}\n\n")
        for (l in s.lines) sb.append("01%02X  %-36s %-16s [%s]\n".format(Locale.UK, l.pid, l.name, l.value, l.raw))
        sb.append("\n${gears.report()}\n")
        sb.append("Engine light: ${_live.value.light?.let { "ON " + it.codes.joinToString(" ") } ?: "off or not read"}\n\n")
        sb.append("Last tyre reading while driving (FL FR RR RL, psi): $lastTyres\n\n")
        sb.append(BodyTest.report(_body.value))
        return sb.toString()
    }

    // ---------------- Tyre and body test ----------------

    /**
     * Ask the car's body computer for the tyre pressures, then look for doors, lights and handbrake.
     * Reading only, parked only. The first run searches; later runs re-read what answered, so they're quick.
     */
    fun runBodyTest(setting: CarSetting) {
        if (_status.value != PlugStatus.CONNECTED || _body.value.running || _carScan.value.running) return
        if (moving()) { _body.value = _body.value.copy(progress = "Only while parked"); return }
        _body.value = _body.value.copy(running = true, progress = "Getting ready")
        scope.launch {
            var changedPlug = false
            var ending = "Stopped early"
            try {
                pollingPaused = false
                pausePolling = true
                withTimeoutOrNull(8000) { while (!pollingPaused) delay(50) } ?: run { ending = "The plug was busy. Try again."; return@launch }
                val notes = mutableListOf<String>()
                changedPlug = true
                if (!talkTo("241", "641")) { ending = "The plug wouldn't take the settings"; return@launch }
                val replies = mutableListOf<String>()
                val tyreAnswers = BodyTest.askTyres(replies) { send(it, 1500) }
                val there = replies.any { BodyTest.someoneThere(it) }
                notes += "Body computer (241): " + replies.joinToString(" | ") { short(it) }
                val tyres = BodyTest.TYRES.map { BodyTest.tyreKpa(tyreAnswers[it]) }
                val answers = sortedMapOf<Int, String>()
                answers.putAll(tyreAnswers)
                _body.value = _body.value.copy(tyres = tyres, notes = notes.toList(), progress = "Tyres done")

                if (!there) {
                    // Nobody home: ask the dash itself before giving up.
                    if (talkTo("24C", "64C")) {
                        val dash = BodyTest.TYRES.map { send(BodyTest.ask(it), 1500) }
                        notes += "Dash (24C): " + dash.joinToString(" | ") { short(it ?: "no reply") }
                    }
                    _body.value = _body.value.copy(notes = notes.toList())
                    ending = "The body computer didn't answer. Save and share it so we can look."
                    return@launch
                }

                val first = _body.value.runs.firstOrNull { it.setting == CarSetting.NORMAL }
                val list = if (setting == CarSetting.NORMAL || first == null) BodyTest.SEARCH else first.answers.keys.filter { it !in BodyTest.TYRES }
                val until = System.currentTimeMillis() + 120_000
                var silent = 0
                for ((i, d) in list.withIndex()) {
                    if (i % 10 == 0) _body.value = _body.value.copy(progress = "Looking for doors and lights: ${i * 100 / list.size}%")
                    if (moving()) { ending = "Stopped: the car is moving"; return@launch }
                    if (System.currentTimeMillis() > until) { notes += "Ran out of time at 22%04X".format(Locale.UK, d); break }
                    val r = send(BodyTest.ask(d), 1500)
                    silent = if (r == null) silent + 1 else 0
                    if (silent >= 4) { ending = "The plug stopped answering"; return@launch }
                    r?.let { BodyTest.answer(d, it) }?.let { answers[d] = it }
                }
                // Read them again: whatever has changed already is just ticking along by itself.
                val restless = if (setting != CarSetting.NORMAL) emptySet() else answers.keys.toList().filter { d ->
                    !moving() && send(BodyTest.ask(d), 1500)?.let { BodyTest.answer(d, it) }?.let { it != answers[d] } == true
                }.toSet()
                val time = java.text.SimpleDateFormat("HH:mm", Locale.UK).format(java.util.Date())
                val run = BodyRun(setting, time, answers.toMap(), restless)
                _body.value = _body.value.copy(notes = notes.toList(), runs = (_body.value.runs.filter { it.setting != setting } + run).sortedBy { it.setting })
                ending = "Finished"
            } finally {
                // A warm start puts every plug setting back to normal before the dials carry on.
                if (changedPlug) warmRestart()
                pausePolling = false
                _body.value = _body.value.copy(running = false, progress = ending)
            }
        }
    }

    private fun moving(): Boolean =
        (_live.value.speedKmh ?: 0.0) > 0.0 || (uk.schofield.carscreen.CarLink.gps(context).freshKmh() ?: 0.0) >= 8.0

    /** The four pressures, or null if the plug didn't go back to reading the engine properly afterwards. */
    private suspend fun readTyres(): List<Double?>? {
        send("ATSH241"); send("ATCRA641")
        val got = BodyTest.askTyres { send(it, 1000) }
        val all = BodyTest.TYRES.map { BodyTest.tyreKpa(got[it]) }
        send("ATCRA"); send("ATAR")
        val back = send("ATSH7DF")?.let { clean(it).contains("OK") } == true
        // This link drops the odd answer anyway, so have a second go before calling it trouble.
        return if (back && (readPid(Pids.RPM) != null || readPid(Pids.RPM) != null)) all else null
    }

    /** Point the plug at one of the car's computers and listen only to its answers. */
    private suspend fun talkTo(ask: String, answer: String): Boolean =
        listOf("ATSH$ask", "ATCRA$answer", "ATFCSH$ask", "ATFCSD300000", "ATFCSM1", "ATST19").map { send(it)?.let { r -> clean(r).contains("OK") } == true }.take(2).all { it }

    fun distanceSupported(): Boolean = Pids.DISTANCE in supportedPids || supportedPids.isEmpty()

    fun fuelSupported(): Boolean = Pids.FUEL_LEVEL in supportedPids

    companion object {
        private const val LIGHT_PID = 0x01
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
