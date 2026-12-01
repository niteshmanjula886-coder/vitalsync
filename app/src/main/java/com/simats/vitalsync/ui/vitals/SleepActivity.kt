package com.simats.vitalsync.ui.vitals

import android.Manifest
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.simats.vitalsync.MainActivity
import com.simats.vitalsync.ui.theme.VitalsyncTheme
import com.simats.vitalsync.util.SleepAmbientSoundPlayer
import com.simats.vitalsync.util.SleepAudioEvent
import com.simats.vitalsync.util.SleepAudioMonitor
import com.simats.vitalsync.util.SleepSessionManager
import com.simats.vitalsync.util.SleepSessionState
import com.simats.vitalsync.util.SleepTrackingService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.sin

/**
 * Bedside dark Sleep Tracker Activity displayed over the lock screen while tracking is active.
 * Uses setShowWhenLocked without Device Admin or kiosk pinning, dims initially to 0.01f
 * so the power button or screen timeout turns the display off naturally, and restores
 * normal brightness whenever the user wakes the screen mid-sleep.
 */
class SleepActivity : ComponentActivity() {

    companion object {
        const val EXTRA_FROM_SCREEN_ON = "extra_from_screen_on"
        private const val INITIAL_DIM_BRIGHTNESS = 0.01f
        private const val HOLD_TO_WAKE_DURATION_MS = 1400L
    }

    private lateinit var sleepSessionManager: SleepSessionManager
    private var isLocalScreenReceiverRegistered = false

