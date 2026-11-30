package com.simats.vitalsync.ui.activity

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun RunningTrackingScreen(
    modifier: Modifier = Modifier,
    targetGoalTab: String = "Distance",
    targetMinutes: Int = 30,
    targetDistanceKm: Float = 5.0f,
    userWeightKg: Float = 70.0f,
    onBackClick: () -> Unit = {},
    onFinishTracking: () -> Unit = {},
    onFinishTrackingWithData: ((durationSeconds: Int, distanceKm: Float, caloriesBurned: Int, avgPace: String, avgHeartRate: Int?, steps: Int) -> Unit)? = null
) {
    WalkRunTrackingScreen(
        activityMode = "Running",
        modifier = modifier,
        targetGoalTab = targetGoalTab,
        targetMinutes = targetMinutes,
        targetDistanceKm = targetDistanceKm,
        userWeightKg = userWeightKg,
        onBackClick = onBackClick,
        onFinishTracking = onFinishTracking,
        onFinishTrackingWithData = onFinishTrackingWithData
    )
}
