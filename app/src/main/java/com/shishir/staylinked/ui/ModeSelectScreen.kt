package com.shishir.staylinked.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.core.DeviceRole
import com.shishir.staylinked.ui.components.LinkMark

/** Shown once after sign-in: pick what this phone does. Switchable later in Settings. */
@Composable
fun ModeSelectScreen(vm: AppViewModel) {
    var selected by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp).padding(top = 64.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinkMark(Modifier.size(64.dp))
            Spacer(Modifier.height(20.dp))
            Text("Set up this phone", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "One app, two roles. Choose what this phone will do —\nyou can switch anytime in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))

            ModeCard(
                icon = Icons.Rounded.Home,
                title = "Host",
                subtitle = "The spare phone that stays home",
                points = listOf(
                    "Detects when you leave (Bluetooth)",
                    "Motion camera, clips & live view",
                    "Wake-on-LAN for your laptop"
                ),
                selected = selected == DeviceRole.HOST,
                onClick = { selected = DeviceRole.HOST }
            )
            Spacer(Modifier.height(14.dp))
            ModeCard(
                icon = Icons.Rounded.Smartphone,
                title = "Companion",
                subtitle = "The phone you carry with you",
                points = listOf(
                    "Checklist reminders when you leave",
                    "Live view & remote controls",
                    "Watch clips from home"
                ),
                selected = selected == DeviceRole.COMPANION,
                onClick = { selected = DeviceRole.COMPANION }
            )

            Spacer(Modifier.height(28.dp))
            Button(
                onClick = { selected?.let { vm.setRole(it) } },
                enabled = selected != null,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = MaterialTheme.shapes.large,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(
                    when (selected) {
                        DeviceRole.HOST -> "Continue as Host"
                        DeviceRole.COMPANION -> "Continue as Companion"
                        else -> "Choose a mode"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Use the same account on both phones to link them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    points: List<String>,
    selected: Boolean,
    onClick: () -> Unit
) {
    val border by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        tween(200), label = "border"
    )
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        tween(200), label = "container"
    )
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = container,
        border = BorderStroke(if (selected) 2.dp else 1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RadioButton(selected = selected, onClick = onClick)
            }
            Spacer(Modifier.height(12.dp))
            points.forEach { p ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("·  ", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(p, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
