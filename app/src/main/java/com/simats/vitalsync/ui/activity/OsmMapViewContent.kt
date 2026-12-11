package com.simats.vitalsync.ui.activity

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.simats.vitalsync.R
import com.simats.vitalsync.data.sensor.GpsSignalStatus
import com.simats.vitalsync.data.sensor.NominatimPlace
import com.simats.vitalsync.data.sensor.WorkoutTelemetry
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.util.Locale
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

/**
 * Initializes osmdroid configuration once with optimized caching and language negotiation.
 */
@Composable
fun rememberOsmdroidConfiguration() {
    val context = LocalContext.current
    remember {
        val config = Configuration.getInstance()
        config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        config.userAgentValue = context.packageName
        config.cacheMapTileCount = 150.toShort()
        config.cacheMapTileOvershoot = 60.toShort()
        config.tileDownloadThreads = 4.toShort()
        config.tileFileSystemThreads = 4.toShort()
        runCatching {
            config.additionalHttpRequestProperties["Accept-Language"] = "en-US,en;q=0.9"
        }
    }
}

/**
 * High-contrast, sharp dark mode color filter that desaturates colors and inverts with high contrast.
 */
@Composable
fun rememberDarkMapColorFilter(): ColorMatrixColorFilter {
    return remember {
        val darkMatrix = ColorMatrix().apply {
            setSaturation(0.12f)
        }
        val invertMatrix = ColorMatrix(
            floatArrayOf(
                -0.85f, 0f, 0f, 0f, 235f,
                0f, -0.85f, 0f, 0f, 235f,
                0f, 0f, -0.85f, 0f, 235f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        darkMatrix.postConcat(invertMatrix)
        ColorMatrixColorFilter(darkMatrix)
    }
}

/**
 * Applies dark/light tile tinting, loading tile colors (to prevent white flashes while panning),
 * and high-contrast route polyline colors without inverting route overlays or markers.
 */
private fun applyOsmMapTheme(
    mapView: MapView,
    isDark: Boolean,
    darkMapColorFilter: ColorMatrixColorFilter,
    routePolyline: Polyline?,
    guidePolyline: Polyline?
) {
    val bgColor = if (isDark) AndroidColor.parseColor("#121619") else AndroidColor.parseColor("#F1F5F9")
    val lineColor = if (isDark) AndroidColor.parseColor("#1E2429") else AndroidColor.parseColor("#CBD5E1")

    mapView.setBackgroundColor(bgColor)
    mapView.overlayManager.tilesOverlay.apply {
        setColorFilter(if (isDark) darkMapColorFilter else null)
        loadingBackgroundColor = bgColor
        loadingLineColor = lineColor
    }

    routePolyline?.outlinePaint?.apply {
        color = if (isDark) AndroidColor.parseColor("#34D399") else AndroidColor.parseColor("#059669")
        strokeWidth = 11f
    }
    guidePolyline?.outlinePaint?.apply {
        color = if (isDark) AndroidColor.parseColor("#FB923C") else AndroidColor.parseColor("#EA580C")
        strokeWidth = 7.5f
    }
}

/**
 * Interactive OpenStreetMap (osmdroid) Map View Component.
 * Supports smooth gesture controls, high-DPI retina scaling, live breadcrumb polyline,
 * directional heading cursor, target markers, and fullscreen expansion.
 */
@Composable
fun OsmMapViewContent(
    modifier: Modifier = Modifier,
    isDark: Boolean,
    isFullscreen: Boolean,
    currentGeoPoint: GeoPoint?,
    telemetry: WorkoutTelemetry,
    isLocationOff: Boolean,
    effectiveGpsStatus: GpsSignalStatus,
    hasLocationPermission: Boolean,
    isGpsEnabled: Boolean,
    isCameraFollowing: Boolean,
    onCameraFollowingChange: (Boolean) -> Unit,
    routeEstimatedDistanceMeters: Float?,
    targetRoutePoints: List<GeoPoint>,
    smoothedMarkerHeading: Float,
    currentMapZoom: Double,
    onZoomChange: (Double) -> Unit,
    darkMapColorFilter: ColorMatrixColorFilter,
    routeGeoPoints: List<GeoPoint>,
    routePolylineRef: androidx.compose.runtime.MutableState<Polyline?>,
    targetGuidePolylineRef: androidx.compose.runtime.MutableState<Polyline?>,
    startMarkerRef: androidx.compose.runtime.MutableState<Marker?>,
    riderMarkerRef: androidx.compose.runtime.MutableState<Marker?>,
    targetMarkerRef: androidx.compose.runtime.MutableState<Marker?>,
    onSelectAndRouteToTarget: (Double, Double) -> Unit,
    onClearTarget: () -> Unit,
    onExitFullscreen: (() -> Unit)? = null,
    onPromptLocation: () -> Unit,
    onMapViewReady: (MapView) -> Unit,
    hudBadgeContent: (@Composable () -> Unit)? = null,
    fullscreenOverlayContent: (@Composable BoxScope.() -> Unit)? = null
) {
    var localMapView by remember { mutableStateOf<MapView?>(null) }
    val latestTelemetry by rememberUpdatedState(telemetry)
    val latestSelectTarget by rememberUpdatedState(onSelectAndRouteToTarget)
    val latestClearTarget by rememberUpdatedState(onClearTarget)

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    localMapView = this
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    // High-DPI / retina clarity scaling: calibrate tile scaling factor with density so
                    // 256px raster tiles render crisp text and road labels without 3x/4x blurry stretching
                    runCatching {
                        setTilesScaledToDpi(true)
                        val density = ctx.resources.displayMetrics.density
                        val retinaScaleFactor = (1.25f / density.coerceAtLeast(1.0f)).coerceIn(0.45f, 1.0f)
                        tilesScaleFactor = retinaScaleFactor
                    }.onFailure {
                        setTilesScaledToDpi(true)
                    }
                    setUseDataConnection(true)
                    setFlingEnabled(true)
                    minZoomLevel = 2.5
                    maxZoomLevel = 20.0
                    isHorizontalMapRepetitionEnabled = true
                    isVerticalMapRepetitionEnabled = false
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    setBackgroundColor(if (isDark) AndroidColor.parseColor("#121619") else AndroidColor.parseColor("#F1F5F9"))

                    val initialZoom = currentMapZoom.coerceIn(2.5, 20.0)
                    controller.setZoom(initialZoom)
                    val initialCenter = currentGeoPoint ?: GeoPoint(13.0827, 80.2707)
                    controller.setCenter(initialCenter)

                    // Layout guard: ensures center and zoom level apply reliably once view is measured
                    addOnFirstLayoutListener { _, _, _, _, _ ->
                        controller.setZoom(currentMapZoom.coerceIn(2.5, 20.0))
                        val center = currentGeoPoint ?: GeoPoint(13.0827, 80.2707)
                        controller.setCenter(center)
                    }

                    // Continuous zoom synchronization across pinch-to-zoom, double-tap, and controls
                    val mapListener = object : MapListener {
                        override fun onZoom(event: ZoomEvent?): Boolean {
                            if (event != null) {
                                onZoomChange(event.zoomLevel.coerceIn(2.5, 20.0))
                            }
                            return false
                        }

                        override fun onScroll(event: ScrollEvent?): Boolean {
                            return false
                        }
                    }
                    addMapListener(mapListener)

                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                                onCameraFollowingChange(false)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }

                    // Direct map tap overlay using projection.fromPixels(x, y) without extra screen-offset drift
                    val tapOverlay = object : Overlay() {
                        override fun onSingleTapConfirmed(e: MotionEvent?, mapView: MapView?): Boolean {
                            val ev = e ?: return false
                            val mv = mapView ?: return false
                            val tappedGeo = mv.projection.fromPixels(ev.x.toInt(), ev.y.toInt()) as? GeoPoint ?: return false
                            val hasTarget = latestTelemetry.targetLatitude != null && latestTelemetry.targetLongitude != null
                            if (hasTarget) {
                                latestClearTarget()
                            } else {
                                latestSelectTarget(tappedGeo.latitude, tappedGeo.longitude)
                            }
                            mv.postInvalidate()
                            return true
                        }

                        override fun onLongPress(e: MotionEvent?, mapView: MapView?): Boolean {
                            val ev = e ?: return false
                            val mv = mapView ?: return false
                            val tappedGeo = mv.projection.fromPixels(ev.x.toInt(), ev.y.toInt()) as? GeoPoint ?: return false
                            latestSelectTarget(tappedGeo.latitude, tappedGeo.longitude)
                            mv.postInvalidate()
                            return true
                        }
                    }

                    val guidePolyline = Polyline(this).apply {
                        outlinePaint.color = AndroidColor.parseColor("#F97316")
                        outlinePaint.strokeWidth = 7f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(24f, 16f), 0f)
                        isVisible = false
                    }
                    val polyline = Polyline(this).apply {
                        outlinePaint.color = AndroidColor.parseColor("#10B981")
                        outlinePaint.strokeWidth = 10f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                    val startM = Marker(this).apply {
                        icon = ContextCompat.getDrawable(ctx, R.drawable.ic_ride_start_marker)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { _, _ -> true }
                    }
                    val targetM = Marker(this).apply {
                        icon = ContextCompat.getDrawable(ctx, R.drawable.ic_target_destination_marker)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        setOnMarkerClickListener { _, mv ->
                            onClearTarget()
                            mv.invalidate()
                            true
                        }
                    }
                    val riderM = Marker(this).apply {
                        icon = ContextCompat.getDrawable(ctx, R.drawable.ic_rider_marker)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        rotation = toOsmdroidMarkerRotation(smoothedMarkerHeading)
                        setOnMarkerClickListener { _, _ -> true }
                    }

                    overlays.add(0, tapOverlay)
                    overlays.add(guidePolyline)
                    overlays.add(polyline)
                    overlays.add(startM)
                    overlays.add(targetM)
                    overlays.add(riderM)

                    targetGuidePolylineRef.value = guidePolyline
                    routePolylineRef.value = polyline
                    startMarkerRef.value = startM
                    targetMarkerRef.value = targetM
                    riderMarkerRef.value = riderM

                    applyOsmMapTheme(
                        mapView = this,
                        isDark = isDark,
                        darkMapColorFilter = darkMapColorFilter,
                        routePolyline = polyline,
                        guidePolyline = guidePolyline
                    )

                    onMapViewReady(this)
                }
            },
            update = { mapView ->
                applyOsmMapTheme(
                    mapView = mapView,
                    isDark = isDark,
                    darkMapColorFilter = darkMapColorFilter,
                    routePolyline = routePolylineRef.value,
                    guidePolyline = targetGuidePolylineRef.value
                )

                val targetLat = telemetry.targetLatitude
                val targetLng = telemetry.targetLongitude
                val targetGeoPoint = if (targetLat != null && targetLng != null) GeoPoint(targetLat, targetLng) else null

                targetGuidePolylineRef.value?.let { guide ->
                    if (targetGeoPoint != null && currentGeoPoint != null) {
                        val pts = if (targetRoutePoints.isNotEmpty()) {
                            val lastPt = targetRoutePoints.last()
                            if (lastPt.distanceToAsDouble(targetGeoPoint) > 2.0) {
                                targetRoutePoints + targetGeoPoint
                            } else {
                                targetRoutePoints
                            }
                        } else {
                            listOf(currentGeoPoint, targetGeoPoint)
                        }
                        guide.setPoints(pts)
                        guide.isVisible = true
                    } else {
                        guide.isVisible = false
                    }
                }

                targetMarkerRef.value?.let { targetM ->
                    if (targetGeoPoint != null) {
                        targetM.position = targetGeoPoint
                        targetM.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        targetM.icon = ContextCompat.getDrawable(
                            mapView.context,
                            R.drawable.ic_target_destination_marker
                        )
                        targetM.setVisible(true)
                        targetM.closeInfoWindow()
                    } else {
                        targetM.setVisible(false)
                    }
                }

                routePolylineRef.value?.let { polyline ->
                    if (routeGeoPoints.size > 1) {
                        polyline.setPoints(routeGeoPoints)
                        polyline.setVisible(true)
                    } else {
                        polyline.setVisible(false)
                    }
                }

                startMarkerRef.value?.let { startM ->
                    if (routeGeoPoints.isNotEmpty()) {
                        startM.position = routeGeoPoints.first()
                        startM.setVisible(true)
                        startM.closeInfoWindow()
                    } else {
                        startM.setVisible(false)
                    }
                }

                riderMarkerRef.value?.let { riderM ->
                    if (currentGeoPoint != null) {
                        riderM.position = currentGeoPoint
                        riderM.rotation = toOsmdroidMarkerRotation(smoothedMarkerHeading)
                        riderM.setVisible(true)
                        riderM.closeInfoWindow()

                        if (isCameraFollowing) {
                            mapView.controller.animateTo(currentGeoPoint)
                        }
                    } else {
                        riderM.setVisible(false)
                    }
                }

                mapView.invalidate()
            }
        )

        // Radar acquiring overlay if GPS not acquired yet
        if (currentGeoPoint == null) {
            GpsAcquiringMapOverlay(isDark = isDark)
        }

        // Top-Left: In Fullscreen, show Exit Fullscreen button alongside HUD Badge
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isFullscreen && onExitFullscreen != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                        .border(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
                        .clickable { onExitFullscreen() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MapBackArrowIcon(
                            modifier = Modifier.size(16.dp),
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                        )
                        Text(
                            text = "Exit",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                        )
                    }
                }
            }

            // HUD Badge (Speed HUD for Cycling, or custom Pace HUD for Walk/Run)
            if (hudBadgeContent != null) {
                hudBadgeContent()
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                        .border(1.dp, if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f km/h", if (!isLocationOff) telemetry.currentSpeedKmH else 0.0f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                        )
                    }
                }
            }
        }

        // Top-Right: Floating GPS Status Badge
        val gpsStatusIsLocked = !isLocationOff &&
            (telemetry.gpsSignalStatus == GpsSignalStatus.LOCKED || telemetry.gpsSignalStatus == GpsSignalStatus.FAIR)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                .border(
                    1.dp,
                    if (isLocationOff) (if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626))
                    else if (gpsStatusIsLocked) (if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A))
                    else (if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)),
                    RoundedCornerShape(10.dp)
                )
                .clickable { onPromptLocation() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isLocationOff) Icons.Rounded.GpsOff
                    else if (gpsStatusIsLocked) Icons.Rounded.GpsFixed
                    else Icons.Rounded.GpsNotFixed,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (isLocationOff) (if (isDark) Color(0xFFF87171) else Color(0xFFDC2626))
                    else if (gpsStatusIsLocked) (if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A))
                    else (if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706))
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (!isGpsEnabled) "Location Off"
                    else if (!hasLocationPermission) "No Permission"
                    else if (gpsStatusIsLocked) "GPS Locked"
                    else "Acquiring...",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            }
        }

        // Bottom-Left: Compact Est. Distance badge ONLY
        if (telemetry.targetLatitude != null && telemetry.targetLongitude != null) {
            val curDistM = if (!telemetry.isTracking) {
                routeEstimatedDistanceMeters ?: telemetry.distanceToTargetMeters
            } else {
                telemetry.distanceToTargetMeters ?: routeEstimatedDistanceMeters
            }
            val distText = if (curDistM != null && curDistM > 0f) {
                if (curDistM < 1000f) "${curDistM.roundToInt()} m"
                else String.format(Locale.US, "%.2f km", curDistM / 1000f)
            } else {
                "--"
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) Color(0xEE121619) else Color(0xF5FFFFFF))
                    .border(
                        1.dp,
                        if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = VitalPrimaryMint
                    )
                    Text(
                        text = "Est. Distance: $distText",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                    )
                }
            }
        }

        // Bottom-Right: Zoom In/Out Controls (+ / -) stacked vertically above Recenter FAB
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 62.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Zoom In (+)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                    .border(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1), CircleShape)
                    .clickable {
                        onCameraFollowingChange(false)
                        localMapView?.let { mv ->
                            mv.controller.zoomIn()
                            onZoomChange(mv.zoomLevelDouble)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                ZoomInIcon(
                    modifier = Modifier.size(16.dp),
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            }

            // Zoom Out (-)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF))
                    .border(1.dp, if (isDark) Color(0xFF2A323D) else Color(0xFFCBD5E1), CircleShape)
                    .clickable {
                        onCameraFollowingChange(false)
                        localMapView?.let { mv ->
                            mv.controller.zoomOut()
                            onZoomChange(mv.zoomLevelDouble)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                ZoomOutIcon(
                    modifier = Modifier.size(16.dp),
                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
                )
            }
        }

        // Floating Re-Center / Follow Me FAB on Bottom-Right
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(if (isCameraFollowing) (if (isDark) Color(0xFF10B981) else Color(0xFF0F9F7A)) else (if (isDark) Color(0xDD121619) else Color(0xEEFFFFFF)))
                .clickable {
                    onCameraFollowingChange(true)
                    currentGeoPoint?.let { pt ->
                        localMapView?.controller?.apply {
                            setZoom(17.0)
                            animateTo(pt)
                        }
                        onZoomChange(17.0)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MyLocation,
                contentDescription = "Re-center Camera",
                modifier = Modifier.size(20.dp),
                tint = if (isCameraFollowing) Color.White else (if (isDark) CarbonDarkTextPrimary else Color(0xFF1F2937))
            )
        }

        if (isFullscreen && fullscreenOverlayContent != null) {
            fullscreenOverlayContent()
        }
    }
}

