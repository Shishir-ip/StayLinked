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
                    SlChip(if (r.snoozeMinutes > 0) "Re-ask ${r.snoozeMinutes}m" else "Ask once")
                    if (r.weatherTips) SlChip("Weather tips")
                    if (r.scheduleEnabled) SlChip("${daysLabel(r.days)} ${fmtMinute(r.startMinute)}–${fmtMinute(r.endMinute)}")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SlCard(Modifier.fillMaxWidth()) {
            Row {
                Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    "The home phone measures the Bluetooth signal of your tracked device. When it drops below the leaving threshold for the grace period, you get this reminder. Set the device and dBm threshold on the home phone: Host mode → Presence detection.",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderEditor(vm: AppViewModel, initial: Reminder, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var items by remember { mutableStateOf(initial.items.joinToString(", ")) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var snooze by remember { mutableStateOf(initial.snoozeMinutes.toFloat()) }
    var weatherTips by remember { mutableStateOf(initial.weatherTips) }
    var scheduleEnabled by remember { mutableStateOf(initial.scheduleEnabled) }
    var days by remember { mutableStateOf(initial.days.toSet()) }
    var startMinute by remember { mutableStateOf(initial.startMinute) }
    var endMinute by remember { mutableStateOf(initial.endMinute) }
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }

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
                SlSwitchRow("Only at set times", "e.g. class hours → student ID, glasses", scheduleEnabled, { scheduleEnabled = it })
                if (scheduleEnabled) {
                    Spacer(Modifier.height(10.dp))
                    Text("Days", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
                            val day = i + 1
                            SlChip(label, active = day in days, onClick = {
                                days = if (day in days) days - day else days + day
                            })
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SlOutlinedButton("From ${fmtMinute(startMinute)}", { pickingStart = true }, Modifier.weight(1f))
                        SlOutlinedButton("To ${fmtMinute(endMinute)}", { pickingEnd = true }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "You'll only be asked about these items when you leave home during this window.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (snooze.toInt() == 0) "Re-ask: off (ask once)" else "Re-ask every ${snooze.toInt()} min until you tap Yes",
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(value = snooze, onValueChange = { snooze = it }, valueRange = 0f..60f, steps = 11)
                Spacer(Modifier.height(12.dp))
                Text(
                    "The leaving dBm threshold and grace period are set on the home phone: Host mode → Presence detection.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            snoozeMinutes = snooze.toInt(),
                            weatherTips = weatherTips,
                            scheduleEnabled = scheduleEnabled,
                            days = if (days.isEmpty()) listOf(1, 2, 3, 4, 5, 6, 7) else days.sorted(),
                            startMinute = startMinute,
                            endMinute = endMinute
                        ))
                        onDismiss()
                    }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Cancel") }
            }
        }
    }

    if (pickingStart || pickingEnd) {
        val initialMin = if (pickingStart) startMinute else endMinute
        val tpState = rememberTimePickerState(
            initialHour = initialMin / 60, initialMinute = initialMin % 60, is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingStart = false; pickingEnd = false },
            confirmButton = {
                TextButton(onClick = {
                    val m = tpState.hour * 60 + tpState.minute
                    if (pickingStart) startMinute = m else endMinute = m
                    pickingStart = false; pickingEnd = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { pickingStart = false; pickingEnd = false }) { Text("Cancel") }
            },
            text = { TimePicker(state = tpState) }
        )
    }
}

private fun fmtMinute(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

private fun daysLabel(days: List<Int>): String = when {
    days.size >= 7 -> "Every day"
    days.sorted() == listOf(1, 2, 3, 4, 5) -> "Mon–Fri"
    days.sorted() == listOf(6, 7) -> "Weekends"
    else -> days.sorted().joinToString("") { listOf("M", "T", "W", "T", "F", "S", "S")[it - 1] }
}