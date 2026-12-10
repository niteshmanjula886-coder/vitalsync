package com.simats.vitalsync.data.sensor

import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PpgSignalQuality {
    NO_FINGER,
    HOLD_STEADY,
    GOOD
}

data class PpgRoiSample(
    val meanRed: Double,
    val meanCr: Double,
    val meanCb: Double,
    val meanLuma: Double
)

data class PpgMeasurementState(
    val isFingerPresent: Boolean = false,
    val progressFraction: Float = 0f,
    val elapsedSeconds: Int = 0,
    val liveBpm: Int? = null,
    val finalBpm: Int? = null,
    val signalQuality: PpgSignalQuality = PpgSignalQuality.NO_FINGER,
    val statusMessage: String = "Place your fingertip gently over the rear camera & flash",
    val waveformPoints: List<Float> = emptyList(),
    val isComplete: Boolean = false
)

/**
 * On-device PPG heart-rate DSP pipeline for CameraX YUV_420_888 frames.
 * Uses actual ImageProxy.imageInfo.timestamp values (converted from nanoseconds to seconds)
 * for zero-phase 0.7 Hz - 3.0 Hz bandpass filtering, parabolic sub-frame peak interpolation,
 * >= 0.45s refractory gating, MAD/trimmed-mean RR BPM calculation, and SQI outlier rejection.
 */
