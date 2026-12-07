package com.buddyapps.aetherprivacy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max

/**
 * Draws the shield and keeps it in step with the tilt engine (and, optionally, the face engine).
 *
 * The overlay window is added once and only its alpha changes: it can therefore never get
 * stuck invisible behind a visibility flag. It is FLAG_NOT_TOUCHABLE and FLAG_NOT_FOCUSABLE,
 * so every tap, swipe and keystroke goes to the app underneath.
 */
class ShieldService : Service(), TiltEngine.Listener, FaceEngine.Listener {

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var engine: TiltEngine
    private lateinit var face: FaceEngine

    private var overlay: View? = null
    private var screenOn = true
    private var hidden = false
    private var tiltDark = 0f
    private var faceDark = 0f
    private var previewUntil = 0L
    private var previewOnly = false
    private var receiver: BroadcastReceiver? = null

    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        engine = TiltEngine(this, prefs)
        engine.listener = this
        face = FaceEngine(this)
        face.listener = this
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopShield()
                return START_NOT_STICKY
            }

            ACTION_PREVIEW -> {
                preview()
                return START_STICKY
            }

            ACTION_CALIBRATE -> {
                calibrate()
                return START_STICKY
            }

            ACTION_REFRESH -> {
                prefs = Prefs(this)
                Live.sensorKind.value = engine.kind
                refreshCamera()
                return START_STICKY
            }

            ACTION_HIDE -> {
                applyHidden(true)
                return START_STICKY
            }

            ACTION_SHOW -> {
                applyHidden(false)
                return START_STICKY
            }

            else -> startShield()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /* ------------------------------------------------------------------ shield */

    private fun startShield() {
        prefs = Prefs(this)
        if (!Settings.canDrawOverlays(this)) {
            toast("Display over other apps is not allowed yet")
            stopSelf()
            return
        }
        if (!startForegroundCompat()) return
        if (!addOverlay()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        running = true
        Live.running.value = true
        screenOn = true
        hidden = !tokens.isEmpty()

        if (engine.kind == TiltEngine.KIND_NONE) engine.start()
        Live.sensorKind.value = engine.kind

        if (engine.kind == TiltEngine.KIND_NONE) {
            toast("No motion sensor found — the shield cannot follow tilt")
        } else if (!engine.isCalibrated()) {
            main.postDelayed({
                if (!engine.isCalibrated()) engine.calibrate()
            }, 400L)
        }

        registerScreenReceiver()
        updateAlpha()
        if (prefs.useCamera) startCamera()
    }

    private fun stopShield() {
        running = false
        Live.running.value = false
        previewUntil = 0L
        previewOnly = false
        faceDark = 0f
        tiltDark = 0f
        try {
            face.stop()
        } catch (_: Throwable) {
        }
        try {
            engine.stop()
        } catch (_: Throwable) {
        }
        unregisterScreenReceiver()
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun preview() {
        prefs = Prefs(this)
        if (!Settings.canDrawOverlays(this)) {
            toast("Display over other apps is not allowed yet")
            stopSelf()
            return
        }
        if (!startForegroundCompat()) return
        if (!addOverlay()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        previewOnly = !running
        previewUntil = SystemClock.elapsedRealtime() + 2600L
        updateAlpha()
        main.postDelayed({
            previewUntil = 0L
            if (previewOnly) {
                previewOnly = false
                removeOverlay()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                updateAlpha()
            }
        }, 2650L)
    }

    private fun calibrate() {
        prefs = Prefs(this)
        if (engine.kind == TiltEngine.KIND_NONE) engine.start()
        val done = engine.calibrate()
        toast(if (done) "Calibrated — this pose is now 0°" else "Hold still a moment, then calibrate")
        if (prefs.useCamera && face.isRunning()) face.calibrate()
    }

    private fun refreshCamera() {
        if (prefs.useCamera) startCamera() else stopCamera()
    }

    private fun startCamera() {
        if (!prefs.useCamera || !face.hasPermission()) return
        try {
            face.start()
        } catch (t: Throwable) {
            toast("Camera could not start: ${t.javaClass.simpleName}")
        }
    }

    private fun stopCamera() {
        try {
            face.stop()
        } catch (_: Throwable) {
        }
        faceDark = 0f
        Live.faceState.value = FaceEngine.STATE_OFF
        Live.faceLabel.value = "Camera off"
    }

    /* ------------------------------------------------------------------ overlay */

    private fun addOverlay(): Boolean {
        if (overlay != null) return true
        val view = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return try {
            wm.addView(view, lp)
            overlay = view
            true
        } catch (t: Throwable) {
            toast("Shield could not be drawn (${t.javaClass.simpleName})")
            false
        }
    }

    private fun removeOverlay() {
        val view = overlay ?: return
        overlay = null
        try {
            wm.removeView(view)
        } catch (_: Throwable) {
        }
    }

    private fun updateAlpha() {
        val view = overlay ?: return
        val target = when {
            hidden || !screenOn -> 0f
            previewUntil > SystemClock.elapsedRealtime() -> 0.55f
            else -> max(tiltDark, faceDark).coerceIn(0f, 1f)
        }
        if (abs(view.alpha - target) >= 0.004f) view.alpha = target
    }

    private fun applyHidden(hide: Boolean) {
        hidden = hide
        updateAlpha()
    }

    /* ------------------------------------------------------------------ engine callbacks */

    override fun onTilt(angleDeg: Float, darkness: Float) {
        tiltDark = darkness
        Live.angle.value = angleDeg
        Live.sensorKind.value = engine.kind
        Live.darkness.value = max(darkness, faceDark)
        main.post { updateAlpha() }
    }

    override fun onFace(state: Int, label: String, darkness: Float, size: Float, offset: Float) {
        faceDark = if (state == FaceEngine.STATE_RUNNING) darkness else 0f
        Live.faceState.value = state
        Live.faceLabel.value = label
        Live.faceSize.value = size
        Live.faceOffset.value = offset
        Live.darkness.value = max(tiltDark, faceDark)
        main.post { updateAlpha() }
    }

    /* ------------------------------------------------------------------ screen state */

    private fun registerScreenReceiver() {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOn = false
                        updateAlpha()
                        stopCamera()
                    }

                    Intent.ACTION_SCREEN_ON -> {
                        screenOn = true
                        updateAlpha()
                        if (running && prefs.useCamera) startCamera()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        try {
            ContextCompat.registerReceiver(
                this,
                r,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiver = r
        } catch (_: Throwable) {
        }
    }

    private fun unregisterScreenReceiver() {
        val r = receiver ?: return
        receiver = null
        try {
            unregisterReceiver(r)
        } catch (_: Throwable) {
        }
    }

    /* ------------------------------------------------------------------ notification */

    private fun startForegroundCompat(): Boolean {
        val notification = buildNotification("Shield active")
        val cameraType = prefs.useCamera && face.hasPermission()
        return try {
            val type = if (Build.VERSION.SDK_INT >= 34) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    (if (cameraType) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
            true
        } catch (t: Throwable) {
            try {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= 34)
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                )
                true
            } catch (t2: Throwable) {
                toast("The shield could not start (${t2.javaClass.simpleName})")
                stopSelf()
                false
            }
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val calibrate = PendingIntent.getService(
            this,
            2,
            Intent(this, ShieldService::class.java).setAction(ACTION_CALIBRATE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            3,
            Intent(this, ShieldService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("ÆTHER PRIVACY")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Calibrate", calibrate)
            .addAction(0, "Turn off", stop)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(
            CHANNEL,
            getString(R.string.shield_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.shield_channel_desc)
            setShowBadge(false)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun toast(text: String) {
        try {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        running = false
        Live.running.value = false
        try {
            face.release()
        } catch (_: Throwable) {
        }
        try {
            engine.stop()
        } catch (_: Throwable) {
        }
        unregisterScreenReceiver()
        removeOverlay()
        instance = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.buddyapps.aetherprivacy.action.START"
        const val ACTION_STOP = "com.buddyapps.aetherprivacy.action.STOP"
        const val ACTION_PREVIEW = "com.buddyapps.aetherprivacy.action.PREVIEW"
        const val ACTION_REFRESH = "com.buddyapps.aetherprivacy.action.REFRESH"
        const val ACTION_CALIBRATE = "com.buddyapps.aetherprivacy.action.CALIBRATE"
        const val ACTION_HIDE = "com.buddyapps.aetherprivacy.action.HIDE"
        const val ACTION_SHOW = "com.buddyapps.aetherprivacy.action.SHOW"

        private const val CHANNEL = "aether_shield"
        private const val NOTIF_ID = 4210

        @Volatile
        var running = false
            private set

        @Volatile
        private var instance: ShieldService? = null

        private val tokens = LinkedHashSet<Any>()

        /** Hides the shield while one of our own activities is on screen. */
        fun uiVisible(token: Any, visible: Boolean) {
            val empty: Boolean
            synchronized(tokens) {
                if (visible) tokens.add(token) else tokens.remove(token)
                empty = tokens.isEmpty()
            }
            instance?.applyHidden(!empty)
        }

        fun start(context: Context) {
            val intent = Intent(context, ShieldService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ShieldService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun refresh(context: Context) {
            if (!running) return
            val intent = Intent(context, ShieldService::class.java).setAction(ACTION_REFRESH)
            context.startService(intent)
        }

        fun preview(context: Context) {
            val intent = Intent(context, ShieldService::class.java).setAction(ACTION_PREVIEW)
            context.startForegroundService(intent)
        }

        fun calibrate(context: Context) {
            val intent = Intent(context, ShieldService::class.java).setAction(ACTION_CALIBRATE)
            context.startService(intent)
        }
    }
}
