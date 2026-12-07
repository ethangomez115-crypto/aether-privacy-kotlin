package com.buddyapps.aetherprivacy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private val overlayOk = mutableStateOf(false)
    private val cameraOk = mutableStateOf(false)
    private val mode = mutableStateOf(0)
    private val useCamera = mutableStateOf(false)

    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraOk.value = granted
            if (granted) {
                prefs.useCamera = true
                useCamera.value = true
                ShieldService.refresh(this)
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        mode.value = prefs.mode
        useCamera.value = prefs.useCamera

        setContent {
            val running by Live.running.collectAsState()
            val angle by Live.angle.collectAsState()
            val darkness by Live.darkness.collectAsState()
            val sensorKind by Live.sensorKind.collectAsState()
            val faceState by Live.faceState.collectAsState()
            val faceLabel by Live.faceLabel.collectAsState()
            val faceSize by Live.faceSize.collectAsState()
            val faceOffset by Live.faceOffset.collectAsState()

            AetherScreen(
                running = running,
                angle = angle,
                darkness = darkness,
                sensorKind = sensorKind,
                mode = mode.value,
                useCamera = useCamera.value,
                faceState = faceState,
                faceLabel = faceLabel,
                faceSize = faceSize,
                faceOffset = faceOffset,
                overlayOk = overlayOk.value,
                cameraOk = cameraOk.value,
                onDial = { toggleShield(running) },
                onPreview = { previewShield() },
                onCalibrate = { calibrate() },
                onMode = {
                    mode.value = it
                    prefs.mode = it
                },
                onCameraToggle = {
                    if (cameraOk.value) {
                        val next = !prefs.useCamera
                        useCamera.value = next
                        prefs.useCamera = next
                        ShieldService.refresh(this)
                    } else {
                        cameraPermission.launch(Manifest.permission.CAMERA)
                    }
                },
                onOverlaySettings = { openOverlaySettings() }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        prefs = Prefs(this)
        overlayOk.value = Settings.canDrawOverlays(this)
        cameraOk.value = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        useCamera.value = prefs.useCamera
        mode.value = prefs.mode
        ShieldService.uiVisible(this, true)
    }

    override fun onPause() {
        ShieldService.uiVisible(this, false)
        super.onPause()
    }

    private fun toggleShield(running: Boolean) {
        if (running) {
            ShieldService.stop(this)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ShieldService.start(this)
    }

    private fun previewShield() {
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            return
        }
        ShieldService.preview(this)
    }

    private fun calibrate() {
        if (!ShieldService.running) {
            toast("Start the shield first")
            return
        }
        ShieldService.calibrate(this)
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Throwable) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()
    }
}

/* ---------------------------------------------------------------------- colours */

private object C {
    val background = Color(0xFF050507)
    val card = Color(0xFF0E0E14)
    val purple = Color(0xFFB44BFF)
    val cyan = Color(0xFF3FE0FF)
    val dim = Color(0xFF8A8A9A)
    val good = Color(0xFF3BE38B)
    val warn = Color(0xFFFFC24B)
    val danger = Color(0xFFFF5C7A)
}

/* ---------------------------------------------------------------------- screen */

