package com.shishir.staylinked.rtc

import android.content.Context
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.IceCandidateDoc
import com.shishir.staylinked.data.model.SessionDoc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.webrtc.*

/** Companion side: offers a live session to a hub and renders the remote feed. */
class RtcCompanion(
    ctx: Context,
    private val uid: String,
    private val myId: String,
    private val scope: CoroutineScope,
    private val turnProvider: () -> com.shishir.staylinked.data.model.TurnPrefs = { com.shishir.staylinked.data.model.TurnPrefs() }
) {
    private val factory = RtcCore.factory(ctx)
    private var pc: PeerConnection? = null
    private var sessionId: String? = null
    private var jobs: Job? = null
    private var timeoutJob: Job? = null
    private var disconnectJob: Job? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private val seen = mutableSetOf<String>()
    private var answerSet = false
    private var live = false
    private val pendingRemote = mutableListOf<IceCandidate>()

    var onRemoteVideo: ((VideoTrack) -> Unit)? = null
    var onState: ((String) -> Unit)? = null   // connecting | live | ended | failed

    fun start(hubId: String, quality: String, aspect: String, micGranted: Boolean) {
        if (pc != null) return
        val id = Utils.newId()
        sessionId = id
        answerSet = false
        live = false
        seen.clear()
        pendingRemote.clear()
        disconnectJob?.cancel(); disconnectJob = null
        onState?.invoke("connecting")

        val conn = factory.createPeerConnection(RtcCore.iceServers(turnProvider()), object : PeerConnection.Observer {
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                android.util.Log.i("SL-RTC", "Companion $id ICE: $state")
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                        live = true
                        timeoutJob?.cancel()
                        disconnectJob?.cancel(); disconnectJob = null
                        onState?.invoke("live")
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        stop()
                        onState?.invoke("failed")
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        onState?.invoke("connecting")
                        // A network switch (Wi-Fi↔data) drops ICE. If it doesn't
                        // recover quickly, end cleanly so the UI can re-offer with
                        // fresh candidates instead of hanging on "Connecting…".
                        if (disconnectJob == null) {
                            disconnectJob = scope.launch {
                                delay(12_000)
                                if (!live && pc != null) {
                                    stop()
                                    onState?.invoke("failed")
                                }
                            }
                        }
                    }
                    else -> {}
                }
            }
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate?) {
                c ?: return
                scope.launch {
                    runCatching {
                        Repo.addCandidate(uid, id, "callerCandidates",
                            IceCandidateDoc(c.sdpMid ?: "", c.sdpMLineIndex, c.sdp))
                    }
                }
            }
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) onRemoteVideo?.invoke(track)
            }
        }) ?: run { onState?.invoke("failed"); return }
        pc = conn

        RtcCore.onRtc {
            conn.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )
            // Always negotiate a send-only mic transceiver (disabled until the
            // user holds Talk). If it were only added when permission was already
            // granted at start, granting it on the first hold-press would do
            // nothing for the whole session.
            audioSource = factory.createAudioSource(MediaConstraints())
            audioTrack = factory.createAudioTrack("companion-mic", audioSource).apply { setEnabled(false) }
            conn.addTransceiver(
                audioTrack,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
            )

            conn.createOffer(object : SdpObserver {
                override fun onCreateSuccess(offer: SessionDescription?) {
                    offer ?: return
                    // Post: calling setLocalDescription inline here re-enters the
                    // native signaling stack and aborts the process (SIGABRT).
                    RtcCore.onRtc {
                        conn.setLocalDescription(object : SdpObserver {
                            override fun onCreateSuccess(p0: SessionDescription?) {}
                            override fun onSetSuccess() {
                                android.util.Log.i("SL-RTC", "Companion offer set, creating session $id")
                                scope.launch {
                                    runCatching {
                                        Repo.createSession(uid, SessionDoc(
                                            id = id, hubId = hubId, companionId = myId,
                                            status = "offering",
                                            offerType = offer.type.canonicalForm(), offerSdp = offer.description,
                                            quality = quality, aspect = aspect, talk = micGranted
                                        ))
                                    }.onFailure { android.util.Log.e("SL-RTC", "createSession failed", it) }
                                }
                            }
                            override fun onCreateFailure(p0: String?) {}
                            override fun onSetFailure(p0: String?) {
                                android.util.Log.e("SL-RTC", "setLocalDescription(offer) failed: $p0")
                            }
                        }, offer)
                    }
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(p0: String?) {
                    android.util.Log.e("SL-RTC", "createOffer failed: $p0")
                    onState?.invoke("failed")
                }
                override fun onSetFailure(p0: String?) {}
            }, MediaConstraints())
        }

        // Don't hang on "Connecting…" forever if the home phone never answers.
        timeoutJob = scope.launch {
            delay(40_000)
            if (!live && pc != null) {
                stop()
                onState?.invoke("failed")
            }
        }

        jobs = scope.launch {
            launch {
                Repo.sessionFlow(uid, id).collectLatest { doc ->
                    if (doc == null) return@collectLatest
                    if (doc.status == "ended") { stop(); return@collectLatest }
                    if (!answerSet && doc.answerSdp.isNotBlank()) {
                        answerSet = true
                        RtcCore.onRtc {
                            conn.setRemoteDescription(object : SdpObserver {
                                override fun onCreateSuccess(p0: SessionDescription?) {}
                                override fun onSetSuccess() {
                                    android.util.Log.i("SL-RTC", "Companion answer set for $id")
                                    RtcCore.onRtc {
                                        pendingRemote.forEach { conn.addIceCandidate(it) }
                                        pendingRemote.clear()
                                    }
                                }
                                override fun onCreateFailure(p0: String?) {}
                                override fun onSetFailure(p0: String?) {
                                    android.util.Log.e("SL-RTC", "setRemoteDescription(answer) failed: $p0")
                                }
                            }, SessionDescription(SessionDescription.Type.ANSWER, doc.answerSdp))
                        }
                    }
                }
            }
            launch {
                Repo.candidatesFlow(uid, id, "calleeCandidates").collectLatest { list ->
                    for (c in list) {
                        if (!seen.add(c.candidate)) continue
                        val ice = IceCandidate(c.sdpMid, c.sdpMLineIndex, c.candidate)
                        RtcCore.onRtc {
                            if (answerSet) conn.addIceCandidate(ice) else pendingRemote.add(ice)
                        }
                    }
                }
            }
        }
    }

    fun setTalk(on: Boolean) { RtcCore.onRtc { audioTrack?.setEnabled(on) } }
    fun talkEnabled(): Boolean = audioTrack?.enabled() ?: false

    fun setQuality(q: String) {
        val id = sessionId ?: return
        scope.launch { runCatching { Repo.updateSession(uid, id, mapOf("quality" to q)) } }
    }

    fun stop() {
        val id = sessionId
        jobs?.cancel(); jobs = null
        timeoutJob?.cancel(); timeoutJob = null
        disconnectJob?.cancel(); disconnectJob = null
        answerSet = false; live = false
        val conn = pc
        val at = audioTrack; val asrc = audioSource
        pc = null; audioTrack = null; audioSource = null
        sessionId = null
        RtcCore.onRtc {
            runCatching { conn?.close() }
            runCatching { at?.dispose() }
            runCatching { asrc?.dispose() }
        }
        if (id != null) scope.launch { runCatching { Repo.endSession(uid, id) } }
        onState?.invoke("ended")
    }
}