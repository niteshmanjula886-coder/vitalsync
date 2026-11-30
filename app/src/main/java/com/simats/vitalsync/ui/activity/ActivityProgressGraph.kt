package com.simats.vitalsync.ui.activity

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simats.vitalsync.data.ActivitySessionRecord
import com.simats.vitalsync.ui.theme.CarbonDarkAccent
import com.simats.vitalsync.ui.theme.CarbonDarkBackground
import com.simats.vitalsync.ui.theme.CarbonDarkBorder
import com.simats.vitalsync.ui.theme.CarbonDarkSurface
import com.simats.vitalsync.ui.theme.CarbonDarkSurfaceVariant
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class ProgressTimeRange {
    LAST_7_SESSIONS,
    WEEKLY_TREND
}

data class ProgressPoint(
    val label: String,
    val subLabel: String,
    val rawValue: Float,
    val displayValue: String,
    val unitLabel: String,
    val isHighlighted: Boolean = false
)

private data class Quintuple<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)

/**
 * Parses pace strings formatted as MM'SS", MM'SS" /km, or MM:SS into total decimal minutes.
 * Returns null if the string is blank, uninitialized, or contains placeholder dashes.
 */
fun parsePaceStringToMinutes(paceStr: String?): Float? {
    if (paceStr.isNullOrBlank() || paceStr.contains("--")) return null
    val cleaned = paceStr.replace("/km", "").replace("min", "").trim()
    if (cleaned.contains("'")) {
        val parts = cleaned.replace("\"", "").split("'")
        val mins = parts.getOrNull(0)?.trim()?.toFloatOrNull() ?: return null
        val secs = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: 0f
        return mins + (secs / 60f)
    }
    if (cleaned.contains(":")) {
        val parts = cleaned.split(":")
        val mins = parts.getOrNull(0)?.trim()?.toFloatOrNull() ?: return null
        val secs = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: 0f
        return mins + (secs / 60f)
    }
    val speedKmh = cleaned.replace("km/h", "").trim().toFloatOrNull()
    if (speedKmh != null && speedKmh > 0.5f) {
        return 60f / speedKmh
    }
    return null
}

/**
 * Formats decimal minutes into MM'SS" notation.
 */
fun formatMinutesToPaceString(mins: Float): String {
    if (mins <= 0f || mins > 60f) return "--'--\""
    val totalSecs = (mins * 60f).roundToInt()
    val m = totalSecs / 60
    val s = totalSecs % 60
    return String.format(Locale.US, "%d'%02d\"", m, s)
}

/**
 * Formats distance values with clean dynamic precision (e.g., 0.01 km, 2.45 km, 12.4 km).
 */
fun formatDistanceKmText(km: Float): String {
    return when {
        km <= 0f -> "0.00 km"
        km < 10f -> String.format(Locale.US, "%.2f km", km)
        else -> String.format(Locale.US, "%.1f km", km)
    }
}

/**
 * Clean, dark-themed dedicated line/area trend graph for an individual activity.
 * Supports switching between Last 7 Sessions and Weekly Trend, multiple metrics,
 * sub-kilometer 2-decimal scale precision, non-wrapping header pills, and smooth curves.
 */