@Composable
private fun AetherScreen(
    running: Boolean,
    angle: Float,
    darkness: Float,
    sensorKind: Int,
    mode: Int,
    useCamera: Boolean,
    faceState: Int,
    faceLabel: String,
    faceSize: Float,
    faceOffset: Float,
    overlayOk: Boolean,
    cameraOk: Boolean,
    onDial: () -> Unit,
    onPreview: () -> Unit,
    onCalibrate: () -> Unit,
    onMode: (Int) -> Unit,
    onCameraToggle: () -> Unit,
    onOverlaySettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(C.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "ÆTHER PRIVACY",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Text(
                    "Your screen. Your privacy. Your control.",
                    color = C.dim,
                    fontSize = 11.sp,
                    letterSpacing = 0.5.sp
                )
            }
            Text(
                "v2.0",
                color = C.dim,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(Modifier.height(28.dp))

        ShieldDial(active = running, intensity = darkness, onClick = onDial)

        Spacer(Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Stat("TILT", "${angle.roundToInt()}°", Modifier.weight(1f))
            Stat("INTENSITY", "${(darkness * 100).roundToInt()}%", Modifier.weight(1f))
            Stat(
                "SENSOR",
                when (sensorKind) {
                    TiltEngine.KIND_ROTATION -> "ROT VEC"
                    TiltEngine.KIND_ACCEL -> "ACCEL"
                    else -> "NONE"
                },
                Modifier.weight(1f),
                when (sensorKind) {
                    TiltEngine.KIND_NONE -> C.danger
                    else -> C.good
                }
            )
        }

        Spacer(Modifier.height(14.dp))

        Card {
            SectionHeader("MODE", modeName(mode))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ModeChip("Standard", mode == 0, Modifier.weight(1f)) { onMode(0) }
                ModeChip("Maximum", mode == 1, Modifier.weight(1f)) { onMode(1) }
                ModeChip("Automatic", mode == 2, Modifier.weight(1f)) { onMode(2) }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                modeHint(mode),
                color = C.dim,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
        }

        Spacer(Modifier.height(12.dp))

        Card {
            SectionHeader("SHIELD", if (running) "ACTIVE" else "OFF")
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AetherButton(
                    "Preview 55 %",
                    false,
                    Modifier.weight(1f),
                    onPreview
                )
                AetherButton(
                    "Calibrate",
                    true,
                    Modifier.weight(1f),
                    onCalibrate
                )
            }
            Spacer(Modifier.height(9.dp))
            Text(
                "Preview shows the layer for 2.6 s even with the shield off. Calibrate while " +
                    "holding the phone the way you normally read.",
                color = C.dim,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
        }

        Spacer(Modifier.height(12.dp))

        Card {
            val (label, colour) = faceStatus(useCamera, faceState)
            SectionHeader("FACE PRIVACY", label, colour)
            Spacer(Modifier.height(9.dp))
            Text(
                if (useCamera && faceState == FaceEngine.STATE_RUNNING) {
                    "$faceLabel · size ${(faceSize * 100).roundToInt()}% · " +
                        "off-centre ${(faceOffset * 100).roundToInt()}%"
                } else {
                    "Front camera, on-device only. Frames are analysed once and dropped — " +
                        "nothing is stored, nothing is sent. Off by default."
                },
                color = C.dim,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(12.dp))
            AetherButton(
                if (useCamera) "Disable face privacy" else "Enable face privacy",
                false,
                Modifier.fillMaxWidth(),
                onCameraToggle
            )
            if (!cameraOk && useCamera) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Camera permission is missing — tap the button again to grant it.",
                    color = C.warn,
                    fontSize = 10.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Card {
            SectionHeader(
                "DISPLAY OVER OTHER APPS",
                if (overlayOk) "ALLOWED" else "NEEDED",
                if (overlayOk) C.good else C.warn
            )
            Spacer(Modifier.height(9.dp))
            Text(
                if (overlayOk) {
                    "The shield can be drawn above other apps. Everything else is optional."
                } else {
                    "Without this the shield cannot be drawn. Tap to open the system setting."
                },
                color = C.dim,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(12.dp))
            AetherButton(
                if (overlayOk) "Open permission settings" else "Allow display over other apps",
                !overlayOk,
                Modifier.fillMaxWidth(),
                onOverlaySettings
            )
        }

        Spacer(Modifier.height(22.dp))

        Text(
            "Software-only privacy: it dims what others can see, it cannot narrow the " +
                "panel's physical viewing angle. No internet permission, no analytics.",
            color = C.dim.copy(alpha = 0.8f),
            fontSize = 9.5.sp,
            lineHeight = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(Modifier.height(14.dp))
    }
}

/* ---------------------------------------------------------------------- pieces */

@Composable
private fun ShieldDial(active: Boolean, intensity: Float, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(236.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(
                        if (active) C.cyan.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.03f),
                        Color.Transparent
                    )
                )
            )
            .border(
                1.dp,
                if (active) C.cyan.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                CircleShape
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val stroke = 6.dp.toPx()
            drawCircle(color = Color.White.copy(alpha = 0.06f), style = Stroke(stroke))
            if (intensity > 0.01f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(C.cyan, C.purple, C.cyan)),
                    startAngle = -90f,
                    sweepAngle = 360f * intensity.coerceIn(0f, 1f),
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (active) "PROTECTION" else "SHIELD",
                color = if (active) C.cyan else C.dim,
                fontSize = 11.sp,
                letterSpacing = 3.sp
            )
            Text(
                if (active) "ON" else "OFF",
                color = Color.White,
                fontSize = 46.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
            Text(
                if (active) "tap to stop" else "tap to start",
                color = C.dim,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, colour: Color = Color.White) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(C.card)
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = C.dim, fontSize = 8.5.sp, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            color = colour,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(C.card)
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        content()
    }
}

@Composable
private fun SectionHeader(title: String, value: String, colour: Color = C.dim) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = C.dim, fontSize = 9.sp, letterSpacing = 1.6.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            color = colour,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) C.purple.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
            .border(
                1.dp,
                if (selected) C.purple.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(11.dp)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) C.purple else C.dim,
            fontSize = 10.sp,
            letterSpacing = 0.4.sp
        )
    }
}

@Composable
private fun AetherButton(
    text: String,
    accent: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (accent) C.cyan.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f))
            .border(
                1.dp,
                if (accent) C.cyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f),
                RoundedCornerShape(13.dp)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (accent) C.cyan else Color.White,
            fontSize = 12.sp,
            letterSpacing = 0.6.sp
        )
    }
}

private fun modeName(mode: Int): String = when (mode) {
    1 -> "MAXIMUM"
    2 -> "AUTOMATIC"
    else -> "STANDARD"
}

private fun modeHint(mode: Int): String = when (mode) {
    1 -> "Dimming reaches 100 % at 45° — the most aggressive curve."
    2 -> "A blended 50° curve: quick at small angles, gentle at the end."
    else -> "Dimming reaches 100 % at 60° — the comfortable everyday curve."
}

private fun faceStatus(useCamera: Boolean, state: Int): Pair<String, Color> {
    if (!useCamera || state == FaceEngine.STATE_OFF) return "OFF" to C.dim
    return when (state) {
        FaceEngine.STATE_RUNNING -> "RUNNING" to C.good
        FaceEngine.STATE_STARTING -> "STARTING" to C.dim
        FaceEngine.STATE_NO_PERMISSION -> "PERMISSION" to C.warn
        FaceEngine.STATE_NO_CAMERA -> "NO CAMERA" to C.danger
        FaceEngine.STATE_ERROR -> "ERROR" to C.danger
        else -> "OFF" to C.dim
    }
}
