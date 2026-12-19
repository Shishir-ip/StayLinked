package com.shishir.staylinked.data

import android.content.Context
import android.util.Base64
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.model.ClipMeta
import com.shishir.staylinked.data.model.EventDoc
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Date

/**
 * Clip storage in Firestore (free Spark tier — Cloud Storage requires Blaze).
 * A clip is split into <=512 KB raw chunks, base64-encoded into subcollection
 * documents (each < 1 MiB Firestore limit). Metadata stays in clips/{id}.
 * Expired clips are removed by CleanupWorker (3 days) + a quota guard.
 */
object ClipStore {
    private const val CHUNK_RAW = 512 * 1024

    suspend fun upload(
        ctx: Context, uid: String, hubId: String, hubName: String,
        file: File, durationSec: Int, aspect: String, quality: String
    ): Boolean {
        val id = Utils.newId()
        return try {
            val bytes = file.readBytes()
            val chunkCount = (bytes.size + CHUNK_RAW - 1) / CHUNK_RAW
            val metaRef = Repo.clips(uid).document(id)
            val now = Date()
            metaRef.set(
                ClipMeta(
                    id = id, hubId = hubId, hubName = hubName, path = "firestore:$id",
                    createdAt = now, expiresAt = Date(now.time + 3L * 24 * 3600 * 1000),
                    durationSec = durationSec, aspect = aspect, quality = quality,
                    sizeBytes = bytes.size.toLong()
                )
            ).await()
            var idx = 0
            var off = 0
            while (off < bytes.size) {
                val len = minOf(CHUNK_RAW, bytes.size - off)
                val b64 = Base64.encodeToString(bytes, off, len, Base64.NO_WRAP)
                metaRef.collection("chunks").document(idx.toString())
                    .set(mapOf("i" to idx, "data" to b64)).await()
                idx++
                off += len
            }
            Repo.addEvent(uid, EventDoc(
                type = "clip", deviceId = hubId, deviceName = hubName,
                data = mapOf("clipId" to id, "hubName" to hubName)
            ))
            file.delete()
            true
        } catch (e: Exception) {
            runCatching { Repo.clips(uid).document(id).delete().await() }
            val pending = File(ctx.filesDir, "pending_clips").apply { mkdirs() }
            file.renameTo(File(pending, file.name))
            false
        }
    }

    /** Reassemble a clip into a local cache file for playback. */
    suspend fun download(ctx: Context, uid: String, clip: ClipMeta, onProgress: (Float) -> Unit = {}): File {
        val out = File(ctx.cacheDir, "play_${clip.id}.mp4")
        if (out.exists() && out.length() == clip.sizeBytes) return out
        val chunks = Repo.clips(uid).document(clip.id).collection("chunks")
            .orderBy("i").get().await()
        val total = chunks.size().coerceAtLeast(1)
        out.outputStream().use { os ->
            chunks.documents.forEachIndexed { n, doc ->
                val b64 = doc.getString("data") ?: ""
                os.write(Base64.decode(b64, Base64.NO_WRAP))
                onProgress((n + 1f) / total)
            }
        }
        return out
    }

    suspend fun delete(uid: String, clip: ClipMeta) {
        val ref = Repo.clips(uid).document(clip.id)
        val chunks = runCatching { ref.collection("chunks").get().await() }.getOrNull()
        val batch = Repo.db.batch()
        chunks?.documents?.forEach { batch.delete(it.reference) }
        batch.delete(ref)
        runCatching { batch.commit().await() }
    }

    /** Free-tier guard: if stored clip bytes approach 1 GiB, drop oldest first. */
    suspend fun enforceQuota(uid: String, all: List<ClipMeta>) {
        val stored = all.sumOf { it.sizeBytes } * 137 / 100 // base64 overhead
        val limit = 800L * 1024 * 1024
        if (stored <= limit) return
        var over = stored - limit
        all.sortedBy { it.createdAt }.forEach { c ->
            if (over <= 0) return@forEach
            delete(uid, c)
            over -= c.sizeBytes * 137 / 100
        }
    }
}