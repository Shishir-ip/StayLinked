package com.shishir.staylinked.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sin

/** Loud two-tone siren, synthesized on first use (no binary asset needed). */
class AlarmPlayer(private val ctx: Context) {
    private var player: MediaPlayer? = null
    var playing = false
        private set

    private fun sirenFile(): File {
        val f = File(ctx.cacheDir, "siren.wav")
        if (f.exists() && f.length() > 1000) return f
        val rate = 22050
        val seconds = 4
        val n = rate * seconds
        val data = ByteArray(44 + n * 2)
        fun putInt(off: Int, v: Int) {
            data[off] = (v and 0xFF).toByte(); data[off + 1] = ((v shr 8) and 0xFF).toByte()
            data[off + 2] = ((v shr 16) and 0xFF).toByte(); data[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        fun putShort(off: Int, v: Int) {
            data[off] = (v and 0xFF).toByte(); data[off + 1] = ((v shr 8) and 0xFF).toByte()
        }
        "RIFF".toByteArray().copyInto(data, 0)
        putInt(4, 36 + n * 2)
        "WAVEfmt ".toByteArray().copyInto(data, 8)
        putInt(16, 16); putShort(20, 1); putShort(22, 1)
        putInt(24, rate); putInt(28, rate * 2); putShort(32, 2); putShort(34, 16)
        "data".toByteArray().copyInto(data, 36)
        putInt(40, n * 2)
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val sweep = (t % 1.0)
            val freq = if (sweep < 0.5) 750.0 + 500.0 * (sweep / 0.5) else 1250.0 - 500.0 * ((sweep - 0.5) / 0.5)
            val v = (sin(2 * Math.PI * freq * t) * 32000).toInt().toShort()
            putShort(44 + i * 2, v.toInt())
        }
        FileOutputStream(f).use { it.write(data) }
        return f
    }

    fun start() {
        if (playing) return
        runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(sirenFile().absolutePath)
                isLooping = true
                prepare()
                setVolume(1f, 1f)
                start()
            }
            playing = true
        }
    }

    fun stop() {
        runCatching { player?.stop(); player?.release() }
        player = null
        playing = false
    }
}