package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.shishir.staylinked.ble.DeviceDiscovery
import com.shishir.staylinked.ble.DiscoveredDevice
import com.shishir.staylinked.service.RssiBus
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.ui.theme.LiveGreen
import com.shishir.staylinked.ui.theme.WarnAmber
import kotlinx.coroutines.delay

/**
 * Host-mode Presence setup: choose which Bluetooth device marks "you are home"
 * (your companion phone(s) or any BLE device), and set its dBm leaving threshold.
 */
@Composable
fun PresenceScreen(vm: AppViewModel, nav: NavController) {
    val settings by vm.settings.collectAsState()
    val p = settings.presence
    val ctx = LocalContext.current

    var scanning by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    val discovery = remember { DeviceDiscovery(ctx) }
    DisposableEffect(Unit) {
        discovery.onUpdate = { list -> discovered = list }
        onDispose { discovery.stop() }
    }

    var liveRssi by remember { mutableStateOf(RssiBus.lastSmoothed) }
    var liveKey by remember { mutableStateOf(RssiBus.lastKey) }
    DisposableEffect(Unit) {
        val l: (String, Int, Double) -> Unit = { k, _, sm -> liveKey = k; liveRssi = sm }
        RssiBus.add(l)
        onDispose { RssiBus.remove(l) }
    }

    fun save(transform: (com.shishir.staylinked.data.model.PresencePrefs) -> com.shishir.staylinked.data.model.PresencePrefs) {
        vm.saveSettings { it.copy(presence = transform(it.presence)) }
    }

    SlScreen("Presence detection", "Choose the Bluetooth device that tells the home phone you're still home.", nav) {
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow(
                title = "Departure detection",
                subtitle = "Notify your companion phone when the tracked device moves away",
                checked = p.enabled,
                onCheckedChange = { v -> save { it.copy(enabled = v) } },
                icon = Icons.Rounded.Sensors
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Tracked device")
        SlCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlChip("My companion phone(s)", active = p.source == "companion") {
                    save { it.copy(source = "companion") }
                }
                SlChip("Specific device", active = p.source == "device") {
                    save { it.copy(source = "device") }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (p.source == "companion") {
                Text(
                    "Tracks any phone signed in to your account in Companion mode (it broadcasts a private StayLinked signal). Recommended for your own phone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (p.deviceAddress.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Bluetooth, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.deviceName.ifBlank { "Tracked device" }, style = MaterialTheme.typography.titleMedium)
                            Text(p.deviceAddress, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { save { it.copy(deviceAddress = "", deviceName = "") } }) { Text("Clear") }
                    }
                } else {
                    Text(
                        "No device selected yet. Scan below and tap your device (watch, band, tag, earbuds…). It must stay Bluetooth-advertising while you're home.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                SlButton(
                    text = if (scanning) "Scanning…" else "Scan for devices",
                    icon = Icons.Rounded.BluetoothSearching,
                    loading = scanning,
                    onClick = {
                        scanning = true
                        discovered = emptyList()
                        discovery.start()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (scanning) {
                    Spacer(Modifier.height(6.dp))
                    Text("Keep the device nearby and awake. Scan stops automatically after ~12 seconds.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (discovered.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    discovered.forEach { d ->
                        val selected = d.address.equals(p.deviceAddress, ignoreCase = true)
                        SlCard(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            onClick = {
                                save { it.copy(deviceAddress = d.address, deviceName = d.name) }
                                vm.toast("Now tracking ${d.name}")
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (selected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                                    null, tint = if (selected) LiveGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = MaterialTheme.typography.titleSmall)
                                    Text(d.address + if (d.bonded) " · paired" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (d.rssi != 0) Text("${d.rssi} dBm", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (selected) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Rounded.CheckCircle, null, tint = LiveGreen, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Leaving threshold")
        SlCard(Modifier.fillMaxWidth()) {
            val showLive = p.enabled && liveKey.isNotEmpty() &&
                (p.source == "companion" || liveKey.equals(p.deviceAddress, ignoreCase = true))
            if (showLive) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(true)
                    Spacer(Modifier.width(10.dp))
                    Text("Live signal right now: ${liveRssi.toInt()} dBm",
                        style = MaterialTheme.typography.titleMedium, color = LiveGreen)
                }
                Spacer(Modifier.height(10.dp))
            } else if (p.enabled) {
                Text("Waiting for the tracked device's signal… make sure Bluetooth is on and the device is nearby.",
                    style = MaterialTheme.typography.bodySmall, color = WarnAmber)
                Spacer(Modifier.height(10.dp))
            }
            Text("Leaving threshold: ${p.threshold} dBm", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = p.threshold.toFloat(),
                onValueChange = { v -> save { it.copy(threshold = v.toInt()) } },
                valueRange = -100f..-50f, steps = 49
            )
            Text(
                "When the signal stays below this for the grace period, your companion phone gets the checklist reminder. Lower (e.g. -90) = trigger only when far away; higher (e.g. -70) = trigger sooner.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showLive) {
                Spacer(Modifier.height(12.dp))
                SlOutlinedButton(
                    "Calibrate: use current signal − 6 dB",
                    {
                        val t = (liveRssi.toInt() - 6).coerceIn(-100, -50)
                        save { it.copy(threshold = t) }
                        vm.toast("Threshold set to $t dBm — walk out to test")
                    },
                    Modifier.fillMaxWidth(), icon = Icons.Rounded.MyLocation
                )
                Spacer(Modifier.height(6.dp))
                Text("Stand where you want the reminder to trigger (e.g. at your door), then tap calibrate.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            Text("Grace period: ${p.graceSeconds} s", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = p.graceSeconds.toFloat(),
                onValueChange = { v -> save { it.copy(graceSeconds = v.toInt()) } },
                valueRange = 5f..60f, steps = 10
            )
            Text("Brief signal dips shorter than this won't trigger a reminder.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(16.dp))
        SlCard(Modifier.fillMaxWidth()) {
            Row {
                Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Notifications and controls always go to your Companion phone(s). The home phone only measures the signal and watches the camera. For your own phone use “My companion phone(s)” — phones hide their real Bluetooth address, so picking a phone by address from the scan list won't track it reliably.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Auto-stop the scanning indicator when discovery finishes.
    LaunchedEffect(scanning) {
        if (scanning) {
            delay(12_500)
            scanning = false
        }
    }
}