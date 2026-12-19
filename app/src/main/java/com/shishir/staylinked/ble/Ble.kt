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

/** Companion side: advertise presence so the hub can measure RSSI. */
class CompanionAdvertiser(private val ctx: Context) {
    private var advertiser: BluetoothLeAdvertiser? = null
    private var callback: AdvertiseCallback? = null
    var advertising = false
        private set

    @SuppressLint("MissingPermission")
    fun start(uid: String) {
        if (advertising) return
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) return
        advertiser = adapter.bluetoothLeAdvertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(Ble.PARCEL)
            .addServiceData(Ble.PARCEL, Utils.uidHash(uid))
            .build()
        callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) { advertising = true }
            override fun onStartFailure(errorCode: Int) { advertising = false }
        }
        runCatching { advertiser?.startAdvertising(settings, data, callback) }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { callback?.let { advertiser?.stopAdvertising(it) } }
        callback = null
        advertising = false
    }
}

/**
 * Hub side: scan for the user's companion(s), smooth RSSI and
 * decide present / away with hysteresis + grace period.
 */
class HubScanner(private val ctx: Context) {
    interface Listener {
        fun onRssi(deviceKey: String, rssi: Int, smoothed: Double)
        fun onDeparture(deviceKey: String)
        fun onReturn(deviceKey: String)
    }

    var listener: Listener? = null
    var threshold: Int = -85
    var graceSeconds: Int = 20

    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val ema = HashMap<String, Double>()
    private val lastSeen = HashMap<String, Long>()
    private val belowSince = HashMap<String, Long>()
    private val aboveSince = HashMap<String, Long>()
    private val away = HashMap<String, Boolean>()
    private var uidHash: ByteArray = ByteArray(0)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var ticking = false

    @SuppressLint("MissingPermission")
    fun start(uid: String) {
        uidHash = Utils.uidHash(uid)
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) return
        scanner = adapter.bluetoothLeScanner ?: return
        val filters = listOf(
            ScanFilter.Builder().setServiceUuid(Ble.PARCEL).build()
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .build()
        callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val data = result.scanRecord?.getServiceData(Ble.PARCEL) ?: return
                if (!data.copyOfRange(0, minOf(8, data.size)).contentEquals(uidHash)) return
                val key = result.device.address
                val now = System.currentTimeMillis()
                lastSeen[key] = now
                val prev = ema[key]
                val sm = if (prev == null) result.rssi.toDouble() else prev * 0.7 + result.rssi * 0.3
                ema[key] = sm
                listener?.onRssi(key, result.rssi, sm)
                evaluate(key, sm, now)
            }
        }
        runCatching { scanner?.startScan(filters, settings, callback) }
        startTick()
    }

    private fun evaluate(key: String, sm: Double, now: Long) {
        val isAway = away[key] ?: false
        if (!isAway) {
            if (sm < threshold) {
                val since = belowSince.getOrPut(key) { now }
                if (now - since >= graceSeconds * 1000L) {
                    away[key] = true; belowSince.remove(key); aboveSince.remove(key)
                    listener?.onDeparture(key)
                }
            } else belowSince.remove(key)
        } else {
            if (sm > threshold + 6) {
                val since = aboveSince.getOrPut(key) { now }
                if (now - since >= 8000L) {
                    away[key] = false; aboveSince.remove(key)
                    listener?.onReturn(key)
                }
            } else aboveSince.remove(key)
        }
    }

    /** No advertisements for 20s while previously present => out of range. */
    private fun startTick() {
        if (ticking) return
        ticking = true
        handler.postDelayed(object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                for ((key, seen) in lastSeen.toMap()) {
                    val isAway = away[key] ?: false
                    if (!isAway && now - seen > 20_000L) {
                        away[key] = true
                        listener?.onDeparture(key)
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
        handler.removeCallbacksAndMessages(null)
        ema.clear(); lastSeen.clear(); belowSince.clear(); aboveSince.clear(); away.clear()
    }

    fun isAway(key: String): Boolean = away[key] ?: false
    fun currentRssi(key: String): Double? = ema[key]
}