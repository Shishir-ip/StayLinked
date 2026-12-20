package com.shishir.staylinked.rtc

import android.content.Context
import android.util.Log
import com.shishir.staylinked.camera.CameraEngine
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.IceCandidateDoc
import com.shishir.staylinked.data.model.SessionDoc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.webrtc.*

/**
 * Hub side: answers live-feed offers, streams camera frames + plays talk audio.
 *
 * THREADING RULE (learned from a native SIGABRT in nativeSetLocalDescription):
 * observer callbacks (onCreateSuccess / onSetSuccess) are delivered on WebRTC's
 * internal signaling thread WHILE the native operation is still on the stack.
 * Calling another PeerConnection method inline from there re-enters native code
 * and aborts the process. Every PC operation triggered from a callback must be
 * posted through [RtcCore.onRtc] so it runs after the native call unwinds.
 */
class RtcHub(
    ctx: Context,
    private val uid: String,
    private val myId: String,
    private val scope: CoroutineScope,
    private val camera: CameraEngine,
    private val onLiveStart: () -> Unit = {},
    private val onLiveEnd: () -> Unit = {},
    private val turnProvider: () -> com.shishir.staylinked.data.model.TurnPrefs = { com.shishir.staylinked.data.model.TurnPrefs() }
) {
    private val factory = RtcCore.factory(ctx)
    private val pcs = HashMap<String, PeerConnection>()
    private val starting = mutableSetOf<String>()
    private val jobs = HashMap<String, Job>()
    private val addedCandidates = HashMap<String, MutableSet<String>>()
    private val remoteSet = HashMap<String, Boolean>()
    private val pendingRemote = HashMap<String, MutableList<IceCandidate>>()
    // One shared source/track for the service lifetime — disposing per-session
    // races in-flight camera frames and crashes native code.
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null

    fun handleSession(s: SessionDoc) {
        if (s.status != "offering" || pcs.containsKey(s.id) || s.offerSdp.isBlank()) return
        synchronized(starting) {
            if (!starting.add(s.id)) return
        }
        Log.i("SL-RTC", "Hub handling offer ${s.id}")
        RtcCore.onRtc {
            val pc = factory.createPeerConnection(RtcCore.iceServers(turnProvider()), object : PeerConnection.Observer {
                override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    Log.i("SL-RTC", "Hub ${s.id} ICE: $state")
                }
                override fun onIceConnectionReceivingChange(p0: Boolean) {}
                override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(c: IceCandidate?) {
                    c ?: return
                    scope.launch {
                        runCatching {
                            Repo.addCandidate(uid, s.id, "calleeCandidates",
                                IceCandidateDoc(c.sdpMid ?: "", c.sdpMLineIndex, c.sdp))
                        }.onFailure { Log.e("SL-RTC", "callee candidate write failed", it) }
                    }
                }
                override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
                override fun onAddStream(p0: MediaStream?) {}
                override fun onRemoveStream(p0: MediaStream?) {}
                override fun onDataChannel(p0: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
            })
            if (pc == null) {
                Log.e("SL-RTC", "createPeerConnection returned null for ${s.id}")
                synchronized(starting) { starting.remove(s.id) }
                return@onRtc
            }
            pcs[s.id] = pc
            addedCandidates[s.id] = mutableSetOf()
            remoteSet[s.id] = false
            pendingRemote[s.id] = mutableListOf()
            onLiveStart()

            if (videoSource == null) {
                videoSource = factory.createVideoSource(false)
                videoTrack = factory.createVideoTrack("hub-video", videoSource)
            }
            pc.addTrack(videoTrack, listOf("staylinked"))
            camera.rtcObserver = videoSource!!.capturerObserver

            pc.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription?) {}
                override fun onSetSuccess() {
                    RtcCore.onRtc {
                        remoteSet[s.id] = true
                        pendingRemote.remove(s.id)?.forEach { pc.addIceCandidate(it) }
                        pc.createAnswer(object : SdpObserver {
                            override fun onCreateSuccess(answer: SessionDescription?) {
                                answer ?: return
                                // Post: never call setLocalDescription inline on the signaling thread.
                                RtcCore.onRtc {
                                    pc.setLocalDescription(object : SdpObserver {
                                        override fun onCreateSuccess(p0: SessionDescription?) {}
                                        override fun onSetSuccess() {
                                            Log.i("SL-RTC", "Hub answer set for ${s.id}")
                                            scope.launch {
                                                runCatching {
                                                    Repo.updateSession(uid, s.id, mapOf(
                                                        "answerType" to answer.type.canonicalForm(),
                                                        "answerSdp" to answer.description,
                                                        "status" to "active"
                                                    ))
                                                }.onFailure { Log.e("SL-RTC", "answer write failed", it) }
                                            }
                                            RtcCore.onRtc { RtcCore.applyBitrate(pc, s.quality) }
                                        }
                                        override fun onCreateFailure(p0: String?) {}
                                        override fun onSetFailure(p0: String?) {
                                            Log.e("SL-RTC", "setLocalDescription(answer) failed: $p0")
                                        }
                                    }, answer)
                                }
                            }
                            override fun onSetSuccess() {}
                            override fun onCreateFailure(p0: String?) {
                                Log.e("SL-RTC", "createAnswer failed: $p0")
                            }
                            override fun onSetFailure(p0: String?) {}
                        }, MediaConstraints())
                    }
                }
                override fun onCreateFailure(p0: String?) {}
                override fun onSetFailure(p0: String?) {
                    Log.e("SL-RTC", "setRemoteDescription(offer) failed: $p0")
                    close(s.id)
                }
            }, SessionDescription(SessionDescription.Type.OFFER, s.offerSdp))

            jobs[s.id] = scope.launch {
                launch {
                    Repo.candidatesFlow(uid, s.id, "callerCandidates").collectLatest { list ->
                        val seen = addedCandidates[s.id] ?: return@collectLatest
                        for (c in list) {
                            if (seen.add(c.candidate)) {
                                val ice = IceCandidate(c.sdpMid, c.sdpMLineIndex, c.candidate)
                                RtcCore.onRtc {
                                    if (remoteSet[s.id] == true) pc.addIceCandidate(ice)
                                    else pendingRemote[s.id]?.add(ice)
                                }
                            }
                        }
                    }
                }
                launch {
                    Repo.sessionFlow(uid, s.id).collectLatest { doc ->
                        if (doc == null || doc.status == "ended") {
                            close(s.id)
                        } else {
                            RtcCore.onRtc { RtcCore.applyBitrate(pc, doc.quality) }
                        }
                    }
                }
            }
        }
    }

    fun close(id: String) {
        val pc = pcs.remove(id) ?: return
        synchronized(starting) { starting.remove(id) }
        jobs.remove(id)?.cancel()
        addedCandidates.remove(id)
        remoteSet.remove(id)
        pendingRemote.remove(id)
        onLiveEnd()
        RtcCore.onRtc {
            runCatching { pc.close() }
            if (pcs.isEmpty()) camera.rtcObserver = null
        }
    }

    fun closeAll() {
        pcs.keys.toList().forEach { close(it) }
        RtcCore.onRtc {
            camera.rtcObserver = null
            runCatching { videoTrack?.dispose() }
            runCatching { videoSource?.dispose() }
            videoTrack = null; videoSource = null
        }
    }
}