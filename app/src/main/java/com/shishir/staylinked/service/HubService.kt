package com.shishir.staylinked.service

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.ble.HubScanner
import com.shishir.staylinked.camera.CameraEngine
import com.shishir.staylinked.camera.ClipUploader
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.*
import com.shishir.staylinked.fcm.Notifier
import com.shishir.staylinked.media.AlarmPlayer
import com.shishir.staylinked.rtc.RtcHub
import com.shishir.staylinked.weather.WeatherAdvisor
import com.shishir.staylinked.weather.WeatherClient
import com.shishir.staylinked.wol.WolSender
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

class HubService : LifecycleService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default +
        kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            android.util.Log.e("SL-Hub", "Unhandled coroutine error", e)
            com.shishir.staylinked.core.CrashReporter.report(e)
        })
    private var uid = ""
    private var myId = ""
    private var settings = SettingsDoc()
    private var reminders = listOf<Reminder>()
    private var devices = listOf<DeviceInfo>()
    private var camera: CameraEngine? = null
    private var rtcHub: RtcHub? = null
    private var scanner: HubScanner? = null
    private var alarm: AlarmPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var heartbeat: Job? = null
    private var lastDepartureMs = 0L
    private var lastMotionNotifyMs = 0L
    private var cameraStarted = false
    private var cameraStarting = false
    private var cameraStartedAt = 0L
    private var lastCameraStopAt = 0L
    private var cameraTransition: Job? = null
    private var cameraCooldownUntil = 0L
    private var halWarned = false
    private var watchEnabled = false
    private var liveSessions = 0
    private var scannerMode = ""
    private var locationWarned = false
    private val handledCmds = mutableSetOf<String>()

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

        startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "staylinked:hub").apply { acquire(12 * 3600 * 1000L) }

        camera = CameraEngine(this, this).also { cam ->
            cam.onMotion = {
                val now = System.currentTimeMillis()
                if (now - lastMotionNotifyMs > 30_000) {
                    lastMotionNotifyMs = now
                    scope.launch {
                        runCatching {
                            Repo.addEvent(uid, EventDoc(type = "motion", deviceId = myId, deviceName = deviceName()))
                        }
                    }
                }
            }
            cam.onClipReady = { file, dur ->
                scope.launch {
                    ClipUploader.upload(this@HubService, uid, myId, deviceName(), file, dur,
                        cam.prefs.aspect, cam.prefs.quality)
                }
            }
            // Motion alerts + auto clips only when the tracked person is AWAY.
            // While they're home (or presence not yet confirmed), the camera
            // stays silent — no "motion" spam from the person living there.
            cam.motionGate = {
                // Sustained away only: a brief signal flap must never open the
                // camera and spam motion alerts while the person is home.
                !settings.presence.enabled || scanner?.isPersonAwaySustained(trackedKey(), 30_000L) == true
            }
            // HAL crash loop: unbind, cool down, retry with safer stream caps.
            cam.onFatalError = {
                scope.launch {
                    android.util.Log.e("SL-Hub", "Camera HAL failing repeatedly — backing off 60s (safe mode)")
                    runCatching { stopCamera() }
                    cameraCooldownUntil = System.currentTimeMillis() + 60_000
                    if (!halWarned) {
                        halWarned = true
                        Notifier.showSimple(this@HubService, Notifier.CH_GENERAL, "Camera recovering",
                            "This phone's camera driver rejected the stream. Retrying with safer settings in a minute.")
                    }
                    delay(60_000)
                    reconcileCamera()
                }
            }
        }
        alarm = AlarmPlayer(this)
        rtcHub = RtcHub(this, uid, myId, scope, camera!!,
            onLiveStart = { scope.launch { onLiveSessionStart() } },
            onLiveEnd = { scope.launch { onLiveSessionEnd() } },
            turnProvider = { settings.turn })
        scanner = HubScanner(this).also { s ->
            s.onState = { k, st ->
                RssiBus.lastState = st; RssiBus.lastStateKey = k
                // Home/away flips decide whether the motion camera may run.
                reconcileCamera()
            }
            s.listener = object : HubScanner.Listener {
                override fun onRssi(deviceKey: String, rssi: Int, smoothed: Double) {
                    RssiBus.publish(deviceKey, rssi, smoothed)
                }
                override fun onDeparture(deviceKey: String) { this@HubService.onDeparture(deviceKey) }
                override fun onReturn(deviceKey: String) {
                    scope.launch {
                        runCatching {
                            Repo.addEvent(uid, EventDoc(type = "return", deviceId = myId, deviceName = deviceName()))
                        }
                    }
                }
            }
        }

        scope.launch { Repo.settingsFlow(uid).collectLatest { s -> onSettings(s) } }
        scope.launch { Repo.remindersFlow(uid).collectLatest { r -> reminders = r } }
        scope.launch { Repo.devicesFlow(uid).collectLatest { list ->
            devices = list
            val me = list.firstOrNull { it.id == myId }
            watchEnabled = me?.cameraEnabled == true
            reconcileCamera()
        } }
        scope.launch { Repo.commandsFlow(uid, myId).collectLatest { cmds ->
            cmds.forEach { if (handledCmds.add(it.id)) handleCommand(it) }
        } }
        scope.launch { Repo.incomingSessionsFlow(uid, myId).collectLatest { sessions ->
            sessions.forEach { rtcHub?.handleSession(it) }
        } }
        // Sessions left over from a previous run (e.g. after a crash) can never
        // connect again — mark them ended so companions don't hang on them.
        scope.launch { runCatching { Repo.endStaleSessions(uid, myId) } }

        heartbeat = scope.launch {
            while (isActive) {
                runCatching { Repo.heartbeat(uid, myId, Utils.batteryPct(this@HubService)) }
                // Re-evaluate the sustained-away camera gate periodically, not
                // only on state flips (the 30s threshold can elapse silently).
                reconcileCamera()
                delay(30_000)
            }
        }
        scope.launch { runCatching { Repo.setOnline(uid, myId, true) } }
        return START_STICKY
    }

    private fun deviceName(): String =
        devices.firstOrNull { it.id == myId }?.name ?: Utils.deviceName()

    private fun startForegroundCompat(type: Int) {
        val notif = Notifier.serviceNotification(this, "Watching your home")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1001, notif, type)
        else startForeground(1001, notif)
    }

    private suspend fun startCamera() {
        try {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Notifier.showSimple(this, Notifier.CH_GENERAL, "Camera permission needed",
                    "Open StayLinked (Host mode) and grant camera permission to enable watching.")
                return
            }
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1001, Notifier.serviceNotification(this, "Camera watching for motion"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            }
            camera?.start(settings.camera)
            // The live video source must be re-attached after every camera
            // start, otherwise a restart leaves the feed black.
            camera?.let { rtcHub?.attachCamera(it) }
            cameraStarted = true
            cameraStartedAt = System.currentTimeMillis()
            android.util.Log.i("SL-Hub", "Camera started (watch=$watchEnabled live=$liveSessions)")
        } catch (e: Throwable) {
            android.util.Log.e("SL-Hub", "Camera start failed", e)
            com.shishir.staylinked.core.CrashReporter.report(e)
            runCatching { startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
            Notifier.showSimple(this, Notifier.CH_GENERAL, "Camera paused",
                "Open StayLinked (Host mode) once to resume the camera (Android background restriction).")
        }
    }

    private fun stopCamera() {
        runCatching { camera?.setTorch(false) }
        camera?.stop()
        cameraStarted = false
        lastCameraStopAt = System.currentTimeMillis()
        startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /**
     * Motion watch may run only when: Camera watch is on, motion detection is
     * enabled, AND the tracked person is confirmed away (or presence detection
     * is disabled). While they're home the camera stays fully closed.
     */
    private fun motionWatchActive(): Boolean =
        watchEnabled && settings.camera.motionEnabled &&
            (!settings.presence.enabled || scanner?.isPersonAwaySustained(trackedKey(), 30_000L) == true)

    /**
     * Camera runs for an active live view, or for motion watch while away.
     * Some camera HALs (e.g. this Motorola) hang if unbound immediately after
     * binding, which then blocks the main thread (ANR). Guard with a minimum
     * run time before closing and a short gap before reopening.
     */
    @Synchronized
    private fun reconcileCamera() {
        val want = liveSessions > 0 || motionWatchActive()
        if (want) {
            cameraTransition?.cancel(); cameraTransition = null
            if (!cameraStarted && !cameraStarting) {
                val now = System.currentTimeMillis()
                val wait = maxOf(cameraCooldownUntil - now,
                    if (lastCameraStopAt > 0) MIN_CAMERA_GAP_MS - (now - lastCameraStopAt) else 0L)
                if (wait > 0) {
                    cameraTransition = scope.launch { delay(wait); reconcileCamera() }
                    return
                }
                cameraStarting = true
                scope.launch {
                    try { startCamera() } finally { cameraStarting = false }
                }
            }
        } else if (cameraStarted) {
            val run = System.currentTimeMillis() - cameraStartedAt
            if (run >= MIN_CAMERA_RUN_MS) {
                android.util.Log.i("SL-Hub", "Camera closed (home or motion detection off)")
                stopCamera()
            } else if (cameraTransition == null) {
                cameraTransition = scope.launch { delay(MIN_CAMERA_RUN_MS - run); reconcileCamera() }
            }
        }
    }

    @Synchronized
    private fun onLiveSessionStart() {
        liveSessions++
        reconcileCamera()
    }

    @Synchronized
    private fun onLiveSessionEnd() {
        if (liveSessions > 0) liveSessions--
        // Ending the live view must also silence everything it switched on:
        // torch and alarm never stay on after the companion hangs up. Run the
        // torch switch async — it can take a moment and must never delay the
        // camera unbind below.
        if (liveSessions == 0) {
            val cam = camera
            scope.launch { runCatching { cam?.setTorch(false) } }
            runCatching { alarm?.stop() }
        }
        reconcileCamera()
    }

    private fun onSettings(s: SettingsDoc) {
        val camChanged = s.camera != settings.camera
        settings = s
        if (camChanged) camera?.applyPrefs(s.camera)
        applyPresence(s.presence)
        reconcileCamera()
    }

    /** Configure the BLE scanner from the Presence setup (companion phones or a specific device). */
    private fun applyPresence(p: PresencePrefs) {
        val s = scanner ?: return
        s.threshold = p.threshold
        s.graceSeconds = p.graceSeconds
        s.disconnectMode = p.disconnectMode
        if (p.enabled && !Utils.locationEnabled(this) && !locationWarned) {
            locationWarned = true
            Notifier.showSimple(this, Notifier.CH_GENERAL, "Location is off — detection paused",
                "This phone needs Location turned on to receive Bluetooth signals. Open Presence setup in StayLinked.")
        }
        val mode = when {
            !p.enabled -> ""
            p.source == "device" && p.deviceAddress.isNotBlank() -> "device:${p.deviceAddress.uppercase()}"
            else -> "companion"
        } + if (p.disconnectMode) ":disconnect" else ":range"
        if (mode == scannerMode) return
        scannerMode = mode
        s.stop()
        when {
            mode.startsWith("companion") -> s.start(uid, null)
            mode.startsWith("device:") -> s.start(uid, mode.removePrefix("device:").removeSuffix(":disconnect").removeSuffix(":range"))
        }
    }

    /** Which BLE key represents the tracked person (per Presence setup). */
    private fun trackedKey(): String {
        val p = settings.presence
        return if (p.source == "device" && p.deviceAddress.isNotBlank())
            p.deviceAddress.uppercase() else HubScanner.COMPANION_KEY
    }

    private fun onDeparture(deviceKey: String) {
        val now = System.currentTimeMillis()
        // One reminder burst per trip — never repeat within 10 minutes.
        if (now - lastDepartureMs < 600_000) return
        lastDepartureMs = now
        android.util.Log.i("SL-Hub", "Departure detected for $deviceKey — notifying companions")
        scope.launch {
            val tips = if (settings.weather.enabled) {
                val w = WeatherClient.fetch(settings.weather)
                if (w != null) WeatherAdvisor.tips(w, settings.weather.rules) else emptyList()
            } else emptyList()
            val active = reminders.filter { it.enabled && it.activeNow() }
            android.util.Log.i("SL-Hub", "Active checklists for this departure: ${active.size}/${reminders.size}")
            if (active.isEmpty()) {
                runCatching {
                    Repo.addEvent(uid, EventDoc(type = "departure", deviceId = myId, deviceName = deviceName(),
                        data = mapOf("title" to "You're heading out", "items" to "", "snooze" to "0",
                            "tips" to tips.joinToString("\n"))))
                }
            } else active.forEach { r ->
                runCatching {
                    Repo.addEvent(uid, EventDoc(type = "departure", deviceId = myId, deviceName = deviceName(),
                        data = mapOf(
                            "title" to r.title.ifBlank { "Did you take everything?" },
                            "items" to r.items.joinToString("|"),
                            "snooze" to r.snoozeMinutes.toString(),
                            "tips" to if (r.weatherTips) tips.joinToString("\n") else ""
                        )))
                }
            }
        }
    }

    private fun handleCommand(cmd: CommandEvent) {
        scope.launch {
            val result = try {
                when (cmd.type) {
                    "camera_on" -> { Repo.updateDevice(uid, myId, mapOf("cameraEnabled" to true)); "ok" }
                    "camera_off" -> { Repo.updateDevice(uid, myId, mapOf("cameraEnabled" to false)); "ok" }
                    "flash_on" -> if (camera?.setTorch(true) == true) "ok" else "error: torch unavailable"
                    "flash_off" -> if (camera?.setTorch(false) == true) "ok" else "error: torch unavailable"
                    "alarm_on" -> { alarm?.start(); "ok" }
                    "alarm_off" -> { alarm?.stop(); "ok" }
                    "clip_now" -> { camera?.startClip(settings.camera.clipSeconds); "ok" }
                    "wol" -> {
                        val t = settings.wolTargets.firstOrNull { it.id == cmd.payload["targetId"] }
                            ?: WolTarget(mac = cmd.payload["mac"] ?: "", ip = cmd.payload["ip"] ?: "255.255.255.255",
                                port = cmd.payload["port"]?.toIntOrNull() ?: 9)
                        if (WolSender.wake(t)) "sent" else "failed"
                    }
                    "ping" -> "battery=${Utils.batteryPct(this@HubService)} net=${Utils.networkClass(this@HubService)}"
                    else -> "ignored"
                }
            } catch (e: Exception) { "error: ${e.message}" }
            runCatching { Repo.completeCommand(uid, cmd.id, result) }
        }
    }

    override fun onDestroy() {
        scope.launch { runCatching { Repo.setOnline(uid, myId, false) } }
        heartbeat?.cancel()
        scanner?.stop()
        rtcHub?.closeAll()
        camera?.stop()
        alarm?.stop()
        runCatching { wakeLock?.release() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        private const val MIN_CAMERA_RUN_MS = 8_000L
        private const val MIN_CAMERA_GAP_MS = 3_000L
        fun start(ctx: Context) {
            val i = Intent(ctx, HubService::class.java)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, HubService::class.java).setAction(ACTION_STOP))
        }
    }
}

/** Live RSSI readings for the calibration UI. */
object RssiBus {
    private val listeners = mutableSetOf<(String, Int, Double) -> Unit>()
    @Volatile var lastKey: String = ""
    @Volatile var lastRssi: Int = 0
    @Volatile var lastSmoothed: Double = 0.0
    @Volatile var lastState: String = "detecting"   // detecting | home | away
    @Volatile var lastStateKey: String = ""

    fun publish(key: String, rssi: Int, smoothed: Double) {
        lastKey = key; lastRssi = rssi; lastSmoothed = smoothed
        listeners.toList().forEach { it(key, rssi, smoothed) }
    }
    fun add(l: (String, Int, Double) -> Unit) { listeners.add(l) }
    fun remove(l: (String, Int, Double) -> Unit) { listeners.remove(l) }
}