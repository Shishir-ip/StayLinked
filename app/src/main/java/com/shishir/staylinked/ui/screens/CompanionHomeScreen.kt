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
import com.shishir.staylinked.data.model.EventDoc
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.ui.theme.LiveGreen
import com.shishir.staylinked.weather.WeatherAdvisor
import com.shishir.staylinked.weather.WeatherClient
import com.shishir.staylinked.weather.WeatherSnapshot

@Composable
fun CompanionHomeScreen(vm: AppViewModel, nav: NavController) {
    val devices by vm.devices.collectAsState()
    val settings by vm.settings.collectAsState()
    val events by vm.events.collectAsState()
    val user by vm.user.collectAsState()
    val hubs = devices.filter { it.role == "main" }
    val onlineHubs = hubs.filter { it.online }
    var weather by remember { mutableStateOf<WeatherSnapshot?>(null) }

    LaunchedEffect(settings.weather.enabled, settings.weather.lat, settings.weather.lon) {
        weather = if (settings.weather.enabled) WeatherClient.fetch(settings.weather) else null
    }

    SlScreen(
        title = "Hello, ${(user?.displayName ?: "there").split(" ").first()}",
        subtitle = if (onlineHubs.isEmpty()) "No home phone online right now"
        else "${onlineHubs.size} home phone${if (onlineHubs.size > 1) "s" else ""} watching over things"
    ) {
        SlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(onlineHubs.isNotEmpty())
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (onlineHubs.isNotEmpty()) "Linked to home" else "Home offline",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        if (onlineHubs.isNotEmpty()) onlineHubs.joinToString(", ") { it.name }
                        else "Set up StayLinked in Host mode on your spare phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(Icons.Rounded.House, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickActionCard(Icons.Rounded.Videocam, "Live view", "Watch & control home", Modifier.weight(1f)) { nav.navigate("live") }
            QuickActionCard(Icons.Rounded.Laptop, "Wake laptop", "Wake-on-LAN", Modifier.weight(1f)) { nav.navigate("wol") }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickActionCard(Icons.Rounded.VideoLibrary, "Clips", "Motion recordings", Modifier.weight(1f)) { nav.navigate("clips") }
            QuickActionCard(Icons.AutoMirrored.Rounded.ListAlt, "Checklist", "Things to take", Modifier.weight(1f)) { nav.navigate("reminders") }
        }

        val tips = weather?.let { WeatherAdvisor.tips(it, settings.weather.rules) } ?: emptyList()
        if (tips.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            SectionHeader("Before you go")
            SlCard(Modifier.fillMaxWidth()) {
                Row {
                    Icon(Icons.Rounded.WbSunny, null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        weather?.let {
                            Text("${it.condition} · ${it.tempC.toInt()}°C", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                        }
                        tips.forEach {
                            Text("• $it", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Recent activity")
        if (events.isEmpty()) {
            EmptyState(Icons.Rounded.History, "Nothing yet", "Departures, motion and clips will appear here.")
        } else {
            events.take(12).forEach { e -> EventRow(e) }
        }
    }
}

@Composable
fun EventRow(e: EventDoc) {
    val icon = when (e.type) {
        "departure" -> Icons.Rounded.DirectionsWalk
        "return" -> Icons.Rounded.Home
        "motion" -> Icons.Rounded.Sensors
        "clip" -> Icons.Rounded.Movie
        else -> Icons.Rounded.Info
    }
    val label = when (e.type) {
        "departure" -> "Left home" + (e.data["title"]?.let { " — $it" } ?: "")
        "return" -> "Back home"
        "motion" -> "Motion detected"
        "clip" -> "New clip recorded"
        else -> e.type
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(e.deviceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(Utils.fmtTime(e.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}