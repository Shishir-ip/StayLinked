package com.shishir.staylinked.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.camera.ClipUploader
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.fcm.Notifier
import com.shishir.staylinked.update.UpdateChecker
import kotlinx.coroutines.tasks.await

class CleanupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val uid = Repo.uid ?: return Result.success()
        // Delete expired clips (Storage + metadata). Firestore TTL also removes docs server-side.
        val expired = runCatching { Repo.expiredClips(uid) }.getOrDefault(emptyList())
        expired.forEach { runCatching { Repo.deleteClip(uid, it) } }
        val all = runCatching { Repo.clips(uid).get().await() }.getOrNull()
            ?.documents?.mapNotNull { it.toObject(com.shishir.staylinked.data.model.ClipMeta::class.java) } ?: emptyList()
        runCatching { com.shishir.staylinked.data.ClipStore.enforceQuota(uid, all) }
        if (StayLinkedApp.isHub) {
            val myId = Utils.deviceId(applicationContext)
            val me = runCatching { Repo.devices(uid).document(myId).get().await() }
                .getOrNull()?.toObject(com.shishir.staylinked.data.model.DeviceInfo::class.java)
            ClipUploader.retryPending(applicationContext, uid, myId, me?.name ?: "Home", "16:9", "auto")
        }
        return Result.success()
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (Repo.uid == null) return Result.success()
        val info = UpdateChecker.check()
        if (info != null) {
            Notifier.showSimple(applicationContext, Notifier.CH_UPDATES,
                "StayLinked ${info.version} available",
                "Open the app to update, or read the release notes.", open = "update")
        }
        return Result.success()
    }
}