    private val localScreenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON && sleepSessionManager.sessionState.value.isActive) {
                restoreNormalBrightness()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sleepSessionManager = SleepSessionManager.getInstance(applicationContext)

        configureShowWhenLocked()
        configureSystemBars()

        val fromScreenOn = intent?.getBooleanExtra(EXTRA_FROM_SCREEN_ON, false) == true
        if (fromScreenOn) {
            restoreNormalBrightness()
        } else if (savedInstanceState == null) {
            setScreenBrightness(INITIAL_DIM_BRIGHTNESS)
        }

        setContent {
            VitalsyncTheme(darkTheme = true) {
                val sessionState by sleepSessionManager.sessionState.collectAsState()
                val wakeSignal by sleepSessionManager.brightnessRestoreSignal.collectAsState()
                val liveDb by sleepSessionManager.liveDb.collectAsState()
                val isAudioMonitoring by sleepSessionManager.isAudioMonitoring.collectAsState()
                val activeAudioEvents by sleepSessionManager.currentSessionAudioEvents.collectAsState()

                LaunchedEffect(wakeSignal) {
                    if (wakeSignal > 0L && sessionState.isActive) {
                        restoreNormalBrightness()
                    }
                }

                LaunchedEffect(sessionState.isActive) {
                    if (!sessionState.isActive) {
                        finish()
                    }
                }

                SleepBedsideScreen(
                    sessionState = sessionState,
                    liveDb = liveDb,
                    isAudioMonitoring = isAudioMonitoring,
                    audioEventCount = activeAudioEvents.size,
                    onUpdateAlarmTime = { hour, minute, enabled ->
                        sleepSessionManager.updateWakeAlarmTime(
                            context = applicationContext,
                            newWakeHour = hour,
                            newWakeMinute = minute,
                            newAlarmEnabled = enabled
                        )
                    },
                    onSelectAmbientSound = { sound ->
                        sleepSessionManager.updateAmbientSound(sound)
                    },
                    onSilenceWakeChime = {
                        sleepSessionManager.silenceWakeChime()
                    },
                    onCompleteWakeUp = {
                        sleepSessionManager.completeSleepSession(applicationContext) {
                            val summaryIntent = Intent(this@SleepActivity, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                action = SleepSessionManager.ACTION_OPEN_SLEEP_SUMMARY
                                putExtra("navigate_to", "sleep_summary")
                            }
                            startActivity(summaryIntent)
                            finish()
                        }
                    },
                    onDiscardSleepSession = {
                        sleepSessionManager.discardSleepSession(applicationContext) {
                            val returnIntent = Intent(this@SleepActivity, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra("navigate_to", "sleep")
                            }
                            startActivity(returnIntent)
                            finish()
                        }
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        registerLocalScreenReceiver()
    }

    override fun onStop() {
        super.onStop()
        unregisterLocalScreenReceiver()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_FROM_SCREEN_ON, false)) {
            restoreNormalBrightness()
        }
    }

    private fun configureShowWhenLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    private fun configureSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    private fun setScreenBrightness(level: Float) {
        val params = window.attributes
        params.screenBrightness = level
        window.attributes = params
    }

    private fun restoreNormalBrightness() {
        setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }

    private fun registerLocalScreenReceiver() {
        if (isLocalScreenReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                localScreenOnReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isLocalScreenReceiverRegistered = true
        } catch (_: Exception) {}
    }

    private fun unregisterLocalScreenReceiver() {
        if (!isLocalScreenReceiverRegistered) return
        try {
            unregisterReceiver(localScreenOnReceiver)
        } catch (_: Exception) {
        } finally {
            isLocalScreenReceiverRegistered = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepBedsideScreen(
    sessionState: SleepSessionState,
    liveDb: Int,
    isAudioMonitoring: Boolean,
    audioEventCount: Int,
    onUpdateAlarmTime: (hour: Int, minute: Int, enabled: Boolean) -> Unit,
    onSelectAmbientSound: (String) -> Unit,
    onSilenceWakeChime: () -> Unit,
    onCompleteWakeUp: () -> Unit,
    onDiscardSleepSession: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var hasMicPermission by remember { mutableStateOf(SleepAudioMonitor.hasRecordPermission(context)) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted && sessionState.isActive) {
            SleepTrackingService.start(context)
        }
    }

    var showBackHint by remember { mutableStateOf(false) }
    var showAlarmDialog by remember { mutableStateOf(false) }
    var showSoundDialog by remember { mutableStateOf(false) }
    var showTooShortSheet by remember { mutableStateOf(false) }
    var holdResetTrigger by remember { mutableIntStateOf(0) }

    // Prevent accidental back dismissal while sleep tracking is active
    BackHandler(enabled = sessionState.isActive) {
        showBackHint = true
    }

    LaunchedEffect(showBackHint) {
        if (showBackHint) {
            delay(2200L)
            showBackHint = false
        }
    }

    // Live digital clock tick (1-second resolution)
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val is24Hour = remember { DateFormat.is24HourFormat(context) }
    val currentTimeText = remember(nowMillis, is24Hour) {
        val pattern = if (is24Hour) "HH:mm" else "hh:mm"
        SimpleDateFormat(pattern, Locale.getDefault()).apply {
            timeZone = TimeZone.getDefault()
        }.format(Date(nowMillis))
    }
    val currentAmPmText = remember(nowMillis, is24Hour) {
        if (is24Hour) "" else SimpleDateFormat("a", Locale.getDefault()).apply {
            timeZone = TimeZone.getDefault()
        }.format(Date(nowMillis))
    }
    val currentDateText = remember(nowMillis) {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).apply {
            timeZone = TimeZone.getDefault()
        }.format(Date(nowMillis))
    }
    val elapsedText = remember(sessionState.elapsedSeconds) {
        val h = sessionState.elapsedSeconds / 3600
        val m = (sessionState.elapsedSeconds % 3600) / 60
        "${h}h ${m}m"
    }

    // Ambient background star coordinates
    val stars = remember {
        listOf(
            Triple(0.14f, 0.14f, 1.8f),
            Triple(0.84f, 0.12f, 2.2f),
            Triple(0.24f, 0.28f, 1.4f),
            Triple(0.76f, 0.26f, 1.6f),
            Triple(0.09f, 0.44f, 1.5f),
            Triple(0.91f, 0.42f, 2.0f),
            Triple(0.18f, 0.62f, 1.4f),
            Triple(0.85f, 0.58f, 1.6f)
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "SleepBedsideAnimations")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "StatusPulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF050811),
                        Color(0xFF0B1120),
                        Color(0xFF070B16)
                    )
                )
            )
    ) {
        // Subtle ambient starfield background
        Canvas(modifier = Modifier.fillMaxSize()) {
            stars.forEach { (nx, ny, radiusDp) ->
                drawCircle(
                    color = Color(0xFF94A3B8).copy(alpha = 0.28f),
                    radius = radiusDp.dp.toPx(),
                    center = Offset(size.width * nx, size.height * ny)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. TOP STATUS AREA: "Sleep Tracker / Running" + Live dB Counter
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF111827).copy(alpha = 0.85f))
                            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF34D399).copy(alpha = pulseAlpha))
                        )
                        Text(
                            text = "Sleep Tracker",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFE2E8F0),
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "/",
                            fontSize = 12.5.sp,
                            color = Color(0xFF475569)
                        )
                        Text(
                            text = "Running",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF34D399),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Live dB Counter Pill (or Mic Permission Fallback Pill)
                    if (hasMicPermission) {
                        val dbValue = if (liveDb > 0) liveDb else 32
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF111827).copy(alpha = 0.85f))
                                .border(
                                    1.dp,
                                    if (dbValue >= 55) Color(0xFFF59E0B).copy(alpha = 0.65f) else Color(0xFF1E293B),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Live ambient dB",
                                tint = if (dbValue >= 55) Color(0xFFFBBF24) else Color(0xFF38BDF8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${dbValue}dB",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isAudioMonitoring) Color(0xFFE2E8F0) else Color(0xFF94A3B8),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1E293B).copy(alpha = 0.85f))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(50))
                                .clickable { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MicOff,
                                contentDescription = "Enable Microphone",
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Mic Off",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFDE68A),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = buildString {
                        append("Elapsed $elapsedText")
                        if (hasMicPermission && audioEventCount > 0) {
                            append(" • $audioEventCount audio event")
                            if (audioEventCount > 1) append("s")
                        }
                    },
                    fontSize = 12.sp,
                    color = Color(0xFF64748B),
                    fontWeight = FontWeight.Medium
                )

                if (sessionState.isAlarmTriggered) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1E1B4B))
                            .border(1.dp, Color(0xFF818CF8), RoundedCornerShape(12.dp))
                            .clickable { onSilenceWakeChime() }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = "Silence Chime",
                                tint = Color(0xFFC7D2FE),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Wake chime active · Tap to silence",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFE0E7FF)
                            )
                        }
                    }
                }
            }

            // 2. CENTER DISPLAY: Moon visual, Digital Time, Date, and Smooth Animated Wave Line
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                CrescentMoonVisual(modifier = Modifier.size(92.dp))

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = currentTimeText,
                        fontSize = 62.sp,
                        fontWeight = FontWeight.Light,
                        color = Color(0xFFF8FAFC),
                        letterSpacing = 1.5.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = currentAmPmText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF94A3B8),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = currentDateText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF94A3B8)
                )

                Spacer(modifier = Modifier.height(28.dp))

                AnimatedSleepWave(
                    phase = wavePhase,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                )
            }

            // 3. BOTTOM AREA: Quick Rows (Alarm Window & Sounds & Music) + Long Press to Wake Up
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = showBackHint,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Text(
                        text = "Sleep tracking is active. Long press below to wake up.",
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }

                // Quick Row 1: Wake-Up Alarm ("Set Time")
                val alarmSummary = if (sessionState.alarmEnabled) {
                    SleepSessionManager.formatLocalAlarmTime(
                        context,
                        sessionState.targetWakeHour,
                        sessionState.targetWakeMinute
                    )
                } else {
                    "Off"
                }

                BedsideQuickRow(
                    icon = if (sessionState.alarmEnabled) Icons.Rounded.Alarm else Icons.Rounded.AlarmOff,
                    iconTint = if (sessionState.alarmEnabled) Color(0xFF818CF8) else Color(0xFF64748B),
                    title = "Wake-up alarm",
                    value = alarmSummary,
                    onClick = { showAlarmDialog = true }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Quick Row 2: Sounds & Music
                val soundActive = sessionState.selectedAmbientSound != "Off"
                BedsideQuickRow(
                    icon = if (soundActive) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                    iconTint = if (soundActive) Color(0xFF34D399) else Color(0xFF64748B),
                    title = "Sounds & Music",
                    value = sessionState.selectedAmbientSound,
                    onClick = { showSoundDialog = true }
                )

                Spacer(modifier = Modifier.height(22.dp))

                // Primary Action: "Long press to wake up" with Hold Progress Indicator
                LongPressToWakeButton(
                    holdDurationMs = 1400L,
                    resetTrigger = holdResetTrigger,
                    onCompleted = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val isTooShort = sessionState.elapsedSeconds < SleepSessionManager.MIN_SLEEP_SAVE_SECONDS
                        if (isTooShort) {
                            showTooShortSheet = true
                        } else {
                            onCompleteWakeUp()
                        }
                    }
                )
            }
        }
    }

    // Wake-Up Alarm "Set Time" Configuration Dialog
    if (showAlarmDialog) {
        var tempEnabled by remember(sessionState) { mutableStateOf(sessionState.alarmEnabled) }
        var tempHour by remember(sessionState) { mutableIntStateOf(sessionState.targetWakeHour) }
        var tempMinute by remember(sessionState) { mutableIntStateOf(sessionState.targetWakeMinute) }

        AlertDialog(
            onDismissRequest = { showAlarmDialog = false },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    text = "Wake-Up Alarm",
                    color = Color(0xFFF8FAFC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Enable wake-up alarm",
                            color = Color(0xFFE2E8F0),
                            fontSize = 14.sp
                        )
                        Switch(
                            checked = tempEnabled,
                            onCheckedChange = { tempEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF6366F1)
                            )
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1E293B))
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        tempHour = h
                                        tempMinute = m
                                        tempEnabled = true
                                    },
                                    tempHour,
                                    tempMinute,
                                    DateFormat.is24HourFormat(context)
                                ).show()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Selected Time",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp
                            )
                            Text(
                                text = SleepSessionManager.formatLocalAlarmTime(context, tempHour, tempMinute),
                                color = Color(0xFFF8FAFC),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF4F46E5))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Set Time",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateAlarmTime(tempHour, tempMinute, tempEnabled)
                        showAlarmDialog = false
                    }
                ) {
                    Text("Save", color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAlarmDialog = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            }
        )
    }

    // Sounds & Music Picker Dialog
    if (showSoundDialog) {
        AlertDialog(
            onDismissRequest = { showSoundDialog = false },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    text = "Sounds & Music",
                    color = Color(0xFFF8FAFC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SleepAmbientSoundPlayer.AVAILABLE_SOUNDS.forEach { sound ->
                        val isSelected = sessionState.selectedAmbientSound == sound
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Color(0xFF1E293B) else Color(0xFF0F172A))
                                .border(
                                    1.dp,
                                    if (isSelected) Color(0xFF34D399) else Color(0xFF1E293B),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectAmbientSound(sound)
                                    showSoundDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (sound == "Off") Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = if (isSelected) Color(0xFF34D399) else Color(0xFF94A3B8),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = sound,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color(0xFFF8FAFC) else Color(0xFFCBD5E1)
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSoundDialog = false }) {
                    Text("Close", color = Color(0xFF94A3B8))
                }
            }
        )
    }

    // "Too Short to Save" Bottom-Sheet Caution Modal
    if (showTooShortSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scheduledWakeMillis = remember(
            sessionState.sleepStartMillis,
            sessionState.targetWakeHour,
            sessionState.targetWakeMinute
        ) {
            val baseMillis = if (sessionState.sleepStartMillis > 0L) sessionState.sleepStartMillis else System.currentTimeMillis()
            SleepSessionManager.getInstance(context).computeNextWakeTimeMillis(
                sessionState.targetWakeHour,
                sessionState.targetWakeMinute,
                baseMillis
            )
        }
        val beforeScheduledWake = sessionState.alarmEnabled && System.currentTimeMillis() < scheduledWakeMillis
        val cautionMessage = if (beforeScheduledWake) {
            val wakeTimeFmt = SleepSessionManager.formatLocalAlarmTime(context, sessionState.targetWakeHour, sessionState.targetWakeMinute)
            "This session is under 10 minutes and before your $wakeTimeFmt wake time. Ending now won't save sleep data."
        } else {
            "This session is under 10 minutes. Ending now won't save sleep data."
        }

        ModalBottomSheet(
            onDismissRequest = {
                showTooShortSheet = false
                holdResetTrigger++
            },
            sheetState = sheetState,
            containerColor = Color(0xFF111827),
            contentColor = Color(0xFFF8FAFC),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF59E0B).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Too Short to Save",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF8FAFC)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = cautionMessage,
                    fontSize = 14.sp,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                Spacer(modifier = Modifier.height(22.dp))

                // Primary Action: Keep tracking
                Button(
                    onClick = {
                        showTooShortSheet = false
                        holdResetTrigger++
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF042F2E)
                    )
                ) {
                    Text(
                        text = "Keep tracking",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Secondary Action: End now (discards short session without saving)
                OutlinedButton(
                    onClick = {
                        showTooShortSheet = false
                        onDiscardSleepSession()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color(0xFFF87171)
                    )
                ) {
                    Text(
                        text = "End now",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun CrescentMoonVisual(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.34f

        // Soft outer nocturnal halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF818CF8).copy(alpha = 0.28f),
                    Color(0xFF6366F1).copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = size.minDimension * 0.52f
            ),
            radius = size.minDimension * 0.52f,
            center = Offset(cx, cy)
        )

        // Moon body
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFE0E7FF), Color(0xFFA5B4FC)),
                start = Offset(cx - r, cy - r),
                end = Offset(cx + r, cy + r)
            ),
            radius = r,
            center = Offset(cx, cy)
        )

        // Crescent cutout matching background tone
        drawCircle(
            color = Color(0xFF0A101E),
            radius = r * 0.84f,
            center = Offset(cx + r * 0.42f, cy - r * 0.22f)
        )
    }
}

