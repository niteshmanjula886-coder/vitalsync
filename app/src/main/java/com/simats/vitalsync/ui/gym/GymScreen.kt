package com.simats.vitalsync.ui.gym

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.simats.vitalsync.data.Exercise
import com.simats.vitalsync.data.WorkoutExercise
import com.simats.vitalsync.data.WorkoutSet
import com.simats.vitalsync.data.local.SessionManager
import com.simats.vitalsync.data.model.gym.ExerciseDto
import com.simats.vitalsync.data.model.gym.GymNutritionLogDto
import com.simats.vitalsync.data.model.gym.WorkoutExerciseDto
import com.simats.vitalsync.data.model.gym.WorkoutSessionDto
import com.simats.vitalsync.data.model.gym.WorkoutSetDto
import com.simats.vitalsync.ui.gym.form.WorkoutFormAnimationCard
import com.simats.vitalsync.ui.gym.viewmodel.GymViewModel
import com.simats.vitalsync.ui.gym.viewmodel.GymViewModelFactory
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GymScreen(
    modifier: Modifier = Modifier,
    viewModel: GymViewModel = viewModel(factory = GymViewModelFactory()),
    onStartWorkoutSplitClick: () -> Unit = {},
    onOpenNutritionTrackerClick: () -> Unit = {},
    onOpenProgressAnalyticsClick: () -> Unit = {},
    onViewWorkoutHistoryClick: () -> Unit = {},
    onFinishGymSession: () -> Unit = {}
) {
    val context = LocalContext.current
    val sessionManager = remember { SessionManager.getInstance(context) }
    val userId = remember { sessionManager.getUser()?.id }
    val userEmail = remember { sessionManager.getUserEmail() }

    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Initialize persistent local state & remote telemetry for active user
    LaunchedEffect(userId, userEmail) {
        viewModel.initSession(context, userId, userEmail)
    }

    // Refresh telemetry when switching tabs (throttled when cached)
    LaunchedEffect(uiState.selectedTab) {
        viewModel.onTabSelectedRefresh(uiState.selectedTab, userId, userEmail, force = false)
    }

    // Show Snackbars for feedback
    LaunchedEffect(uiState.saveWorkoutSuccessMessage) {
        uiState.saveWorkoutSuccessMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.nutritionSuccessMessage) {
        uiState.nutritionSuccessMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.workoutErrorMessage) {
        uiState.workoutErrorMessage?.let { err ->
            snackbarHostState.showSnackbar(err)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.nutritionErrorMessage) {
        uiState.nutritionErrorMessage?.let { err ->
            snackbarHostState.showSnackbar(err)
            viewModel.clearMessages()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // -----------------------------------------------------------------
            // Top Header Bar
            // -----------------------------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Gym & Fitness",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Workouts, Smart Nutrition & Analytics",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -----------------------------------------------------------------
            // Top Segmented 3-Tab Selector
            // -----------------------------------------------------------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabs = listOf(
                    Triple("Workouts", Icons.Rounded.FitnessCenter, 0),
                    Triple("Nutrition", Icons.Rounded.Restaurant, 1),
                    Triple("Analytics", Icons.Rounded.ShowChart, 2)
                )
                tabs.forEach { (label, icon, index) ->
                    val isSelected = uiState.selectedTab == index
                    val tabBgColor by animateColorAsState(
                        targetValue = if (isSelected) VitalTealDark else Color.Transparent,
                        label = "tabBg"
                    )
                    val tabTextColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "tabText"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tabBgColor)
                            .clickable { viewModel.selectTab(index) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = tabTextColor
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = label,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = tabTextColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // -----------------------------------------------------------------
            // 3-Tab Content Containers
            // -----------------------------------------------------------------
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (uiState.selectedTab) {
                    0 -> WorkoutsTabContent(
                        viewModel = viewModel,
                        userId = userId,
                        userEmail = userEmail
                    )
                    1 -> NutritionTabContent(
                        viewModel = viewModel,
                        userId = userId,
                        userEmail = userEmail
                    )
                    2 -> AnalyticsTabContent(
                        viewModel = viewModel,
                        userId = userId,
                        userEmail = userEmail
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }
}

// =============================================================================
// TAB 1: Workouts (Persistent Per-Split Exercises, Rest Timer Controls, Today's History)
// =============================================================================

@Composable
private fun WorkoutsTabContent(
    viewModel: GymViewModel,
    userId: Int?,
    userEmail: String?
) {
    val uiState by viewModel.uiState.collectAsState()
    val splitExercisesMap by viewModel.splitExercises.collectAsState()
    val currentSplitExercises = splitExercisesMap[uiState.selectedSplit] ?: emptyList()

    // Dialog state for adding custom exercise
    var showAddExerciseDialog by remember { mutableStateOf(false) }
    var customExName by remember { mutableStateOf("") }
    var customExMuscle by remember { mutableStateOf("") }
    var customExWeight by remember { mutableStateOf("20") }
    var customExSets by remember { mutableStateOf("3") }
    var customExReps by remember { mutableStateOf("10") }

    // Dialog state for custom split name
    var showAddSplitDialog by remember { mutableStateOf(false) }
    var newSplitNameInput by remember { mutableStateOf("") }

    // Completion summary dialog state
    var showFinishSummaryDialog by remember { mutableStateOf(false) }

    // Live Metrics Calculation (remembered so timer ticks do not recompute volume/sets)
    val totalVolume = remember(currentSplitExercises) {
        currentSplitExercises.sumOf { we ->
            we.sets.filter { it.isCompleted }.sumOf { (it.weightKg * it.reps).toDouble() }
        }.toFloat()
    }

    val completedSets = remember(currentSplitExercises) {
        currentSplitExercises.sumOf { we ->
            we.sets.count { it.isCompleted }
        }
    }
    val totalSetsDone = completedSets

    val activeMinutes = (uiState.workoutTimerSeconds / 60).toInt().coerceAtLeast(1)
    val estimatedCalories = remember(uiState.selectedSplit, activeMinutes, completedSets, totalVolume) {
        viewModel.calculateEstimatedCalories(
            splitName = uiState.selectedSplit,
            durationMinutes = activeMinutes,
            completedSets = completedSets,
            totalVolumeKg = totalVolume
        )
    }

    // Keep ViewModel in sync with live metrics
    LaunchedEffect(totalVolume, totalSetsDone, estimatedCalories) {
        viewModel.updateLiveWorkoutMetrics(totalVolume, totalSetsDone, estimatedCalories)
    }

    val timerFormatted = remember(uiState.workoutTimerSeconds) {
        val totalSec = uiState.workoutTimerSeconds
        val hrs = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        if (hrs > 0) String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
        else String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    val restFormatted = remember(uiState.restTimerSeconds) {
        val sec = uiState.restTimerSeconds
        val mins = sec / 60
        val s = sec % 60
        String.format(Locale.US, "%02d:%02d", mins, s)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item(key = "hero_timer_banner") {
        // ---------------------------------------------------------------------
        // Hero Active Workout Session Banner (Dark Teal Container)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = VitalTealDark),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "ACTIVE SESSION",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFA7F3D0),
                            letterSpacing = 0.8.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${uiState.selectedSplit} Routine",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    // Live Workout Timer Play/Pause
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x28FFFFFF))
                            .clickable {
                                if (uiState.isWorkoutTimerRunning) viewModel.pauseWorkoutTimer()
                                else viewModel.startWorkoutTimer()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (uiState.isWorkoutTimerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (uiState.isWorkoutTimerRunning) "Pause" else "Play",
                                modifier = Modifier.size(14.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = timerFormatted,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // -------------------------------------------------------------
                // Rest Timer Bar with Start / Stop / Reset (Issue 3)
                // -------------------------------------------------------------
                // Rest Timer Bar with Manual Start Rest / Pause / Reset (Issue 3)
                // -------------------------------------------------------------
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1EFFFFFF))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = Color(0xFFA7F3D0)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Rest: ",
                                fontSize = 12.sp,
                                color = Color(0xFFA7F3D0),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (uiState.restTimerSeconds > 0) restFormatted else "Ready",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (uiState.isRestTimerRunning) Color(0xFFFDE047) else Color.White
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Presets: 60s, 90s, 120s
                            listOf(60, 90, 120).forEach { sec ->
                                val isPresetActive = uiState.initialRestTimerPreset == sec
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isPresetActive) Color(0x55FFFFFF) else Color(0x24FFFFFF))
                                        .clickable { viewModel.setRestTimerPreset(sec) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${sec}s",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Manual Start Rest / Pause Button
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (uiState.isRestTimerRunning) Color(0xFFD97706) else Color(0xFF059669))
                                .clickable {
                                    if (uiState.isRestTimerRunning) viewModel.pauseRestTimer()
                                    else viewModel.startRestTimer()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (uiState.isRestTimerRunning) "Pause" else "Start Rest",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        // Reset Button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x33FFFFFF))
                                .clickable { viewModel.resetRestTimer() }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Reset",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Live Metrics Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text = "Total Volume", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                        Text(
                            text = String.format(Locale.US, "%,d kg", totalVolume.toInt()),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    Column {
                        Text(text = "Sets Completed", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                        Text(
                            text = "$totalSetsDone sets",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    Column {
                        Text(text = "Est. Calories", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                        Text(
                            text = "$estimatedCalories kcal",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        }

        item(key = "training_splits_section") {
        // ---------------------------------------------------------------------
        // Horizontal Training Split Chips & Removable Custom Splits (Issue 1 & 2)
        // ---------------------------------------------------------------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Training Splits",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            // Reset Default Exercises Option (Issue 1)
            Text(
                text = "↺ Reset Defaults",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = VitalPrimaryMint,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { viewModel.resetSplitToDefault(uiState.selectedSplit) }
                    .padding(4.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val allSplits = listOf("Push", "Pull", "Legs", "Arms", "Cardio", "Abs") + uiState.customSplits
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            allSplits.forEach { split ->
                val isSelected = uiState.selectedSplit.equals(split, ignoreCase = true)
                val isCustom = uiState.customSplits.any { it.equals(split, ignoreCase = true) }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isSelected) VitalTealDark else MaterialTheme.colorScheme.surface)
                        .clickable { viewModel.selectSplit(split) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = split,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Close/Delete icon for custom split chips (Issue 2)
                        if (isCustom) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) Color(0x33FFFFFF) else Color(0x1F000000))
                                    .clickable { viewModel.removeCustomSplit(split) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove split",
                                    modifier = Modifier.size(10.dp),
                                    tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // + Custom Split Chip
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { showAddSplitDialog = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "+ Custom Split",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = VitalPrimaryMint
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        }

        // ---------------------------------------------------------------------
        // Persistent Exercise Cards & Interactive Set-by-Set Logging (Issue 1)
        // ---------------------------------------------------------------------
        if (currentSplitExercises.isEmpty()) {
            item(key = "empty_split_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FitnessCenter,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No Exercises in ${uiState.selectedSplit}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "You removed all exercises from this split. Tap below to add custom exercises or restore the default split routine.",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { viewModel.resetSplitToDefault(uiState.selectedSplit) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(text = "Restore Default Routine", color = VitalPrimaryMint)
                    }
                }
            }
            }
        } else {
            itemsIndexed(
                items = currentSplitExercises,
                key = { exIndex, we -> "${uiState.selectedSplit}_${we.exercise.id.ifEmpty { we.exercise.name }}_$exIndex" }
            ) { exIndex, we ->
                Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = getExerciseVector(we.exercise.targetMuscle),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = VitalPrimaryMint
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = we.exercise.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Target: ${we.exercise.targetMuscle}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                // Remove exercise permanently from this split (Issue 1)
                                IconButton(
                                    onClick = { viewModel.removeExerciseFromSplit(uiState.selectedSplit, exIndex) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove exercise",
                                        modifier = Modifier.size(16.dp),
                                        tint = Color(0xFF9CA3AF)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            WorkoutFormAnimationCard(
                                exerciseName = we.exercise.name,
                                targetMuscle = we.exercise.targetMuscle,
                                notes = we.exercise.notes.ifBlank { we.notes },
                                instanceKey = "${uiState.selectedSplit}_${we.exercise.id.ifBlank { exIndex.toString() }}"
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Table Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = "SET", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(36.dp))
                                Text(text = "KG", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                                Text(text = "REPS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                                Text(text = "DONE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(52.dp), textAlign = TextAlign.Center)
                                Spacer(modifier = Modifier.width(28.dp))
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                            // Set Rows
                            we.sets.forEachIndexed { setIndex, st ->
                                androidx.compose.runtime.key("${we.exercise.id}_set_${st.setNumber}_$setIndex") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${st.setNumber}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.width(36.dp)
                                        )

                                        // Editable Weight (kg)
                                        var weightText by remember(st.weightKg) { mutableStateOf(if (st.weightKg % 1f == 0f) st.weightKg.toInt().toString() else st.weightKg.toString()) }
                                        OutlinedTextField(
                                            value = weightText,
                                            onValueChange = { input ->
                                                weightText = input
                                                val newW = input.toFloatOrNull() ?: st.weightKg
                                                viewModel.updateSetInExercise(
                                                    splitName = uiState.selectedSplit,
                                                    exerciseIndex = exIndex,
                                                    setIndex = setIndex,
                                                    weightKg = newW
                                                )
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .padding(horizontal = 4.dp),
                                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, textAlign = TextAlign.Center),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                                focusedBorderColor = VitalTealDark
                                            )
                                        )

                                        // Editable Reps
                                        var repsText by remember(st.reps) { mutableStateOf(st.reps.toString()) }
                                        OutlinedTextField(
                                            value = repsText,
                                            onValueChange = { input ->
                                                repsText = input
                                                val newR = input.toIntOrNull() ?: st.reps
                                                viewModel.updateSetInExercise(
                                                    splitName = uiState.selectedSplit,
                                                    exerciseIndex = exIndex,
                                                    setIndex = setIndex,
                                                    reps = newR
                                                )
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .padding(horizontal = 4.dp),
                                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, textAlign = TextAlign.Center),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                                focusedBorderColor = VitalTealDark
                                            )
                                        )

                                        // Done Checkbox (marks completion without auto-starting rest timer)
                                        Box(
                                            modifier = Modifier.width(52.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Checkbox(
                                                checked = st.isCompleted,
                                                onCheckedChange = { checked ->
                                                    viewModel.updateSetInExercise(
                                                        splitName = uiState.selectedSplit,
                                                        exerciseIndex = exIndex,
                                                        setIndex = setIndex,
                                                        isCompleted = checked
                                                    )
                                                },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = VitalPrimaryMint,
                                                    checkmarkColor = Color.White
                                                )
                                            )
                                        }

                                        // Delete Set Button
                                        IconButton(
                                            onClick = {
                                                if (we.sets.size > 1) {
                                                    viewModel.removeSetFromExercise(
                                                        splitName = uiState.selectedSplit,
                                                        exerciseIndex = exIndex,
                                                        setIndex = setIndex
                                                    )
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Text(text = "–", fontSize = 16.sp, color = Color(0xFF9CA3AF))
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // + Add Set Button (Issue 3: Atomic Appending to Exercise's Discrete List)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .clickable {
                                        viewModel.addSetToExercise(
                                            splitName = uiState.selectedSplit,
                                            exerciseIndex = exIndex
                                        )
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "+ Add Set",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalPrimaryMint
                                )
                            }
                        }
                    }
            }
        }

        item(key = "workout_actions_footer") {
        Spacer(modifier = Modifier.height(10.dp))

        // ---------------------------------------------------------------------
        // + Add Workout / Exercise Button (Manual Entry)
        // ---------------------------------------------------------------------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFE8F6F0))
                .clickable { showAddExerciseDialog = true }
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+ Add Workout / Exercise to ${uiState.selectedSplit}",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = VitalPrimaryMint
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------------------
        // Finish & Save Workout Button
        // ---------------------------------------------------------------------
        Button(
            onClick = { showFinishSummaryDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = VitalTealDark,
                contentColor = Color.White
            ),
            enabled = !uiState.isSavingWorkout
        ) {
            if (uiState.isSavingWorkout) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(text = "Saving Workout...", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(text = "Finish & Save Workout", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ---------------------------------------------------------------------
        // Today's Logged Workouts History Section (Issue 6)
        // ---------------------------------------------------------------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Today's Logged Workouts (${uiState.todayWorkouts.size})",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (uiState.isWorkoutsLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = VitalPrimaryMint)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        }

        if (uiState.todayWorkouts.isEmpty()) {
            item(key = "no_workouts_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "No Workouts Logged Today",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Save your completed routines above to record your daily sets, volume, and calories.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            }
        } else {
            itemsIndexed(
                items = uiState.todayWorkouts,
                key = { idx, workout -> workout.id.ifBlank { "workout_$idx" } }
            ) { _, workout ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(VitalTealDark)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = workout.split.uppercase(),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = workout.timestampFormatted,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Delete Mistaken Workout Button
                            IconButton(
                                onClick = {
                                    val wId = workout.id.toIntOrNull()
                                    if (wId != null && wId > 0) {
                                        viewModel.deleteGymWorkout(wId, userId, userEmail)
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete Workout",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Stats Summary Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "${workout.durationMinutes} mins",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.FitnessCenter,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "${workout.totalVolumeKg.toInt()} kg",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.BarChart,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "${workout.totalSets} sets",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = VitalPrimaryMint
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "${workout.estimatedCaloriesBurned} kcal",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalPrimaryMint
                                )
                            }
                        }

                        // Completed exercises breakdown (strictly completed only)
                        val completedExercises = remember(workout.exercises) {
                            workout.exercises.map { exercise ->
                                exercise.copy(sets = exercise.sets.filter { it.isCompleted })
                            }.filter { it.sets.isNotEmpty() }
                        }

                        if (completedExercises.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Spacer(modifier = Modifier.height(8.dp))
                            completedExercises.forEach { we ->
                                val setsText = "${we.sets.size} sets (${we.sets.firstOrNull()?.weightKg?.toInt() ?: 0}kg)"
                                Text(
                                    text = "• ${we.exercise.name}: $setsText",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Dialog 1: Add Custom Exercise
    // -------------------------------------------------------------------------
    if (showAddExerciseDialog) {
        AlertDialog(
            onDismissRequest = { showAddExerciseDialog = false },
            title = { Text(text = "Add Custom Exercise", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customExName,
                        onValueChange = { customExName = it },
                        label = { Text("Exercise Name") },
                        placeholder = { Text("e.g. Dumbbell Shrugs") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customExMuscle,
                        onValueChange = { customExMuscle = it },
                        label = { Text("Target Muscle") },
                        placeholder = { Text("e.g. Traps") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customExWeight,
                            onValueChange = { customExWeight = it },
                            label = { Text("Weight (kg)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customExReps,
                            onValueChange = { customExReps = it },
                            label = { Text("Reps") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = customExName.trim()
                        if (name.isNotBlank()) {
                            val w = customExWeight.toFloatOrNull() ?: 20f
                            val r = customExReps.toIntOrNull() ?: 10
                            val setsCount = customExSets.toIntOrNull() ?: 3
                            val ex = Exercise(
                                id = "custom_${System.currentTimeMillis()}",
                                name = name,
                                targetMuscle = customExMuscle.ifBlank { uiState.selectedSplit },
                                defaultWeightKg = w,
                                defaultReps = r
                            )
                            val sets = (1..setsCount).map { WorkoutSet(it, r, w, false) }
                            viewModel.addExerciseToSplit(uiState.selectedSplit, WorkoutExercise(exercise = ex, sets = sets))
                            customExName = ""
                            customExMuscle = ""
                            showAddExerciseDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VitalTealDark)
                ) {
                    Text("Add to Routine")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddExerciseDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // -------------------------------------------------------------------------
    // Dialog 2: Add Custom Split
    // -------------------------------------------------------------------------
    if (showAddSplitDialog) {
        AlertDialog(
            onDismissRequest = { showAddSplitDialog = false },
            title = { Text(text = "Create Custom Split", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newSplitNameInput,
                    onValueChange = { newSplitNameInput = it },
                    label = { Text("Split Name") },
                    placeholder = { Text("e.g. Upper Body, Full Body") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newSplitNameInput.isNotBlank()) {
                            viewModel.addCustomSplit(newSplitNameInput.trim())
                            newSplitNameInput = ""
                            showAddSplitDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VitalTealDark)
                ) {
                    Text("Create Split")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSplitDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // -------------------------------------------------------------------------
    // Dialog 3: Post-Workout Summary & Confirmation
    // -------------------------------------------------------------------------
    if (showFinishSummaryDialog) {
        AlertDialog(
            onDismissRequest = { showFinishSummaryDialog = false },
            title = { Text(text = "Complete Workout Session?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "Summary of your ${uiState.selectedSplit} workout:")
                    Text(text = "• Total Volume: ${totalVolume.toInt()} kg", fontWeight = FontWeight.SemiBold)
                    Text(text = "• Completed Sets: $totalSetsDone sets", fontWeight = FontWeight.SemiBold)
                    Text(text = "• Active Duration: $activeMinutes minutes", fontWeight = FontWeight.SemiBold)
                    Text(text = "• Calories Burned: $estimatedCalories kcal", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishSummaryDialog = false
                        val dtoList = currentSplitExercises.mapNotNull { we ->
                            val doneSets = we.sets.filter { it.isCompleted }
                            if (doneSets.isNotEmpty()) {
                                WorkoutExerciseDto(
                                    exercise = ExerciseDto(
                                        id = we.exercise.id,
                                        name = we.exercise.name,
                                        targetMuscle = we.exercise.targetMuscle,
                                        defaultWeightKg = we.exercise.defaultWeightKg,
                                        defaultReps = we.exercise.defaultReps
                                    ),
                                    sets = doneSets.map { st ->
                                        WorkoutSetDto(
                                            setNumber = st.setNumber,
                                            reps = st.reps,
                                            weightKg = st.weightKg,
                                            isCompleted = true
                                        )
                                    }
                                )
                            } else null
                        }
                        viewModel.finishAndSaveWorkout(
                            userId = userId,
                            email = userEmail,
                            splitName = uiState.selectedSplit,
                            durationMins = activeMinutes,
                            volumeKg = totalVolume,
                            totalSets = totalSetsDone,
                            caloriesBurned = estimatedCalories,
                            exercises = dtoList
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VitalTealDark)
                ) {
                    Text("Save to Cloud")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinishSummaryDialog = false }) {
                    Text("Continue Workout")
                }
            }
        )
    }
}

// =============================================================================
// TAB 2: Nutrition (Dual-Mode Protein Target, Ollama AI & Meal Logs)
// =============================================================================

@Composable
private fun NutritionTabContent(
    viewModel: GymViewModel,
    userId: Int?,
    userEmail: String?
) {
    val uiState by viewModel.uiState.collectAsState()
    val todayNutrition = uiState.todayNutrition

    val mealTypes = listOf("Breakfast", "Lunch", "Dinner", "Snacks")
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val expandedCategories = remember {
        mutableStateMapOf(
            "Breakfast" to true,
            "Lunch" to true,
            "Dinner" to true,
            "Snacks" to true
        )
    }
    var showManualMacroOverrides by remember { mutableStateOf(false) }

    // Dialogs for target configuration
    var showWeightDialog by remember { mutableStateOf(false) }
    var weightInput by remember { mutableStateOf(uiState.bodyWeightKg.toInt().toString()) }

    var showCustomTargetDialog by remember { mutableStateOf(false) }
    var customProtInput by remember { mutableStateOf(uiState.customProteinTargetG.toInt().toString()) }
    var customCarbsInput by remember { mutableStateOf(uiState.customCarbsTargetG.toInt().toString()) }
    var customFatsInput by remember { mutableStateOf(uiState.customFatsTargetG.toInt().toString()) }
    var customCalInput by remember { mutableStateOf(uiState.customCaloriesTarget.toString()) }
    var customTargetError by remember { mutableStateOf<String?>(null) }

    val openCustomTargetDialog = {
        customProtInput = uiState.customProteinTargetG.toInt().toString()
        customCarbsInput = uiState.customCarbsTargetG.toInt().toString()
        customFatsInput = uiState.customFatsTargetG.toInt().toString()
        customCalInput = uiState.customCaloriesTarget.toString()
        customTargetError = null
        showCustomTargetDialog = true
    }

    // Dynamic targets from dual-mode settings (Issue 5)
    val totalCal = todayNutrition?.totalCalories ?: 0
    val targetCal = uiState.activeCaloriesTarget
    val totalProt = todayNutrition?.totalProtein ?: 0f
    val targetProt = uiState.activeProteinTargetG

    val targetCarbs = uiState.activeCarbsTargetG
    val totalCarbs = todayNutrition?.totalCarbs ?: 0f
    val targetFats = uiState.activeFatsTargetG
    val totalFats = todayNutrition?.totalFats ?: 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        // ---------------------------------------------------------------------
        // Protein Target Mode Selector (Issue 5)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Daily Protein Target Mode",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(3.dp)
                ) {
                    val isBodyWeight = uiState.proteinTargetMode == "BODY_WEIGHT"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isBodyWeight) VitalTealDark else Color.Transparent)
                            .clickable { viewModel.setProteinTargetMode("BODY_WEIGHT") }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MonitorWeight,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (isBodyWeight) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Body Weight (Auto)",
                                fontSize = 11.5.sp,
                                fontWeight = if (isBodyWeight) FontWeight.Bold else FontWeight.Medium,
                                color = if (isBodyWeight) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (!isBodyWeight) VitalTealDark else Color.Transparent)
                            .clickable {
                                viewModel.setProteinTargetMode("CUSTOM")
                                openCustomTargetDialog()
                            }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (!isBodyWeight) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Custom Manual",
                                fontSize = 11.5.sp,
                                fontWeight = if (!isBodyWeight) FontWeight.Bold else FontWeight.Medium,
                                color = if (!isBodyWeight) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (uiState.proteinTargetMode == "BODY_WEIGHT") {
                    // Body Weight Multipliers & Input
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Weight: ${uiState.bodyWeightKg.toInt()} kg",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showWeightDialog = true }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit Weight",
                                    modifier = Modifier.size(12.dp),
                                    tint = VitalPrimaryMint
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Edit",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalPrimaryMint
                                )
                            }
                        }

                        Text(
                            text = "Goal: ${targetProt.toInt()}g protein",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = VitalPrimaryMint
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Triple(1.6f, "1.6g/kg", "Build"),
                            Triple(1.8f, "1.8g/kg", "Optimal"),
                            Triple(2.0f, "2.0g/kg", "Cut")
                        ).forEach { (mult, label, desc) ->
                            val isSel = (uiState.bodyWeightMultiplier == mult)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSel) Color(0xFFE8F6F0) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .clickable { viewModel.setBodyWeightMultiplier(mult) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = label,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) VitalTealDark else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = desc,
                                        fontSize = 10.sp,
                                        color = if (isSel) VitalPrimaryMint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Custom Targets View
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "P ${uiState.customProteinTargetG.toInt()}g • C ${uiState.customCarbsTargetG.toInt()}g • F ${uiState.customFatsTargetG.toInt()}g • ${uiState.customCaloriesTarget} kcal",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Custom user-defined daily macronutrient goal",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        TextButton(
                            onClick = { openCustomTargetDialog() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = VitalPrimaryMint
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Edit Targets",
                                    fontSize = 12.sp,
                                    color = VitalPrimaryMint,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ---------------------------------------------------------------------
        // Daily Macro Summary Card
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "TODAY'S NUTRITION",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = VitalPrimaryMint,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$totalCal / $targetCal kcal",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    val calPct = ((totalCal.toFloat() / targetCal.toFloat()) * 100).toInt().coerceIn(0, 100)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFE8F6F0))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "$calPct% Daily Target",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = VitalPrimaryMint
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Macro Progress Bars bound to active targets
                MacroBar(label = "Protein", current = totalProt, target = targetProt, unit = "g", barColor = Color(0xFF026C54))
                Spacer(modifier = Modifier.height(8.dp))
                MacroBar(label = "Carbs", current = totalCarbs, target = targetCarbs, unit = "g", barColor = Color(0xFF0284C7))
                Spacer(modifier = Modifier.height(8.dp))
                MacroBar(label = "Fats", current = totalFats, target = targetFats, unit = "g", barColor = Color(0xFFD97706))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ---------------------------------------------------------------------
        // AI Nutrition Coach Tip Card
        // ---------------------------------------------------------------------
        val protPct = if (targetProt > 0f) ((totalProt / targetProt) * 100).toInt() else 0
        val protRemaining = (targetProt - totalProt).coerceAtLeast(0f)
        val calPct = if (targetCal > 0) ((totalCal.toFloat() / targetCal) * 100).toInt() else 0
        val calRemaining = (targetCal - totalCal).coerceAtLeast(0)
        val carbsPct = if (targetCarbs > 0f) ((totalCarbs / targetCarbs) * 100).toInt() else 0
        val carbsRemaining = (targetCarbs - totalCarbs).coerceAtLeast(0f)
        val fatsPct = if (targetFats > 0f) ((totalFats / targetFats) * 100).toInt() else 0
        val fatsRemaining = (targetFats - totalFats).coerceAtLeast(0f)

        // Check if server-generated AI tip uses current active targets (guards against stale 140g vs 240g targets)
        val isServerTipTargetAligned = todayNutrition != null &&
            todayNutrition.aiCoachTip.isNotBlank() &&
            (todayNutrition.targetProtein.toInt() == targetProt.toInt() || !todayNutrition.aiCoachTip.contains("/ 140g")) &&
            !todayNutrition.aiCoachTip.contains("125% of your daily protein target (174")

        val aiTip = if (isServerTipTargetAligned) {
            todayNutrition!!.aiCoachTip
        } else {
            // Pre-calculated verified AI coach guidance based strictly on active targets
            if (totalCal <= 0) {
                "No meals logged yet today. Log your breakfast, lunch, dinner, or snacks for instant AI macro breakdown!"
            } else if (protPct >= 100) {
                "Fantastic! You've achieved 100% of your daily protein target (${totalProt.toInt()}g / ${targetProt.toInt()}g). Optimal for muscle hypertrophy and recovery."
            } else if (protPct >= 70) {
                "On track with ${totalProt.toInt()}g of ${targetProt.toInt()}g protein ($protPct% of goal) and ${protRemaining.toInt()}g remaining. Prioritize your remaining macros to hit your daily targets."
            } else if (protPct >= 40) {
                "Logged ${totalProt.toInt()}g of ${targetProt.toInt()}g protein ($protPct%). You still need ${protRemaining.toInt()}g protein and $calRemaining kcal to reach your goal today."
            } else {
                "Logged $totalCal kcal and ${totalProt.toInt()}g protein so far ($protPct% of ${targetProt.toInt()}g goal). Prioritize lean protein in your next meal to support recovery."
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = VitalPrimaryMint
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "VitalSync AI Nutrition Coach",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = VitalPrimaryMint
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = aiTip,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------------------
        // Weekly Nutrition Meal Trend Section (Logged vs Target, Multi-Metric)
        // ---------------------------------------------------------------------
        WeeklyNutritionMealTrendSection(
            viewModel = viewModel,
            userId = userId,
            userEmail = userEmail
        )

        Spacer(modifier = Modifier.height(18.dp))

        // ---------------------------------------------------------------------
        // Food Logging Form with USDA Ollama AI Analysis (Issue 4)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Log Meal or Snack",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Meal Type Selector Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    mealTypes.forEach { mt ->
                        val isSelected = uiState.selectedMealType.equals(mt, ignoreCase = true)
                        val chipIcon = when (mt) {
                            "Breakfast" -> Icons.Rounded.FreeBreakfast
                            "Lunch" -> Icons.Rounded.LunchDining
                            "Dinner" -> Icons.Rounded.DinnerDining
                            else -> Icons.Rounded.Fastfood
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSelected) VitalTealDark else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .clickable { viewModel.updateFoodInputs(mealType = mt) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = chipIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = mt,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Food Description Input
                OutlinedTextField(
                    value = uiState.foodDescriptionInput,
                    onValueChange = { viewModel.updateFoodInputs(description = it) },
                    placeholder = { Text("e.g. potato chips 100g, 3 boiled eggs, 1 cup rice & dal") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VitalTealDark,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Optional Manual Macro Overrides Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showManualMacroOverrides = !showManualMacroOverrides }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showManualMacroOverrides) "▲ Hide manual macro inputs" else "▼ Enter exact macros manually (Optional)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showManualMacroOverrides) {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.manualCaloriesInput,
                                onValueChange = { viewModel.updateFoodInputs(calories = it) },
                                label = { Text("Calories") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = uiState.manualProteinInput,
                                onValueChange = { viewModel.updateFoodInputs(protein = it) },
                                label = { Text("Protein (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.manualCarbsInput,
                                onValueChange = { viewModel.updateFoodInputs(carbs = it) },
                                label = { Text("Carbs (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = uiState.manualFatsInput,
                                onValueChange = { viewModel.updateFoodInputs(fats = it) },
                                label = { Text("Fats (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Dual Action Buttons: AI Analysis vs Manual
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.analyzeAndLogNutrition(userId = userId, email = userEmail, saveManually = false) },
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VitalTealDark,
                            contentColor = Color.White
                        ),
                        enabled = !uiState.isAnalyzingNutrition
                    ) {
                        if (uiState.isAnalyzingNutrition) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Analyzing...", fontSize = 13.sp)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(text = "Analyze & Log", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.analyzeAndLogNutrition(userId = userId, email = userEmail, saveManually = true) },
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                    ) {
                        Text(text = "Save Direct", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---------------------------------------------------------------------
        // Daily Logged Foods Grouped by Category (Breakfast, Lunch, Dinner, Snacks)
        // ---------------------------------------------------------------------
        val meals = todayNutrition?.meals ?: emptyList()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Daily Meal Breakdown",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${meals.size} items logged across 4 categories",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (uiState.isNutritionLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = VitalPrimaryMint)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val categorySlots = listOf(
            Triple("Breakfast", Icons.Rounded.FreeBreakfast, "Morning fuel"),
            Triple("Lunch", Icons.Rounded.LunchDining, "Midday sustenance"),
            Triple("Dinner", Icons.Rounded.DinnerDining, "Evening recovery"),
            Triple("Snacks", Icons.Rounded.Fastfood, "Pre/post-workout & snacks")
        )

        categorySlots.forEach { (catName, icon, sub) ->
            val catMeals = meals.filter { m ->
                val lower = m.mealType.trim().lowercase()
                when (catName) {
                    "Breakfast" -> lower.contains("breakfast")
                    "Lunch" -> lower.contains("lunch")
                    "Dinner" -> lower.contains("dinner")
                    else -> !lower.contains("breakfast") && !lower.contains("lunch") && !lower.contains("dinner")
                }
            }

            val isExpanded = expandedCategories[catName] ?: true

            MealCategorySectionCard(
                categoryName = catName,
                icon = icon,
                subtitle = sub,
                meals = catMeals,
                isExpanded = isExpanded,
                onToggleExpand = { expandedCategories[catName] = !isExpanded },
                onDeleteMeal = { mealId ->
                    viewModel.deleteGymNutrition(mealId, userId, userEmail)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    // Dialog: Edit Body Weight
    if (showWeightDialog) {
        AlertDialog(
            onDismissRequest = { showWeightDialog = false },
            title = { Text(text = "Set Body Weight", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = weightInput,
                    onValueChange = { weightInput = it },
                    label = { Text("Body Weight (kg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val w = weightInput.toFloatOrNull() ?: 70f
                        viewModel.setBodyWeight(w)
                        showWeightDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VitalTealDark)
                ) {
                    Text("Save Weight")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeightDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Dialog: Edit Custom Target
    if (showCustomTargetDialog) {
        AlertDialog(
            onDismissRequest = { showCustomTargetDialog = false },
            title = { Text(text = "Custom Nutritional Targets", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customProtInput,
                        onValueChange = {
                            customProtInput = it
                            customTargetError = null
                        },
                        label = { Text("Daily Protein Target (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customCarbsInput,
                        onValueChange = {
                            customCarbsInput = it
                            customTargetError = null
                        },
                        label = { Text("Daily Carbs Target (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customFatsInput,
                        onValueChange = {
                            customFatsInput = it
                            customTargetError = null
                        },
                        label = { Text("Daily Fats Target (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customCalInput,
                        onValueChange = {
                            customCalInput = it
                            customTargetError = null
                        },
                        label = { Text("Daily Calorie Target (kcal)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customTargetError != null) {
                        Text(
                            text = customTargetError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val p = customProtInput.trim().toFloatOrNull()
                        val carbs = customCarbsInput.trim().toFloatOrNull()
                        val fats = customFatsInput.trim().toFloatOrNull()
                        val c = customCalInput.trim().toIntOrNull()
                        when {
                            p == null || p <= 0f -> {
                                customTargetError = "Enter a valid protein target greater than 0g."
                            }
                            carbs == null || carbs <= 0f -> {
                                customTargetError = "Enter a valid carbs target greater than 0g."
                            }
                            fats == null || fats <= 0f -> {
                                customTargetError = "Enter a valid fats target greater than 0g."
                            }
                            c == null || c <= 0 -> {
                                customTargetError = "Enter a valid calorie target greater than 0 kcal."
                            }
                            else -> {
                                customTargetError = null
                                viewModel.setCustomTargets(
                                    proteinG = p,
                                    carbsG = carbs,
                                    fatsG = fats,
                                    calories = c
                                )
                                showCustomTargetDialog = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VitalTealDark)
                ) {
                    Text("Save Targets")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomTargetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MacroBar(label: String, current: Float, target: Float, unit: String, barColor: Color) {
    val progress = if (target > 0f) (current / target).coerceIn(0f, 1f) else 0f
    val pct = (progress * 100).toInt()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$label: ${current.toInt()}$unit / ${target.toInt()}$unit",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "$pct%",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = barColor
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceAtLeast(0.02f))
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun MealCategorySectionCard(
    categoryName: String,
    icon: ImageVector,
    subtitle: String,
    meals: List<GymNutritionLogDto>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onDeleteMeal: (Int) -> Unit
) {
    val subtotalCal = meals.sumOf { it.calories }
    val subtotalProt = meals.sumOf { it.proteinG.toDouble() }.toFloat()
    val subtotalCarbs = meals.sumOf { it.carbsG.toDouble() }.toFloat()
    val subtotalFats = meals.sumOf { it.fatsG.toDouble() }.toFloat()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header Row - entire header tappable to expand/collapse
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleExpand() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VitalTealDark.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = VitalTealDark
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = categoryName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "(${meals.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (meals.isNotEmpty()) {
                                "$subtotalCal kcal • ${subtotalProt.toInt()}g P • ${subtotalCarbs.toInt()}g C • ${subtotalFats.toInt()}g F"
                            } else {
                                "0 kcal • $subtitle"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = if (meals.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (meals.isNotEmpty()) VitalPrimaryMint else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Trailing expand/collapse chevron icon cleanly aligned
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Expandable Content
            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    if (meals.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                .padding(vertical = 12.dp, horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No foods logged for $categoryName yet",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        meals.forEach { meal ->
                            MealItemRow(
                                meal = meal,
                                onDelete = { onDeleteMeal(meal.id) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }
        }
    }
}

private val SOURCE_BRACKET_TAG_REGEX = Regex(
    """\s*\[(?:IFCT\s*\+\s*USDA|IFCT|USDA)\]\s*""",
    RegexOption.IGNORE_CASE
)
private val OFFLINE_SOURCE_PREFIX_REGEX = Regex(
    """^Calculated offline via\s+(?:IFCT\s*\+\s*USDA|IFCT|USDA)\s*:\s*""",
    RegexOption.IGNORE_CASE
)

private fun sanitizeMealNoteText(raw: String): String {
    return raw
        .replace(SOURCE_BRACKET_TAG_REGEX, " ")
        .replace(OFFLINE_SOURCE_PREFIX_REGEX, "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
        .trimStart(':', '-', '•')
        .trim()
}

@Composable
private fun MealItemRow(
    meal: GymNutritionLogDto,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = meal.foodDescription,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Delete meal",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${meal.calories} kcal",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = VitalPrimaryMint,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "•",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "${meal.proteinG.toInt()}g P",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF026C54),
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "${meal.carbsG.toInt()}g C",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF0284C7),
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "${meal.fatsG.toInt()}g F",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFD97706),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (meal.timeFormatted.isNotBlank()) {
                    Text(
                        text = meal.timeFormatted.trim(),
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }

            val cleanFeedback = sanitizeMealNoteText(meal.aiFeedback)
            if (cleanFeedback.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = cleanFeedback,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

// =============================================================================
// TAB 3: Analytics (Day-to-Day Strictly Daily View - Issue 7)
// =============================================================================

@Composable
private fun AnalyticsTabContent(
    viewModel: GymViewModel,
    userId: Int?,
    userEmail: String?
) {
    val uiState by viewModel.uiState.collectAsState()
    val analytics = uiState.analyticsData

    val dailyWorkouts = analytics?.dailyWorkoutsCount ?: 0
    val dailySplits = analytics?.dailySplitsTrained ?: "Rest Day"
    val dailyVolume = analytics?.dailyVolumeKg ?: 0f
    val dailySets = analytics?.dailySets ?: 0
    val dailyDuration = analytics?.dailyDurationMins ?: 0
    val dailyCaloriesIn = analytics?.dailyCaloriesIn ?: 0
    val dailyProtein = analytics?.dailyProteinG ?: 0f
    val dailyBurned = analytics?.dailyCaloriesBurned ?: 0
    val dailyNet = analytics?.dailyNetEnergy ?: 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        // ---------------------------------------------------------------------
        // Day-to-Day Date Switcher (Issue 7)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .clickable { viewModel.changeAnalyticsDay(-1, userId, userEmail) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous Day",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(text = "Prev", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = analytics?.selectedDateFormatted?.ifBlank { "Today" } ?: "Today",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (analytics?.isToday == true) {
                            Text(
                                text = "Current Day",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = VitalPrimaryMint
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .clickable { viewModel.changeAnalyticsDay(1, userId, userEmail) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = "Next", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Next Day",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 7-Day Horizontal Quick Selector Pills
                val daysComparison = analytics?.last7DaysComparison ?: emptyList()
                if (daysComparison.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        daysComparison.forEach { d ->
                            val isSel = d.isSelected
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSel) VitalTealDark else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .clickable { viewModel.selectAnalyticsDate(d.date, userId, userEmail) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = d.dayLabel,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = d.dateFormatted,
                                        fontSize = 10.sp,
                                        color = if (isSel) Color(0xFFA7F3D0) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (d.workoutsCount > 0) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(if (isSel) Color(0xFFFDE047) else VitalPrimaryMint)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ---------------------------------------------------------------------
        // Daily Summary 2x2 Performance Grid (Selected Day)
        // ---------------------------------------------------------------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnalyticsMetricCard(
                title = "Today's Workouts",
                value = "$dailyWorkouts session${if (dailyWorkouts == 1) "" else "s"}",
                subtext = "Trained: $dailySplits",
                modifier = Modifier.weight(1f)
            )
            AnalyticsMetricCard(
                title = "Volume Lifted",
                value = String.format(Locale.US, "%,d kg", dailyVolume.toInt()),
                subtext = "$dailySets sets • $dailyDuration mins",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnalyticsMetricCard(
                title = "Nutrition Intake",
                value = "$dailyCaloriesIn kcal",
                subtext = "Protein: ${dailyProtein.toInt()}g / ${uiState.activeProteinTargetG.toInt()}g",
                modifier = Modifier.weight(1f)
            )
            AnalyticsMetricCard(
                title = "Net Energy Balance",
                value = "${if (dailyNet >= 0) "+$dailyNet" else "$dailyNet"} kcal",
                subtext = "$dailyCaloriesIn in – $dailyBurned out",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // ---------------------------------------------------------------------
        // Selected Day Workout Routine Breakdown
        // ---------------------------------------------------------------------
        val dayWorkouts = analytics?.dailyWorkoutsList ?: emptyList()
        Text(
            text = "Workouts on This Day (${dayWorkouts.size})",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (dayWorkouts.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Rest Day",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "No gym sessions logged on this calendar date.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            dayWorkouts.forEach { w ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "${w.split} Routine", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                            Text(text = w.timestampFormatted, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${w.totalVolumeKg.toInt()} kg volume • ${w.totalSets} sets • ${w.durationMinutes} mins • ${w.estimatedCaloriesBurned} kcal burned",
                            fontSize = 12.sp,
                            color = VitalPrimaryMint,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // ---------------------------------------------------------------------
        // Day-by-Day 7-Day Comparison Table (Issue 7)
        // ---------------------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "7-Day Daily History Breakdown",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Daily volume tonnage, split patterns, and nutrition intake",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))

                val comparisonList = analytics?.last7DaysComparison ?: emptyList()
                if (comparisonList.isEmpty()) {
                    Text(text = "No history recorded yet.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    comparisonList.forEach { day ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (day.isSelected) Color(0xFFE8F6F0) else Color.Transparent)
                                .clickable { viewModel.selectAnalyticsDate(day.date, userId, userEmail) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${day.dayLabel}, ${day.dateFormatted}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (day.isSelected) VitalTealDark else MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Split: ${day.splitsTrained}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = if (day.volumeKg > 0f) "${day.volumeKg.toInt()} kg" else "–",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (day.volumeKg > 0f) VitalPrimaryMint else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${day.caloriesIn} kcal • ${day.proteinG.toInt()}g P",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
    }
}

@Composable
private fun AnalyticsMetricCard(
    title: String,
    value: String,
    subtext: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtext,
                fontSize = 11.sp,
                color = VitalPrimaryMint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun getExerciseVector(muscle: String): ImageVector {
    return when {
        muscle.contains("Chest", ignoreCase = true) -> Icons.Rounded.FitnessCenter
        muscle.contains("Back", ignoreCase = true) || muscle.contains("Lats", ignoreCase = true) -> Icons.Rounded.Rowing
        muscle.contains("Leg", ignoreCase = true) || muscle.contains("Quad", ignoreCase = true) || muscle.contains("Glute", ignoreCase = true) -> Icons.Rounded.DirectionsRun
        muscle.contains("Bicep", ignoreCase = true) || muscle.contains("Arm", ignoreCase = true) -> Icons.Rounded.FitnessCenter
        muscle.contains("Tricep", ignoreCase = true) -> Icons.Rounded.Bolt
        muscle.contains("Shoulder", ignoreCase = true) || muscle.contains("Delt", ignoreCase = true) -> Icons.Rounded.Adjust
        muscle.contains("Cardio", ignoreCase = true) || muscle.contains("HIIT", ignoreCase = true) -> Icons.Rounded.DirectionsRun
        muscle.contains("Abs", ignoreCase = true) || muscle.contains("Core", ignoreCase = true) -> Icons.Rounded.SelfImprovement
        else -> Icons.Rounded.FitnessCenter
    }
}
