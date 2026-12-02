package com.simats.vitalsync.ui.vitals

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.media.MediaPlayer
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simats.vitalsync.data.FitnessRepository
import com.simats.vitalsync.data.SleepRecord
import com.simats.vitalsync.data.local.SessionManager
import com.simats.vitalsync.data.model.vitals.LogSleepRequest
import com.simats.vitalsync.data.model.vitals.SleepLogEntryDto
import com.simats.vitalsync.data.network.RetrofitClient
import com.simats.vitalsync.util.SleepAmbientSoundPlayer
import com.simats.vitalsync.util.SleepAudioCategory
import com.simats.vitalsync.util.SleepAudioEvent
import com.simats.vitalsync.util.SleepAudioMonitor
import com.simats.vitalsync.util.SleepSessionManager
import com.simats.vitalsync.ui.theme.CarbonDarkBackground
import com.simats.vitalsync.ui.theme.CarbonDarkBorder
import com.simats.vitalsync.ui.theme.CarbonDarkPurpleAccent
import com.simats.vitalsync.ui.theme.CarbonDarkPurpleBorder
import com.simats.vitalsync.ui.theme.CarbonDarkPurplePill
import com.simats.vitalsync.ui.theme.CarbonDarkPurpleSurface
import com.simats.vitalsync.ui.theme.CarbonDarkPurpleText
import com.simats.vitalsync.ui.theme.CarbonDarkSurface
import com.simats.vitalsync.ui.theme.CarbonDarkSurfaceVariant
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.SleepColorStandards
import com.simats.vitalsync.ui.theme.VitalTealDark
import com.simats.vitalsync.ui.theme.VitalsyncTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

