package com.simats.vitalsync.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SleepAudioMonitorClassifierTest {

    private fun frameListFromPcm(samples: ShortArray): List<Pair<ShortArray, Float>> {
        val frames = mutableListOf<Pair<ShortArray, Float>>()
        val step = SleepAudioMonitor.FRAME_SAMPLES
        var idx = 0
        while (idx + step <= samples.size) {
            val chunk = samples.copyOfRange(idx, idx + step)
            frames.add(chunk to SleepAudioMonitor.computeFrameDb(chunk))
            idx += step
        }
        return frames
    }

    @Test
    fun shortExplosiveCoughInNoisyRoomScoresAsCoughing() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = sampleRate * 2 // 2s buffer (240ms ambient + 320ms cough + quiet tail)
        val pcm = ShortArray(totalSamples)
        val rng = Random(42)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // ~58 dB steady fan ambient floor (~410 RMS)
            var s = (rng.nextDouble() - 0.5) * 1400.0
            // Sudden explosive cough starting at t = 0.30s lasting ~0.34s
            if (t >= 0.30 && t < 0.72) {
                val tau = t - 0.30
                val env = (1.0 - exp(-tau / 0.015)) * exp(-tau / 0.14)
                val burst = (rng.nextDouble() - 0.5) * 24000.0 +
                    8000.0 * sin(2.0 * PI * 680.0 * t) +
                    5000.0 * sin(2.0 * PI * 1450.0 * t)
                s += env * burst
            }
            pcm[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val frames = frameListFromPcm(pcm)
        val baselineDb = frames.take(10).map { it.second }.average().toFloat()
        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false
        )

        assertEquals(SleepAudioCategory.COUGHING, outcome.finalLabel)
        assertTrue("Expected non-zero coughScore >= 0.42, got ${outcome.coughScore}", outcome.coughScore >= 0.42f)
        assertTrue("Expected margin >= 0.12, got ${outcome.margin}", outcome.margin >= 0.12f)
        assertTrue("Expected duration <= 700ms, got ${outcome.durationMs}", outcome.durationMs <= 700L)
    }

    @Test
    fun lowFrequencySustainedSnoreScoresAsSnoring() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = (sampleRate * 2.2).toInt()
        val pcm = ShortArray(totalSamples)
        val rng = Random(7)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var s = (rng.nextDouble() - 0.5) * 1200.0
            if (t in 0.25..1.45) {
                val phase = (t - 0.25) / 1.20
                val swell = sin(PI * phase) // smooth inhale dome
                val snoreWave = 3600.0 * sin(2.0 * PI * 135.0 * t) +
                    2200.0 * sin(2.0 * PI * 270.0 * t) +
                    900.0 * sin(2.0 * PI * 405.0 * t)
                s += swell * snoreWave
            }
            pcm[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val frames = frameListFromPcm(pcm)
        val baselineDb = frames.take(10).map { it.second }.average().toFloat()
        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false
        )

        assertEquals(SleepAudioCategory.SNORING, outcome.finalLabel)
        assertTrue("Expected lowBand dominant (>0.5), got ${outcome.lowBandEnergyRatio}", outcome.lowBandEnergyRatio > 0.5f)
        assertTrue("Expected snoreScore > talkScore", outcome.snoreScore > outcome.talkScore + 0.12f)
    }

    @Test
    fun multiSyllableMidBandSpeechScoresAsDreamTalk() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = (sampleRate * 2.4).toInt()
        val pcm = ShortArray(totalSamples)
        val rng = Random(99)

        val syllableCenters = listOf(0.40, 0.78, 1.20, 1.60)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var s = (rng.nextDouble() - 0.5) * 1000.0
            var syllEnv = 0.0
            for (c in syllableCenters) {
                val d = t - c
                syllEnv += exp(-(d * d) / (2.0 * 0.055 * 0.055))
            }
            if (syllEnv > 0.02) {
                val speechWave = 2600.0 * sin(2.0 * PI * 620.0 * t) +
                    2200.0 * sin(2.0 * PI * 1240.0 * t) +
                    1100.0 * sin(2.0 * PI * 1850.0 * t) +
                    (rng.nextDouble() - 0.5) * 1400.0
                s += syllEnv.coerceAtMost(1.0) * speechWave
            }
            pcm[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val frames = frameListFromPcm(pcm)
        val baselineDb = frames.take(10).map { it.second }.average().toFloat()
        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false
        )

        assertEquals(SleepAudioCategory.DREAM_TALK, outcome.finalLabel)
        assertTrue("Expected >= 2 syllables, got ${outcome.syllablePeaks}", outcome.syllablePeaks >= 2)
        assertTrue("Expected talkScore >= 0.42, got ${outcome.talkScore}", outcome.talkScore >= 0.42f)
    }

    @Test
    fun sustainedHighFreqRustlingNoiseIsUnclassified() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = (sampleRate * 2.0).toInt()
        val pcm = ShortArray(totalSamples)
        val rng = Random(123)

        var prev = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var s = (rng.nextDouble() - 0.5) * 900.0
            if (t in 0.25..1.35) {
                // High-pass differentiated noise simulating sheet friction (>2500 Hz)
                val w = (rng.nextDouble() - 0.5) * 5500.0
                s += (w - prev)
                prev = w
            }
            pcm[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val frames = frameListFromPcm(pcm)
        val baselineDb = frames.take(10).map { it.second }.average().toFloat()
        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false
        )

        assertEquals(SleepAudioCategory.UNCLASSIFIED, outcome.finalLabel)
    }
}
