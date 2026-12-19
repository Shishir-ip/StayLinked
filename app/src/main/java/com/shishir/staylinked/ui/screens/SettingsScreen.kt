package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.shishir.staylinked.BuildConfig
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(vm: AppViewModel, nav: NavController) {
    val settings by vm.settings.collectAsState()
    val user by vm.user.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var deviceName by remember { mutableStateOf("") }
    var nameLoaded by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmSwitch by remember { mutableStateOf(false) }
    val isHub by vm.isHub.collectAsState()

    LaunchedEffect(Unit) {
        deviceName = vm.prefs.deviceNameFlow.first().ifBlank { Utils.deviceName() }
        nameLoaded = true
    }

    SlScreen("Settings") {
        SectionHeader("Appearance")
        SlCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").forEach { (v, l) ->
                    SlChip(l, active = settings.theme == v) {
                        vm.saveSettings { it.copy(theme = v) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Auto follows your device's light/dark mode.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Notifications")
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow("Departure reminders", "Checklist when you leave home", settings.notifyDeparture,
                { v -> vm.saveSettings { it.copy(notifyDeparture = v) } }, Icons.Rounded.DirectionsWalk)
            SlSwitchRow("Clip alerts", "New motion clip uploaded", settings.notifyClips,
                { v -> vm.saveSettings { it.copy(notifyClips = v) } }, Icons.Rounded.Movie)
            SlSwitchRow("Motion alerts", "Movement detected at home", settings.notifyMotion,
                { v -> vm.saveSettings { it.copy(notifyMotion = v) } }, Icons.Rounded.Sensors)
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Mode")
        SlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(
                    if (isHub) Icons.Rounded.Home else Icons.Rounded.Smartphone, null,
                    Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (isHub) "Host (home phone)" else "Companion (carried phone)",
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (isHub) "Watches for motion and detects when you leave"
                        else "Reminders, live view and clips from home",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            SlOutlinedButton(
                if (isHub) "Switch to Companion" else "Switch to Host",
                { confirmSwitch = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.SwapHoriz
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("This device")
        SlCard(Modifier.fillMaxWidth()) {
            if (nameLoaded) {
                SlTextField(deviceName, { deviceName = it }, "Device name")
                Spacer(Modifier.height(8.dp))
                SlOutlinedButton("Save name", {
                    vm.renameDevice(Utils.deviceId(vm.getApplication()), deviceName.trim())
                    vm.toast("Name saved")
                }, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            SlSwitchRow(
                title = "Background service",
                subtitle = if (isHub) "Detection + camera while the app is closed" else "Presence broadcast + reminders",
                checked = true,
                onCheckedChange = { on ->
                    scope.launch {
                        vm.prefs.setServiceEnabled(on)
                        if (on) vm.startService() else vm.stopService()
                    }
                },
                icon = Icons.Rounded.Sync
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Updates")
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow("Automatic update check", "Notify me when a new version ships", settings.autoUpdateCheck,
                { v -> vm.saveSettings { it.copy(autoUpdateCheck = v) } }, Icons.Rounded.SystemUpdate)
            Spacer(Modifier.height(8.dp))
            SlOutlinedButton("Check for updates", { vm.checkUpdate(true) }, Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Refresh)
            Spacer(Modifier.height(6.dp))
            Text("Installed: v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Storage")
        SlCard(Modifier.fillMaxWidth()) {
            SlOutlinedButton("Clear cached clips", {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    ctx.cacheDir.listFiles()?.filter { it.name.startsWith("play_") || it.name.startsWith("clip_") }
                        ?.forEach { it.delete() }
                    launch(kotlinx.coroutines.Dispatchers.Main) { vm.toast("Cache cleared") }
                }
            }, Modifier.fillMaxWidth(), icon = Icons.Rounded.CleaningServices)
            Spacer(Modifier.height(6.dp))
            Text("Cloud clips auto-delete after 3 days. This only clears local downloads.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Account")
        SlCard(Modifier.fillMaxWidth()) {
            Text(user?.email ?: "Signed in", style = MaterialTheme.typography.titleMedium)
            Text(user?.displayName ?: "", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            SlOutlinedButton("Sign out", { confirmSignOut = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Logout)
        }

        Spacer(Modifier.height(16.dp))
        SlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate("about") }) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                LinkMark(Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("About StayLinked", style = MaterialTheme.typography.titleMedium)
                    Text("Version, project & developer", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }
    }

    if (confirmSwitch) {
        AlertDialog(
            onDismissRequest = { confirmSwitch = false },
            title = { Text("Switch mode?") },
            text = {
                Text(
                    if (isHub) "This phone will become your Companion: reminders, live view and clips. " +
                        "The home watching features will stop on this phone."
                    else "This phone will become the Host: it stays home, watches for motion and detects when you leave. " +
                        "Keep it charged and on Wi-Fi."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSwitch = false
                    vm.setRole(if (isHub) com.shishir.staylinked.core.DeviceRole.COMPANION
                        else com.shishir.staylinked.core.DeviceRole.HOST)
                    vm.toast("Mode switched")
                }) { Text("Switch") }
            },
            dismissButton = { TextButton(onClick = { confirmSwitch = false }) { Text("Cancel") } }
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("This phone will stop watching/broadcasting until you sign in again.") },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; vm.signOut() }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } }
        )
    }
}