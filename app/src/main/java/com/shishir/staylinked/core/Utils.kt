package com.shishir.staylinked.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.Settings
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object Utils {
    @SuppressLint("HardwareIds")
    fun deviceId(ctx: Context): String {
        return Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
    }

    fun uidHash(uid: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).copyOfRange(0, 8)

    /** Some phones deliver no BLE scan results while Location is off (OEM quirk). */
    fun locationEnabled(ctx: Context): Boolean = runCatching {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        if (android.os.Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
        else lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ||
            lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
    }.getOrDefault(true)

    /** BLE scans are throttled hard while the screen is off — timeouts adapt to this. */
    fun screenOn(ctx: Context): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        pm.isInteractive
    }.getOrDefault(true)

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    fun batteryPct(ctx: Context): Int {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    /** wifi | cellular | weak | offline */
    fun networkClass(ctx: Context): String {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                if ((caps.linkDownstreamBandwidthKbps) < 2000) "weak" else "cellular"
            else -> "weak"
        }
    }

    fun fmtTime(d: Date?): String =
        if (d == null) "—" else SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(d)

    fun fmtSize(bytes: Long): String = when {
        bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    fun deviceName(): String = android.os.Build.MODEL ?: "Android"
}