package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.model.DeviceInfo
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*

@Composable
fun DevicesScreen(vm: AppViewModel) {
    val devices by vm.devices.collectAsState()
    val myId = remember { Utils.deviceId(vm.getApplication()) }
    var renameTarget by remember { mutableStateOf<DeviceInfo?>(null) }
    var renameText by remember { mutableStateOf("") }

    SlScreen("Devices", "All phones signed in with your account appear here.") {
        if (devices.isEmpty()) {
            EmptyState(Icons.Rounded.Devices, "No devices yet", "Sign in on your other phone with the same account.")
        }
        devices.sortedByDescending { it.online }.forEach { d ->
            SlCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(d.online)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.name.ifBlank { d.model }, style = MaterialTheme.typography.titleMedium)
                            if (d.id == myId) {
                                Spacer(Modifier.width(8.dp))
                                SlChip("This phone", active = true)
                            }
                        }
                        Text(
                            "${if (d.role == "main") "Main (home)" else "Companion"} · ${d.model}" +
                                (if (d.battery >= 0) " · ${d.battery}%" else "") +
                                " · v${d.appVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (d.online) "Online now" else "Last seen ${Utils.fmtTime(d.lastSeen)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { renameTarget = d; renameText = d.name }) {
                        Icon(Icons.Rounded.Edit, "Rename", Modifier.size(20.dp))
                    }
                }

                // Control grants
                val counterparts = devices.filter { it.role != d.role }
                if (counterparts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (d.role == "main") "Who can control this home phone"
                        else "Which home phones this phone can control",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SlSwitchRow(
                        title = "Allow all",
                        checked = d.allowAll,
                        onCheckedChange = { vm.setGrants(d.id, it, d.allowed) }
                    )
                    if (!d.allowAll) {
                        counterparts.forEach { c ->
                            val on = c.id in d.allowed
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = on,
                                    onCheckedChange = {
                                        val next = if (it) d.allowed + c.id else d.allowed - c.id
                                        vm.setGrants(d.id, d.allowAll, next)
                                    }
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(c.name.ifBlank { c.model }, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
        Text(
            "By default every phone on your account can see and control the others. Turn off “Allow all” to pick specific phones.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename device") },
            text = { SlTextField(renameText, { renameText = it }, "Device name") },
            confirmButton = {
                TextButton(onClick = {
                    renameTarget?.let { vm.renameDevice(it.id, renameText.trim()) }
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
}