/**
 * Shared dark-themed OpenStreetMap destination search field + two-line proximity-ranked dropdown.
 */
@Composable
fun DestinationSearchPanel(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<NominatimPlace>,
    isSearching: Boolean,
    isDark: Boolean,
    onSearchTriggered: () -> Unit,
    onPlaceSelected: (NominatimPlace) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = "Search destination / place"
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDark) Color(0xEB151A20) else Color(0xF5FFFFFF))
                .border(1.dp, if (isDark) Color(0xFF2E3844) else Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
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
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    cursorBrush = SolidColor(VitalPrimaryMint),
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B)
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (results.isNotEmpty()) {
                            onPlaceSelected(results.first())
                        } else {
                            onSearchTriggered()
                        }
                    }),
                    decorationBox = { innerTextField ->
                        if (query.isEmpty()) {
                            Text(
                                text = placeholderText,
                                fontSize = 12.sp,
                                color = if (isDark) CarbonDarkTextSecondary else Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                } else if (query.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear Search",
                        tint = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onClear() }
                    )
                }
            }
        }

        if (results.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDark) Color(0xF5192026) else Color(0xFCFFFFFF)
                ),
                border = BorderStroke(1.dp, if (isDark) Color(0xFF2E3844) else Color(0xFFCBD5E1)),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(modifier = Modifier.padding(vertical = 2.dp)) {
                    results.take(5).forEachIndexed { index, place ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlaceSelected(place) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Place,
                                contentDescription = null,
                                tint = VitalPrimaryMint,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.shortTitle,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDark) CarbonDarkTextPrimary else Color(0xFF1E293B),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = place.areaSubtitle.ifBlank { place.displayName },
                                    fontSize = 10.5.sp,
                                    color = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (index < minOf(results.size, 5) - 1) {
                            HorizontalDivider(
                                color = if (isDark) Color(0xFF252D37) else Color(0xFFE2E8F0),
                                thickness = 0.5.dp
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Overlay displayed while acquiring initial GPS satellite fix.
 */
@Composable
fun GpsAcquiringMapOverlay(
    isDark: Boolean,
    title: String = "Connecting to Satellite GPS",
    subtitle: String = "Streaming live position & drawing route trail as you move..."
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) Color(0xFF13171B) else Color(0xFFF8FAFC)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(20.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0xFF1E2830) else Color(0xFFE2E8F0)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = if (isDark) Color(0xFF34D399) else Color(0xFF0F9F7A)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

fun fitMapToPoints(mapView: MapView?, p1: GeoPoint, p2: GeoPoint) {
    if (mapView == null) return
    val applyFit = {
        try {
            val minLat = minOf(p1.latitude, p2.latitude)
            val maxLat = maxOf(p1.latitude, p2.latitude)
            val minLng = minOf(p1.longitude, p2.longitude)
            val maxLng = maxOf(p1.longitude, p2.longitude)
            val deltaLat = (maxLat - minLat).coerceAtLeast(0.005)
            val deltaLng = (maxLng - minLng).coerceAtLeast(0.005)
            val box = BoundingBox(
                maxLat + deltaLat * 0.25,
                maxLng + deltaLng * 0.25,
                minLat - deltaLat * 0.25,
                minLng - deltaLng * 0.25
            )
            mapView.zoomToBoundingBox(box, true, 80)
        } catch (_: Exception) {
            mapView.controller.animateTo(p2)
        }
    }
    if (mapView.width > 0 && mapView.height > 0) {
        applyFit()
    } else {
        mapView.post { applyFit() }
    }
}

/**
 * osmdroid Marker.setRotation() negates mBearing internally (pOrientation = -mapOrientation - mBearing).
 * Negating the clockwise compass/GPS heading ensures a 0-degree North-up arrow points forward.
 */
fun toOsmdroidMarkerRotation(compassHeadingDeg: Float): Float {
    val normalized = ((compassHeadingDeg % 360f) + 360f) % 360f
    return if (normalized == 0f) 0f else -normalized
}

fun calculateBearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val y = Math.sin(deltaLambda) * Math.cos(phi2)
    val x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda)
    val theta = Math.atan2(y, x)
    return (Math.toDegrees(theta) + 360.0) % 360.0
}

@Composable
private fun MapBackArrowIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.65f, h * 0.15f)
            lineTo(w * 0.25f, h * 0.5f)
            lineTo(w * 0.65f, h * 0.85f)
        }
        drawPath(path = path, color = color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun FullscreenIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val corner = w * 0.3f
        val stroke = 2.dp.toPx()
        val path = Path().apply {
            // Top-Left
            moveTo(0f, corner); lineTo(0f, 0f); lineTo(corner, 0f)
            // Top-Right
            moveTo(w - corner, 0f); lineTo(w, 0f); lineTo(w, corner)
            // Bottom-Right
            moveTo(w, h - corner); lineTo(w, h); lineTo(w - corner, h)
            // Bottom-Left
            moveTo(corner, h); lineTo(0f, h); lineTo(0f, h - corner)
        }
        drawPath(path = path, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun FullscreenExitIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val corner = w * 0.3f
        val stroke = 2.dp.toPx()
        val path = Path().apply {
            // Top-Left (pointing inwards)
            moveTo(0f, corner); lineTo(corner, corner); lineTo(corner, 0f)
            // Top-Right
            moveTo(w, corner); lineTo(w - corner, corner); lineTo(w - corner, 0f)
            // Bottom-Right
            moveTo(w, h - corner); lineTo(w - corner, h - corner); lineTo(w - corner, h)
            // Bottom-Left
            moveTo(0f, h - corner); lineTo(corner, h - corner); lineTo(corner, h)
        }
        drawPath(path = path, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ZoomInIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.2.dp.toPx()
        drawLine(color = color, start = Offset(w * 0.2f, h * 0.5f), end = Offset(w * 0.8f, h * 0.5f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.5f, h * 0.2f), end = Offset(w * 0.5f, h * 0.8f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun ZoomOutIcon(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.2.dp.toPx()
        drawLine(color = color, start = Offset(w * 0.2f, h * 0.5f), end = Offset(w * 0.8f, h * 0.5f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}
