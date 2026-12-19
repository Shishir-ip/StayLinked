package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shishir.staylinked.data.model.Reminder
import com.shishir.staylinked.service.RssiBus
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*

@Composable
fun RemindersScreen(vm: AppViewModel) {
    val reminders by vm.reminders.collectAsState()
    var editing by remember { mutableStateOf<Reminder?>(null) }

    SlScreen("Checklist", "When you leave home, your phone asks if you took these things.") {
        SlButton(
            text = "New checklist",
            icon = Icons.Rounded.Add,
            onClick = { editing = Reminder() },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        if (reminders.isEmpty()) {
            EmptyState(Icons.Rounded.Checklist, "No checklists yet",
                "Example: “Wallet, keys, charger, ID card”. You'll get a Yes / Remind-later notification when you walk out.")
        }
        reminders.forEach { r ->
            SlCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = { editing = r }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title.ifBlank { "Checklist" }, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(r.items.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = r.enabled, onCheckedChange = { vm.saveReminder(r.copy(enabled = it)) })
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlChip("${r.rssiThreshold} dBm")
                    SlChip(if (r.snoozeMinutes > 0) "Re-ask ${r.snoozeMinutes}m" else "Ask once")
                    if (r.weatherTips) SlChip("Weather tips")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SlCard(Modifier.fillMaxWidth()) {
            Row {
                Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    "The home phone measures Bluetooth signal strength (dBm) of your phone. When it drops below your threshold for the grace period, you get the reminder. Calibrate the threshold while standing at your door.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    editing?.let { r ->
        ReminderEditor(vm, r, onDismiss = { editing = null })
    }
}

@Composable
private fun ReminderEditor(vm: AppViewModel, initial: Reminder, onDismiss: () -> Unit) {
    val isHub by vm.isHub.collectAsState()
    var title by remember { mutableStateOf(initial.title) }
    var items by remember { mutableStateOf(initial.items.joinToString(", ")) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var threshold by remember { mutableStateOf(initial.rssiThreshold.toFloat()) }
    var grace by remember { mutableStateOf(initial.graceSeconds.toFloat()) }
    var snooze by remember { mutableStateOf(initial.snoozeMinutes.toFloat()) }
    var weatherTips by remember { mutableStateOf(initial.weatherTips) }
    var liveRssi by remember { mutableStateOf(RssiBus.lastSmoothed) }

    DisposableEffect(Unit) {
        val l: (String, Int, Double) -> Unit = { _, _, sm -> liveRssi = sm }
        RssiBus.add(l)
        onDispose { RssiBus.remove(l) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f)
        ) {
            Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
                Text(if (initial.id.isEmpty()) "New checklist" else "Edit checklist", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(18.dp))
                SlTextField(title, { title = it }, "Title (e.g. Leaving for class)")
                Spacer(Modifier.height(12.dp))
                SlTextField(items, { items = it }, "Items, comma separated", singleLine = false)
                Spacer(Modifier.height(8.dp))
                SlSwitchRow("Enabled", null, enabled, { enabled = it })
                SlSwitchRow("Add weather tips", "Umbrella, water, jacket…", weatherTips, { weatherTips = it })
                Spacer(Modifier.height(8.dp))
                Text("Leaving threshold: ${threshold.toInt()} dBm", style = MaterialTheme.typography.titleMedium)
                if (isHub && liveRssi != 0.0) {
                    Text("Live signal right now: ${liveRssi.toInt()} dBm", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary)
                }
                Slider(value = threshold, onValueChange = { threshold = it }, valueRange = -100f..-50f, steps = 49)
                Text("Lower (e.g. -90) = only trigger when far away. Higher (e.g. -70) = trigger sooner.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("Grace period: ${grace.toInt()} s", style = MaterialTheme.typography.titleMedium)
                Slider(value = grace, onValueChange = { grace = it }, valueRange = 5f..60f, steps = 10)
                Spacer(Modifier.height(12.dp))
                Text(
                    if (snooze.toInt() == 0) "Re-ask: off (ask once)" else "Re-ask every ${snooze.toInt()} min until you tap Yes",
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(value = snooze, onValueChange = { snooze = it }, valueRange = 0f..60f, steps = 11)
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (initial.id.isNotEmpty()) {
                        SlOutlinedButton("Delete", {
                            vm.deleteReminder(initial.id); onDismiss()
                        }, Modifier.weight(1f))
                    }
                    SlButton("Save", {
                        vm.saveReminder(initial.copy(
                            title = title.trim(),
                            items = items.split(",").map { it.trim() }.filter { it.isNotBlank() },
                            enabled = enabled,
                            rssiThreshold = threshold.toInt(),
                            graceSeconds = grace.toInt(),
                            snoozeMinutes = snooze.toInt(),
                            weatherTips = weatherTips
                        ))
                        onDismiss()
                    }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Cancel") }
            }
        }
    }
}