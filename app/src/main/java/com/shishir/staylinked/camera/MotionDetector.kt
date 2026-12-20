package com.shishir.staylinked.camera

import androidx.camera.core.ImageProxy
import kotlin.math.abs

/** Lightweight luminance-difference motion detector, hardened against sensor
 *  noise: a single noisy frame never triggers — motion must persist across
 *  consecutive frames, and global exposure/white-balance shifts are ignored. */
class MotionDetector {
    private var prev: ByteArray? = null
    private var streak = 0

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
        prev = cur
        if (p == null || p.size != cur.size) { streak = 0; return false }
        var changed = 0
        var sumDiff = 0L
        for (j in cur.indices) {
            val d = (cur[j].toInt() and 0xFF) - (p[j].toInt() and 0xFF)
            sumDiff += d
            if (abs(d) > 30) changed++
        }
        // Whole-frame brightness shift = auto-exposure / white balance, not motion.
        if (abs(sumDiff.toDouble() / cur.size) > 12) { streak = 0; return false }
        val fraction = changed.toFloat() / cur.size
        // Floor of 1% changed pixels even at max sensitivity — sensor noise
        // alone can flip a few tenths of a percent on a single frame.
        val need = 0.01f + (10 - sensitivity.coerceIn(1, 10)) * 0.004f
        if (fraction > need) streak++ else streak = 0
        // Must persist ~3 consecutive frames (~100 ms) — noise spikes don't.
        return streak >= 3
    }

    fun reset() { prev = null; streak = 0 }
}