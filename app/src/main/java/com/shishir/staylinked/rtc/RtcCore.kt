package com.shishir.staylinked.rtc

import android.content.Context
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

object RtcCore {
    private var initialized = false
    val eglBase: EglBase by lazy { EglBase.create() }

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