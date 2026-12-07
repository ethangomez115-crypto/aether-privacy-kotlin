package com.buddyapps.aetherprivacy

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Measures how far the screen has been turned away from the pose the user calibrated.
 *
 * The screen normal (the direction the display faces) is taken from the rotation vector, so
 * turning the phone flat on a table around the vertical axis — yaw — does not dim anything.
 * The accelerometer path is a fallback for devices without a rotation vector: it cannot see
 * yaw either, which is exactly what we want.
 *
 * Darkness follows the same five anchors as the Java build:
 * 0°/0 %, 15°/15 %, 30°/50 %, 45°/85 %, 60°/100 % of the selected range, smoothed with an
 * exponential filter whose time constant follows the Smoothness slider.
 */
class TiltEngine(context: Context, private val prefs: Prefs) : SensorEventListener {

    fun interface Listener {
        fun onTilt(angleDeg: Float, darkness: Float)
    }

    var listener: Listener? = null

    var kind: Int = KIND_NONE
        private set

    private val sm = context.applicationContext
        .getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val matrix = FloatArray(9)
    private val normal = FloatArray(3)
    private val zero = FloatArray(3)
    private var zeroReady = false

    private var smoothed = 0f
    private var lastEventAt = 0L
    private var lastPublishAt = 0L

    companion object {
        const val KIND_NONE = 0
        const val KIND_ROTATION = 1
        const val KIND_ACCEL = 2
    }

    fun start() {
        if (kind != KIND_NONE) return

        rotationSensor?.let {
            if (sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)) {
                kind = KIND_ROTATION
            }
        }
        if (kind == KIND_NONE) {
            accelSensor?.let {
                if (sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)) {
                    kind = KIND_ACCEL
                }
            }
        }
        if (kind == KIND_NONE) return

        zeroReady = prefs.calibrated
        if (zeroReady) {
            zero[0] = prefs.normal(0)
            zero[1] = prefs.normal(1)
            zero[2] = prefs.normal(2)
        } else {
            smoothed = 0f
        }
    }

    fun stop() {
        if (kind != KIND_NONE) sm.unregisterListener(this)
        kind = KIND_NONE
        smoothed = 0f
        lastEventAt = 0L
        listener?.onTilt(0f, 0f)
    }

    /** Remembers the current pose as the clear (0°) pose. */
    fun calibrate(): Boolean {
        if (normal[0] == 0f && normal[1] == 0f && normal[2] == 0f) return false
        zero[0] = normal[0]
        zero[1] = normal[1]
        zero[2] = normal[2]
        zeroReady = true
        smoothed = 0f
        prefs.saveNormal(zero[0], zero[1], zero[2])
        listener?.onTilt(0f, 0f)
        return true
    }

    fun isCalibrated(): Boolean = zeroReady

    fun darknessNow(): Float = smoothed

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                // Third column of the world-from-device matrix: device +Z in world space.
                normal[0] = matrix[2]
                normal[1] = matrix[5]
                normal[2] = matrix[8]
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val g = event.values
                val len = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
                if (len < 0.001f) return
                normal[0] = g[0] / len
                normal[1] = g[1] / len
                normal[2] = g[2] / len
            }

            else -> return
        }

        if (!zeroReady) return

        val dot = (normal[0] * zero[0] + normal[1] * zero[1] + normal[2] * zero[2])
            .coerceIn(-1f, 1f)
        val angle = Math.toDegrees(acos(abs(dot).toDouble())).toFloat()

        val effective = (angle - prefs.offsetDeg).coerceAtLeast(0f) *
            (100f / prefs.sensitivity)
        val target = curve(effective, maxAngle())

        val now = SystemClock.elapsedRealtime()
        val dtMs = if (lastEventAt == 0L) 16L else (now - lastEventAt).coerceIn(1L, 120L)
        lastEventAt = now

        val tau = (0.045f + prefs.smoothness / 100f * 0.55f).coerceAtLeast(0.02f)
        val k = (1.0 - exp(-(dtMs / 1000.0) / tau)).toFloat()
        smoothed += (target - smoothed) * k
        smoothed = smoothed.coerceIn(0f, 1f)

        if (now - lastPublishAt >= 16L) {
            lastPublishAt = now
            listener?.onTilt(angle, smoothed)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun maxAngle(): Float = when (prefs.mode) {
        1 -> 45f
        2 -> 50f
        else -> 60f
    }

    /** Piecewise-linear curve through the documented anchors, scaled to the mode's range. */
    private fun curve(angleDeg: Float, maxAngle: Float): Float {
        val low = (prefs.minDark / 100f).coerceIn(0f, 1f)
        val high = (prefs.maxDark / 100f).coerceIn(low, 1f)
        val t = (angleDeg / maxAngle).coerceIn(0f, 1f)
        val shape = when {
            t <= 0.25f -> t / 0.25f * 0.15f
            t <= 0.50f -> 0.15f + (t - 0.25f) / 0.25f * 0.35f
            t <= 0.75f -> 0.50f + (t - 0.50f) / 0.25f * 0.35f
            else -> 0.85f + (t - 0.75f) / 0.25f * 0.15f
        }
        return (low + shape * (high - low)).coerceIn(0f, 1f)
    }
}
