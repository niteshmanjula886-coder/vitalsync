package com.simats.vitalsync.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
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
    fun shortExplosiveCoughInNoisyRoomScoresAsCoughingWithDspFallback() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = sampleRate * 2
        val pcm = ShortArray(totalSamples)
        val rng = Random(42)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var s = (rng.nextDouble() - 0.5) * 1400.0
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
        val unavailableModel = object : SleepSoundModel {
            override val isReady: Boolean = false
            override fun classifyClip(pcmSamples: ShortArray, sampleRateHz: Int): TflitePredictionSummary? = null
            override fun close() {}
        }
        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false,
            soundModel = unavailableModel
        )

        assertEquals(SleepAudioCategory.COUGHING, outcome.finalLabel)
        assertEquals("DSP Fallback", outcome.classificationSource)
        assertTrue("Expected coughScore >= 0.42, got ${outcome.coughScore}", outcome.coughScore >= 0.42f)
        assertTrue("Expected margin >= 0.12, got ${outcome.margin}", outcome.margin >= 0.12f)
    }

    @Test
    fun lowFrequencySustainedSnoreScoresAsSnoringWithDspFallback() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = (sampleRate * 2.2).toInt()
        val pcm = ShortArray(totalSamples)
        val rng = Random(7)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var s = (rng.nextDouble() - 0.5) * 1200.0
            if (t in 0.25..1.45) {
                val phase = (t - 0.25) / 1.20
                val swell = sin(PI * phase)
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
            isRecurringBreathCadence = false,
            soundModel = null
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
            isRecurringBreathCadence = false,
            soundModel = null
        )

        assertEquals(SleepAudioCategory.DREAM_TALK, outcome.finalLabel)
        assertTrue("Expected >= 2 syllables, got ${outcome.syllablePeaks}", outcome.syllablePeaks >= 2)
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
            isRecurringBreathCadence = false,
            soundModel = null
        )

        assertEquals(SleepAudioCategory.UNCLASSIFIED, outcome.finalLabel)
    }

    @Test
    fun yamnetLabelMappingSeparatesSnoreSpeechCoughAndFanNoise() {
        val labelsFile = listOf(
            File("src/main/assets/yamnet_label_list.txt"),
            File("app/src/main/assets/yamnet_label_list.txt")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected yamnet_label_list.txt in assets", labelsFile)
        val labels = labelsFile!!.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(521, labels.size)

        // Index 38 = Snoring, 36 = Breathing, 0 = Speech, 12 = Whispering, 42 = Cough, 406 = Mechanical fan
        val probsSnore = FloatArray(521)
        probsSnore[38] = 0.72f
        probsSnore[36] = 0.40f
        val snoreMapped = TfliteSleepAudioClassifier.mapAudioSetWindows(listOf(probsSnore), labels)!!
        assertTrue(snoreMapped.snoreScore >= 0.70f)
        assertTrue(snoreMapped.talkScore < 0.05f && snoreMapped.coughScore < 0.05f)

        val probsFan = FloatArray(521)
        probsFan[406] = 0.85f
        probsFan[36] = 0.25f // Soft room breathing alone must NOT trigger Snoring
        val fanMapped = TfliteSleepAudioClassifier.mapAudioSetWindows(listOf(probsFan), labels)!!
        assertTrue(fanMapped.roomNoiseScore >= 0.80f)
        assertTrue("Quiet breathing + fan must stay below threshold, got ${fanMapped.snoreScore}", fanMapped.snoreScore < 0.20f)

        val probsSpeech = FloatArray(521)
        probsSpeech[0] = 0.64f
        probsSpeech[12] = 0.30f
        val speechMapped = TfliteSleepAudioClassifier.mapAudioSetWindows(listOf(probsSpeech), labels)!!
        assertTrue(speechMapped.talkScore >= 0.60f)

        val probsCough = FloatArray(521)
        probsCough[42] = 0.79f
        val coughMapped = TfliteSleepAudioClassifier.mapAudioSetWindows(listOf(probsCough), labels)!!
        assertTrue(coughMapped.coughScore >= 0.75f)
    }

    @Test
    fun hybridTfliteFusionRejectsMechanicalFanAsUnclassifiedRoomNoise() {
        val sampleRate = SleepAudioMonitor.SAMPLE_RATE
        val totalSamples = (sampleRate * 1.5).toInt()
        val pcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Low-ish 180Hz fan rumble that might slightly resemble low frequency without TFLite
            val env = if (t in 0.2..1.2) 1.0 else 0.1
            pcm[i] = (env * 2800.0 * sin(2.0 * PI * 180.0 * t)).toInt().toShort()
        }
        val frames = frameListFromPcm(pcm)
        val baselineDb = frames.take(8).map { it.second }.average().toFloat()

        val fanModel = object : SleepSoundModel {
            override val isReady: Boolean = true
            override fun classifyClip(pcmSamples: ShortArray, sampleRateHz: Int): TflitePredictionSummary {
                return TflitePredictionSummary(
                    snoreScore = 0.04f,
                    talkScore = 0.02f,
                    coughScore = 0.01f,
                    roomNoiseScore = 0.82f,
                    topRawPredictions = listOf("Mechanical fan" to 0.82f),
                    windowsEvaluated = 2
                )
            }
            override fun close() {}
        }

        val outcome = SleepAudioMonitor.evaluateFullEvent(
            frames = frames,
            baselineDb = baselineDb,
            isRecurringBreathCadence = false,
            soundModel = fanModel
        )

        assertEquals("TFLite+DSP", outcome.classificationSource)
        assertEquals(SleepAudioCategory.UNCLASSIFIED, outcome.finalLabel)
    }

    @Test
    fun prepareNormalizedFloatResamplesAndAmplifiesSoftBedsideSignalSafely() {
        // 8 kHz soft sine wave (~1600 peak amplitude -> ~0.049 float peak)
        val src = ShortArray(8000) { i ->
            (1600.0 * sin(2.0 * PI * 220.0 * i / 8000.0)).toInt().toShort()
        }
        val resampled = TfliteSleepAudioClassifier.prepareNormalized16kFloat(src, 8000)
        assertEquals(16000, resampled.size)
        val maxAbs = resampled.maxOf { abs(it) }
        assertTrue("Expected boosted bedside signal peak ~0.35, got $maxAbs", maxAbs in 0.28f..0.45f)
    }
}
