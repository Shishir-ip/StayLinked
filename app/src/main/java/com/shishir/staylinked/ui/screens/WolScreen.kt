package com.shishir.staylinked.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.data.model.WolTarget
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.wol.WolSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Wake-on-LAN.
 *  - Host mode: configure laptops (MAC / broadcast IP / port) + setup guide. The home
 *    phone sends the magic packet on its local network.
 *  - Companion mode: just a Wake button per laptop — the command is relayed to the
 *    home phone, which sends the packet.
 */
@Composable
fun WolScreen(vm: AppViewModel, nav: androidx.navigation.NavController) {
    val settings by vm.settings.collectAsState()
    val devices by vm.devices.collectAsState()
    val isHub by vm.isHub.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<WolTarget?>(null) }
    var guideOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }

    fun wake(t: WolTarget) {
        busy = t.id
        scope.launch {
            val ok = if (isHub) {
                withContext(Dispatchers.IO) { WolSender.wake(t) }
            } else {
                val hub = devices.firstOrNull { it.role == "main" && it.online }
                if (hub == null) { vm.toast("No home phone online to send the wake packet"); busy = null; return@launch }
                vm.sendCommand(hub.id, "wol", mapOf("targetId" to t.id))
                true
            }
            vm.toast(if (ok) "Magic packet sent to ${t.name} — give it ~30 seconds" else "Could not send packet")
            busy = null
        }
    }

    SlScreen("Wake laptop", "Turn on your Windows laptop over the network (Wake-on-LAN).", nav) {
        if (isHub) {
            SlButton("Add laptop", { editing = WolTarget(id = com.shishir.staylinked.core.Utils.newId()) },
                Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
            Spacer(Modifier.height(16.dp))
        }
        if (settings.wolTargets.isEmpty()) {
            EmptyState(
                Icons.Rounded.Laptop, "No laptops yet",
                if (isHub) "Add your laptop's MAC address below, then follow the setup guide."
                else "Laptops are configured on your home phone. Open StayLinked there in Host mode → Wake laptop and add it."
            )
        }
        settings.wolTargets.forEach { t ->
            SlCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Laptop, null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.titleMedium)
                        if (isHub) {
                            Text("${t.mac} · ${t.ip}:${t.port}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (isHub) {
                        IconButton(onClick = { editing = t }) { Icon(Icons.Rounded.Edit, "Edit", Modifier.size(20.dp)) }
                        IconButton(onClick = {
                            vm.saveSettings { it.copy(wolTargets = it.wolTargets.filterNot { x -> x.id == t.id }) }
                        }) { Icon(Icons.Rounded.DeleteOutline, "Delete", Modifier.size(20.dp)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SlButton(if (busy == t.id) "Sending…" else "Wake up", { wake(t) },
                        Modifier.weight(1f), icon = Icons.Rounded.PowerSettingsNew, loading = busy == t.id)
                    if (isHub) {
                        SlOutlinedButton("Check", {
                            scope.launch {
                                val alive = withContext(Dispatchers.IO) { WolSender.isReachable(t.ip) }
                                vm.toast(if (alive) "${t.name} is reachable" else "${t.name} not reachable (may be off, or ICMP blocked)")
                            }
                        }, Modifier.weight(1f))
                    }
                }
            }
        }

        if (!isHub && settings.wolTargets.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "The wake command is sent to your home phone, which broadcasts the magic packet on its local network. Make sure the home phone is online and on the same router as the laptop.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isHub) {
            Spacer(Modifier.height(8.dp))
            SlCard(Modifier.fillMaxWidth(), onClick = { guideOpen = !guideOpen }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MenuBook, null)
                    Spacer(Modifier.width(12.dp))
                    Text("Setup guide — one time on your laptop", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(if (guideOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                AnimatedVisibility(visible = guideOpen) {
                    Column(Modifier.padding(top = 14.dp)) {
                        GuideStep("1", "Use a wired connection", "Wake-on-LAN is most reliable over Ethernet. Keep the laptop plugged into power (many laptops disable WOL on battery).")
                        GuideStep("2", "Enable WOL in BIOS/UEFI", "Restart → press F2/Del/F10 → find “Wake on LAN”, “Power On By PCI-E” or “Resume By LAN” → Enabled. Save & exit.")
                        GuideStep("3", "Configure the network adapter (Windows)", "Device Manager → Network adapters → your Ethernet adapter → Properties:\n• Power Management tab: tick “Allow this device to wake the computer” and “Only allow a magic packet…”\n• Advanced tab: enable “Wake on Magic Packet” (and “Shutdown Wake-On-Lan” if present).")
                        GuideStep("4", "Disable Fast Startup", "Control Panel → Power Options → “Choose what the power buttons do” → “Change settings that are currently unavailable” → untick “Turn on fast startup”. Fast startup breaks WOL from a full shutdown.")
                        GuideStep("5", "Find the MAC address", "Run `ipconfig /all` in Command Prompt. Copy the “Physical Address” of the Ethernet adapter (looks like A1:B2:C3:D4:E5:F6). Enter it above.")
                        GuideStep("6", "Same network", "The home phone (StayLinked in Host mode) and the laptop must be on the same Wi-Fi/router. The default broadcast address 255.255.255.255 and port 9 work on most routers.")
                        GuideStep("7", "Test", "Shut the laptop down fully, wait 10 seconds, then tap “Wake up”. If it doesn't wake: check the adapter LEDs stay lit when off, re-check step 3–4, and try your router's subnet broadcast (e.g. 192.168.0.255).")
                    }
                }
            }
        }
    }

    editing?.let { t ->
        var name by remember { mutableStateOf(t.name) }
        var mac by remember { mutableStateOf(t.mac) }
        var ip by remember { mutableStateOf(t.ip) }
        var port by remember { mutableStateOf(t.port.toString()) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (settings.wolTargets.any { it.id == t.id }) "Edit laptop" else "Add laptop") },
            text = {
                Column {
                    SlTextField(name, { name = it }, "Name")
                    Spacer(Modifier.height(10.dp))
                    SlTextField(mac, { mac = it }, "MAC address (AA:BB:CC:DD:EE:FF)")
                    Spacer(Modifier.height(10.dp))
                    SlTextField(ip, { ip = it }, "Broadcast IP (255.255.255.255)")
                    Spacer(Modifier.height(10.dp))
                    SlTextField(port, { port = it }, "Port (9)")
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        WolSender.parseMac(mac)
                        val nt = t.copy(name = name.ifBlank { "My Laptop" }, mac = mac.trim(),
                            ip = ip.ifBlank { "255.255.255.255" }, port = port.toIntOrNull() ?: 9)
                        vm.saveSettings {
                            it.copy(wolTargets = it.wolTargets.filterNot { x -> x.id == t.id } + nt)
                        }
                        editing = null
                    } catch (e: Exception) { err = e.message }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun GuideStep(n: String, title: String, body: String) {
    Row(Modifier.padding(vertical = 8.dp)) {
        Box(
            Modifier.size(26.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center
        ) { Text(n, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}