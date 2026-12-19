package com.shishir.staylinked.rtc

import android.content.Context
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

    fun iceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
            .setUsername("openrelayproject").setPassword("openrelayproject").createIceServer(),
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
            .setUsername("openrelayproject").setPassword("openrelayproject").createIceServer()
    )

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