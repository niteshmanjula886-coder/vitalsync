package com.simats.vitalsync.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight offline-friendly ambient sound synthesizer for Sleep Tracker.
 * Generates soothing pink noise (Gentle Rain), modulated surf (Ocean Waves),
 * or soft white noise via AudioTrack without requiring bundled media assets.
 */
object SleepAmbientSoundPlayer {

    private const val TAG = "SleepAmbientSound"
    private const val SAMPLE_RATE = 22050

    val AVAILABLE_SOUNDS = listOf("Off", "Gentle Rain", "Ocean Waves", "White Noise")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playbackJob: Job? = null
    private var currentSound: String = "Off"

    @Synchronized
    fun play(soundName: String) {
        if (soundName == "Off" || soundName.isBlank()) {
            stop()
            return
        }
        if (playbackJob?.isActive == true && currentSound == soundName) {
            return
        }
        stop()
        currentSound = soundName

        playbackJob = scope.launch {
            var audioTrack: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                audioTrack.setVolume(0.28f)
                audioTrack.play()

                val buffer = ShortArray(minBuf / 2)
                var b0 = 0.0
                var b1 = 0.0
                var b2 = 0.0
                var phase = 0.0
                val waveIncrement = 2.0 * PI / (SAMPLE_RATE * 8.0) // 8-second ocean wave swell cycle
                val rng = Random(System.currentTimeMillis())

                while (isActive) {
                    for (i in buffer.indices) {
                        val white = rng.nextDouble(-1.0, 1.0)
                        val sample = when (soundName) {
                            "Gentle Rain" -> {
                                // Warm pink-like low-pass filtered noise
                                b0 = 0.997 * b0 + white * 0.029
                                b1 = 0.985 * b1 + white * 0.032
                                b2 = 0.950 * b2 + white * 0.048
                                ((b0 + b1 + b2) * 0.45).coerceIn(-0.95, 0.95)
                            }
                            "Ocean Waves" -> {
                                // Brown/pink filtered noise modulated by a slow 0.125 Hz wave envelope
                                b0 = 0.992 * b0 + white * 0.04
                                b1 = 0.96 * b1 + b0 * 0.08
                                val swell = 0.25 + 0.75 * ((sin(phase) + 1.0) * 0.5)
                                phase += waveIncrement
                                if (phase > 2.0 * PI) phase -= 2.0 * PI
                                (b1 * swell * 1.4).coerceIn(-0.95, 0.95)
                            }
                            else -> {
                                // Soft White Noise (gently smoothed so it isn't harsh)
                                b0 = 0.72 * b0 + 0.28 * white
                                (b0 * 0.42).coerceIn(-0.95, 0.95)
                            }
                        }
                        buffer[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }
                    audioTrack.write(buffer, 0, buffer.size)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Ambient audio stopped or unavailable: ${e.message}")
            } finally {
                try {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.stop()
                    audioTrack?.release()
                } catch (_: Exception) {}
            }
        }
    }

    @Synchronized
    fun stop() {
        currentSound = "Off"
        playbackJob?.cancel()
        playbackJob = null
    }
}
