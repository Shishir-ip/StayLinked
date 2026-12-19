package com.shishir.staylinked.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.update.UpdateChecker
import kotlinx.coroutines.delay

@Composable
fun UpdateDialog(vm: AppViewModel, info: UpdateChecker.UpdateInfo) {
    val ctx = LocalContext.current
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var downloadId by remember { mutableStateOf(-1L) }

    LaunchedEffect(downloadId) {
        if (downloadId < 0) return@LaunchedEffect
        while (true) {
            val (done, total) = UpdateChecker.progress(ctx, downloadId)
            if (total > 0) progress = done.toFloat() / total
            if (done > 0 && total > 0 && done >= total) {
                UpdateChecker.install(ctx, downloadId)
                vm.dismissUpdateDialog()
                break
            }
            delay(400)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!downloading) vm.dismissUpdateDialog() },
        title = { Text("Update ${info.version} available") },
        text = {
            Column {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        info.notes.ifBlank { "A new version of StayLinked is ready to install." },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (downloading) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("${(progress * 100).toInt()}% downloaded", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    ctx.getSharedPreferences("update", 0).edit().putLong("pending_id", -1).apply()
                    downloadId = UpdateChecker.download(ctx, info)
                    ctx.getSharedPreferences("update", 0).edit().putLong("pending_id", downloadId).apply()
                    downloading = true
                }
            ) { Text(if (downloading) "Downloading…" else "Update") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                    }
                }) { Text("See details") }
                TextButton(enabled = !downloading, onClick = { vm.dismissUpdateDialog() }) { Text("Cancel") }
            }
        }
    )
}