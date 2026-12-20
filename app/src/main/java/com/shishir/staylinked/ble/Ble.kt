package com.shishir.staylinked.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.os.ParcelUuid
import com.shishir.staylinked.core.Utils
import java.util.UUID

object Ble {
    val SERVICE_UUID: UUID = UUID.fromString("53544159-4c49-4e4b-4544-000000000001")
    val PARCEL: ParcelUuid = ParcelUuid(SERVICE_UUID)
}

/** Companion side: advertise presence so the hub can measure RSSI.
 *  Hardened for OEMs (ColorOS/MIUI) that silently kill advertising: a fresh
 *  advertiser instance is acquired on every retry, a callback timeout detects
 *  silent kills, and [lastError] is reported so the cause is visible remotely. */
class CompanionAdvertiser(private val ctx: Context) {
    private var advertiser: BluetoothLeAdvertiser? = null
    private var callback: AdvertiseCallback? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null
    var advertising = false
        private set
    /** Human-readable reason for the last failure ("" when healthy). */
    var lastError = ""
        private set

    @SuppressLint("MissingPermission")
    fun start(uid: String) {
        if (advertising) return
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter
        if (adapter == null) { lastError = "no bluetooth adapter"; return }
        if (!adapter.isEnabled) { lastError = "bluetooth off"; return }
        // Re-acquire each time: some OEMs hand back a dead cached instance.
        val adv = adapter.bluetoothLeAdvertiser
        if (adv == null) { lastError = "advertiser unavailable (BLE off?)"; return }
        advertiser = adv
        // BALANCED + medium TX power: low-latency/high-power advertising runs
        // the radio hard 24/7 and is the biggest battery drain on the companion.
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(Ble.PARCEL)
            .addServiceData(Ble.PARCEL, Utils.uidHash(uid))
            .build()
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                advertising = true; lastError = ""
                timeoutRunnable?.let { handler.removeCallbacks(it) }
                android.util.Log.i("SL-BLE", "Companion advertising started")
            }
            override fun onStartFailure(errorCode: Int) {
                advertising = false
                lastError = "errorCode=$errorCode (${advertiseErrorName(errorCode)})"
                timeoutRunnable?.let { handler.removeCallbacks(it) }
                android.util.Log.e("SL-BLE", "Advertise failed: $lastError")
            }
        }
        callback = cb
        // Silent-kill detection: if no callback within 6s, treat as failed so
        // the watchdog retries instead of believing a dead advertiser is live.
        val to = Runnable {
            if (!advertising) {
                lastError = "no callback (OEM silent kill / location off?)"
                android.util.Log.w("SL-BLE", "Advertise timeout: $lastError")
            }
        }
        timeoutRunnable = to
        handler.postDelayed(to, 6000)
        runCatching { adv.startAdvertising(settings, data, cb) }
            .onFailure {
                advertising = false
                lastError = "threw: ${it.message}"
                handler.removeCallbacks(to)
                android.util.Log.e("SL-BLE", "startAdvertising threw (permission?)", it)
            }
    }

    private fun advertiseErrorName(code: Int): String = when (code) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "data too large"
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "too many advertisers"
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "already started"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "internal error"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "unsupported"
        else -> "unknown"
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null
        runCatching { callback?.let { advertiser?.stopAdvertising(it) } }
        callback = null
        advertising = false
    }
}

/**
 * Hub side: smooth RSSI and decide present / away with hysteresis + grace period.
 * Two sources:
 *  - companion advertisements (StayLinked service UUID + uid hash), or
 *  - any specific BLE device tracked by its MAC address.
 */
class HubScanner(private val ctx: Context) {
    companion object {
        /** Stable logical key for companion advertisements (their BLE address rotates). */
        const val COMPANION_KEY = "companion"
    }

    interface Listener {
        fun onRssi(deviceKey: String, rssi: Int, smoothed: Double)
        fun onDeparture(deviceKey: String)
        fun onReturn(deviceKey: String)
    }

    var listener: Listener? = null
    /** State transitions for the UI: "detecting" | "home" | "away". */
    var onState: ((key: String, state: String) -> Unit)? = null
    var threshold: Int = -85
    var graceSeconds: Int = 20
    /**
     * false = Range mode: depart when signal drops below the dBm threshold.
     * true  = Disconnect mode: ignore signal strength; depart only when the
     *         device is lost (no advertisements) for the grace period.
     */
    var disconnectMode: Boolean = false

