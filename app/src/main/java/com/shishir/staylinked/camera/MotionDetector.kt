package com.shishir.staylinked.camera

import androidx.camera.core.ImageProxy
import kotlin.math.abs

/** Lightweight luminance-difference motion detector. */
class MotionDetector {
    private var prev: ByteArray? = null
    private var prevW = 0
    private var prevH = 0

    /** sensitivity 1..10 (10 = most sensitive). Returns true on significant motion. */
    fun process(image: ImageProxy, sensitivity: Int): Boolean {
        val plane = image.planes[0]
        val w = image.width; val h = image.height
        val step = 6
        val sw = w / step; val sh = h / step
        if (sw < 4 || sh < 4) return false
        val buf = plane.buffer
        val stride = plane.rowStride
        val cur = ByteArray(sw * sh)
        var i = 0
        for (y in 0 until sh) {
            val rowBase = y * step * stride
            for (x in 0 until sw) {
                cur[i++] = buf.get(rowBase + x * step)
            }
        }
        val p = prev
        prev = cur; prevW = sw; prevH = sh
        if (p == null || p.size != cur.size) return false
        var changed = 0
        for (j in cur.indices) {
            if (abs((cur[j].toInt() and 0xFF) - (p[j].toInt() and 0xFF)) > 24) changed++
        }
        val fraction = changed.toFloat() / cur.size
        val need = (11 - sensitivity.coerceIn(1, 10)) * 0.004f  // sens 10 -> 0.4% pixels
        return fraction > need
    }

    fun reset() { prev = null }
}