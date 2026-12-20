package com.shishir.staylinked.data.model

import com.google.firebase.Timestamp
import java.util.Date

data class DeviceInfo(
    val id: String = "",
    val uid: String = "",
    val role: String = "",            // "main" | "companion"
    val name: String = "",
    val model: String = "",
    val appVersion: String = "",
    val online: Boolean = false,
    val lastSeen: Date? = null,
    val fcmToken: String = "",
    val allowAll: Boolean = true,     // grant control to all counterpart devices
    val allowed: List<String> = emptyList(),
    val cameraEnabled: Boolean = false,
    val battery: Int = -1,
    val bleMac: String = ""
)

data class Reminder(
    val id: String = "",
    val title: String = "",
    val items: List<String> = emptyList(),
    val enabled: Boolean = true,
    val rssiThreshold: Int = -85,     // dBm; below this = leaving
    val graceSeconds: Int = 20,
    val snoozeMinutes: Int = 0,       // 0 = ask once only
    val weatherTips: Boolean = true,
    // Optional time window: only remind during these days/hours
    // (e.g. class days 08:00–14:00 → "student ID, glasses").
    val scheduleEnabled: Boolean = false,
    val days: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),  // ISO: 1=Mon … 7=Sun
    val startMinute: Int = 0,         // minutes from midnight
    val endMinute: Int = 1439
) {
    /** True if this checklist applies right now (schedule off = always). */
    fun activeNow(now: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        if (!scheduleEnabled) return true
        val iso = ((now.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7) + 1
        if (iso !in days) return false
        val min = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        return if (startMinute <= endMinute) min in startMinute..endMinute
        else min >= startMinute || min <= endMinute   // overnight window
    }
}

data class ClipMeta(
    val id: String = "",
    val hubId: String = "",
    val hubName: String = "",
    val path: String = "",
    val createdAt: Date = Date(),
    val expiresAt: Date = Date(),
    val durationSec: Int = 10,
    val aspect: String = "16:9",
    val quality: String = "auto",
    val sizeBytes: Long = 0,
    val storage: String = "firestore",  // firestore | gofile
    val gofileId: String = "",
    val gofileUrl: String = ""
)

data class CommandEvent(
    val id: String = "",
    val from: String = "",
    val to: String = "",              // device id or "all"
    val type: String = "",
    val payload: Map<String, String> = emptyMap(),
    val createdAt: Date = Date(),
    val status: String = "pending",   // pending | done | failed
    val result: String = ""
)

data class EventDoc(
    val id: String = "",
    val type: String = "",            // departure | return | motion | clip | info
    val deviceId: String = "",
    val deviceName: String = "",
    val createdAt: Date = Date(),
    val data: Map<String, String> = emptyMap(),
    val ack: Boolean = false
)

data class SessionDoc(
    val id: String = "",
    val hubId: String = "",
    val companionId: String = "",
    val status: String = "offering",  // offering | active | ended
    val offerType: String = "",
    val offerSdp: String = "",
    val answerType: String = "",
    val answerSdp: String = "",
    val quality: String = "auto",
    val aspect: String = "16:9",
    val talk: Boolean = false,
    val createdAt: Date = Date()
)

data class IceCandidateDoc(
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = ""
)

data class WolTarget(
    val id: String = "",
    val name: String = "My Laptop",
    val mac: String = "",
    val ip: String = "255.255.255.255",
    val port: Int = 9
)

data class CameraPrefs(
    val quality: String = "auto",     // auto | sd | hd | fhd
    val aspect: String = "16:9",      // 16:9 | 9:16 | 1:1 | 4:3
    val clipSeconds: Int = 10,
    val motionSensitivity: Int = 5,   // 1..10
    val motionCooldownSec: Int = 15,
    val continuous: Boolean = false,
    val recordAudio: Boolean = true,
    val fps: Int = 30,
    // When off, the camera never runs on its own — it only opens while
    // someone is actively watching the live feed.
    val motionEnabled: Boolean = true
)

/**
 * TURN relay config so live view works across different networks
 * (strict NAT / mobile data). Shared by both phones via settings.
 * Option A: free metered.ca account (50 GB/month, no card) — app name + API key.
 * Option B: any manual TURN server (url + username + password).
 */
data class TurnPrefs(
    val meteredApp: String = "",
    val meteredKey: String = "",
    val url: String = "",
    val username: String = "",
    val password: String = ""
)

data class WeatherPrefs(
    val enabled: Boolean = true,
    val provider: String = "open-meteo", // open-meteo | owm
    val owmKey: String = "",
    val lat: Double = 23.8103,
    val lon: Double = 90.4125,
    val locationName: String = "Dhaka",
    val rules: Map<String, Boolean> = mapOf(
        "umbrella" to true, "heat" to true, "cold" to true,
        "uv" to true, "wind" to true, "storm" to true
    )
)

data class PresencePrefs(
    val enabled: Boolean = true,
    val source: String = "companion",   // companion = your phone(s) running StayLinked; device = any BLE device by address
    val deviceAddress: String = "",
    val deviceName: String = "",
    val threshold: Int = -85,           // dBm; below this = leaving
    val graceSeconds: Int = 20,
    val disconnectMode: Boolean = false // false = dBm range; true = notify when device disconnects
)

data class SettingsDoc(
    val theme: String = "system",     // system | light | dark
    val camera: CameraPrefs = CameraPrefs(),
    val weather: WeatherPrefs = WeatherPrefs(),
    val wolTargets: List<WolTarget> = emptyList(),
    val presence: PresencePrefs = PresencePrefs(),
    val autoUpdateCheck: Boolean = true,
    val notifyClips: Boolean = true,
    val notifyMotion: Boolean = true,
    val notifyDeparture: Boolean = true,
    val standbyClock: Boolean = true,
    val turn: TurnPrefs = TurnPrefs(),
    val clipStorage: String = "firebase",  // firebase | gofile
    val gofileToken: String = "",
    val updatedAt: Date = Date()
)