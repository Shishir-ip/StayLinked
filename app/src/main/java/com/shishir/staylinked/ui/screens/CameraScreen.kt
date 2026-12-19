package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*

@Composable
fun CameraScreen(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    val devices by vm.devices.collectAsState()
    val myId = remember { Utils.deviceId(vm.getApplication()) }
    val me = devices.firstOrNull { it.id == myId }
    val cam = settings.camera

    SlScreen("Camera", "Motion-triggered clips and live feed settings.") {
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow(
                title = "Camera watch",
                subtitle = if (me?.cameraEnabled == true) "Watching for motion" else "Off",
                checked = me?.cameraEnabled == true,
                onCheckedChange = { vm.setCameraEnabled(myId, it) },
                icon = Icons.Rounded.Videocam
            )
        }
        Spacer(Modifier.height(16.dp))

        SectionHeader("Quality")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("auto" to "Auto", "sd" to "480p", "hd" to "720p", "fhd" to "1080p").forEach { (v, l) ->
                SlChip(l, active = cam.quality == v) {
                    vm.saveSettings { it.copy(camera = it.camera.copy(quality = v)) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("Auto adapts to network conditions. Maximum is Full HD. Recordings run at 30 fps.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Spacer(Modifier.height(16.dp))
        SectionHeader("Aspect ratio")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("16:9", "9:16", "1:1", "4:3").forEach { a ->
                SlChip(a, active = cam.aspect == a) {
                    vm.saveSettings { it.copy(camera = it.camera.copy(aspect = a)) }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SlCard(Modifier.fillMaxWidth()) {
            Text("Clip length: ${cam.clipSeconds} s", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = cam.clipSeconds.toFloat(),
                onValueChange = { v -> vm.saveSettings { it.copy(camera = it.camera.copy(clipSeconds = v.toInt())) } },
                valueRange = 5f..60f, steps = 10
            )
            Text("Each motion event records a clip of this length and sends it to your phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Text("Motion sensitivity: ${cam.motionSensitivity}/10", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = cam.motionSensitivity.toFloat(),
                onValueChange = { v -> vm.saveSettings { it.copy(camera = it.camera.copy(motionSensitivity = v.toInt())) } },
                valueRange = 1f..10f, steps = 8
            )
            Spacer(Modifier.height(14.dp))
            Text("Cooldown between clips: ${cam.motionCooldownSec} s", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = cam.motionCooldownSec.toFloat(),
                onValueChange = { v -> vm.saveSettings { it.copy(camera = it.camera.copy(motionCooldownSec = v.toInt())) } },
                valueRange = 5f..120f, steps = 22
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))
            SlSwitchRow("Continuous mode", "Keep recording back-to-back while motion continues",
                cam.continuous, { v -> vm.saveSettings { it.copy(camera = it.camera.copy(continuous = v)) } })
            SlSwitchRow("Record audio", "Include microphone sound in clips",
                cam.recordAudio, { v -> vm.saveSettings { it.copy(camera = it.camera.copy(recordAudio = v)) } })
        }

        Spacer(Modifier.height(16.dp))
        SlOutlinedButton(
            text = "Record a test clip now",
            icon = Icons.Rounded.FiberManualRecord,
            onClick = { vm.sendCommand(myId, "clip_now"); vm.toast("Recording a ${cam.clipSeconds}s test clip…") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Clips are stored in your private Firebase cloud and deleted automatically after 3 days. The camera keeps working with the display off.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}