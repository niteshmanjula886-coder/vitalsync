package com.simats.vitalsync.data.sensor

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time GPS Speed & Cycling Tracking Engine.
 * Implements Fused Location Provider tracking for cycling,
 * sensor step detection for walking/running, MET active calories,
 * and unified reactive telemetry StateFlow.
 */
class WorkoutTrackingService(context: Context) : ContextWrapper(context.applicationContext), SensorEventListener {

    // Fused Location Provider Client properties for Cycling
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private var previousLocation: Location? = null
    private var accumulatedDistanceMeters: Double = 0.0
    private var currentSpeedKmh: Float = 0.0f
    private val activeRoutePoints = mutableListOf<LocationCoordinate>()
    private var currentGpsStatus = GpsSignalStatus.SEARCHING
    private var lastLocationTimestamp: Long = 0L

    // Fallback Android LocationManager
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private var fallbackLocationListener: LocationListener? = null

    // Hardware sensors for Walking & Running
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var stepDetectorSensor: Sensor? = null
    private var stepCounterSensor: Sensor? = null
    private var accelerometerSensor: Sensor? = null
    private var hasHardwareStepDetector = false
    private var initialStepCounterValue: Int? = null
    private var gravity = FloatArray(3)
    private var lastStepTimestamp: Long = 0L

    private val scope = CoroutineScope(Dispatchers.Default)
    private val _telemetry = MutableStateFlow(WorkoutTelemetry())
    val telemetry: StateFlow<WorkoutTelemetry> = _telemetry.asStateFlow()

    private var timerJob: Job? = null
    private var startTimestamp: Long = 0L
    private var sessionStartTimeString: String = ""
    private var activeUuid: String = ""
    private var activeUserWeightKg: Float = 70.0f
    private var activeMovingSeconds: Int = 0

    init {
        stepDetectorSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        stepCounterSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        accelerometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        hasHardwareStepDetector = (stepDetectorSensor != null || stepCounterSensor != null)
    }

