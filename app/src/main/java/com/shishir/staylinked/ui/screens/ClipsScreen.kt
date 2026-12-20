package com.shishir.staylinked.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.ClipMeta
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File

@Composable
fun ClipsScreen(vm: AppViewModel) {
    val clips by vm.clips.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<ClipMeta?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var pendingSave by remember { mutableStateOf<Pair<ClipMeta, File>?>(null) }

    val storagePerm = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        val p = pendingSave
        pendingSave = null
        if (p != null && granted) {
            scope.launch {
                val name = "StayLinked_${p.first.id}.mp4"
                val saved = com.shishir.staylinked.data.ClipStore.saveToDownloads(ctx, p.second, name)
                vm.toast(if (saved != null) "Saved to Downloads/$saved" else "Could not save clip")
                saving = null
            }
        } else if (p != null) {
            vm.toast("Storage permission is needed to save clips on this Android version")
            saving = null
        }
    }

    fun saveToDownloads(c: ClipMeta, file: File) {
        if (android.os.Build.VERSION.SDK_INT < 29 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingSave = c to file
            storagePerm.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        scope.launch {
            val name = "StayLinked_${c.id}.mp4"
            val saved = com.shishir.staylinked.data.ClipStore.saveToDownloads(ctx, file, name)
            vm.toast(if (saved != null) "Saved to Downloads/$saved" else "Could not save clip")
            saving = null
        }
    }

    SlScreen("Clips", "Motion recordings from your home phones. Auto-deleted after 3 days.") {
        if (clips.isEmpty()) {
            EmptyState(Icons.Rounded.VideoLibrary, "No clips yet",
                "When the home camera detects motion, 10-second clips land here automatically.")
        }
        clips.forEach { c ->
            SlCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = {
                if (downloading != null) return@SlCard
                downloading = c.id
                scope.launch {
                    try {
                        val file = com.shishir.staylinked.data.ClipStore.download(ctx, vm.user.value?.uid ?: return@launch, c) { p -> progress = p }
                        playing = c
                    } catch (e: Exception) {
                        vm.toast(e.message ?: "Could not load clip")
                    }
                    downloading = null
                    progress = 0f
                }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium),
                        contentAlignment = Alignment.Center
                    ) {
                        if (downloading == c.id) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp,
                                progress = { if (progress > 0) progress else 0f })
                        } else {
                            Icon(Icons.Rounded.PlayArrow, null)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.hubName, style = MaterialTheme.typography.titleMedium)
                        Text(Utils.fmtTime(c.createdAt), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SlChip("${c.durationSec}s")
                            SlChip(c.aspect)
                            SlChip(Utils.fmtSize(c.sizeBytes))
                            if (c.storage == "gofile") SlChip("gofile")
                        }
                    }
                    IconButton(onClick = {
                        if (saving != null) return@IconButton
                        saving = c.id
                        scope.launch {
                            try {
                                val file = com.shishir.staylinked.data.ClipStore.download(ctx, vm.user.value?.uid ?: return@launch, c)
                                saveToDownloads(c, file)
                            } catch (e: Exception) {
                                vm.toast(e.message ?: "Could not download clip")
                                saving = null
                            }
                        }
                    }) {
                        if (saving == c.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Download, "Download", Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        scope.launch {
                            runCatching { Repo.deleteClip(vm.user.value?.uid ?: return@launch, c) }
                            vm.toast("Clip deleted")
                        }
                    }) { Icon(Icons.Rounded.DeleteOutline, "Delete", Modifier.size(20.dp)) }
                }
            }
        }
    }

    playing?.let { c ->
        val file = File(ctx.cacheDir, "play_${c.id}.mp4")
        Dialog(onDismissRequest = { playing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                val player = remember(file) {
                    ExoPlayer.Builder(ctx).build().apply {
                        setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                        playWhenReady = true
                        prepare()
                    }
                }
                DisposableEffect(player) { onDispose { player.release() } }
                AndroidView(
                    factory = { PlayerView(it).apply { this.player = player; useController = true } },
                    modifier = Modifier.fillMaxWidth()
                )
                IconButton(
                    onClick = { playing = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                ) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            }
        }
    }
}