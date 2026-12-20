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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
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
    @Volatile var rtcObserver: CapturerObserver? = null
    var onMotion: (() -> Unit)? = null
    var onClipReady: ((File, Int) -> Unit)? = null
    var onStateChanged: ((running: Boolean, recording: Boolean) -> Unit)? = null
    /** When set, motion alerts + auto clips only fire if this returns true
     *  (used to stay silent while the tracked person is home). */
    @Volatile var motionGate: (() -> Boolean)? = null
    /** Called when the camera HAL keeps failing (crash loop). The service must
     *  unbind and back off — CameraX alone would retry forever, draining the
     *  battery and crash-looping the vendor camera provider. */
    var onFatalError: (() -> Unit)? = null
    /** Set after a HAL crash: cap streams to a config this device survives. */
    @Volatile var halSafeMode = false
    private var errCount = 0
    private var lastErrMs = 0L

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
    private var fedFrames = 0L
    private var analysisFrames = 0L
    private var convFailLogged = false

    fun aspectFloat(a: String): Float = when (a) {
        "9:16" -> 9f / 16f
        "1:1" -> 1f
        "4:3" -> 4f / 3f
        else -> 16f / 9f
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
        // Never hang forever if the camera service is wedged.
        val p = kotlinx.coroutines.withTimeout(15_000) {
            ProcessCameraProvider.getInstance(ctx).await()
        }
        provider = p
        // CameraX binds lifecycle observers — MUST happen on the main thread,
        // otherwise LifecycleRegistry throws and the service coroutine dies.
        withContext(Dispatchers.Main) { bind(p) }
        isRunning = true
        android.util.Log.i("SL-Cam", "Camera bound (quality=${effectiveQuality()} aspect=${prefs.aspect} halSafe=$halSafeMode)")
        onStateChanged?.invoke(true, isRecording)
    }

    @SuppressLint("MissingPermission")
    private fun bind(p: ProcessCameraProvider) {
        p.unbindAll()
        motion.reset()
        convFailLogged = false
        analysisFrames = 0
        val q = effectiveQuality()
        // Some vendor HALs (Qualcomm CamX on this Motorola) SIGABRT with
        // "ubsan: add-overflow" on FHD + non-16:9 viewport crops. After one
        // fatal error we cap the record stream to HD for those aspects.
        val recordQ = if (halSafeMode && prefs.aspect != "16:9" && q == "fhd") "hd" else q
        val selector = when (recordQ) {
            "sd" -> QualitySelector.from(Quality.SD, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))
            "hd" -> QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD))
            else -> QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))
        }
        val recorder = Recorder.Builder()
            .setQualitySelector(selector)
            .setExecutor(executor)
            .build()
        val videoCapture = VideoCapture.withOutput(recorder)
        // Motion analysis never needs more than 720p — a 1080p analysis stream
        // alongside FHD record is what pushes fragile HALs over the edge.
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(Size(1280, 720))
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
        // Watch for HAL failures. CameraX auto-retries forever on device
        // errors; after repeated failures we tell the service to back off.
        camera?.cameraInfo?.cameraState?.removeObservers(lifecycle)
        camera?.cameraInfo?.cameraState?.observe(lifecycle) { st ->
            val err = st.error ?: return@observe
            if (err.code == 7 /* do-not-disturb mode */) return@observe
            val now = System.currentTimeMillis()
            if (now - lastErrMs > 60_000) errCount = 0
            lastErrMs = now
            errCount++
            android.util.Log.w("SL-Cam", "Camera state error code=${err.code} count=$errCount")
            if (errCount >= 3) {
                errCount = 0
                halSafeMode = true
                onFatalError?.invoke()
            }
        }
        // Re-apply the torch after a rebind: opening the camera resets it, and
        // the first enableTorch right after bind often fails. Retry off-main.
        if (torchDesired) main.postDelayed({
            if (torchDesired && isRunning) setTorch(true)
        }, 600)
    }

    private var videoCaptureRef: VideoCapture<Recorder>? = null

    private fun onFrame(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (motion.process(image, prefs.motionSensitivity)) {
                lastMotionMs = now
                if (motionGate?.invoke() != false) {
                    onMotion?.invoke()
                    maybeStartClip(now)
                }
            } else if (prefs.continuous && isRecording && now - lastMotionMs < 3000) {
                // keep rolling in continuous mode
            }
            val obs = rtcObserver
            analysisFrames++
            if (analysisFrames % 150L == 0L) {
                android.util.Log.i("SL-Cam", "analysis frames=$analysisFrames rtcObserver=${obs != null} fed=$fedFrames")
            }
            if (obs != null) {
                val buffer = FrameConverter.toI420(image, aspectFloat(prefs.aspect))
                if (buffer != null) {
                    // Monotonic clock: sensor timestamps can reset across camera
                    // restarts and make the encoder drop every frame (black feed).
                    val frame = VideoFrame(buffer, image.imageInfo.rotationDegrees, System.nanoTime())
                    obs.onFrameCaptured(frame)
                    buffer.release()
                    fedFrames++
                    if (fedFrames == 1L || fedFrames % 150L == 0L) android.util.Log.i("SL-Cam", "RTC frames fed: $fedFrames")
                } else if (!convFailLogged) {
                    convFailLogged = true
                    android.util.Log.w("SL-Cam", "FrameConverter returned null (format=${image.format} ${image.width}x${image.height})")
                }
            }
        } catch (e: Exception) {
            if (!convFailLogged) {
                convFailLogged = true
                android.util.Log.e("SL-Cam", "onFrame error", e)
            }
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

    @Volatile private var torchDesired = false

    /** Returns true only if the torch actually switched. Works with or without the camera bound.
     *  Every wait is bounded — a blocking .get() on a dead camera HAL hangs the
     *  calling thread forever (this froze session-end cleanup and left the
     *  camera crash-looping). */
    fun setTorch(on: Boolean): Boolean {
        torchDesired = on
        val cam = camera
        if (cam != null && isRunning) {
            // Right after binding, the first enableTorch can fail — retry briefly.
            repeat(2) { attempt ->
                val ok = runCatching {
                    cam.cameraControl.enableTorch(on)
                        .get(1200, java.util.concurrent.TimeUnit.MILLISECONDS)
                }.isSuccess
                android.util.Log.i("SL-Cam", "Torch via CameraX: on=$on ok=$ok (attempt ${attempt + 1})")
                if (ok) return true
            }
        }
        return torchViaManager(on)
    }

    private fun torchViaManager(on: Boolean): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val id = cm.cameraIdList.firstOrNull { cid ->
            val ch = cm.getCameraCharacteristics(cid)
            ch.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                ch.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ==
                    android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
        } ?: return false
        cm.setTorchMode(id, on)
        android.util.Log.i("SL-Cam", "Torch via CameraManager: on=$on ok=true")
        true
    }.getOrElse {
        android.util.Log.w("SL-Cam", "Torch failed: ${it.message}")
        false
    }

    fun applyPrefs(p: CameraPrefs) {
        val rebind = p.quality != prefs.quality || p.aspect != prefs.aspect
        prefs = p
        if (rebind && isRunning) {
            stopClip()
            main.post { provider?.let { runCatching { bind(it) } } }
        }
    }

    fun stop() {
        stopClip()
        torchDesired = false
        isRunning = false
        // Keep rtcObserver: the live session's video source outlives camera
        // restarts. Nulling it here permanently blacked out the feed after any
        // camera stop/start cycle.
        main.post { provider?.unbindAll() }
        onStateChanged?.invoke(false, false)
    }
}