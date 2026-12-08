package com.simats.vitalsync.ui.gym.viewmodel

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.simats.vitalsync.data.Exercise
import com.simats.vitalsync.data.WorkoutExercise
import com.simats.vitalsync.data.WorkoutSession
import com.simats.vitalsync.data.WorkoutSet
import com.simats.vitalsync.data.local.SessionManager
import com.simats.vitalsync.data.model.gym.CreateExerciseRequest
import com.simats.vitalsync.data.model.gym.GymNutritionLogDto
import com.simats.vitalsync.data.model.gym.GymNutritionResponse
import com.simats.vitalsync.data.model.gym.LogNutritionRequest
import com.simats.vitalsync.data.model.gym.SaveGymWorkoutRequest
import com.simats.vitalsync.data.model.gym.WorkoutExerciseDto
import com.simats.vitalsync.data.model.gym.createDefaultWorkoutExercises
import com.simats.vitalsync.data.model.gym.toSaveRequest
import com.simats.vitalsync.data.network.ApiConstants
import com.simats.vitalsync.data.nutrition.IfctUsdaNutritionEngine
import com.simats.vitalsync.data.repository.GymRepository
import com.simats.vitalsync.data.repository.Resource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class GymViewModel(
    private val repository: GymRepository
) : ViewModel() {

    // Modern 3-Tab Gym State Flow
    private val _uiState = MutableStateFlow(GymUiState())
    val uiState: StateFlow<GymUiState> = _uiState.asStateFlow()

    // Persistent split exercises map: splitName -> list of WorkoutExercise
    private val _splitExercises = MutableStateFlow<Map<String, List<WorkoutExercise>>>(emptyMap())
    val splitExercises: StateFlow<Map<String, List<WorkoutExercise>>> = _splitExercises.asStateFlow()

    private var prefs: SharedPreferences? = null
    private val gson = Gson()
    private val workoutListType = object : TypeToken<List<WorkoutExercise>>() {}.type

    // Timer coroutine jobs
    private var workoutTimerJob: Job? = null
    private var restTimerJob: Job? = null
    private var initJob: Job? = null

    private var initializedIdentityKey: String? = null
    private var lastWorkoutsSyncMs: Long = 0L
    private var lastNutritionSyncMs: Long = 0L
    private var lastAnalyticsSyncMs: Long = 0L

    // Legacy State Flows for backward compatibility with sub-screens
    private val _splitsState = MutableStateFlow(SplitsUiState())
    val splitsState: StateFlow<SplitsUiState> = _splitsState.asStateFlow()

    private val _exercisesState = MutableStateFlow(ExercisesUiState())
    val exercisesState: StateFlow<ExercisesUiState> = _exercisesState.asStateFlow()

    private val _addExerciseState = MutableStateFlow(AddExerciseUiState())
    val addExerciseState: StateFlow<AddExerciseUiState> = _addExerciseState.asStateFlow()

    private val _sessionsState = MutableStateFlow(WorkoutSessionsUiState())
    val sessionsState: StateFlow<WorkoutSessionsUiState> = _sessionsState.asStateFlow()

    private val _saveSessionState = MutableStateFlow(SaveWorkoutSessionUiState())
    val saveSessionState: StateFlow<SaveWorkoutSessionUiState> = _saveSessionState.asStateFlow()

    private val _progressState = MutableStateFlow(GymProgressUiState())
    val progressState: StateFlow<GymProgressUiState> = _progressState.asStateFlow()

    private var currentUserId: Int? = null
    private var currentUserEmail: String? = null

    // =========================================================================
    // Initialization & Local SharedPreferences Persistence (Issue 1, 2, 5)
    // =========================================================================

    fun initSession(context: Context, userId: Int?, email: String?) {
        currentUserId = userId
        currentUserEmail = email
        val appContext = context.applicationContext
        val identityKey = "${userId ?: 0}|${email.orEmpty().trim().lowercase()}"
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        // Fast-path: render cached in-memory splits & state immediately on return navigation
        if (initializedIdentityKey == identityKey && _splitExercises.value.isNotEmpty()) {
            onTabSelectedRefresh(_uiState.value.selectedTab, userId, email, force = false)
            return
        }

        initializedIdentityKey = identityKey
        initJob?.cancel()
        initJob = viewModelScope.launch(Dispatchers.IO) {
            val localPrefs = prefs ?: appContext
                .getSharedPreferences("vitalsync_gym_preferences", Context.MODE_PRIVATE)
                .also { prefs = it }
            val sessionManager = SessionManager.getInstance(appContext)

            // 1. Load Custom Splits & Protein/Macro settings off main thread
            val savedSplitsSet = localPrefs.getStringSet("key_custom_splits", emptySet()) ?: emptySet()
            val customSplitsList = savedSplitsSet.toList()

            val savedMode = localPrefs.getString("key_protein_mode", "BODY_WEIGHT") ?: "BODY_WEIGHT"
            val savedMult = localPrefs.getFloat("key_protein_multiplier", 1.8f)
            val savedCustomProt = localPrefs.getFloat("key_custom_protein", 140f)
            val savedCustomCal = localPrefs.getInt("key_custom_calories", 2200)
            val savedCustomCarbs = localPrefs.getFloat("key_custom_carbs", (savedCustomCal * 0.45f / 4f))
            val savedCustomFats = localPrefs.getFloat("key_custom_fats", (savedCustomCal * 0.25f / 9f))

            val profileWeight = sessionManager.getUser()?.weight ?: 0f
            val savedWeight = localPrefs.getFloat("key_body_weight", if (profileWeight > 0f) profileWeight else 70f)
            val activeWeight = if (profileWeight > 0f) profileWeight else savedWeight

            _uiState.update {
                it.copy(
                    customSplits = customSplitsList,
                    proteinTargetMode = savedMode,
                    bodyWeightMultiplier = savedMult,
                    customProteinTargetG = savedCustomProt,
                    customCarbsTargetG = savedCustomCarbs,
                    customFatsTargetG = savedCustomFats,
                    customCaloriesTarget = savedCustomCal,
                    bodyWeightKg = activeWeight,
                    selectedAnalyticsDate = todayStr
                )
            }

            // 2. Load active split FIRST for instant first paint, then remaining splits off main thread
            val allSplits = listOf("Push", "Pull", "Legs", "Arms", "Cardio", "Abs") + customSplitsList
            val activeSplit = _uiState.value.selectedSplit

            fun loadOrSeedSplit(split: String): List<WorkoutExercise> {
                val isInitKey = "isSplitInitialized_$split"
                return if (!localPrefs.getBoolean(isInitKey, false)) {
                    val defaults = createDefaultWorkoutExercises(split)
                    localPrefs.edit()
                        .putString("split_exercises_$split", gson.toJson(defaults))
                        .putBoolean(isInitKey, true)
                        .apply()
                    defaults
                } else {
                    val json = localPrefs.getString("split_exercises_$split", null)
                    if (json != null) {
                        try {
                            gson.fromJson<List<WorkoutExercise>>(json, workoutListType) ?: emptyList()
                        } catch (_: Exception) {
                            createDefaultWorkoutExercises(split)
                        }
                    } else {
                        emptyList()
                    }
                }
            }

            val firstList = loadOrSeedSplit(activeSplit)
            _splitExercises.update { it + (activeSplit to firstList) }

            val fullMap = mutableMapOf<String, List<WorkoutExercise>>()
            fullMap[activeSplit] = firstList
            allSplits.forEach { split ->
                if (split != activeSplit) {
                    fullMap[split] = loadOrSeedSplit(split)
                }
            }
            _splitExercises.value = fullMap

            // 3. Sync ONLY the currently visible tab in background (avoiding 3x concurrent cold-entry fetches)
            onTabSelectedRefresh(_uiState.value.selectedTab, userId, email, force = true)
        }
    }

    fun onTabSelectedRefresh(
        tabIndex: Int,
        userId: Int?,
        email: String?,
        force: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val state = _uiState.value
        val staleWindowMs = 20_000L

        when (tabIndex) {
            0 -> {
                if (force || state.todayWorkouts.isEmpty() || (now - lastWorkoutsSyncMs) > staleWindowMs) {
                    lastWorkoutsSyncMs = now
                    loadGymWorkouts(userId = userId, email = email, date = todayStr)
                }
            }
            1 -> {
                if (force || state.todayNutrition == null || (now - lastNutritionSyncMs) > staleWindowMs) {
                    lastNutritionSyncMs = now
                    loadGymNutrition(
                        userId = userId,
                        email = email,
                        date = todayStr,
                        targetCalories = state.activeCaloriesTarget,
                        targetProtein = state.activeProteinTargetG,
                        targetCarbs = state.activeCarbsTargetG,
                        targetFats = state.activeFatsTargetG
                    )
                }
            }
            2 -> {
                if (force || state.analyticsData == null || (now - lastAnalyticsSyncMs) > staleWindowMs) {
                    lastAnalyticsSyncMs = now
                    loadGymAnalytics(userId = userId, email = email, date = state.selectedAnalyticsDate.ifBlank { todayStr })
                }
            }
        }
    }

    private fun saveSplitExercisesToPrefs(split: String, list: List<WorkoutExercise>) {
        val p = prefs ?: return
        val snapshot = list.toList()
        viewModelScope.launch(Dispatchers.IO) {
            val json = gson.toJson(snapshot)
            p.edit().putString("split_exercises_$split", json).apply()
        }
    }

    // =========================================================================
    // 3-Tab Segment Navigation
    // =========================================================================

    fun selectTab(tabIndex: Int) {
        _uiState.update { it.copy(selectedTab = tabIndex.coerceIn(0, 2)) }
    }

    // =========================================================================
    // Workouts Tab Logic (Splits, Timers, Sets, Metrics)
    // =========================================================================

    fun selectSplit(splitName: String) {
        _uiState.update { it.copy(selectedSplit = splitName) }
    }

    fun addCustomSplit(splitName: String) {
        val trimmed = splitName.trim()
        if (trimmed.isNotBlank()) {
            val current = _uiState.value.customSplits
            if (!current.contains(trimmed)) {
                val updated = current + trimmed
                _uiState.update { it.copy(customSplits = updated, selectedSplit = trimmed) }
                prefs?.edit()?.putStringSet("key_custom_splits", updated.toSet())?.apply()

                val currentMap = _splitExercises.value.toMutableMap()
                if (!currentMap.containsKey(trimmed)) {
                    currentMap[trimmed] = emptyList()
                    _splitExercises.value = currentMap
                    saveSplitExercisesToPrefs(trimmed, emptyList())
                    prefs?.edit()?.putBoolean("isSplitInitialized_$trimmed", true)?.apply()
                }
            } else {
                _uiState.update { it.copy(selectedSplit = trimmed) }
            }
        }
    }

    // Issue 2: Removable Custom Splits
    fun removeCustomSplit(splitName: String) {
        val current = _uiState.value.customSplits
        val updated = current.filter { !it.equals(splitName, ignoreCase = true) }
        val newSelected = if (_uiState.value.selectedSplit.equals(splitName, ignoreCase = true)) "Push" else _uiState.value.selectedSplit

        _uiState.update { it.copy(customSplits = updated, selectedSplit = newSelected) }
        prefs?.edit()?.putStringSet("key_custom_splits", updated.toSet())?.apply()
        prefs?.edit()?.remove("split_exercises_$splitName")?.remove("isSplitInitialized_$splitName")?.apply()

        val currentMap = _splitExercises.value.toMutableMap()
        currentMap.remove(splitName)
        _splitExercises.value = currentMap
    }

    // Issue 1: Split Exercise Management
    fun removeExerciseFromSplit(splitName: String, index: Int) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            currentMap[splitName] = list
            _splitExercises.value = currentMap
            saveSplitExercisesToPrefs(splitName, list)
        }
    }

    fun addExerciseToSplit(splitName: String, exercise: WorkoutExercise) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        list.add(exercise)
        currentMap[splitName] = list
        _splitExercises.value = currentMap
        saveSplitExercisesToPrefs(splitName, list)
    }

    fun updateExerciseInSplit(splitName: String, index: Int, updated: WorkoutExercise) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        if (index in list.indices) {
            list[index] = updated
            currentMap[splitName] = list
            _splitExercises.value = currentMap
            saveSplitExercisesToPrefs(splitName, list)
        }
    }

    // Issue 3: Atomic, Safe Set Addition & State Management
    fun addSetToExercise(splitName: String, exerciseIndex: Int) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        if (exerciseIndex in list.indices) {
            val we = list[exerciseIndex]
            val lastSet = we.sets.lastOrNull()
            val nextNumber = we.sets.size + 1
            val newSet = WorkoutSet(
                setNumber = nextNumber,
                reps = lastSet?.reps ?: we.exercise.defaultReps,
                weightKg = lastSet?.weightKg ?: we.exercise.defaultWeightKg,
                isCompleted = false
            )
            list[exerciseIndex] = we.copy(sets = we.sets + newSet)
            currentMap[splitName] = list
            _splitExercises.value = currentMap
            saveSplitExercisesToPrefs(splitName, list)
        }
    }

    fun removeSetFromExercise(splitName: String, exerciseIndex: Int, setIndex: Int) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        if (exerciseIndex in list.indices) {
            val we = list[exerciseIndex]
            if (we.sets.size > 1 && setIndex in we.sets.indices) {
                val newSets = we.sets.toMutableList().apply {
                    removeAt(setIndex)
                }.mapIndexed { idx, s -> s.copy(setNumber = idx + 1) }
                list[exerciseIndex] = we.copy(sets = newSets)
                currentMap[splitName] = list
                _splitExercises.value = currentMap
                saveSplitExercisesToPrefs(splitName, list)
            }
        }
    }

    fun updateSetInExercise(
        splitName: String,
        exerciseIndex: Int,
        setIndex: Int,
        weightKg: Float? = null,
        reps: Int? = null,
        isCompleted: Boolean? = null
    ) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = (currentMap[splitName] ?: emptyList()).toMutableList()
        if (exerciseIndex in list.indices) {
            val we = list[exerciseIndex]
            if (setIndex in we.sets.indices) {
                val currentSet = we.sets[setIndex]
                val updatedSet = currentSet.copy(
                    weightKg = weightKg ?: currentSet.weightKg,
                    reps = reps ?: currentSet.reps,
                    isCompleted = isCompleted ?: currentSet.isCompleted
                )
                val newSets = we.sets.toMutableList().apply {
                    this[setIndex] = updatedSet
                }
                list[exerciseIndex] = we.copy(sets = newSets)
                currentMap[splitName] = list
                _splitExercises.value = currentMap
                saveSplitExercisesToPrefs(splitName, list)
            }
        }
    }

    // Work and Volume-based MET Calorie Burn Formula
    // Scales dynamically with completed sets, volume moved, and active session time
    fun calculateEstimatedCalories(
        splitName: String,
        durationMinutes: Int = 1,
        completedSets: Int = 0,
        totalVolumeKg: Float = 0f
    ): Int {
        if (completedSets <= 0) return 0
        val splitLower = splitName.lowercase(Locale.US).trim()
        val met = when {
            splitLower.contains("cardio") -> 7.0f
            splitLower.contains("push") || splitLower.contains("pull") || splitLower.contains("leg") -> 5.5f
            splitLower.contains("arm") || splitLower.contains("ab") -> 4.5f
            else -> 5.0f
        }
        val weight = if (_uiState.value.bodyWeightKg > 0f) _uiState.value.bodyWeightKg else 70f
        val mins = durationMinutes.coerceAtLeast(1)

        val baseCaloriesPerSet = when {
            splitLower.contains("leg") -> 10.0f
            splitLower.contains("cardio") -> 12.0f
            splitLower.contains("push") || splitLower.contains("pull") -> 8.5f
            else -> 6.5f
        } * (weight / 70f)

        val setWorkCalories = completedSets * baseCaloriesPerSet
        val volumeCalories = (totalVolumeKg * 0.0025f)
        val timeBaseBurn = ((met * 3.5f * weight / 200f) * mins * 0.20f)

        return (setWorkCalories + volumeCalories + timeBaseBurn).toInt().coerceAtLeast(completedSets * 4)
    }

    fun resetSplitToDefault(splitName: String) {
        val currentMap = _splitExercises.value.toMutableMap()
        val defaults = createDefaultWorkoutExercises(splitName)
        currentMap[splitName] = defaults
        _splitExercises.value = currentMap
        saveSplitExercisesToPrefs(splitName, defaults)
        _uiState.update {
            it.copy(
                totalVolumeKg = 0f,
                totalSetsCompleted = 0,
                estimatedCaloriesBurned = 0
            )
        }
    }

    // Active Workout Timer Controls
    fun startWorkoutTimer() {
        if (_uiState.value.isWorkoutTimerRunning) return
        _uiState.update { it.copy(isWorkoutTimerRunning = true) }
        workoutTimerJob?.cancel()
        workoutTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { it.copy(workoutTimerSeconds = it.workoutTimerSeconds + 1) }
            }
        }
    }

    fun pauseWorkoutTimer() {
        workoutTimerJob?.cancel()
        workoutTimerJob = null
        _uiState.update { it.copy(isWorkoutTimerRunning = false) }
    }

    fun resetWorkoutTimer() {
        pauseWorkoutTimer()
        _uiState.update { it.copy(workoutTimerSeconds = 0L) }
    }

    // Issue 3: Rest Timer Controls (Preset, Start/Resume, Pause/Stop, Reset)
    fun setRestTimerPreset(seconds: Int) {
        pauseRestTimer()
        _uiState.update {
            it.copy(
                restTimerSeconds = seconds,
                initialRestTimerPreset = seconds,
                isRestTimerRunning = false
            )
        }
    }

    fun startRestTimer() {
        val currentSec = _uiState.value.restTimerSeconds
        val secToRun = if (currentSec > 0) currentSec else _uiState.value.initialRestTimerPreset
        if (secToRun <= 0) return

        _uiState.update { it.copy(restTimerSeconds = secToRun, isRestTimerRunning = true) }
        restTimerJob?.cancel()
        restTimerJob = viewModelScope.launch {
            while (_uiState.value.restTimerSeconds > 0) {
                delay(1000L)
                _uiState.update {
                    val next = it.restTimerSeconds - 1
                    it.copy(
                        restTimerSeconds = next,
                        isRestTimerRunning = next > 0
                    )
                }
            }
        }
    }

    fun pauseRestTimer() {
        restTimerJob?.cancel()
        restTimerJob = null
        _uiState.update { it.copy(isRestTimerRunning = false) }
    }

    fun resetRestTimer() {
        pauseRestTimer()
        _uiState.update {
            it.copy(
                restTimerSeconds = it.initialRestTimerPreset,
                isRestTimerRunning = false
            )
        }
    }

    fun resetRestTimerToReady() {
        pauseRestTimer()
        _uiState.update {
            it.copy(
                restTimerSeconds = 0,
                isRestTimerRunning = false
            )
        }
    }

    fun uncheckAllSetsInSplit(splitName: String) {
        val currentMap = _splitExercises.value.toMutableMap()
        val list = currentMap[splitName] ?: return
        val uncompletedList = list.map { we ->
            we.copy(
                sets = we.sets.map { st ->
                    st.copy(isCompleted = false)
                }
            )
        }
        currentMap[splitName] = uncompletedList
        _splitExercises.value = currentMap
        saveSplitExercisesToPrefs(splitName, uncompletedList)
    }

    fun updateLiveWorkoutMetrics(volumeKg: Float, setsCompleted: Int, caloriesBurned: Int) {
        _uiState.update {
            it.copy(
                totalVolumeKg = volumeKg,
                totalSetsCompleted = setsCompleted,
                estimatedCaloriesBurned = caloriesBurned
            )
        }
    }

    fun finishAndSaveWorkout(
        userId: Int? = null,
        email: String? = null,
        splitName: String,
        durationMins: Int,
        volumeKg: Float,
        totalSets: Int,
        caloriesBurned: Int,
        exercises: List<WorkoutExerciseDto> = emptyList(),
        onSuccess: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingWorkout = true, workoutErrorMessage = null, saveWorkoutSuccessMessage = null) }
            try {
                // 1. Filter out unchecked / incomplete exercises and sets
                val completedExercises = exercises.map { exercise ->
                    exercise.copy(sets = exercise.sets.filter { it.isCompleted })
                }.filter { it.sets.isNotEmpty() }

                val finalTotalSets = completedExercises.sumOf { it.sets.size }
                val finalVolumeKg = completedExercises.sumOf { ex ->
                    ex.sets.sumOf { (it.weightKg * it.reps).toDouble() }
                }.toFloat()

                // 2. Calorie calculation right before saving the session
                val durationMin = maxOf(1, if (durationMins > 0) durationMins else (_uiState.value.workoutTimerSeconds / 60).toInt())
                val finalCalories = if (finalTotalSets > 0) {
                    if (caloriesBurned > 0) caloriesBurned else calculateEstimatedCalories(splitName, durationMin, finalTotalSets, finalVolumeKg)
                } else 0

                // Bind calculatedCalories to UI state
                _uiState.update {
                    it.copy(
                        estimatedCaloriesBurned = finalCalories,
                        totalVolumeKg = finalVolumeKg,
                        totalSetsCompleted = finalTotalSets
                    )
                }

                val req = SaveGymWorkoutRequest(
                    userId = userId,
                    email = email,
                    splitName = splitName,
                    durationMinutes = durationMin,
                    totalVolumeKg = finalVolumeKg,
                    totalSets = finalTotalSets,
                    caloriesBurned = finalCalories,
                    exercises = completedExercises
                )

                withTimeoutOrNull(60_000L) {
                    repository.saveGymWorkout(req).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isSavingWorkout = true) }
                            is Resource.Success -> {
                                // 1. Uncheck all sets in the current split
                                uncheckAllSetsInSplit(splitName)

                                // 2. Reset timers and summary metrics to zero
                                resetWorkoutTimer()
                                resetRestTimerToReady()

                                _uiState.update {
                                    it.copy(
                                        isSavingWorkout = false,
                                        saveWorkoutSuccessMessage = "Workout saved! Awesome job lifting ${volumeKg.toInt()} kg.",
                                        workoutErrorMessage = null,
                                        totalVolumeKg = 0f,
                                        totalSetsCompleted = 0,
                                        estimatedCaloriesBurned = 0,
                                        workoutTimerSeconds = 0L,
                                        isWorkoutTimerRunning = false,
                                        restTimerSeconds = 0,
                                        isRestTimerRunning = false
                                    )
                                }

                                // Refresh Today's workouts and analytics immediately (Issue 6)
                                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                loadGymWorkouts(userId = userId, email = email, date = todayStr)
                                loadGymAnalytics(userId = userId, email = email, date = todayStr)
                                if (!email.isNullOrBlank()) {
                                    loadWorkoutSessions(email)
                                    loadGymProgress(email)
                                }
                                onSuccess?.invoke()
                            }
                            is Resource.Error -> {
                                _uiState.update {
                                    it.copy(
                                        isSavingWorkout = false,
                                        workoutErrorMessage = res.message ?: "Failed to save workout session"
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingWorkout = false,
                        workoutErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)
                    )
                }
            } finally {
                _uiState.update { it.copy(isSavingWorkout = false) }
            }
        }
    }

    // Issue 6: Load & Delete Workout Sessions
    fun loadGymWorkouts(userId: Int? = null, email: String? = null, date: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isWorkoutsLoading = true) }
            try {
                withTimeoutOrNull(30_000L) {
                    repository.getGymWorkouts(userId = userId, email = email, date = date).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isWorkoutsLoading = true) }
                            is Resource.Success -> {
                                val filteredWorkouts = (res.data ?: emptyList()).map { workout ->
                                    val completedExercises = workout.exercises.map { exercise ->
                                        exercise.copy(sets = exercise.sets.filter { it.isCompleted })
                                    }.filter { it.sets.isNotEmpty() }
                                    workout.copy(exercises = completedExercises)
                                }
                                _uiState.update {
                                    it.copy(
                                        todayWorkouts = filteredWorkouts,
                                        isWorkoutsLoading = false
                                    )
                                }
                            }
                            is Resource.Error -> {
                                _uiState.update { it.copy(isWorkoutsLoading = false) }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isWorkoutsLoading = false) }
            }
        }
    }

    fun deleteGymWorkout(workoutId: Int, userId: Int? = null, email: String? = null) {
        viewModelScope.launch {
            try {
                withTimeoutOrNull(30_000L) {
                    repository.deleteGymWorkout(id = workoutId, userId = userId, email = email).collect { res ->
                        when (res) {
                            is Resource.Loading -> {}
                            is Resource.Success -> {
                                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                loadGymWorkouts(userId = userId, email = email, date = todayStr)
                                loadGymAnalytics(userId = userId, email = email, date = _uiState.value.selectedAnalyticsDate)
                            }
                            is Resource.Error -> {
                                _uiState.update { it.copy(workoutErrorMessage = res.message) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(workoutErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)) }
            }
        }
    }

    // =========================================================================
    // Nutrition Tab Logic (Issue 4, 5)
    // =========================================================================

    fun setProteinTargetMode(mode: String) {
        _uiState.update { it.copy(proteinTargetMode = mode) }
        prefs?.edit()?.putString("key_protein_mode", mode)?.apply()
        refreshNutritionWithCurrentTargets()
    }

    fun setBodyWeightMultiplier(multiplier: Float) {
        _uiState.update { it.copy(bodyWeightMultiplier = multiplier) }
        prefs?.edit()?.putFloat("key_protein_multiplier", multiplier)?.apply()
        refreshNutritionWithCurrentTargets()
    }

    fun setCustomTargets(proteinG: Float, carbsG: Float, fatsG: Float, calories: Int) {
        _uiState.update {
            it.copy(
                proteinTargetMode = "CUSTOM",
                customProteinTargetG = proteinG,
                customCarbsTargetG = carbsG,
                customFatsTargetG = fatsG,
                customCaloriesTarget = calories
            )
        }
        prefs?.edit()
            ?.putString("key_protein_mode", "CUSTOM")
            ?.putFloat("key_custom_protein", proteinG)
            ?.putFloat("key_custom_carbs", carbsG)
            ?.putFloat("key_custom_fats", fatsG)
            ?.putInt("key_custom_calories", calories)
            ?.apply()
        refreshNutritionWithCurrentTargets()
    }

    fun setBodyWeight(weightKg: Float) {
        if (weightKg > 0f) {
            _uiState.update { it.copy(bodyWeightKg = weightKg) }
            prefs?.edit()?.putFloat("key_body_weight", weightKg)?.apply()
            refreshNutritionWithCurrentTargets()
        }
    }

    fun refreshNutritionWithCurrentTargets() {
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        loadGymNutrition(
            userId = currentUserId,
            email = currentUserEmail,
            date = todayStr,
            targetCalories = _uiState.value.activeCaloriesTarget,
            targetProtein = _uiState.value.activeProteinTargetG,
            targetCarbs = _uiState.value.activeCarbsTargetG,
            targetFats = _uiState.value.activeFatsTargetG
        )
    }

    fun updateFoodInputs(
        mealType: String? = null,
        description: String? = null,
        calories: String? = null,
        protein: String? = null,
        carbs: String? = null,
        fats: String? = null
    ) {
        _uiState.update {
            it.copy(
                selectedMealType = mealType ?: it.selectedMealType,
                foodDescriptionInput = description ?: it.foodDescriptionInput,
                manualCaloriesInput = calories ?: it.manualCaloriesInput,
                manualProteinInput = protein ?: it.manualProteinInput,
                manualCarbsInput = carbs ?: it.manualCarbsInput,
                manualFatsInput = fats ?: it.manualFatsInput
            )
        }
    }

    fun analyzeAndLogNutrition(
        userId: Int? = null,
        email: String? = null,
        saveManually: Boolean = false,
        onSuccess: (() -> Unit)? = null
    ) {
        val state = _uiState.value
        val desc = state.foodDescriptionInput.trim()
        if (desc.isBlank()) {
            _uiState.update { it.copy(nutritionErrorMessage = "Please enter food name and quantity.") }
            return
        }

        val cal = state.manualCaloriesInput.trim().toIntOrNull()
        val prot = state.manualProteinInput.trim().toFloatOrNull()
        val carb = state.manualCarbsInput.trim().toFloatOrNull()
        val fat = state.manualFatsInput.trim().toFloatOrNull()
        val localAnalysis = if (!saveManually) IfctUsdaNutritionEngine.analyzeMultiItemMeal(desc) else null

        fun applyOfflineNutritionFallback(errorMsg: String?) {
            if (localAnalysis != null && localAnalysis.matchedCount > 0 && localAnalysis.calories >= 0) {
                val nowTime = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
                val offlineEntry = GymNutritionLogDto(
                    id = -(System.currentTimeMillis() % Int.MAX_VALUE).toInt().coerceAtLeast(1),
                    mealType = state.selectedMealType,
                    foodDescription = desc,
                    calories = cal ?: localAnalysis.calories,
                    proteinG = prot ?: localAnalysis.proteinGrams,
                    carbsG = carb ?: localAnalysis.carbsGrams,
                    fatsG = fat ?: localAnalysis.fatGrams,
                    aiFeedback = "Calculated offline via ${localAnalysis.primarySource}: ${localAnalysis.breakdownLabel}",
                    source = localAnalysis.primarySource,
                    timeFormatted = nowTime
                )
                _uiState.update { cur ->
                    val existing = cur.todayNutrition ?: GymNutritionResponse(
                        success = true,
                        date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                        targetCalories = cur.activeCaloriesTarget,
                        targetProtein = cur.activeProteinTargetG,
                        targetCarbs = cur.activeCarbsTargetG,
                        targetFats = cur.activeFatsTargetG
                    )
                    val updatedMeals = listOf(offlineEntry) + existing.meals
                    cur.copy(
                        isAnalyzingNutrition = false,
                        foodDescriptionInput = "",
                        manualCaloriesInput = "",
                        manualProteinInput = "",
                        manualCarbsInput = "",
                        manualFatsInput = "",
                        todayNutrition = existing.copy(
                            totalCalories = updatedMeals.sumOf { it.calories },
                            totalProtein = updatedMeals.sumOf { it.proteinG.toDouble() }.toFloat(),
                            totalCarbs = updatedMeals.sumOf { it.carbsG.toDouble() }.toFloat(),
                            totalFats = updatedMeals.sumOf { it.fatsG.toDouble() }.toFloat(),
                            meals = updatedMeals
                        ),
                        nutritionSuccessMessage = "Logged locally (${localAnalysis.primarySource})",
                        nutritionErrorMessage = null
                    )
                }
                onSuccess?.invoke()
            } else {
                _uiState.update {
                    it.copy(
                        isAnalyzingNutrition = false,
                        nutritionErrorMessage = errorMsg ?: "Failed to log meal."
                    )
                }
            }
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingNutrition = true,
                    nutritionErrorMessage = null,
                    nutritionSuccessMessage = null
                )
            }
            try {
                val req = LogNutritionRequest(
                    userId = userId,
                    email = email,
                    mealType = state.selectedMealType,
                    foodDescription = desc,
                    calories = cal,
                    proteinG = prot,
                    carbsG = carb,
                    fatsG = fat,
                    saveManually = saveManually
                )

                withTimeoutOrNull(60_000L) {
                    repository.analyzeAndLogNutrition(req).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isAnalyzingNutrition = true) }
                            is Resource.Success -> {
                                val msg = if (saveManually) "Meal saved manually!" else "Meal logged with AI macro analysis!"
                                _uiState.update {
                                    it.copy(
                                        isAnalyzingNutrition = false,
                                        foodDescriptionInput = "",
                                        manualCaloriesInput = "",
                                        manualProteinInput = "",
                                        manualCarbsInput = "",
                                        manualFatsInput = "",
                                        nutritionSuccessMessage = msg,
                                        nutritionErrorMessage = null
                                    )
                                }
                                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                loadGymNutrition(userId = userId, email = email, date = todayStr)
                                loadWeeklyNutritionTrend(userId = userId, email = email, date = todayStr)
                                loadGymAnalytics(userId = userId, email = email, date = todayStr)
                                onSuccess?.invoke()
                            }
                            is Resource.Error -> {
                                applyOfflineNutritionFallback(res.message)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                applyOfflineNutritionFallback(ApiConstants.resolveNetworkErrorMessage(e))
            } finally {
                _uiState.update { it.copy(isAnalyzingNutrition = false) }
            }
        }
    }

    fun selectNutritionTrendMetric(metric: NutritionTrendMetric) {
        _uiState.update { it.copy(selectedWeeklyNutritionMetric = metric) }
    }

    fun selectWeeklyTrendDate(date: String?) {
        _uiState.update { it.copy(selectedWeeklyTrendDate = date) }
    }

    fun loadWeeklyNutritionTrend(
        userId: Int? = null,
        email: String? = null,
        date: String? = null,
        targetCalories: Int? = null,
        targetProtein: Float? = null,
        targetCarbs: Float? = null,
        targetFats: Float? = null
    ) {
        val uid = userId ?: currentUserId
        val em = email ?: currentUserEmail
        val activeCal = targetCalories ?: _uiState.value.activeCaloriesTarget
        val activeProt = targetProtein ?: _uiState.value.activeProteinTargetG
        val activeCarbs = targetCarbs ?: _uiState.value.activeCarbsTargetG
        val activeFats = targetFats ?: _uiState.value.activeFatsTargetG

        viewModelScope.launch {
            _uiState.update { it.copy(isWeeklyNutritionLoading = true) }
            try {
                withTimeoutOrNull(30_000L) {
                    repository.getWeeklyNutritionTrend(
                        userId = uid,
                        email = em,
                        date = date,
                        targetCalories = activeCal,
                        targetProtein = activeProt,
                        targetCarbs = activeCarbs,
                        targetFats = activeFats
                    ).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isWeeklyNutritionLoading = true) }
                            is Resource.Success -> {
                                val trendData = res.data
                                _uiState.update { current ->
                                    val fallbackDate = trendData?.days?.find { it.isToday }?.date
                                        ?: trendData?.days?.lastOrNull()?.date
                                    current.copy(
                                        isWeeklyNutritionLoading = false,
                                        weeklyNutritionTrend = trendData,
                                        weeklyNutritionErrorMessage = null,
                                        selectedWeeklyTrendDate = current.selectedWeeklyTrendDate ?: fallbackDate
                                    )
                                }
                            }
                            is Resource.Error -> {
                                _uiState.update {
                                    it.copy(
                                        isWeeklyNutritionLoading = false,
                                        weeklyNutritionErrorMessage = res.message
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isWeeklyNutritionLoading = false,
                        weeklyNutritionErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)
                    )
                }
            } finally {
                _uiState.update { it.copy(isWeeklyNutritionLoading = false) }
            }
        }
    }

    fun loadGymNutrition(
        userId: Int? = null,
        email: String? = null,
        date: String? = null,
        targetCalories: Int? = null,
        targetProtein: Float? = null,
        targetCarbs: Float? = null,
        targetFats: Float? = null
    ) {
        val uid = userId ?: currentUserId
        val em = email ?: currentUserEmail
        val activeCal = targetCalories ?: _uiState.value.activeCaloriesTarget
        val activeProt = targetProtein ?: _uiState.value.activeProteinTargetG
        val activeCarbs = targetCarbs ?: _uiState.value.activeCarbsTargetG
        val activeFats = targetFats ?: _uiState.value.activeFatsTargetG

        loadWeeklyNutritionTrend(
            userId = uid,
            email = em,
            date = date,
            targetCalories = activeCal,
            targetProtein = activeProt,
            targetCarbs = activeCarbs,
            targetFats = activeFats
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isNutritionLoading = true) }
            try {
                withTimeoutOrNull(30_000L) {
                    repository.getGymNutrition(
                        userId = uid,
                        email = em,
                        date = date,
                        targetCalories = activeCal,
                        targetProtein = activeProt,
                        targetCarbs = activeCarbs,
                        targetFats = activeFats
                    ).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isNutritionLoading = true) }
                            is Resource.Success -> {
                                _uiState.update { current ->
                                    val updatedNutrition = res.data?.copy(
                                        targetCalories = activeCal,
                                        targetProtein = activeProt,
                                        targetCarbs = activeCarbs,
                                        targetFats = activeFats
                                    )
                                    current.copy(
                                        isNutritionLoading = false,
                                        todayNutrition = updatedNutrition,
                                        nutritionErrorMessage = null
                                    )
                                }
                            }
                            is Resource.Error -> {
                                _uiState.update {
                                    it.copy(
                                        isNutritionLoading = false,
                                        nutritionErrorMessage = res.message
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isNutritionLoading = false,
                        nutritionErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)
                    )
                }
            } finally {
                _uiState.update { it.copy(isNutritionLoading = false) }
            }
        }
    }

    fun deleteGymNutrition(mealId: Int, userId: Int? = null, email: String? = null) {
        viewModelScope.launch {
            try {
                withTimeoutOrNull(30_000L) {
                    repository.deleteGymNutrition(id = mealId, userId = userId, email = email).collect { res ->
                        when (res) {
                            is Resource.Loading -> {}
                            is Resource.Success -> {
                                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                loadGymNutrition(userId = userId, email = email, date = todayStr)
                                loadWeeklyNutritionTrend(userId = userId, email = email, date = todayStr)
                                loadGymAnalytics(userId = userId, email = email, date = _uiState.value.selectedAnalyticsDate)
                            }
                            is Resource.Error -> {
                                _uiState.update { it.copy(nutritionErrorMessage = res.message) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(nutritionErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)) }
            }
        }
    }

    // =========================================================================
    // Analytics Tab Logic (Issue 7 Day-to-Day)
    // =========================================================================

    fun selectAnalyticsDate(date: String, userId: Int? = null, email: String? = null) {
        _uiState.update { it.copy(selectedAnalyticsDate = date) }
        loadGymAnalytics(userId = userId, email = email, date = date)
    }

    fun changeAnalyticsDay(offsetDays: Int, userId: Int? = null, email: String? = null) {
        val currentStr = _uiState.value.selectedAnalyticsDate.ifBlank {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val curDate = try { sdf.parse(currentStr) ?: Date() } catch (_: Exception) { Date() }
        val cal = Calendar.getInstance().apply {
            time = curDate
            add(Calendar.DAY_OF_YEAR, offsetDays)
        }
        val newDateStr = sdf.format(cal.time)
        selectAnalyticsDate(newDateStr, userId = userId, email = email)
    }

    fun loadGymAnalytics(userId: Int? = null, email: String? = null, date: String? = null) {
        val targetDate = date ?: _uiState.value.selectedAnalyticsDate.ifBlank {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyticsLoading = true) }
            try {
                withTimeoutOrNull(30_000L) {
                    repository.getGymAnalytics(userId = userId, email = email, date = targetDate).collect { res ->
                        when (res) {
                            is Resource.Loading -> _uiState.update { it.copy(isAnalyticsLoading = true) }
                            is Resource.Success -> {
                                _uiState.update {
                                    it.copy(
                                        isAnalyticsLoading = false,
                                        analyticsData = res.data,
                                        analyticsErrorMessage = null
                                    )
                                }
                            }
                            is Resource.Error -> {
                                _uiState.update {
                                    it.copy(
                                        isAnalyticsLoading = false,
                                        analyticsErrorMessage = res.message
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyticsLoading = false,
                        analyticsErrorMessage = ApiConstants.resolveNetworkErrorMessage(e)
                    )
                }
            } finally {
                _uiState.update { it.copy(isAnalyticsLoading = false) }
            }
        }
    }

    fun clearMessages() {
        _uiState.update {
            it.copy(
                saveWorkoutSuccessMessage = null,
                workoutErrorMessage = null,
                nutritionSuccessMessage = null,
                nutritionErrorMessage = null,
                analyticsErrorMessage = null,
                globalMessage = null
            )
        }
    }

    // =========================================================================
    // Legacy Methods for Backward Compatibility
    // =========================================================================

    fun loadSplits() {
        viewModelScope.launch {
            _splitsState.value = SplitsUiState(isLoading = true)
            try {
                repository.getSplits().collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _splitsState.value = SplitsUiState(isLoading = true)
                        is Resource.Success -> _splitsState.value = SplitsUiState(splits = resource.data ?: emptyList())
                        is Resource.Error -> _splitsState.value = SplitsUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _splitsState.value = SplitsUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun loadExercises(email: String) {
        viewModelScope.launch {
            _exercisesState.value = ExercisesUiState(isLoading = true)
            try {
                repository.getExercises(email).collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _exercisesState.value = ExercisesUiState(isLoading = true)
                        is Resource.Success -> _exercisesState.value = ExercisesUiState(exercises = resource.data ?: emptyList())
                        is Resource.Error -> _exercisesState.value = ExercisesUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _exercisesState.value = ExercisesUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun addCustomExercise(
        email: String,
        name: String,
        targetMuscle: String,
        defaultWeightKg: Float,
        defaultReps: Int,
        notes: String = ""
    ) {
        viewModelScope.launch {
            _addExerciseState.value = AddExerciseUiState(isLoading = true)
            try {
                val req = CreateExerciseRequest(
                    email = email,
                    name = name,
                    targetMuscle = targetMuscle,
                    defaultWeightKg = defaultWeightKg,
                    defaultReps = defaultReps,
                    notes = notes
                )
                repository.addCustomExercise(req).collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _addExerciseState.value = AddExerciseUiState(isLoading = true)
                        is Resource.Success -> {
                            _addExerciseState.value = AddExerciseUiState(
                                isSuccess = true,
                                createdExercise = resource.data
                            )
                            loadExercises(email)
                        }
                        is Resource.Error -> _addExerciseState.value = AddExerciseUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _addExerciseState.value = AddExerciseUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun loadWorkoutSessions(email: String) {
        viewModelScope.launch {
            _sessionsState.value = WorkoutSessionsUiState(isLoading = true)
            try {
                repository.getWorkoutSessions(email).collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _sessionsState.value = WorkoutSessionsUiState(isLoading = true)
                        is Resource.Success -> _sessionsState.value = WorkoutSessionsUiState(sessions = resource.data ?: emptyList())
                        is Resource.Error -> _sessionsState.value = WorkoutSessionsUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _sessionsState.value = WorkoutSessionsUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun saveWorkoutSession(session: WorkoutSession, email: String) {
        viewModelScope.launch {
            _saveSessionState.value = SaveWorkoutSessionUiState(isLoading = true)
            try {
                val req = session.toSaveRequest(email)
                repository.saveWorkoutSession(req).collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _saveSessionState.value = SaveWorkoutSessionUiState(isLoading = true)
                        is Resource.Success -> {
                            _saveSessionState.value = SaveWorkoutSessionUiState(
                                isSuccess = true,
                                sessionId = resource.data?.sessionId
                            )
                            val split = when (session.split) {
                                com.simats.vitalsync.data.WorkoutSplit.PUSH -> "Push"
                                com.simats.vitalsync.data.WorkoutSplit.PULL -> "Pull"
                                com.simats.vitalsync.data.WorkoutSplit.LEGS -> "Legs"
                                else -> _uiState.value.selectedSplit
                            }
                            uncheckAllSetsInSplit(split)
                            resetWorkoutTimer()
                            resetRestTimerToReady()
                            _uiState.update {
                                it.copy(
                                    totalVolumeKg = 0f,
                                    totalSetsCompleted = 0,
                                    estimatedCaloriesBurned = 0,
                                    workoutTimerSeconds = 0L,
                                    isWorkoutTimerRunning = false,
                                    restTimerSeconds = 0,
                                    isRestTimerRunning = false
                                )
                            }
                            loadWorkoutSessions(email)
                            loadGymProgress(email)
                        }
                        is Resource.Error -> _saveSessionState.value = SaveWorkoutSessionUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _saveSessionState.value = SaveWorkoutSessionUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun loadGymProgress(email: String) {
        viewModelScope.launch {
            _progressState.value = GymProgressUiState(isLoading = true)
            try {
                repository.getGymProgress(email).collect { resource ->
                    when (resource) {
                        is Resource.Loading -> _progressState.value = GymProgressUiState(isLoading = true)
                        is Resource.Success -> _progressState.value = GymProgressUiState(progress = resource.data)
                        is Resource.Error -> _progressState.value = GymProgressUiState(errorMessage = resource.message)
                    }
                }
            } catch (e: Exception) {
                _progressState.value = GymProgressUiState(errorMessage = ApiConstants.resolveNetworkErrorMessage(e))
            }
        }
    }

    fun resetState() {
        initJob?.cancel()
        workoutTimerJob?.cancel()
        restTimerJob?.cancel()
        initializedIdentityKey = null
        lastWorkoutsSyncMs = 0L
        lastNutritionSyncMs = 0L
        lastAnalyticsSyncMs = 0L
        _splitExercises.value = emptyMap()
        _uiState.value = GymUiState()
        _splitsState.value = SplitsUiState()
        _exercisesState.value = ExercisesUiState()
        _addExerciseState.value = AddExerciseUiState()
        _sessionsState.value = WorkoutSessionsUiState()
        _saveSessionState.value = SaveWorkoutSessionUiState()
        _progressState.value = GymProgressUiState()
    }
}
