package com.shishir.staylinked.camera

import android.content.Context
import com.shishir.staylinked.data.ClipStore
import java.io.File

object ClipUploader {

    suspend fun upload(
        ctx: Context, uid: String, hubId: String, hubName: String,
        file: File, durationSec: Int, aspect: String, quality: String
    ): Boolean = ClipStore.upload(ctx, uid, hubId, hubName, file, durationSec, aspect, quality)

    /** Retry previously failed uploads (called by CleanupWorker). */
    suspend fun retryPending(ctx: Context, uid: String, hubId: String, hubName: String, aspect: String, quality: String) {
        val dir = File(ctx.filesDir, "pending_clips")
        dir.listFiles()?.forEach { f ->
            upload(ctx, uid, hubId, hubName, f, 10, aspect, quality)
        }
    }
}