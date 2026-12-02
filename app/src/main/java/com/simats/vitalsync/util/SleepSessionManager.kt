package com.simats.vitalsync.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.text.format.DateFormat
import android.util.Log
import com.simats.vitalsync.data.FitnessRepository
import com.simats.vitalsync.data.SleepRecord
import com.simats.vitalsync.data.model.vitals.LogSleepRequest
import com.simats.vitalsync.data.network.RetrofitClient
import com.simats.vitalsync.ui.theme.SleepColorStandards
import com.simats.vitalsync.ui.vitals.SleepActivity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * State representing a live background sleep tracking session and user sleep preferences.
 */
data class SleepSessionState(
    val isActive: Boolean = false,
    val sleepStartMillis: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val targetWakeHour: Int = 6,
    val targetWakeMinute: Int = 30,
    val alarmEnabled: Boolean = true,
    val selectedAmbientSound: String = "Off",
    val isAlarmTriggered: Boolean = false,
    val isBedtimeRinging: Boolean = false,
    val lastCompletedRecord: SleepRecord? = null
)

/**
 * Singleton manager coordinating background sleep sessions, foreground tracking service lifecycle,
 * screen-wake brightness signals, alarm window scheduling, ambient sounds, and offline-first logging.
 */
class SleepSessionManager private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "SleepSessionManager"
        private const val PREFS_NAME = "vitalsync_sleep_session_prefs"

        const val ACTION_WAKE_UP_ALARM = "com.simats.vitalsync.ACTION_WAKE_UP_ALARM"
        const val ACTION_STOP_SLEEP = "com.simats.vitalsync.ACTION_STOP_SLEEP"
        const val ACTION_BEDTIME_REMINDER = "com.simats.vitalsync.ACTION_BEDTIME_REMINDER"
        const val ACTION_STOP_BEDTIME = "com.simats.vitalsync.ACTION_STOP_BEDTIME"
        const val ACTION_OPEN_SLEEP_SUMMARY = "com.simats.vitalsync.ACTION_OPEN_SLEEP_SUMMARY"

        const val ALARM_REQ_CODE_WAKE = 7001
        const val ALARM_REQ_CODE_BEDTIME = 7003

        private const val KEY_BEDTIME_REMINDER_ENABLED = "key_bedtime_reminder_enabled"
        private const val KEY_BEDTIME_HOUR = "key_bedtime_hour"
        private const val KEY_BEDTIME_MINUTE = "key_bedtime_minute"
        private const val KEY_BEDTIME_MODE = "key_bedtime_mode"

        @Volatile
        private var instance: SleepSessionManager? = null

        fun getInstance(context: Context): SleepSessionManager {
            return instance ?: synchronized(this) {
                instance ?: SleepSessionManager(context.applicationContext).also { instance = it }
            }
        }

        fun formatTime12Hour(hour24: Int, minute: Int): String {
            val tz = TimeZone.getDefault()
            val cal = Calendar.getInstance(tz).apply {
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return SimpleDateFormat("hh:mm a", Locale.US).apply {
                timeZone = tz
            }.format(cal.time)
        }

        fun formatLocalAlarmTime(context: Context, hour24: Int, minute: Int): String {
            val tz = TimeZone.getDefault()
            val cal = Calendar.getInstance(tz).apply {
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "hh:mm a"
            return SimpleDateFormat(pattern, Locale.getDefault()).apply {
                timeZone = tz
            }.format(cal.time)
        }
    }

    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timerJob: Job? = null

    private val _sessionState = MutableStateFlow(loadStateFromPrefs())
    val sessionState: StateFlow<SleepSessionState> = _sessionState.asStateFlow()

    private val _brightnessRestoreSignal = MutableStateFlow(0L)
    val brightnessRestoreSignal: StateFlow<Long> = _brightnessRestoreSignal.asStateFlow()

    private val _liveDb = MutableStateFlow(0)
    val liveDb: StateFlow<Int> = _liveDb.asStateFlow()

    private val _isAudioMonitoring = MutableStateFlow(false)
    val isAudioMonitoring: StateFlow<Boolean> = _isAudioMonitoring.asStateFlow()

    private val _currentSessionAudioEvents = MutableStateFlow(loadAudioEventsFromPrefs("key_active_audio_events"))
    val currentSessionAudioEvents: StateFlow<List<SleepAudioEvent>> = _currentSessionAudioEvents.asStateFlow()

    private val _savedAudioEvents = MutableStateFlow(loadAudioEventsFromPrefs("key_saved_audio_events"))
    val savedAudioEvents: StateFlow<List<SleepAudioEvent>> = _savedAudioEvents.asStateFlow()

    init {
        if (_sessionState.value.isActive) {
            startTicker()
        }
    }

    fun notifyScreenWoken() {
        _brightnessRestoreSignal.value = System.currentTimeMillis()
    }

    fun updateLiveAudioTelemetry(db: Int, monitoring: Boolean) {
        _liveDb.value = db
        _isAudioMonitoring.value = monitoring
    }

    @Synchronized
    fun addSessionAudioEvent(event: SleepAudioEvent) {
        val updated = (_currentSessionAudioEvents.value + event).takeLast(40)
        _currentSessionAudioEvents.value = updated
        saveAudioEventsToPrefs("key_active_audio_events", updated, commitSync = true)

        // Mirror immediately to saved events on disk so detected Cough/Snore/Talk survives sudden kills
        _savedAudioEvents.value = updated
        saveAudioEventsToPrefs("key_saved_audio_events", updated, commitSync = true)

        // Update active session checkpoint timestamp immediately
        checkpointActiveSession(appContext)
    }

    @Synchronized
    fun deleteSessionAudioEvent(eventId: String) {
        val removedEvents = (_currentSessionAudioEvents.value + _savedAudioEvents.value)
            .filter { it.id == eventId }

        val updatedActive = _currentSessionAudioEvents.value.filterNot { it.id == eventId }
        if (updatedActive.size != _currentSessionAudioEvents.value.size) {
            _currentSessionAudioEvents.value = updatedActive
            saveAudioEventsToPrefs("key_active_audio_events", updatedActive, commitSync = true)
        }

        val updatedSaved = _savedAudioEvents.value.filterNot { it.id == eventId }
        if (updatedSaved.size != _savedAudioEvents.value.size) {
            _savedAudioEvents.value = updatedSaved
            saveAudioEventsToPrefs("key_saved_audio_events", updatedSaved, commitSync = true)
        }

        removedEvents
            .map { it.clipFilePath }
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { path ->
                runCatching { File(path).delete() }
            }
    }

    /**
     * Periodically checkpoints the active session's last-recorded timestamp and sleep snapshot
     * synchronously to disk so progress up to the latest point survives sudden process kills.
     */
    @Synchronized
    fun checkpointActiveSession(context: Context) {
        val current = _sessionState.value
        if (!current.isActive || current.sleepStartMillis <= 0L) return

        val now = System.currentTimeMillis()
        val startMillis = current.sleepStartMillis
        val elapsedSecs = ((now - startMillis) / 1000L).coerceAtLeast(0L)
        val durationMinutes = ((now - startMillis) / 60_000L).toInt().coerceAtLeast(1)

        val tz = TimeZone.getDefault()
        val sdfTime = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = tz }
        val repository = FitnessRepository.getInstance(context)
        val todayStr = repository.getTodayDateString()
        val derivedScore = SleepColorStandards.deriveSleepScore(durationMinutes)
        val presentation = SleepColorStandards.getPresentation(durationMinutes)

        val checkpointRecord = SleepRecord(
            bedtime = sdfTime.format(startMillis),
            wakeTime = sdfTime.format(now),
            durationMinutes = durationMinutes,
            sleepScore = derivedScore,
            qualityLabel = presentation.qualityLabel,
            dateString = todayStr
        )

        prefs.edit().putLong("key_last_checkpoint_millis", now).commit()
        repository.saveSleepRecord(checkpointRecord, commitSync = true)
        _sessionState.update { it.copy(elapsedSeconds = elapsedSecs) }
    }

    private fun loadAudioEventsFromPrefs(key: String): List<SleepAudioEvent> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val list = mutableListOf<SleepAudioEvent>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    SleepAudioEvent(
                        id = obj.optString("id", ""),
                        sessionStartMillis = obj.optLong("session_start_millis", 0L),
                        timestampMillis = obj.optLong("timestamp_millis", 0L),
                        formattedTime = obj.optString("formatted_time", ""),
                        category = obj.optString("category", SleepAudioCategory.UNCLASSIFIED),
                        peakDb = obj.optInt("peak_db", 0),
                        avgDb = obj.optInt("avg_db", 0),
                        durationSeconds = obj.optInt("duration_seconds", 1),
                        clipFilePath = obj.optString("clip_file_path", ""),
                        confidence = obj.optDouble("confidence", 0.0).toFloat(),
                        debugScores = obj.optString("debug_scores", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAudioEventsToPrefs(key: String, events: List<SleepAudioEvent>, commitSync: Boolean = false) {
        val array = JSONArray()
        events.forEach { evt ->
            val obj = JSONObject().apply {
                put("id", evt.id)
                put("session_start_millis", evt.sessionStartMillis)
                put("timestamp_millis", evt.timestampMillis)
                put("formatted_time", evt.formattedTime)
                put("category", evt.category)
                put("peak_db", evt.peakDb)
                put("avg_db", evt.avgDb)
                put("duration_seconds", evt.durationSeconds)
                put("clip_file_path", evt.clipFilePath)
                put("confidence", evt.confidence.toDouble())
                put("debug_scores", evt.debugScores)
            }
            array.put(obj)
        }
        val editor = prefs.edit().putString(key, array.toString())
        if (commitSync) editor.commit() else editor.apply()
    }

    private fun loadStateFromPrefs(): SleepSessionState {
        val isActive = prefs.getBoolean("key_is_active", false)
        val startMillis = prefs.getLong("key_start_millis", 0L)
        val wakeHour = prefs.getInt("key_wake_hour", 6)
        val wakeMinute = prefs.getInt("key_wake_minute", 30)
        val alarmEnabled = prefs.getBoolean("key_alarm_enabled", true)
        val ambientSound = prefs.getString("key_ambient_sound", "Off") ?: "Off"
        val isAlarmTriggered = prefs.getBoolean("key_is_alarm_triggered", false)
        val isBedtimeRinging = prefs.getBoolean("key_is_bedtime_ringing", false)

        val elapsed = if (isActive && startMillis > 0L) {
            (System.currentTimeMillis() - startMillis) / 1000L
        } else 0L

        return SleepSessionState(
            isActive = isActive,
            sleepStartMillis = startMillis,
            elapsedSeconds = elapsed.coerceAtLeast(0L),
            targetWakeHour = wakeHour,
            targetWakeMinute = wakeMinute,
            alarmEnabled = alarmEnabled,
            selectedAmbientSound = ambientSound,
            isAlarmTriggered = isAlarmTriggered,
            isBedtimeRinging = isBedtimeRinging
        )
    }

    private fun saveStateToPrefs(state: SleepSessionState, commitSync: Boolean = false) {
        val editor = prefs.edit().apply {
            putBoolean("key_is_active", state.isActive)
            putLong("key_start_millis", state.sleepStartMillis)
            putInt("key_wake_hour", state.targetWakeHour)
            putInt("key_wake_minute", state.targetWakeMinute)
            putBoolean("key_alarm_enabled", state.alarmEnabled)
            putString("key_ambient_sound", state.selectedAmbientSound)
            putBoolean("key_is_alarm_triggered", state.isAlarmTriggered)
            putBoolean("key_is_bedtime_ringing", state.isBedtimeRinging)
        }
        if (commitSync) editor.commit() else editor.apply()
    }

    private fun startTicker() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && _sessionState.value.isActive) {
                val now = System.currentTimeMillis()
                val current = _sessionState.value
                val elapsed = ((now - current.sleepStartMillis) / 1000L).coerceAtLeast(0L)
                _sessionState.update { it.copy(elapsedSeconds = elapsed) }
                delay(1000L)
            }
        }
    }

    /**
     * Starts background sleep tracking ("Sleep Now"), launches persistent SleepTrackingService,
     * and preserves ambient sound & exact wake-up alarm preferences.
     */
    fun startSleepSession(
        context: Context,
        wakeHour: Int,
        wakeMinute: Int,
        alarmEnabled: Boolean = true,
        ambientSound: String = _sessionState.value.selectedAmbientSound,
        userId: Int? = null,
        userEmail: String? = null
    ) {
        val now = System.currentTimeMillis()
        val newState = SleepSessionState(
            isActive = true,
            sleepStartMillis = now,
            elapsedSeconds = 0L,
            targetWakeHour = wakeHour,
            targetWakeMinute = wakeMinute,
            alarmEnabled = alarmEnabled,
            selectedAmbientSound = ambientSound,
            isAlarmTriggered = false,
            isBedtimeRinging = false,
            lastCompletedRecord = null
        )

        val localSession = com.simats.vitalsync.data.local.SessionManager(context)
        val resolvedId = userId ?: localSession.getUser()?.id?.takeIf { it > 0 }
        val resolvedEmail = userEmail?.ifBlank { null } ?: localSession.getUserEmail()

        prefs.edit().apply {
            putInt("key_user_id", resolvedId ?: 0)
            putString("key_user_email", resolvedEmail ?: "")
            putLong("key_last_checkpoint_millis", now)
        }.commit()

        _currentSessionAudioEvents.value = emptyList()
        saveAudioEventsToPrefs("key_active_audio_events", emptyList(), commitSync = true)

        saveStateToPrefs(newState, commitSync = true)
        _sessionState.value = newState
        startTicker()

        if (alarmEnabled) {
            val triggerMillis = computeNextWakeTimeMillis(wakeHour, wakeMinute, now)
            scheduleExactAlarm(context, triggerMillis, ACTION_WAKE_UP_ALARM, ALARM_REQ_CODE_WAKE)
        } else {
            cancelPendingAlarms(context)
        }

        if (ambientSound != "Off") {
            SleepAmbientSoundPlayer.play(ambientSound)
        } else {
            SleepAmbientSoundPlayer.stop()
        }

        SleepTrackingService.start(context)
        Log.d(TAG, "Started sleep session at $now (alarmEnabled=$alarmEnabled, wake=$wakeHour:$wakeMinute, sound=$ambientSound)")
    }

    /**
     * Completes sleep session on "Long press to wake up":
     * stops SleepTrackingService, removes ongoing notification, stops sounds, saves session/duration.
     */
    fun completeSleepSession(context: Context, onComplete: ((SleepRecord) -> Unit)? = null) {
        val current = _sessionState.value
        cancelPendingAlarms(context)
        SleepAmbientSoundPlayer.stop()
        SleepAlarmSoundPlayer.stop()
        SleepTrackingService.stop(context)
        updateLiveAudioTelemetry(0, false)

        if (!current.isActive) {
            onComplete?.let { cb ->
                current.lastCompletedRecord?.let { cb(it) }
            }
            return
        }

        finalizeAndSaveSession(context, onComplete)
    }

    /**
     * Triggered if optional alarm window wake time fires during active sleep.
     */
    fun onAlarmWindowTriggered(context: Context) {
        val current = _sessionState.value
        if (!current.isActive) return

        val updated = current.copy(isAlarmTriggered = true)
        saveStateToPrefs(updated)
        _sessionState.value = updated

        SleepAmbientSoundPlayer.stop()
        SleepAlarmSoundPlayer.play(context)
        notifyScreenWoken()

        val wakeIntent = Intent(context, SleepActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(SleepActivity.EXTRA_FROM_SCREEN_ON, true)
        }
        try {
            context.startActivity(wakeIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not launch SleepActivity from alarm trigger: ${e.message}")
        }
    }

    fun silenceWakeChime() {
        SleepAlarmSoundPlayer.stop()
        val current = _sessionState.value
        if (current.isAlarmTriggered) {
            val updated = current.copy(isAlarmTriggered = false)
            saveStateToPrefs(updated)
            _sessionState.value = updated
        }
    }

    fun updateWakeAlarmTime(
        context: Context,
        newWakeHour: Int,
        newWakeMinute: Int,
        newAlarmEnabled: Boolean
    ) {
        val current = _sessionState.value
        cancelPendingAlarms(context)
        if (current.isAlarmTriggered) {
            SleepAlarmSoundPlayer.stop()
        }

        if (current.isActive && newAlarmEnabled) {
            val triggerMillis = computeNextWakeTimeMillis(newWakeHour, newWakeMinute)
            scheduleExactAlarm(context, triggerMillis, ACTION_WAKE_UP_ALARM, ALARM_REQ_CODE_WAKE)
        }

        val updatedState = current.copy(
            targetWakeHour = newWakeHour,
            targetWakeMinute = newWakeMinute,
            alarmEnabled = newAlarmEnabled,
            isAlarmTriggered = false
        )
        saveStateToPrefs(updatedState)
        _sessionState.value = updatedState
    }

    fun updateAmbientSound(soundName: String) {
        val current = _sessionState.value
        val updatedState = current.copy(selectedAmbientSound = soundName)
        saveStateToPrefs(updatedState)
        _sessionState.value = updatedState

        if (current.isActive) {
            if (soundName == "Off") {
                SleepAmbientSoundPlayer.stop()
            } else {
                SleepAmbientSoundPlayer.play(soundName)
            }
        }
    }

    private fun finalizeAndSaveSession(context: Context, onComplete: ((SleepRecord) -> Unit)?) {
        val currentStart = _sessionState.value.sleepStartMillis
        val endMillis = System.currentTimeMillis()
        val startMillis = if (currentStart > 0L) currentStart else (endMillis - 60_000L)

        // Duration in minutes (minimum 1m guarantee so short sessions still log cleanly)
        val rawMinutes = ((endMillis - startMillis) / (1000 * 60)).toInt()
        val durationMinutes = if (rawMinutes <= 0) 1 else rawMinutes

        val tz = TimeZone.getDefault()
        val sdfTime = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = tz }
        val sdfIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = tz }
        val formattedBedtime = sdfTime.format(startMillis)
        val formattedWakeTime = sdfTime.format(endMillis)
        val startTimeIso = sdfIso.format(startMillis)
        val endTimeIso = sdfIso.format(endMillis)

        // Persist recorded audio events from this sleep session synchronously for post-wake review
        val sessionEvents = _currentSessionAudioEvents.value
        _savedAudioEvents.value = sessionEvents
        saveAudioEventsToPrefs("key_saved_audio_events", sessionEvents, commitSync = true)
        _currentSessionAudioEvents.value = emptyList()
        saveAudioEventsToPrefs("key_active_audio_events", emptyList(), commitSync = true)

        val repository = FitnessRepository.getInstance(context)
        val todayStr = repository.getTodayDateString()

        val derivedScore = SleepColorStandards.deriveSleepScore(durationMinutes)
        val presentation = SleepColorStandards.getPresentation(durationMinutes)

        val completedRecord = SleepRecord(
            bedtime = formattedBedtime,
            wakeTime = formattedWakeTime,
            durationMinutes = durationMinutes,
            sleepScore = derivedScore,
            qualityLabel = presentation.qualityLabel,
            dateString = todayStr
        )

        // 1. Save locally to repository synchronously (Local-First Guarantee)
        repository.saveSleepRecord(completedRecord, commitSync = true)

        // 2. Queue for remote sync and attempt sync
        val localSession = com.simats.vitalsync.data.local.SessionManager(context)
        val userId = prefs.getInt("key_user_id", 0).takeIf { it > 0 } ?: localSession.getUser()?.id?.takeIf { it > 0 }
        val userEmail = prefs.getString("key_user_email", "")?.ifBlank { null } ?: localSession.getUserEmail()

        val logRequest = LogSleepRequest(
            userId = userId,
            email = userEmail?.ifBlank { null },
            dateString = todayStr,
            bedtime = formattedBedtime,
            wakeTime = formattedWakeTime,
            durationMinutes = durationMinutes,
            sleepScore = derivedScore,
            qualityLabel = presentation.qualityLabel,
            startTime = startTimeIso,
            endTime = endTimeIso
        )

        enqueuePendingSleepLog(logRequest)
        syncPendingSleepLogs(context)

        // 3. Reset active session state synchronously while keeping preferences & lastCompletedRecord
        val resetState = SleepSessionState(
            isActive = false,
            sleepStartMillis = 0L,
            elapsedSeconds = 0L,
            targetWakeHour = _sessionState.value.targetWakeHour,
            targetWakeMinute = _sessionState.value.targetWakeMinute,
            alarmEnabled = _sessionState.value.alarmEnabled,
            selectedAmbientSound = _sessionState.value.selectedAmbientSound,
            isAlarmTriggered = false,
            lastCompletedRecord = completedRecord
        )
        prefs.edit().remove("key_last_checkpoint_millis").commit()
        saveStateToPrefs(resetState, commitSync = true)
        _sessionState.value = resetState
        timerJob?.cancel()

        onComplete?.invoke(completedRecord)
    }

    /**
     * Resets sleep record for the specified date (clears locally and in remote database).
     */
    fun resetSleepData(context: Context, dateStr: String, onComplete: (() -> Unit)? = null) {
        val prevEvents = _savedAudioEvents.value
        prevEvents.firstOrNull()?.sessionStartMillis?.let { SleepAudioMonitor.deleteSessionClips(context, it) }
        SleepAudioMonitor.deleteSessionClips(context, _sessionState.value.sleepStartMillis)
        _currentSessionAudioEvents.value = emptyList()
        _savedAudioEvents.value = emptyList()
        saveAudioEventsToPrefs("key_active_audio_events", emptyList(), commitSync = true)
        saveAudioEventsToPrefs("key_saved_audio_events", emptyList(), commitSync = true)
        prefs.edit().remove("key_last_checkpoint_millis").commit()
        updateLiveAudioTelemetry(0, false)

        cancelPendingAlarms(context)
        SleepAmbientSoundPlayer.stop()
        SleepAlarmSoundPlayer.stop()
        SleepTrackingService.stop(context)
        timerJob?.cancel()

        val resetState = SleepSessionState(
            isActive = false,
            sleepStartMillis = 0L,
            elapsedSeconds = 0L,
            targetWakeHour = _sessionState.value.targetWakeHour,
            targetWakeMinute = _sessionState.value.targetWakeMinute,
            alarmEnabled = _sessionState.value.alarmEnabled,
            selectedAmbientSound = _sessionState.value.selectedAmbientSound,
            isAlarmTriggered = false,
            lastCompletedRecord = null
        )
        saveStateToPrefs(resetState)
        _sessionState.value = resetState

        FitnessRepository.getInstance(context).clearSleepRecord(dateStr)
        removePendingSleepLogsForDate(dateStr)

        val localSession = com.simats.vitalsync.data.local.SessionManager(context)
        val userId = prefs.getInt("key_user_id", 0).takeIf { it > 0 } ?: localSession.getUser()?.id?.takeIf { it > 0 }
        val userEmail = prefs.getString("key_user_email", "")?.ifBlank { null } ?: localSession.getUserEmail()

        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    RetrofitClient.vitalsApiService.resetSleep(
                        LogSleepRequest(
                            userId = userId,
                            email = userEmail?.ifBlank { null },
                            dateString = dateStr,
                            bedtime = "",
                            wakeTime = "",
                            durationMinutes = 0,
                            sleepScore = 0,
                            qualityLabel = "No record",
                            action = "reset"
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Offline/Failed to reset sleep on server: ${e.message}")
            }
        }

        onComplete?.invoke()
    }

    @Synchronized
    fun getPendingSleepSyncQueue(): List<LogSleepRequest> {
        val raw = prefs.getString("key_pending_sleep_sync_list", "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val list = mutableListOf<LogSleepRequest>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val uid = obj.optInt("user_id", 0).takeIf { it > 0 }
                val em = obj.optString("email", "").ifBlank { null }
                val act = obj.optString("action", "").ifBlank { null }
                val st = obj.optString("start_time", "").ifBlank { null }
                val et = obj.optString("end_time", "").ifBlank { null }
                list.add(
                    LogSleepRequest(
                        userId = uid,
                        email = em,
                        dateString = obj.optString("date_string", ""),
                        bedtime = obj.optString("bedtime", "10:30 PM"),
                        wakeTime = obj.optString("wake_time", "06:30 AM"),
                        durationMinutes = obj.optInt("duration_minutes", 1),
                        sleepScore = obj.optInt("sleep_score", 70),
                        qualityLabel = obj.optString("quality_label", "Optimal"),
                        action = act,
                        startTime = st,
                        endTime = et
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun savePendingSleepSyncQueue(list: List<LogSleepRequest>) {
        val array = JSONArray()
        list.forEach { req ->
            val obj = JSONObject().apply {
                put("user_id", req.userId ?: 0)
                put("email", req.email ?: "")
                put("date_string", req.dateString)
                put("bedtime", req.bedtime)
                put("wake_time", req.wakeTime)
                put("duration_minutes", req.durationMinutes)
                put("sleep_score", req.sleepScore)
                put("quality_label", req.qualityLabel)
                put("action", req.action ?: "")
                put("start_time", req.startTime ?: "")
                put("end_time", req.endTime ?: "")
            }
            array.put(obj)
        }
        prefs.edit().putString("key_pending_sleep_sync_list", array.toString()).commit()
    }

    @Synchronized
    fun hasPendingSleepLogForDate(dateStr: String): Boolean {
        return getPendingSleepSyncQueue().any { it.dateString == dateStr }
    }

    @Synchronized
    fun enqueuePendingSleepLog(req: LogSleepRequest) {
        val current = getPendingSleepSyncQueue().toMutableList()
        current.removeAll { it.dateString == req.dateString }
        current.add(req)
        savePendingSleepSyncQueue(current)
    }

    @Synchronized
    fun removePendingSleepLogsForDate(dateStr: String) {
        val current = getPendingSleepSyncQueue().toMutableList()
        if (current.removeAll { it.dateString == dateStr }) {
            savePendingSleepSyncQueue(current)
        }
    }

    fun syncPendingSleepLogs(context: Context) {
        scope.launch {
            syncPendingSleepLogsSuspend(context)
        }
    }

    suspend fun syncPendingSleepLogsSuspend(context: Context) {
        val queue = getPendingSleepSyncQueue()
        if (queue.isEmpty()) return

        val remaining = mutableListOf<LogSleepRequest>()
        for (req in queue) {
            try {
                val resp = withContext(Dispatchers.IO) {
                    RetrofitClient.vitalsApiService.logSleep(req)
                }
                if (!resp.isSuccessful || resp.body()?.success != true) {
                    remaining.add(req)
                }
            } catch (_: Exception) {
                remaining.add(req)
            }
        }
        savePendingSleepSyncQueue(remaining)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.canScheduleExactAlarms() ?: false
        } else {
            true
        }
    }

    fun rescheduleAllActiveAlarms(context: Context) {
        val state = loadStateFromPrefs()
        _sessionState.value = state

        if (state.isActive) {
            startTicker()
            SleepTrackingService.start(context)
            if (state.alarmEnabled) {
                val triggerMillis = computeNextWakeTimeMillis(state.targetWakeHour, state.targetWakeMinute)
                scheduleExactAlarm(context, triggerMillis, ACTION_WAKE_UP_ALARM, ALARM_REQ_CODE_WAKE)
            }
        }

        if (isBedtimeReminderEnabled()) {
            val bedtimeHour = getBedtimeReminderHour()
            val bedtimeMinute = getBedtimeReminderMinute()
            val triggerMillis = computeNextBedtimeMillis(bedtimeHour, bedtimeMinute)
            scheduleExactAlarm(context, triggerMillis, ACTION_BEDTIME_REMINDER, ALARM_REQ_CODE_BEDTIME)
        }
    }

    private fun scheduleExactAlarm(context: Context, triggerMillis: Long, action: String, reqCode: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SleepAlarmReceiver::class.java).apply {
            this.action = action
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (action == ACTION_WAKE_UP_ALARM) {
                val showIntent = Intent(context, SleepActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(SleepActivity.EXTRA_FROM_SCREEN_ON, true)
                }
                val showPending = PendingIntent.getActivity(
                    context,
                    reqCode + 100,
                    showIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMillis, showPending), pendingIntent)
                return
            }

            if (canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            } catch (_: Exception) {}
        } catch (_: Exception) {
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            } catch (_: Exception) {}
        }
    }

    fun cancelPendingAlarms(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val wakeIntent = Intent(context, SleepAlarmReceiver::class.java).apply { action = ACTION_WAKE_UP_ALARM }
        val wakePending = PendingIntent.getBroadcast(
            context,
            ALARM_REQ_CODE_WAKE,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(wakePending)
        wakePending.cancel()
    }

    fun computeNextWakeTimeMillis(hour: Int, minute: Int, referenceMillis: Long = System.currentTimeMillis()): Long {
        val calendar = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = referenceMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= referenceMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return calendar.timeInMillis
    }

    fun formatAlarmCountdown(hour: Int, minute: Int, referenceMillis: Long = System.currentTimeMillis()): String {
        val triggerMillis = computeNextWakeTimeMillis(hour, minute, referenceMillis)
        val diffMs = (triggerMillis - referenceMillis).coerceAtLeast(0L)
        val totalMinutes = ((diffMs + 59_999L) / 60_000L).toInt()
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "In ${hours}h ${mins}m"
            hours > 0 -> "In ${hours}h"
            mins > 0 -> "In ${mins}m"
            else -> "In <1m"
        }
    }

    // -------------------------------------------------------------
    // BEDTIME REMINDER & WIND-DOWN SCHEDULER
    // -------------------------------------------------------------
    fun isBedtimeReminderEnabled(): Boolean = prefs.getBoolean(KEY_BEDTIME_REMINDER_ENABLED, false)
    fun getBedtimeReminderHour(): Int = prefs.getInt(KEY_BEDTIME_HOUR, 22)
    fun getBedtimeReminderMinute(): Int = prefs.getInt(KEY_BEDTIME_MINUTE, 30)
    fun getBedtimeReminderMode(): String = prefs.getString(KEY_BEDTIME_MODE, "notification") ?: "notification"

    fun saveBedtimeReminder(context: Context, enabled: Boolean, hour: Int, minute: Int, mode: String) {
        prefs.edit().apply {
            putBoolean(KEY_BEDTIME_REMINDER_ENABLED, enabled)
            putInt(KEY_BEDTIME_HOUR, hour)
            putInt(KEY_BEDTIME_MINUTE, minute)
            putString(KEY_BEDTIME_MODE, mode)
            apply()
        }

        if (enabled) {
            val triggerMillis = computeNextBedtimeMillis(hour, minute)
            scheduleExactAlarm(context, triggerMillis, ACTION_BEDTIME_REMINDER, ALARM_REQ_CODE_BEDTIME)
        } else {
            cancelBedtimeAlarm(context)
        }
    }

    fun cancelBedtimeAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SleepAlarmReceiver::class.java).apply { action = ACTION_BEDTIME_REMINDER }
        val pending = PendingIntent.getBroadcast(
            context,
            ALARM_REQ_CODE_BEDTIME,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pending)
        pending.cancel()
    }

    fun computeNextBedtimeMillis(hour: Int, minute: Int): Long {
        val now = System.currentTimeMillis()
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return calendar.timeInMillis
    }

    fun onBedtimeReminderTriggered(context: Context) {
        val mode = getBedtimeReminderMode()
        val hour = getBedtimeReminderHour()
        val minute = getBedtimeReminderMinute()
        val timeFmt = formatTime12Hour(hour, minute)

        NotificationReminderEngine.postNotification(
            context = context,
            notificationId = NotificationReminderEngine.NOTIF_ID_SLEEP,
            title = "Bedtime Reminder",
            message = "It's $timeFmt! Time to wind down and get ready for restful sleep."
        )

        if (mode == "alarm") {
            SleepAlarmSoundPlayer.play(context)
            _sessionState.update { it.copy(isBedtimeRinging = true) }
            prefs.edit().putBoolean("key_is_bedtime_ringing", true).apply()
        }

        if (isBedtimeReminderEnabled()) {
            val nextTrigger = computeNextBedtimeMillis(hour, minute)
            scheduleExactAlarm(context, nextTrigger, ACTION_BEDTIME_REMINDER, ALARM_REQ_CODE_BEDTIME)
        }
    }

    fun stopBedtimeAlert(context: Context) {
        SleepAlarmSoundPlayer.stop()
        try {
            val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            notifManager?.cancel(NotificationReminderEngine.NOTIF_ID_SLEEP)
        } catch (_: Exception) {}
        _sessionState.update { it.copy(isBedtimeRinging = false) }
        prefs.edit().putBoolean("key_is_bedtime_ringing", false).apply()
    }
}
