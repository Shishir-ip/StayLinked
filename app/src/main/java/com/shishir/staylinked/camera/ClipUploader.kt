package com.shishir.staylinked.camera

import android.content.Context
import android.net.Uri
import com.google.firebase.storage.FirebaseStorage
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.ClipMeta
import com.shishir.staylinked.data.model.EventDoc
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Date

object ClipUploader {

    suspend fun upload(
        ctx: Context, uid: String, hubId: String, hubName: String,
        file: File, durationSec: Int, aspect: String, quality: String
    ): Boolean {
        val id = Utils.newId()
        val path = "clips/$uid/$hubId/$id.mp4"
        return try {
            val ref = FirebaseStorage.getInstance().reference.child(path)
            ref.putFile(Uri.fromFile(file)).await()
            val now = Date()
            val meta = ClipMeta(
                id = id, hubId = hubId, hubName = hubName, path = path,
                createdAt = now, expiresAt = Date(now.time + 3L * 24 * 3600 * 1000),
                durationSec = durationSec, aspect = aspect, quality = quality,
                sizeBytes = file.length()
            )
            Repo.addClip(uid, meta)
            Repo.addEvent(uid, EventDoc(
                type = "clip", deviceId = hubId, deviceName = hubName,
                data = mapOf("clipId" to id, "hubName" to hubName)
            ))
            file.delete()
            true
        } catch (e: Exception) {
            // keep for retry: move to pending dir
            val pending = File(ctx.filesDir, "pending_clips").apply { mkdirs() }
            file.renameTo(File(pending, file.name))
            false
        }
    }

    /** Retry previously failed uploads (called by CleanupWorker). */
    suspend fun retryPending(ctx: Context, uid: String, hubId: String, hubName: String, aspect: String, quality: String) {
        val dir = File(ctx.filesDir, "pending_clips")
        dir.listFiles()?.forEach { f ->
            upload(ctx, uid, hubId, hubName, f, 10, aspect, quality)
        }
    }
}