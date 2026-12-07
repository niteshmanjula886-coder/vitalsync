package com.simats.vitalsync.ui.gym

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simats.vitalsync.data.model.gym.WeeklyNutritionTrendDayDto
import com.simats.vitalsync.ui.gym.viewmodel.GymViewModel
import com.simats.vitalsync.ui.gym.viewmodel.NutritionTrendMetric
import com.simats.vitalsync.ui.theme.CarbonDarkBackground
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.sin

private val TrendEmeraldLight = Color(0xFF10B981)
private val TrendEmeraldDeep = Color(0xFF065F46)
private val TrendCyanAccent = Color(0xFF06B6D4)
private val TrendPurpleLight = Color(0xFFA855F7)
private val TrendPurplePeak = Color(0xFF7C3AED)
private val TrendPurpleDeep = Color(0xFF4C1D95)

/**
 * 7-Day Weekly Nutrition Meal Trend vs. Target Section.
 * Includes:
 * 1. Selected-Day Circular Goal Stat Ring (Template 1)
 * 2. Hybrid Weekly Meal Trends Chart with rounded gradient bars + smooth Bezier curve & glowing nodes + dashed target line (Template 2)
 * 3. Synchronized 7-day circular percentage rings row above day/date selectors (Template 3)
 */
@Composable
fun WeeklyNutritionMealTrendSection(
    viewModel: GymViewModel,
    userId: Int?,
    userEmail: String?,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val trendData = uiState.weeklyNutritionTrend
    val selectedMetric = uiState.selectedWeeklyNutritionMetric
    val isDark = MaterialTheme.colorScheme.background == CarbonDarkBackground

    // Dynamic targets from user's active settings
    val activeCalTarget = uiState.activeCaloriesTarget.coerceAtLeast(1)
    val activeProtTarget = uiState.activeProteinTargetG.coerceAtLeast(1f)
    val activeCarbTarget = uiState.activeCarbsTargetG.coerceAtLeast(1f)
    val activeFatTarget = uiState.activeFatsTargetG.coerceAtLeast(1f)

    // Build 7-day calendar window (defaults to past 7 days ending today if empty)
    val calendarDays = remember(trendData, uiState.todayNutrition, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget) {
        if (!trendData?.days.isNullOrEmpty()) {
            trendData!!.days
        } else {
            val list = mutableListOf<WeeklyNutritionTrendDayDto>()
            val cal = Calendar.getInstance()
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)

            for (i in 6 downTo 0) {
                val dayCal = Calendar.getInstance()
                dayCal.add(Calendar.DAY_OF_YEAR, -i)
                val dStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dayCal.time)
                val dayName = SimpleDateFormat("EEE", Locale.US).format(dayCal.time)
                val dateFmt = SimpleDateFormat("MMM d", Locale.US).format(dayCal.time)
                val isToday = (dStr == todayStr)

                val todayNut = if (isToday) uiState.todayNutrition else null
                val calVal = todayNut?.totalCalories ?: 0
                val protVal = todayNut?.totalProtein ?: 0f
                val carbVal = todayNut?.totalCarbs ?: 0f
                val fatVal = todayNut?.totalFats ?: 0f
                val count = todayNut?.meals?.size ?: 0

                val status = if (calVal <= 0) "No logs"
                else if (kotlin.math.abs(calVal - activeCalTarget) <= (activeCalTarget * 0.12f)) "On Target"
                else if (calVal < activeCalTarget) "Under Target"
                else "Over Target"

                list.add(
                    WeeklyNutritionTrendDayDto(
                        date = dStr,
                        dayOfWeek = dayName,
                        dayShort = dayName,
                        dateFormatted = dateFmt,
                        isToday = isToday,
                        calories = calVal,
                        targetCalories = activeCalTarget,
                        proteinG = protVal,
                        targetProteinG = activeProtTarget,
                        carbsG = carbVal,
                        targetCarbsG = activeCarbTarget,
                        fatsG = fatVal,
                        targetFatsG = activeFatTarget,
                        mealsCount = count,
                        status = status
                    )
                )
            }
            list
        }
    }

    // Determine currently selected day
    val selectedDay = remember(calendarDays, uiState.selectedWeeklyTrendDate) {
        calendarDays.find { it.date == uiState.selectedWeeklyTrendDate }
            ?: calendarDays.find { it.isToday }
            ?: calendarDays.lastOrNull()
            ?: WeeklyNutritionTrendDayDto()
    }

    // Active metric target and values
    val currentTarget = when (selectedMetric) {
        NutritionTrendMetric.CALORIES -> activeCalTarget.toFloat()
        NutritionTrendMetric.PROTEIN -> activeProtTarget
        NutritionTrendMetric.CARBS -> activeCarbTarget
        NutritionTrendMetric.FATS -> activeFatTarget
        NutritionTrendMetric.OVERALL -> 100f
    }

    val dayMetricValues = remember(calendarDays, selectedMetric, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget) {
        calendarDays.map { day ->
            metricValueForDay(day, selectedMetric, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
        }
    }

    // Peak positive day receives the purple spotlight highlight matching Template 2
    val peakDayIndex = remember(dayMetricValues) {
        val maxVal = dayMetricValues.maxOrNull() ?: 0f
        if (maxVal > 0f) dayMetricValues.indexOfFirst { it == maxVal } else -1
    }

    // Calculate sensible Y-axis scale so extreme spike days never squash normal target days
    val maxChartValue = remember(dayMetricValues, selectedMetric, currentTarget) {
        computeWeeklyMealChartCeiling(
            values = dayMetricValues,
            targetValue = currentTarget,
            isOverallPercent = (selectedMetric == NutritionTrendMetric.OVERALL)
        )
    }

    // Weekly calculations
    val loggedDaysCount = remember(calendarDays) { calendarDays.count { it.calories > 0 } }
    val onTargetDaysCount = remember(calendarDays, dayMetricValues, selectedMetric, currentTarget) {
        dayMetricValues.count { v ->
            if (v <= 0f) false
            else if (selectedMetric == NutritionTrendMetric.OVERALL) v >= 80f
            else kotlin.math.abs(v - currentTarget) <= (currentTarget * 0.15f) ||
                (selectedMetric == NutritionTrendMetric.PROTEIN && v >= currentTarget * 0.9f)
        }
    }
    val adherencePercent = if (calendarDays.isNotEmpty()) ((onTargetDaysCount.toFloat() / calendarDays.size.toFloat()) * 100).toInt() else 0

    val weeklyTotalForMetric = remember(dayMetricValues) {
        dayMetricValues.sumOf { it.toDouble() }.toFloat()
    }
    val weeklyAvgForMetric = if (loggedDaysCount > 0) weeklyTotalForMetric / loggedDaysCount else 0f

    val selectedVal = metricValueForDay(selectedDay, selectedMetric, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
    val dayPct = if (currentTarget > 0f) ((selectedVal / currentTarget) * 100f).toInt().coerceAtLeast(0) else 0
    val numberFmt = remember { NumberFormat.getNumberInstance(Locale.US) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // =====================================================================
        // TEMPLATE 1: Circular Stat Ring + Selected Day Summary Header Card
        // =====================================================================
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DailyGoalCircularRing(
                    currentValue = selectedVal,
                    targetValue = currentTarget,
                    isDark = isDark,
                    metric = selectedMetric,
                    modifier = Modifier.size(110.dp)
                )

                Spacer(modifier = Modifier.width(18.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val primaryReadout = when (selectedMetric) {
                        NutritionTrendMetric.CALORIES ->
                            "${numberFmt.format(selectedDay.calories)} / ${numberFmt.format(activeCalTarget)} kcal"
                        NutritionTrendMetric.PROTEIN ->
                            "${numberFmt.format(selectedDay.proteinG.toInt())} / ${numberFmt.format(activeProtTarget.toInt())}g protein"
                        NutritionTrendMetric.CARBS ->
                            "${numberFmt.format(selectedDay.carbsG.toInt())} / ${numberFmt.format(activeCarbTarget.toInt())}g carbs"
                        NutritionTrendMetric.FATS ->
                            "${numberFmt.format(selectedDay.fatsG.toInt())} / ${numberFmt.format(activeFatTarget.toInt())}g fats"
                        NutritionTrendMetric.OVERALL ->
                            "${selectedVal.toInt()}% / 100% score"
                    }

                    Text(
                        text = primaryReadout,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${selectedDay.dayOfWeek}, ${selectedDay.dateFormatted}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )

                        if (selectedDay.isToday) {
                            Text(
                                text = "•",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(TrendEmeraldLight.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "TODAY",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TrendEmeraldLight,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Text(
                        text = if (selectedDay.mealsCount > 0) {
                            val mealWord = if (selectedDay.mealsCount == 1) "meal" else "meals"
                            "${selectedDay.mealsCount} $mealWord logged • P ${selectedDay.proteinG.toInt()}g · C ${selectedDay.carbsG.toInt()}g · F ${selectedDay.fatsG.toInt()}g"
                        } else {
                            "No meals logged on ${selectedDay.dateFormatted}"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // =====================================================================
        // TEMPLATE 2 & 3: Weekly Meal Trends Hybrid Chart + Day Rings Card
        // =====================================================================
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp, start = 18.dp, end = 18.dp, bottom = 18.dp)
            ) {
                // -------------------------------------------------------------
                // 1. Header: Title, Subtitle & Adherence Pill
                // -------------------------------------------------------------
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = TrendEmeraldLight
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Weekly Meal Trends",
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "7-Day logged intake vs. nutrition goals",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (adherencePercent >= 60) {
                                    TrendEmeraldLight.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = if (adherencePercent >= 60) {
                                    TrendEmeraldLight.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "7 Days • $adherencePercent%",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (adherencePercent >= 60) TrendEmeraldLight else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // -------------------------------------------------------------
                // 2. Metric Selector Tabs (Calories, Protein, Carbs, Fats, Overall)
                // -------------------------------------------------------------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    NutritionTrendMetric.values().forEach { metric ->
                        val isSelected = (metric == selectedMetric)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) VitalTealDark else Color.Transparent)
                                .clickable { viewModel.selectNutritionTrendMetric(metric) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                val metricIcon = when (metric) {
                                    NutritionTrendMetric.CALORIES -> Icons.Rounded.LocalFireDepartment
                                    NutritionTrendMetric.PROTEIN -> Icons.Rounded.FitnessCenter
                                    NutritionTrendMetric.CARBS -> Icons.Rounded.BakeryDining
                                    NutritionTrendMetric.FATS -> Icons.Rounded.Opacity
                                    NutritionTrendMetric.OVERALL -> Icons.Rounded.PieChart
                                }
                                Icon(
                                    imageVector = metricIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = metric.label,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // -------------------------------------------------------------
                // 3. Weekly Average vs Daily Target Header (Template 2 layout)
                // -------------------------------------------------------------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (selectedMetric) {
                                NutritionTrendMetric.CALORIES -> "${numberFmt.format(weeklyAvgForMetric.toInt())} kcal"
                                NutritionTrendMetric.OVERALL -> "${weeklyAvgForMetric.toInt()}%"
                                else -> "${String.format(Locale.US, "%.1f", weeklyAvgForMetric)}g"
                            },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = TrendEmeraldLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Weekly Average",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .width(1.dp)
                            .fillMaxHeight(0.78f)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (selectedMetric) {
                                NutritionTrendMetric.CALORIES -> "${numberFmt.format(currentTarget.toInt())} kcal"
                                NutritionTrendMetric.OVERALL -> "100% Goal"
                                else -> "${numberFmt.format(currentTarget.toInt())}g"
                            },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Daily Target",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // -------------------------------------------------------------
                // 4. Hybrid Chart: Rounded Vertical Bars + Bezier Line + Glowing Nodes + Dashed Target Line
                // -------------------------------------------------------------
                val targetLineRatio = if (maxChartValue > 0f) {
                    (currentTarget / maxChartValue).coerceIn(0.12f, 0.90f)
                } else {
                    0.7f
                }

                val animatedRatios = calendarDays.mapIndexed { idx, day ->
                    val rawVal = dayMetricValues.getOrElse(idx) { 0f }
                    val targetRatio = if (rawVal > 0f && maxChartValue > 0f) {
                        (rawVal / maxChartValue).coerceIn(0.08f, 1f)
                    } else {
                        0f
                    }
                    val animRatio by animateFloatAsState(
                        targetValue = targetRatio,
                        animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing),
                        label = "hybridBar_$idx"
                    )
                    animRatio
                }

                val outlineColor = MaterialTheme.colorScheme.outlineVariant
                val emptySlotColor = if (isDark) Color(0xFF262938) else outlineColor.copy(alpha = 0.45f)
                val targetLineColor = if (isDark) Color(0xFF94A3B8).copy(alpha = 0.52f) else VitalPrimaryMint.copy(alpha = 0.65f)

                val barPlotHeight = 178.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barPlotHeight)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val count = calendarDays.size.coerceAtLeast(1)
                        val gapPx = 8.dp.toPx()
                        val colWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(8f)
                        val barWidth = (colWidth * 0.62f).coerceAtLeast(10f)
                        val cornerPx = 9.dp.toPx()
                        val baselineY = size.height - 2.dp.toPx()

                        // Dashed Target Threshold Line
                        val targetY = (baselineY * (1f - targetLineRatio)).coerceIn(8.dp.toPx(), baselineY - 8.dp.toPx())
                        drawLine(
                            color = targetLineColor,
                            start = Offset(0f, targetY),
                            end = Offset(size.width, targetY),
                            strokeWidth = 1.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )

                        // Subtle baseline
                        drawLine(
                            color = outlineColor.copy(alpha = 0.7f),
                            start = Offset(0f, baselineY),
                            end = Offset(size.width, baselineY),
                            strokeWidth = 1.dp.toPx()
                        )

                        val linePoints = ArrayList<Offset>(count)

                        for (i in 0 until count) {
                            val ratio = animatedRatios.getOrElse(i) { 0f }
                            val rawVal = dayMetricValues.getOrElse(i) { 0f }
                            val colCenterX = i * (colWidth + gapPx) + (colWidth / 2f)
                            val barLeft = colCenterX - (barWidth / 2f)
                            val isSelected = calendarDays.getOrNull(i)?.date == selectedDay.date
                            val isPeak = (i == peakDayIndex && rawVal > 0f)

                            if (ratio <= 0.01f) {
                                // Subtle baseline cap for zero-intake days
                                val capH = 4.dp.toPx()
                                drawRoundRect(
                                    color = emptySlotColor,
                                    topLeft = Offset(barLeft, baselineY - capH),
                                    size = Size(barWidth, capH),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                                linePoints.add(Offset(colCenterX, baselineY - capH))
                            } else {
                                val barHeight = (baselineY - 6.dp.toPx()) * ratio
                                val barTop = (baselineY - barHeight).coerceAtLeast(4.dp.toPx())

                                val barBrush = if (isPeak) {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            TrendPurpleLight,
                                            TrendPurplePeak,
                                            TrendPurpleDeep.copy(alpha = if (isDark) 0.55f else 0.78f)
                                        ),
                                        startY = barTop,
                                        endY = baselineY
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            TrendEmeraldLight,
                                            VitalPrimaryMint,
                                            TrendEmeraldDeep.copy(alpha = if (isDark) 0.48f else 0.72f)
                                        ),
                                        startY = barTop,
                                        endY = baselineY
                                    )
                                }

                                if (isPeak || isSelected) {
                                    // Soft glow behind peak or selected bar
                                    drawRoundRect(
                                        color = (if (isPeak) TrendPurpleLight else TrendEmeraldLight).copy(alpha = 0.16f),
                                        topLeft = Offset(barLeft - 2.dp.toPx(), (barTop - 2.dp.toPx()).coerceAtLeast(0f)),
                                        size = Size(barWidth + 4.dp.toPx(), (baselineY - barTop) + 2.dp.toPx()),
                                        cornerRadius = CornerRadius(cornerPx + 2.dp.toPx(), cornerPx + 2.dp.toPx())
                                    )
                                }

                                drawRoundRect(
                                    brush = barBrush,
                                    topLeft = Offset(barLeft, barTop),
                                    size = Size(barWidth, baselineY - barTop),
                                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                                )

                                linePoints.add(Offset(colCenterX, barTop))
                            }
                        }

                        // Overlaid Smooth Cubic Bezier Curve across the 7 points
                        val hasAnyPositive = dayMetricValues.any { it > 0f }
                        if (linePoints.size >= 2 && hasAnyPositive) {
                            val smoothPath = Path().apply {
                                moveTo(linePoints.first().x, linePoints.first().y)
                                for (i in 0 until linePoints.lastIndex) {
                                    val p0 = linePoints[i]
                                    val p1 = linePoints[i + 1]
                                    val midX = (p0.x + p1.x) / 2f
                                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                                }
                            }

                            // Outer ambient glow on Bezier curve
                            drawPath(
                                path = smoothPath,
                                color = TrendPurpleLight.copy(alpha = 0.28f),
                                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                            )
                            // Crisp inner Bezier line
                            drawPath(
                                path = smoothPath,
                                color = TrendPurpleLight,
                                style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        // Glowing Nodes on active bars (subtle dot on zero days)
                        linePoints.forEachIndexed { idx, pt ->
                            val hasVal = (dayMetricValues.getOrElse(idx) { 0f }) > 0f
                            if (hasVal) {
                                drawCircle(
                                    color = TrendPurpleLight.copy(alpha = 0.34f),
                                    radius = 8.dp.toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = TrendPurpleLight,
                                    radius = 4.6.dp.toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 2.4.dp.toPx(),
                                    center = pt
                                )
                            } else if (hasAnyPositive) {
                                drawCircle(
                                    color = TrendPurpleLight.copy(alpha = 0.5f),
                                    radius = 2.4.dp.toPx(),
                                    center = pt
                                )
                            }
                        }
                    }

                    // Invisible tap hitboxes aligned 1:1 with the 7 columns
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        calendarDays.forEach { day ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { viewModel.selectWeeklyTrendDate(day.date) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // -------------------------------------------------------------
                // 5. TEMPLATE 3: 7-Day Circular Percentage Rings + Day/Date Columns
                // -------------------------------------------------------------
                val selectedDayBg = TrendEmeraldLight.copy(alpha = 0.14f)
                val selectedDayBorder = TrendEmeraldLight.copy(alpha = 0.65f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    calendarDays.forEachIndexed { idx, day ->
                        val isDaySelected = (day.date == selectedDay.date)
                        val valForDay = dayMetricValues.getOrElse(idx) { 0f }
                        val pctForDay = if (currentTarget > 0f) {
                            ((valForDay / currentTarget) * 100f).toInt().coerceAtLeast(0)
                        } else {
                            0
                        }
                        val weekdayLabel = day.dayShort.take(3)
                        val dayNumberLabel = extractDayNumberLabel(day.date, day.dateFormatted)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { viewModel.selectWeeklyTrendDate(day.date) }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Mini Circular Percentage Ring above Weekday/Date
                            MiniDayCompletionRing(
                                percentage = pctForDay,
                                isSelected = isDaySelected,
                                isDark = isDark,
                                modifier = Modifier.size(38.dp)
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            // Weekday + Day Number Box (highlighted on selected day)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(
                                        if (isDaySelected) {
                                            Modifier
                                                .background(selectedDayBg)
                                                .border(1.1.dp, selectedDayBorder, RoundedCornerShape(10.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(vertical = 5.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = weekdayLabel,
                                    fontSize = 11.sp,
                                    fontWeight = if (isDaySelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isDaySelected -> MaterialTheme.colorScheme.onBackground
                                        day.isToday -> TrendEmeraldLight
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(1.dp))
                                Text(
                                    text = dayNumberLabel,
                                    fontSize = 11.sp,
                                    fontWeight = if (isDaySelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isDaySelected -> TrendEmeraldLight
                                        day.isToday -> TrendEmeraldLight
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // -------------------------------------------------------------
                // 6. Selected Day Macro Breakdown Card
                // -------------------------------------------------------------
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${selectedDay.dayOfWeek}, ${selectedDay.dateFormatted}",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                if (selectedDay.isToday) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(VitalPrimaryMint.copy(alpha = 0.15f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "TODAY",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = VitalPrimaryMint
                                        )
                                    }
                                }
                            }

                            val (statusText, statusBg, statusColor) = when {
                                selectedVal <= 0f -> Triple(
                                    "No Meals Logged",
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                selectedMetric == NutritionTrendMetric.OVERALL -> when {
                                    selectedVal >= 80f -> Triple("Optimal Balance (${selectedVal.toInt()}%)", Color(0xFFE8F6F0), VitalPrimaryMint)
                                    selectedVal >= 55f -> Triple("Moderate Balance (${selectedVal.toInt()}%)", Color(0xFFFEF3C7), Color(0xFFD97706))
                                    else -> Triple("Needs Attention (${selectedVal.toInt()}%)", Color(0xFFFFECEE), Color(0xFFE11D48))
                                }
                                kotlin.math.abs(selectedVal - currentTarget) <= (currentTarget * 0.15f) -> Triple(
                                    "On Target ($dayPct%)",
                                    Color(0xFFE8F6F0),
                                    VitalPrimaryMint
                                )
                                selectedVal > currentTarget -> Triple("Over Target ($dayPct%)", Color(0xFFFFECEE), Color(0xFFE11D48))
                                else -> Triple("Under Target ($dayPct%)", Color(0xFFFEF3C7), Color(0xFFD97706))
                            }

                            val statusIcon = when {
                                selectedVal <= 0f -> null
                                selectedMetric == NutritionTrendMetric.OVERALL -> when {
                                    selectedVal >= 80f -> Icons.Rounded.CheckCircle
                                    selectedVal >= 55f -> Icons.Rounded.Warning
                                    else -> Icons.Rounded.ErrorOutline
                                }
                                kotlin.math.abs(selectedVal - currentTarget) <= (currentTarget * 0.15f) -> Icons.Rounded.CheckCircle
                                selectedVal > currentTarget -> Icons.Rounded.ArrowUpward
                                else -> Icons.Rounded.Warning
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(statusBg)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (statusIcon != null) {
                                        Icon(
                                            imageVector = statusIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(11.dp),
                                            tint = statusColor
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = statusText,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = when (selectedMetric) {
                                        NutritionTrendMetric.CALORIES -> "${selectedDay.calories} / $activeCalTarget kcal"
                                        NutritionTrendMetric.PROTEIN -> "${selectedDay.proteinG.toInt()} / ${activeProtTarget.toInt()}g protein"
                                        NutritionTrendMetric.CARBS -> "${selectedDay.carbsG.toInt()} / ${activeCarbTarget.toInt()}g carbs"
                                        NutritionTrendMetric.FATS -> "${selectedDay.fatsG.toInt()} / ${activeFatTarget.toInt()}g fats"
                                        NutritionTrendMetric.OVERALL -> "${selectedVal.toInt()}% Overall Macro Adherence"
                                    },
                                    fontSize = if (selectedMetric == NutritionTrendMetric.OVERALL) 14.sp else 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (selectedDay.mealsCount > 0) "${selectedDay.mealsCount} meals logged" else "Tap 'Log Meal' below to add",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MacroChip(label = "P", value = "${selectedDay.proteinG.toInt()}g", color = Color(0xFF026C54))
                                MacroChip(label = "C", value = "${selectedDay.carbsG.toInt()}g", color = Color(0xFF0284C7))
                                MacroChip(label = "F", value = "${selectedDay.fatsG.toInt()}g", color = Color(0xFFD97706))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // -------------------------------------------------------------
                // 7. 3-Stat Weekly Summary Row
                // -------------------------------------------------------------
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WeeklyStatMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "7D Average",
                        value = when (selectedMetric) {
                            NutritionTrendMetric.CALORIES -> "${weeklyAvgForMetric.toInt()} kcal"
                            NutritionTrendMetric.OVERALL -> "${weeklyAvgForMetric.toInt()}%"
                            else -> "${weeklyAvgForMetric.toInt()}g"
                        },
                        subtitle = "per logged day"
                    )
                    WeeklyStatMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "Logged Days",
                        value = "$loggedDaysCount / 7",
                        subtitle = "days active"
                    )
                    WeeklyStatMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "Target Met",
                        value = "$onTargetDaysCount / 7",
                        subtitle = "on-target days"
                    )
                }

                // -------------------------------------------------------------
                // 8. AI Nutrition Trend Insight
                // -------------------------------------------------------------
                val aiTrendInsight = trendData?.summary?.aiTrendInsight ?: when {
                    loggedDaysCount == 0 -> "Log meals regularly to unlock weekly macro analytics and personalized AI nutrition tips!"
                    onTargetDaysCount >= 5 -> "Phenomenal discipline! You met your nutrition target on $onTargetDaysCount of 7 days with optimal macro consistency."
                    onTargetDaysCount >= 3 -> "Great effort! You're on track for $onTargetDaysCount days this week. Adjust portion sizes on rest days for peak recovery."
                    else -> "Logged $loggedDaysCount days this week. Focus on balanced pre- and post-workout meals to hit your daily $activeCalTarget kcal goal consistently."
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(VitalPrimaryMint.copy(alpha = 0.08f))
                        .border(BorderStroke(1.dp, VitalPrimaryMint.copy(alpha = 0.2f)), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VitalPrimaryMint
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Weekly Nutrition Insight",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = VitalPrimaryMint
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = aiTrendInsight.replace(",", ""),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyGoalCircularRing(
    currentValue: Float,
    targetValue: Float,
    isDark: Boolean,
    metric: NutritionTrendMetric,
    modifier: Modifier = Modifier
) {
    val safeTarget = targetValue.takeIf { it > 0f } ?: 0f
    val safeCurrent = currentValue.takeIf { it > 0f } ?: 0f
    val progressRatio = if (safeTarget > 0f) (safeCurrent / safeTarget).coerceAtLeast(0f) else 0f
    val displayPercent = (progressRatio * 100f).toInt().coerceAtLeast(0)
    val clampedFraction = progressRatio.coerceIn(0f, 1f)

    val animatedFraction by animateFloatAsState(
        targetValue = clampedFraction,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "dailyGoalProgress"
    )
    val startAngleDeg = -90f
    val sweepAngleDeg = (animatedFraction * 360f).coerceIn(0f, 360f)

    val ringTrackColor = if (isDark) Color(0xFF232636) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val ringGlowBrush = Brush.sweepGradient(
        colors = listOf(
            TrendEmeraldLight,
            TrendCyanAccent,
            TrendPurpleLight,
            TrendPurplePeak,
            TrendEmeraldLight
        )
    )

    val ringIcon = when (metric) {
        NutritionTrendMetric.CALORIES -> Icons.Rounded.Restaurant
        NutritionTrendMetric.PROTEIN -> Icons.Rounded.FitnessCenter
        NutritionTrendMetric.CARBS -> Icons.Rounded.BakeryDining
        NutritionTrendMetric.FATS -> Icons.Rounded.Opacity
        NutritionTrendMetric.OVERALL -> Icons.Rounded.PieChart
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 9.5.dp.toPx()
            val inset = strokePx / 2f + 3.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val arcTopLeft = Offset(inset, inset)

            // Base full-circle empty track
            drawArc(
                color = ringTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Draw rotated at -90° so the sweep gradient begins cleanly at 12 o'clock
            if (sweepAngleDeg > 0.5f) {
                rotate(degrees = startAngleDeg, pivot = center) {
                    if (progressRatio >= 1f) {
                        // Subtle over-target outer glow halo when >= 100%
                        drawArc(
                            brush = ringGlowBrush,
                            startAngle = 0f,
                            sweepAngle = sweepAngleDeg,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            alpha = 0.28f,
                            style = Stroke(width = strokePx * 1.65f, cap = StrokeCap.Round)
                        )
                    }
                    drawArc(
                        brush = ringGlowBrush,
                        startAngle = 0f,
                        sweepAngle = sweepAngleDeg,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                // Exact progress tip dot calculated from the same startAngleDeg + sweepAngleDeg
                val tipRad = Math.toRadians((startAngleDeg + sweepAngleDeg).toDouble())
                val radius = arcSize.width / 2f
                val cx = center.x + (radius * cos(tipRad)).toFloat()
                val cy = center.y + (radius * sin(tipRad)).toFloat()
                val dotColor = if (progressRatio >= 1f) TrendPurpleLight else TrendEmeraldLight

                drawCircle(
                    color = dotColor.copy(alpha = 0.42f),
                    radius = 7.5.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = dotColor,
                    radius = 4.6.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = ringIcon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = TrendEmeraldLight
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "$displayPercent%",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                lineHeight = 23.sp
            )
            Text(
                text = "of daily goal",
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MiniDayCompletionRing(
    percentage: Int,
    isSelected: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val targetSweep = (percentage.coerceIn(0, 100) / 100f) * 360f
    val animSweep by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "miniRingSweep"
    )

    val trackColor = if (isDark) Color(0xFF262938) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val activeBrush = Brush.sweepGradient(
        colors = listOf(
            TrendEmeraldLight,
            TrendCyanAccent,
            TrendPurpleLight,
            Color(0xFFD946EF),
            TrendEmeraldLight
        )
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 3.5.dp.toPx()
            val inset = strokePx / 2f + 1.5.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = if (isSelected && percentage == 0) TrendEmeraldLight.copy(alpha = 0.35f) else trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (animSweep > 0.5f) {
                val clamped = animSweep.coerceIn(0f, 360f)
                rotate(degrees = -90f, pivot = center) {
                    // Soft glow behind active progress stroke
                    drawArc(
                        brush = activeBrush,
                        startAngle = 0f,
                        sweepAngle = clamped,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        alpha = 0.25f,
                        style = Stroke(width = strokePx * 1.9f, cap = StrokeCap.Round)
                    )
                    drawArc(
                        brush = activeBrush,
                        startAngle = 0f,
                        sweepAngle = clamped,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }

        Text(
            text = "${percentage.coerceAtLeast(0)}%",
            fontSize = 9.5.sp,
            fontWeight = if (percentage > 0 || isSelected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                percentage > 0 -> MaterialTheme.colorScheme.onBackground
                isSelected -> TrendEmeraldLight
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun metricValueForDay(
    day: WeeklyNutritionTrendDayDto,
    metric: NutritionTrendMetric,
    calTarget: Int,
    protTarget: Float,
    carbTarget: Float,
    fatTarget: Float
): Float = when (metric) {
    NutritionTrendMetric.CALORIES -> day.calories.toFloat().coerceAtLeast(0f)
    NutritionTrendMetric.PROTEIN -> day.proteinG.coerceAtLeast(0f)
    NutritionTrendMetric.CARBS -> day.carbsG.coerceAtLeast(0f)
    NutritionTrendMetric.FATS -> day.fatsG.coerceAtLeast(0f)
    NutritionTrendMetric.OVERALL -> calculateDayAdherence(day, calTarget, protTarget, carbTarget, fatTarget)
}

@Composable
private fun MacroChip(
    label: String,
    value: String,
    color: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = value,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun WeeklyStatMiniCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = subtitle,
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
    }
}

private fun calculateDayAdherence(
    day: WeeklyNutritionTrendDayDto,
    calTarget: Int,
    protTarget: Float,
    carbTarget: Float,
    fatTarget: Float
): Float {
    if (day.calories <= 0) return 0f
    val calRatio = if (calTarget > 0) day.calories.toFloat() / calTarget else 1f
    val calScore = (1f - kotlin.math.abs(1f - calRatio)).coerceIn(0f, 1f)

    val protRatio = if (protTarget > 0) day.proteinG / protTarget else 1f
    val protScore = if (protRatio >= 1f) 1f else protRatio.coerceIn(0f, 1f)

    val carbRatio = if (carbTarget > 0) day.carbsG / carbTarget else 1f
    val carbScore = (1f - kotlin.math.abs(1f - carbRatio)).coerceIn(0f, 1f)

    val fatRatio = if (fatTarget > 0) day.fatsG / fatTarget else 1f
    val fatScore = (1f - kotlin.math.abs(1f - fatRatio)).coerceIn(0f, 1f)

    val adherence = (calScore * 0.40f + protScore * 0.30f + carbScore * 0.15f + fatScore * 0.15f) * 100f
    return adherence.coerceIn(0f, 100f)
}

internal fun computeWeeklyMealChartCeiling(
    values: List<Float>,
    targetValue: Float,
    isOverallPercent: Boolean
): Float {
    if (isOverallPercent) return 112f
    val safeTarget = targetValue.coerceAtLeast(10f)
    val highestLogged = values.maxOrNull()?.coerceAtLeast(0f) ?: 0f
    val baselineCeiling = safeTarget * 1.45f
    val maxSpikeCeiling = safeTarget * 1.85f
    return if (highestLogged <= baselineCeiling * 0.92f) {
        baselineCeiling
    } else {
        minOf(highestLogged * 1.08f, maxSpikeCeiling).coerceAtLeast(baselineCeiling)
    }
}

internal fun extractDayNumberLabel(date: String, dateFormatted: String): String {
    val trimmed = date.trim()
    val isoMatch = Regex("""\d{4}-\d{2}-(\d{2})$""").find(trimmed)
    if (isoMatch != null) return isoMatch.groupValues[1]
    val digits = dateFormatted.filter { it.isDigit() }
    if (digits.isNotEmpty()) return digits.padStart(2, '0').takeLast(2)
    return trimmed.takeLast(2)
}