@Composable
fun ActivityProgressGraphCard(
    activityType: String, // "Cycling", "Running", or "Walking"
    records: List<ActivitySessionRecord>,
    modifier: Modifier = Modifier,
    title: String? = null
) {
    val isDark = MaterialTheme.colorScheme.background == CarbonDarkBackground
    val accentColor = if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A)
    val lightAccentColor = if (isDark) Color(0xFF34D399) else Color(0xFF10B981)

    // Time Range State (Last 7 Sessions vs Weekly Trend)
    var selectedTimeRange by remember { mutableStateOf(ProgressTimeRange.LAST_7_SESSIONS) }

    // Metric index selection
    var selectedMetricIndex by remember { mutableIntStateOf(0) }

    // Metrics strictly tailored to the activity
    val metricTitles = remember(activityType) {
        when {
            activityType.equals("Cycling", ignoreCase = true) -> listOf("Distance (km)", "Avg Speed (km/h)")
            activityType.equals("Running", ignoreCase = true) -> listOf("Distance (km)", "Avg Pace (min/km)")
            activityType.equals("Walking", ignoreCase = true) -> listOf("Distance (km)", "Steps", "Avg Pace (min/km)")
            else -> listOf("Distance (km)")
        }
    }

    val activeMetricIndex = selectedMetricIndex.coerceIn(0, metricTitles.lastIndex)

    // Strictly filter records by this screen's own activity type to avoid data bleeding
    val filteredRecords = remember(records, activityType) {
        records.filter { it.activityType.equals(activityType, ignoreCase = true) }
    }

    // Formatters
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val dayFormat = remember { SimpleDateFormat("EEE", Locale.US) }
    val shortDateFormat = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val todayDateStr = remember { dateFormat.format(Date()) }

    // Activity Icon
    val activityIcon = when {
        activityType.equals("Cycling", ignoreCase = true) -> Icons.AutoMirrored.Rounded.DirectionsBike
        activityType.equals("Running", ignoreCase = true) -> Icons.AutoMirrored.Rounded.DirectionsRun
        else -> Icons.AutoMirrored.Rounded.DirectionsWalk
    }

    val displayTitle = title ?: "$activityType Progress Trend"

    // Compute plot points
    val plotPoints = remember(filteredRecords, selectedTimeRange, activeMetricIndex, activityType) {
        val points = mutableListOf<ProgressPoint>()

        if (selectedTimeRange == ProgressTimeRange.LAST_7_SESSIONS) {
            val recentSessions = filteredRecords.take(7).reversed()
            recentSessions.forEachIndexed { idx, session ->
                val dateLabel = try {
                    val d = dateFormat.parse(session.dateString)
                    if (d != null) shortDateFormat.format(d) else session.dateString
                } catch (_: Exception) {
                    session.dateString
                }
                val sessionSub = "S${idx + 1}"
                val isToday = (session.dateString == todayDateStr)

                when {
                    activityType.equals("Cycling", ignoreCase = true) -> {
                        if (activeMetricIndex == 0) {
                            points.add(
                                ProgressPoint(
                                    label = dateLabel,
                                    subLabel = sessionSub,
                                    rawValue = session.distanceKm,
                                    displayValue = if (session.distanceKm < 10f) String.format(Locale.US, "%.2f", session.distanceKm) else String.format(Locale.US, "%.1f", session.distanceKm),
                                    unitLabel = "km",
                                    isHighlighted = isToday
                                )
                            )
                        } else {
                            val hours = session.durationSeconds / 3600f
                            val speed = if (hours > 0f && session.distanceKm > 0f) session.distanceKm / hours else 0f
                            points.add(
                                ProgressPoint(
                                    label = dateLabel,
                                    subLabel = sessionSub,
                                    rawValue = speed,
                                    displayValue = if (speed > 0.1f) String.format(Locale.US, "%.1f", speed) else "0.0",
                                    unitLabel = "km/h",
                                    isHighlighted = isToday
                                )
                            )
                        }
                    }
                    activityType.equals("Running", ignoreCase = true) -> {
                        if (activeMetricIndex == 0) {
                            points.add(
                                ProgressPoint(
                                    label = dateLabel,
                                    subLabel = sessionSub,
                                    rawValue = session.distanceKm,
                                    displayValue = if (session.distanceKm < 10f) String.format(Locale.US, "%.2f", session.distanceKm) else String.format(Locale.US, "%.1f", session.distanceKm),
                                    unitLabel = "km",
                                    isHighlighted = isToday
                                )
                            )
                        } else {
                            val paceMins = parsePaceStringToMinutes(session.avgPace)
                                ?: if (session.distanceKm > 0.001f && session.durationSeconds > 0) {
                                    val calcMins = (session.durationSeconds / 60f) / session.distanceKm
                                    calcMins.coerceIn(2.0f, 30.0f)
                                } else 0f
                            points.add(
                                ProgressPoint(
                                    label = dateLabel,
                                    subLabel = sessionSub,
                                    rawValue = paceMins,
                                    displayValue = if (paceMins > 0f) formatMinutesToPaceString(paceMins) else "--'--\"",
                                    unitLabel = "min/km",
                                    isHighlighted = isToday
                                )
                            )
                        }
                    }
                    else -> { // Walking
                        when (activeMetricIndex) {
                            0 -> {
                                points.add(
                                    ProgressPoint(
                                        label = dateLabel,
                                        subLabel = sessionSub,
                                        rawValue = session.distanceKm,
                                        displayValue = if (session.distanceKm < 10f) String.format(Locale.US, "%.2f", session.distanceKm) else String.format(Locale.US, "%.1f", session.distanceKm),
                                        unitLabel = "km",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                            1 -> {
                                points.add(
                                    ProgressPoint(
                                        label = dateLabel,
                                        subLabel = sessionSub,
                                        rawValue = session.steps.toFloat(),
                                        displayValue = String.format(Locale.US, "%,d", session.steps),
                                        unitLabel = "steps",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                            else -> {
                                val paceMins = parsePaceStringToMinutes(session.avgPace)
                                    ?: if (session.distanceKm > 0.001f && session.durationSeconds > 0) {
                                        val calcMins = (session.durationSeconds / 60f) / session.distanceKm
                                        calcMins.coerceIn(2.0f, 30.0f)
                                    } else 0f
                                points.add(
                                    ProgressPoint(
                                        label = dateLabel,
                                        subLabel = sessionSub,
                                        rawValue = paceMins,
                                        displayValue = if (paceMins > 0f) formatMinutesToPaceString(paceMins) else "--'--\"",
                                        unitLabel = "min/km",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Weekly Trend (Past 7 days)
            for (i in 6 downTo 0) {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, -i)
                val dayDate = cal.time
                val dateStr = dateFormat.format(dayDate)
                val dayLabel = dayFormat.format(dayDate)
                val isToday = (dateStr == todayDateStr)

                val daySessions = filteredRecords.filter { it.dateString == dateStr }

                when {
                    activityType.equals("Cycling", ignoreCase = true) -> {
                        if (activeMetricIndex == 0) {
                            val sumDist = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                            points.add(
                                ProgressPoint(
                                    label = dayLabel,
                                    subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                    rawValue = sumDist,
                                    displayValue = if (sumDist > 0.001f) (if (sumDist < 10f) String.format(Locale.US, "%.2f", sumDist) else String.format(Locale.US, "%.1f", sumDist)) else "0.00",
                                    unitLabel = "km",
                                    isHighlighted = isToday
                                )
                            )
                        } else {
                            val totalSecs = daySessions.sumOf { it.durationSeconds }
                            val totalKm = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                            val hours = totalSecs / 3600f
                            val speed = if (hours > 0f && totalKm > 0.01f) totalKm / hours else 0f
                            points.add(
                                ProgressPoint(
                                    label = dayLabel,
                                    subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                    rawValue = speed,
                                    displayValue = if (speed > 0.1f) String.format(Locale.US, "%.1f", speed) else "0.0",
                                    unitLabel = "km/h",
                                    isHighlighted = isToday
                                )
                            )
                        }
                    }
                    activityType.equals("Running", ignoreCase = true) -> {
                        if (activeMetricIndex == 0) {
                            val sumDist = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                            points.add(
                                ProgressPoint(
                                    label = dayLabel,
                                    subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                    rawValue = sumDist,
                                    displayValue = if (sumDist > 0.001f) (if (sumDist < 10f) String.format(Locale.US, "%.2f", sumDist) else String.format(Locale.US, "%.1f", sumDist)) else "0.00",
                                    unitLabel = "km",
                                    isHighlighted = isToday
                                )
                            )
                        } else {
                            val totalSecs = daySessions.sumOf { it.durationSeconds }
                            val totalKm = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                            val avgPaceMins = if (totalKm > 0.001f && totalSecs > 0) {
                                ((totalSecs / 60f) / totalKm).coerceIn(2.0f, 30.0f)
                            } else 0f
                            points.add(
                                ProgressPoint(
                                    label = dayLabel,
                                    subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                    rawValue = avgPaceMins,
                                    displayValue = if (avgPaceMins > 0f) formatMinutesToPaceString(avgPaceMins) else "--'--\"",
                                    unitLabel = "min/km",
                                    isHighlighted = isToday
                                )
                            )
                        }
                    }
                    else -> { // Walking
                        when (activeMetricIndex) {
                            0 -> {
                                val sumDist = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                                points.add(
                                    ProgressPoint(
                                        label = dayLabel,
                                        subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                        rawValue = sumDist,
                                        displayValue = if (sumDist > 0.001f) (if (sumDist < 10f) String.format(Locale.US, "%.2f", sumDist) else String.format(Locale.US, "%.1f", sumDist)) else "0.00",
                                        unitLabel = "km",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                            1 -> {
                                val sumSteps = daySessions.sumOf { it.steps }
                                points.add(
                                    ProgressPoint(
                                        label = dayLabel,
                                        subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                        rawValue = sumSteps.toFloat(),
                                        displayValue = String.format(Locale.US, "%,d", sumSteps),
                                        unitLabel = "steps",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                            else -> {
                                val totalSecs = daySessions.sumOf { it.durationSeconds }
                                val totalKm = daySessions.sumOf { it.distanceKm.toDouble() }.toFloat()
                                val avgPaceMins = if (totalKm > 0.001f && totalSecs > 0) {
                                    ((totalSecs / 60f) / totalKm).coerceIn(2.0f, 30.0f)
                                } else 0f
                                points.add(
                                    ProgressPoint(
                                        label = dayLabel,
                                        subLabel = if (isToday) "Today" else shortDateFormat.format(dayDate),
                                        rawValue = avgPaceMins,
                                        displayValue = if (avgPaceMins > 0f) formatMinutesToPaceString(avgPaceMins) else "--'--\"",
                                        unitLabel = "min/km",
                                        isHighlighted = isToday
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        points
    }

    // Selected point index for interactive inspection
    var selectedPointIndex by remember(plotPoints) {
        mutableIntStateOf(if (plotPoints.isNotEmpty()) plotPoints.lastIndex else 0)
    }

    val selectedPoint = plotPoints.getOrNull(selectedPointIndex)

    // Summary calculations (Peak, Average, Total)
    val validValues = plotPoints.map { it.rawValue }.filter { it > 0.0001f }
    val isPace = (activityType.equals("Running", ignoreCase = true) && activeMetricIndex == 1) ||
                 (activityType.equals("Walking", ignoreCase = true) && activeMetricIndex == 2)
    val isSteps = activityType.equals("Walking", ignoreCase = true) && activeMetricIndex == 1

    val summaryStatText = remember(plotPoints, activeMetricIndex, activityType, validValues) {
        if (validValues.isEmpty()) {
            "No recorded $activityType activity yet"
        } else if (isPace) {
            val bestPace = validValues.minOrNull() ?: 0f
            val avgPace = validValues.average().toFloat()
            "Fastest: ${formatMinutesToPaceString(bestPace)}/km • Avg: ${formatMinutesToPaceString(avgPace)}/km"
        } else if (activityType.equals("Cycling", ignoreCase = true) && activeMetricIndex == 1) {
            val maxSpeed = validValues.maxOrNull() ?: 0f
            val avgSpeed = validValues.average().toFloat()
            "Peak: ${String.format(Locale.US, "%.1f", maxSpeed)} km/h • Avg: ${String.format(Locale.US, "%.1f", avgSpeed)} km/h"
        } else if (isSteps) {
            val totalSteps = validValues.sum().toInt()
            val avgSteps = validValues.average().roundToInt()
            "Total: ${String.format(Locale.US, "%,d", totalSteps)} steps • Avg: ${String.format(Locale.US, "%,d", avgSteps)}"
        } else {
            // Distance
            val totalDist = validValues.sum()
            val bestDist = validValues.maxOrNull() ?: 0f
            "Total: ${formatDistanceKmText(totalDist)} • Best: ${formatDistanceKmText(bestDist)}"
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDark) CarbonDarkSurface else Color(0xFFF8FAFC)
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color(0xFFE2E8F0)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {

            // Header: Title + Subtitle on Left, Range Selector Pills on Right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isDark) Color(0xFF1B382B) else Color(0xFFE8F6F0)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = activityIcon,
                            contentDescription = activityType,
                            modifier = Modifier.size(17.dp),
                            tint = if (isDark) lightAccentColor else VitalTealDark
                        )
                    }

                    Column(modifier = Modifier.padding(end = 6.dp)) {
                        Text(
                            text = displayTitle,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${filteredRecords.size} sessions recorded",
                            fontSize = 11.sp,
                            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                        )
                    }
                }

                // Range Selector Pills: 7 Rides/Runs/Walks vs Weekly
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val firstPillLabel = when {
                        activityType.equals("Cycling", ignoreCase = true) -> "7 Rides"
                        activityType.equals("Running", ignoreCase = true) -> "7 Runs"
                        else -> "7 Walks"
                    }
                    listOf(
                        ProgressTimeRange.LAST_7_SESSIONS to firstPillLabel,
                        ProgressTimeRange.WEEKLY_TREND to "Weekly"
                    ).forEach { (range, titleText) ->
                        val isSelected = (selectedTimeRange == range)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) {
                                        if (isDark) Color(0xFF263339) else Color(0xFFE2E8F0)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) {
                                        if (isDark) Color(0xFF384B53) else Color(0xFFCBD5E1)
                                    } else {
                                        if (isDark) Color(0xFF232D33) else Color(0xFFE2E8F0)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedTimeRange = range }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = titleText,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                color = if (isSelected) {
                                    if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                                } else {
                                    if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Metric Selector Pills Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                metricTitles.forEachIndexed { idx, titleText ->
                    val isSelected = (activeMetricIndex == idx)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) {
                                    if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A)
                                } else {
                                    if (isDark) Color(0xFF161E24) else Color(0xFFF1F5F9)
                                }
                            )
                            .clickable {
                                selectedMetricIndex = idx
                                selectedPointIndex = if (plotPoints.isNotEmpty()) plotPoints.lastIndex else 0
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = titleText,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            color = if (isSelected) Color.White else (if (isDark) CarbonDarkTextSecondary else Color(0xFF475569))
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Interactive Selected Point Inspection Pill
            if (selectedPoint != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDark) Color(0xFF161D22) else Color(0xFFF1F5F9))
                        .border(1.dp, if (isDark) Color(0xFF263339) else Color(0xFFE2E8F0), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isDark) lightAccentColor else VitalTealDark)
                            )
                            Text(
                                text = if (selectedPoint.subLabel.isNotBlank()) "${selectedPoint.subLabel} • ${selectedPoint.label}" else selectedPoint.label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                            )
                        }

                        Text(
                            text = "${selectedPoint.displayValue} ${selectedPoint.unitLabel}",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) lightAccentColor else Color(0xFF0F9F7A)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Smooth Line / Area Chart Area
            if (plotPoints.isEmpty() || (selectedTimeRange == ProgressTimeRange.LAST_7_SESSIONS && filteredRecords.isEmpty())) {
                // Empty State
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) Color(0xFF121619) else Color(0xFFF8FAFC)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                            contentDescription = null,
                            modifier = Modifier.size(34.dp),
                            tint = if (isDark) Color(0xFF334155) else Color(0xFFCBD5E1)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No recorded $activityType sessions yet",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                        )
                        Text(
                            text = "Start a $activityType workout to view your progress trend line.",
                            fontSize = 11.sp,
                            color = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
                        )
                    }
                }
            } else {
                // Dynamic Y-Axis scale calculation with high precision for sub-kilometer distances
                val (minYScale, maxYScale, maxYLabel, midYLabel, minYLabel) = remember(plotPoints, activeMetricIndex, isPace, isSteps) {
                    if (isPace) {
                        val validPaces = plotPoints.map { it.rawValue }.filter { it > 0.1f }
                        if (validPaces.isNotEmpty()) {
                            val maxP = validPaces.maxOrNull() ?: 8f
                            val minP = validPaces.minOrNull() ?: 4f
                            val span = (maxP - minP).coerceAtLeast(1.5f)
                            val minY = (minP - span * 0.25f).coerceAtLeast(0f)
                            val maxY = maxP + span * 0.25f
                            val midY = (maxY + minY) / 2f
                            Quintuple(
                                minY,
                                maxY,
                                formatMinutesToPaceString(maxY),
                                formatMinutesToPaceString(midY),
                                formatMinutesToPaceString(minY)
                            )
                        } else {
                            Quintuple(0f, 10f, "10'00\"", "5'00\"", "0'00\"")
                        }
                    } else if (isSteps) {
                        val validSteps = plotPoints.map { it.rawValue }.filter { it > 0.1f }
                        val maxS = validSteps.maxOrNull() ?: 100f
                        val maxY = if (maxS <= 100f) 500f else (maxS * 1.25f)
                        val midY = maxY / 2f
                        val maxLabel = if (maxY >= 1000) String.format(Locale.US, "%.1fk", maxY / 1000f) else "${maxY.toInt()}"
                        val midLabel = if (midY >= 1000) String.format(Locale.US, "%.1fk", midY / 1000f) else "${midY.toInt()}"
                        Quintuple(0f, maxY, maxLabel, midLabel, "0")
                    } else {
                        // Distance or Speed
                        val validVals = plotPoints.map { it.rawValue }.filter { it > 0.0001f }
                        val maxV = validVals.maxOrNull() ?: 0f

                        val maxY = when {
                            maxV <= 0.0001f -> 0.05f
                            maxV <= 0.015f -> 0.02f
                            maxV <= 0.035f -> 0.05f
                            maxV <= 0.08f -> 0.10f
                            maxV <= 0.15f -> 0.20f
                            maxV <= 0.40f -> 0.50f
                            maxV <= 0.85f -> 1.00f
                            maxV <= 2.0f -> 2.50f
                            maxV <= 5.0f -> (maxV * 1.25f)
                            else -> (maxV * 1.15f)
                        }
                        val midY = maxY / 2f

                        val (topL, midL, botL) = when {
                            maxY <= 2.0f -> Triple(
                                String.format(Locale.US, "%.2f", maxY),
                                String.format(Locale.US, "%.2f", midY),
                                "0.00"
                            )
                            maxY <= 10.0f -> Triple(
                                String.format(Locale.US, "%.1f", maxY),
                                String.format(Locale.US, "%.1f", midY),
                                "0.0"
                            )
                            else -> Triple(
                                String.format(Locale.US, "%.0f", maxY),
                                String.format(Locale.US, "%.0f", midY),
                                "0"
                            )
                        }
                        Quintuple(0f, maxY, topL, midL, botL)
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                    ) {
                        // Y-Axis Scale Labels Column
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(38.dp)
                                .padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = maxYLabel,
                                fontSize = 8.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8),
                                maxLines = 1
                            )
                            Text(
                                text = midYLabel,
                                fontSize = 8.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8),
                                maxLines = 1
                            )
                            Text(
                                text = minYLabel,
                                fontSize = 8.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8),
                                maxLines = 1
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        // Line & Area Trend Canvas
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .pointerInput(plotPoints) {
                                    detectTapGestures { tapOffset ->
                                        val n = plotPoints.size
                                        if (n > 1) {
                                            val hPad = 12.dp.toPx()
                                            val usableW = (size.width - 2 * hPad).coerceAtLeast(1f)
                                            val clampedX = (tapOffset.x - hPad).coerceIn(0f, usableW)
                                            val idx = ((clampedX / usableW) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                                            selectedPointIndex = idx
                                        } else if (n == 1) {
                                            selectedPointIndex = 0
                                        }
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val topY = 12.dp.toPx()
                                val bottomY = h - 12.dp.toPx()
                                val usableH = bottomY - topY
                                val hPad = 12.dp.toPx()
                                val usableW = w - 2 * hPad

                                val gridColor = if (isDark) Color(0x22FFFFFF) else Color(0x18000000)
                                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                                // 1. Horizontal Reference Gridlines
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, topY),
                                    end = Offset(w, topY),
                                    pathEffect = dashEffect,
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, topY + usableH / 2f),
                                    end = Offset(w, topY + usableH / 2f),
                                    pathEffect = dashEffect,
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, bottomY),
                                    end = Offset(w, bottomY),
                                    strokeWidth = 1.dp.toPx()
                                )

                                // 2. Compute Offset coordinates for points
                                val n = plotPoints.size
                                val pointOffsets = mutableListOf<Offset>()
                                val ySpan = (maxYScale - minYScale).coerceAtLeast(0.0001f)

                                for (i in 0 until n) {
                                    val px = if (n == 1) {
                                        w / 2f
                                    } else {
                                        hPad + (i.toFloat() / (n - 1)) * usableW
                                    }
                                    val raw = plotPoints[i].rawValue
                                    val ratio = if (raw > 0.0001f) {
                                        ((raw - minYScale) / ySpan).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    val py = bottomY - (ratio * usableH)
                                    pointOffsets.add(Offset(px, py))
                                }

                                if (pointOffsets.isNotEmpty()) {
                                    if (pointOffsets.size == 1) {
                                        // Cleanly Anchored Single Point State with horizontal reference guide
                                        val singlePt = pointOffsets[0]

                                        // Horizontal reference guide line across canvas at point's value
                                        drawLine(
                                            color = accentColor.copy(alpha = 0.35f),
                                            start = Offset(hPad, singlePt.y),
                                            end = Offset(w - hPad, singlePt.y),
                                            pathEffect = dashEffect,
                                            strokeWidth = 1.dp.toPx()
                                        )

                                        // Vertical drop guide line to bottom baseline
                                        drawLine(
                                            color = accentColor.copy(alpha = 0.25f),
                                            start = Offset(singlePt.x, singlePt.y),
                                            end = Offset(singlePt.x, bottomY),
                                            pathEffect = dashEffect,
                                            strokeWidth = 1.dp.toPx()
                                        )

                                        // Subtle area fill beneath single point
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.22f),
                                                    accentColor.copy(alpha = 0.04f),
                                                    Color.Transparent
                                                ),
                                                startY = singlePt.y,
                                                endY = bottomY
                                            ),
                                            topLeft = Offset(hPad, singlePt.y),
                                            size = Size(usableW, (bottomY - singlePt.y).coerceAtLeast(0f))
                                        )

                                        // Center Glowing Point Dot
                                        drawCircle(
                                            color = accentColor.copy(alpha = 0.25f),
                                            radius = 10.dp.toPx(),
                                            center = singlePt
                                        )
                                        drawCircle(
                                            color = Color.White,
                                            radius = 5.dp.toPx(),
                                            center = singlePt
                                        )
                                        drawCircle(
                                            color = accentColor,
                                            radius = 3.5.dp.toPx(),
                                            center = singlePt
                                        )
                                    } else {
                                        // 3. Smooth Cubic Bézier Curve Path & Area Gradient Fill
                                        val linePath = Path()
                                        val areaPath = Path()

                                        val startPt = pointOffsets.first()
                                        linePath.moveTo(startPt.x, startPt.y)
                                        areaPath.moveTo(startPt.x, bottomY)
                                        areaPath.lineTo(startPt.x, startPt.y)

                                        for (i in 0 until pointOffsets.size - 1) {
                                            val p0 = pointOffsets[i]
                                            val p1 = pointOffsets[i + 1]
                                            val cx = (p0.x + p1.x) / 2f
                                            val c1 = Offset(cx, p0.y)
                                            val c2 = Offset(cx, p1.y)

                                            linePath.cubicTo(c1.x, c1.y, c2.x, c2.y, p1.x, p1.y)
                                            areaPath.cubicTo(c1.x, c1.y, c2.x, c2.y, p1.x, p1.y)
                                        }

                                        val lastPt = pointOffsets.last()
                                        areaPath.lineTo(lastPt.x, bottomY)
                                        areaPath.close()

                                        // Draw Area Translucent Gradient
                                        drawPath(
                                            path = areaPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.38f),
                                                    accentColor.copy(alpha = 0.12f),
                                                    Color.Transparent
                                                ),
                                                startY = topY,
                                                endY = bottomY
                                            )
                                        )

                                        // Draw Smooth Curve Line
                                        drawPath(
                                            path = linePath,
                                            color = accentColor,
                                            style = Stroke(
                                                width = 2.5.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )

                                        // 4. Draw Point Dots
                                        pointOffsets.forEachIndexed { idx, pt ->
                                            val isSelected = (idx == selectedPointIndex)
                                            if (isSelected) {
                                                // Vertical guide indicator for selected point
                                                drawLine(
                                                    color = accentColor.copy(alpha = 0.5f),
                                                    start = Offset(pt.x, topY),
                                                    end = Offset(pt.x, bottomY),
                                                    strokeWidth = 1.dp.toPx(),
                                                    pathEffect = dashEffect
                                                )
                                                drawCircle(
                                                    color = accentColor.copy(alpha = 0.28f),
                                                    radius = 9.dp.toPx(),
                                                    center = pt
                                                )
                                                drawCircle(
                                                    color = Color.White,
                                                    radius = 4.5.dp.toPx(),
                                                    center = pt
                                                )
                                                drawCircle(
                                                    color = accentColor,
                                                    radius = 3.dp.toPx(),
                                                    center = pt
                                                )
                                            } else {
                                                drawCircle(
                                                    color = if (isDark) CarbonDarkSurface else Color.White,
                                                    radius = 4.dp.toPx(),
                                                    center = pt
                                                )
                                                drawCircle(
                                                    color = if (plotPoints[idx].isHighlighted) lightAccentColor else accentColor,
                                                    radius = 2.5.dp.toPx(),
                                                    center = pt
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // X-Axis Labels Row Aligned Beneath the Plot
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 44.dp, end = 12.dp)
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        plotPoints.forEachIndexed { idx, pt ->
                            val isSelected = (idx == selectedPointIndex)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = pt.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) {
                                        if (isDark) lightAccentColor else VitalTealDark
                                    } else {
                                        if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                                    },
                                    maxLines = 1,
                                    textAlign = TextAlign.Center
                                )
                                if (pt.subLabel.isNotBlank()) {
                                    Text(
                                        text = pt.subLabel,
                                        fontSize = 8.sp,
                                        color = if (isSelected) {
                                            if (isDark) lightAccentColor else VitalTealDark
                                        } else {
                                            if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
                                        },
                                        maxLines = 1,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Summary Stats Footer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) Color(0xFF161D22) else Color(0xFFF1F5F9))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = summaryStatText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isDark) lightAccentColor else VitalTealDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
