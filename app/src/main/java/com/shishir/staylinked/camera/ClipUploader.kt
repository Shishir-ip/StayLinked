package com.shishir.staylinked.camera

import android.content.Context
import com.shishir.staylinked.data.ClipStore
import com.shishir.staylinked.data.GofileClient
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.ClipMeta
import com.shishir.staylinked.data.model.EventDoc
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Date

object ClipUploader {

    /**
     * Uploads a clip to the configured backend:
     *  - "gofile": gofile.io account (needs token in Settings); falls back to
     *    Firestore if gofile fails or can't produce a playable direct link.
     *  - "firebase": Firestore chunks (default, always available).
     */
    suspend fun upload(
        ctx: Context, uid: String, hubId: String, hubName: String,
        file: File, durationSec: Int, aspect: String, quality: String
    ): Boolean {
        val settings = runCatching {
            Repo.settingsDoc(uid).get().await()
                .toObject(com.shishir.staylinked.data.model.SettingsDoc::class.java)
        }.getOrNull()
        if (settings?.clipStorage == "gofile" && settings.gofileToken.isNotBlank()) {
            val res = runCatching { GofileClient.upload(settings.gofileToken, file) }.getOrNull()
            if (res != null && res.second.isNotBlank()) {
                return runCatching {
                    val id = com.shishir.staylinked.core.Utils.newId()
                    val now = Date()
                    Repo.addClip(uid, ClipMeta(
                        id = id, hubId = hubId, hubName = hubName, path = "gofile:${res.first}",
                        createdAt = now, expiresAt = Date(now.time + 3L * 24 * 3600 * 1000),
                        durationSec = durationSec, aspect = aspect, quality = quality,
                        sizeBytes = file.length(), storage = "gofile",
                        gofileId = res.first, gofileUrl = res.second
                    ))
                    Repo.addEvent(uid, EventDoc(
                        type = "clip", deviceId = hubId, deviceName = hubName,
                        data = mapOf("clipId" to id, "hubName" to hubName)
                    ))
                    file.delete()
                    android.util.Log.i("SL-Clip", "Uploaded to gofile: ${res.first}")
                    true
                }.getOrDefault(false)
            }
            android.util.Log.w("SL-Clip", "Gofile upload unavailable — falling back to Firestore")
        }
        return ClipStore.upload(ctx, uid, hubId, hubName, file, durationSec, aspect, quality)
    }

    /** Retry previously failed uploads (called by CleanupWorker). */
    suspend fun retryPending(ctx: Context, uid: String, hubId: String, hubName: String, aspect: String, quality: String) {
        val dir = File(ctx.filesDir, "pending_clips")
        dir.listFiles()?.forEach { f ->
            upload(ctx, uid, hubId, hubName, f, 10, aspect, quality)
        }
    }
}