package com.shishir.staylinked.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.model.ClipMeta
import com.shishir.staylinked.data.model.EventDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

/**
 * Clip storage in Firestore (free Spark tier — Cloud Storage requires Blaze).
 * A clip is split into <=512 KB raw chunks, base64-encoded into subcollection
 * documents (each < 1 MiB Firestore limit). Metadata stays in clips/{id}.
 * Chunks are written FIRST and metadata LAST, so an interrupted upload never
 * shows up as a broken clip. Expired clips are removed by CleanupWorker.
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
            val metaRef = Repo.clips(uid).document(id)
            var idx = 0
            var off = 0
            while (off < bytes.size) {
                val len = minOf(CHUNK_RAW, bytes.size - off)
                val b64 = Base64.encodeToString(bytes, off, len, Base64.NO_WRAP)
                val chunkRef = metaRef.collection("chunks").document(idx.toString())
                var attempt = 0
                while (true) {
                    try {
                        chunkRef.set(mapOf("i" to idx, "data" to b64)).await()
                        break
                    } catch (e: Exception) {
                        if (++attempt >= 3) throw e
                        kotlinx.coroutines.delay(1000L * attempt)
                    }
                }
                idx++
                off += len
            }
            val now = Date()
            metaRef.set(
                ClipMeta(
                    id = id, hubId = hubId, hubName = hubName, path = "firestore:$id",
                    createdAt = now, expiresAt = Date(now.time + 3L * 24 * 3600 * 1000),
                    durationSec = durationSec, aspect = aspect, quality = quality,
                    sizeBytes = bytes.size.toLong(), storage = "firestore"
                )
            ).await()
            Repo.addEvent(uid, EventDoc(
                type = "clip", deviceId = hubId, deviceName = hubName,
                data = mapOf("clipId" to id, "hubName" to hubName)
            ))
            file.delete()
            true
        } catch (e: Exception) {
            android.util.Log.w("SL-Clip", "Firestore upload failed: ${e.message}")
            runCatching {
                val ref = Repo.clips(uid).document(id)
                val chunks = ref.collection("chunks").get().await()
                val batch = Repo.db.batch()
                chunks.documents.forEach { batch.delete(it.reference) }
                batch.delete(ref)
                batch.commit().await()
            }
            val pending = File(ctx.filesDir, "pending_clips").apply { mkdirs() }
            file.renameTo(File(pending, file.name))
            false
        }
    }

    /** Reassemble a clip into a local cache file for playback. */
    suspend fun download(ctx: Context, uid: String, clip: ClipMeta, onProgress: (Float) -> Unit = {}): File {
        val out = File(ctx.cacheDir, "play_${clip.id}.mp4")
        if (out.exists() && out.length() == clip.sizeBytes) return out
        if (clip.storage == "gofile") {
            if (clip.gofileUrl.isBlank()) throw IllegalStateException("This clip has no playback link. Delete it and record a new one.")
            val ok = GofileClient.download(clip.gofileUrl, out, onProgress)
            if (!ok || !out.exists() || out.length() == 0L) {
                out.delete()
                throw IllegalStateException("Could not download this clip from gofile. Check the connection or delete it.")
            }
            return out
        }
        val expected = ((clip.sizeBytes + CHUNK_RAW - 1) / CHUNK_RAW).toInt().coerceAtLeast(1)
        val chunks = Repo.clips(uid).document(clip.id).collection("chunks")
            .orderBy("i").get().await()
        if (chunks.size() < expected) {
            throw IllegalStateException(
                "This clip is incomplete — its upload was interrupted (${chunks.size()}/$expected parts). Delete it; new clips upload fully."
            )
        }
        val tmp = File(ctx.cacheDir, "play_${clip.id}.part")
        tmp.outputStream().use { os ->
            chunks.documents.forEachIndexed { n, doc ->
                val i = doc.getLong("i")?.toInt() ?: n
                if (i != n) {
                    tmp.delete()
                    throw IllegalStateException("This clip is damaged (missing parts). Delete it; new clips upload fully.")
                }
                val b64 = doc.getString("data") ?: ""
                os.write(Base64.decode(b64, Base64.NO_WRAP))
                onProgress((n + 1f) / chunks.size())
            }
        }
        tmp.renameTo(out)
        return out
    }

    suspend fun delete(uid: String, clip: ClipMeta) {
        if (clip.storage == "gofile" && clip.gofileId.isNotBlank()) {
            val token = runCatching {
                Repo.settingsDoc(uid).get().await()
                    .toObject(com.shishir.staylinked.data.model.SettingsDoc::class.java)?.gofileToken
            }.getOrNull()
            if (!token.isNullOrBlank()) {
                runCatching { GofileClient.delete(token, listOf(clip.gofileId)) }
            }
            runCatching { Repo.clips(uid).document(clip.id).delete().await() }
            return
        }
        val ref = Repo.clips(uid).document(clip.id)
        val chunks = runCatching { ref.collection("chunks").get().await() }.getOrNull()
        val batch = Repo.db.batch()
        chunks?.documents?.forEach { batch.delete(it.reference) }
        batch.delete(ref)
        runCatching { batch.commit().await() }
    }

    /** Free-tier guard: if stored clip bytes approach 1 GiB, drop oldest first. */
    suspend fun enforceQuota(uid: String, all: List<ClipMeta>) {
        val firestoreOnly = all.filter { it.storage != "gofile" }
        val stored = firestoreOnly.sumOf { it.sizeBytes } * 137 / 100 // base64 overhead
        val limit = 800L * 1024 * 1024
        if (stored <= limit) return
        var over = stored - limit
        firestoreOnly.sortedBy { it.createdAt }.forEach { c ->
            if (over <= 0) return@forEach
            delete(uid, c)
            over -= c.sizeBytes * 137 / 100
        }
    }

    /** Saves a downloaded clip into the public Downloads folder. Returns display name or null. */
    suspend fun saveToDownloads(ctx: Context, file: File, name: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                ctx.contentResolver.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                ctx.contentResolver.update(uri, values, null, null)
                name
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val dest = File(dir, name)
                file.copyTo(dest, overwrite = true)
                name
            }
        }.getOrNull()
    }
}