    /**
     * Per-device state machine. A departure may ONLY fire from PRESENT (the
     * device was confirmed nearby first). UNKNOWN is the startup state: weak
     * signals while approaching home can never trigger a false "leaving".
     */
    private enum class State { UNKNOWN, PRESENT, AWAY }

    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val ema = HashMap<String, Double>()
    private val lastSeen = HashMap<String, Long>()
    private val belowSince = HashMap<String, Long>()
    private val aboveSince = HashMap<String, Long>()
    private val presentSince = HashMap<String, Long>()
    private val state = HashMap<String, State>()
    private var startedAtMs = 0L
    private var uidHash: ByteArray = ByteArray(0)
    private var targetAddress: String? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var ticking = false
    @Volatile private var rawCount = 0
    private var lastDiagMs = 0L
    // Sustained combined presence: brief signal gaps (phone advertisers pause,
    // addresses rotate) must never flip the person to "away" and back.
    private var personAwaySince = 0L
    private var personHomeSince = 0L

    private fun refreshPersonState() {
        val tk = targetAddress ?: COMPANION_KEY
        val now = System.currentTimeMillis()
        val present = state[tk] == State.PRESENT || state[COMPANION_KEY] == State.PRESENT
        val away = isPersonAway(tk)
        when {
            present -> { if (personHomeSince == 0L) personHomeSince = now; personAwaySince = 0L }
            away -> { if (personAwaySince == 0L) personAwaySince = now; personHomeSince = 0L }
            else -> { personHomeSince = 0L; personAwaySince = 0L }
        }
    }

    /** True only after the person has been continuously away for [minMs]. */
    fun isPersonAwaySustained(targetKey: String?, minMs: Long): Boolean {
        if (!isPersonAway(targetKey)) return false
        return personAwaySince > 0 && System.currentTimeMillis() - personAwaySince >= minMs
    }

    /** How long the person has been continuously confirmed home. */
    fun personHomeDurationMs(): Long =
        if (personHomeSince > 0) System.currentTimeMillis() - personHomeSince else 0L

