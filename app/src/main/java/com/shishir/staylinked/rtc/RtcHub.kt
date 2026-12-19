package com.shishir.staylinked.rtc

import android.content.Context
import com.shishir.staylinked.camera.CameraEngine
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.IceCandidateDoc
import com.shishir.staylinked.data.model.SessionDoc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.webrtc.*

/** Hub side: answers live-feed offers, streams camera frames + plays talk audio. */
class RtcHub(
    ctx: Context,
    private val uid: String,
    private val myId: String,
    private val scope: CoroutineScope,
    private val camera: CameraEngine,
    private val onLiveStart: () -> Unit = {},
    private val onLiveEnd: () -> Unit = {}
) {
    private val factory = RtcCore.factory(ctx)
    private val pcs = HashMap<String, PeerConnection>()
    private val jobs = HashMap<String, Job>()
    private val addedCandidates = HashMap<String, MutableSet<String>>()
    private val remoteSet = HashMap<String, Boolean>()
    private val pendingRemote = HashMap<String, MutableList<IceCandidate>>()
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null

    fun handleSession(s: SessionDoc) {
        if (s.status != "offering" || pcs.containsKey(s.id) || s.offerSdp.isBlank()) return
        val pc = factory.createPeerConnection(RtcCore.iceServers(), object : PeerConnection.Observer {
                override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
                override fun onIceConnectionReceivingChange(p0: Boolean) {}
                override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(c: IceCandidate?) {
                    c ?: return
                    scope.launch {
                        runCatching {
                            Repo.addCandidate(uid, s.id, "calleeCandidates",
                                IceCandidateDoc(c.sdpMid ?: "", c.sdpMLineIndex, c.sdp))
                        }
                    }
                }
                override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
                override fun onAddStream(p0: MediaStream?) {}
                override fun onRemoveStream(p0: MediaStream?) {}
                override fun onDataChannel(p0: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
        }) ?: return
        pcs[s.id] = pc
        addedCandidates[s.id] = mutableSetOf()
        remoteSet[s.id] = false
        pendingRemote[s.id] = mutableListOf()
        onLiveStart()

        RtcCore.onRtc {
            if (videoSource == null) {
                videoSource = factory.createVideoSource(false)
                videoTrack = factory.createVideoTrack("hub-video", videoSource)
            }
            pc.addTrack(videoTrack, listOf("staylinked"))
            camera.rtcObserver = videoSource!!.capturerObserver

            pc.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription?) {}
                override fun onSetSuccess() {
                    remoteSet[s.id] = true
                    pendingRemote.remove(s.id)?.forEach { pc.addIceCandidate(it) }
                    pc.createAnswer(object : SdpObserver {
                        override fun onCreateSuccess(answer: SessionDescription?) {
                            answer ?: return
                            pc.setLocalDescription(object : SdpObserver {
                                override fun onCreateSuccess(p0: SessionDescription?) {}
                                override fun onSetSuccess() {
                                    scope.launch {
                                        runCatching {
                                            Repo.updateSession(uid, s.id, mapOf(
                                                "answerType" to answer.type.canonicalForm(),
                                                "answerSdp" to answer.description,
                                                "status" to "active"
                                            ))
                                        }
                                    }
                                    RtcCore.applyBitrate(pc, s.quality)
                                }
                                override fun onCreateFailure(p0: String?) {}
                                override fun onSetFailure(p0: String?) {}
                            }, answer)
                        }
                        override fun onSetSuccess() {}
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, MediaConstraints())
                }
                override fun onCreateFailure(p0: String?) {}
                override fun onSetFailure(p0: String?) { close(s.id) }
            }, SessionDescription(SessionDescription.Type.OFFER, s.offerSdp))
        }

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

    fun close(id: String) {
        val pc = pcs.remove(id) ?: return
        jobs.remove(id)?.cancel()
        addedCandidates.remove(id)
        remoteSet.remove(id)
        pendingRemote.remove(id)
        onLiveEnd()
        RtcCore.onRtc {
            runCatching { pc.close() }
            if (pcs.isEmpty()) {
                camera.rtcObserver = null
                runCatching { videoTrack?.dispose() }
                runCatching { videoSource?.dispose() }
                videoTrack = null; videoSource = null
            }
        }
    }

    fun closeAll() {
        pcs.keys.toList().forEach { close(it) }
    }
}