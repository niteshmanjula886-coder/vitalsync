package com.simats.vitalsync.ui.vitals

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simats.vitalsync.data.sensor.PpgHeartRateProcessor
import com.simats.vitalsync.data.sensor.PpgMeasurementState
import com.simats.vitalsync.data.sensor.PpgSignalQuality
import com.simats.vitalsync.ui.theme.CarbonDarkBackground
import com.simats.vitalsync.ui.theme.CarbonDarkBorder
import com.simats.vitalsync.ui.theme.CarbonDarkSurface
import com.simats.vitalsync.ui.theme.CarbonDarkTextPrimary
import com.simats.vitalsync.ui.theme.CarbonDarkTextSecondary
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import com.simats.vitalsync.ui.theme.VitalTealDark
import java.util.concurrent.Executors

/**
 * Modal bottom sheet for smartwatch-free on-device CameraX PPG heart-rate spot-check.
 * Automatically enables the rear torch during measurement and disables it on finish, cancel, or dispose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraPpgHeartRateSheet(
    isSaving: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onSaveReading: (bpm: Int) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = MaterialTheme.colorScheme.background == CarbonDarkBackground
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val processor = remember { PpgHeartRateProcessor(targetDurationMs = 16_000L) }
    var measurement by remember { mutableStateOf(PpgMeasurementState()) }
    var isScanning by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var torchStatusMessage by remember { mutableStateOf<String?>(null) }
    var lastFrameTimestampMs by remember { mutableLongStateOf(0L) }

    // Expire live BPM if fresh valid camera frames stall for > 1.5s during scanning
    LaunchedEffect(isScanning, measurement.isFingerPresent) {
        while (isScanning && measurement.isFingerPresent) {
            delay(400L)
            val lastTs = lastFrameTimestampMs
            if (lastTs > 0L && (System.currentTimeMillis() - lastTs) > PpgHeartRateProcessor.MAX_SAMPLE_GAP_MS) {
                processor.reset()
                measurement = PpgMeasurementState(
                    isFingerPresent = false,
                    signalQuality = PpgSignalQuality.NO_FINGER,
                    statusMessage = "Signal interrupted - place fingertip back over the camera & flash"
                )
            }
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val cameraManager = remember { context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager }
    val rearFlashCameraId = remember(cameraManager) {
        try {
            cameraManager?.cameraIdList?.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                facing == CameraCharacteristics.LENS_FACING_BACK && hasFlash
            }
        } catch (_: Exception) {
            null
        }
    }
    var usedCameraManagerTorch by remember { mutableStateOf(false) }
    var isExposureLockedForFinger by remember { mutableStateOf(false) }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    fun disableTorchAndUnbind() {
        isExposureLockedForFinger = false
        try {
            boundCamera?.cameraControl?.enableTorch(false)
        } catch (_: Exception) {
        }
        try {
            boundProvider?.unbindAll()
        } catch (_: Exception) {
        }
        if (rearFlashCameraId != null) {
            try {
                cameraManager?.setTorchMode(rearFlashCameraId, false)
            } catch (_: Exception) {
            }
            usedCameraManagerTorch = false
        }
        boundCamera = null
    }

    // Lock AE/AWB/AF and step exposure down slightly once finger covers the lens to avoid 255 red clipping
    LaunchedEffect(measurement.isFingerPresent, isScanning, boundCamera) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (!isScanning) return@LaunchedEffect
        try {
            val cam2Control = Camera2CameraControl.from(cam.cameraControl)
            if (measurement.isFingerPresent && !isExposureLockedForFinger) {
                val expState = cam.cameraInfo.exposureState
                if (expState.isExposureCompensationSupported) {
                    val range = expState.exposureCompensationRange
                    val targetEv = (-2).coerceIn(range.lower, range.upper)
                    cam.cameraControl.setExposureCompensationIndex(targetEv)
                }
                val lockOpts = CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                    .build()
                cam2Control.setCaptureRequestOptions(lockOpts)
                isExposureLockedForFinger = true
            } else if (!measurement.isFingerPresent && isExposureLockedForFinger) {
                val expState = cam.cameraInfo.exposureState
                if (expState.isExposureCompensationSupported) {
                    cam.cameraControl.setExposureCompensationIndex(0)
                }
                val unlockOpts = CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, false)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, false)
                    .build()
                cam2Control.setCaptureRequestOptions(unlockOpts)
                isExposureLockedForFinger = false
            }
        } catch (_: Exception) {
        }
    }

    // Turn off torch immediately when measurement completes
    LaunchedEffect(measurement.isComplete) {
        if (measurement.isComplete) {
            isScanning = false
            disableTorchAndUnbind()
        }
    }

    // Bind CameraX ImageAnalysis + torch when permission is granted and scanning is active
    DisposableEffect(hasCameraPermission, isScanning, lifecycleOwner) {
        if (!hasCameraPermission || !isScanning) {
            return@DisposableEffect onDispose {}
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var cancelled = false

        cameraProviderFuture.addListener({
            if (cancelled) return@addListener
            try {
                val provider = cameraProviderFuture.get()
                boundProvider = provider
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        val roi = PpgHeartRateProcessor.extractCenterRoiMetrics(imageProxy)
                        val sensorTimestampNs = imageProxy.imageInfo.timestamp
                        val wallNowMs = System.currentTimeMillis()
                        val updated = processor.onFrameSampleNs(
                            timestampNs = sensorTimestampNs,
                            meanRed = roi.meanRed,
                            meanCr = roi.meanCr,
                            meanCb = roi.meanCb,
                            meanLuma = roi.meanLuma
                        )
                        mainExecutor.execute {
                            lastFrameTimestampMs = wallNowMs
                            measurement = updated
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                provider.unbindAll()
                val rearFlashSelector = CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                    .addCameraFilter { cameraInfos ->
                        cameraInfos.filter { it.hasFlashUnit() }.ifEmpty { cameraInfos }
                    }
                    .build()

                if (!provider.hasCamera(rearFlashSelector)) {
                    cameraError = "Rear camera is unavailable on this device."
                    return@addListener
                }

                val preview = Preview.Builder()
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }

                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    rearFlashSelector,
                    preview,
                    analysis
                )
                boundCamera = camera
                if (camera.cameraInfo.hasFlashUnit()) {
                    torchStatusMessage = null
                    val torchFuture = camera.cameraControl.enableTorch(true)
                    torchFuture.addListener({
                        try {
                            torchFuture.get()
                        } catch (_: Exception) {
                            if (rearFlashCameraId != null) {
                                try {
                                    cameraManager?.setTorchMode(rearFlashCameraId, true)
                                    usedCameraManagerTorch = true
                                    torchStatusMessage = null
                                } catch (_: Exception) {
                                    torchStatusMessage = "Rear flash could not be enabled. Keep the rear lens in bright light."
                                }
                            } else {
                                torchStatusMessage = "Rear flash could not be enabled. Keep the rear lens in bright light."
                            }
                        }
                    }, mainExecutor)
                } else if (rearFlashCameraId != null) {
                    try {
                        cameraManager?.setTorchMode(rearFlashCameraId, true)
                        usedCameraManagerTorch = true
                        torchStatusMessage = null
                    } catch (_: Exception) {
                        torchStatusMessage = "Rear flash unit is unavailable on this device. Place your fingertip on the rear lens in bright ambient light."
                    }
                } else {
                    torchStatusMessage = "Rear flash unit is unavailable on this device. Place your fingertip on the rear lens in bright ambient light."
                }
                cameraError = null
            } catch (e: Exception) {
                cameraError = e.message ?: "Unable to start rear camera for pulse detection."
            }
        }, mainExecutor)

        onDispose {
            cancelled = true
            disableTorchAndUnbind()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            disableTorchAndUnbind()
            analysisExecutor.shutdown()
        }
    }

    val containerBg = if (isDark) CarbonDarkSurface else Color.White
    val cardBg = if (isDark) Color(0xFF151C24) else Color(0xFFF8FAFC)
    val borderColor = if (isDark) CarbonDarkBorder else Color(0xFFE2E8F0)
    val primaryText = if (isDark) CarbonDarkTextPrimary else Color(0xFF111827)
    val secondaryText = if (isDark) CarbonDarkTextSecondary else Color(0xFF64748B)
    val accentTint = if (isDark) Color(0xFF34D399) else VitalTealDark

    val qualityColor = when (measurement.signalQuality) {
        PpgSignalQuality.GOOD -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
        PpgSignalQuality.HOLD_STEADY -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
        PpgSignalQuality.NO_FINGER -> secondaryText
    }
    val qualityLabel = when (measurement.signalQuality) {
        PpgSignalQuality.GOOD -> "Good Signal"
        PpgSignalQuality.HOLD_STEADY -> "Hold Steady"
        PpgSignalQuality.NO_FINGER -> "No Finger"
    }

    ModalBottomSheet(
        onDismissRequest = {
            isScanning = false
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = containerBg,
        contentColor = primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Hidden 1dp PreviewView keeps CameraX Preview + HAL 3A/torch pipeline active without screen-light overlays
            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f)
            )

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = accentTint
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Camera Heart Rate Check",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText
                    )
                }
                IconButton(
                    onClick = {
                        isScanning = false
                        onDismiss()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = secondaryText
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!hasCameraPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardBg)
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Camera Permission Required",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "VitalSync uses your rear camera and flash locally to detect fingertip pulse changes. No images or video leave your device.",
                        fontSize = 12.5.sp,
                        color = secondaryText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = accentTint, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Grant Camera Access", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (cameraError != null) {
                Text(
                    text = cameraError ?: "Camera unavailable",
                    fontSize = 13.sp,
                    color = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                // Live Progress Ring & BPM Readout
                Box(
                    modifier = Modifier.size(164.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val trackColor = if (isDark) Color(0xFF232C36) else Color(0xFFE2E8F0)
                    val progressColor = if (measurement.isComplete) accentTint else VitalPrimaryMint
                    Canvas(modifier = Modifier.size(164.dp)) {
                        val strokePx = 10.dp.toPx()
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = progressColor,
                            startAngle = -90f,
                            sweepAngle = 360f * measurement.progressFraction.coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Color(0xFFEF4444)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = (measurement.finalBpm ?: measurement.liveBpm)?.toString() ?: "--",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = primaryText
                        )
                        Text(
                            text = "BPM · ${measurement.elapsedSeconds}s / 16s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = secondaryText
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Signal Quality Pill & Instruction
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardBg)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(qualityColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = qualityLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = qualityColor
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = measurement.statusMessage,
                    fontSize = 12.5.sp,
                    color = secondaryText,
                    textAlign = TextAlign.Center
                )

                if (!torchStatusMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = torchStatusMessage!!,
                        fontSize = 11.5.sp,
                        color = secondaryText,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Real-time Pulse Waveform Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardBg)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    val pts = measurement.waveformPoints
                    Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                        val midY = size.height / 2f
                        drawLine(
                            color = borderColor,
                            start = androidx.compose.ui.geometry.Offset(0f, midY),
                            end = androidx.compose.ui.geometry.Offset(size.width, midY),
                            strokeWidth = 1.dp.toPx()
                        )
                        if (pts.size >= 2) {
                            val path = Path()
                            val stepX = size.width / (pts.size - 1).coerceAtLeast(1)
                            pts.forEachIndexed { idx, v ->
                                val x = idx * stepX
                                val y = midY - (v * (size.height * 0.42f))
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = VitalPrimaryMint,
                                style = Stroke(
                                    width = 2.2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }
            }

            if (!serverError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = serverError,
                    fontSize = 12.sp,
                    color = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Footer Buttons
            if (measurement.isComplete && measurement.isFingerPresent && measurement.finalBpm != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            processor.reset()
                            measurement = PpgMeasurementState()
                            isScanning = true
                        },
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, borderColor)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = primaryText
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retake", color = primaryText, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = { onSaveReading(measurement.finalBpm!!) },
                        enabled = !isSaving,
                        modifier = Modifier.weight(1.4f).height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentTint,
                            contentColor = Color.White
                        )
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text(
                                text = "Save ${measurement.finalBpm} BPM",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {
                        isScanning = false
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, borderColor)
                ) {
                    Text("Cancel", color = primaryText, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
