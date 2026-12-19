package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.service.RssiBus
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.ui.theme.LiveGreen
import com.shishir.staylinked.ui.theme.WarnAmber

@Composable
fun HubHomeScreen(vm: AppViewModel, nav: NavController) {
    val devices by vm.devices.collectAsState()
    val clips by vm.clips.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val myId = remember { Utils.deviceId(vm.getApplication()) }
    val me = devices.firstOrNull { it.id == myId }
    val companions = devices.filter { it.role == "companion" }
    val onlineCompanions = companions.filter { it.online }

    var rssi by remember { mutableStateOf(RssiBus.lastSmoothed) }
    var rssiKey by remember { mutableStateOf(RssiBus.lastKey) }
    DisposableEffect(Unit) {
        val l: (String, Int, Double) -> Unit = { k, _, sm -> rssiKey = k; rssi = sm }
        RssiBus.add(l)
        onDispose { RssiBus.remove(l) }
    }

    val todayClips = clips.count {
        System.currentTimeMillis() - it.createdAt.time < 24 * 3600 * 1000L
    }
    val totalBytes = clips.sumOf { it.sizeBytes }

    SlScreen(
        title = "StayLinked Main",
        subtitle = "This phone stays home and keeps watch."
    ) {
        SlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(onlineCompanions.isNotEmpty())
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (onlineCompanions.isNotEmpty()) "Your phone is nearby" else "Your phone is away",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        if (rssiKey.isNotEmpty()) "Signal ${rssi.toInt()} dBm" else "Waiting for Bluetooth signal…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (onlineCompanions.isNotEmpty()) Icons.Rounded.BluetoothConnected else Icons.Rounded.BluetoothSearching,
                    null, tint = if (onlineCompanions.isNotEmpty()) LiveGreen else WarnAmber
                )
            }
            if (rssiKey.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                val frac = ((rssi + 100) / 60).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = if (frac > 0.4f) LiveGreen else WarnAmber,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
                Spacer(Modifier.height(6.dp))
                Text("Stronger signal = closer. Set the leaving threshold in Checklist.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(16.dp))
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow(
                title = "Camera watch",
                subtitle = if (me?.cameraEnabled == true) "Recording motion clips" else "Camera is off",
                checked = me?.cameraEnabled == true,
                onCheckedChange = { vm.setCameraEnabled(myId, it) },
                icon = Icons.Rounded.Videocam
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SlSwitchRow(
                title = "Standby screen",
                subtitle = "Black clock face — keeps watching with the display dim",
                checked = false,
                onCheckedChange = { if (it) nav.navigate("standby") },
                icon = Icons.Rounded.NightsStay
            )
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickActionCard(Icons.Rounded.Devices, "Devices", "${devices.size} linked", Modifier.weight(1f)) { nav.navigate("devices") }
            QuickActionCard(Icons.Rounded.Laptop, "Wake laptop", "Wake-on-LAN", Modifier.weight(1f)) { nav.navigate("wol") }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickActionCard(Icons.Rounded.WbSunny, "Weather tips", "Personalized", Modifier.weight(1f)) { nav.navigate("weather") }
            QuickActionCard(Icons.AutoMirrored.Rounded.ListAlt, "Checklist", "${reminders.count { it.enabled }} active", Modifier.weight(1f)) { nav.navigate("reminders") }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Today")
        SlCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatCol("$todayClips", "Clips")
                StatCol(Utils.fmtSize(totalBytes), "Stored")
                StatCol("${onlineCompanions.size}/${companions.size}", "Phones online")
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Clips upload to your private Firebase cloud and auto-delete after 3 days. Keep this phone charged and on Wi-Fi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatCol(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}