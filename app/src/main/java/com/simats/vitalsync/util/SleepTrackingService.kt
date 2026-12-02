package com.simats.vitalsync.util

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
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.simats.vitalsync.R
import com.simats.vitalsync.ui.vitals.SleepActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent Foreground Service that keeps sleep tracking running reliably in the background,
 * displays an ongoing "Sleep Tracker - Running" notification, and listens for SCREEN_ON events
 * to bring SleepActivity over the lock screen when the user checks their phone mid-sleep.
 */
class SleepTrackingService : Service() {

    companion object {
        private const val TAG = "SleepTrackingService"
        const val TRACKER_CHANNEL_ID = "vitalsync_sleep_tracker_channel"
        const val NOTIFICATION_ID = 4001

        fun start(context: Context) {
            val intent = Intent(context, SleepTrackingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SleepTrackingService::class.java)
            context.stopService(intent)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stateObserverJob: Job? = null
    private var periodicUpdateJob: Job? = null
    private var audioObserverJob: Job? = null
    private var isScreenReceiverRegistered = false
    private lateinit var audioMonitor: SleepAudioMonitor

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_ON) return
            val sessionManager = SleepSessionManager.getInstance(context)
            if (!sessionManager.sessionState.value.isActive) return

            Log.d(TAG, "ACTION_SCREEN_ON received during active sleep session; restoring SleepActivity.")
            sessionManager.notifyScreenWoken()

            val sleepIntent = Intent(context, SleepActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                putExtra(SleepActivity.EXTRA_FROM_SCREEN_ON, true)
            }
            try {
                context.startActivity(sleepIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Could not bring SleepActivity to front from background: ${e.message}")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioMonitor = SleepAudioMonitor(applicationContext)
        createNotificationChannel()
        registerScreenReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionManager = SleepSessionManager.getInstance(this)
        val state = sessionManager.sessionState.value

        if (!state.isActive) {
            audioMonitor.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildTrackingNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (SleepAudioMonitor.hasRecordPermission(this)) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, fgsType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (SleepAudioMonitor.hasRecordPermission(this)) {
            audioMonitor.start(sessionStartMillis = state.sleepStartMillis) { event ->
                sessionManager.addSessionAudioEvent(event)
            }
        } else {
            audioMonitor.stop()
            sessionManager.updateLiveAudioTelemetry(0, false)
        }

        audioObserverJob?.cancel()
        audioObserverJob = scope.launch {
            combine(audioMonitor.liveDb, audioMonitor.isMonitoring) { db, active ->
                db to active
            }.collectLatest { (db, active) ->
                sessionManager.updateLiveAudioTelemetry(db, active)
            }
        }

        stateObserverJob?.cancel()
        stateObserverJob = scope.launch {
            sessionManager.sessionState.collectLatest { updatedState ->
                if (!updatedState.isActive) {
                    audioMonitor.stop()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIFICATION_ID, buildTrackingNotification(updatedState))
                }
            }
        }

        periodicUpdateJob?.cancel()
        periodicUpdateJob = scope.launch {
            var tickCount = 0
            while (isActive) {
                delay(15_000L)
                tickCount++
                val current = sessionManager.sessionState.value
                if (current.isActive) {
                    sessionManager.checkpointActiveSession(applicationContext)
                    if (tickCount % 4 == 0) {
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        nm?.notify(NOTIFICATION_ID, buildTrackingNotification(current))
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val sessionManager = SleepSessionManager.getInstance(applicationContext)
        if (sessionManager.sessionState.value.isActive) {
            sessionManager.checkpointActiveSession(applicationContext)
        }
    }

    private fun registerScreenReceiver() {
        if (isScreenReceiverRegistered) return
        try {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
            ContextCompat.registerReceiver(
                this,
                screenOnReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isScreenReceiverRegistered = true
            Log.d(TAG, "Registered ACTION_SCREEN_ON receiver.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register screen-on receiver: ${e.message}")
        }
    }

    private fun unregisterScreenReceiver() {
        if (!isScreenReceiverRegistered) return
        try {
            unregisterReceiver(screenOnReceiver)
        } catch (_: Exception) {
        } finally {
            isScreenReceiverRegistered = false
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val trackerChannel = NotificationChannel(
                TRACKER_CHANNEL_ID,
                "Sleep Tracker",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing persistent sleep tracker notification"
                setShowBadge(false)
            }
            manager.createNotificationChannel(trackerChannel)
        }
    }

    private fun buildTrackingNotification(state: SleepSessionState): Notification {
        val elapsedHours = state.elapsedSeconds / 3600
        val elapsedMins = (state.elapsedSeconds % 3600) / 60
        val elapsedStr = "${elapsedHours}h ${elapsedMins}m"

        val contentText = if (state.alarmEnabled) {
            val wakeTimeFmt = SleepSessionManager.formatLocalAlarmTime(
                this,
                state.targetWakeHour,
                state.targetWakeMinute
            )
            "Monitoring sleep ($elapsedStr) • Wake alarm $wakeTimeFmt"
        } else {
            "Monitoring sleep in background ($elapsedStr)"
        }

        return NotificationCompat.Builder(this, TRACKER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vitalsync)
            .setContentTitle("Sleep Tracker - Running")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(createSleepActivityPendingIntent())
            .build()
    }

    private fun createSleepActivityPendingIntent(): PendingIntent {
        val intent = Intent(this, SleepActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(SleepActivity.EXTRA_FROM_SCREEN_ON, true)
        }
        return PendingIntent.getActivity(
            this,
            8000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        audioMonitor.release()
        audioObserverJob?.cancel()
        unregisterScreenReceiver()
        stateObserverJob?.cancel()
        periodicUpdateJob?.cancel()
        scope.cancel()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NOTIFICATION_ID)
    }
}
