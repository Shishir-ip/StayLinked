package com.shishir.staylinked.service

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.lifecycle.LifecycleService
import com.shishir.staylinked.ble.CompanionAdvertiser
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.EventDoc
import com.shishir.staylinked.data.model.SettingsDoc
import com.shishir.staylinked.fcm.Notifier
import com.shishir.staylinked.reminder.ReminderScheduler
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.util.Date

class CompanionService : LifecycleService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default +
        kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            android.util.Log.e("SL-Companion", "Unhandled coroutine error", e)
            com.shishir.staylinked.core.CrashReporter.report(e)
        })
    private var uid = ""
    private var myId = ""
    private var settings = SettingsDoc()
    private var advertiser: CompanionAdvertiser? = null
    private var heartbeat: Job? = null
    private val handled = mutableSetOf<String>()
    private var lastMotionNotify = 0L
    private val startedAt = Date()

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val u = Repo.uid
        if (u == null) { stopSelf(); return START_NOT_STICKY }
        if (uid.isNotEmpty()) return START_STICKY
        uid = u
        myId = Utils.deviceId(this)

        val notif = Notifier.serviceNotification(this, "Linked to your home")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1002, notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else startForeground(1002, notif)

        advertiser = CompanionAdvertiser(this).apply { start(uid) }
        scope.launch {
            delay(2500)
            runCatching {
                Repo.updateDevice(uid, myId, mapOf("advertising" to (advertiser?.advertising == true)))
            }
        }
        // Some OEMs (ColorOS/MIUI…) silently kill BLE advertising while the
        // service lives on. Watchdog: retry when dead, refresh every 5 min.
        scope.launch {
            var ticks = 0
            while (isActive) {
                delay(30_000)
                ticks++
                val a = advertiser ?: continue
                if (!a.advertising || ticks % 10 == 0) {
                    android.util.Log.i("SL-BLE", "Advertiser watchdog: refresh (advertising=${a.advertising} err=${a.lastError})")
                    a.stop()
                    a.start(uid)
                    delay(6500)
                    runCatching {
                        Repo.updateDevice(uid, myId, mapOf(
                            "advertising" to a.advertising,
                            "advertiseError" to a.lastError,
                            "locationOn" to Utils.locationEnabled(this@CompanionService)
                        ))
                    }
                }
            }
        }

        scope.launch { Repo.settingsFlow(uid).collectLatest { settings = it } }
        scope.launch {
            Repo.eventsFlow(uid, startedAt).collectLatest { events ->
                events.sortedBy { it.createdAt }.forEach { e ->
                    if (handled.add(e.id)) handleEvent(e)
                }
            }
        }
        scope.launch {
            Repo.commandsFlow(uid, myId).collectLatest { cmds ->
                cmds.forEach { cmd ->
                    if (cmd.type == "notify") {
                        Notifier.showSimple(this@CompanionService, Notifier.CH_GENERAL,
                            cmd.payload["title"] ?: "StayLinked", cmd.payload["body"] ?: "")
                    }
                    runCatching { Repo.completeCommand(uid, cmd.id) }
                }
            }
        }
        heartbeat = scope.launch {
            while (isActive) {
                runCatching { Repo.heartbeat(uid, myId, Utils.batteryPct(this@CompanionService)) }
                delay(30_000)
            }
        }
        scope.launch { runCatching { Repo.setOnline(uid, myId, true) } }
        return START_STICKY
    }

    private fun handleEvent(e: EventDoc) {
        when (e.type) {
            "departure" -> {
                if (!settings.notifyDeparture) return
                val title = e.data["title"] ?: "Did you take everything?"
                val items = (e.data["items"] ?: "").split("|").filter { it.isNotBlank() }
                val tips = (e.data["tips"] ?: "").split("\n").filter { it.isNotBlank() }
                val snooze = e.data["snooze"]?.toIntOrNull() ?: 0
                val full = items + tips
                val notifId = e.id.hashCode() and 0x7FFFFFFF
                Notifier.showReminder(this, e.id, title, full.ifEmpty { listOf("Check your belongings") }, snooze, notifId)
                if (snooze > 0) ReminderScheduler.schedule(this, e.id, title, full, snooze, notifId)
            }
            "clip" -> if (settings.notifyClips)
                Notifier.showClip(this, e.data["hubName"] ?: e.deviceName, e.data["clipId"] ?: e.id)
            "motion" -> {
                val now = System.currentTimeMillis()
                if (settings.notifyMotion && now - lastMotionNotify > 30_000) {
                    lastMotionNotify = now
                    Notifier.showMotion(this, e.deviceName)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.launch { runCatching { Repo.setOnline(uid, myId, false) } }
        heartbeat?.cancel()
        advertiser?.stop()
        ReminderScheduler.cancelAll()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        fun start(ctx: Context) {
            androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, CompanionService::class.java))
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, CompanionService::class.java).setAction(ACTION_STOP))
        }
    }
}