package com.shishir.staylinked.data

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * gofile.io clip storage (alternative to Firestore chunks).
 * Requires a FREE registered gofile account token — guest tokens can upload
 * but cannot create the direct links needed for in-app playback.
 * Setup: gofile.io → sign up → profile → copy API token → paste in Settings.
 */
object GofileClient {
    private const val API = "https://api.gofile.io"
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** Validates a token; returns the account id/email, or null if invalid. */
    suspend fun testToken(token: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$API/accounts/getid?token=$token").build()
            http.newCall(req).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string() ?: "{}").asJsonObject
                if (root.get("status")?.asString != "ok") return@use null
                val d = root.getAsJsonObject("data")
                d?.get("id")?.asString ?: d?.get("email")?.asString
            }
        }.getOrNull()
    }

    /** Picks the best upload server (e.g. "store4"). */
    suspend fun bestServer(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$API/servers").build()
            http.newCall(req).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string() ?: "{}").asJsonObject
                if (root.get("status")?.asString != "ok") return@use null
                val servers = root.getAsJsonObject("data")?.getAsJsonArray("servers")
                val first = servers?.firstOrNull() ?: return@use null
                when {
                    first.isJsonObject -> first.asJsonObject.get("name")?.asString
                    first.isJsonPrimitive -> first.asString
                    else -> null
                }
            }
        }.getOrNull()
    }

    /**
     * Uploads a file and creates a direct playback link.
     * Returns (fileId, directLink) — directLink may be blank if the account
     * plan doesn't allow direct links (caller should fall back to Firestore).
     */
    suspend fun upload(token: String, file: File): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val server = bestServer() ?: return@runCatching null
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("token", token)
                .addFormDataPart("file", file.name, file.asRequestBody("video/mp4".toMediaType()))
                .build()
            val req = Request.Builder().url("https://$server.gofile.io/contents/uploadfile").post(body).build()
            val fileId = http.newCall(req).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string() ?: "{}").asJsonObject
                if (root.get("status")?.asString != "ok") {
                    android.util.Log.w("SL-Gofile", "upload failed: ${root.get("status")?.asString}")
                    return@use null
                }
                root.getAsJsonObject("data")?.get("fileId")?.asString
            } ?: return@runCatching null
            val link = directLink(token, fileId) ?: ""
            fileId to link
        }.getOrNull()
    }

    /** Creates a direct download/playback link for an uploaded file. */
    suspend fun directLink(token: String, fileId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$API/contents/$fileId/directlinks")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody(JSON))
                .build()
            http.newCall(req).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string() ?: "{}").asJsonObject
                if (root.get("status")?.asString != "ok") {
                    android.util.Log.w("SL-Gofile", "directlink failed: ${resp.code} ${root.get("status")?.asString}")
                    return@use null
                }
                val d = root.getAsJsonObject("data") ?: return@use null
                d.get("directLink")?.asString ?: d.get("link")?.asString ?: d.get("url")?.asString
            }
        }.getOrNull()
    }

    /** Deletes files from the gofile account (3-day cleanup). */
    suspend fun delete(token: String, ids: List<String>): Boolean = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext true
        runCatching {
            val payload = com.google.gson.JsonObject().apply {
                add("contentsId", com.google.gson.JsonArray().apply { ids.forEach { add(it) } })
                addProperty("token", token)
            }
            val req = Request.Builder().url("$API/contents")
                .delete(payload.toString().toRequestBody(JSON)).build()
            http.newCall(req).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string() ?: "{}").asJsonObject
                root.get("status")?.asString == "ok"
            }
        }.getOrDefault(false)
    }

    /** Streams a direct link to a local file with progress. */
    suspend fun download(url: String, out: File, onProgress: (Float) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body ?: return@use false
                    val total = body.contentLength()
                    val tmp = File(out.parentFile, out.name + ".part")
                    tmp.outputStream().use { os ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var readTotal = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                readTotal += n
                                if (total > 0) onProgress(readTotal.toFloat() / total)
                            }
                        }
                    }
                    tmp.renameTo(out)
                    true
                }
            }.getOrDefault(false)
        }
}