package com.simats.vitalsync.ui.gym

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simats.vitalsync.data.model.gym.WeeklyNutritionTrendDayDto
import com.simats.vitalsync.ui.gym.viewmodel.GymViewModel
import com.simats.vitalsync.ui.gym.viewmodel.NutritionTrendMetric
import com.simats.vitalsync.ui.theme.CarbonDarkAccent
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.text.SimpleDateFormat
import java.util.*

/**
 * 7-Day Weekly Nutrition Meal Trend vs. Target Section
 * Supports switching across Calories, Protein, Carbs, and Fats,
 * interactive day selection, target threshold lines, and weekly adherence stats.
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

    // Dynamic targets from user's active settings (Issue 5 sync)
    val activeCalTarget = uiState.activeCaloriesTarget
    val activeProtTarget = uiState.activeProteinTargetG
    val activeCarbTarget = uiState.activeCarbsTargetG
    val activeFatTarget = uiState.activeFatsTargetG

    // Build 7-day calendar window (defaults to past 7 days ending today if empty)
    val calendarDays = remember(trendData, activeCalTarget, activeProtTarget) {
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

                // If today, use todayNutrition if available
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

    // Calculate sensible Y-axis scale so extreme spike days never squash normal target days
    val maxChartValue = remember(calendarDays, selectedMetric, currentTarget, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget) {
        val values = calendarDays.map { day ->
            when (selectedMetric) {
                NutritionTrendMetric.CALORIES -> day.calories.toFloat()
                NutritionTrendMetric.PROTEIN -> day.proteinG
                NutritionTrendMetric.CARBS -> day.carbsG
                NutritionTrendMetric.FATS -> day.fatsG
                NutritionTrendMetric.OVERALL -> calculateDayAdherence(day, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
            }
        }
        computeWeeklyMealChartCeiling(
            values = values,
            targetValue = currentTarget,
            isOverallPercent = (selectedMetric == NutritionTrendMetric.OVERALL)
        )
    }

    // Weekly calculations
    val loggedDaysCount = remember(calendarDays) { calendarDays.count { it.calories > 0 } }
    val onTargetDaysCount = remember(calendarDays, selectedMetric, currentTarget, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget) {
        calendarDays.count { day ->
            val v = when (selectedMetric) {
                NutritionTrendMetric.CALORIES -> day.calories.toFloat()
                NutritionTrendMetric.PROTEIN -> day.proteinG
                NutritionTrendMetric.CARBS -> day.carbsG
                NutritionTrendMetric.FATS -> day.fatsG
                NutritionTrendMetric.OVERALL -> calculateDayAdherence(day, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
            }
            if (v <= 0f) false
            else if (selectedMetric == NutritionTrendMetric.OVERALL) v >= 80f
            else kotlin.math.abs(v - currentTarget) <= (currentTarget * 0.15f) || (selectedMetric == NutritionTrendMetric.PROTEIN && v >= currentTarget * 0.9f)
        }
    }
    val adherencePercent = if (calendarDays.isNotEmpty()) ((onTargetDaysCount.toFloat() / calendarDays.size.toFloat()) * 100).toInt() else 0

    val weeklyTotalForMetric = remember(calendarDays, selectedMetric, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget) {
        calendarDays.sumOf { day ->
            when (selectedMetric) {
                NutritionTrendMetric.CALORIES -> day.calories.toDouble()
                NutritionTrendMetric.PROTEIN -> day.proteinG.toDouble()
                NutritionTrendMetric.CARBS -> day.carbsG.toDouble()
                NutritionTrendMetric.FATS -> day.fatsG.toDouble()
                NutritionTrendMetric.OVERALL -> calculateDayAdherence(day, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget).toDouble()
            }
        }.toFloat()
    }
    val weeklyAvgForMetric = if (loggedDaysCount > 0) weeklyTotalForMetric / loggedDaysCount else 0f

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, start = 18.dp, end = 18.dp, bottom = 18.dp)
        ) {
            // -----------------------------------------------------------------
            // 1. Header: Title, Subtitle & Weekly Adherence Badge
            // -----------------------------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Weekly Meal Trends",
                            fontSize = 15.sp,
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

                // Adherence Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (adherencePercent >= 60) Color(0xFFE8F6F0) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "$adherencePercent% Adherence",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (adherencePercent >= 60) VitalPrimaryMint else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // -----------------------------------------------------------------
            // 2. Metric Selector Tabs (Calories, Protein, Carbs, Fats, Overall)
            // -----------------------------------------------------------------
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

            Spacer(modifier = Modifier.height(12.dp))

            // -----------------------------------------------------------------
            // 3. Metric Goal Target Banner
            // -----------------------------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = "Daily Target: ",
                        fontSize = if (selectedMetric == NutritionTrendMetric.OVERALL) 11.5.sp else 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = when (selectedMetric) {
                            NutritionTrendMetric.CALORIES -> "${currentTarget.toInt()} kcal"
                            NutritionTrendMetric.OVERALL -> "100% Macro Balance"
                            else -> "${currentTarget.toInt()}g"
                        },
                        fontSize = if (selectedMetric == NutritionTrendMetric.OVERALL) 11.5.sp else 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = VitalPrimaryMint,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Text(
                    text = "Weekly Avg: " + when (selectedMetric) {
                        NutritionTrendMetric.CALORIES -> "${weeklyAvgForMetric.toInt()} kcal"
                        NutritionTrendMetric.OVERALL -> "${weeklyAvgForMetric.toInt()}% Compliance"
                        else -> String.format(Locale.US, "%.1fg", weeklyAvgForMetric)
                    },
                    fontSize = if (selectedMetric == NutritionTrendMetric.OVERALL) 11.5.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -----------------------------------------------------------------
            // 4. Interactive 7-Day Bar Chart with Target Reference Line
            // -----------------------------------------------------------------
            val targetLineRatio = (currentTarget / maxChartValue).coerceIn(0.12f, 0.90f)
            val barPlotHeight = 180.dp
            val outlineColor = MaterialTheme.colorScheme.outlineVariant
            val targetLineColor = VitalPrimaryMint.copy(alpha = 0.72f)
            val emptyDayIndicatorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
            val selectedDayBg = VitalPrimaryMint.copy(alpha = 0.14f)
            val selectedDayBorder = VitalPrimaryMint.copy(alpha = 0.55f)

            Column(modifier = Modifier.fillMaxWidth()) {
                // Bar Plot Area (dedicated height so X-axis labels never crowd or clip)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barPlotHeight)
                ) {
                    // Ceiling Guide, Dashed Target Line, and Clean Baseline
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = outlineColor.copy(alpha = 0.35f),
                            start = Offset(0f, 0.5.dp.toPx()),
                            end = Offset(size.width, 0.5.dp.toPx()),
                            strokeWidth = 0.75.dp.toPx()
                        )
                        val targetY = size.height * (1f - targetLineRatio)
                        drawLine(
                            color = targetLineColor,
                            start = Offset(0f, targetY),
                            end = Offset(size.width, targetY),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )
                        drawLine(
                            color = outlineColor.copy(alpha = 0.9f),
                            start = Offset(0f, size.height - 0.5.dp.toPx()),
                            end = Offset(size.width, size.height - 0.5.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    // 7 Spaced Day Bar Columns
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        calendarDays.forEach { day ->
                            val isDaySelected = (day.date == selectedDay.date)
                            val dayVal = when (selectedMetric) {
                                NutritionTrendMetric.CALORIES -> day.calories.toFloat()
                                NutritionTrendMetric.PROTEIN -> day.proteinG
                                NutritionTrendMetric.CARBS -> day.carbsG
                                NutritionTrendMetric.FATS -> day.fatsG
                                NutritionTrendMetric.OVERALL -> calculateDayAdherence(day, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
                            }

                            val hasIntake = dayVal > 0f
                            val rawRatio = if (hasIntake && maxChartValue > 0f) {
                                (dayVal / maxChartValue).coerceIn(0.06f, 1f)
                            } else {
                                0f
                            }
                            val animatedRatio by animateFloatAsState(
                                targetValue = rawRatio,
                                animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
                                label = "barHeightRatio_${day.date}"
                            )

                            val targetBarColor = when {
                                !hasIntake -> emptyDayIndicatorColor
                                selectedMetric == NutritionTrendMetric.OVERALL -> when {
                                    dayVal >= 80f -> VitalPrimaryMint
                                    dayVal >= 55f -> Color(0xFFD97706)
                                    else -> Color(0xFFE11D48)
                                }
                                kotlin.math.abs(dayVal - currentTarget) <= (currentTarget * 0.15f) -> VitalPrimaryMint
                                dayVal > currentTarget -> Color(0xFFE11D48)
                                else -> Color(0xFFD97706)
                            }
                            val animatedBarColor by animateColorAsState(
                                targetValue = targetBarColor,
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                label = "barColor_${day.date}"
                            )

                            val barShape = RoundedCornerShape(
                                topStart = 8.dp,
                                topEnd = 8.dp,
                                bottomStart = 0.dp,
                                bottomEnd = 0.dp
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { viewModel.selectWeeklyTrendDate(day.date) },
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                if (!hasIntake && animatedRatio <= 0.01f) {
                                    // Subtle baseline indicator for days with zero logged intake
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.56f)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(emptyDayIndicatorColor)
                                    )
                                } else {
                                    val barFraction = animatedRatio.coerceIn(0.05f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.58f)
                                            .fillMaxHeight(barFraction)
                                            .clip(barShape)
                                            .background(animatedBarColor)
                                            .then(
                                                if (isDaySelected) {
                                                    Modifier.border(
                                                        width = 1.5.dp,
                                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                                                        shape = barShape
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Unclipped X-Axis Labels Row (Weekday + Date Number cleanly spaced below baseline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    calendarDays.forEach { day ->
                        val isDaySelected = (day.date == selectedDay.date)
                        val weekdayLabel = day.dayShort.take(3)
                        val dayNumberLabel = extractDayNumberLabel(day.date, day.dateFormatted)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .then(
                                    if (isDaySelected) {
                                        Modifier
                                            .background(selectedDayBg)
                                            .border(1.dp, selectedDayBorder, RoundedCornerShape(10.dp))
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { viewModel.selectWeeklyTrendDate(day.date) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = weekdayLabel,
                                fontSize = 11.sp,
                                fontWeight = if (isDaySelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    isDaySelected -> MaterialTheme.colorScheme.onBackground
                                    day.isToday -> VitalPrimaryMint
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = dayNumberLabel,
                                fontSize = 11.sp,
                                fontWeight = if (isDaySelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    isDaySelected -> VitalPrimaryMint
                                    day.isToday -> VitalPrimaryMint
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

            // -----------------------------------------------------------------
            // 5. Interactive Selected Day Detail Card
            // -----------------------------------------------------------------
            val selectedVal = when (selectedMetric) {
                NutritionTrendMetric.CALORIES -> selectedDay.calories.toFloat()
                NutritionTrendMetric.PROTEIN -> selectedDay.proteinG
                NutritionTrendMetric.CARBS -> selectedDay.carbsG
                NutritionTrendMetric.FATS -> selectedDay.fatsG
                NutritionTrendMetric.OVERALL -> calculateDayAdherence(selectedDay, activeCalTarget, activeProtTarget, activeCarbTarget, activeFatTarget)
            }

            val dayPct = if (currentTarget > 0f) ((selectedVal / currentTarget) * 100).toInt() else 0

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
                    // Header with Date and Status Tag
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

                        // Day status pill
                        val (statusText, statusBg, statusColor) = when {
                            selectedVal <= 0f -> Triple("No Meals Logged", MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), MaterialTheme.colorScheme.onSurfaceVariant)
                            selectedMetric == NutritionTrendMetric.OVERALL -> when {
                                selectedVal >= 80f -> Triple("Optimal Balance (${selectedVal.toInt()}%)", Color(0xFFE8F6F0), VitalPrimaryMint)
                                selectedVal >= 55f -> Triple("Moderate Balance (${selectedVal.toInt()}%)", Color(0xFFFEF3C7), Color(0xFFD97706))
                                else -> Triple("Needs Attention (${selectedVal.toInt()}%)", Color(0xFFFFECEE), Color(0xFFE11D48))
                            }
                            kotlin.math.abs(selectedVal - currentTarget) <= (currentTarget * 0.15f) -> Triple("On Target ($dayPct%)", Color(0xFFE8F6F0), VitalPrimaryMint)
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

                    // Prominent Metric Comparison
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
                                    NutritionTrendMetric.CALORIES -> "${selectedDay.calories} / ${activeCalTarget} kcal"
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

                        // Mini Macro Summary Chips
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

            // -----------------------------------------------------------------
            // 6. 3-Stat Weekly Summary Row (Avg Intake, Days Logged, Adherence)
            // -----------------------------------------------------------------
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

            // -----------------------------------------------------------------
            // 7. AI Nutrition Trend Insight
            // -----------------------------------------------------------------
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
