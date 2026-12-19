package com.shishir.staylinked.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.shishir.staylinked.BuildConfig
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*

@Composable
fun AboutScreen(vm: AppViewModel, nav: NavController) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    SlScreen("About", nav = nav) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            LinkMark(Modifier.size(84.dp))
            Spacer(Modifier.height(16.dp))
            Text("StayLinked", style = MaterialTheme.typography.headlineLarge)
            Text(
                (if (StayLinkedApp.isHub) "Main (home phone)" else "Companion") + " · v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
        SlCard(Modifier.fillMaxWidth()) {
            Text(
                "StayLinked keeps you connected to home. A spare phone watches for motion, notices when you leave, " +
                    "and reminds you to take what matters — with live view, Wake-on-LAN and weather-aware tips.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Spacer(Modifier.height(12.dp))
        SlCard(Modifier.fillMaxWidth(), onClick = { open("https://github.com/Shishir-ip/StayLinked") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Code, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Project repository", style = MaterialTheme.typography.titleMedium)
                    Text("github.com/Shishir-ip/StayLinked", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        SlCard(Modifier.fillMaxWidth(), onClick = { open("https://github.com/Shishir-ip") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Person, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Developer", style = MaterialTheme.typography.titleMedium)
                    Text("Shohidul Islam (Shishir) · github.com/Shishir-ip", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        SlCard(Modifier.fillMaxWidth(), onClick = { open("https://github.com/Shishir-ip/StayLinked/releases") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NewReleases, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Releases", style = MaterialTheme.typography.titleMedium)
                    Text("All versions & changelogs", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Your data lives in your own Firebase project. Clips auto-delete after 3 days. " +
                "Built with Kotlin, Jetpack Compose, CameraX and WebRTC.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}