class PpgHeartRateProcessor(
    private val targetDurationMs: Long = 16_000L
) {
    private data class Sample(val timestampSec: Double, val redValue: Double)

    private val samples = mutableListOf<Sample>()
    private var fingerStartSec: Double? = null
    private var lastSampleTimestampSec: Double? = null
    private var lastValidBpm: Int? = null
    private var lastValidBpmTimestampSec: Double? = null
    private var lastPeakTimestampSec: Double? = null
    private var hadFingerContactInSession: Boolean = false

    fun reset() {
        samples.clear()
        fingerStartSec = null
        lastSampleTimestampSec = null
        lastValidBpm = null
        lastValidBpmTimestampSec = null
        lastPeakTimestampSec = null
    }

    /**
     * Convenience wrapper accepting millisecond timestamps (e.g. unit tests).
     */
    fun onFrameSample(
        timestampMs: Long,
        meanRed: Double,
        meanCr: Double,
        meanCb: Double = 110.0,
        meanLuma: Double = 140.0
    ): PpgMeasurementState = onFrameSampleNs(
        timestampNs = timestampMs * 1_000_000L,
        meanRed = meanRed,
        meanCr = meanCr,
        meanCb = meanCb,
        meanLuma = meanLuma
    )

    /**
     * Feeds a single frame's center-ROI color/brightness metrics with hardware sensor timestamp (ns).
     * Immediately resets active peak intervals and live BPM if [isFingerPresent] is false.
     */
    fun onFrameSampleNs(
        timestampNs: Long,
        meanRed: Double,
        meanCr: Double,
        meanCb: Double = 110.0,
        meanLuma: Double = 140.0
    ): PpgMeasurementState {
        val timestampSec = timestampNs / 1_000_000_000.0
        val isFingerPresent = isFingerDetected(
            meanRed = meanRed,
            meanCr = meanCr,
            meanCb = meanCb,
            meanLuma = meanLuma
        )

        if (!isFingerPresent) {
            val wasPreviouslyOnLens = hadFingerContactInSession || samples.isNotEmpty() || lastValidBpm != null
            reset()
            return PpgMeasurementState(
                isFingerPresent = false,
                progressFraction = 0f,
                elapsedSeconds = 0,
                liveBpm = null,
                finalBpm = null,
                signalQuality = PpgSignalQuality.NO_FINGER,
                statusMessage = if (wasPreviouslyOnLens) {
                    "Finger removed - place your fingertip back over the camera & flash"
                } else {
                    "Place your fingertip gently over the rear camera & flash"
                },
                waveformPoints = emptyList(),
                isComplete = false
            )
        }

        val prevSec = lastSampleTimestampSec
        if (prevSec != null && ((timestampSec - prevSec) > MAX_SAMPLE_GAP_SEC || timestampSec < prevSec)) {
            reset()
        }

        hadFingerContactInSession = true
        lastSampleTimestampSec = timestampSec
        if (fingerStartSec == null) {
            fingerStartSec = timestampSec
        }

        samples.add(Sample(timestampSec, meanRed))
        val cutoffSec = timestampSec - WINDOW_RETENTION_SEC
        while (samples.isNotEmpty() && samples.first().timestampSec < cutoffSec) {
            samples.removeAt(0)
        }

        val targetDurationSec = targetDurationMs / 1000.0
        val elapsedSecExact = (timestampSec - (fingerStartSec ?: timestampSec)).coerceAtLeast(0.0)
        val progress = (elapsedSecExact / targetDurationSec).toFloat().coerceIn(0f, 1f)
        val elapsedSec = elapsedSecExact.toInt()

        val filtered = zeroPhaseBandpass(samples)
        val waveform = normalizeWaveform(filtered.takeLast(WAVEFORM_DISPLAY_POINTS))
        val eval = evaluateSqiAndBpm(samples, filtered, meanRed)

        if (eval.bpm != null) {
            lastValidBpm = eval.bpm
            lastValidBpmTimestampSec = timestampSec
        } else {
            val lastBpmSec = lastValidBpmTimestampSec
            if (lastBpmSec != null && (timestampSec - lastBpmSec) > MAX_SAMPLE_GAP_SEC) {
                lastValidBpm = null
                lastValidBpmTimestampSec = null
            }
        }

        val peakAgeOk = lastPeakTimestampSec?.let { (timestampSec - it) <= MAX_PEAK_STALENESS_SEC } ?: false
        val activeBpm = eval.bpm ?: if (peakAgeOk && eval.sqiOk) lastValidBpm else null

        val isComplete = isFingerPresent && elapsedSecExact >= targetDurationSec && activeBpm != null && eval.sqiOk
        val quality = when {
            samples.size < MIN_SAMPLES_FOR_ESTIMATE -> PpgSignalQuality.HOLD_STEADY
            !eval.sqiOk -> PpgSignalQuality.HOLD_STEADY
            activeBpm != null -> PpgSignalQuality.GOOD
            else -> PpgSignalQuality.HOLD_STEADY
        }

        val status = when {
            isComplete -> "Measurement complete"
            eval.pressurePrompt != null -> eval.pressurePrompt
            quality == PpgSignalQuality.GOOD -> "Good pulse signal - hold steady"
            else -> "Detecting pulse - hold fingertip lightly on the lens"
        }

        return PpgMeasurementState(
            isFingerPresent = true,
            progressFraction = if (isComplete) 1f else progress,
            elapsedSeconds = elapsedSec,
            liveBpm = activeBpm,
            finalBpm = if (isComplete) activeBpm else null,
            signalQuality = quality,
            statusMessage = status,
            waveformPoints = waveform,
            isComplete = isComplete
        )
    }

    /**
     * Zero-phase 0.7 Hz - 3.0 Hz bandpass filter using actual sample timestamps:
     * 1) Symmetric centered moving-average detrending (+/- 0.35s) removes DC & < 0.7 Hz drift without phase lag.
     * 2) Symmetric time-weighted Gaussian smoothing (+/- 0.08s, sigma=0.045s) attenuates > 3.0 Hz noise without phase lag.
     */
    private fun zeroPhaseBandpass(input: List<Sample>): List<Double> {
        if (input.size < 5) return emptyList()
        val detrended = DoubleArray(input.size)
        var left = 0
        var right = 0
        var runningSum = 0.0

        for (i in input.indices) {
            val t = input[i].timestampSec
            while (right < input.size && input[right].timestampSec <= t + DETREND_HALF_WINDOW_SEC) {
                runningSum += input[right].redValue
                right++
            }
            while (left < i && input[left].timestampSec < t - DETREND_HALF_WINDOW_SEC) {
                runningSum -= input[left].redValue
                left++
            }
            val count = (right - left).coerceAtLeast(1)
            detrended[i] = input[i].redValue - (runningSum / count)
        }

        val smoothed = ArrayList<Double>(input.size)
        for (i in input.indices) {
            val ti = input[i].timestampSec
            var weightedSum = 0.0
            var totalWeight = 0.0

            var j = i
            while (j >= 0 && (ti - input[j].timestampSec) <= SMOOTH_HALF_WINDOW_SEC) {
                val dt = ti - input[j].timestampSec
                val w = exp(-(dt * dt) / (2.0 * SMOOTH_SIGMA_SEC * SMOOTH_SIGMA_SEC))
                weightedSum += w * detrended[j]
                totalWeight += w
                j--
            }
            j = i + 1
            while (j < input.size && (input[j].timestampSec - ti) <= SMOOTH_HALF_WINDOW_SEC) {
                val dt = input[j].timestampSec - ti
                val w = exp(-(dt * dt) / (2.0 * SMOOTH_SIGMA_SEC * SMOOTH_SIGMA_SEC))
                weightedSum += w * detrended[j]
                totalWeight += w
                j++
            }

            smoothed.add(if (totalWeight > 0.0) weightedSum / totalWeight else detrended[i])
        }
        return smoothed
    }

    private data class SqiEvalResult(
        val bpm: Int?,
        val sqiOk: Boolean,
        val pressurePrompt: String?
    )

    private fun evaluateSqiAndBpm(
        rawSamples: List<Sample>,
        signal: List<Double>,
        latestRed: Double
    ): SqiEvalResult {
        if (latestRed >= CLIPPING_RED_THRESHOLD) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Signal saturated - lighten finger pressure slightly"
            )
        }
        if (rawSamples.size < MIN_SAMPLES_FOR_ESTIMATE || signal.size != rawSamples.size) {
            return SqiEvalResult(bpm = null, sqiOk = true, pressurePrompt = null)
        }

        // Trim 0.35s edge transients from symmetric detrending
        val firstValidSec = rawSamples.first().timestampSec + DETREND_HALF_WINDOW_SEC
        val lastValidSec = rawSamples.last().timestampSec - 0.10
        val startIdx = rawSamples.indexOfFirst { it.timestampSec >= firstValidSec }.coerceAtLeast(2)
        val endIdx = rawSamples.indexOfLast { it.timestampSec <= lastValidSec }.coerceAtMost(signal.lastIndex - 1)
        if (endIdx <= startIdx + 12) {
            return SqiEvalResult(bpm = null, sqiOk = true, pressurePrompt = null)
        }

        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        var sum = 0.0
        var count = 0
        for (i in startIdx..endIdx) {
            val v = signal[i]
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
            sum += v
            count++
        }
        val peakToPeak = maxVal - minVal
        if (peakToPeak < MIN_P2P_AMPLITUDE) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Weak pulse signal - lighten your finger pressure"
            )
        }
        if (peakToPeak > MAX_P2P_MOTION_ARTIFACT) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Too much movement - hold fingertip steady"
            )
        }

        val mean = sum / count
        var sqSum = 0.0
        for (i in startIdx..endIdx) {
            val d = signal[i] - mean
            sqSum += d * d
        }
        val stdDev = sqrt(sqSum / count)
        if (stdDev < MIN_STD_DEV) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Weak pulse signal - lighten your finger pressure"
            )
        }

        val dynamicProminence = mean + 0.35 * stdDev
        val peakTimesSec = mutableListOf<Double>()
        var lastPeakSec = Double.NEGATIVE_INFINITY

        for (i in (startIdx + 1) until endIdx) {
            val y0 = signal[i - 1]
            val y1 = signal[i]
            val y2 = signal[i + 1]
            if (y1 > dynamicProminence && y1 > y0 && y1 >= y2) {
                // Parabolic sub-frame peak interpolation using actual timestamps
                val denom = 2.0 * (y0 - 2.0 * y1 + y2)
                val delta = if (abs(denom) > 1e-9) ((y0 - y2) / denom).coerceIn(-0.5, 0.5) else 0.0
                val halfSpanSec = (rawSamples[i + 1].timestampSec - rawSamples[i - 1].timestampSec) / 2.0
                val peakSec = rawSamples[i].timestampSec + delta * halfSpanSec

                if (lastPeakSec == Double.NEGATIVE_INFINITY || (peakSec - lastPeakSec) >= REFRACTORY_PERIOD_SEC) {
                    peakTimesSec.add(peakSec)
                    lastPeakSec = peakSec
                }
            }
        }

        if (peakTimesSec.size < 4) {
            return SqiEvalResult(bpm = null, sqiOk = true, pressurePrompt = null)
        }

        val newestSec = rawSamples.last().timestampSec
        val latestPeakSec = peakTimesSec.last()
        if ((newestSec - latestPeakSec) > MAX_PEAK_STALENESS_SEC) {
            lastPeakTimestampSec = null
            return SqiEvalResult(bpm = null, sqiOk = false, pressurePrompt = "Hold fingertip steady over lens")
        }
        lastPeakTimestampSec = latestPeakSec

        val rawIbisSec = mutableListOf<Double>()
        for (i in 1 until peakTimesSec.size) {
            val ibiSec = peakTimesSec[i] - peakTimesSec[i - 1]
            if (ibiSec in REFRACTORY_PERIOD_SEC..MAX_IBI_SEC) {
                rawIbisSec.add(ibiSec)
            }
        }
        if (rawIbisSec.size < 3) {
            return SqiEvalResult(bpm = null, sqiOk = false, pressurePrompt = "Irregular signal - adjust finger pressure")
        }

        // Median + +/-20% inlier filtering to discard missed-beat or double-peak outliers
        val sorted = rawIbisSec.sorted()
        val medianIbiSec = sorted[sorted.size / 2]
        val inliers = sorted.filter { abs(it - medianIbiSec) <= INLIER_TOLERANCE_RATIO * medianIbiSec }
        val inlierRatio = inliers.size.toDouble() / sorted.size.toDouble()
        if (inliers.size < 3 || inlierRatio < MIN_INLIER_RATIO) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Erratic pulse intervals - lighten finger pressure and hold steady"
            )
        }

        // SQI stability check on inliers
        val inlierMean = inliers.average()
        var inlierVar = 0.0
        for (ibi in inliers) {
            val d = ibi - inlierMean
            inlierVar += d * d
        }
        val inlierCv = sqrt(inlierVar / inliers.size) / max(1e-6, inlierMean)
        if (inlierCv > MAX_INLIER_IBI_CV) {
            return SqiEvalResult(
                bpm = null,
                sqiOk = false,
                pressurePrompt = "Unstable signal - lighten finger pressure and hold still"
            )
        }

        // Trimmed mean of inliers (drop lowest and highest if >= 5 inliers)
        val trimmed = if (inliers.size >= 5) inliers.subList(1, inliers.size - 1) else inliers
        val finalIbiSec = trimmed.average()
        val bpm = (60.0 / finalIbiSec).roundToInt().coerceIn(MIN_BPM, MAX_BPM)
        return SqiEvalResult(bpm = bpm, sqiOk = true, pressurePrompt = null)
    }

    private fun normalizeWaveform(points: List<Double>): List<Float> {
        if (points.isEmpty()) return emptyList()
        var maxAbs = 0.001
        for (p in points) {
            maxAbs = max(maxAbs, abs(p))
        }
        return points.map { (it / maxAbs).toFloat().coerceIn(-1f, 1f) }
    }

    companion object {
        const val MIN_BPM = 42
        const val MAX_BPM = 180
        const val MAX_SAMPLE_GAP_MS = 1_500L
        const val REFRACTORY_PERIOD_SEC = 0.45 // >= 0.45s minimum peak interval
        private const val MAX_SAMPLE_GAP_SEC = 1.5
        private const val MAX_IBI_SEC = 60.0 / MIN_BPM // ~1.428s
        private const val MAX_PEAK_STALENESS_SEC = 2.0
        private const val DETREND_HALF_WINDOW_SEC = 0.35 // 0.7s centered window (~0.7 Hz high-pass)
        private const val SMOOTH_HALF_WINDOW_SEC = 0.08
        private const val SMOOTH_SIGMA_SEC = 0.045 // ~3.0 Hz low-pass
        private const val WINDOW_RETENTION_SEC = 18.0
        private const val MIN_SAMPLES_FOR_ESTIMATE = 45
        private const val WAVEFORM_DISPLAY_POINTS = 80
        private const val MIN_CR_FOR_FINGER = 138.0
        private const val MIN_RED_FOR_FINGER = 135.0
        private const val MIN_CR_CB_DELTA = 12.0
        private const val MIN_LUMA_FOR_FINGER = 35.0
        private const val CLIPPING_RED_THRESHOLD = 252.0
        private const val MIN_P2P_AMPLITUDE = 0.12
        private const val MAX_P2P_MOTION_ARTIFACT = 45.0
        private const val MIN_STD_DEV = 0.03
        private const val INLIER_TOLERANCE_RATIO = 0.20
        private const val MIN_INLIER_RATIO = 0.60
        private const val MAX_INLIER_IBI_CV = 0.18

        fun isFingerDetected(
            meanRed: Double,
            meanCr: Double,
            meanCb: Double,
            meanLuma: Double
        ): Boolean {
            return meanLuma >= MIN_LUMA_FOR_FINGER &&
                meanRed >= MIN_RED_FOR_FINGER &&
                meanCr >= MIN_CR_FOR_FINGER &&
                (meanCr - meanCb) >= MIN_CR_CB_DELTA
        }

        /**
         * Computes mean Red, Cr (V), Cb (U), and Luma (Y) from the center 40%x40% ROI of a YUV_420_888 ImageProxy.
         */
        fun extractCenterRoiMetrics(image: ImageProxy): PpgRoiSample {
            if (image.planes.size < 3) return PpgRoiSample(0.0, 0.0, 128.0, 0.0)
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return PpgRoiSample(0.0, 0.0, 128.0, 0.0)

            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val yBuf = yPlane.buffer
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer
            val yRowStride = yPlane.rowStride
            val yPixStride = yPlane.pixelStride
            val uRowStride = uPlane.rowStride
            val uPixStride = uPlane.pixelStride
            val vRowStride = vPlane.rowStride
            val vPixStride = vPlane.pixelStride

            val startX = (width * 0.30).toInt()
            val endX = (width * 0.70).toInt()
            val startY = (height * 0.30).toInt()
            val endY = (height * 0.70).toInt()
            val step = 4

            var sumY = 0.0
            var sumU = 0.0
            var sumV = 0.0
            var count = 0

            var y = startY
            while (y < endY) {
                var x = startX
                val yRowOffset = y * yRowStride
                val uRowOffset = (y / 2) * uRowStride
                val vRowOffset = (y / 2) * vRowStride
                while (x < endX) {
                    val yIdx = yRowOffset + x * yPixStride
                    val uIdx = uRowOffset + (x / 2) * uPixStride
                    val vIdx = vRowOffset + (x / 2) * vPixStride
                    if (yIdx < yBuf.limit() && uIdx < uBuf.limit() && vIdx < vBuf.limit()) {
                        val yVal = yBuf.get(yIdx).toInt() and 0xFF
                        val uVal = uBuf.get(uIdx).toInt() and 0xFF
                        val vVal = vBuf.get(vIdx).toInt() and 0xFF
                        sumY += yVal
                        sumU += uVal
                        sumV += vVal
                        count++
                    }
                    x += step
                }
                y += step
            }

            if (count == 0) return PpgRoiSample(0.0, 0.0, 128.0, 0.0)
            val meanY = sumY / count
            val meanU = sumU / count
            val meanV = sumV / count
            val meanRed = min(255.0, max(0.0, meanY + 1.402 * (meanV - 128.0)))
            return PpgRoiSample(
                meanRed = meanRed,
                meanCr = meanV,
                meanCb = meanU,
                meanLuma = meanY
            )
        }
    }
}
