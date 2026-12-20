package com.shishir.staylinked.camera

import android.graphics.ImageFormat
import androidx.camera.core.ImageProxy
import org.webrtc.JavaI420Buffer
import java.nio.ByteBuffer

/** YUV_420_888 -> WebRTC I420 with optional center-crop to an aspect ratio. */
object FrameConverter {

    fun toI420(image: ImageProxy, cropAspect: Float?): JavaI420Buffer? {
        if (image.format != ImageFormat.YUV_420_888) return null
        val w = image.width
        val h = image.height
        var cw = w; var ch = h; var ox = 0; var oy = 0
        if (cropAspect != null && cropAspect > 0f) {
            val cur = w.toFloat() / h
            if (cur > cropAspect) { cw = (h * cropAspect).toInt(); ox = (w - cw) / 2 }
            else if (cur < cropAspect) { ch = (w / cropAspect).toInt(); oy = (h - ch) / 2 }
            cw -= cw % 2; ch -= ch % 2; ox -= ox % 2; oy -= oy % 2
        }
        if (cw < 16 || ch < 16) return null
        val out = JavaI420Buffer.allocate(cw, ch)
        val y = image.planes[0]; val u = image.planes[1]; val v = image.planes[2]
        copyPlane(y.buffer, y.rowStride, y.pixelStride, ox + oy * y.rowStride,
            out.dataY, out.strideY, cw, ch)
        val cx = cw / 2; val cy = ch / 2
        val cox = ox / 2; val coy = oy / 2
        copyPlane(u.buffer, u.rowStride, u.pixelStride, cox * u.pixelStride + coy * u.rowStride,
            out.dataU, out.strideU, cx, cy)
        copyPlane(v.buffer, v.rowStride, v.pixelStride, cox * v.pixelStride + coy * v.rowStride,
            out.dataV, out.strideV, cx, cy)
        return out
    }

    private fun copyPlane(
        src: ByteBuffer, srcRowStride: Int, srcPixelStride: Int, srcOffset: Int,
        dst: ByteBuffer, dstRowStride: Int, width: Int, height: Int
    ) {
        // Bounds-safe row copy. Camera HALs pad row strides and often truncate
        // the final chroma row, so a naive rowStride*height read runs past the
        // buffer limit and throws (this blacked out the whole live feed for
        // non-16:9 crops). Absolute gets never move the source position.
        val limit = src.limit()
        if (srcOffset >= limit) return
        val row = ByteArray(width * srcPixelStride)
        for (r in 0 until height) {
            val rowStart = srcOffset + r * srcRowStride
            if (rowStart >= limit) break
            val dstRow = r * dstRowStride
            if (srcPixelStride == 1) {
                val n = minOf(width, limit - rowStart)
                val pos = src.position()
                src.position(rowStart)
                src.get(row, 0, n)
                src.position(pos)
                dst.position(dstRow)
                dst.put(row, 0, n)
            } else {
                for (c in 0 until width) {
                    val idx = rowStart + c * srcPixelStride
                    if (idx >= limit) break
                    dst.position(dstRow + c)
                    dst.put(src.get(idx))
                }
            }
        }
        dst.position(0)
    }
}