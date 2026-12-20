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
    val devices by vm.devices.collectAsState()
    val p = settings.presence
    val ctx = LocalContext.current
    val companionNames = remember(devices) {
        devices.filter { it.role == "companion" }.map { it.name.lowercase() }.toSet()
    }

    var scanning by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    val discovery = remember { DeviceDiscovery(ctx) }
    DisposableEffect(Unit) {
        discovery.onUpdate = { list -> discovered = list }
        onDispose { discovery.stop() }
    }

    var locOn by remember { mutableStateOf(com.shishir.staylinked.core.Utils.locationEnabled(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            locOn = com.shishir.staylinked.core.Utils.locationEnabled(ctx)
            delay(3000)
        }
    }

    var liveRssi by remember { mutableStateOf(RssiBus.lastSmoothed) }
    var liveKey by remember { mutableStateOf(RssiBus.lastKey) }
    var detState by remember { mutableStateOf(RssiBus.lastState) }
    DisposableEffect(Unit) {
        val l: (String, Int, Double) -> Unit = { k, _, sm -> liveKey = k; liveRssi = sm }
        RssiBus.add(l)
        onDispose { RssiBus.remove(l) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            detState = RssiBus.lastState
            delay(1000)
        }
    }

    fun save(transform: (com.shishir.staylinked.data.model.PresencePrefs) -> com.shishir.staylinked.data.model.PresencePrefs) {
        vm.saveSettings { it.copy(presence = transform(it.presence)) }
    }

    SlScreen("Presence detection", "Choose the Bluetooth device that tells the home phone you're still home.", nav) {
        if (!locOn) {
            SlCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocationOff, null, tint = WarnAmber)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Location is off", style = MaterialTheme.typography.titleMedium, color = WarnAmber)
                        Text(
                            "This phone delivers no Bluetooth scan results while Location is off, so departure detection can't work. Turn Location on (the app never reads your GPS position).",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                SlButton(
                    text = "Turn on Location",
                    icon = Icons.Rounded.MyLocation,
                    onClick = {
                        runCatching {
                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(16.dp))
        }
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
                        val isCompanionPhone = d.name.lowercase() in companionNames
                        SlCard(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            onClick = {
                                if (isCompanionPhone) {
                                    // Phones rotate their Bluetooth address — track the
                                    // app's private signal instead, which always works.
                                    save { it.copy(source = "companion", deviceAddress = "", deviceName = "") }
                                    vm.toast("${d.name} is your companion phone — tracking via app signal")
                                } else {
                                    save { it.copy(deviceAddress = d.address, deviceName = d.name) }
                                    vm.toast("Now tracking ${d.name}")
                                }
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
                                    Text(
                                        if (isCompanionPhone) "Your companion phone · uses app signal"
                                        else d.address + if (d.bonded) " · paired" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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
        SectionHeader("Detection mode")
        SlCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlChip("Signal range (dBm)", active = !p.disconnectMode) {
                    save { it.copy(disconnectMode = false) }
                }
                SlChip("Disconnect", active = p.disconnectMode) {
                    save { it.copy(disconnectMode = true) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (p.disconnectMode)
                    "Simple mode: you're “home” whenever the device is seen at all. The reminder fires only when its Bluetooth signal is lost for the grace period (i.e. it disconnects / goes out of range). No dBm tuning needed."
                else
                    "Range mode: you're “home” while the signal is stronger than the threshold below. The reminder fires when it drops below that for the grace period. Use Calibrate to set it at your door.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader(if (p.disconnectMode) "Disconnect sensitivity" else "Leaving threshold")
        SlCard(Modifier.fillMaxWidth()) {
            val showLive = p.enabled && liveKey.isNotEmpty() &&
                (p.source == "companion" || liveKey == "companion" || liveKey.equals(p.deviceAddress, ignoreCase = true))
            if (p.enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SlChip(
                        when (detState) { "home" -> "You're home"; "away" -> "Away"; else -> "Detecting…" },
                        active = detState == "home"
                    )
                    if (showLive) Text("Live: ${liveRssi.toInt()} dBm",
                        style = MaterialTheme.typography.titleMedium, color = LiveGreen)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    when (detState) {
                        "home" -> "Reminders are armed — they fire only when you leave."
                        "away" -> "The tracked device is out of range. Motion alerts are active."
                        else -> "Waiting for a steady signal to confirm you're home…"
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
            }
            if (!showLive && p.enabled) {
                Text("Waiting for the tracked device's signal… make sure Bluetooth is on and the device is nearby.",
                    style = MaterialTheme.typography.bodySmall, color = WarnAmber)
                Spacer(Modifier.height(10.dp))
            }
            if (!p.disconnectMode) {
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
                        "Calibrate: use current signal − 12 dB",
                        {
                            val t = (liveRssi.toInt() - 12).coerceIn(-100, -50)
                            save { it.copy(threshold = t) }
                            vm.toast("Threshold set to $t dBm — walk out to test")
                        },
                        Modifier.fillMaxWidth(), icon = Icons.Rounded.MyLocation
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Stand where you want the reminder to trigger (e.g. at your door), then tap calibrate. The 12 dB margin keeps normal signal dips at home from triggering it.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text(
                    "The reminder fires when the tracked device's signal disappears for the grace period below. Keep the device advertising while you're home; walking out of Bluetooth range triggers it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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