    @SuppressLint("MissingPermission")
    fun start(uid: String, targetAddress: String? = null) {
        this.targetAddress = targetAddress?.uppercase()
        uidHash = Utils.uidHash(uid)
        rawCount = 0; lastDiagMs = 0L
        startedAtMs = System.currentTimeMillis()
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) {
            android.util.Log.w("SL-BLE", "Bluetooth is off — scanner not started")
            return
        }
        scanner = adapter.bluetoothLeScanner ?: return
        // Always listen for StayLinked companion advertisements too: phones hide
        // their real Bluetooth address (rotating private addresses), so a phone
        // picked by address from the scan list is tracked via its app signal.
        val filters = mutableListOf(ScanFilter.Builder().setServiceUuid(Ble.PARCEL).build())
        if (this.targetAddress != null) {
            filters.add(ScanFilter.Builder().setDeviceAddress(this.targetAddress).build())
        }
        // BALANCED, not LOW_LATENCY: this scan runs 24/7 in the foreground
        // service; low-latency keeps the radio at full duty and drains battery.
        // Presence grace periods are tens of seconds, so balanced is plenty.
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setReportDelay(0)
            .build()
        callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val now = System.currentTimeMillis()
                rawCount++
                if (now - lastDiagMs > 15_000L) {
                    lastDiagMs = now
                    android.util.Log.i("SL-BLE", "scan diag: raw=$rawCount keys=${lastSeen.keys} ema=$ema")
                }
                val addr = result.device.address
                val data = result.scanRecord?.getServiceData(Ble.PARCEL)
                val isCompanion = data != null &&
                    data.copyOfRange(0, minOf(8, data.size)).contentEquals(uidHash)
                val key = when {
                    targetAddress != null && addr.equals(targetAddress, ignoreCase = true) -> addr
                    isCompanion -> COMPANION_KEY
                    else -> return
                }
                lastSeen[key] = now
                val prev = ema[key]
                val sm = if (prev == null) result.rssi.toDouble() else prev * 0.7 + result.rssi * 0.3
                ema[key] = sm
                listener?.onRssi(key, result.rssi, sm)
                evaluate(key, sm, now)
            }

            override fun onScanFailed(errorCode: Int) {
                android.util.Log.e("SL-BLE", "Scan failed with error $errorCode")
            }
        }
        runCatching { scanner?.startScan(filters, settings, callback) }
            .onFailure { android.util.Log.e("SL-BLE", "startScan threw", it) }
        android.util.Log.i("SL-BLE", "Scanner started (target=${this.targetAddress ?: "companion ads"})")
        startTick()
    }

    private fun evaluate(key: String, sm: Double, now: Long) {
        // Range mode gates on signal strength; Disconnect mode treats ANY
        // sighting as "connected" and only departs on signal loss (see tick).
        val strongEnough = disconnectMode || sm > threshold + 6
        val tooWeak = !disconnectMode && sm < threshold
        val confirmMs = if (disconnectMode) 10_000L else 20_000L
        when (state[key] ?: State.UNKNOWN) {
            State.UNKNOWN -> {
                // Only a sustained signal proves the device is home. Weak
                // readings (e.g. walking back towards home) never depart.
                if (strongEnough) {
                    val since = presentSince.getOrPut(key) { now }
                    if (now - since >= confirmMs) {
                        state[key] = State.PRESENT
                        presentSince.remove(key); belowSince.remove(key)
                        refreshPersonState()
                        android.util.Log.i("SL-BLE", "$key confirmed PRESENT (sm=${sm.toInt()} dBm, mode=${if (disconnectMode) "disconnect" else "range"})")
                        onState?.invoke(key, "home")
                    }
                } else presentSince.remove(key)
            }
            State.PRESENT -> {
                if (tooWeak) {
                    val since = belowSince.getOrPut(key) { now }
                    if (now - since >= graceSeconds * 1000L) {
                        val homeDur = personHomeDurationMs()
                        state[key] = State.AWAY
                        belowSince.remove(key); aboveSince.remove(key)
                        refreshPersonState()
                        // Only a sustained home stay re-arms a departure; brief
                        // signal flaps must not re-trigger reminders.
                        if (isPersonAway(targetAddress ?: COMPANION_KEY) && homeDur >= 60_000L) {
                            android.util.Log.i("SL-BLE", "$key below ${threshold} dBm for ${graceSeconds}s — departure")
                            onState?.invoke(key, "away")
                            listener?.onDeparture(key)
                        } else {
                            android.util.Log.i("SL-BLE", "$key weak, but person still home via other signal or home too brief — no departure")
                        }
                    }
                } else belowSince.remove(key)
            }
            State.AWAY -> {
                if (strongEnough) {
                    val since = aboveSince.getOrPut(key) { now }
                    if (now - since >= 10_000L) {
                        state[key] = State.PRESENT
                        aboveSince.remove(key)
                        refreshPersonState()
                        android.util.Log.i("SL-BLE", "$key back home — return")
                        onState?.invoke(key, "home")
                        listener?.onReturn(key)
                    }
                } else aboveSince.remove(key)
            }
        }
    }

    /**
     * No-signal backstop. Android throttles BLE scans hard when the screen is
     * off (the host phone runs display-off by design), so a short gap is NOT a
     * departure. Timeouts are screen-aware and long; a device that was never
     * confirmed present only becomes AWAY after the same long silence (covers
     * a hub restart while the user is already out).
     */
    private fun noSignalTimeoutMs(now: Long): Long {
        val screenOn = Utils.screenOn(ctx)
        // Disconnect mode tracks phones whose advertisers pause for long
        // stretches (ColorOS/doze). A real walk-out keeps the app advertising,
        // so a longer silence window is safe and kills false departures.
        return if (disconnectMode) {
            if (screenOn) 180_000L else 360_000L
        } else {
            if (screenOn) 90_000L else 240_000L
        }
    }

    private fun startTick() {
        if (ticking) return
        ticking = true
        handler.postDelayed(object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                val timeout = noSignalTimeoutMs(now)
                val keys = (lastSeen.keys + state.keys).toSet()
                for (key in keys) {
                    val st = state[key] ?: State.UNKNOWN
                    if (st == State.AWAY) continue
                    val seen = lastSeen[key] ?: startedAtMs
                    if (now - seen <= timeout) continue
                    val lastRssi = ema[key]
                    if (st == State.PRESENT) {
                        // Range mode: a real walk-out weakens gradually. If the last
                        // reading was still STRONG, silence = advertiser/scan throttling,
                        // NOT a departure — stay PRESENT (no false notification).
                        if (!disconnectMode && lastRssi != null && lastRssi >= threshold + 10) continue
                        val homeDur = personHomeDurationMs()
                        state[key] = State.AWAY
                        belowSince.remove(key)
                        refreshPersonState()
                        val tk = targetAddress ?: COMPANION_KEY
                        // The tracked phone's BLE address rotates: this MAC key can
                        // starve while the SAME phone is still seen under the
                        // companion key. Never notify while any signal says home.
                        if (isPersonAway(tk) && homeDur >= 60_000L) {
                            android.util.Log.i("SL-BLE", "No signal from $key for ${timeout / 1000}s (last=${lastRssi?.toInt()} dBm) — departure")
                            onState?.invoke(key, "away")
                            listener?.onDeparture(key)
                        } else {
                            android.util.Log.i("SL-BLE", "$key silent, but person home via other signal or home <60s — no departure")
                        }
                    } else {
                        // UNKNOWN since startup with total silence: assume away so
                        // motion alerts work, but NEVER send a departure reminder
                        // from an unconfirmed state (hub may have restarted at home).
                        state[key] = State.AWAY
                        presentSince.remove(key)
                        refreshPersonState()
                        android.util.Log.i("SL-BLE", "No signal from $key since start — assuming away (silent)")
                        onState?.invoke(key, "away")
                    }
                }
                handler.postDelayed(this, 5000L)
            }
        }, 5000L)
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { callback?.let { scanner?.stopScan(it) } }
        callback = null
        ticking = false
        targetAddress = null
        handler.removeCallbacksAndMessages(null)
        ema.clear(); lastSeen.clear(); belowSince.clear(); aboveSince.clear()
        presentSince.clear(); state.clear()
    }

    fun isAway(key: String): Boolean = state[key] == State.AWAY
    fun isPresent(key: String): Boolean = state[key] == State.PRESENT

    /**
     * Combined presence verdict for the tracked person. In device mode the
     * phone's BLE address rotates, so the live signal may arrive under the
     * companion key instead of the MAC key. The person is HOME if either
     * signal confirms PRESENT; AWAY only when a signal actually says AWAY
     * and none says PRESENT. Unknown-everywhere = not yet away (no spam).
     */
    fun isPersonAway(targetKey: String?): Boolean {
        if (targetKey != null && state[targetKey] == State.PRESENT) return false
        if (state[COMPANION_KEY] == State.PRESENT) return false
        if (targetKey != null && state[targetKey] == State.AWAY) return true
        if (state[COMPANION_KEY] == State.AWAY) return true
        return false
    }
    fun currentRssi(key: String): Double? = ema[key]
}

