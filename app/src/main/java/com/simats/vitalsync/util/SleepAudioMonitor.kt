package com.simats.vitalsync.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

object SleepAudioCategory {
    const val SNORING = "Snoring"
    const val DREAM_TALK = "Dream Talk"
    const val COUGHING = "Coughing"
}

data class SleepAudioEvent(
    val id: String,
    val sessionStartMillis: Long,
    val timestampMillis: Long,
    val formattedTime: String,
    val category: String,
    val peakDb: Int,
    val avgDb: Int,
    val durationSeconds: Int,
    val clipFilePath: String
)

/**
 * Battery-conscious offline microphone analyzer for Sleep Tracker.
 * Computes live ambient dB levels and uses RMS/dB gating with a short RAM ring pre-buffer
 * so WAV clips are only written to disk when acoustic sleep events (Snoring, Dream Talk, Coughing)
 * exceed the adaptive room noise floor.
 */
class SleepAudioMonitor(private val appContext: Context) {

    companion object {
        private const val TAG = "SleepAudioMonitor"
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 1600 // 100ms chunks
        private const val PRE_BUFFER_FRAMES = 8 // 0.8s pre-roll in RAM
        private const val MAX_EVENT_MS = 6000L
        private const val MIN_EVENT_MS = 550L
        private const val QUIET_HOLD_MS = 1100L
        private const val MAX_EVENTS_PER_SESSION = 40

        fun hasRecordPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun deleteSessionClips(context: Context, sessionStartMillis: Long) {
            if (sessionStartMillis <= 0L) return
            try {
                val dir = File(context.filesDir, "sleep_audio_events/$sessionStartMillis")
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed cleaning clips for session $sessionStartMillis: ${e.message}")
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    private val _liveDb = MutableStateFlow(0)
    val liveDb: StateFlow<Int> = _liveDb.asStateFlow()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    @SuppressLint("MissingPermission")
    fun start(
        sessionStartMillis: Long,
        onEventRecorded: (SleepAudioEvent) -> Unit
    ) {
        if (!hasRecordPermission(appContext)) {
            _isMonitoring.value = false
            _liveDb.value = 0
            Log.w(TAG, "RECORD_AUDIO permission not granted; audio monitoring skipped.")
            return
        }
        if (monitorJob?.isActive == true) return

        monitorJob = scope.launch {
            var audioRecord: AudioRecord? = null
            try {
                val minBufBytes = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(FRAME_SAMPLES * 4)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBufBytes
                )

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "AudioRecord failed to initialize.")
                    _isMonitoring.value = false
                    return@launch
                }

                audioRecord.startRecording()
                _isMonitoring.value = true

                val frameShorts = ShortArray(FRAME_SAMPLES)
                val ringPreBuffer = ArrayDeque<ShortArray>(PRE_BUFFER_FRAMES + 1)

                var smoothedDb = 36f
                var noiseFloorDb = 38f
                var lastUiEmitMs = 0L

                var capturingEvent = false
                var eventStartMs = 0L
                var lastActiveMs = 0L
                var eventPeakDb = 0f
                var eventDbSum = 0.0
                var eventFrameCount = 0
                val eventSamples = ArrayList<Short>(SAMPLE_RATE * 6)
                var recordedEventsCount = 0

                while (isActive) {
                    val readCount = audioRecord.read(frameShorts, 0, FRAME_SAMPLES)
                    if (readCount <= 0) continue

                    val frameCopy = frameShorts.copyOf(readCount)
                    var sumSq = 0.0
                    for (i in 0 until readCount) {
                        val s = frameCopy[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / readCount.coerceAtLeast(1))
                    val instantDb = if (rms < 1.0) {
                        28f
                    } else {
                        (20.0 * log10(rms / 32768.0) + 96.0).toFloat().coerceIn(26f, 98f)
                    }

                    smoothedDb = (smoothedDb * 0.62f) + (instantDb * 0.38f)

                    val now = System.currentTimeMillis()
                    if (now - lastUiEmitMs >= 220L) {
                        _liveDb.value = smoothedDb.toInt().coerceIn(25, 98)
                        lastUiEmitMs = now
                    }

                    // Gate threshold: adapts gently above quiet room baseline
                    val gateThresholdDb = maxOf(50f, noiseFloorDb + 11f)
                    val isLoud = instantDb >= gateThresholdDb

                    if (!capturingEvent) {
                        // Maintain RAM pre-roll and adapt baseline while room is quiet
                        if (ringPreBuffer.size >= PRE_BUFFER_FRAMES) {
                            ringPreBuffer.removeFirst()
                        }
                        ringPreBuffer.addLast(frameCopy)

                        if (!isLoud) {
                            noiseFloorDb = (noiseFloorDb * 0.985f + instantDb * 0.015f).coerceIn(30f, 52f)
                        } else if (recordedEventsCount < MAX_EVENTS_PER_SESSION) {
                            // Trigger gated event recording
                            capturingEvent = true
                            eventStartMs = now
                            lastActiveMs = now
                            eventPeakDb = instantDb
                            eventDbSum = instantDb.toDouble()
                            eventFrameCount = 1
                            eventSamples.clear()
                            for (pre in ringPreBuffer) {
                                for (sample in pre) eventSamples.add(sample)
                            }
                            for (sample in frameCopy) eventSamples.add(sample)
                        }
                    } else {
                        // Continue recording event clip until quiet timeout or max length
                        for (sample in frameCopy) eventSamples.add(sample)
                        eventPeakDb = max(eventPeakDb, instantDb)
                        eventDbSum += instantDb.toDouble()
                        eventFrameCount++

                        if (isLoud) {
                            lastActiveMs = now
                        }

                        val elapsedEventMs = now - eventStartMs
                        val quietForMs = now - lastActiveMs

                        if (elapsedEventMs >= MAX_EVENT_MS || quietForMs >= QUIET_HOLD_MS) {
                            val activeDurationMs = (lastActiveMs - eventStartMs).coerceAtLeast(0L)
                            if (activeDurationMs >= MIN_EVENT_MS && eventSamples.isNotEmpty()) {
                                val pcmArray = eventSamples.toShortArray()
                                val category = classifySleepAudioEvent(pcmArray, activeDurationMs)
                                val avgDb = (eventDbSum / eventFrameCount.coerceAtLeast(1)).toInt()
                                val durationSecs = ((pcmArray.size.toFloat() / SAMPLE_RATE.toFloat())).toInt().coerceAtLeast(1)

                                val savedPath = saveWavClip(
                                    sessionStartMillis = sessionStartMillis,
                                    timestampMillis = eventStartMs,
                                    samples = pcmArray
                                )
                                if (savedPath != null) {
                                    recordedEventsCount++
                                    val timeFmt = SimpleDateFormat("hh:mm a", Locale.US).apply {
                                        timeZone = TimeZone.getDefault()
                                    }.format(Date(eventStartMs))

                                    onEventRecorded(
                                        SleepAudioEvent(
                                            id = "evt_${eventStartMs}_$recordedEventsCount",
                                            sessionStartMillis = sessionStartMillis,
                                            timestampMillis = eventStartMs,
                                            formattedTime = timeFmt,
                                            category = category,
                                            peakDb = eventPeakDb.toInt().coerceIn(30, 99),
                                            avgDb = avgDb.coerceIn(28, 99),
                                            durationSeconds = durationSecs,
                                            clipFilePath = savedPath
                                        )
                                    )
                                }
                            }
                            capturingEvent = false
                            eventSamples.clear()
                            ringPreBuffer.clear()
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Microphone permission missing during capture: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Audio monitor stopped: ${e.message}")
            } finally {
                _isMonitoring.value = false
                _liveDb.value = 0
                try {
                    audioRecord?.stop()
                } catch (_: Exception) {}
                try {
                    audioRecord?.release()
                } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        monitorJob?.cancel()
        monitorJob = null
        _isMonitoring.value = false
        _liveDb.value = 0
    }

    /**
     * Lightweight offline acoustic classifier separating Snoring, Dream Talk, and Coughing
     * using crest factor (impulsiveness), 1-pole low-band energy ratio, and zero-crossing rate.
     */
    private fun classifySleepAudioEvent(samples: ShortArray, activeDurationMs: Long): String {
        if (samples.isEmpty()) return SleepAudioCategory.DREAM_TALK

        var sumSq = 0.0
        var lowSumSq = 0.0
        var peakAbs = 0
        var zeroCrossings = 0

        // Simple 1-pole IIR low-pass (~450 Hz cutoff at 16 kHz, alpha ~ 0.16)
        val alpha = 0.16
        var lpState = 0.0
        var prevSign = samples[0] >= 0

        for (i in samples.indices) {
            val s = samples[i].toInt()
            val absVal = abs(s)
            if (absVal > peakAbs) peakAbs = absVal

            val d = s.toDouble()
            sumSq += d * d

            lpState += alpha * (d - lpState)
            lowSumSq += lpState * lpState

            val sign = s >= 0
            if (sign != prevSign) {
                zeroCrossings++
                prevSign = sign
            }
        }

        val rms = sqrt(sumSq / samples.size.coerceAtLeast(1)).coerceAtLeast(1.0)
        val crestFactor = peakAbs / rms
        val lowBandRatio = (lowSumSq / sumSq.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
        val zcr = zeroCrossings.toDouble() / samples.size.coerceAtLeast(1)

        return when {
            // Coughing: short sharp high-amplitude burst with broadband/high crest factor
            crestFactor >= 4.4 && activeDurationMs <= 2200L -> SleepAudioCategory.COUGHING
            // Snoring: low-frequency dominant rhythmic vibration with lower ZCR
            lowBandRatio >= 0.54 && zcr <= 0.16 -> SleepAudioCategory.SNORING
            // Dream Talk: mid/high band speech-like harmonic modulation
            else -> SleepAudioCategory.DREAM_TALK
        }
    }

    private fun saveWavClip(
        sessionStartMillis: Long,
        timestampMillis: Long,
        samples: ShortArray
    ): String? {
        return try {
            val dir = File(appContext.filesDir, "sleep_audio_events/$sessionStartMillis")
            if (!dir.exists()) dir.mkdirs()

            val file = File(dir, "event_$timestampMillis.wav")
            val pcmDataBytes = samples.size * 2
            val byteBuffer = ByteBuffer.allocate(44 + pcmDataBytes).order(ByteOrder.LITTLE_ENDIAN)

            // Standard RIFF/WAVE header
            byteBuffer.put("RIFF".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(36 + pcmDataBytes)
            byteBuffer.put("WAVE".toByteArray(Charsets.US_ASCII))
            byteBuffer.put("fmt ".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(16) // Subchunk1Size (PCM)
            byteBuffer.putShort(1) // AudioFormat = 1 (PCM)
            byteBuffer.putShort(1) // NumChannels = 1 (Mono)
            byteBuffer.putInt(SAMPLE_RATE)
            byteBuffer.putInt(SAMPLE_RATE * 2) // ByteRate
            byteBuffer.putShort(2) // BlockAlign
            byteBuffer.putShort(16) // BitsPerSample
            byteBuffer.put("data".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(pcmDataBytes)

            for (s in samples) {
                byteBuffer.putShort(s)
            }

            FileOutputStream(file).use { fos ->
                fos.write(byteBuffer.array())
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Error saving WAV sleep event clip: ${e.message}")
            null
        }
    }
}
