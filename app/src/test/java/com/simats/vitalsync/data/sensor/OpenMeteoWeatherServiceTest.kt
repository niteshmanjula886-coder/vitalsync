package com.simats.vitalsync.data.sensor

import com.simats.vitalsync.ui.activity.formatHistoryAirQualitySummary
import com.simats.vitalsync.ui.activity.formatHistoryWeatherSummary
import com.simats.vitalsync.ui.activity.prioritizedWeatherMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenMeteoWeatherServiceTest {

    @Test
    fun wmoCodeToCondition_mapsStandardCodes() {
        assertEquals("Clear", OpenMeteoWeatherService.wmoCodeToCondition(0))
        assertEquals("Partly Cloudy", OpenMeteoWeatherService.wmoCodeToCondition(2))
        assertEquals("Rain", OpenMeteoWeatherService.wmoCodeToCondition(63))
        assertEquals("Thunderstorm", OpenMeteoWeatherService.wmoCodeToCondition(95))
    }

    @Test
    fun parseOpenMeteoResponse_extractsCurrentMetrics() {
        val json = """
            {
              "latitude": 13.08,
              "longitude": 80.27,
              "current": {
                "temperature_2m": 31.4,
                "relative_humidity_2m": 68,
                "apparent_temperature": 35.2,
                "weather_code": 2,
                "wind_speed_10m": 14.8
              }
            }
        """.trimIndent()

        val snap = OpenMeteoWeatherService.parseOpenMeteoResponse(
            responseBody = json,
            lat = 13.0827,
            lon = 80.2707,
            nowMs = 1_000_000L
        )
        assertNotNull(snap)
        assertEquals(31.4, snap!!.temperatureC, 0.01)
        assertEquals(35.2, snap.apparentTemperatureC, 0.01)
        assertEquals(68, snap.humidityPercent)
        assertEquals(14.8, snap.windSpeedKmh, 0.01)
        assertEquals(2, snap.weatherCode)
        assertEquals("Partly Cloudy", snap.conditionLabel)
    }

    @Test
    fun parseOpenMeteoResponse_returnsNullOnMalformedJson() {
        assertNull(OpenMeteoWeatherService.parseOpenMeteoResponse("not json", 13.0, 80.0))
        assertNull(OpenMeteoWeatherService.parseOpenMeteoResponse("{}", 13.0, 80.0))
    }

    @Test
    fun isCacheValid_respectsTtlAndDistance() {
        val now = 2_000_000L
        val snap = ActivityWeatherSnapshot(
            temperatureC = 29.0,
            apparentTemperatureC = 31.0,
            humidityPercent = 60,
            windSpeedKmh = 12.0,
            weatherCode = 1,
            conditionLabel = "Mainly Clear",
            fetchedAtMs = now - 10 * 60 * 1000L,
            latitude = 13.0827,
            longitude = 80.2707
        )

        assertTrue(OpenMeteoWeatherService.isCacheValid(snap, 13.0830, 80.2710, now))
        // Expired after 20 min
        assertFalse(OpenMeteoWeatherService.isCacheValid(snap, 13.0830, 80.2710, now + 15 * 60 * 1000L))
        // Moved far (> 2.5 km)
        assertFalse(OpenMeteoWeatherService.isCacheValid(snap, 13.1500, 80.2707, now))
    }

    @Test
    fun activitySpecificWeatherFormatting_prioritizesPerMode() {
        val snap = ActivityWeatherSnapshot(
            temperatureC = 28.4,
            apparentTemperatureC = 31.6,
            humidityPercent = 74,
            windSpeedKmh = 18.2,
            weatherCode = 2,
            conditionLabel = "Partly Cloudy",
            fetchedAtMs = 1_000_000L,
            latitude = 13.0827,
            longitude = 80.2707
        )

        val cycling = prioritizedWeatherMetrics("Cycling", snap)
        assertEquals(listOf("Wind", "Temp", "Feels Like"), cycling.map { it.label })
        assertEquals("18.2 km/h", cycling[0].value)

        val running = prioritizedWeatherMetrics("Running", snap)
        assertEquals(listOf("Feels Like", "Humidity", "Sky"), running.map { it.label })
        assertEquals("74%", running[1].value)

        val walking = prioritizedWeatherMetrics("Walking", snap)
        assertEquals(listOf("Condition", "Temp", "Wind"), walking.map { it.label })
        assertEquals("Partly Cloudy", walking[0].value)

        assertTrue(formatHistoryWeatherSummary("Cycling", snap).startsWith("Wind 18 km/h"))
        assertTrue(formatHistoryWeatherSummary("Running", snap).startsWith("Feels 32°C · 74% RH"))
        assertTrue(formatHistoryWeatherSummary("Walking", snap).startsWith("Partly Cloudy · 28°C"))
    }

    @Test
    fun parseOpenMeteoAirQualityResponse_extractsAqiAndPm25() {
        val json = """
            {
              "latitude": 13.08,
              "longitude": 80.27,
              "current": {
                "us_aqi": 64,
                "pm2_5": 17.8
              }
            }
        """.trimIndent()

        val aq = OpenMeteoWeatherService.parseOpenMeteoAirQualityResponse(
            responseBody = json,
            lat = 13.0827,
            lon = 80.2707,
            nowMs = 3_000_000L
        )
        assertNotNull(aq)
        assertEquals(64, aq!!.usAqi)
        assertEquals(17.8, aq.pm25, 0.01)
        assertEquals("Moderate", aq.categoryLabel)
        assertTrue(OpenMeteoWeatherService.isAirQualityCacheValid(aq, 13.0830, 80.2710, 3_000_000L + 5 * 60 * 1000L))
        assertFalse(OpenMeteoWeatherService.isAirQualityCacheValid(aq, 13.0830, 80.2710, 3_000_000L + 25 * 60 * 1000L))
        assertEquals("Good", OpenMeteoWeatherService.aqiCategoryLabel(42))
        assertEquals("Sensitive", OpenMeteoWeatherService.aqiCategoryLabel(120))
        assertTrue(formatHistoryAirQualitySummary("Running", aq).contains("AQI 64 (Moderate)"))
        assertTrue(formatHistoryAirQualitySummary("Walking", aq).contains("PM2.5 17.8"))
    }
}