@Composable
private fun AnimatedSleepWave(
    phase: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        val primaryPath = Path()
        val secondaryPath = Path()

        val steps = 100
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = t * w
            val envelope = sin(t * PI).toFloat()
            val y1 = midY + sin((t * 2.5f * 2.0f * PI.toFloat()) + phase) * (h * 0.28f) * envelope
            val y2 = midY + sin((t * 2.0f * 2.0f * PI.toFloat()) - phase * 0.8f + 1.1f) * (h * 0.20f) * envelope

            if (i == 0) {
                primaryPath.moveTo(x, y1)
                secondaryPath.moveTo(x, y2)
            } else {
                primaryPath.lineTo(x, y1)
                secondaryPath.lineTo(x, y2)
            }
        }

        drawPath(
            path = secondaryPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF34D399).copy(alpha = 0.08f),
                    Color(0xFF38BDF8).copy(alpha = 0.35f),
                    Color(0xFF818CF8).copy(alpha = 0.08f)
                )
            ),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )

        drawPath(
            path = primaryPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF6366F1).copy(alpha = 0.1f),
                    Color(0xFF818CF8).copy(alpha = 0.9f),
                    Color(0xFF34D399).copy(alpha = 0.8f),
                    Color(0xFF6366F1).copy(alpha = 0.1f)
                )
            ),
            style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun BedsideQuickRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF111827).copy(alpha = 0.85f))
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFE2E8F0),
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF94A3B8),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF64748B),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LongPressToWakeButton(
    holdDurationMs: Long,
    resetTrigger: Int = 0,
    onCompleted: () -> Unit
) {
    var isHolding by remember { mutableStateOf(false) }
    var rawProgress by remember { mutableFloatStateOf(0f) }
    var hasCompleted by remember { mutableStateOf(false) }

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            isHolding = false
            hasCompleted = false
            rawProgress = 0f
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 60, easing = LinearEasing),
        label = "WakeHoldProgress"
    )

    LaunchedEffect(isHolding) {
        if (isHolding && !hasCompleted) {
            val startTime = System.currentTimeMillis()
            while (isActive && isHolding && !hasCompleted) {
                val elapsed = System.currentTimeMillis() - startTime
                val progress = (elapsed.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                rawProgress = progress
                if (progress >= 1f) {
                    hasCompleted = true
                    onCompleted()
                    break
                }
                delay(16L)
            }
        } else if (!hasCompleted) {
            rawProgress = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(RoundedCornerShape(31.dp))
            .background(Color(0xFF131B2E))
            .border(
                width = 1.2.dp,
                color = if (isHolding) Color(0xFF34D399) else Color(0xFF2B3654),
                shape = RoundedCornerShape(31.dp)
            )
            .pointerInput(hasCompleted) {
                detectTapGestures(
                    onPress = {
                        if (hasCompleted) return@detectTapGestures
                        isHolding = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            isHolding = false
                        }
                    }
                )
            }
    ) {
        // Horizontal fill progress overlay
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFF059669).copy(alpha = 0.45f),
                            Color(0xFF34D399).copy(alpha = 0.65f)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(34.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { animatedProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF34D399),
                    trackColor = Color(0xFF2B3654),
                    strokeWidth = 2.5.dp
                )
                Icon(
                    imageVector = Icons.Rounded.WbSunny,
                    contentDescription = null,
                    tint = if (isHolding) Color(0xFFFDE68A) else Color(0xFF34D399),
                    modifier = Modifier.size(17.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Text(
                text = if (hasCompleted) {
                    "Waking up..."
                } else if (isHolding) {
                    "Keep holding (${(animatedProgress * 100).toInt()}%)"
                } else {
                    "Long press to wake up"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF8FAFC),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
