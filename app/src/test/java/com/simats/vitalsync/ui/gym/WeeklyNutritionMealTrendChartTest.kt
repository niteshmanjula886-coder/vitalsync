package com.simats.vitalsync.ui.gym

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyNutritionMealTrendChartTest {

    @Test
    fun computeWeeklyMealChartCeiling_preventsExtremeSpikesFromSquashingNormalDays() {
        val targetCalories = 2080f
        val valuesWithExtremeSpike = listOf(0f, 0f, 1950f, 0f, 2100f, 0f, 7920f)

        val ceiling = computeWeeklyMealChartCeiling(
            values = valuesWithExtremeSpike,
            targetValue = targetCalories,
            isOverallPercent = false
        )

        val targetLineRatio = targetCalories / ceiling
        val normalDayRatio = 1950f / ceiling
        assertEquals(targetCalories * 1.85f, ceiling, 0.01f)
        assertTrue("Target line should remain above 50% height", targetLineRatio >= 0.50f)
        assertTrue("Normal day bar should remain legible (~50%)", normalDayRatio >= 0.50f)
    }

    @Test
    fun computeWeeklyMealChartCeiling_keepsCleanHeadroomWhenDaysAreNearTarget() {
        val targetProtein = 120f
        val values = listOf(0f, 95f, 110f, 80f, 118f, 0f, 105f)

        val ceiling = computeWeeklyMealChartCeiling(
            values = values,
            targetValue = targetProtein,
            isOverallPercent = false
        )

        assertEquals(targetProtein * 1.45f, ceiling, 0.01f)
        assertEquals(112f, computeWeeklyMealChartCeiling(values, 100f, isOverallPercent = true), 0.01f)
    }

    @Test
    fun extractDayNumberLabel_parsesIsoDatesAndFormattedDatesCleanly() {
        assertEquals("26", extractDayNumberLabel("2026-11-26", "Nov 26"))
        assertEquals("30", extractDayNumberLabel("2026-11-30", "Nov 30"))
        assertEquals("01", extractDayNumberLabel("2026-12-01", "Dec 1"))
        assertEquals("02", extractDayNumberLabel("2026-12-02", "Dec 2"))
        assertEquals("02", extractDayNumberLabel("", "Dec 2"))
    }
}
