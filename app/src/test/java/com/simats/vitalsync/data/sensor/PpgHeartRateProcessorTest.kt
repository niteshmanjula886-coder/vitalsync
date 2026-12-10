package com.simats.vitalsync.data.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PpgHeartRateProcessorTest {

    @Test
    fun noFingerDetected_staysInNoFingerState() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val state = processor.onFrameSample(timestampMs = 1000L, meanRed = 40.0, meanCr = 120.0)
        assertEquals(PpgSignalQuality.NO_FINGER, state.signalQuality)
        assertNull(state.liveBpm)
        assertFalse(state.isComplete)
    }

    @Test
    fun synthetic72BpmSignal_completesAndDetectsAccurateBpm() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val fps = 30
        val stepMs = 1000L / fps
        val freqHz = 72.0 / 60.0 // 1.2 Hz

        var latestState = PpgMeasurementState()
        for (frame in 0..(17 * fps)) {
            val tMs = frame * stepMs
            val tSec = tMs / 1000.0
            // Pulse + slow baseline drift (0.15 Hz)
            val red = 185.0 + 3.0 * sin(2.0 * PI * 0.15 * tSec) + 2.5 * sin(2.0 * PI * freqHz * tSec)
            latestState = processor.onFrameSample(timestampMs = tMs, meanRed = red, meanCr = 165.0)
        }

        assertTrue(latestState.isComplete)
        assertNotNull(latestState.finalBpm)
        assertTrue(
            "Expected BPM near 72, got ${latestState.finalBpm}",
            latestState.finalBpm!! in 68..76
        )
        assertEquals(PpgSignalQuality.GOOD, latestState.signalQuality)
        assertTrue(latestState.waveformPoints.isNotEmpty())
    }

    @Test
    fun synthetic110BpmSignal_tracksElevatedPulseAccurately() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val fps = 30
        val stepMs = 1000L / fps
        val freqHz = 110.0 / 60.0

        var latestState = PpgMeasurementState()
        for (frame in 0..(17 * fps)) {
            val tMs = frame * stepMs
            val tSec = tMs / 1000.0
            val red = 175.0 + 2.2 * sin(2.0 * PI * freqHz * tSec)
            latestState = processor.onFrameSample(timestampMs = tMs, meanRed = red, meanCr = 160.0)
        }

        assertTrue(latestState.isComplete)
        assertNotNull(latestState.finalBpm)
        assertTrue(
            "Expected BPM near 110, got ${latestState.finalBpm}",
            latestState.finalBpm!! in 104..116
        )
    }

    @Test
    fun fingerRemovedMidMeasurement_immediatelyClearsBpmAndResetsProgress() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val fps = 30
        val stepMs = 1000L / fps
        val freqHz = 75.0 / 60.0

        var activeState = PpgMeasurementState()
        for (frame in 0..(6 * fps)) {
            val tMs = frame * stepMs
            val tSec = tMs / 1000.0
            val red = 185.0 + 2.5 * sin(2.0 * PI * freqHz * tSec)
            activeState = processor.onFrameSample(timestampMs = tMs, meanRed = red, meanCr = 165.0)
        }
        assertTrue(activeState.isFingerPresent)
        assertNotNull(activeState.liveBpm)

        // Single frame with finger removed -> must immediately clear liveBpm and progress
        val removedState = processor.onFrameSample(
            timestampMs = (6 * fps + 1) * stepMs,
            meanRed = 140.0,
            meanCr = 130.0,
            meanCb = 128.0,
            meanLuma = 140.0
        )
        assertFalse(removedState.isFingerPresent)
        assertEquals(PpgSignalQuality.NO_FINGER, removedState.signalQuality)
        assertNull(removedState.liveBpm)
        assertNull(removedState.finalBpm)
        assertEquals(0f, removedState.progressFraction, 0.0001f)
        assertFalse(removedState.isComplete)
    }

    @Test
    fun sampleGapExceedingStalenessLimit_resetsStaleBuffer() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val fps = 30
        val stepMs = 1000L / fps
        val freqHz = 75.0 / 60.0

        var lastTs = 0L
        var activeState = PpgMeasurementState()
        for (frame in 0..(6 * fps)) {
            lastTs = frame * stepMs
            val tSec = lastTs / 1000.0
            val red = 185.0 + 2.5 * sin(2.0 * PI * freqHz * tSec)
            activeState = processor.onFrameSample(timestampMs = lastTs, meanRed = red, meanCr = 165.0)
        }
        assertNotNull(activeState.liveBpm)

        // Jump forward > 1.5s -> stale buffer must be discarded
        val afterGap = processor.onFrameSample(
            timestampMs = lastTs + 2_000L,
            meanRed = 185.0,
            meanCr = 165.0
        )
        assertTrue(afterGap.isFingerPresent)
        assertNull(afterGap.liveBpm)
        assertEquals(0f, afterGap.progressFraction, 0.0001f)
    }

    @Test
    fun weakOrClippedSignal_rejectedBySqiWithPressurePrompt() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val fps = 30
        val stepMs = 1000L / fps

        // Very weak pulse amplitude (finger pressing too hard -> blanching)
        var weakState = PpgMeasurementState()
        for (frame in 0..(6 * fps)) {
            val tMs = frame * stepMs
            val red = 200.0 + 0.02 * sin(2.0 * PI * 1.2 * (tMs / 1000.0))
            weakState = processor.onFrameSample(timestampMs = tMs, meanRed = red, meanCr = 165.0)
        }
        assertTrue(weakState.isFingerPresent)
        assertEquals(PpgSignalQuality.HOLD_STEADY, weakState.signalQuality)
        assertNull(weakState.liveBpm)

        // Saturated red channel (>= 252) -> rejected
        val clippedState = processor.onFrameSample(
            timestampMs = (6 * fps + 1) * stepMs,
            meanRed = 254.0,
            meanCr = 165.0
        )
        assertEquals(PpgSignalQuality.HOLD_STEADY, clippedState.signalQuality)
        assertNull(clippedState.liveBpm)
    }

    @Test
    fun variableFpsTimestampSignal_staysWithinTwoBpmOfGroundTruth() {
        val processor = PpgHeartRateProcessor(targetDurationMs = 16_000L)
        val freqHz = 84.0 / 60.0 // 84 BPM ground truth

        var tNs = 0L
        var latestState = PpgMeasurementState()
        // Simulate jittered frame intervals (24ms..42ms, ~24-41 fps)
        val dtChoicesMs = longArrayOf(24L, 33L, 38L, 29L, 42L, 31L)
        var idx = 0
        while (tNs <= 17_000_000_000L) {
            val tSec = tNs / 1_000_000_000.0
            val red = 195.0 + 4.0 * sin(2.0 * PI * 0.12 * tSec) + 2.5 * sin(2.0 * PI * freqHz * tSec)
            latestState = processor.onFrameSampleNs(timestampNs = tNs, meanRed = red, meanCr = 165.0)
            tNs += dtChoicesMs[idx % dtChoicesMs.size] * 1_000_000L
            idx++
        }

        assertTrue(latestState.isComplete)
        assertNotNull(latestState.finalBpm)
        assertTrue(
            "Expected BPM within +-2 of 84, got ${latestState.finalBpm}",
            latestState.finalBpm!! in 82..86
        )
    }
}