/** A nearby BLE device found during setup scanning. */
data class DiscoveredDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val bonded: Boolean = false
)

/**
 * Short unfiltered scan used by the Presence setup screen to list nearby
 * BLE devices so the user can pick which one to track.
 */
class DeviceDiscovery(private val ctx: Context) {
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val found = LinkedHashMap<String, DiscoveredDevice>()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    var onUpdate: ((List<DiscoveredDevice>) -> Unit)? = null

    @SuppressLint("MissingPermission")
    fun start(durationMs: Long = 12_000L) {
        stop()
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) return
        // Already-paired devices are useful candidates too.
        runCatching {
            adapter.bondedDevices?.forEach { d ->
                found[d.address] = DiscoveredDevice(d.name ?: "Paired device", d.address, 0, bonded = true)
            }
        }
        emit()
        scanner = adapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .build()
        callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val addr = result.device.address
                val name = runCatching { result.scanRecord?.deviceName ?: result.device.name }.getOrNull()
                val prev = found[addr]
                found[addr] = DiscoveredDevice(
                    name = name ?: prev?.name ?: "Unknown device",
                    address = addr,
                    rssi = result.rssi,
                    bonded = prev?.bonded ?: false
                )
                emit()
            }
        }
        runCatching { scanner?.startScan(emptyList(), settings, callback) }
        handler.postDelayed({ stop() }, durationMs)
    }

    private fun emit() {
        onUpdate?.invoke(found.values.sortedByDescending { it.rssi })
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        runCatching { callback?.let { scanner?.stopScan(it) } }
        callback = null
    }
}