package com.simats.vitalsync.ui.activity

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simats.vitalsync.data.ActivitySessionRecord
import com.simats.vitalsync.data.FitnessRepository
import com.simats.vitalsync.data.sensor.GpsSignalStatus
import com.simats.vitalsync.data.sensor.NominatimPlace
import com.simats.vitalsync.data.sensor.OsmRoutingService
import com.simats.vitalsync.data.sensor.WorkoutTrackingService
import com.simats.vitalsync.data.sensor.isDeviceLocationEnabled
import com.simats.vitalsync.ui.theme.CarbonDarkAccent
import com.simats.vitalsync.ui.theme.CarbonDarkBackground
import com.simats.vitalsync.ui.theme.CarbonDarkBorder
import com.simats.vitalsync.ui.theme.CarbonDarkSurface
import com.simats.vitalsync.ui.theme.CarbonDarkSurfaceVariant
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

/**
 * Unified Strava-Style Live Route Tracking Screen for Walking and Running.
 * Reuses the exact working osmdroid map renderer, high-DPI retina scaling,
 * continuous route breadcrumbs, heading-rotated cursor, and zero-API-key destination search.
 */
@Composable
fun WalkRunTrackingScreen(
    activityMode: String, // "Walking" or "Running"
    modifier: Modifier = Modifier,
    targetGoalTab: String = "Distance",
    targetMinutes: Int = 30,
    targetDistanceKm: Float = if (activityMode.equals("Running", ignoreCase = true)) 5.0f else 3.0f,
    userWeightKg: Float = 70.0f,
    onBackClick: () -> Unit = {},
    onFinishTracking: () -> Unit = {},
    onFinishTrackingWithData: ((durationSeconds: Int, distanceKm: Float, caloriesBurned: Int, avgPace: String, avgHeartRate: Int?, steps: Int) -> Unit)? = null
) {
    val isDark = MaterialTheme.colorScheme.background == CarbonDarkBackground
    val isRunning = activityMode.equals("Running", ignoreCase = true)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val workoutEngine = remember { WorkoutTrackingService.getInstance(context) }
    val repository = remember { FitnessRepository.getInstance(context) }
    val telemetry by workoutEngine.telemetry.collectAsState()

    // Initialize osmdroid configuration once with optimized caching and language negotiation
    rememberOsmdroidConfiguration()

    // Permission and GPS state
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var isGpsEnabled by remember { mutableStateOf(isDeviceLocationEnabled(context)) }
    var showGpsPromptDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val fine = perms[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarse = perms[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        hasLocationPermission = fine || coarse
        if (hasLocationPermission) {
            workoutEngine.startLocationUpdates()
        }
    }

    // Periodic & Event-driven continuous location state check (every 1 second)
    LaunchedEffect(activityMode, targetGoalTab, targetMinutes, targetDistanceKm, userWeightKg) {
        workoutEngine.prepareWorkout(
            activityType = activityMode,
            targetType = targetGoalTab,
            targetMinutes = targetMinutes,
            targetDistanceKm = targetDistanceKm,
            userWeightKg = userWeightKg
        )
        val initGps = isDeviceLocationEnabled(context)
        isGpsEnabled = initGps
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else if (initGps) {
            workoutEngine.startLocationUpdates()
        }
        while (isActive) {
            val enabled = isDeviceLocationEnabled(context)
            if (isGpsEnabled != enabled) {
                isGpsEnabled = enabled
                if (!enabled) {
                    workoutEngine.stopLocationUpdates()
                } else if (hasLocationPermission) {
                    workoutEngine.startLocationUpdates()
                }
            }
            delay(1000L)
        }
    }

    // Navigation Tab & Session History state
    var selectedScreenTab by remember { mutableIntStateOf(0) }
    var sessionRecords by remember { mutableStateOf(repository.getActivitySessionRecords()) }

    // Map and Overlay references
    var isCameraFollowing by remember { mutableStateOf(true) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var isMapFullscreen by remember { mutableStateOf(false) }
    var currentMapZoom by remember { mutableDoubleStateOf(17.0) }

    val routePolylineRef = remember { mutableStateOf<Polyline?>(null) }
    val targetGuidePolylineRef = remember { mutableStateOf<Polyline?>(null) }
    val startMarkerRef = remember { mutableStateOf<Marker?>(null) }
    val riderMarkerRef = remember { mutableStateOf<Marker?>(null) }
    val targetMarkerRef = remember { mutableStateOf<Marker?>(null) }

    val darkMapColorFilter = rememberDarkMapColorFilter()

    // Compass and Rotation Sensor Listener for Directional Heading Marker
    val currentTelemetry by rememberUpdatedState(telemetry)
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    var smoothedMarkerHeading by remember { mutableFloatStateOf(0f) }

    DisposableEffect(sensorManager) {
        if (sensorManager == null) return@DisposableEffect onDispose {}

        @Suppress("DEPRECATION")
        val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ORIENTATION)

        val listener = object : SensorEventListener {
            private val rotationMatrix = FloatArray(9)
            private val orientationValues = FloatArray(3)
            private var internalSmoothed = 0f
            private var lastUpdateMs = 0L

            override fun onSensorChanged(event: SensorEvent) {
                val now = System.currentTimeMillis()
                val rawAzimuth = if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    SensorManager.getOrientation(rotationMatrix, orientationValues)
                    var deg = Math.toDegrees(orientationValues[0].toDouble()).toFloat()
                    if (deg < 0f) deg += 360f
                    deg
                } else {
                    event.values[0]
                }

                val tel = currentTelemetry
                val targetHeading = if (tel.currentSpeedKmH >= 2.0f) {
                    tel.currentBearing
                } else {
                    rawAzimuth
                }

                var diff = (targetHeading - internalSmoothed) % 360f
                if (diff > 180f) diff -= 360f
                if (diff < -180f) diff += 360f

                if (now - lastUpdateMs > 50L && kotlin.math.abs(diff) > 0.8f) {
                    internalSmoothed = (internalSmoothed + diff * 0.25f + 360f) % 360f
                    lastUpdateMs = now

                    riderMarkerRef.value?.let { riderM ->
                        riderM.rotation = internalSmoothed
                        mapViewRef?.invalidate()
                    }
                    if (kotlin.math.abs(smoothedMarkerHeading - internalSmoothed) > 4.0f) {
                        smoothedMarkerHeading = internalSmoothed
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        rotSensor?.let {
            sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    // Lifecycle observer for MapView pause/resume/cleanup
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val enabled = isDeviceLocationEnabled(context)
                    isGpsEnabled = enabled
                    if (enabled && hasLocationPermission) {
                        workoutEngine.startLocationUpdates()
                    }
                    mapViewRef?.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    mapViewRef?.onPause()
                }
                Lifecycle.Event.ON_DESTROY -> {
                    if (workoutEngine.telemetry.value.isTracking) {
                        workoutEngine.stopWorkout()
                    } else {
                        workoutEngine.stopLocationUpdates()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (workoutEngine.telemetry.value.isTracking) {
                workoutEngine.stopWorkout()
            } else {
                workoutEngine.stopLocationUpdates()
            }
        }
    }

    // Destination Search & Routing State
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<NominatimPlace>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    val targetRoutePoints = remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    val routeEstimatedDistanceMeters = remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        delay(400)
        isSearching = true
        searchResults = OsmRoutingService.searchPlaces(q)
        isSearching = false
    }

    fun selectAndRouteToTarget(targetLat: Double, targetLng: Double) {
        isCameraFollowing = false
        workoutEngine.setTargetDestination(targetLat, targetLng)
        searchQuery = ""
        searchResults = emptyList()

        val curLat = telemetry.currentLatitude ?: 13.0827
        val curLng = telemetry.currentLongitude ?: 80.2707

        coroutineScope.launch {
            val result = OsmRoutingService.fetchCyclingRoute(curLat, curLng, targetLat, targetLng)
            targetRoutePoints.value = result.points
            routeEstimatedDistanceMeters.value = result.distanceMeters

            mapViewRef?.let { mv ->
                val p1 = GeoPoint(curLat, curLng)
                val p2 = GeoPoint(targetLat, targetLng)
                fitMapToPoints(mv, p1, p2)
                mv.invalidate()
            }
        }
    }

    fun clearTarget() {
        workoutEngine.clearTargetDestination()
        targetRoutePoints.value = emptyList()
        routeEstimatedDistanceMeters.value = null
        searchQuery = ""
        searchResults = emptyList()
        mapViewRef?.invalidate()
    }

    // Back handlers
    BackHandler(enabled = isMapFullscreen) {
        mapViewRef?.let { currentMapZoom = it.zoomLevelDouble }
        isMapFullscreen = false
    }

    var showFinishConfirmDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = !isMapFullscreen) {
        if (telemetry.isTracking && telemetry.durationSeconds > 10) {
            showFinishConfirmDialog = true
        } else {
            workoutEngine.stopWorkout()
            onBackClick()
        }
    }

    val currentGeoPoint = remember(telemetry.currentLatitude, telemetry.currentLongitude) {
        val lat = telemetry.currentLatitude
        val lng = telemetry.currentLongitude
        if (lat != null && lng != null) GeoPoint(lat, lng) else null
    }

    val routeGeoPoints = remember(telemetry.routeCoordinates) {
        telemetry.routeCoordinates.map { GeoPoint(it.latitude, it.longitude) }
    }

    val isLocationOff = !isGpsEnabled || !hasLocationPermission
    val effectiveGpsStatus = if (!isGpsEnabled) GpsSignalStatus.DISABLED
        else if (!hasLocationPermission) GpsSignalStatus.NO_PERMISSION
        else telemetry.gpsSignalStatus

    val animatedGoalProgress by animateFloatAsState(
        targetValue = telemetry.progressRatio,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "GoalProgressAnimation"
    )

    // Fullscreen Map Mode
    if (isMapFullscreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            OsmMapViewContent(
                modifier = Modifier.fillMaxSize(),
                isDark = isDark,
                isFullscreen = true,
                currentGeoPoint = currentGeoPoint,
                telemetry = telemetry,
                isLocationOff = isLocationOff,
                effectiveGpsStatus = effectiveGpsStatus,
                hasLocationPermission = hasLocationPermission,
                isGpsEnabled = isGpsEnabled,
                isCameraFollowing = isCameraFollowing,
                onCameraFollowingChange = { isCameraFollowing = it },
                routeEstimatedDistanceMeters = routeEstimatedDistanceMeters.value,
                targetRoutePoints = targetRoutePoints.value,
                smoothedMarkerHeading = smoothedMarkerHeading,
                currentMapZoom = currentMapZoom,
                onZoomChange = { currentMapZoom = it },
                darkMapColorFilter = darkMapColorFilter,
                routeGeoPoints = routeGeoPoints,
                routePolylineRef = routePolylineRef,
                targetGuidePolylineRef = targetGuidePolylineRef,
                startMarkerRef = startMarkerRef,
                riderMarkerRef = riderMarkerRef,
                targetMarkerRef = targetMarkerRef,
                onSelectAndRouteToTarget = { lat, lng -> selectAndRouteToTarget(lat, lng) },
                onClearTarget = { clearTarget() },
                onExitFullscreen = {
                    mapViewRef?.let { currentMapZoom = it.zoomLevelDouble }
                    isMapFullscreen = false
                },
                onPromptLocation = {
                    if (!hasLocationPermission) {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    } else if (!isGpsEnabled) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        } catch (_: Exception) {}
                    }
                },
                onMapViewReady = { mv -> mapViewRef = mv },
                hudBadgeContent = {
                    // Strava Pace HUD Badge in Fullscreen
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                            .border(1.dp, if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isRunning) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.AutoMirrored.Rounded.DirectionsWalk,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Pace: ${telemetry.currentPace}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }
                    }
                }
            )
        }
        return
    }

    // Standard Tracking View
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Close Button + Activity Title
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    IconButton(
                        onClick = {
                            if (telemetry.isTracking && telemetry.durationSeconds > 10) {
                                showFinishConfirmDialog = true
                            } else {
                                workoutEngine.stopWorkout()
                                onBackClick()
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            modifier = Modifier.size(20.dp),
                            tint = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = activityMode,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Right: Interactive GPS Status Pill + Auto-Pause Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Interactive GPS Signal Status Pill
                    GpsStatusBadge(
                        status = effectiveGpsStatus,
                        hasPermission = hasLocationPermission,
                        isDark = isDark,
                        onPromptClick = {
                            if (!hasLocationPermission) {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else if (!isGpsEnabled) {
                                showGpsPromptDialog = true
                            }
                        }
                    )

                    // Smart Auto-Pause Toggle Pill (clean single-line tag)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (telemetry.isAutoPauseEnabled) {
                                    if (isDark) Color(0xFF1B382B) else Color(0xFFE6F4EA)
                                } else {
                                    if (isDark) Color(0xFF1E2830) else Color(0xFFF1F5F9)
                                }
                            )
                            .border(
                                1.dp,
                                if (telemetry.isAutoPauseEnabled) {
                                    if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                                } else {
                                    if (isDark) CarbonDarkBorder else Color(0xFFCBD5E1)
                                },
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                workoutEngine.setAutoPauseEnabled(!telemetry.isAutoPauseEnabled)
                            }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (telemetry.isAutoPauseEnabled) "Auto-Pause ON" else "Auto-Pause OFF",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (telemetry.isAutoPauseEnabled) {
                                if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                            } else {
                                if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Navigation Tabs: Live Map & Tracking vs Overall Statistics
            TabRow(
                selectedTabIndex = selectedScreenTab,
                containerColor = if (isDark) CarbonDarkSurface else Color(0xFFF1F5F9),
                contentColor = if (isDark) Color(0xFF34D399) else VitalTealDark,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        Modifier.tabIndicatorOffset(tabPositions[selectedScreenTab]),
                        color = if (isDark) Color(0xFF34D399) else VitalTealDark
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
            ) {
                Tab(
                    selected = selectedScreenTab == 0,
                    onClick = { selectedScreenTab = 0 },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Map,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isRunning) "Live Map & Run" else "Live Map & Walk",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                )
                Tab(
                    selected = selectedScreenTab == 1,
                    onClick = {
                        sessionRecords = repository.getActivitySessionRecords()
                        selectedScreenTab = 1
                    },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Overall Statistics",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (selectedScreenTab == 0) {
                // Device GPS Off Reminder Card: Only show when device location is truly off or permission missing
                if (isLocationOff) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDark) Color(0xFF3B1D1D) else Color(0xFFFEF2F2)
                        ),
                        border = BorderStroke(1.dp, if (isDark) Color(0xFFEF4444) else Color(0xFFFCA5A5))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isDark) Color(0xFF5F2120) else Color(0xFFFEE2E2)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GpsOff,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (!hasLocationPermission) "Location Permission Required" else "Location / GPS is Turned Off",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (!hasLocationPermission) {
                                        "Grant location permission to record your route, live pace, and distance."
                                    } else if (telemetry.isTracking) {
                                        "GPS tracking paused. Turn on Location to resume tracking your route and pace."
                                    } else {
                                        "Turn on device location to record your route, live pace, and distance."
                                    },
                                    fontSize = 11.5.sp,
                                    color = if (isDark) Color(0xFFE2E8F0) else Color(0xFF475569),
                                    lineHeight = 15.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = {
                                        if (!hasLocationPermission) {
                                            permissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        } else {
                                            try {
                                                val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                context.startActivity(intent)
                                            } catch (_: Exception) {}
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isDark) Color(0xFFDC2626) else Color(0xFFEF4444),
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text(
                                        text = if (!hasLocationPermission) "Grant Permission" else "Open Location Settings",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                // Destination Search Bar
                Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDark) Color(0xFF161B20) else Color(0xFFF1F5F9))
                    .border(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search Destination",
                        tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        cursorBrush = SolidColor(VitalPrimaryMint),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontSize = 13.sp,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (searchResults.isNotEmpty()) {
                                val top = searchResults.first()
                                selectAndRouteToTarget(top.latitude, top.longitude)
                            }
                        }),
                        decorationBox = { innerTextField ->
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search destination / place...",
                                    fontSize = 13.sp,
                                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8)
                                )
                            }
                            innerTextField()
                        }
                    )
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = VitalPrimaryMint
                        )
                    } else if (searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                            modifier = Modifier
                                .size(16.dp)
                                .clickable {
                                    searchQuery = ""
                                    searchResults = emptyList()
                                }
                        )
                    }
                }
            }

            // Search Results Dropdown
            if (searchResults.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDark) Color(0xFF192026) else Color(0xFFFFFFFF)
                    ),
                    border = BorderStroke(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        searchResults.take(4).forEach { place ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectAndRouteToTarget(place.latitude, place.longitude)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Place,
                                    contentDescription = null,
                                    tint = VitalPrimaryMint,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = place.shortTitle,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = place.displayName,
                                        fontSize = 10.5.sp,
                                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Target Active Row (Clear Target)
            if (telemetry.targetLatitude != null && telemetry.targetLongitude != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = null,
                            tint = Color(0xFFF97316),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Target Destination Active",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF97316)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isDark) Color(0xFF2D1616) else Color(0xFFFEE2E2))
                            .clickable { clearTarget() }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Clear Target",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFEF4444)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Strava-Style Live Map Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .clip(RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFE2E8F0)),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDark) Color(0xFF121619) else Color(0xFFF8FAFC)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                OsmMapViewContent(
                    modifier = Modifier.fillMaxSize(),
                    isDark = isDark,
                    isFullscreen = false,
                    currentGeoPoint = currentGeoPoint,
                    telemetry = telemetry,
                    isLocationOff = isLocationOff,
                    effectiveGpsStatus = effectiveGpsStatus,
                    hasLocationPermission = hasLocationPermission,
                    isGpsEnabled = isGpsEnabled,
                    isCameraFollowing = isCameraFollowing,
                    onCameraFollowingChange = { isCameraFollowing = it },
                    routeEstimatedDistanceMeters = routeEstimatedDistanceMeters.value,
                    targetRoutePoints = targetRoutePoints.value,
                    smoothedMarkerHeading = smoothedMarkerHeading,
                    currentMapZoom = currentMapZoom,
                    onZoomChange = { currentMapZoom = it },
                    darkMapColorFilter = darkMapColorFilter,
                    routeGeoPoints = routeGeoPoints,
                    routePolylineRef = routePolylineRef,
                    targetGuidePolylineRef = targetGuidePolylineRef,
                    startMarkerRef = startMarkerRef,
                    riderMarkerRef = riderMarkerRef,
                    targetMarkerRef = targetMarkerRef,
                    onSelectAndRouteToTarget = { lat, lng -> selectAndRouteToTarget(lat, lng) },
                    onClearTarget = { clearTarget() },
                    onExitFullscreen = null,
                    onPromptLocation = {
                        if (!hasLocationPermission) {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        } else if (!isGpsEnabled) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            } catch (_: Exception) {}
                        }
                    },
                    onMapViewReady = { mv -> mapViewRef = mv },
                    hudBadgeContent = {
                        // Strava Pace HUD Badge in Card
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                                .border(1.dp, if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A), RoundedCornerShape(10.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isRunning) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.AutoMirrored.Rounded.DirectionsWalk,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = telemetry.currentPace,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                                )
                            }
                        }
                    }
                )
            }

            // Fullscreen Map Button aligned cleanly
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) Color(0xFF192026) else Color(0xFFF1F5F9))
                        .border(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
                        .clickable {
                            mapViewRef?.let { currentMapZoom = it.zoomLevelDouble }
                            isMapFullscreen = true
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        FullscreenIcon(
                            modifier = Modifier.size(14.dp),
                            color = VitalPrimaryMint
                        )
                        Text(
                            text = "Fullscreen Map",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live Timer & Target Banner (Matching Cycling / Strava Layout)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isRunning) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.AutoMirrored.Rounded.DirectionsWalk,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isRunning) "Outdoor Run" else "Outdoor Walk",
                        fontSize = 12.sp,
                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isDark) Color(0xFF1B382B) else Color(0xFFE8F6F0))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (targetGoalTab == "Distance") "Target: ${String.format(Locale.US, "%.1f", targetDistanceKm)} km" else "Target: $targetMinutes min",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = telemetry.formattedDuration,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )

                Text(
                    text = "Elapsed Time",
                    fontSize = 11.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF9CA3AF)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Pause / Resume Toggle or Ready Status Pill
                if (telemetry.isTracking) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (telemetry.isPaused || telemetry.isAutoPaused) {
                                    if (isDark) Color(0xFF3B2D14) else Color(0xFFFEF3C7)
                                } else {
                                    if (isDark) Color(0xFF1B382B) else Color(0xFFE8F6F0)
                                }
                            )
                            .clickable {
                                if (telemetry.isPaused) workoutEngine.resumeWorkout() else workoutEngine.pauseWorkout()
                            }
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (telemetry.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = if (telemetry.isPaused || telemetry.isAutoPaused) {
                                    if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
                                } else {
                                    if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                                }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (telemetry.isAutoPaused) "Auto-Paused · Tap to Resume"
                                       else if (telemetry.isPaused) "Session Paused · Tap to Resume"
                                       else "Active · Tap to Pause",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (telemetry.isPaused || telemetry.isAutoPaused) {
                                    if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
                                } else {
                                    if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isDark) Color(0xFF1E2630) else Color(0xFFF1F5F9))
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Ready to ${if (isRunning) "Run" else "Walk"} · Tap Start below",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live Metrics Card (3-Row Grid with Zero Clipping)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDark) CarbonDarkSurface else Color(0xFFF8FAFC)
                ),
                border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color(0xFFE2E8F0))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    // Row 1: Distance & Current Pace
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Distance",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = String.format(Locale.US, "%.2f km", telemetry.distanceKm),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Current Pace",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = telemetry.currentPace,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Row 2: Average Pace & Active Calories
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Average Pace",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = telemetry.avgPace,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Active Calories",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${telemetry.caloriesBurned} kcal",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Row 3: Live Steps & Avg Speed
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Live Steps",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = String.format(Locale.US, "%,d", telemetry.steps),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Avg Speed",
                                fontSize = 11.5.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f km/h", telemetry.avgSpeedKmH),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live Target Tracking Progress Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (targetGoalTab == "Distance") "Distance Goal Progress" else "Duration Goal Progress",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                        )
                        Text(
                            text = "${(animatedGoalProgress * 100).toInt()}%",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isDark) CarbonDarkSurfaceVariant else Color(0xFFE5E7EB))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedGoalProgress)
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isDark) CarbonDarkAccent else Color(0xFF0F9F7A))
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = if (targetGoalTab == "Distance") {
                            val remaining = (targetDistanceKm - telemetry.distanceKm).coerceAtLeast(0f)
                            "${String.format(Locale.US, "%.2f", telemetry.distanceKm)} of ${String.format(Locale.US, "%.1f", targetDistanceKm)} km · ${String.format(Locale.US, "%.2f", remaining)} km remaining"
                        } else {
                            "${telemetry.formattedDuration} of ${targetMinutes}m · ${telemetry.remainingFormatted}"
                        },
                        fontSize = 11.5.sp,
                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            } else {
                // ==========================================
                // TAB 1: OVERALL STATISTICS VIEW
                // ==========================================
                WalkRunStatisticsView(
                    activityMode = activityMode,
                    records = sessionRecords,
                    isDark = isDark,
                    onRefresh = {
                        sessionRecords = repository.getActivitySessionRecords()
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // Live Action Controls at Bottom
        if (selectedScreenTab == 0) {
            if (!telemetry.isTracking) {
                // IDLE STATE: Explicit Start Walk / Run Button
                Button(
                    onClick = {
                        val gpsNow = isDeviceLocationEnabled(context)
                        isGpsEnabled = gpsNow
                        if (!gpsNow) {
                            showGpsPromptDialog = true
                        } else if (!hasLocationPermission) {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        } else {
                            workoutEngine.startWorkout(
                                activityType = activityMode,
                                targetType = targetGoalTab,
                                targetMinutes = targetMinutes,
                                targetDistanceKm = targetDistanceKm,
                                userWeightKg = userWeightKg
                            )
                            isCameraFollowing = true
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDark) CarbonDarkAccent else VitalTealDark,
                        contentColor = Color.White
                    )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isRunning) "Start Run" else "Start Walk",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Pause / Resume Button
                    Button(
                        onClick = {
                            if (telemetry.isPaused) {
                                workoutEngine.resumeWorkout()
                            } else {
                                workoutEngine.pauseWorkout()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (telemetry.isPaused) {
                                if (isDark) Color(0xFF3B2D14) else Color(0xFFFEF3C7)
                            } else {
                                if (isDark) Color(0xFF20262D) else Color(0xFFF1F5F9)
                            },
                            contentColor = if (telemetry.isPaused) {
                                if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
                            } else {
                                if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                            }
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (telemetry.isPaused) {
                                if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
                            } else {
                                if (isDark) Color(0xFF374151) else Color(0xFFCBD5E1)
                            }
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (telemetry.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (telemetry.isPaused) "Resume" else "Pause",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Finish Session Button
                    Button(
                        onClick = {
                            val completed = workoutEngine.finishWorkout()
                            onFinishTrackingWithData?.invoke(
                                completed.durationSeconds,
                                completed.distanceKm,
                                completed.caloriesBurned,
                                completed.avgPace,
                                if (isRunning) 148 else 108,
                                completed.steps
                            )
                            onFinishTracking()
                        },
                        modifier = Modifier
                            .weight(1.3f)
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDark) CarbonDarkAccent else VitalTealDark,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "Finish Session",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        } else {
            Button(
                onClick = { selectedScreenTab = 0 },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp)
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDark) CarbonDarkAccent else VitalTealDark,
                    contentColor = Color.White
                )
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isRunning) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.AutoMirrored.Rounded.DirectionsWalk,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isRunning) "Return to Live Run" else "Return to Live Walk",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Confirmation dialog on back press during active workout
    if (showFinishConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showFinishConfirmDialog = false },
            title = {
                Text(text = "End Workout?", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(text = "Do you want to save this session before leaving or discard it?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showFinishConfirmDialog = false
                        val completed = workoutEngine.finishWorkout()
                        onFinishTrackingWithData?.invoke(
                            completed.durationSeconds,
                            completed.distanceKm,
                            completed.caloriesBurned,
                            completed.avgPace,
                            if (isRunning) 148 else 108,
                            completed.steps
                        )
                        onFinishTracking()
                    }
                ) {
                    Text(text = "Save & Finish", fontWeight = FontWeight.Bold, color = VitalPrimaryMint)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showFinishConfirmDialog = false
                        workoutEngine.stopWorkout()
                        onBackClick()
                    }
                ) {
                    Text(text = "Discard", color = Color(0xFFEF4444))
                }
            }
        )
    }

    // GPS Turn-On Prompt Alert Dialog
    if (showGpsPromptDialog) {
        AlertDialog(
            onDismissRequest = { showGpsPromptDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.GpsOff,
                    contentDescription = null,
                    tint = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Turn On Location / GPS",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            },
            text = {
                Text(
                    text = "Live ${activityMode.lowercase()} tracking requires device GPS to record your route, calculate live pace, and track distance accurately. Please turn on Location in system settings.",
                    fontSize = 13.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF4B5563),
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showGpsPromptDialog = false
                        try {
                            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                            context.startActivity(intent)
                        } catch (_: Exception) {}
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDark) CarbonDarkAccent else VitalTealDark,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(text = "Open Settings", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showGpsPromptDialog = false }
                ) {
                    Text(
                        text = "Cancel",
                        color = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280),
                        fontSize = 13.sp
                    )
                }
            },
            containerColor = if (isDark) CarbonDarkSurface else Color.White,
            shape = RoundedCornerShape(18.dp)
        )
    }
}

