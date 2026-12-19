package com.shishir.staylinked.camera

import android.annotation.SuppressLint
import android.content.Context
import android.util.Size
import android.view.Surface
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.model.CameraPrefs
import kotlinx.coroutines.guava.await
import org.webrtc.CapturerObserver
import org.webrtc.VideoFrame
import java.io.File
import java.util.concurrent.Executors

/**
 * CameraX engine: motion detection + timed clip recording + WebRTC frame feed.
 * Runs inside the hub foreground service (screen may be off).
 */
class CameraEngine(
    private val ctx: Context,
    private val lifecycle: LifecycleOwner
) {
    var prefs = CameraPrefs()
        private set
    var rtcObserver: CapturerObserver? = null
    var onMotion: (() -> Unit)? = null
    var onClipReady: ((File, Int) -> Unit)? = null
    var onStateChanged: ((running: Boolean, recording: Boolean) -> Unit)? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var recording: Recording? = null
    private var clipFile: File? = null
    private var clipStartMs = 0L
    private var clipStopRunnable: Runnable? = null
    private val motion = MotionDetector()
    private var lastMotionMs = 0L
    private var lastClipEndMs = 0L
    var isRecording = false
        private set
    var isRunning = false
        private set

    fun aspectFloat(a: String): Float = when (a) {
        "9:16" -> 9f / 16f
        "1:1" -> 1f
        "4:3" -> 4f / 3f
        else -> 16f / 9f
    }

    private fun analysisSize(q: String): Size = when (q) {
        "fhd" -> Size(1920, 1080)
        "hd" -> Size(1280, 720)
        else -> Size(640, 480)
    }

    private fun effectiveQuality(): String {
        if (prefs.quality != "auto") return prefs.quality
        return when (Utils.networkClass(ctx)) {
            "wifi" -> "fhd"
            "cellular" -> "hd"
            else -> "sd"
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun start(newPrefs: CameraPrefs) {
        prefs = newPrefs
        val p = ProcessCameraProvider.getInstance(ctx).await()
        provider = p
        bind(p)
        isRunning = true
        onStateChanged?.invoke(true, isRecording)
    }

    @SuppressLint("MissingPermission")
    private fun bind(p: ProcessCameraProvider) {
        p.unbindAll()
        motion.reset()
        val q = effectiveQuality()
        val selector = when (q) {
            "sd" -> QualitySelector.from(Quality.SD, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))
            "hd" -> QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD))
            else -> QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))
        }
        val recorder = Recorder.Builder()
            .setQualitySelector(selector)
            .setExecutor(executor)
            .build()
        val videoCapture = VideoCapture.withOutput(recorder)
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(analysisSize(q))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
        analysis.setAnalyzer(executor) { image -> onFrame(image) }

        val ar = prefs.aspect
        val rational = when (ar) {
            "9:16" -> android.util.Rational(9, 16)
            "1:1" -> android.util.Rational(1, 1)
            "4:3" -> android.util.Rational(4, 3)
            else -> android.util.Rational(16, 9)
        }
        val rotation = (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.rotation
        val viewPort = ViewPort.Builder(rational, rotation).setScaleType(ViewPort.FILL_CENTER).build()
        val group = UseCaseGroup.Builder()
            .addUseCase(videoCapture)
            .addUseCase(analysis)
            .setViewPort(viewPort)
            .build()
        val selectorCam = CameraSelector.DEFAULT_BACK_CAMERA
        camera = p.bindToLifecycle(lifecycle, selectorCam, group)
        videoCaptureRef = videoCapture
    }

    private var videoCaptureRef: VideoCapture<Recorder>? = null

    private fun onFrame(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (motion.process(image, prefs.motionSensitivity)) {
                lastMotionMs = now
                onMotion?.invoke()
                maybeStartClip(now)
            } else if (prefs.continuous && isRecording && now - lastMotionMs < 3000) {
                // keep rolling in continuous mode
            }
            val obs = rtcObserver
            if (obs != null) {
                val buffer = FrameConverter.toI420(image, aspectFloat(prefs.aspect))
                if (buffer != null) {
                    val frame = VideoFrame(buffer, image.imageInfo.rotationDegrees, image.imageInfo.timestamp)
                    obs.onFrameCaptured(frame)
                    buffer.release()
                }
            }
        } catch (_: Exception) {
        } finally {
            image.close()
        }
    }

    private fun maybeStartClip(now: Long) {
        if (isRecording) return
        if (now - lastClipEndMs < prefs.motionCooldownSec * 1000L) return
        startClip(prefs.clipSeconds)
    }

    @SuppressLint("MissingPermission")
    fun startClip(seconds: Int) {
        val vc = videoCaptureRef ?: return
        if (isRecording) return
        val dir = File(ctx.cacheDir, "clips").apply { mkdirs() }
        val file = File(dir, "clip_${System.currentTimeMillis()}.mp4")
        clipFile = file
        clipStartMs = System.currentTimeMillis()
        val opts = FileOutputOptions.Builder(file).build()
        val pending = vc.output.prepareRecording(ctx, opts)
        val withAudio = if (prefs.recordAudio &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) pending.withAudioEnabled() else pending
        recording = withAudio.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                isRecording = false
                lastClipEndMs = System.currentTimeMillis()
                val f = clipFile
                clipFile = null
                onStateChanged?.invoke(isRunning, false)
                if (event.hasError() || f == null || !f.exists() || f.length() < 1000) {
                    f?.delete()
                } else {
                    val dur = ((System.currentTimeMillis() - clipStartMs) / 1000).toInt().coerceAtLeast(1)
                    onClipReady?.invoke(f, dur)
                    if (prefs.continuous && System.currentTimeMillis() - lastMotionMs < 4000) {
                        main.post { startClip(prefs.clipSeconds) }
                    }
                }
            }
        }
        isRecording = true
        onStateChanged?.invoke(isRunning, true)
        clipStopRunnable = Runnable { stopClip() }
        main.postDelayed(clipStopRunnable!!, seconds * 1000L)
    }

    fun stopClip() {
        clipStopRunnable?.let { main.removeCallbacks(it) }
        clipStopRunnable = null
        runCatching { recording?.stop() }
        recording = null
    }

    fun setTorch(on: Boolean) {
        runCatching { camera?.cameraControl?.enableTorch(on) }
    }

    fun applyPrefs(p: CameraPrefs) {
        val rebind = p.quality != prefs.quality || p.aspect != prefs.aspect
        prefs = p
        if (rebind && isRunning) {
            stopClip()
            provider?.let { bind(it) }
        }
    }

    fun stop() {
        stopClip()
        isRunning = false
        rtcObserver = null
        main.post { provider?.unbindAll() }
        onStateChanged?.invoke(false, false)
    }
}