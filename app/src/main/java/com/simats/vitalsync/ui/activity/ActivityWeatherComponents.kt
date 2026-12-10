package com.simats.vitalsync.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import com.simats.vitalsync.data.sensor.ActivityAirQualitySnapshot
import com.simats.vitalsync.data.sensor.ActivityWeatherSnapshot
import com.simats.vitalsync.data.sensor.OpenMeteoWeatherService
import com.simats.vitalsync.ui.theme.CarbonDarkBorder
import com.simats.vitalsync.ui.theme.CarbonDarkSurface
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.util.Locale
import kotlin.math.roundToInt

data class WeatherMetricDisplay(
    val label: String,
    val value: String,
    val icon: ImageVector
)

/**
 * Formats prioritized weather metrics per outdoor activity:
 * - Cycling: Wind speed, Temperature, Feels-like
 * - Running: Feels-like, Humidity, Condition
 * - Walking: Condition, Temperature, Wind speed
 */
fun prioritizedWeatherMetrics(
    activityMode: String,
    weather: ActivityWeatherSnapshot
): List<WeatherMetricDisplay> {
    val tempStr = "${weather.temperatureC.roundToInt()}°C"
    val feelsStr = "${weather.apparentTemperatureC.roundToInt()}°C"
    val windStr = String.format(Locale.US, "%.1f km/h", weather.windSpeedKmh)
    val humidityStr = "${weather.humidityPercent}%"
    val condIcon = weatherConditionIcon(weather.weatherCode)

    return when (activityMode.lowercase(Locale.US)) {
        "cycling" -> listOf(
            WeatherMetricDisplay("Wind", windStr, Icons.Rounded.Air),
            WeatherMetricDisplay("Temp", tempStr, Icons.Rounded.Thermostat),
            WeatherMetricDisplay("Feels Like", feelsStr, condIcon)
        )
        "running" -> listOf(
            WeatherMetricDisplay("Feels Like", feelsStr, Icons.Rounded.Thermostat),
            WeatherMetricDisplay("Humidity", humidityStr, Icons.Rounded.WaterDrop),
            WeatherMetricDisplay("Sky", weather.conditionLabel, condIcon)
        )
        else -> listOf(
            WeatherMetricDisplay("Condition", weather.conditionLabel, condIcon),
            WeatherMetricDisplay("Temp", tempStr, Icons.Rounded.Thermostat),
            WeatherMetricDisplay("Wind", windStr, Icons.Rounded.Air)
        )
    }
}

fun formatHistoryWeatherSummary(
    activityType: String,
    weather: ActivityWeatherSnapshot
): String {
    val tempStr = "${weather.temperatureC.roundToInt()}°C"
    val feelsStr = "${weather.apparentTemperatureC.roundToInt()}°C"
    val windStr = "${weather.windSpeedKmh.roundToInt()} km/h"
    return when (activityType.lowercase(Locale.US)) {
        "cycling" -> "Wind $windStr · $tempStr (Feels $feelsStr)"
        "running" -> "Feels $feelsStr · ${weather.humidityPercent}% RH · ${weather.conditionLabel}"
        else -> "${weather.conditionLabel} · $tempStr · Wind $windStr"
    }
}

fun formatHistoryAirQualitySummary(
    activityType: String,
    airQuality: ActivityAirQualitySnapshot
): String {
    val pm25Str = String.format(Locale.US, "%.1f µg/m³", airQuality.pm25)
    return when (activityType.lowercase(Locale.US)) {
        "running", "cycling" -> "AQI ${airQuality.usAqi} (${airQuality.categoryLabel}) · PM2.5 $pm25Str"
        else -> "AQI ${airQuality.usAqi} · ${airQuality.categoryLabel} · PM2.5 ${String.format(Locale.US, "%.1f", airQuality.pm25)}"
    }
}

fun aqiStatusColor(usAqi: Int, isDark: Boolean): Color = when {
    usAqi <= 50 -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    usAqi <= 100 -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    usAqi <= 150 -> if (isDark) Color(0xFFFB923C) else Color(0xFFEA580C)
    else -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
}

fun weatherConditionIcon(weatherCode: Int): ImageVector = when (weatherCode) {
    0, 1 -> Icons.Rounded.WbSunny
    2, 3, 45, 48 -> Icons.Rounded.Cloud
    51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> Icons.Rounded.WaterDrop
    71, 73, 75, 77, 85, 86 -> Icons.Rounded.AcUnit
    95, 96, 99 -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.Cloud
}

/**
 * Remembers and lazily refreshes outdoor weather for the active GPS coordinates (or last cached coordinates).
 * Respects OpenMeteoWeatherService's 20-minute TTL and 2.5km proximity cache so route movement never spams requests.
 */