    companion object {
        @Volatile
        private var INSTANCE: WorkoutTrackingService? = null

        fun getInstance(context: Context): WorkoutTrackingService {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WorkoutTrackingService(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    fun prepareWorkout(
        activityType: String,
        targetType: String,
        targetMinutes: Int,
        targetDistanceKm: Float,
        userWeightKg: Float = 70.0f
    ) {
        if (_telemetry.value.isTracking) return
        activeUserWeightKg = if (userWeightKg > 20f) userWeightKg else 70.0f
        val isCycling = activityType.equals("Cycling", ignoreCase = true)
        val defaultPace = if (isCycling) "0.0 km/h" else "--'--\""
        val isDistance = targetType.equals("Distance", ignoreCase = true)
        val remFormatted = if (isDistance) {
            String.format(Locale.US, "%.1f km remaining", targetDistanceKm)
        } else {
            "${targetMinutes}m remaining"
        }
        _telemetry.update {
            it.copy(
                activityType = activityType,
                targetType = targetType.lowercase(),
                targetMinutes = targetMinutes,
                targetDistanceKm = targetDistanceKm,
                durationSeconds = 0,
                formattedDuration = "00:00",
                steps = 0,
                distanceKm = 0.0f,
                caloriesBurned = 0,
                avgPace = defaultPace,
                currentPace = defaultPace,
                currentSpeedKmH = 0.0f,
                avgSpeedKmH = 0.0f,
                isTracking = false,
                isPaused = false,
                isAutoPaused = false,
                progressRatio = 0.0f,
                progressPercent = 0,
                remainingFormatted = remFormatted,
                routeCoordinates = emptyList()
            )
        }
        startLocationUpdates()
    }

    fun startWorkout(
        activityType: String,
        targetType: String,
        targetMinutes: Int,
        targetDistanceKm: Float,
        userWeightKg: Float = 70.0f
    ) {
        stopWorkout()

        activeUuid = UUID.randomUUID().toString()
        startTimestamp = System.currentTimeMillis()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        sessionStartTimeString = dateFormat.format(Date(startTimestamp))
        initialStepCounterValue = null
        activeUserWeightKg = if (userWeightKg > 20f) userWeightKg else 70.0f
        activeMovingSeconds = 0

        val isCycling = activityType.equals("Cycling", ignoreCase = true)
        val defaultPace = if (isCycling) "0.0 km/h" else "--'--\""
        val defaultCurrentPace = if (isCycling) "0.0 km/h" else "--'--\""
        val prevTelemetry = _telemetry.value

        val initialTargetDist = if (prevTelemetry.targetLatitude != null && prevTelemetry.targetLongitude != null &&
            prevTelemetry.currentLatitude != null && prevTelemetry.currentLongitude != null
        ) {
            calculateDistanceMeters(
                prevTelemetry.currentLatitude,
                prevTelemetry.currentLongitude,
                prevTelemetry.targetLatitude,
                prevTelemetry.targetLongitude
            )
        } else {
            null
        }

        _telemetry.value = WorkoutTelemetry(
            activityType = activityType,
            targetType = targetType.lowercase(),
            targetMinutes = targetMinutes,
            targetDistanceKm = targetDistanceKm,
            durationSeconds = 0,
            formattedDuration = "00:00",
            steps = 0,
            distanceKm = 0.0f,
            caloriesBurned = 0,
            avgPace = defaultPace,
            currentPace = defaultCurrentPace,
            currentSpeedKmH = 0.0f,
            avgSpeedKmH = 0.0f,
            isTracking = true,
            isPaused = false,
            isAutoPaused = false,
            isAutoPauseEnabled = prevTelemetry.isAutoPauseEnabled,
            progressRatio = 0.0f,
            progressPercent = 0,
            remainingFormatted = if (targetType.equals("Distance", ignoreCase = true)) {
                String.format(Locale.US, "%.1f km remaining", targetDistanceKm)
            } else {
                "${targetMinutes}m remaining"
            },
            currentLatitude = prevTelemetry.currentLatitude,
            currentLongitude = prevTelemetry.currentLongitude,
            currentBearing = prevTelemetry.currentBearing,
            gpsAccuracyMeters = prevTelemetry.gpsAccuracyMeters,
            gpsSignalStatus = if (prevTelemetry.gpsSignalStatus == GpsSignalStatus.DISABLED && isLocationEnabled()) {
                GpsSignalStatus.SEARCHING
            } else {
                prevTelemetry.gpsSignalStatus
            },
            targetLatitude = prevTelemetry.targetLatitude,
            targetLongitude = prevTelemetry.targetLongitude,
            targetRadiusMeters = prevTelemetry.targetRadiusMeters,
            initialDistanceToTargetMeters = initialTargetDist,
            distanceToTargetMeters = initialTargetDist,
            isTargetReached = initialTargetDist != null && initialTargetDist <= prevTelemetry.targetRadiusMeters
        )

        // Always activate real-time GPS tracking for Cycling, Walking, and Running!
        startLocationUpdates()

        if (!isCycling) {
            // Walking & Running: Register Step Detector and Accelerometer peak detector fallback
            stepDetectorSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
            }
            stepCounterSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
            }
            accelerometerSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }

        startCadenceTimer()
    }

    /**
     * Real-time GPS tracking for Cycling, Walking, and Running using Google Fused Location Provider Client.
     */
    fun startLocationUpdates() {
        if (_telemetry.value.isTracking) {
            accumulatedDistanceMeters = 0.0
            previousLocation = null
            currentSpeedKmh = 0.0f
            lastLocationTimestamp = 0L
            synchronized(activeRoutePoints) {
                activeRoutePoints.clear()
            }
        }

        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            Log.w("GPS", "Location permissions missing for route tracking")
            currentGpsStatus = GpsSignalStatus.NO_PERMISSION
            _telemetry.update { it.copy(gpsSignalStatus = GpsSignalStatus.NO_PERMISSION) }
            return
        }

        if (!isLocationEnabled()) {
            currentGpsStatus = GpsSignalStatus.DISABLED
            _telemetry.update { it.copy(gpsSignalStatus = GpsSignalStatus.DISABLED, currentSpeedKmH = 0.0f) }
            return
        }

        if (currentGpsStatus == GpsSignalStatus.DISABLED || currentGpsStatus == GpsSignalStatus.NO_PERMISSION) {
            currentGpsStatus = GpsSignalStatus.SEARCHING
            _telemetry.update { it.copy(gpsSignalStatus = GpsSignalStatus.SEARCHING) }
        }

        try {
            fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

            // Immediately acquire last known location for instant map centering & preview positioning
            try {
                fusedLocationClient.lastLocation.addOnSuccessListener { lastLoc ->
                    if (lastLoc != null) {
                        handleNewLocation(lastLoc)
                    }
                }
            } catch (_: SecurityException) {}

            // Remove existing callback if present before re-registering
            locationCallback?.let {
                try { fusedLocationClient.removeLocationUpdates(it) } catch (_: Exception) {}
            }

            val locationRequest = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                1000L // 1-second cadence
            ).apply {
                setMinUpdateIntervalMillis(500L)
                setMinUpdateDistanceMeters(0.5f) // Sensitive to movement
            }.build()

            locationCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    if (!isLocationEnabled()) {
                        stopLocationUpdates()
                        return
                    }
                    val location = result.lastLocation ?: return
                    handleNewLocation(location)
                }

