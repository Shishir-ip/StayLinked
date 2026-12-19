package com.shishir.staylinked.ui

import android.Manifest
import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun PermissionGate(vm: AppViewModel) {
    val perms = buildList {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            if (!vm.isHub) add(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (vm.isHub) {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
        }
    }
    val state = rememberMultiplePermissionsState(perms)
    var dismissed by remember { mutableStateOf(false) }
    if (!state.allPermissionsGranted && !dismissed) {
        AlertDialog(
            onDismissRequest = { dismissed = true },
            title = { Text("Permissions needed") },
            text = {
                Text(
                    if (vm.isHub)
                        "StayLinked Main needs Bluetooth (to detect your phone), Camera + Microphone (motion clips and live feed) and Notifications (alerts). Everything stays under your account."
                    else
                        "StayLinked needs Bluetooth (to broadcast your presence to the home phone) and Notifications (checklist reminders and clip alerts)."
                )
            },
            confirmButton = {
                TextButton(onClick = { state.launchMultiplePermissionRequest() }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { dismissed = true }) { Text("Not now") }
            }
        )
    }
}