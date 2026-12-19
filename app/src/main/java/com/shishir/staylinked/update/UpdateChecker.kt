package com.shishir.staylinked.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.google.gson.JsonParser
import com.shishir.staylinked.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object UpdateChecker {
    const val REPO = "Shishir-ip/StayLinked"
    const val RELEASES_URL = "https://github.com/$REPO/releases"

    data class UpdateInfo(
        val version: String,
        val tag: String,
        val notes: String,
        val releaseUrl: String,
        val assetUrl: String,
        val assetName: String,
        val sizeBytes: Long
    )

    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val j = JsonParser.parseString(resp.body?.string() ?: "").asJsonObject
                val tag = j.get("tag_name").asString
                val remote = tag.trimStart('v', 'V')
                if (!isNewer(remote, BuildConfig.VERSION_NAME)) return@withContext null
                val assets = j.getAsJsonArray("assets")
                var assetUrl = ""; var assetName = ""; var size = 0L
                for (a in assets) {
                    val o = a.asJsonObject
                    val name = o.get("name").asString
                    // Single-app build: pick the unified APK (skip legacy Main/Companion assets).
                    if (name.endsWith(".apk") && !name.contains("Main", true) && !name.contains("Companion", true)) {
                        assetUrl = o.get("browser_download_url").asString
                        assetName = name
                        size = o.get("size").asLong
                        break
                    }
                }
                if (assetUrl.isBlank()) return@withContext null
                UpdateInfo(
                    version = remote, tag = tag,
                    notes = if (j.has("body") && !j.get("body").isJsonNull) j.get("body").asString else "",
                    releaseUrl = if (j.has("html_url")) j.get("html_url").asString else RELEASES_URL,
                    assetUrl = assetUrl, assetName = assetName, sizeBytes = size
                )
            }
        } catch (e: Exception) { null }
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    fun download(ctx: Context, info: UpdateInfo): Long {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(info.assetUrl))
            .setTitle("StayLinked ${info.version}")
            .setDescription("Downloading update…")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, info.assetName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        return dm.enqueue(req)
    }

    fun progress(ctx: Context, downloadId: Long): Pair<Long, Long> {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val q = DownloadManager.Query().setFilterById(downloadId)
        dm.query(q).use { c ->
            if (c.moveToFirst()) {
                val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                return done to total
            }
        }
        return 0L to 0L
    }

    fun install(ctx: Context, downloadId: Long) {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val uri = dm.getUriForDownloadedFile(downloadId) ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(intent) }
    }
}

class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
        val prefs = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)
        if (prefs.getLong("pending_id", -1) != id) return
        prefs.edit().remove("pending_id").apply()
        UpdateChecker.install(ctx, id)
    }
}