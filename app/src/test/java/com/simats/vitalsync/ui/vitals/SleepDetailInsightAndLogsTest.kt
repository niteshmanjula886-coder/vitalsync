package com.simats.vitalsync.ui.vitals

import com.simats.vitalsync.data.model.vitals.SleepLogEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepDetailInsightAndLogsTest {

    @Test
    fun shortPoorSessionNeverClaimsToMatchEightHourTargetWell() {
        val insight = buildSleepAiInsight(
            durationMinutes = 1, // 0h 1m
            targetMinutes = 480,
            sleepScore = 40,
            qualityLabel = "Poor",
            snoringCount = 1,
            dreamTalkCount = 0,
            coughingCount = 2
        )

        assertTrue(insight.contains("0h 1m"))
        assertTrue(insight.contains("Score 40, Poor"))
        assertTrue(insight.contains("7h 59m sleep deficit"))
        assertTrue(insight.contains("2 coughs"))
        assertTrue(insight.contains("1 snoring event"))
        assertFalse(insight.contains("matches your 8h daily recovery target well"))
    }

    @Test
    fun fairAndOptimalAndExcellentSessionsReflectExactDurationAndTier() {
        val fair = buildSleepAiInsight(durationMinutes = 390, targetMinutes = 480, sleepScore = 67, qualityLabel = "Fair")
        assertTrue(fair.contains("6h 30m"))
        assertTrue(fair.contains("Score 67, Fair"))
        assertTrue(fair.contains("1h 30m short"))

        val optimal = buildSleepAiInsight(durationMinutes = 485, targetMinutes = 480, sleepScore = 86, qualityLabel = "Optimal")
        assertTrue(optimal.contains("8h 5m"))
        assertTrue(optimal.contains("Score 86, Optimal"))
        assertTrue(optimal.contains("met your sleep target"))

        val excellent = buildSleepAiInsight(durationMinutes = 540, targetMinutes = 480, sleepScore = 96, qualityLabel = "Excellent")
        assertTrue(excellent.contains("9h 0m"))
        assertTrue(excellent.contains("Score 96, Excellent"))
    }

    @Test
    fun mergeSleepHistoryOrdersNewestFirstAndPrefersLocalPersistedRecord() {
        val local = listOf(
            SleepLogEntryDto(date = "2026-12-01", durationMinutes = 1, sleepScore = 40, quality = "Poor"),
            SleepLogEntryDto(date = "2026-11-29", durationMinutes = 450, sleepScore = 80, quality = "Optimal")
        )
        val remote = listOf(
            SleepLogEntryDto(date = "2026-11-30", durationMinutes = 380, sleepScore = 65, quality = "Fair"),
            SleepLogEntryDto(date = "2026-12-01", durationMinutes = 480, sleepScore = 85, quality = "Optimal"),
            SleepLogEntryDto(date = "2026-11-28", durationMinutes = 0, sleepScore = 0, quality = "No Log")
        )

        val merged = mergeSleepHistory(localEntries = local, remoteEntries = remote, fallbackDate = "2026-12-01")

        assertEquals(3, merged.size)
        assertEquals("2026-12-01", merged[0].date)
        assertEquals(1, merged[0].durationMinutes)
        assertEquals("Poor", merged[0].quality)
        assertEquals("2026-11-30", merged[1].date)
        assertEquals("2026-11-29", merged[2].date)
    }

    @Test
    fun stageBreakdownSumsExactMinutesIncludingOneMinuteSession() {
        val oneMin = computeSleepStageBreakdown(durationMinutes = 1, disruptionCount = 0)
        assertEquals(1, oneMin.deepMinutes + oneMin.remMinutes + oneMin.lightMinutes + oneMin.awakeMinutes)

        val fullNight = computeSleepStageBreakdown(durationMinutes = 480, disruptionCount = 2)
        assertEquals(480, fullNight.deepMinutes + fullNight.remMinutes + fullNight.lightMinutes + fullNight.awakeMinutes)
        assertTrue(fullNight.deepMinutes > 0 && fullNight.remMinutes > 0 && fullNight.lightMinutes > 0 && fullNight.awakeMinutes > 0)
    }
}
