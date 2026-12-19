package com.shishir.staylinked.rtc

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.provider.MediaStore
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.nio.ByteBuffer

/**
 * Records the remote live video track to the companion's gallery
 * (Movies/StayLinked) using MediaCodec + MediaMuxer. Video-only.
 */
class RtcRecorder(private val ctx: Context) : VideoSink {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var width = 0
    private var height = 0
    private var startTsNs = -1L
    private var uri: android.net.Uri? = null
    private var pfd: android.os.ParcelFileDescriptor? = null
    private var nv12: ByteArray? = null
    @Volatile private var recording = false
    private val bufferInfo = MediaCodec.BufferInfo()
    var savedPath: String? = null
        private set

    val isRecording: Boolean get() = recording

    fun start(): Boolean {
        if (recording) return false
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "StayLinked_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/StayLinked")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        pfd = ctx.contentResolver.openFileDescriptor(uri!!, "rw") ?: return false
        recording = true
        startTsNs = -1
        return true
    }

    override fun onFrame(frame: VideoFrame) {
        if (!recording) return
        try {
            val buf = frame.buffer.toI420() ?: return
            try {
                encodeFrame(buf, frame.rotation, frame.timestampNs)
            } finally {
                buf.release()
            }
        } catch (_: Exception) {}
    }

    private fun encodeFrame(buf: VideoFrame.I420Buffer, rotation: Int, tsNs: Long) {
        val rot = ((rotation % 360) + 360) % 360
        val swap = rot == 90 || rot == 270
        val w = (if (swap) buf.height else buf.width) and 1.inv()
        val h = (if (swap) buf.width else buf.height) and 1.inv()
        if (w < 32 || h < 32) return

        if (codec == null) {
            width = w; height = h
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(pfd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            nv12 = ByteArray(w * h * 3 / 2)
        }
        if (w != width || h != height) return // ignore mid-stream size changes
        if (startTsNs < 0) startTsNs = tsNs

        toNv12Rotated(buf, rot, nv12!!, width, height)

        val c = codec ?: return
        val inIdx = c.dequeueInputBuffer(0)
        if (inIdx >= 0) {
            val input = c.getInputBuffer(inIdx) ?: return
            input.clear()
            input.put(nv12!!)
            c.queueInputBuffer(inIdx, 0, nv12!!.size, (tsNs - startTsNs) / 1000, 0)
        }
        drain(c)
    }

    private fun drain(c: MediaCodec) {
        while (true) {
            val outIdx = c.dequeueOutputBuffer(bufferInfo, 0)
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer!!.addTrack(c.outputFormat)
                    muxer!!.start()
                    muxerStarted = true
                }
            } else if (outIdx >= 0) {
                val out = c.getOutputBuffer(outIdx)
                if (out != null && muxerStarted && bufferInfo.size > 0) {
                    out.position(bufferInfo.offset)
                    out.limit(bufferInfo.offset + bufferInfo.size)
                    muxer!!.writeSampleData(trackIndex, out, bufferInfo)
                }
                c.releaseOutputBuffer(outIdx, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            } else break
        }
    }

    fun stop() {
        if (!recording) return
        recording = false
        try {
            val c = codec
            if (c != null) {
                val idx = c.dequeueInputBuffer(10_000)
                if (idx >= 0) c.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                val deadline = System.currentTimeMillis() + 1500
                while (System.currentTimeMillis() < deadline) {
                    val outIdx = c.dequeueOutputBuffer(bufferInfo, 10_000)
                    if (outIdx >= 0) {
                        val out = c.getOutputBuffer(outIdx)
                        if (out != null && muxerStarted && bufferInfo.size > 0) {
                            out.position(bufferInfo.offset)
                            out.limit(bufferInfo.offset + bufferInfo.size)
                            muxer?.writeSampleData(trackIndex, out, bufferInfo)
                        }
                        c.releaseOutputBuffer(outIdx, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            trackIndex = muxer!!.addTrack(c.outputFormat)
                            muxer!!.start(); muxerStarted = true
                        }
                    } else break
                }
                c.stop(); c.release()
            }
            if (muxerStarted) { muxer?.stop(); muxer?.release() }
        } catch (_: Exception) {}
        codec = null; muxer = null; muxerStarted = false
        runCatching { pfd?.close() }
        pfd = null
        uri?.let { u ->
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                runCatching { ctx.contentResolver.update(u, values, null, null) }
            }
            savedPath = u.toString()
        }
        uri = null
    }

    private fun toNv12Rotated(src: VideoFrame.I420Buffer, rot: Int, dst: ByteArray, w: Int, h: Int) {
        val sw = src.width; val sh = src.height
        val ys = src.strideY; val us = src.strideU; val vs = src.strideV
        val yBuf = src.dataY; val uBuf = src.dataU; val vBuf = src.dataV
        var yi = 0
        for (r in 0 until h) {
            for (c in 0 until w) {
                val sx: Int; val sy: Int
                when (rot) {
                    90 -> { sx = r; sy = sh - 1 - c }
                    180 -> { sx = sw - 1 - c; sy = sh - 1 - r }
                    270 -> { sx = sw - 1 - r; sy = c }
                    else -> { sx = c; sy = r }
                }
                dst[yi++] = yBuf.get(sy * ys + sx)
            }
        }
        val cw = w / 2; val ch = h / 2
        var ui = w * h
        for (r in 0 until ch) {
            for (c in 0 until cw) {
                val sx: Int; val sy: Int
                when (rot) {
                    90 -> { sx = r * 2; sy = sh - 2 - c * 2 }
                    180 -> { sx = sw - 2 - c * 2; sy = sh - 2 - r * 2 }
                    270 -> { sx = sw - 2 - r * 2; sy = c * 2 }
                    else -> { sx = c * 2; sy = r * 2 }
                }
                val cx = (sx / 2).coerceIn(0, sw / 2 - 1)
                val cy = (sy / 2).coerceIn(0, sh / 2 - 1)
                dst[ui++] = uBuf.get(cy * us + cx)
                dst[ui++] = vBuf.get(cy * vs + cx)
            }
        }
    }
}