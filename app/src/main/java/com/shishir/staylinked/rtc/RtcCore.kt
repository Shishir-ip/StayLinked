package com.shishir.staylinked.rtc

import android.content.Context
import com.shishir.staylinked.data.model.TurnPrefs
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

object RtcCore {
    private var initialized = false
    val eglBase: EglBase by lazy { EglBase.create() }

    /**
     * All PeerConnection operations MUST run on one consistent thread.
     * Calling them from a coroutine thread pool races WebRTC's internal
     * signaling state and silently breaks ICE gathering (answer sent, but
     * no candidates). This dedicated thread is used by both hub & companion.
     */
    private val rtcThread = android.os.HandlerThread("staylinked-rtc").apply { start() }
    private val rtcHandler = android.os.Handler(rtcThread.looper)

    fun onRtc(block: () -> Unit) {
        if (android.os.Looper.myLooper() == rtcThread.looper) block()
        else rtcHandler.post(block)
    }

    fun factory(ctx: Context): PeerConnectionFactory {
        if (!initialized) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext)
                    .createInitializationOptions()
            )
            initialized = true
        }
        val adm = JavaAudioDeviceModule.builder(ctx.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .setAudioSource(android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .createAudioDeviceModule()
        return PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
    }

    // ---- TURN relay (needed when the phones are on different networks) ----
    // The old public openrelay.metered.ca relay is discontinued (its DNS now
    // points at a placeholder), so relays are user-configured in Settings:
    // a free metered.ca account (50 GB/month) or any manual TURN server.
    @Volatile private var cachedTurn: List<PeerConnection.IceServer> = emptyList()
    @Volatile private var cacheKey = ""
    @Volatile private var cacheTime = 0L

    fun iceServers(turn: TurnPrefs = TurnPrefs()): List<PeerConnection.IceServer> {
        val list = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        if (turn.meteredApp.isNotBlank() && turn.meteredKey.isNotBlank()) {
            val key = turn.meteredApp.trim() + "|" + turn.meteredKey.trim()
            if (key != cacheKey || System.currentTimeMillis() - cacheTime > 6 * 3600_000L) {
                fetchMetered(turn.meteredApp.trim(), turn.meteredKey.trim())?.let {
                    cachedTurn = it; cacheKey = key; cacheTime = System.currentTimeMillis()
                }
            }
            list.addAll(cachedTurn)
        }
        if (turn.url.isNotBlank()) {
            val b = PeerConnection.IceServer.builder(turn.url.trim())
            if (turn.username.isNotBlank()) b.setUsername(turn.username).setPassword(turn.password)
            list.add(b.createIceServer())
        }
        return list
    }

    /** Fetch fresh TURN credentials from the user's free metered.ca app. */
    private fun fetchMetered(app: String, apiKey: String): List<PeerConnection.IceServer>? = try {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build()
        val url = "https://$app.metered.live/api/v1/turn/credentials?apiKey=$apiKey"
        client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                android.util.Log.w("SL-RTC", "Metered credentials HTTP ${resp.code}")
                return null
            }
            val arr = com.google.gson.JsonParser.parseString(resp.body?.string() ?: "[]").asJsonArray
            val out = mutableListOf<PeerConnection.IceServer>()
            arr.forEach { el ->
                val o = el.asJsonObject
                val urls = o.get("urls")?.asString ?: return@forEach
                val b = PeerConnection.IceServer.builder(urls)
                o.get("username")?.asString?.let { u ->
                    b.setUsername(u).setPassword(o.get("credential")?.asString ?: "")
                }
                out.add(b.createIceServer())
            }
            android.util.Log.i("SL-RTC", "Metered TURN: ${out.size} servers")
            out.ifEmpty { null }
        }
    } catch (e: Exception) {
        android.util.Log.w("SL-RTC", "Metered fetch failed: ${e.message}")
        null
    }

    fun bitrateFor(quality: String): Int = when (quality) {
        "sd" -> 700_000
        "hd" -> 1_800_000
        "fhd" -> 3_500_000
        else -> 2_200_000 // auto
    }

    fun applyBitrate(pc: PeerConnection, quality: String) {
        for (sender in pc.senders) {
            if (sender.track()?.kind() == "video") {
                val p = sender.parameters
                p.encodings.forEach { it.maxBitrateBps = bitrateFor(quality) }
                sender.parameters = p
            }
        }
    }
}