@Composable
fun rememberActivityWeather(
    context: Context,
    latitude: Double?,
    longitude: Double?
): Pair<ActivityWeatherSnapshot?, Boolean> {
    var weather by remember { mutableStateOf(OpenMeteoWeatherService.getCachedWeather(context)) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(latitude, longitude) {
        val targetLat = latitude ?: weather?.latitude
        val targetLon = longitude ?: weather?.longitude
        if (targetLat != null && targetLon != null) {
            val current = weather
            if (current == null || !OpenMeteoWeatherService.isCacheValid(current, targetLat, targetLon)) {
                isLoading = true
                val fetched = OpenMeteoWeatherService.fetchCurrentWeather(context, targetLat, targetLon)
                if (fetched != null) {
                    weather = fetched
                }
                isLoading = false
            }
        }
    }

    return weather to isLoading
}

/**
 * Remembers and lazily refreshes outdoor air quality (AQI + PM2.5) for the active GPS coordinates.
 */
@Composable
fun rememberActivityAirQuality(
    context: Context,
    latitude: Double?,
    longitude: Double?
): Pair<ActivityAirQualitySnapshot?, Boolean> {
    var airQuality by remember { mutableStateOf(OpenMeteoWeatherService.getCachedAirQuality(context)) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(latitude, longitude) {
        val targetLat = latitude ?: airQuality?.latitude
        val targetLon = longitude ?: airQuality?.longitude
        if (targetLat != null && targetLon != null) {
            val current = airQuality
            if (current == null || !OpenMeteoWeatherService.isAirQualityCacheValid(current, targetLat, targetLon)) {
                isLoading = true
                val fetched = OpenMeteoWeatherService.fetchCurrentAirQuality(context, targetLat, targetLon)
                if (fetched != null) {
                    airQuality = fetched
                }
                isLoading = false
            }
        }
    }

    return airQuality to isLoading
}

/**
 * Compact, theme-aware weather card for Cycling, Running, and Walking live tracking screens.
 * Degrades cleanly to "--" when offline without blocking tracking or map rendering.
 */
@Composable
fun ActivityWeatherBanner(
    activityMode: String,
    weather: ActivityWeatherSnapshot?,
    isLoading: Boolean,
    isDark: Boolean,
    airQuality: ActivityAirQualitySnapshot? = null,
    isAirQualityLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isDark) CarbonDarkSurface else Color(0xFFF8FAFC)
    val borderColor = if (isDark) CarbonDarkBorder else Color(0xFFE2E8F0)
    val primaryText = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
    val secondaryText = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
    val accentTint = if (isDark) Color(0xFF34D399) else VitalTealDark
    val pillBg = if (isDark) Color(0xFF1B242E) else Color(0xFFEFF6FF)
    val innerTileBg = if (isDark) Color(0xFF151C24) else Color.White
    val isHighIntensityOutdoor = activityMode.equals("Running", ignoreCase = true) ||
        activityMode.equals("Cycling", ignoreCase = true)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (weather == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Cloud,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = secondaryText
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Outdoor Weather",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText
                        )
                    }
                    Text(
                        text = if (isLoading) "Updating..." else "--",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = secondaryText
                    )
                }
            } else {
                val metrics = prioritizedWeatherMetrics(activityMode, weather)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = weatherConditionIcon(weather.weatherCode),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = accentTint
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${activityMode.replaceFirstChar { it.uppercase() }} Weather",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = secondaryText
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(pillBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = weather.conditionLabel,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accentTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    metrics.forEach { metric ->
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(innerTileBg)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = metric.icon,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = VitalPrimaryMint
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Column {
                                Text(
                                    text = metric.label,
                                    fontSize = 9.5.sp,
                                    color = secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = metric.value,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Compact Air Quality (AQI & PM2.5) Pill Strip
            if (airQuality == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(innerTileBg)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Grain,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = secondaryText
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Air Quality (AQI / PM2.5)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = secondaryText
                        )
                    }
                    Text(
                        text = if (isAirQualityLoading) "Updating..." else "--",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = secondaryText
                    )
                }
            } else {
                val statusColor = aqiStatusColor(airQuality.usAqi, isDark)
                if (isHighIntensityOutdoor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(innerTileBg)
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = "US AQI",
                                    fontSize = 9.5.sp,
                                    color = secondaryText
                                )
                                Text(
                                    text = "${airQuality.usAqi} · ${airQuality.categoryLabel}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(innerTileBg)
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Grain,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = statusColor
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = "PM2.5",
                                    fontSize = 9.5.sp,
                                    color = secondaryText
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f µg/m³", airQuality.pm25),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(innerTileBg)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "AQI ${airQuality.usAqi} (${airQuality.categoryLabel})",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText
                            )
                        }
                        Text(
                            text = "PM2.5 ${String.format(Locale.US, "%.1f µg/m³", airQuality.pm25)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = secondaryText
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActivityAirQualityInlineChip(
    activityType: String,
    airQuality: ActivityAirQualitySnapshot,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val statusColor = aqiStatusColor(airQuality.usAqi, isDark)
    val secondaryText = if (isDark) CarbonDarkTextSecondary else Color(0xFF475569)
    val chipBg = if (isDark) Color(0xFF18222C) else Color(0xFFF1F5F9)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(chipBg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(statusColor)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = formatHistoryAirQualitySummary(activityType, airQuality),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ActivityWeatherInlineChip(
    activityType: String,
    weather: ActivityWeatherSnapshot,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val accentTint = if (isDark) Color(0xFF34D399) else VitalTealDark
    val secondaryText = if (isDark) CarbonDarkTextSecondary else Color(0xFF475569)
    val chipBg = if (isDark) Color(0xFF18222C) else Color(0xFFF1F5F9)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(chipBg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = weatherConditionIcon(weather.weatherCode),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = accentTint
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = formatHistoryWeatherSummary(activityType, weather),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
