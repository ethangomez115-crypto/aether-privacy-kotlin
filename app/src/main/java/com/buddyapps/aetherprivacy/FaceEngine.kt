package com.buddyapps.aetherprivacy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Front-camera privacy, fully on-device.
 *
 * CameraX delivers frames to an [ImageAnalysis] use case; each frame (throttled to ~6 fps) is
 * handed to ML Kit's bundled face detector. Only the bounding box is used: how large the face
 * is (distance) and how far it sits from the centre (attention). No image is stored, no frame
 * is uploaded, and the camera is unbound the moment the shield stops.
 */
class FaceEngine(private val context: Context) {

    fun interface Listener {
        fun onFace(state: Int, label: String, darkness: Float, size: Float, offset: Float)
    }

    var listener: Listener? = null

    var state: Int = STATE_OFF
        private set

    var label: String = "Camera off"
        private set

    var darkness: Float = 0f
        private set

    var lastSize: Float = 0f
        private set

    var lastOffset: Float = 0f
        private set

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "aether-face").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    private var prefs = Prefs(context)
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var detector: FaceDetector? = null
    private var running = false

    private var baseline = prefs.faceBase
    private var lastFaceAt = 0L
    private var lastFrameAt = 0L
    private var lastSmoothAt = 0L

    private val lifecycleOwner = object : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun resume() {
            if (registry.currentState != Lifecycle.State.RESUMED) {
                registry.currentState = Lifecycle.State.RESUMED
            }
        }

        fun pause() {
            if (registry.currentState != Lifecycle.State.CREATED) {
                registry.currentState = Lifecycle.State.CREATED
            }
        }
    }

    fun isRunning(): Boolean = running

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun start() {
        if (running) return
        if (!hasPermission()) {
            publish(STATE_NO_PERMISSION, "Camera permission needed", 0f, 0f)
            return
        }
        prefs = Prefs(context)
        baseline = prefs.faceBase
        darkness = 0f
        lastFaceAt = 0L
        lastFrameAt = 0L
        lastSmoothAt = 0L
        running = true
        publish(STATE_STARTING, "Starting camera", 0f, 0f)

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                if (!running) return@addListener
                val p = future.get()
                provider = p
                bind(p)
            } catch (t: Throwable) {
                running = false
                publish(
                    STATE_ERROR,
                    "Camera unavailable (${t.javaClass.simpleName})",
                    0f,
                    0f
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        running = false
        unbind()
        darkness = 0f
        publish(STATE_OFF, "Camera off", 0f, 0f)
    }

    fun release() {
        stop()
        executor.shutdown()
    }

    /** Saves the current face size as "normal viewing distance". */
    fun calibrate(): Boolean {
        if (lastSize < 0.05f) return false
        prefs.faceBase = lastSize
        baseline = lastSize
        return true
    }

    private fun bind(p: ProcessCameraProvider) {
        val det = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setMinFaceSize(0.10f)
                .build()
        )
        detector = det

        val a = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        a.setAnalyzer(executor) { proxy -> analyse(proxy, det) }
        analysis = a

        try {
            lifecycleOwner.resume()
            p.unbindAll()
            p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, a)
            publish(STATE_RUNNING, "Looking for a face", 0f, 0f)
        } catch (t: Throwable) {
            publish(
                STATE_ERROR,
                "No front camera (${t.javaClass.simpleName})",
                0f,
                0f
            )
            unbind()
        }
    }

    private fun unbind() {
        try {
            provider?.unbindAll()
        } catch (_: Throwable) {
        }
        try {
            analysis?.clearAnalyzer()
        } catch (_: Throwable) {
        }
        analysis = null
        try {
            detector?.close()
        } catch (_: Throwable) {
        }
        detector = null
        try {
            lifecycleOwner.pause()
        } catch (_: Throwable) {
        }
    }

    private fun analyse(proxy: ImageProxy, det: FaceDetector) {
        val media = proxy.image
        if (media == null) {
            proxy.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!running || now - lastFrameAt < 150L) {
            proxy.close()
            return
        }
        lastFrameAt = now

        val w = proxy.width.coerceAtLeast(1)
        val h = proxy.height.coerceAtLeast(1)
        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        det.process(input)
            .addOnSuccessListener { faces -> handle(faces, w, h, now) }
            .addOnFailureListener { handle(emptyList(), w, h, now) }
            .addOnCompleteListener { proxy.close() }
    }

    private fun handle(faces: List<Face>, w: Int, h: Int, now: Long) {
        var bestSize = 0f
        var bestOffset = 0f

        for (f in faces) {
            val box = f.boundingBox
            if (box.width() <= 0 || box.height() <= 0) continue
            val size = box.width().toFloat() / w
            val dx = (box.exactCenterX() / w - 0.5f) * 2f
            val dy = (box.exactCenterY() / h - 0.5f) * 2f
            val offset = min(1f, sqrt(dx * dx + dy * dy))
            if (size > bestSize) {
                bestSize = size
                bestOffset = offset
            }
        }

        val present = bestSize > 0.02f
        if (present) {
            lastFaceAt = now
            if (baseline < 0.05f && bestSize > 0.05f) {
                baseline = bestSize
                prefs.faceBase = bestSize
            }
        }

        val base = if (baseline > 0.05f) baseline else 0.35f
        val minDark = (prefs.faceMin / 100f).coerceIn(0f, 1f)
        val maxDark = (prefs.faceMax / 100f).coerceIn(minDark, 1f)

        val away = if (!present) {
            if (lastFaceAt == 0L) 0f
            else (((now - lastFaceAt) - 900f) / 1400f).coerceIn(0f, 1f)
        } else {
            val shrink = ((base - bestSize) / max(0.06f, base * 0.55f)).coerceIn(0f, 1f)
            val off = ((bestOffset - 0.30f) / 0.50f).coerceIn(0f, 1f) * 0.8f
            val crowded = if (faces.size > 1) 0.85f else 0f
            max(shrink, max(off, crowded))
        }

        val gain = prefs.faceSensitivity / 100f
        val target = (minDark + (away * gain).coerceIn(0f, 1f) * (maxDark - minDark))
            .coerceIn(0f, 1f)

        val dt = if (lastSmoothAt == 0L) 0.15f
        else ((now - lastSmoothAt) / 1000f).coerceIn(0.01f, 0.5f)
        lastSmoothAt = now
        val k = (1.0 - exp(-(dt / 0.16))).toFloat()
        darkness = (darkness + (target - darkness) * k).coerceIn(0f, 1f)

        val text = when {
            !present -> "No face in view"
            faces.size > 1 -> "${faces.size} faces — conservative"
            bestOffset > 0.55f -> "Face off to the side"
            baseline > 0.05f && bestSize < baseline * 0.75f -> "Face moved away"
            else -> "Face locked"
        }

        lastSize = bestSize
        lastOffset = bestOffset
        publish(STATE_RUNNING, text, bestSize, bestOffset)
    }

    private fun publish(newState: Int, newLabel: String, size: Float, offset: Float) {
        state = newState
        label = newLabel
        val level = darkness
        main.post {
            listener?.onFace(newState, newLabel, level, size, offset)
        }
    }

    companion object {
        const val STATE_OFF = 0
        const val STATE_STARTING = 1
        const val STATE_RUNNING = 2
        const val STATE_NO_PERMISSION = 3
        const val STATE_NO_CAMERA = 4
        const val STATE_ERROR = 5
    }
}