@Composable
private fun WalkRunStatisticsView(
    activityMode: String,
    records: List<ActivitySessionRecord>,
    isDark: Boolean,
    onRefresh: () -> Unit
) {
    val isRunning = activityMode.equals("Running", ignoreCase = true)
    val filtered = remember(records, activityMode) {
        records.filter { it.activityType.equals(activityMode, ignoreCase = true) }
    }
    val totalSessions = filtered.size
    val totalDistanceKm = filtered.sumOf { it.distanceKm.toDouble() }.toFloat()
    val totalCalories = filtered.sumOf { it.caloriesBurned }
    val totalDurationSeconds = filtered.sumOf { it.durationSeconds }
    val totalDurationFormatted = FitnessRepository.formatDurationDynamic(totalDurationSeconds)
    val avgDistanceKm = if (totalSessions > 0) totalDistanceKm / totalSessions else 0f
    val totalHours = totalDurationSeconds / 3600f
    val avgSpeedKmH = if (totalHours > 0f && totalDistanceKm > 0f) totalDistanceKm / totalHours else 0f

    val avgPaceFormatted = if (totalDistanceKm >= 0.05f && totalDurationSeconds > 0) {
        val secPerKm = (totalDurationSeconds / totalDistanceKm).toInt()
        val mins = secPerKm / 60
        val secs = secPerKm % 60
        String.format(Locale.US, "%02d'%02d\" /km", mins, secs)
    } else {
        "--'--\""
    }

    val bestDistanceKm = filtered.maxOfOrNull { it.distanceKm } ?: 0f
    val bestDurationSeconds = filtered.maxOfOrNull { it.durationSeconds } ?: 0
    val bestDurationFormatted = FitnessRepository.formatDurationDynamic(bestDurationSeconds)

    val bestPaceRecord = filtered.filter { it.distanceKm >= 0.05f && it.durationSeconds > 0 }
        .minByOrNull { it.durationSeconds.toFloat() / it.distanceKm }
    val bestPaceFormatted = if (bestPaceRecord != null) {
        val secPerKm = (bestPaceRecord.durationSeconds / bestPaceRecord.distanceKm).toInt()
        val mins = secPerKm / 60
        val secs = secPerKm % 60
        String.format(Locale.US, "%02d'%02d\" /km", mins, secs)
    } else {
        "--'--\""
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isRunning) "Overall Running Analytics" else "Overall Walking Analytics",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
            )

            IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Analytics",
                    modifier = Modifier.size(16.dp),
                    tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF6B7280)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 2x2 Aggregated Metric Cards Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricStatCard(
                title = "Total Distance",
                value = if (totalDistanceKm < 0.1f && totalDistanceKm > 0f) String.format(Locale.US, "%.2f km", totalDistanceKm) else String.format(Locale.US, "%.1f km", totalDistanceKm),
                subtitle = "$totalSessions sessions completed",
                icon = if (isRunning) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.AutoMirrored.Rounded.DirectionsWalk,
                modifier = Modifier.weight(1f),
                isDark = isDark
            )

            MetricStatCard(
                title = "Total Calories",
                value = "$totalCalories kcal",
                subtitle = "Active energy burn",
                icon = Icons.Rounded.Timeline,
                modifier = Modifier.weight(1f),
                isDark = isDark
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricStatCard(
                title = if (isRunning) "Total Run Time" else "Total Walk Time",
                value = totalDurationFormatted,
                subtitle = "Active moving time",
                icon = Icons.Rounded.Timer,
                modifier = Modifier.weight(1f),
                isDark = isDark
            )

            MetricStatCard(
                title = "Average Pace",
                value = avgPaceFormatted,
                subtitle = if (avgSpeedKmH > 0.1f) "${String.format(Locale.US, "%.1f km/h", avgSpeedKmH)} avg speed" else "${String.format(Locale.US, "%.1f km", avgDistanceKm)} avg / session",
                icon = Icons.Rounded.Speed,
                modifier = Modifier.weight(1f),
                isDark = isDark
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Personal Best Record Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isDark) Color(0xFF1B382B) else Color(0xFFE8F6F0)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "PERSONAL BEST RECORD",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A),
                        letterSpacing = 0.8.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${String.format(Locale.US, "%.2f km", bestDistanceKm)} · $bestDurationFormatted",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (bestPaceFormatted != "--'--\"") "Best: $bestPaceFormatted" else "New Record",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Dedicated Smooth Line/Area Progress Trend for Walking or Running
        ActivityProgressGraphCard(
            activityType = activityMode,
            records = records
        )
    }
}

@Composable
private fun MetricStatCard(
    title: String,
    value: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    isDark: Boolean
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDark) CarbonDarkSurface else Color(0xFFF8FAFC)
        ),
        border = BorderStroke(1.dp, if (isDark) CarbonDarkBorder else Color(0xFFE2E8F0))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 11.sp,
                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 10.5.sp,
                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8)
            )
        }
    }
}