                override fun onLocationAvailability(availability: LocationAvailability) {
                    val deviceLocEnabled = isLocationEnabled()
                    if (!deviceLocEnabled) {
                        stopLocationUpdates()
                    } else {
                        if (currentGpsStatus == GpsSignalStatus.DISABLED || currentGpsStatus == GpsSignalStatus.NO_PERMISSION) {
                            currentGpsStatus = GpsSignalStatus.SEARCHING
                            _telemetry.update { it.copy(gpsSignalStatus = GpsSignalStatus.SEARCHING) }
                        }
                    }
                }
            }

            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback!!,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.e("GPS", "Location permissions missing", e)
            currentGpsStatus = GpsSignalStatus.NO_PERMISSION
            _telemetry.update { it.copy(gpsSignalStatus = GpsSignalStatus.NO_PERMISSION) }
            startFallbackLocationUpdates()
        } catch (e: Exception) {
            Log.e("GPS", "FusedLocationProviderClient initialization failed, falling back to LocationManager", e)
            startFallbackLocationUpdates()
        }
    }

    /**
     * Backward-compatible alias for cycling callers.
     */
    fun startCyclingTracking() = startLocationUpdates()

    private fun handleNewLocation(location: Location) {
        val current = _telemetry.value
        if (!isLocationEnabled()) {
            stopLocationUpdates()
            return
        }

        // 1. Evaluate GPS accuracy & signal status
        val accuracy = if (location.hasAccuracy()) location.accuracy else 50f
        val newStatus = when {
            accuracy <= 15f -> GpsSignalStatus.LOCKED
            accuracy <= 30f -> GpsSignalStatus.FAIR
            else -> GpsSignalStatus.SEARCHING
        }
        currentGpsStatus = newStatus

        // 2. Preview Mode: When not actively tracking (before user presses "Start Ride"),
        // update live GPS coordinates, bearing, and accuracy so the map and rider marker center immediately,
        // without accumulating distance, calories, or route points.
        if (!current.isTracking) {
            currentSpeedKmh = 0.0f
            _telemetry.update {
                applyTargetProgress(
                    it.copy(
                        currentLatitude = location.latitude,
                        currentLongitude = location.longitude,
                        currentBearing = resolveMovingBearing(location, it.currentBearing),
                        gpsAccuracyMeters = accuracy,
                        gpsSignalStatus = newStatus,
                        currentSpeedKmH = 0.0f
                    ),
                    location
                )
            }
            previousLocation = location
            lastLocationTimestamp = location.time
            return
        }

        // 3. Paused Mode: update position marker on map but do not accumulate distance or append to route
        if (current.isPaused) {
            currentSpeedKmh = 0.0f
            _telemetry.update {
                applyTargetProgress(
                    it.copy(
                        currentLatitude = location.latitude,
                        currentLongitude = location.longitude,
                        currentBearing = resolveMovingBearing(location, it.currentBearing),
                        gpsAccuracyMeters = accuracy,
                        gpsSignalStatus = newStatus,
                        currentSpeedKmH = 0.0f
                    ),
                    location
                )
            }
            previousLocation = location
            lastLocationTimestamp = location.time
            return
        }

        // 2. Calculate Instantaneous Speed (m/s -> km/h) with fallback to delta distance / delta time
        val prev = previousLocation
        val nowTime = location.time
        val timeDeltaSecs = if (prev != null && lastLocationTimestamp > 0L) {
            ((nowTime - lastLocationTimestamp).coerceAtLeast(100L)) / 1000f
        } else {
            1.0f
        }

        val deltaMeters = prev?.distanceTo(location) ?: 0f

        currentSpeedKmh = if (location.hasSpeed()) {
            val speed = location.speed * 3.6f
            if (speed < 0.8f) 0.0f else speed // Clamp stationary micro-drift
        } else if (prev != null && timeDeltaSecs > 0f) {
            val calculated = (deltaMeters / timeDeltaSecs) * 3.6f
            if (calculated < 0.8f) 0.0f else calculated
        } else {
            0.0f
        }

        // 3. Smart Auto-Pause when stationary
        val isAutoPauseOn = _telemetry.value.isAutoPauseEnabled
        if (isAutoPauseOn && current.isTracking && !current.isPaused) {
            if (currentSpeedKmh < 0.6f) {
                _telemetry.update { it.copy(isAutoPaused = true) }
            } else if (currentSpeedKmh >= 1.0f) {
                _telemetry.update { it.copy(isAutoPaused = false) }
            }
        }

        // 4. Accumulate Displacement (Distance) & Append to Route with Jitter and Teleport Filter
        var validPointAdded = false
        val isCycling = current.activityType.equals("Cycling", ignoreCase = true)
        val maxSpeedMps = if (isCycling) 25f else 10f // 10 m/s (~36 km/h) max for walk/run, 25 m/s (~90 km/h) for cycling
        val minMoveMeters = if (isCycling) 1.0f else 0.8f

        if (prev != null) {
            val isAccurate = accuracy <= 25f // Filter out noisy/low-accuracy jumps > 25m accuracy
            val isNotTeleport = (deltaMeters / timeDeltaSecs) < maxSpeedMps
            val isSignificantMove = deltaMeters >= minMoveMeters // ignore sub-meter noise

            if (isAccurate && isNotTeleport && isSignificantMove) {
                accumulatedDistanceMeters += deltaMeters.toDouble()
                validPointAdded = true
            }
        } else {
            // First fix: add initial starting coordinate if within 30m accuracy
            if (accuracy <= 30f) {
                validPointAdded = true
            }
        }

        if (validPointAdded) {
            val coord = LocationCoordinate(
                latitude = location.latitude,
                longitude = location.longitude,
                altitude = if (location.hasAltitude()) location.altitude else 0.0,
                speedKmh = currentSpeedKmh,
                timestamp = nowTime
            )
            synchronized(activeRoutePoints) {
                activeRoutePoints.add(coord)
            }
        }

        previousLocation = location
        lastLocationTimestamp = nowTime

        // 5. Update reactive state based on activity type
        if (isCycling) {
            updateCyclingTelemetry(location, accuracy, newStatus)
        } else {
            updateWalkingRunningTelemetry(location, accuracy, newStatus)
        }
    }

    private fun startFallbackLocationUpdates() {
        try {
            fallbackLocationListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    handleNewLocation(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            fallbackLocationListener?.let { listener ->
                if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                    val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (hasFine || hasCoarse) {
                        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0.5f, listener, Looper.getMainLooper())
                    }
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * Updates cycling telemetry stateflow reactively upon GPS fix and timer tick.
     */
    private fun updateCyclingTelemetry(
        latestLoc: Location? = null,
        accuracy: Float = 0f,
        gpsStatus: GpsSignalStatus = currentGpsStatus
    ) {
        val current = _telemetry.value
        if (!current.isTracking || !current.activityType.equals("Cycling", ignoreCase = true)) return

        val seconds = current.durationSeconds
        val distKm = if (accumulatedDistanceMeters > 0.0) {
            (accumulatedDistanceMeters / 1000.0).toFloat()
        } else {
            0.0f
        }

        val durationHours = seconds / 3600f
        val avgSpeedKmh = if (durationHours > 0f && distKm > 0.005f) (distKm / durationHours) else 0.0f

        val effectiveCurrentSpeed = if (!current.isPaused && currentSpeedKmh > 0f) currentSpeedKmh else 0.0f

        // Dynamic MET calculation for cycling:
        // Idle/stopped: 1.3 MET, Leisure (<16km/h): 4.5 MET, Moderate (16-20km/h): 6.8 MET, Vigorous (20-25km/h): 8.5 MET, Fast (>25km/h): 10.5 MET
        val met = when {
            effectiveCurrentSpeed <= 0.8f -> 1.3f
            effectiveCurrentSpeed < 16.0f -> 4.5f
            effectiveCurrentSpeed < 20.0f -> 6.8f
            effectiveCurrentSpeed < 25.0f -> 8.5f
            else -> 10.5f
        }

        val caloriesBurned = if (distKm > 0.005f || effectiveCurrentSpeed > 0f || seconds > 60) {
            ((met * 3.5f * activeUserWeightKg / 200f) * (seconds / 60f)).toInt()
        } else {
            0
        }

        val targetDist = current.targetDistanceKm
        val targetMin = current.targetMinutes
        val isDistanceTarget = current.targetType.equals("distance", ignoreCase = true)

        val progressPct = if (isDistanceTarget) {
            if (targetDist > 0f) ((distKm / targetDist) * 100).toInt().coerceIn(0, 100) else 0
        } else {
            if (targetMin > 0) (((seconds / 60f) / targetMin) * 100).toInt().coerceIn(0, 100) else 0
        }

        val progressRatio = progressPct / 100.0f
        val remainingFormatted = if (isDistanceTarget) {
            val remKm = (targetDist - distKm).coerceAtLeast(0f)
            String.format(Locale.US, "%.2f km remaining", remKm)
        } else {
            val remSecs = (targetMin * 60 - seconds).coerceAtLeast(0)
            "${formatDuration(remSecs)} remaining"
        }

        val lat = latestLoc?.latitude ?: current.currentLatitude
        val lng = latestLoc?.longitude ?: current.currentLongitude
        val bearing = resolveMovingBearing(latestLoc, current.currentBearing)

        val routeSnapshot = synchronized(activeRoutePoints) {
            activeRoutePoints.toList()
        }

        _telemetry.update {
            val base = it.copy(
                steps = 0, // Steps deactivated for Cycling
                distanceKm = distKm,
                caloriesBurned = caloriesBurned,
                avgPace = if (avgSpeedKmh > 0.5f) String.format(Locale.US, "%.1f km/h", avgSpeedKmh) else "--.- km/h",
                currentSpeedKmH = effectiveCurrentSpeed,
                avgSpeedKmH = avgSpeedKmh,
                progressRatio = progressRatio,
                progressPercent = progressPct,
                remainingFormatted = remainingFormatted,
                currentLatitude = lat,
                currentLongitude = lng,
                currentBearing = bearing,
                gpsAccuracyMeters = if (accuracy > 0f) accuracy else it.gpsAccuracyMeters,
                gpsSignalStatus = gpsStatus,
                routeCoordinates = routeSnapshot
            )
            if (latestLoc != null) applyTargetProgress(base, latestLoc) else base
        }
    }

    /**
     * Marks a target destination pin on the cycling map and computes initial target distance.
     */
    fun setTargetDestination(
        latitude: Double,
        longitude: Double,
        radiusMeters: Float = _telemetry.value.targetRadiusMeters
    ) {
        val current = _telemetry.value
        val curLat = current.currentLatitude
        val curLng = current.currentLongitude
        val dist = if (curLat != null && curLng != null) {
            calculateDistanceMeters(curLat, curLng, latitude, longitude)
        } else {
            null
        }
        val reached = dist != null && dist <= radiusMeters
        _telemetry.update {
            it.copy(
                targetLatitude = latitude,
                targetLongitude = longitude,
                targetRadiusMeters = radiusMeters,
                initialDistanceToTargetMeters = dist,
                distanceToTargetMeters = dist,
                isTargetReached = reached
            )
        }
    }

    /**
     * Updates the target arrival zone radius (in meters) and re-evaluates target arrival state.
     */
    fun updateTargetRadius(radiusMeters: Float) {
        val safeRadius = radiusMeters.coerceAtLeast(10f)
        _telemetry.update { state ->
            val currentDist = state.distanceToTargetMeters
            val reached = state.isTargetReached || (currentDist != null && currentDist <= safeRadius)
            state.copy(
                targetRadiusMeters = safeRadius,
                isTargetReached = reached
            )
        }
    }

    /**
     * Clears any active target destination pin and resets arrival state.
     */
    fun clearTargetDestination() {
        _telemetry.update {
            it.copy(
                targetLatitude = null,
                targetLongitude = null,
                initialDistanceToTargetMeters = null,
                distanceToTargetMeters = null,
                isTargetReached = false
            )
        }
    }

    private fun resolveMovingBearing(location: Location?, fallbackBearing: Float): Float {
        if (location == null || !location.hasBearing()) return fallbackBearing
        val speedMps = if (location.hasSpeed()) location.speed else 0f
        return if (speedMps >= 0.6f) location.bearing else fallbackBearing
    }

    private fun applyTargetProgress(state: WorkoutTelemetry, currentLocation: Location): WorkoutTelemetry {
        val tLat = state.targetLatitude ?: return state
        val tLng = state.targetLongitude ?: return state
        val targetLocation = Location("target").apply {
            latitude = tLat
            longitude = tLng
        }
        val distMeters = currentLocation.distanceTo(targetLocation)
        val initialDist = state.initialDistanceToTargetMeters?.takeIf { it > 0f } ?: distMeters
        val reached = state.isTargetReached || distMeters <= state.targetRadiusMeters
        return state.copy(
            initialDistanceToTargetMeters = initialDist,
            distanceToTargetMeters = distMeters,
            isTargetReached = reached
        )
    }

    private fun calculateDistanceMeters(
        startLat: Double,
        startLng: Double,
        endLat: Double,
        endLng: Double
    ): Float {
        val result = FloatArray(1)
        Location.distanceBetween(startLat, startLng, endLat, endLng, result)
        return result[0]
    }

    private fun startCadenceTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val current = _telemetry.value
                if (current.isTracking && !current.isPaused) {
                    if (current.activityType.equals("Cycling", ignoreCase = true)) {
                        if (!isLocationEnabled()) {
                            stopLocationUpdates()
                        }
                    }

                    // Smart auto-pause: do not advance elapsed duration when stationary if auto-pause is enabled
                    if (!current.isAutoPaused) {
                        val newSecs = current.durationSeconds + 1
                        _telemetry.update {
                            it.copy(
                                durationSeconds = newSecs,
                                formattedDuration = formatDuration(newSecs)
                            )
                        }

                        // Determine if user is actively moving (>= 1.0 km/h or recent cadence steps)
                        val isCycling = current.activityType.equals("Cycling", ignoreCase = true)
                        val isMoving = if (isCycling) {
                            currentSpeedKmh >= 1.5f
                        } else {
                            currentSpeedKmh >= 1.0f || (System.currentTimeMillis() - lastStepTimestamp < 2000L && currentSpeedKmh >= 0.5f)
                        }

                        if (isMoving) {
                            activeMovingSeconds++
                        }

                        if (isCycling) {
                            updateCyclingTelemetry()
                        } else {
                            updateWalkingRunningTelemetry()
                        }
                    }
                }
            }
        }
    }

    /**
     * Updates walking/running telemetry stateflow reactively upon GPS fix, step detection, and timer tick.
     */
    private fun updateWalkingRunningTelemetry(
        latestLoc: Location? = null,
        accuracy: Float = 0f,
        gpsStatus: GpsSignalStatus = currentGpsStatus
    ) {
        val current = _telemetry.value
        if (!current.isTracking || current.activityType.equals("Cycling", ignoreCase = true)) return

        val seconds = current.durationSeconds
        val isRunning = current.activityType.equals("Running", ignoreCase = true)

        val gpsDistKm = if (accumulatedDistanceMeters > 0.0) {
            (accumulatedDistanceMeters / 1000.0).toFloat()
        } else {
            0.0f
        }
        val stepDistKm = if (current.steps > 0) {
            if (isRunning) (current.steps * 1.05f) / 1000.0f else (current.steps * 0.76f) / 1000.0f
        } else {
            0.0f
        }
        val distKm = if (gpsDistKm > 0.005f) gpsDistKm else stepDistKm

        val effectiveCurrentSpeed = if (!current.isPaused && !current.isAutoPaused && currentSpeedKmh > 0f) currentSpeedKmh else 0.0f

        // Current Pace: formatted as MM'SS" /km when moving (>= 1.0 km/h), "--'--"" when stationary/paused
        val currentPaceStr = if (effectiveCurrentSpeed >= 1.0f) {
            val secPerKm = (3600f / effectiveCurrentSpeed).toInt().coerceIn(120, 1800)
            val m = secPerKm / 60
            val s = secPerKm % 60
            String.format(Locale.US, "%d'%02d\" /km", m, s)
        } else {
            "--'--\""
        }

        // Average Pace: only compute and display numeric pace once active moving distance >= 0.05 km (50m) and activeMovingSeconds > 0
        // Use active moving time divided by valid distance (activeMovingSeconds / distKm)
        // Guard / clamp unrealistic outlier values (slower than 30'00" /km or faster than 2'00" /km)
        val avgPaceStr = if (distKm >= 0.05f && activeMovingSeconds > 0) {
            val secPerKm = (activeMovingSeconds / distKm).toInt()
            if (secPerKm in 120..1800) {
                val m = secPerKm / 60
                val s = secPerKm % 60
                String.format(Locale.US, "%d'%02d\" /km", m, s)
            } else if (secPerKm > 1800) {
                "--'--\""
            } else {
                "2'00\" /km"
            }
        } else {
            "--'--\""
        }

        val durationHours = seconds / 3600f
        val activeMovingHours = activeMovingSeconds / 3600f
        val avgSpeedKmh = if (activeMovingHours > 0f && distKm >= 0.05f) {
            (distKm / activeMovingHours)
        } else if (durationHours > 0f && distKm > 0.005f) {
            (distKm / durationHours)
        } else {
            0.0f
        }

        val met = if (isRunning) {
            when {
                effectiveCurrentSpeed <= 1.0f -> 2.0f
                effectiveCurrentSpeed < 8.0f -> 7.0f
                effectiveCurrentSpeed < 10.0f -> 9.0f
                effectiveCurrentSpeed < 12.0f -> 11.0f
                else -> 12.5f
            }
        } else {
            when {
                effectiveCurrentSpeed <= 1.0f -> 1.5f
                effectiveCurrentSpeed < 4.0f -> 3.3f
                effectiveCurrentSpeed < 5.5f -> 3.8f
                else -> 5.0f
            }
        }

        val caloriesBurned = if (distKm > 0.005f || current.steps > 20 || seconds > 60) {
            val calFromMet = ((met * 3.5f * activeUserWeightKg / 200f) * (seconds / 60f)).toInt()
            val calFromSteps = if (current.steps > 0) (current.steps * 0.04f * (activeUserWeightKg / 70f)).toInt() else 0
            maxOf(calFromMet, calFromSteps).coerceAtLeast(1)
        } else {
            0
        }

        val targetDist = current.targetDistanceKm
        val targetMin = current.targetMinutes
        val isDistanceTarget = current.targetType.equals("distance", ignoreCase = true)

        val progressPct = if (isDistanceTarget) {
            if (targetDist > 0f) ((distKm / targetDist) * 100).toInt().coerceIn(0, 100) else 0
        } else {
            if (targetMin > 0) (((seconds / 60f) / targetMin) * 100).toInt().coerceIn(0, 100) else 0
        }
        val progressRatio = progressPct / 100.0f

        val remainingFormatted = if (isDistanceTarget) {
            val remKm = (targetDist - distKm).coerceAtLeast(0f)
            String.format(Locale.US, "%.2f km remaining", remKm)
        } else {
            val remSecs = (targetMin * 60 - seconds).coerceAtLeast(0)
            "${formatDuration(remSecs)} remaining"
        }

        val lat = latestLoc?.latitude ?: current.currentLatitude
        val lng = latestLoc?.longitude ?: current.currentLongitude
        val bearing = resolveMovingBearing(latestLoc, current.currentBearing)

        val routeSnapshot = synchronized(activeRoutePoints) {
            activeRoutePoints.toList()
        }

        _telemetry.update {
            val base = it.copy(
                distanceKm = distKm,
                caloriesBurned = caloriesBurned,
                currentPace = currentPaceStr,
                avgPace = avgPaceStr,
                currentSpeedKmH = effectiveCurrentSpeed,
                avgSpeedKmH = avgSpeedKmh,
                progressRatio = progressRatio,
                progressPercent = progressPct,
                remainingFormatted = remainingFormatted,
                currentLatitude = lat,
                currentLongitude = lng,
                currentBearing = bearing,
                gpsAccuracyMeters = if (accuracy > 0f) accuracy else it.gpsAccuracyMeters,
                gpsSignalStatus = gpsStatus,
                routeCoordinates = routeSnapshot
            )
            if (latestLoc != null) applyTargetProgress(base, latestLoc) else base
        }
    }

    fun setAutoPauseEnabled(enabled: Boolean) {
        _telemetry.update {
            it.copy(
                isAutoPauseEnabled = enabled,
                isAutoPaused = if (!enabled) false else it.isAutoPaused
            )
        }
    }

    fun pauseWorkout() {
        currentSpeedKmh = 0.0f
        _telemetry.update { it.copy(isPaused = true, currentSpeedKmH = 0.0f) }
    }

    fun resumeWorkout() {
        previousLocation = null
        lastLocationTimestamp = System.currentTimeMillis()
        _telemetry.update { it.copy(isPaused = false, isAutoPaused = false) }
    }

    fun finishWorkout(): CompletedWorkoutData {
        val finalState = _telemetry.value
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val endTimeString = dateFormat.format(Date())

        val targetVal = if (finalState.targetType.equals("Distance", ignoreCase = true)) {
            finalState.targetDistanceKm.toInt()
        } else {
            finalState.targetMinutes
        }

        val routeSnapshot = synchronized(activeRoutePoints) {
            activeRoutePoints.toList()
        }

        val completed = CompletedWorkoutData(
            sessionUuid = if (activeUuid.isNotBlank()) activeUuid else UUID.randomUUID().toString(),
            activityType = finalState.activityType,
            startTime = sessionStartTimeString,
            endTime = endTimeString,
            durationSeconds = finalState.durationSeconds,
            targetType = finalState.targetType,
            targetValue = targetVal,
            steps = finalState.steps,
            distanceKm = finalState.distanceKm,
            caloriesBurned = finalState.caloriesBurned,
            avgPace = finalState.avgPace,
            trackingSource = "gps",
            routeCoordinates = routeSnapshot
        )

        stopWorkout()
        return completed
    }

    fun stopLocationUpdates() {
        locationCallback?.let { callback ->
            try {
                if (::fusedLocationClient.isInitialized) {
                    fusedLocationClient.removeLocationUpdates(callback)
                }
            } catch (_: Exception) {}
        }
        locationCallback = null

        fallbackLocationListener?.let { listener ->
            try {
                locationManager?.removeUpdates(listener)
            } catch (_: Exception) {}
        }
        fallbackLocationListener = null
        previousLocation = null
        currentSpeedKmh = 0.0f
        lastLocationTimestamp = 0L

        val newStatus = if (isLocationEnabled()) GpsSignalStatus.SEARCHING else GpsSignalStatus.DISABLED
        currentGpsStatus = newStatus

        _telemetry.update {
            it.copy(
                gpsSignalStatus = newStatus,
                currentSpeedKmH = 0.0f
            )
        }
    }

    fun stopWorkout() {
        timerJob?.cancel()
        timerJob = null
        sensorManager?.unregisterListener(this)

        stopLocationUpdates()

        synchronized(activeRoutePoints) {
            activeRoutePoints.clear()
        }
        accumulatedDistanceMeters = 0.0
        activeMovingSeconds = 0

        val prevTelemetry = _telemetry.value
        _telemetry.update {
            it.copy(
                isTracking = false,
                isPaused = false,
                durationSeconds = 0,
                formattedDuration = "00:00",
                steps = 0,
                distanceKm = 0.0f,
                caloriesBurned = 0,
                currentSpeedKmH = 0f,
                avgSpeedKmH = 0f,
                progressRatio = 0f,
                progressPercent = 0,
                remainingFormatted = if (it.targetType.equals("Distance", ignoreCase = true)) {
                    String.format(Locale.US, "%.1f km remaining", it.targetDistanceKm)
                } else {
                    "${it.targetMinutes}m remaining"
                },
                routeCoordinates = emptyList(),
                currentLatitude = prevTelemetry.currentLatitude,
                currentLongitude = prevTelemetry.currentLongitude,
                currentBearing = prevTelemetry.currentBearing,
                gpsAccuracyMeters = prevTelemetry.gpsAccuracyMeters
            )
        }
    }

    fun isLocationEnabled(): Boolean {
        return isDeviceLocationEnabled(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val current = _telemetry.value
        if (!current.isTracking || current.isPaused) return
        if (current.activityType.equals("Cycling", ignoreCase = true)) return

        when (event?.sensor?.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                if (event.values[0] == 1.0f) {
                    onStepDetected()
                }
            }
            Sensor.TYPE_STEP_COUNTER -> {
                val totalSteps = event.values[0].toInt()
                if (initialStepCounterValue == null) {
                    initialStepCounterValue = totalSteps
                }
                val delta = (totalSteps - (initialStepCounterValue ?: totalSteps)).coerceAtLeast(0)
                if (delta > current.steps) {
                    _telemetry.update { it.copy(steps = delta) }
                    updateWalkingRunningTelemetry()
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!hasHardwareStepDetector) {
                    detectStepFromAccelerometer(event.values)
                }
            }
        }
    }

    private fun onStepDetected() {
        val current = _telemetry.value
        val newSteps = current.steps + 1
        _telemetry.update { it.copy(steps = newSteps) }
        updateWalkingRunningTelemetry()
    }

    private fun detectStepFromAccelerometer(values: FloatArray) {
        val alpha = 0.8f
        gravity[0] = alpha * gravity[0] + (1 - alpha) * values[0]
        gravity[1] = alpha * gravity[1] + (1 - alpha) * values[1]
        gravity[2] = alpha * gravity[2] + (1 - alpha) * values[2]

        val linearAccX = values[0] - gravity[0]
        val linearAccY = values[1] - gravity[1]
        val linearAccZ = values[2] - gravity[2]

        val magnitude = sqrt(linearAccX * linearAccX + linearAccY * linearAccY + linearAccZ * linearAccZ)
        val now = System.currentTimeMillis()

        if (magnitude > 1.9f && (now - lastStepTimestamp) > 320L) {
            lastStepTimestamp = now
            onStepDetected()
        }
    }

    private fun formatDuration(totalSecs: Int): String {
        if (totalSecs <= 0) return "00:00"
        val hours = totalSecs / 3600
        val mins = (totalSecs % 3600) / 60
        val secs = totalSecs % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

/**
 * Checks whether device location/GPS is enabled directly via LocationManager and Settings.
 */
fun isDeviceLocationEnabled(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    val isEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        try {
            lm.isLocationEnabled
        } catch (_: Exception) {
            false
        }
    } else {
        try {
            @Suppress("DEPRECATION")
            val mode = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF
            )
            mode != Settings.Secure.LOCATION_MODE_OFF
        } catch (_: Exception) {
            false
        }
    }
    val providerEnabled = try {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
        lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    } catch (_: Exception) {
        false
    }
    return isEnabled || providerEnabled
}
