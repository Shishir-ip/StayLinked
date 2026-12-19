package com.shishir.staylinked.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import com.shishir.staylinked.weather.WeatherAdvisor
import com.shishir.staylinked.weather.WeatherClient
import kotlinx.coroutines.launch

@Composable
fun WeatherScreen(vm: AppViewModel, nav: NavController) {
    val settings by vm.settings.collectAsState()
    val w = settings.weather
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<String, Pair<Double, Double>>>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var previewLoading by remember { mutableStateOf(false) }

    SlScreen("Weather tips", "Personalized reminders before you leave — umbrella, water, jacket and more.", nav) {
        SlCard(Modifier.fillMaxWidth()) {
            SlSwitchRow("Weather tips", "Added to your leaving-home reminders", w.enabled,
                { v -> vm.saveSettings { it.copy(weather = it.weather.copy(enabled = v)) } },
                icon = Icons.Rounded.WbSunny)
        }
        Spacer(Modifier.height(16.dp))

        SectionHeader("Location")
        SlCard(Modifier.fillMaxWidth()) {
            Text(w.locationName, style = MaterialTheme.typography.titleMedium)
            Text("%.4f, %.4f".format(w.lat, w.lon), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SlTextField(query, { query = it }, "Search city")
                }
                Spacer(Modifier.width(8.dp))
                SlButton("Find", {
                    searching = true
                    scope.launch {
                        results = WeatherClient.searchCity(query)
                        searching = false
                        if (results.isEmpty()) vm.toast("No matches")
                    }
                }, loading = searching)
            }
            results.forEach { (name, coords) ->
                TextButton(onClick = {
                    vm.saveSettings { it.copy(weather = it.weather.copy(
                        locationName = name, lat = coords.first, lon = coords.second)) }
                    results = emptyList(); query = ""
                }) { Text(name) }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Provider")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SlChip("Open-Meteo (free, no key)", active = w.provider == "open-meteo") {
                vm.saveSettings { it.copy(weather = it.weather.copy(provider = "open-meteo")) }
            }
            SlChip("OpenWeatherMap", active = w.provider == "owm") {
                vm.saveSettings { it.copy(weather = it.weather.copy(provider = "owm")) }
            }
        }
        if (w.provider == "owm") {
            Spacer(Modifier.height(10.dp))
            SlTextField(w.owmKey, { k -> vm.saveSettings { it.copy(weather = it.weather.copy(owmKey = k)) } },
                "OpenWeatherMap API key")
            Spacer(Modifier.height(4.dp))
            Text("Free key at openweathermap.org/api (Current & Forecast API).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("Rules")
        SlCard(Modifier.fillMaxWidth()) {
            RuleRow("umbrella", "Umbrella", "Rain chance ≥ 40% or rain in forecast", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("umbrella" to v))) } }
            RuleRow("storm", "Storm warning", "Thunderstorms expected", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("storm" to v))) } }
            RuleRow("heat", "Heat & hydration", "Feels like ≥ 33°C — carry water", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("heat" to v))) } }
            RuleRow("cold", "Cold layer", "≤ 15°C — take a jacket", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("cold" to v))) } }
            RuleRow("uv", "Sun protection", "UV index ≥ 7 — sunscreen/cap", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("uv" to v))) } }
            RuleRow("wind", "Wind advisory", "≥ 30 km/h — umbrella may flip", w.rules) { v -> vm.saveSettings { s -> s.copy(weather = s.weather.copy(rules = s.weather.rules + ("wind" to v))) } }
        }

        Spacer(Modifier.height(16.dp))
        SlOutlinedButton("Preview today's tips", {
            previewLoading = true
            scope.launch {
                val snap = WeatherClient.fetch(w)
                preview = if (snap == null) listOf("Could not fetch weather — check connection/API key.")
                else WeatherAdvisor.tips(snap, w.rules).ifEmpty { listOf("All clear — no tips for today.") }
                previewLoading = false
            }
        }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Preview, enabled = !previewLoading)
        preview?.let { tips ->
            Spacer(Modifier.height(12.dp))
            SlCard(Modifier.fillMaxWidth()) {
                tips.forEach {
                    Text("• $it", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun RuleRow(key: String, title: String, subtitle: String, rules: Map<String, Boolean>, onToggle: (Boolean) -> Unit) {
    SlSwitchRow(title, subtitle, rules[key] ?: true, onToggle)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}