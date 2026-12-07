package com.buddyapps.aetherprivacy

import android.content.Context
import android.content.SharedPreferences

/**
 * Every setting lives in the app's private SharedPreferences. Nothing leaves the device.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var sensitivity: Int
        get() = sp.getInt(K_SENS, 100).coerceIn(50, 150)
        set(value) = sp.edit().putInt(K_SENS, value.coerceIn(50, 150)).apply()

    var minDark: Int
        get() = sp.getInt(K_MIN, 0).coerceIn(0, 60)
        set(value) = sp.edit().putInt(K_MIN, value.coerceIn(0, 60)).apply()

    var maxDark: Int
        get() = sp.getInt(K_MAX, 85).coerceIn(40, 100)
        set(value) = sp.edit().putInt(K_MAX, value.coerceIn(40, 100)).apply()

    var smoothness: Int
        get() = sp.getInt(K_SMOOTH, 55).coerceIn(0, 100)
        set(value) = sp.edit().putInt(K_SMOOTH, value.coerceIn(0, 100)).apply()

    /** 0 = Standard (60°), 1 = Maximum (45°), 2 = Automatic (50°). */
    var mode: Int
        get() = sp.getInt(K_MODE, 0).coerceIn(0, 2)
        set(value) = sp.edit().putInt(K_MODE, value.coerceIn(0, 2)).apply()

    /** Preferred viewing angle, subtracted from the measured tilt. */
    var offsetDeg: Int
        get() = sp.getInt(K_OFFSET, 0).coerceIn(-15, 15)
        set(value) = sp.edit().putInt(K_OFFSET, value.coerceIn(-15, 15)).apply()

    var calibrated: Boolean
        get() = sp.getBoolean(K_CAL_OK, false)
        set(value) = sp.edit().putBoolean(K_CAL_OK, value).apply()

    fun normal(axis: Int): Float = sp.getFloat(K_CAL + axis, 0f)

    fun saveNormal(x: Float, y: Float, z: Float) {
        sp.edit()
            .putFloat(K_CAL + 0, x)
            .putFloat(K_CAL + 1, y)
            .putFloat(K_CAL + 2, z)
            .putBoolean(K_CAL_OK, true)
            .apply()
    }

    var useCamera: Boolean
        get() = sp.getBoolean(K_CAMERA, false)
        set(value) = sp.edit().putBoolean(K_CAMERA, value).apply()

    var faceBase: Float
        get() = sp.getFloat(K_FACE_BASE, 0f)
        set(value) = sp.edit().putFloat(K_FACE_BASE, value).apply()

    var faceSensitivity: Int
        get() = sp.getInt(K_FACE_SENS, 100).coerceIn(50, 150)
        set(value) = sp.edit().putInt(K_FACE_SENS, value.coerceIn(50, 150)).apply()

    var faceMin: Int
        get() = sp.getInt(K_FACE_MIN, 0).coerceIn(0, 60)
        set(value) = sp.edit().putInt(K_FACE_MIN, value.coerceIn(0, 60)).apply()

    var faceMax: Int
        get() = sp.getInt(K_FACE_MAX, 90).coerceIn(40, 100)
        set(value) = sp.edit().putInt(K_FACE_MAX, value.coerceIn(40, 100)).apply()

    var resumeOnBoot: Boolean
        get() = sp.getBoolean(K_BOOT, false)
        set(value) = sp.edit().putBoolean(K_BOOT, value).apply()

    companion object {
        const val FILE = "aether_privacy"
        const val K_SENS = "sensitivity"
        const val K_MIN = "min_darkness"
        const val K_MAX = "max_darkness"
        const val K_SMOOTH = "smoothness"
        const val K_MODE = "mode"
        const val K_OFFSET = "offset"
        const val K_CAL = "cal_normal_"
        const val K_CAL_OK = "calibrated"
        const val K_CAMERA = "face_privacy"
        const val K_FACE_BASE = "face_baseline"
        const val K_FACE_SENS = "face_sensitivity"
        const val K_FACE_MIN = "face_min"
        const val K_FACE_MAX = "face_max"
        const val K_BOOT = "resume_on_boot"
    }
}