@Composable
fun SleepDetailScreen(
    modifier: Modifier = Modifier,
    userId: Int? = null,
    userEmail: String = "",
    targetSleepMinutes: Int = 480, // Default 8 Hours Daily Goal
    showAiInsights: Boolean = true,
    refreshTrigger: Int = 0,
    onSleepLogged: () -> Unit = {},
    onBackClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { FitnessRepository.getInstance(context) }
    val sessionManager = remember { SessionManager.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    val todayDate = remember { repository.getTodayDateString() }
    val resolvedUserId = remember(userId) {
        userId?.takeIf { it > 0 } ?: sessionManager.getUser()?.id?.takeIf { it > 0 }
    }
    val resolvedEmail = remember(userEmail) {
        userEmail.ifBlank { sessionManager.getUserEmail() ?: "" }
    }

    // Manual Log Time Pickers State (separate from Bedtime Sleep Tracker alarm time)
    var bedHour by remember { mutableIntStateOf(22) }
    var bedMinute by remember { mutableIntStateOf(30) }

    var wakeHour by remember { mutableIntStateOf(6) }
    var wakeMinute by remember { mutableIntStateOf(30) }

    // Live Sleep Tracking Session Manager & State
    val sleepSessionManager = remember { SleepSessionManager.getInstance(context) }
    val liveSessionState by sleepSessionManager.sessionState.collectAsState()
    val savedAudioEvents by sleepSessionManager.savedAudioEvents.collectAsState()
    val activeAudioEvents by sleepSessionManager.currentSessionAudioEvents.collectAsState()

    var selectedAmbientSound by remember { mutableStateOf(liveSessionState.selectedAmbientSound) }
    var showSoundSelectorDialog by remember { mutableStateOf(false) }

    var hasMicPermission by remember { mutableStateOf(SleepAudioMonitor.hasRecordPermission(context)) }
    var pendingLaunchSleepAfterMicPrompt by remember { mutableStateOf(false) }

    val startSleepAndOpenBedside = {
        sleepSessionManager.startSleepSession(
            context = context,
            wakeHour = liveSessionState.targetWakeHour,
            wakeMinute = liveSessionState.targetWakeMinute,
            alarmEnabled = liveSessionState.alarmEnabled,
            ambientSound = selectedAmbientSound,
            userId = resolvedUserId,
            userEmail = resolvedEmail
        )
        context.startActivity(Intent(context, SleepActivity::class.java))
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            Toast.makeText(
                context,
                "Microphone denied — sleep tracking will continue without audio event detection",
                Toast.LENGTH_SHORT
            ).show()
        }
        if (pendingLaunchSleepAfterMicPrompt) {
            pendingLaunchSleepAfterMicPrompt = false
            startSleepAndOpenBedside()
        }
    }

    var currentTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(liveSessionState.alarmEnabled, liveSessionState.isActive) {
        while (true) {
            delay(30_000L)
            currentTick = System.currentTimeMillis()
        }
    }

    LaunchedEffect(liveSessionState.selectedAmbientSound) {
        selectedAmbientSound = liveSessionState.selectedAmbientSound
    }

    var isRecordedSaved by remember { mutableStateOf(false) }
    var loggedDurationMinutes by remember { mutableIntStateOf(0) }
    var loggedSleepScore by remember { mutableIntStateOf(0) }
    var loggedDateString by remember { mutableStateOf(todayDate) }
    var loggedBedtime by remember { mutableStateOf<String?>(null) }
    var loggedWakeTime by remember { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }
    var isSavingRemote by remember { mutableStateOf(false) }
    var showSuccessToast by remember { mutableStateOf(false) }
    var sleepHistory by remember { mutableStateOf<List<SleepLogEntryDto>>(emptyList()) }

    // Bedtime Reminder settings (stored in SleepSessionManager)
    var bedtimeReminderEnabled by remember { mutableStateOf(sleepSessionManager.isBedtimeReminderEnabled()) }
    var bedtimeHour by remember { mutableIntStateOf(sleepSessionManager.getBedtimeReminderHour()) }
    var bedtimeMinute by remember { mutableIntStateOf(sleepSessionManager.getBedtimeReminderMinute()) }
    var bedtimeReminderMode by remember { mutableStateOf(sleepSessionManager.getBedtimeReminderMode()) }

    fun buildNormalizedLocalHistory(): List<SleepLogEntryDto> {
        return repository.getRecentSleepRecords(limit = 7).map { rec ->
            val pres = SleepColorStandards.getPresentation(rec.durationMinutes)
            val score = if (rec.sleepScore > 0) rec.sleepScore else SleepColorStandards.deriveSleepScore(rec.durationMinutes)
            SleepLogEntryDto(
                date = rec.dateString,
                durationMinutes = rec.durationMinutes,
                sleepScore = score,
                quality = pres.qualityLabel
            )
        }
    }

    // When background sleep session completes, update local UI state immediately
    LaunchedEffect(liveSessionState.lastCompletedRecord) {
        liveSessionState.lastCompletedRecord?.let { record ->
            isRecordedSaved = true
            loggedDurationMinutes = record.durationMinutes
            loggedSleepScore = if (record.sleepScore > 0) record.sleepScore else SleepColorStandards.deriveSleepScore(record.durationMinutes)
            loggedDateString = record.dateString.ifBlank { todayDate }
            loggedBedtime = record.bedtime
            loggedWakeTime = record.wakeTime
            parseFormattedTimeToHourMinute(record.bedtime)?.let { (h, m) ->
                bedHour = h
                bedMinute = m
            }
            parseFormattedTimeToHourMinute(record.wakeTime)?.let { (h, m) ->
                wakeHour = h
                wakeMinute = m
            }
            showSuccessToast = true
            sleepHistory = mergeSleepHistory(
                localEntries = buildNormalizedLocalHistory(),
                remoteEntries = sleepHistory,
                fallbackDate = todayDate
            )
            onSleepLogged()
        }
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = SleepAudioMonitor.hasRecordPermission(context)
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Load live sleep logs from local storage first (so 5-min naps & wakes appear immediately), then sync backend
    LaunchedEffect(todayDate, resolvedUserId, resolvedEmail, refreshTrigger, resumeTick) {
        // 1. Check local record for today (or newly completed session); if empty, check recent history
        val localToday = repository.getSleepRecord(todayDate)
        val activeLocalRecord = liveSessionState.lastCompletedRecord
            ?: if (localToday != null && localToday.durationMinutes > 0) {
                localToday
            } else {
                repository.getRecentSleepRecords(limit = 1).firstOrNull()?.takeIf { it.durationMinutes > 0 }
            }

        if (activeLocalRecord != null && activeLocalRecord.durationMinutes > 0) {
            isRecordedSaved = true
            loggedDurationMinutes = activeLocalRecord.durationMinutes
            loggedSleepScore = if (activeLocalRecord.sleepScore > 0) {
                activeLocalRecord.sleepScore
            } else {
                SleepColorStandards.deriveSleepScore(activeLocalRecord.durationMinutes)
            }
            loggedDateString = activeLocalRecord.dateString.ifBlank { todayDate }
            loggedBedtime = activeLocalRecord.bedtime
            loggedWakeTime = activeLocalRecord.wakeTime
            parseFormattedTimeToHourMinute(activeLocalRecord.bedtime)?.let { (h, m) ->
                bedHour = h
                bedMinute = m
            }
            parseFormattedTimeToHourMinute(activeLocalRecord.wakeTime)?.let { (h, m) ->
                wakeHour = h
                wakeMinute = m
            }
        } else {
            isRecordedSaved = false
            loggedDurationMinutes = 0
            loggedSleepScore = 0
            loggedDateString = todayDate
            loggedBedtime = null
            loggedWakeTime = null
        }
        sleepHistory = mergeSleepHistory(
            localEntries = buildNormalizedLocalHistory(),
            remoteEntries = emptyList(),
            fallbackDate = todayDate
        )

        // 2. Flush any pending offline sleep logs synchronously before querying backend detail
        sleepSessionManager.syncPendingSleepLogsSuspend(context)

        try {
            val response = withContext(Dispatchers.IO) {
                RetrofitClient.vitalsApiService.getSleepDetail(
                    userId = resolvedUserId,
                    email = resolvedEmail.ifBlank { null },
                    date = todayDate
                )
            }
            val sleepPayload = if (response.isSuccessful) response.body()?.sleep else null
            if (sleepPayload != null) {
                val protectFreshLocal = liveSessionState.lastCompletedRecord?.dateString == todayDate ||
                    sleepSessionManager.hasPendingSleepLogForDate(todayDate)

                if (sleepPayload.durationMinutes > 0 && !protectFreshLocal) {
                    val resolvedScore = if (sleepPayload.sleepScore > 0) sleepPayload.sleepScore else SleepColorStandards.deriveSleepScore(sleepPayload.durationMinutes)
                    val recordDate = sleepPayload.date.ifBlank { todayDate }
                    isRecordedSaved = true
                    loggedDurationMinutes = sleepPayload.durationMinutes
                    loggedSleepScore = resolvedScore
                    loggedDateString = recordDate
                    loggedBedtime = sleepPayload.bedtime
                    loggedWakeTime = sleepPayload.wakeTime
                    parseFormattedTimeToHourMinute(sleepPayload.bedtime)?.let { (h, m) ->
                        bedHour = h
                        bedMinute = m
                    }
                    parseFormattedTimeToHourMinute(sleepPayload.wakeTime)?.let { (h, m) ->
                        wakeHour = h
                        wakeMinute = m
                    }
                    val pres = SleepColorStandards.getPresentation(sleepPayload.durationMinutes)
                    repository.saveSleepRecord(
                        SleepRecord(
                            bedtime = sleepPayload.bedtime.ifBlank { formatTime12Hour(bedHour, bedMinute) },
                            wakeTime = sleepPayload.wakeTime.ifBlank { formatTime12Hour(wakeHour, wakeMinute) },
                            durationMinutes = sleepPayload.durationMinutes,
                            sleepScore = resolvedScore,
                            qualityLabel = pres.qualityLabel,
                            dateString = recordDate
                        ),
                        commitSync = true
                    )
                } else if (sleepPayload.durationMinutes <= 0 && activeLocalRecord != null && activeLocalRecord.durationMinutes > 0) {
                    // Server has no log yet, but local device has completed session -> preserve local display & upload to server
                    isRecordedSaved = true
                    loggedDurationMinutes = activeLocalRecord.durationMinutes
                    loggedSleepScore = if (activeLocalRecord.sleepScore > 0) activeLocalRecord.sleepScore else SleepColorStandards.deriveSleepScore(activeLocalRecord.durationMinutes)
                    loggedDateString = activeLocalRecord.dateString.ifBlank { todayDate }
                    loggedBedtime = activeLocalRecord.bedtime
                    loggedWakeTime = activeLocalRecord.wakeTime
                    coroutineScope.launch(Dispatchers.IO) {
                        try {
                            RetrofitClient.vitalsApiService.logSleep(
                                LogSleepRequest(
                                    userId = resolvedUserId,
                                    email = resolvedEmail.ifBlank { null },
                                    dateString = activeLocalRecord.dateString.ifBlank { todayDate },
                                    bedtime = activeLocalRecord.bedtime,
                                    wakeTime = activeLocalRecord.wakeTime,
                                    durationMinutes = activeLocalRecord.durationMinutes,
                                    sleepScore = activeLocalRecord.sleepScore,
                                    qualityLabel = activeLocalRecord.qualityLabel
                                )
                            )
                        } catch (_: Exception) {}
                    }
                }
                sleepHistory = mergeSleepHistory(
                    localEntries = buildNormalizedLocalHistory(),
                    remoteEntries = sleepPayload.recentHistory,
                    fallbackDate = todayDate
                )
            }
        } catch (_: Exception) {
            // Keep locally cached history gracefully when offline
        }
    }

    // Manual Time Pickers Calculated Duration
    val manualCalculatedSleepMinutes = remember(bedHour, bedMinute, wakeHour, wakeMinute) {
        val bedTotalMins = bedHour * 60 + bedMinute
        val wakeTotalMins = wakeHour * 60 + wakeMinute
        if (wakeTotalMins >= bedTotalMins) {
            wakeTotalMins - bedTotalMins
        } else {
            (wakeTotalMins + 24 * 60) - bedTotalMins
        }
    }

    val formattedBedtime = remember(bedHour, bedMinute) {
        formatTime12Hour(bedHour, bedMinute)
    }

    val formattedWakeTime = remember(wakeHour, wakeMinute) {
        formatTime12Hour(wakeHour, wakeMinute)
    }

    // Overview Card Duration Display:
    // If recorded/saved for today, show exact recorded sleep; if not saved/reset, show 0h 0m (No Data).
    val displaySleepMinutes = if (isRecordedSaved && loggedDurationMinutes > 0) loggedDurationMinutes else 0
    val displayHours = displaySleepMinutes / 60
    val displayMins = displaySleepMinutes % 60
    val formattedDisplayDurationStr = "${displayHours}h ${displayMins}m"

    val displayProgressRatio = (displaySleepMinutes.toFloat() / targetSleepMinutes.toFloat()).coerceIn(0f, 1f)
    val displayProgressPercent = (displayProgressRatio * 100).toInt()

    val manualHours = manualCalculatedSleepMinutes / 60
    val manualMins = manualCalculatedSleepMinutes % 60
    val formattedManualDurationStr = "${manualHours}h ${manualMins}m"

    LaunchedEffect(showSuccessToast) {
        if (showSuccessToast) {
            delay(2500L)
            showSuccessToast = false
        }
    }

    val isDark = MaterialTheme.colorScheme.background == CarbonDarkBackground

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.size(36.dp)
                ) {
                    BackArrowIcon(
                        modifier = Modifier.size(20.dp),
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = "Sleep Tracker",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            }

            if (isRecordedSaved || loggedDurationMinutes > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFFEE2E2))
                        .clickable { showResetDialog = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset",
                            modifier = Modifier.size(13.dp),
                            tint = Color(0xFFDC2626)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset (0h)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFDC2626)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Confirmation Toast Banner
        AnimatedVisibility(
            visible = showSuccessToast,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFDCFCE7))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color(0xFF15803D)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Sleep entry saved! $formattedDisplayDurationStr recorded ($displayProgressPercent% of 8h goal)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF15803D)
                )
            }
        }

        val qualityPresentation = remember(displaySleepMinutes, isRecordedSaved) {
            if (isRecordedSaved && displaySleepMinutes > 0) {
                SleepColorStandards.getPresentation(displaySleepMinutes)
            } else {
                SleepColorStandards.QualityPresentation(
                    qualityLabel = "No record",
                    status = "No Sleep Logged",
                    primaryColor = Color(0xFF94A3B8),
                    containerColor = Color(0xFFF8FAFC),
                    badgeTextColor = Color(0xFF64748B),
                    medicalMeaning = "No sleep logged for today yet"
                )
            }
        }

        // Top Sleep Overview & Goal Progress Card with Dynamic Quality Color Coding
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkPurpleSurface else qualityPresentation.containerColor),
            border = if (isDark) BorderStroke(1.dp, CarbonDarkPurpleBorder) else null,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isDark) CarbonDarkPurpleAccent else qualityPresentation.badgeTextColor
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = qualityPresentation.qualityLabel,
                            fontSize = 13.sp,
                            color = if (isDark) CarbonDarkPurpleAccent else qualityPresentation.badgeTextColor,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (isRecordedSaved && displaySleepMinutes > 0) {
                        val headerScore = if (loggedSleepScore > 0) loggedSleepScore else SleepColorStandards.deriveSleepScore(displaySleepMinutes)
                        Text(
                            text = "Score $headerScore",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkPurpleAccent else qualityPresentation.badgeTextColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = formattedDisplayDurationStr,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = if (isRecordedSaved) "$displayProgressPercent% of ${targetSleepMinutes / 60}h daily target • ${qualityPresentation.medicalMeaning}"
                    else "0% of ${targetSleepMinutes / 60}h daily target • Tap Sleep Now or Log below",
                    fontSize = 12.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF4B5563),
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Daily Sleep Target Progress Bar with Dynamic Severity Fill
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(qualityPresentation.primaryColor.copy(alpha = 0.2f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(displayProgressRatio)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(qualityPresentation.primaryColor)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text = "Bedtime", fontSize = 11.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280))
                        Text(text = if (isRecordedSaved) (loggedBedtime ?: formattedBedtime) else "--", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827))
                    }

                    Column {
                        Text(text = "Wake time", fontSize = 11.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280))
                        Text(text = if (isRecordedSaved) (loggedWakeTime ?: formattedWakeTime) else "--", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---------------------------------------------------------------------
        // BEDTIME SLEEP TRACKER ("Sleep Now" -> Background Service + Lock-Screen Display)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (liveSessionState.isActive) {
                    if (isDark) CarbonDarkPurpleSurface else Color(0xFFF3E8FF)
                } else {
                    if (isDark) CarbonDarkSurface else Color.White
                }
            ),
            border = BorderStroke(
                1.5.dp,
                if (liveSessionState.isActive) {
                    if (isDark) CarbonDarkPurpleAccent else Color(0xFF9333EA)
                } else {
                    if (isDark) CarbonDarkBorder else Color.Transparent
                }
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = if (liveSessionState.isActive) 3.dp else 1.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                if (!liveSessionState.isActive) {
                    // --- IDLE STATE: MANUAL "SET TIME" ALARM, AUDIO PERMISSION, SOUNDS & "SLEEP NOW" ---
                    val alarmHour = liveSessionState.targetWakeHour
                    val alarmMinute = liveSessionState.targetWakeMinute
                    val alarmEnabled = liveSessionState.alarmEnabled
                    val openAlarmPicker = {
                        TimePickerDialog(
                            context,
                            { _, h, m ->
                                sleepSessionManager.updateWakeAlarmTime(
                                    context = context,
                                    newWakeHour = h,
                                    newWakeMinute = m,
                                    newAlarmEnabled = true
                                )
                                currentTick = System.currentTimeMillis()
                            },
                            alarmHour,
                            alarmMinute,
                            DateFormat.is24HourFormat(context)
                        ).show()
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Bedtime Sleep Tracker",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Background tracking with dimmed bedside lock-screen display",
                                fontSize = 12.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        // Alarm ON/OFF Pill
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (alarmEnabled) (if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.15f))
                                    else if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF1F5F9)
                                )
                                .clickable {
                                    sleepSessionManager.updateWakeAlarmTime(
                                        context = context,
                                        newWakeHour = alarmHour,
                                        newWakeMinute = alarmMinute,
                                        newAlarmEnabled = !alarmEnabled
                                    )
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (alarmEnabled) Icons.Rounded.Alarm else Icons.Rounded.AlarmOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = if (alarmEnabled) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (alarmEnabled) "Alarm ON" else "Alarm OFF",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (alarmEnabled) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Row 1: Manual Wake-Up Alarm Time + "Set Time" Control
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (alarmEnabled) (if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                                else (if (isDark) CarbonDarkSurfaceVariant.copy(alpha = 0.5f) else Color(0xFFF1F5F9))
                            )
                            .clickable { openAlarmPicker() }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Alarm,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Wake-up Alarm",
                                    fontSize = 12.sp,
                                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                    fontWeight = FontWeight.SemiBold,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (alarmEnabled) {
                                        SleepSessionManager.formatLocalAlarmTime(context, alarmHour, alarmMinute)
                                    } else {
                                        "Off"
                                    },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (alarmEnabled) {
                                        if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                                    } else {
                                        if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8)
                                    },
                                    softWrap = false,
                                    maxLines = 1
                                )
                                if (alarmEnabled) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = sleepSessionManager.formatAlarmCountdown(alarmHour, alarmMinute, currentTick),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isDark) Color(0xFF5EEAD4) else VitalTealDark,
                                        softWrap = false,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        // "Set Time" Button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.14f))
                                .clickable { openAlarmPicker() }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (isDark) Color(0xFF5EEAD4) else VitalTealDark
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Set Time",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFF5EEAD4) else VitalTealDark,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Row 2: Sounds & Music Selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                            .clickable { showSoundSelectorDialog = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (selectedAmbientSound == "Off") Icons.Rounded.MusicNote else Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (selectedAmbientSound != "Off") (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sounds & Music",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1F2937)
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = selectedAmbientSound,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selectedAmbientSound != "Off") (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Row 3: Sleep Audio Detection Permission Status
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                            .clickable {
                                if (!hasMicPermission) {
                                    pendingLaunchSleepAfterMicPrompt = false
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (hasMicPermission) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (hasMicPermission) (if (isDark) Color(0xFF34D399) else Color(0xFF059669)) else Color(0xFFF59E0B)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Audio Events (Snore, Talk, Cough)",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1F2937),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Text(
                            text = if (hasMicPermission) "Ready" else "Enable Mic",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hasMicPermission) (if (isDark) Color(0xFF34D399) else Color(0xFF059669)) else Color(0xFFF59E0B),
                            softWrap = false,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Primary CTA: "Sleep Now"
                    Button(
                        onClick = {
                            val micNow = SleepAudioMonitor.hasRecordPermission(context)
                            hasMicPermission = micNow
                            if (!micNow) {
                                pendingLaunchSleepAfterMicPrompt = true
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                startSleepAndOpenBedside()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VitalTealDark,
                            contentColor = Color.White
                        )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sleep Now",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                } else {
                    // --- ACTIVE STATE: BACKGROUND TRACKER RUNNING ---
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34D399))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SLEEP TRACKER · RUNNING",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkPurpleAccent else Color(0xFF7E22CE),
                                letterSpacing = 0.5.sp
                            )
                        }

                        val startTimeStr = remember(liveSessionState.sleepStartMillis) {
                            if (liveSessionState.sleepStartMillis > 0L) {
                                SimpleDateFormat("hh:mm a", Locale.US).format(liveSessionState.sleepStartMillis)
                            } else ""
                        }
                        if (startTimeStr.isNotBlank()) {
                            Text(
                                text = "Started $startTimeStr",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val elapsedFormatted = formatElapsedTimer(liveSessionState.elapsedSeconds)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = elapsedFormatted,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tracking sleep in background",
                            fontSize = 12.sp,
                            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF4B5563)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            val sleepIntent = Intent(context, SleepActivity::class.java).apply {
                                putExtra(SleepActivity.EXTRA_FROM_SCREEN_ON, true)
                            }
                            context.startActivity(sleepIntent)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VitalTealDark,
                            contentColor = Color.White
                        )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Open Bedside Sleep Screen",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---------------------------------------------------------------------
        // SEPARATE BEDTIME REMINDER & WIND-DOWN CARD
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Bedtime Reminder",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Get alerted when it's time to wind down for bed",
                            fontSize = 12.sp,
                            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    // Bedtime Reminder Toggle Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (bedtimeReminderEnabled) (if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.15f))
                                else if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF1F5F9)
                            )
                            .clickable {
                                bedtimeReminderEnabled = !bedtimeReminderEnabled
                                sleepSessionManager.saveBedtimeReminder(
                                    context = context,
                                    enabled = bedtimeReminderEnabled,
                                    hour = bedtimeHour,
                                    minute = bedtimeMinute,
                                    mode = bedtimeReminderMode
                                )
                                if (!bedtimeReminderEnabled) {
                                    sleepSessionManager.stopBedtimeAlert(context)
                                }
                                Toast.makeText(
                                    context,
                                    if (bedtimeReminderEnabled) "Bedtime reminder turned ON" else "Bedtime reminder turned OFF",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (bedtimeReminderEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = if (bedtimeReminderEnabled) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (bedtimeReminderEnabled) "Reminder ON" else "Reminder OFF",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (bedtimeReminderEnabled) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                            )
                        }
                    }
                }

                if (liveSessionState.isBedtimeRinging) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDark) Color(0xFF4C1D95) else Color(0xFFF3E8FF))
                            .border(1.dp, if (isDark) Color(0xFFA78BFA) else Color(0xFFC084FC), RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = if (isDark) Color(0xFFF3E8FF) else Color(0xFF581C87)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Bedtime Chime Ringing",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) Color(0xFFF3E8FF) else Color(0xFF581C87)
                                    )
                                    Text(
                                        text = "Time to wind down for restful sleep",
                                        fontSize = 12.sp,
                                        color = if (isDark) Color(0xFFDDD6FE) else Color(0xFF7E22CE)
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    sleepSessionManager.stopBedtimeAlert(context)
                                    Toast.makeText(context, "Bedtime chime silenced", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFDC2626),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = Color.White
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Stop Bedtime", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val formattedBedtimeReminder = remember(bedtimeHour, bedtimeMinute) {
                    formatTime12Hour(bedtimeHour, bedtimeMinute)
                }

                // Bedtime Picker Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (bedtimeReminderEnabled) (if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                            else (if (isDark) CarbonDarkSurfaceVariant.copy(alpha = 0.5f) else Color(0xFFF1F5F9))
                        )
                        .clickable {
                            TimePickerDialog(
                                context,
                                { _, h, m ->
                                    bedtimeHour = h
                                    bedtimeMinute = m
                                    if (bedtimeReminderEnabled) {
                                        sleepSessionManager.saveBedtimeReminder(
                                            context = context,
                                            enabled = true,
                                            hour = h,
                                            minute = m,
                                            mode = bedtimeReminderMode
                                        )
                                    }
                                },
                                bedtimeHour,
                                bedtimeMinute,
                                false
                            ).show()
                        }
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Target Bedtime",
                                    fontSize = 12.sp,
                                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = formattedBedtimeReminder,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 8.dp)
                        ) {
                            Text(
                                text = if (bedtimeReminderEnabled) "Tap to change" else "Reminder off",
                                fontSize = 12.sp,
                                color = if (bedtimeReminderEnabled) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8)),
                                fontWeight = FontWeight.Medium,
                                softWrap = false,
                                maxLines = 1
                            )
                            if (bedtimeReminderEnabled) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = if (isDark) Color(0xFF5EEAD4) else VitalTealDark
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Reminder Alert Mode Selector: Notification vs Alarm
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Alert Type:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF374151)
                    )

                    // Notification Mode Chip
                    val isNotifMode = bedtimeReminderMode == "notification"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isNotifMode) (if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.15f))
                                else if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF1F5F9)
                            )
                            .clickable {
                                bedtimeReminderMode = "notification"
                                if (bedtimeReminderEnabled) {
                                    sleepSessionManager.saveBedtimeReminder(
                                        context = context,
                                        enabled = true,
                                        hour = bedtimeHour,
                                        minute = bedtimeMinute,
                                        mode = "notification"
                                    )
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (isNotifMode) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Notification",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isNotifMode) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                        )
                    }
                    }

                    // Alarm / Chime Mode Chip
                    val isAlarmMode = bedtimeReminderMode == "alarm"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isAlarmMode) (if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.15f))
                                else if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF1F5F9)
                            )
                            .clickable {
                                bedtimeReminderMode = "alarm"
                                if (bedtimeReminderEnabled) {
                                    sleepSessionManager.saveBedtimeReminder(
                                        context = context,
                                        enabled = true,
                                        hour = bedtimeHour,
                                        minute = bedtimeMinute,
                                        mode = "alarm"
                                    )
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (isAlarmMode) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Alarm Chime",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isAlarmMode) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                        )
                    }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Manual Entry Time Selection Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Manual Sleep Log & Time Pickers",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }

                Text(
                    text = "Tap to pick Bedtime and Wake time for automatic calculation:",
                    fontSize = 12.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                    modifier = Modifier.padding(top = 2.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Interactive Bedtime & Wake Time Selector Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Bedtime Picker Card
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        bedHour = h
                                        bedMinute = m
                                    },
                                    bedHour,
                                    bedMinute,
                                    false
                                ).show()
                            }
                            .padding(14.dp)
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "Bedtime", fontSize = 12.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B), fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = formattedBedtime, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827))
                        }
                    }

                    // Wake Time Picker Card
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        wakeHour = h
                                        wakeMinute = m
                                    },
                                    wakeHour,
                                    wakeMinute,
                                    false
                                ).show()
                            }
                            .padding(14.dp)
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Alarm,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "Wake-up Time", fontSize = 12.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B), fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = formattedWakeTime, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Calculated Duration Status Line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF1F5F9))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Calculated Total Sleep:", fontSize = 13.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF475569))
                        val manualQuality = remember(manualCalculatedSleepMinutes) {
                            SleepColorStandards.getPresentation(manualCalculatedSleepMinutes)
                        }
                        Text(
                            text = "$formattedManualDurationStr • ${manualQuality.status}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkPurpleAccent else manualQuality.primaryColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Confirm & Log Sleep Session Button
                Button(
                    onClick = {
                        if (manualCalculatedSleepMinutes <= 0) {
                            Toast.makeText(context, "Please select a sleep duration greater than 0 minutes.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val derivedScore = SleepColorStandards.deriveSleepScore(manualCalculatedSleepMinutes)
                        val manualPres = SleepColorStandards.getPresentation(manualCalculatedSleepMinutes)
                        val tierLabel = manualPres.qualityLabel
                        val record = SleepRecord(
                            bedtime = formattedBedtime,
                            wakeTime = formattedWakeTime,
                            durationMinutes = manualCalculatedSleepMinutes,
                            sleepScore = derivedScore,
                            qualityLabel = tierLabel,
                            dateString = todayDate
                        )
                        repository.saveSleepRecord(record, commitSync = true)
                        isRecordedSaved = true
                        loggedDurationMinutes = manualCalculatedSleepMinutes
                        loggedSleepScore = derivedScore
                        loggedDateString = todayDate
                        loggedBedtime = formattedBedtime
                        loggedWakeTime = formattedWakeTime
                        showSuccessToast = true
                        sleepHistory = mergeSleepHistory(
                            localEntries = buildNormalizedLocalHistory(),
                            remoteEntries = sleepHistory,
                            fallbackDate = todayDate
                        )

                        isSavingRemote = true
                        coroutineScope.launch {
                            var synced = false
                            try {
                                val resp = withContext(Dispatchers.IO) {
                                    RetrofitClient.vitalsApiService.logSleep(
                                        LogSleepRequest(
                                            userId = resolvedUserId,
                                            email = resolvedEmail.ifBlank { null },
                                            dateString = todayDate,
                                            bedtime = formattedBedtime,
                                            wakeTime = formattedWakeTime,
                                            durationMinutes = manualCalculatedSleepMinutes,
                                            sleepScore = derivedScore,
                                            qualityLabel = tierLabel
                                        )
                                    )
                                }
                                if (resp.isSuccessful && resp.body()?.success == true) {
                                    synced = true
                                    val refreshed = withContext(Dispatchers.IO) {
                                        RetrofitClient.vitalsApiService.getSleepDetail(
                                            userId = resolvedUserId,
                                            email = resolvedEmail.ifBlank { null },
                                            date = todayDate
                                        )
                                    }
                                    val refreshedHist = if (refreshed.isSuccessful) {
                                        refreshed.body()?.sleep?.recentHistory ?: emptyList()
                                    } else emptyList()
                                    sleepHistory = mergeSleepHistory(
                                        localEntries = buildNormalizedLocalHistory(),
                                        remoteEntries = refreshedHist,
                                        fallbackDate = todayDate
                                    )
                                    onSleepLogged()
                                }
                            } catch (_: Exception) {
                            } finally {
                                isSavingRemote = false
                            }
                            Toast.makeText(
                                context,
                                if (synced) "Sleep logged: $formattedManualDurationStr ($tierLabel)"
                                else "Saved locally ($tierLabel); server sync unavailable",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    enabled = !isSavingRemote,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VitalTealDark,
                        contentColor = Color.White
                    )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isSavingRemote) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = if (isSavingRemote) "Syncing Sleep Log..." else "Log Sleep Session",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Sleep Audio Events Review Card (Snoring, Dream Talk, Coughing)
        val reviewEvents = if (liveSessionState.isActive) activeAudioEvents else savedAudioEvents
        SleepAudioEventsSection(
            events = reviewEvents,
            hasMicPermission = hasMicPermission,
            isDark = isDark,
            onRequestMicPermission = {
                pendingLaunchSleepAfterMicPrompt = false
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDeleteEvent = { evt ->
                sleepSessionManager.deleteSessionAudioEvent(evt.id)
            }
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Recent Sleep Logs Card with Quality Badges (Excellent / Optimal / Fair / Poor)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Recent Sleep Logs",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
                Text(
                    text = "Your logged nights rated as Excellent, Optimal, Fair, or Poor:",
                    fontSize = 12.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                    modifier = Modifier.padding(top = 2.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (sleepHistory.isEmpty()) {
                    Text(
                        text = "No sleep logs recorded yet. Tap \"Log Sleep Session\" above to save your first log.",
                        fontSize = 13.sp,
                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sleepHistory.forEach { entry ->
                            val pres = SleepColorStandards.getPresentation(entry.durationMinutes)
                            val durH = entry.durationMinutes / 60
                            val durM = entry.durationMinutes % 60
                            val scoreVal = if (entry.sleepScore > 0) entry.sleepScore else SleepColorStandards.deriveSleepScore(entry.durationMinutes)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = entry.date.ifBlank { todayDate },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                                    )
                                    Text(
                                        text = "${durH}h ${durM}m · Score $scoreVal",
                                        fontSize = 12.sp,
                                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isDark) CarbonDarkSurface else pres.containerColor)
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = pres.qualityLabel,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = pres.badgeTextColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Sleep Stages Bar Chart Card (bound to active/saved session duration & audio disruptions)
        val sessionSnoreCount = if (displaySleepMinutes > 0) reviewEvents.count { it.category == SleepAudioCategory.SNORING } else 0
        val sessionTalkCount = if (displaySleepMinutes > 0) reviewEvents.count { it.category == SleepAudioCategory.DREAM_TALK } else 0
        val sessionCoughCount = if (displaySleepMinutes > 0) reviewEvents.count { it.category == SleepAudioCategory.COUGHING } else 0
        val stageBreakdown = remember(displaySleepMinutes, sessionSnoreCount, sessionCoughCount) {
            computeSleepStageBreakdown(
                durationMinutes = displaySleepMinutes,
                disruptionCount = sessionSnoreCount + sessionCoughCount
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Your sleep stages",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Smoothly Animated Stacked Bar Stages Chart
                var targetProgress by remember { mutableFloatStateOf(0f) }
                LaunchedEffect(Unit) {
                    targetProgress = 1f
                }
                val chartProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
                    label = "SleepBarChartAnimation"
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                ) {
                    val barWidth = 14.dp.toPx()
                    val totalWidth = size.width
                    val spacing = (totalWidth - (barWidth * 12)) / 13f
                    val totalStageMins = displaySleepMinutes.coerceAtLeast(1).toFloat()
                    val deepFrac = stageBreakdown.deepMinutes / totalStageMins
                    val lightFrac = stageBreakdown.lightMinutes / totalStageMins
                    val remFrac = stageBreakdown.remMinutes / totalStageMins
                    val awakeFrac = stageBreakdown.awakeMinutes / totalStageMins

                    repeat(12) { i ->
                        val x = spacing + i * (barWidth + spacing)
                        if (displaySleepMinutes <= 0) {
                            drawRoundRect(
                                color = SleepColorStandards.StageLight.copy(alpha = 0.16f),
                                topLeft = Offset(x, size.height - 6.dp.toPx()),
                                size = Size(barWidth, 6.dp.toPx()),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        } else {
                            val totalFill = (0.86f + ((i % 3) - 1) * 0.04f) * chartProgress
                            val hDeep = size.height * deepFrac * totalFill
                            val hLight = size.height * lightFrac * totalFill
                            val hRem = size.height * remFrac * totalFill
                            val hAwake = size.height * awakeFrac * totalFill

                            if (hDeep > 0f) {
                                drawRoundRect(
                                    color = SleepColorStandards.StageDeep,
                                    topLeft = Offset(x, size.height - hDeep),
                                    size = Size(barWidth, hDeep),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                            }
                            if (hLight > 0f) {
                                drawRoundRect(
                                    color = SleepColorStandards.StageLight,
                                    topLeft = Offset(x, size.height - hDeep - hLight),
                                    size = Size(barWidth, hLight),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                            }
                            if (hRem > 0f) {
                                drawRoundRect(
                                    color = SleepColorStandards.StageRem,
                                    topLeft = Offset(x, size.height - hDeep - hLight - hRem),
                                    size = Size(barWidth, hRem),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                            }
                            if (hAwake > 0f) {
                                drawRoundRect(
                                    color = SleepColorStandards.StageAwake,
                                    topLeft = Offset(x, size.height - hDeep - hLight - hRem - hAwake),
                                    size = Size(barWidth, hAwake),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Stage Breakdown List with Standardized High-Contrast Colors
                val deepStr = formatStageDuration(stageBreakdown.deepMinutes)
                val lightStr = formatStageDuration(stageBreakdown.lightMinutes)
                val remStr = formatStageDuration(stageBreakdown.remMinutes)
                val awakeStr = formatStageDuration(stageBreakdown.awakeMinutes, alwaysMinutesOnly = true)

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SleepStageRow(label = "Deep Sleep (Physical Repair)", duration = deepStr, color = SleepColorStandards.StageDeep, isDark = isDark)
                    SleepStageRow(label = "REM Sleep (Cognitive Restoration)", duration = remStr, color = SleepColorStandards.StageRem, isDark = isDark)
                    SleepStageRow(label = "Light Sleep (Physiological Rest)", duration = lightStr, color = SleepColorStandards.StageLight, isDark = isDark)
                    SleepStageRow(label = "Awake / Disruptions", duration = awakeStr, color = SleepColorStandards.StageAwake, isDark = isDark)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Standardized Sleep Quality Thresholds & Medical Meaning Legend Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Sleep Quality Thresholds",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
                Text(
                    text = "Clinical recovery standards and stage color codes:",
                    fontSize = 12.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                    modifier = Modifier.padding(top = 2.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QualityThresholdRow(
                        title = "Excellent",
                        threshold = "> 8.5 hrs • Score 90–100",
                        meaning = "Excellent deep restorative sleep recovery",
                        color = SleepColorStandards.ExcessivePurple,
                        bgColor = if (isDark) CarbonDarkSurfaceVariant else SleepColorStandards.ExcessivePurpleBg,
                        isDark = isDark
                    )
                    QualityThresholdRow(
                        title = "Optimal",
                        threshold = "7.0 – 8.5 hrs • Score 75–90",
                        meaning = "Optimal recovery, restorative sleep",
                        color = SleepColorStandards.OptimalGreen,
                        bgColor = if (isDark) CarbonDarkSurfaceVariant else SleepColorStandards.OptimalGreenBg,
                        isDark = isDark
                    )
                    QualityThresholdRow(
                        title = "Fair",
                        threshold = "6.0 – 6.9 hrs • Score 60–74",
                        meaning = "Mild deficit, acceptable baseline recovery",
                        color = SleepColorStandards.ModerateAmber,
                        bgColor = if (isDark) CarbonDarkSurfaceVariant else SleepColorStandards.ModerateAmberBg,
                        isDark = isDark
                    )
                    QualityThresholdRow(
                        title = "Poor",
                        threshold = "< 6.0 hrs • Score 40–55",
                        meaning = "Critical sleep debt, elevated cortisol",
                        color = SleepColorStandards.DeficitRed,
                        bgColor = if (isDark) CarbonDarkSurfaceVariant else SleepColorStandards.DeficitRedBg,
                        isDark = isDark
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // AI Insight Banner
        if (showAiInsights) {
            Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkPurpleSurface else Color(0xFFF3E8FF)),
            border = BorderStroke(1.dp, if (isDark) CarbonDarkPurpleBorder else Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (isDark) CarbonDarkPurpleAccent else Color(0xFF7C3AED)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "AI insight",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkPurpleAccent else Color(0xFF7C3AED)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                val effectiveScore = if (isRecordedSaved && displaySleepMinutes > 0) {
                    if (loggedSleepScore > 0) loggedSleepScore else SleepColorStandards.deriveSleepScore(displaySleepMinutes)
                } else 0
                val insightText = remember(
                    isRecordedSaved,
                    displaySleepMinutes,
                    targetSleepMinutes,
                    effectiveScore,
                    qualityPresentation.qualityLabel,
                    sessionSnoreCount,
                    sessionTalkCount,
                    sessionCoughCount
                ) {
                    buildSleepAiInsight(
                        durationMinutes = if (isRecordedSaved) displaySleepMinutes else 0,
                        targetMinutes = targetSleepMinutes,
                        sleepScore = effectiveScore,
                        qualityLabel = qualityPresentation.qualityLabel,
                        snoringCount = sessionSnoreCount,
                        dreamTalkCount = sessionTalkCount,
                        coughingCount = sessionCoughCount
                    )
                }
                Text(
                    text = insightText,
                    fontSize = 13.sp,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF374151)
                )
            }
        }

            Spacer(modifier = Modifier.height(16.dp))
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    // Reset Sleep Confirmation Dialog
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = {
                Text(
                    text = "Reset Today's Sleep Data?",
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            },
            text = {
                Text(
                    text = "This will clear today's logged sleep session and reset duration back to 0h across local storage and the server database.",
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF4B5563)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        sleepSessionManager.resetSleepData(context, todayDate) {
                            isRecordedSaved = false
                            loggedDurationMinutes = 0
                            loggedSleepScore = 0
                            loggedDateString = todayDate
                            loggedBedtime = null
                            loggedWakeTime = null
                            repository.clearSleepRecord(todayDate)
                            sleepHistory = mergeSleepHistory(
                                localEntries = buildNormalizedLocalHistory(),
                                remoteEntries = sleepHistory.filterNot { it.date == todayDate },
                                fallbackDate = todayDate
                            )
                            onSleepLogged()
                        }
                        Toast.makeText(context, "Sleep data reset to 0h", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Reset to 0h", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280))
                }
            },
            containerColor = if (isDark) CarbonDarkSurface else Color.White
        )
    }

    if (showSoundSelectorDialog) {
        AlertDialog(
            onDismissRequest = { showSoundSelectorDialog = false },
            title = {
                Text(
                    text = "Sounds & Music",
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SleepAmbientSoundPlayer.AVAILABLE_SOUNDS.forEach { sound ->
                        val isSelected = selectedAmbientSound == sound
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) (if (isDark) Color(0xFF134E4A) else VitalTealDark.copy(alpha = 0.12f))
                                    else (if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                                )
                                .clickable {
                                    selectedAmbientSound = sound
                                    sleepSessionManager.updateAmbientSound(sound)
                                    showSoundSelectorDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (sound == "Off") Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isSelected) (if (isDark) Color(0xFF5EEAD4) else VitalTealDark) else (if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = sound,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isDark) Color(0xFF5EEAD4) else VitalTealDark
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSoundSelectorDialog = false }) {
                    Text("Close", color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280))
                }
            },
            containerColor = if (isDark) CarbonDarkSurface else Color.White
        )
    }
}

internal data class SleepStageBreakdown(
    val deepMinutes: Int,
    val remMinutes: Int,
    val lightMinutes: Int,
    val awakeMinutes: Int
)

internal fun computeSleepStageBreakdown(
    durationMinutes: Int,
    disruptionCount: Int = 0
): SleepStageBreakdown {
    if (durationMinutes <= 0) {
        return SleepStageBreakdown(deepMinutes = 0, remMinutes = 0, lightMinutes = 0, awakeMinutes = 0)
    }

    val extraAwake = (disruptionCount.coerceIn(0, 5) * 0.02f)
    val awakeRatio = (0.05f + extraAwake).coerceAtMost(0.15f)
    val deepRatio = (0.22f - extraAwake * 0.5f).coerceAtLeast(0.14f)
    val remRatio = 0.21f

    if (durationMinutes < 15) {
        val awakeMins = if (disruptionCount > 0 && durationMinutes >= 2) 1 else 0
        val deepMins = if (durationMinutes >= 5) (durationMinutes * deepRatio).toInt() else 0
        val remMins = if (durationMinutes >= 5) (durationMinutes * remRatio).toInt() else 0
        val lightMins = (durationMinutes - deepMins - remMins - awakeMins).coerceAtLeast(0)
        return SleepStageBreakdown(deepMins, remMins, lightMins, awakeMins)
    }

    val deepMins = (durationMinutes * deepRatio).toInt()
    val remMins = (durationMinutes * remRatio).toInt()
    val awakeMins = (durationMinutes * awakeRatio).roundToInt().coerceAtLeast(if (disruptionCount > 0) 1 else 0)
    val lightMins = (durationMinutes - deepMins - remMins - awakeMins).coerceAtLeast(0)
    return SleepStageBreakdown(deepMins, remMins, lightMins, awakeMins)
}

private fun formatStageDuration(minutes: Int, alwaysMinutesOnly: Boolean = false): String {
    if (alwaysMinutesOnly) return "${minutes.coerceAtLeast(0)}m"
    val h = minutes / 60
    val m = minutes % 60
    return "${h}h ${m}m"
}

internal fun mergeSleepHistory(
    localEntries: List<SleepLogEntryDto>,
    remoteEntries: List<SleepLogEntryDto>,
    fallbackDate: String,
    limit: Int = 7
): List<SleepLogEntryDto> {
    val byDate = LinkedHashMap<String, SleepLogEntryDto>()

    fun normalizeAndPut(entry: SleepLogEntryDto, overwriteExisting: Boolean) {
        if (entry.durationMinutes <= 0) return
        val normalizedDate = entry.date.ifBlank { fallbackDate }
        if (!overwriteExisting && byDate.containsKey(normalizedDate)) return
        val pres = SleepColorStandards.getPresentation(entry.durationMinutes)
        val score = if (entry.sleepScore > 0) entry.sleepScore else SleepColorStandards.deriveSleepScore(entry.durationMinutes)
        byDate[normalizedDate] = SleepLogEntryDto(
            date = normalizedDate,
            durationMinutes = entry.durationMinutes,
            sleepScore = score,
            quality = pres.qualityLabel
        )
    }

    remoteEntries.forEach { normalizeAndPut(it, overwriteExisting = false) }
    localEntries.forEach { normalizeAndPut(it, overwriteExisting = true) }

    return byDate.values
        .sortedByDescending { it.date }
        .take(limit)
}

internal fun buildSleepAiInsight(
    durationMinutes: Int,
    targetMinutes: Int = 480,
    sleepScore: Int = 0,
    qualityLabel: String = "",
    snoringCount: Int = 0,
    dreamTalkCount: Int = 0,
    coughingCount: Int = 0
): String {
    val safeTarget = targetMinutes.coerceAtLeast(60)
    val targetHours = safeTarget / 60
    if (durationMinutes <= 0) {
        return "No sleep recorded for today yet. Use Sleep Now or Manual Log above to track toward your ${targetHours}h daily target."
    }

    val durH = durationMinutes / 60
    val durM = durationMinutes % 60
    val durStr = "${durH}h ${durM}m"
    val pct = ((durationMinutes.toFloat() / safeTarget.toFloat()) * 100f).roundToInt().coerceAtLeast(0)
    val score = if (sleepScore > 0) sleepScore else SleepColorStandards.deriveSleepScore(durationMinutes)
    val pres = SleepColorStandards.getPresentation(durationMinutes)
    val resolvedQuality = qualityLabel.ifBlank { pres.qualityLabel }
    val deficitMins = (safeTarget - durationMinutes).coerceAtLeast(0)
    val defH = deficitMins / 60
    val defM = deficitMins % 60
    val deficitStr = if (defH > 0) "${defH}h ${defM}m" else "${defM}m"

    val baseSummary = when {
        durationMinutes < 360 || resolvedQuality.equals("Poor", ignoreCase = true) -> {
            "You logged $durStr ($pct% of your ${targetHours}h goal · Score $score, $resolvedQuality). " +
                "That leaves a $deficitStr sleep deficit — prioritize a full 7–8h rest tonight to restore recovery."
        }
        durationMinutes < 420 || resolvedQuality.equals("Fair", ignoreCase = true) -> {
            "You logged $durStr ($pct% of your ${targetHours}h goal · Score $score, $resolvedQuality). " +
                "You fell $deficitStr short of target; getting to bed slightly earlier can boost deep sleep recovery."
        }
        durationMinutes <= 510 && resolvedQuality.equals("Optimal", ignoreCase = true) -> {
            if (durationMinutes >= safeTarget) {
                "Great recovery: $durStr logged ($pct% of your ${targetHours}h goal · Score $score, $resolvedQuality). " +
                    "You met your sleep target cleanly—keep a consistent schedule."
            } else {
                "Solid rest: $durStr logged ($pct% of your ${targetHours}h goal · Score $score, $resolvedQuality). " +
                    "Within $deficitStr of your ${targetHours}h target with balanced restorative stages."
            }
        }
        else -> {
            "Extended recovery: $durStr logged ($pct% of your ${targetHours}h goal · Score $score, $resolvedQuality). " +
                "You exceeded your ${targetHours}h target window for strong physical and cognitive restoration."
        }
    }

    val audioNotes = mutableListOf<String>()
    if (coughingCount > 0) {
        audioNotes.add("$coughingCount ${if (coughingCount == 1) "cough" else "coughs"}")
    }
    if (snoringCount > 0) {
        audioNotes.add("$snoringCount ${if (snoringCount == 1) "snoring event" else "snoring events"}")
    }
    if (dreamTalkCount > 0) {
        audioNotes.add("$dreamTalkCount dream-talk ${if (dreamTalkCount == 1) "event" else "events"}")
    }

    return if (audioNotes.isEmpty()) {
        baseSummary
    } else {
        "$baseSummary Recorded audio noted ${audioNotes.joinToString(", ")}."
    }
}

private fun formatTime12Hour(hour24: Int, minute: Int): String {
    val tz = TimeZone.getDefault()
    val cal = Calendar.getInstance(tz).apply {
        set(Calendar.HOUR_OF_DAY, hour24)
        set(Calendar.MINUTE, minute)
    }
    return SimpleDateFormat("hh:mm a", Locale.US).apply {
        timeZone = tz
    }.format(cal.time)
}

private fun parseFormattedTimeToHourMinute(timeStr: String): Pair<Int, Int>? {
    return try {
        val tz = TimeZone.getDefault()
        val sdf = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = tz }
        val date = sdf.parse(timeStr) ?: return null
        val cal = Calendar.getInstance(tz).apply { time = date }
        Pair(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    } catch (_: Exception) {
        null
    }
}

private fun formatElapsedTimer(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
}

@Composable
private fun SleepStageRow(
    label: String,
    duration: String,
    color: Color,
    isDark: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = label, fontSize = 14.sp, color = if (isDark) CarbonDarkTextSecondary else Color(0xFF374151))
        }

        Text(text = duration, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827))
    }
}

@Composable
private fun BackArrowIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.Black
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        val path = Path().apply {
            moveTo(w * 0.75f, h * 0.5f)
            lineTo(w * 0.25f, h * 0.5f)
            moveTo(w * 0.45f, h * 0.25f)
            lineTo(w * 0.25f, h * 0.5f)
            lineTo(w * 0.45f, h * 0.75f)
        }

        drawPath(path = path, color = color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun CalendarIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        val calPath = Path().apply {
            moveTo(0f, h * 0.25f)
            lineTo(w, h * 0.25f)
            lineTo(w, h * 0.85f)
            lineTo(0f, h * 0.85f)
            close()
        }

        drawPath(path = calPath, color = Color(0xFF6B7280), style = Stroke(width = 1.6.dp.toPx()))
    }
}

@Composable
private fun QualityThresholdRow(
    title: String,
    threshold: String,
    meaning: String,
    color: Color,
    bgColor: Color,
    isDark: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                )
                Text(
                    text = meaning,
                    fontSize = 11.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                    lineHeight = 15.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(bgColor)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Text(
                text = threshold,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@Composable
private fun SleepAudioEventsSection(
    events: List<SleepAudioEvent>,
    hasMicPermission: Boolean,
    isDark: Boolean,
    onRequestMicPermission: () -> Unit,
    onDeleteEvent: (SleepAudioEvent) -> Unit
) {
    val context = LocalContext.current
    var playingEventId by remember { mutableStateOf<String?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var inspectedEvent by remember { mutableStateOf<SleepAudioEvent?>(null) }

    fun stopPlayback() {
        try {
            mediaPlayerRef?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayerRef = null
            playingEventId = null
        }
    }

    fun togglePlayback(evt: SleepAudioEvent) {
        if (playingEventId == evt.id) {
            stopPlayback()
            return
        }
        stopPlayback()
        val clipFile = File(evt.clipFilePath)
        if (!clipFile.exists()) {
            Toast.makeText(context, "Audio clip unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val player = MediaPlayer().apply {
                setDataSource(evt.clipFilePath)
                setOnCompletionListener { stopPlayback() }
                prepare()
                start()
            }
            mediaPlayerRef = player
            playingEventId = evt.id
        } catch (_: Exception) {
            stopPlayback()
            Toast.makeText(context, "Unable to play audio clip", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleDelete(evt: SleepAudioEvent) {
        if (playingEventId == evt.id) stopPlayback()
        if (inspectedEvent?.id == evt.id) inspectedEvent = null
        onDeleteEvent(evt)
    }

    DisposableEffect(Unit) {
        onDispose {
            stopPlayback()
        }
    }

    val snoreCount = events.count { it.category == SleepAudioCategory.SNORING }
    val talkCount = events.count { it.category == SleepAudioCategory.DREAM_TALK }
    val coughCount = events.count { it.category == SleepAudioCategory.COUGHING }
    val filteredEvents = if (selectedCategory == null) {
        events
    } else {
        events.filter { it.category == selectedCategory }
    }
    val activeInspectedEvent = inspectedEvent?.takeIf { current -> events.any { it.id == current.id } }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = if (isDark) CarbonDarkSurface else Color.White),
        border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (isDark) CarbonDarkPurpleAccent else Color(0xFF7C3AED)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Sleep Audio Events",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }

                Text(
                    text = "${events.size} recorded",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                )
            }

            Text(
                text = "Tap a category card to filter, or tap any event row to inspect full details:",
                fontSize = 12.sp,
                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                modifier = Modifier.padding(top = 3.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 3 Clickable Category Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioCategoryCountChip(
                    label = SleepAudioCategory.SNORING,
                    count = snoreCount,
                    color = Color(0xFF818CF8),
                    isDark = isDark,
                    isSelected = selectedCategory == SleepAudioCategory.SNORING,
                    onClick = {
                        selectedCategory = if (selectedCategory == SleepAudioCategory.SNORING) {
                            null
                        } else {
                            SleepAudioCategory.SNORING
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                AudioCategoryCountChip(
                    label = SleepAudioCategory.DREAM_TALK,
                    count = talkCount,
                    color = Color(0xFF34D399),
                    isDark = isDark,
                    isSelected = selectedCategory == SleepAudioCategory.DREAM_TALK,
                    onClick = {
                        selectedCategory = if (selectedCategory == SleepAudioCategory.DREAM_TALK) {
                            null
                        } else {
                            SleepAudioCategory.DREAM_TALK
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                AudioCategoryCountChip(
                    label = SleepAudioCategory.COUGHING,
                    count = coughCount,
                    color = Color(0xFFF59E0B),
                    isDark = isDark,
                    isSelected = selectedCategory == SleepAudioCategory.COUGHING,
                    onClick = {
                        selectedCategory = if (selectedCategory == SleepAudioCategory.COUGHING) {
                            null
                        } else {
                            SleepAudioCategory.COUGHING
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!hasMicPermission && events.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFFEF3C7))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MicOff,
                            contentDescription = null,
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Grant microphone access to record snoring, dream talk, or cough clips.",
                            fontSize = 12.sp,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF78350F)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = onRequestMicPermission,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Enable",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                        )
                    }
                }
            } else if (events.isEmpty()) {
                Text(
                    text = "No sleep audio spikes detected yet. Sound clips above room noise are saved automatically during Sleep Now sessions.",
                    fontSize = 12.5.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                )
            } else if (filteredEvents.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "No ${selectedCategory.orEmpty()} events recorded.",
                        fontSize = 12.5.sp,
                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                    )
                    TextButton(
                        onClick = { selectedCategory = null },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Show all",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) CarbonDarkPurpleAccent else Color(0xFF7C3AED)
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredEvents.take(15).forEach { evt ->
                        val isPlaying = playingEventId == evt.id
                        val badgeColor = audioCategoryColor(evt.category)
                        val badgeIcon = audioCategoryIcon(evt.category)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                                .clickable { inspectedEvent = evt }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(badgeColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = badgeIcon,
                                        contentDescription = null,
                                        tint = badgeColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "${evt.category} · ${evt.formattedTime}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Peak ${evt.peakDb}dB · Avg ${evt.avgDb}dB · ${evt.durationSeconds}s",
                                        fontSize = 11.sp,
                                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = { togglePlayback(evt) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop" else "Play",
                                        tint = badgeColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { handleDelete(evt) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Delete event",
                                        tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (activeInspectedEvent != null) {
        val badgeColor = audioCategoryColor(activeInspectedEvent.category)
        val badgeIcon = audioCategoryIcon(activeInspectedEvent.category)
        val isPlayingDetail = playingEventId == activeInspectedEvent.id
        val confidencePercent = (activeInspectedEvent.confidence * 100f).roundToInt().coerceIn(0, 100)

        AlertDialog(
            onDismissRequest = { inspectedEvent = null },
            containerColor = if (isDark) CarbonDarkSurface else Color.White,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Text(
                        text = activeInspectedEvent.category,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AudioEventDetailRow(
                        label = "Timestamp",
                        value = activeInspectedEvent.formattedTime,
                        isDark = isDark
                    )
                    AudioEventDetailRow(
                        label = "Peak / Average dB",
                        value = "Peak ${activeInspectedEvent.peakDb} dB · Avg ${activeInspectedEvent.avgDb} dB",
                        isDark = isDark
                    )
                    AudioEventDetailRow(
                        label = "Duration",
                        value = "${activeInspectedEvent.durationSeconds}s",
                        isDark = isDark
                    )
                    AudioEventDetailRow(
                        label = "Confidence",
                        value = if (activeInspectedEvent.confidence > 0f) "$confidencePercent%" else "Recorded spike",
                        isDark = isDark
                    )

                    if (activeInspectedEvent.debugScores.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFF8FAFC))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "Classification Scores",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = activeInspectedEvent.debugScores,
                                fontSize = 12.sp,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                            )
                        }
                    }

                    Button(
                        onClick = { togglePlayback(activeInspectedEvent) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = badgeColor.copy(alpha = 0.16f),
                            contentColor = badgeColor
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlayingDetail) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isPlayingDetail) "Stop Audio Clip" else "Play Audio Clip",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedEvent = null }) {
                    Text(
                        text = "Close",
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF334155),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { handleDelete(activeInspectedEvent) }) {
                    Text(
                        text = "Delete",
                        color = Color(0xFFEF4444),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

private fun audioCategoryColor(category: String): Color = when (category) {
    SleepAudioCategory.SNORING -> Color(0xFF818CF8)
    SleepAudioCategory.COUGHING -> Color(0xFFF59E0B)
    SleepAudioCategory.DREAM_TALK -> Color(0xFF34D399)
    else -> Color(0xFF94A3B8)
}

private fun audioCategoryIcon(category: String) = when (category) {
    SleepAudioCategory.SNORING -> Icons.Rounded.Bedtime
    SleepAudioCategory.COUGHING -> Icons.Rounded.GraphicEq
    SleepAudioCategory.DREAM_TALK -> Icons.Rounded.RecordVoiceOver
    else -> Icons.Rounded.Hearing
}

@Composable
private fun AudioEventDetailRow(
    label: String,
    value: String,
    isDark: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF0F172A)
        )
    }
}

@Composable
private fun AudioCategoryCountChip(
    label: String,
    count: Int,
    color: Color,
    isDark: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        isSelected && isDark -> color.copy(alpha = 0.22f)
        isSelected -> color.copy(alpha = 0.18f)
        isDark -> CarbonDarkSurfaceVariant
        else -> color.copy(alpha = 0.09f)
    }
    val borderColor = if (isSelected) {
        color
    } else if (isDark) {
        CarbonDarkBorder
    } else {
        Color.Transparent
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(width = if (isSelected) 1.5.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "$count",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (isSelected) color else if (isDark) CarbonDarkTextSecondary else Color(0xFF475569),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
fun SleepDetailScreenPreview() {
    VitalsyncTheme {
        SleepDetailScreen()
    }
}
