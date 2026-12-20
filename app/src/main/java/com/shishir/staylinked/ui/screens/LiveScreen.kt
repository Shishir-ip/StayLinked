package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.model.DeviceInfo
import com.shishir.staylinked.rtc.RtcCompanion
import com.shishir.staylinked.rtc.RtcCore
import com.shishir.staylinked.rtc.RtcRecorder
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.ui.theme.AlertRed
import com.shishir.staylinked.ui.theme.LiveGreen
import com.shishir.staylinked.ui.theme.WarnAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun LiveScreen(vm: AppViewModel, nav: NavController) {
    val devices by vm.devices.collectAsState()
    val hubs = devices.filter { it.role == "main" }
    var selected by remember { mutableStateOf<DeviceInfo?>(null) }
    val hub = selected ?: hubs.firstOrNull { it.online } ?: hubs.firstOrNull()

    SlScreen("Live view", "Watch your home phone's camera in real time.", nav) {
        if (hub == null) {
            EmptyState(Icons.Rounded.VideocamOff, "No home phone", "Set up StayLinked in Host mode on your spare phone first.")
            return@SlScreen
        }
        if (hubs.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                hubs.forEach { h ->
                    SlChip(h.name + if (h.online) "" else " (offline)", active = h.id == hub.id) { selected = h }
                }
            }
        }
        key(hub.id) { LiveSession(vm, hub) }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun LiveSession(vm: AppViewModel, hub: DeviceInfo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = vm.user.value?.uid ?: return
    val myId = remember { Utils.deviceId(vm.getApplication()) }
    val settings by vm.settings.collectAsState()

    var state by remember { mutableStateOf("idle") }
    var flash by remember { mutableStateOf(false) }
    var alarm by remember { mutableStateOf(false) }
    var talking by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(settings.camera.quality) }
    var remoteTrack by remember { mutableStateOf<VideoTrack?>(null) }

    val rtc = remember(hub.id) {
        RtcCompanion(ctx, uid, myId, scope, turnProvider = { vm.settings.value.turn })
    }
    val recorder = remember(hub.id) { RtcRecorder(ctx) }
    val renderer = remember(hub.id) {
        SurfaceViewRenderer(ctx).apply {
            init(RtcCore.eglBase.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
        }
    }
    val micPerm = rememberPermissionState(android.Manifest.permission.RECORD_AUDIO)

    DisposableEffect(hub.id) {
        rtc.onState = { s -> state = s }
        rtc.onRemoteVideo = { track ->
            remoteTrack = track
            track.addSink(renderer)
        }
        onDispose {
            remoteTrack?.removeSink(renderer)
            if (recorder.isRecording) { remoteTrack?.removeSink(recorder); recorder.stop() }
            rtc.stop()
            runCatching { renderer.release() }
        }
    }

    var retries by remember { mutableStateOf(0) }
    fun startSession() {
        state = "connecting"
        scope.launch {
            // Warm the TURN credential cache off the UI thread first.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { RtcCore.iceServers(vm.settings.value.turn) }
            }
            rtc.start(hub.id, quality, settings.camera.aspect, micPerm.status.isGranted)
        }
    }

    // Auto-retry a failed connection a few times: a Wi-Fi↔mobile-data switch
    // drops ICE, and a fresh offer with new candidates reconnects on its own.
    LaunchedEffect(state) {
        if (state == "live") { retries = 0; return@LaunchedEffect }
        if (state == "failed" && retries < 3) {
            delay(2500)
            retries++
            startSession()
        }
    }

    // When the network comes back after a drop, re-offer automatically so the
    // feed recovers without the user having to tap Start again.
    val currentState by rememberUpdatedState(state)
    DisposableEffect(hub.id) {
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                // Only recover a FAILED session — never restart one the user
                // intentionally ended.
                if (currentState == "failed") {
                    retries = 0
                    startSession()
                }
            }
        }
        runCatching { cm.registerNetworkCallback(android.net.NetworkRequest.Builder().build(), cb) }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }

    Column {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .background(Color.Black, MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize())
            if (state != "live") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state == "connecting") {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("Connecting…", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Icon(Icons.Rounded.Videocam, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (state == "failed") "Reconnecting… if this persists, make sure the home phone is online. On a different network, add a TURN relay in Settings → Live view." else "Tap Start to watch",
                            color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            // status badge
            Row(
                Modifier.align(Alignment.TopStart).padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).background(
                    when (state) { "live" -> LiveGreen; "connecting" -> WarnAmber; else -> Color.Gray },
                    androidx.compose.foundation.shape.CircleShape
                ))
                Spacer(Modifier.width(6.dp))
                Text(
                    when (state) { "live" -> "LIVE"; "connecting" -> "CONNECTING"; "failed" -> "FAILED"; else -> "READY" },
                    color = Color.White, style = MaterialTheme.typography.labelSmall
                )
                if (recording) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(8.dp).background(AlertRed, androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text("REC", color = AlertRed, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        if (state == "idle" || state == "failed" || state == "ended") {
            SlButton(
                text = "Start live view",
                icon = Icons.Rounded.PlayArrow,
                onClick = { retries = 0; startSession() },
                modifier = Modifier.fillMaxWidth()
            )
            if (!hub.online) Text("Home phone looks offline — you can still try; it may just be a delayed status.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Auto", "sd" to "480p", "hd" to "720p", "fhd" to "1080p").forEach { (v, l) ->
                    SlChip(l, active = quality == v) { quality = v; rtc.setQuality(v) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlButton(Icons.Rounded.FlashlightOn, "Flash", flash, Modifier.weight(1f)) {
                    flash = !flash
                    vm.sendCommand(hub.id, if (flash) "flash_on" else "flash_off")
                }
                ControlButton(Icons.Rounded.NotificationsActive, "Alarm", alarm, Modifier.weight(1f), danger = true) {
                    alarm = !alarm
                    vm.sendCommand(hub.id, if (alarm) "alarm_on" else "alarm_off")
                }
                ControlButton(
                    if (recording) Icons.Rounded.StopCircle else Icons.Rounded.FiberManualRecord,
                    if (recording) "Stop" else "Record", recording, Modifier.weight(1f), danger = recording
                ) {
                    if (!recording) {
                        if (recorder.start()) {
                            remoteTrack?.addSink(recorder)
                            recording = true
                            vm.toast("Recording to Movies/StayLinked")
                        }
                    } else {
                        remoteTrack?.removeSink(recorder)
                        recorder.stop()
                        recording = false
                        vm.toast("Saved to gallery (Movies/StayLinked)")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Hold-to-talk
                Box(
                    Modifier.weight(1f).height(56.dp)
                        .background(
                            if (talking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.shapes.medium
                        )
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    if (!micPerm.status.isGranted) {
                                        micPerm.launchPermissionRequest()
                                    } else {
                                        talking = true
                                        rtc.setTalk(true)
                                        tryAwaitRelease()
                                        talking = false
                                        rtc.setTalk(false)
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Mic, null, Modifier.size(18.dp),
                            tint = if (talking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(8.dp))
                        Text(if (talking) "Speaking…" else "Hold to talk",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (talking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
                SlOutlinedButton("End", {
                    rtc.stop()
                    state = "idle"
                    flash = false; alarm = false
                    if (recording) { remoteTrack?.removeSink(recorder); recorder.stop(); recording = false }
                }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text("Hold “Talk” to speak through the home phone's speaker. Recordings save to your gallery.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        active && danger -> AlertRed
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        active && danger -> Color.White
        active -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier.height(64.dp).background(bg, MaterialTheme.shapes.medium)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}