package com.simats.vitalsync.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object SleepAudioCategory {
    const val SNORING = "Snoring"
    const val DREAM_TALK = "Dream Talk"
    const val COUGHING = "Coughing"
    const val UNCLASSIFIED = "Unclassified / Room Noise"
}

data class SleepAudioEvent(
    val id: String,
    val sessionStartMillis: Long,
    val timestampMillis: Long,
    val formattedTime: String,
    val category: String,
    val peakDb: Int,
    val avgDb: Int,
    val durationSeconds: Int,
    val clipFilePath: String,
    val confidence: Float = 0f,
    val debugScores: String = ""
)

internal data class ClassificationOutcome(
    val finalLabel: String,
    val classificationSource: String, // "TFLite+DSP" or "DSP Fallback"
    val confidence: Float,
    val runnerUpScore: Float,
    val margin: Float,
    val coughScore: Float,
    val snoreScore: Float,
    val talkScore: Float,
    val tfliteRoomNoiseScore: Float,
    val tfliteTopPredictions: String,
    val durationMs: Long,
    val peakDb: Float,
    val avgDb: Float,
    val ambientBaselineDb: Float,
    val peakDeltaDb: Float,
    val attackMs: Long,
    val crestFactor: Float,
    val zeroCrossingRate: Float,
    val lowBandEnergyRatio: Float,   // ~80-450 Hz
    val midBandEnergyRatio: Float,   // ~500-2500 Hz
    val highBandEnergyRatio: Float,  // > 2500 Hz
    val vocalBandEnergyRatio: Float, // ~300-2500 Hz
    val syllablePeaks: Int
)

/**
 * Two-stage offline Sleep Tracker audio analyzer:
 * - Stage 1 (DSP Gatekeeper): Monitors live dB over 20ms PCM frames, tracks rolling ambient
 *   room noise floor, and captures ~1–3.5s active sound bursts without running ML on silence.
 * - Stage 2 (On-device TFLite Classifier): Runs offline YAMNet TFLite inference on captured
 *   bursts to classify Snoring, Dream Talk, Coughing, or Unclassified / Room Noise, with
 *   graceful fallback to Stage 1 DSP features if the model asset is unavailable.
 */
class SleepAudioMonitor internal constructor(
    private val appContext: Context,
    private val soundModel: SleepSoundModel
) {

    constructor(appContext: Context) : this(
        appContext = appContext,
        soundModel = TfliteSleepAudioClassifier(appContext)
    )

    companion object {
        private const val TAG = "SleepAudioMonitor"
        internal const val SAMPLE_RATE = 16000
        internal const val FRAME_SAMPLES = 320 // 20ms frames for <90ms attack precision
        internal const val FRAME_MS = 20L
        private const val PRE_BUFFER_FRAMES = 12 // 240ms RAM pre-roll to capture true onset
        private const val MAX_CAPTURE_MS = 3500L // Covers ~1-3.5s active capture windows
        private const val QUIET_END_HOLD_MS = 320L // Close active burst quickly after dropping near baseline
        private const val MIN_ACTIVE_MS = 120L
        private const val EVENT_COOLDOWN_MS = 1600L
        private const val MAX_EVENTS_PER_SESSION = 40
        private const val MAX_UNCLASSIFIED_PER_SESSION = 10
        internal const val MIN_TFLITE_CONFIDENCE = 0.38f
        internal const val MIN_TFLITE_MARGIN = 0.08f
        internal const val MIN_DSP_CONFIDENCE = 0.42f
        internal const val MIN_DSP_MARGIN = 0.12f
        internal const val TRIGGER_DELTA_DB = 8.0f
        internal const val ACTIVE_FLOOR_DELTA_DB = 4.0f
        private const val WARMUP_FRAMES = 15 // ~300ms initial room baseline calibration
        private const val FFT_SIZE = 512

        fun hasRecordPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun deleteSessionClips(context: Context, sessionStartMillis: Long) {
            if (sessionStartMillis <= 0L) return
            try {
                val dir = File(context.filesDir, "sleep_audio_events/$sessionStartMillis")
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed cleaning clips for session $sessionStartMillis: ${e.message}")
            }
        }

        internal fun computeFrameDb(samples: ShortArray, count: Int = samples.size): Float {
            if (count <= 0) return 28f
            var mean = 0.0
            for (i in 0 until count) {
                mean += samples[i].toDouble()
            }
            mean /= count

            var sumSq = 0.0
            for (i in 0 until count) {
                val centered = samples[i].toDouble() - mean
                sumSq += centered * centered
            }
            val rms = sqrt(sumSq / count)
            return if (rms < 1.0) {
                28f
            } else {
                (20.0 * log10(rms / 32768.0) + 96.0).toFloat().coerceIn(26f, 99f)
            }
        }

        /**
         * Evaluates a Stage 1 gated event using Stage 2 TFLite predictions (when available) fused
         * with Stage 1 DSP metrics, or falls back cleanly to Stage 1 DSP alone if TFLite is absent.
         */
        internal fun evaluateFullEvent(
            frames: List<Pair<ShortArray, Float>>,
            baselineDb: Float,
            isRecurringBreathCadence: Boolean,
            soundModel: SleepSoundModel? = null
        ): ClassificationOutcome {
            if (frames.isEmpty()) {
                return ClassificationOutcome(
                    finalLabel = SleepAudioCategory.UNCLASSIFIED,
                    classificationSource = if (soundModel?.isReady == true) "TFLite+DSP" else "DSP Fallback",
                    confidence = 0f,
                    runnerUpScore = 0f,
                    margin = 0f,
                    coughScore = 0f,
                    snoreScore = 0f,
                    talkScore = 0f,
                    tfliteRoomNoiseScore = 0f,
                    tfliteTopPredictions = "none",
                    durationMs = 0L,
                    peakDb = baselineDb,
                    avgDb = baselineDb,
                    ambientBaselineDb = baselineDb,
                    peakDeltaDb = 0f,
                    attackMs = 0L,
                    crestFactor = 0f,
                    zeroCrossingRate = 0f,
                    lowBandEnergyRatio = 0f,
                    midBandEnergyRatio = 0f,
                    highBandEnergyRatio = 0f,
                    vocalBandEnergyRatio = 0f,
                    syllablePeaks = 0
                )
            }

            var rawPeakDb = frames[0].second
            for (i in frames.indices) {
                if (frames[i].second > rawPeakDb) rawPeakDb = frames[i].second
            }
            val effectivePeakDeltaDb = (rawPeakDb - baselineDb).coerceAtLeast(0f)
            val activeThresholdDb = maxOf(baselineDb + ACTIVE_FLOOR_DELTA_DB, rawPeakDb - 18f)
            val onsetThresholdDb = baselineDb + 3.0f

            val firstActiveIdx = frames.indexOfFirst { it.second >= activeThresholdDb }
            val lastActiveIdx = frames.indexOfLast { it.second >= activeThresholdDb }
            if (firstActiveIdx == -1 || lastActiveIdx < firstActiveIdx) {
                return ClassificationOutcome(
                    finalLabel = SleepAudioCategory.UNCLASSIFIED,
                    classificationSource = if (soundModel?.isReady == true) "TFLite+DSP" else "DSP Fallback",
                    confidence = 0f,
                    runnerUpScore = 0f,
                    margin = 0f,
                    coughScore = 0f,
                    snoreScore = 0f,
                    talkScore = 0f,
                    tfliteRoomNoiseScore = 0f,
                    tfliteTopPredictions = "none",
                    durationMs = 0L,
                    peakDb = rawPeakDb,
                    avgDb = baselineDb,
                    ambientBaselineDb = baselineDb,
                    peakDeltaDb = effectivePeakDeltaDb,
                    attackMs = 0L,
                    crestFactor = 0f,
                    zeroCrossingRate = 0f,
                    lowBandEnergyRatio = 0f,
                    midBandEnergyRatio = 0f,
                    highBandEnergyRatio = 0f,
                    vocalBandEnergyRatio = 0f,
                    syllablePeaks = 0
                )
            }

            var trueOnsetIdx = firstActiveIdx
            while (trueOnsetIdx > 0 && frames[trueOnsetIdx - 1].second >= onsetThresholdDb) {
                trueOnsetIdx--
            }

            val durationMs = ((lastActiveIdx - firstActiveIdx + 1) * FRAME_MS).coerceAtLeast(FRAME_MS)
            val activeFrames = frames.subList(trueOnsetIdx, lastActiveIdx + 1)

            var peakIdx = 0
            var peakDb = activeFrames[0].second
            var activeDbSum = 0.0
            for (i in activeFrames.indices) {
                val fDb = activeFrames[i].second
                activeDbSum += fDb
                if (fDb > peakDb) {
                    peakDb = fDb
                    peakIdx = i
                }
            }
            val avgDb = (activeDbSum / activeFrames.size).toFloat()
            val peakDeltaDb = (peakDb - baselineDb).coerceAtLeast(0f)
            val attackMs = ((peakIdx + 1) * FRAME_MS).coerceAtLeast(FRAME_MS)

            val postPeakFrameCount = activeFrames.size - 1 - peakIdx
            val decayCheckIdx = min(activeFrames.size - 1, peakIdx + 12)
            val dbDropAfterPeak = if (postPeakFrameCount >= 2) {
                (peakDb - activeFrames[decayCheckIdx].second).coerceAtLeast(0f)
            } else {
                peakDeltaDb
            }

            val totalSamples = activeFrames.sumOf { it.first.size }.coerceAtLeast(1)
            val activeSamplesShort = ShortArray(totalSamples)
            val activeSamples = DoubleArray(totalSamples)
            var writeIdx = 0
            var dcSum = 0.0
            for ((fSamples, _) in activeFrames) {
                for (s in fSamples) {
                    activeSamplesShort[writeIdx] = s
                    val d = s.toDouble()
                    activeSamples[writeIdx] = d
                    dcSum += d
                    writeIdx++
                }
            }
            val dcMean = dcSum / totalSamples
            var sumSq = 0.0
            var peakAbs = 0.0
            var zeroCrossings = 0
            var prevPositive = (activeSamples[0] - dcMean) >= 0.0

            for (i in 0 until totalSamples) {
                val centered = activeSamples[i] - dcMean
                activeSamples[i] = centered
                val a = abs(centered)
                if (a > peakAbs) peakAbs = a
                sumSq += centered * centered
                val isPos = centered >= 0.0
                if (isPos != prevPositive) {
                    zeroCrossings++
                    prevPositive = isPos
                }
            }

            val rms = sqrt(sumSq / totalSamples).coerceAtLeast(1.0)
            val crestFactor = (peakAbs / rms).toFloat()
            val zeroCrossingRate = (zeroCrossings.toFloat() / totalSamples.toFloat())

            val spectral = computeSpectralBandRatios(activeSamples)
            val lowBandRatio = spectral.lowBandRatio
            val midBandRatio = spectral.midBandRatio
            val highBandRatio = spectral.highBandRatio
            val vocalBandRatio = spectral.vocalBandRatio

            val nEnv = activeFrames.size
            val envDb = FloatArray(nEnv) { i ->
                when {
                    i == 0 || i == nEnv - 1 -> activeFrames[i].second
                    else -> 0.25f * activeFrames[i - 1].second + 0.50f * activeFrames[i].second + 0.25f * activeFrames[i + 1].second
                }
            }

            val syllablePeaks = countDipSeparatedPeaks(
                envDb = envDb,
                minPeakFloorDb = maxOf(baselineDb + 4.5f, peakDb - 14f),
                minDipDb = 1.5f,
                minPeakGapFrames = 5
            )

            var envelopePeriodicity = 0f
            if (nEnv >= 18) {
                val meanDb = envDb.average().toFloat()
                var varSum = 0f
                for (v in envDb) {
                    val dv = v - meanDb
                    varSum += dv * dv
                }
                if (varSum > 1f) {
                    val maxLag = min(35, nEnv / 2)
                    for (lag in 3..maxLag) {
                        var cov = 0f
                        val len = nEnv - lag
                        for (i in 0 until len) {
                            cov += (envDb[i] - meanDb) * (envDb[i + lag] - meanDb)
                        }
                        val corr = (cov / varSum).coerceIn(0f, 1f)
                        if (corr > envelopePeriodicity) envelopePeriodicity = corr
                    }
                }
            }

            // Stage 1 DSP scores
            val coughDurScore = when {
                durationMs in 140L..650L -> 1.0f
                durationMs in 120L..139L || durationMs in 651L..720L -> 0.80f
                durationMs < 120L -> normRange(durationMs.toFloat(), 40f, 120f) * 0.45f
                else -> normRange(1250f - durationMs.toFloat(), 0f, 530f) * 0.20f
            }
            val coughAttackScore = when {
                attackMs <= 60L -> 1.0f
                attackMs < 90L -> 0.88f
                else -> normRange(240f - attackMs.toFloat(), 0f, 150f) * 0.55f
            }
            val coughDeltaScore = normRange(peakDeltaDb, 6.0f, 17.0f)
            val coughBroadbandAndImpulse = 0.50f * normRange(midBandRatio + highBandRatio, 0.35f, 0.85f) +
                0.30f * normRange(dbDropAfterPeak, 3.0f, 14.0f) +
                0.20f * normRange(crestFactor, 2.0f, 5.2f)
            val coughDurGate = when {
                durationMs <= 700L -> 1.0f
                durationMs <= 1000L -> 0.38f
                else -> 0.12f
            }
            var dspCoughScore = (0.34f * coughDurScore +
                0.28f * coughAttackScore +
                0.20f * coughDeltaScore +
                0.18f * coughBroadbandAndImpulse) * coughDurGate

            val snoreDurScore = when {
                durationMs >= 720L -> 1.0f
                durationMs >= 650L -> 0.85f
                isRecurringBreathCadence && durationMs >= 420L -> 0.80f
                else -> normRange(durationMs.toFloat(), 180f, 650f) * 0.35f
            }
            val snoreLowDomScore = 0.55f * normRange(lowBandRatio, 0.24f, 0.68f) +
                0.45f * normRange(lowBandRatio - midBandRatio, -0.15f, 0.38f)
            val snoreSmoothScore = 0.60f * normRange(3.0f - syllablePeaks.toFloat(), 0f, 2.0f) +
                0.40f * normRange(0.15f - zeroCrossingRate, 0f, 0.11f)
            val snoreLowDomGate = normRange(lowBandRatio, 0.16f, 0.44f)
            val snoreCadenceScore = max(envelopePeriodicity, if (isRecurringBreathCadence) 0.85f else 0.25f)
            var dspSnoreScore = (0.38f * snoreLowDomScore +
                0.28f * snoreDurScore +
                0.20f * snoreSmoothScore +
                0.14f * snoreCadenceScore) * (0.20f + 0.80f * snoreLowDomGate)

            val talkMidDomScore = 0.55f * normRange(vocalBandRatio, 0.34f, 0.78f) +
                0.45f * normRange(midBandRatio, 0.20f, 0.62f)
            val talkSyllableScore = when {
                syllablePeaks >= 3 -> 1.0f
                syllablePeaks == 2 -> 0.76f
                else -> 0.10f
            }
            val talkDurScore = when {
                durationMs in 550L..3500L -> 1.0f
                durationMs in 450L..549L -> 0.72f
                else -> normRange(durationMs.toFloat(), 180f, 450f) * 0.35f
            }
            val talkZcrScore = if (zeroCrossingRate in 0.045f..0.28f) {
                1.0f
            } else {
                normRange(0.32f - abs(zeroCrossingRate - 0.15f), 0f, 0.22f)
            }
            var dspTalkScore = 0.34f * talkMidDomScore +
                0.34f * talkSyllableScore +
                0.18f * talkDurScore +
                0.14f * talkZcrScore

            if (durationMs <= 700L && attackMs < 90L && peakDeltaDb >= 9.0f && syllablePeaks <= 1) {
                dspSnoreScore *= 0.25f
                dspTalkScore *= 0.25f
            }
            if (durationMs >= 650L && lowBandRatio >= 0.42f && lowBandRatio > midBandRatio && syllablePeaks <= 2) {
                dspTalkScore *= 0.30f
            }
            if (durationMs in 500L..3500L && syllablePeaks >= 2 && vocalBandRatio >= 0.42f && midBandRatio >= 0.22f && zeroCrossingRate in 0.045f..0.28f) {
                dspCoughScore *= 0.28f
                if (midBandRatio >= lowBandRatio || syllablePeaks >= 3) {
                    dspSnoreScore *= 0.38f
                }
            }
            if (syllablePeaks < 2) {
                dspTalkScore = min(dspTalkScore * 0.42f, 0.26f)
            }
            if (lowBandRatio < midBandRatio) {
                dspSnoreScore *= 0.62f
            }
            if (highBandRatio > 0.50f && durationMs > 700L) {
                dspSnoreScore *= 0.35f
                dspTalkScore *= 0.35f
            }
            if (zeroCrossingRate > 0.24f) {
                dspSnoreScore *= 0.45f
            }

            dspCoughScore = dspCoughScore.coerceIn(0f, 1f)
            dspSnoreScore = dspSnoreScore.coerceIn(0f, 1f)
            dspTalkScore = dspTalkScore.coerceIn(0f, 1f)

            // Stage 2: Offline TFLite Inference (YAMNet) on captured clip (if model loaded cleanly)
            val tfliteSummary = if (soundModel?.isReady == true) {
                // Feed captured PCM (trimmed active burst or full capture up to 3.5s) to YAMNet
                soundModel.classifyClip(activeSamplesShort, SAMPLE_RATE)
            } else {
                null
            }

            val finalCoughScore: Float
            val finalSnoreScore: Float
            val finalTalkScore: Float
            val sourceTag: String
            val minConfidence: Float
            val minMargin: Float

            if (tfliteSummary != null) {
                sourceTag = "TFLite+DSP"
                minConfidence = MIN_TFLITE_CONFIDENCE
                minMargin = MIN_TFLITE_MARGIN

                // Primary TFLite semantic probability (78%) anchored with Stage 1 physics (22%)
                var fusedCough = (0.78f * tfliteSummary.coughScore + 0.22f * dspCoughScore).coerceIn(0f, 1f)
                var fusedSnore = (0.78f * tfliteSummary.snoreScore + 0.22f * dspSnoreScore).coerceIn(0f, 1f)
                var fusedTalk = (0.78f * tfliteSummary.talkScore + 0.22f * dspTalkScore).coerceIn(0f, 1f)

                // Guard against long rustle/ambient room noise sneaking past weak DSP if YAMNet predicts room noise
                val bestTfliteSleep = max(tfliteSummary.coughScore, max(tfliteSummary.snoreScore, tfliteSummary.talkScore))
                if (tfliteSummary.roomNoiseScore >= 0.45f && bestTfliteSleep < 0.25f) {
                    fusedCough *= 0.55f
                    fusedSnore *= 0.55f
                    fusedTalk *= 0.55f
                }

                finalCoughScore = fusedCough.coerceIn(0f, 1f)
                finalSnoreScore = fusedSnore.coerceIn(0f, 1f)
                finalTalkScore = fusedTalk.coerceIn(0f, 1f)
            } else {
                sourceTag = "DSP Fallback"
                minConfidence = MIN_DSP_CONFIDENCE
                minMargin = MIN_DSP_MARGIN
                finalCoughScore = dspCoughScore
                finalSnoreScore = dspSnoreScore
                finalTalkScore = dspTalkScore
            }

            val ranked = listOf(
                SleepAudioCategory.COUGHING to finalCoughScore,
                SleepAudioCategory.SNORING to finalSnoreScore,
                SleepAudioCategory.DREAM_TALK to finalTalkScore
            ).sortedByDescending { it.second }

            val winnerLabel = ranked[0].first
            val winnerScore = ranked[0].second
            val runnerUpScore = ranked[1].second
            val margin = (winnerScore - runnerUpScore).coerceAtLeast(0f)

            val finalLabel = if (
                winnerScore >= minConfidence &&
                margin >= minMargin &&
                peakDeltaDb >= TRIGGER_DELTA_DB
            ) {
                winnerLabel
            } else {
                SleepAudioCategory.UNCLASSIFIED
            }

            val topPredStr = tfliteSummary?.topRawPredictions?.joinToString(", ") { (lbl, sc) ->
                "$lbl:${fmt2(sc)}"
            } ?: "unavailable"

            return ClassificationOutcome(
                finalLabel = finalLabel,
                classificationSource = sourceTag,
                confidence = winnerScore,
                runnerUpScore = runnerUpScore,
                margin = margin,
                coughScore = finalCoughScore,
                snoreScore = finalSnoreScore,
                talkScore = finalTalkScore,
                tfliteRoomNoiseScore = tfliteSummary?.roomNoiseScore ?: 0f,
                tfliteTopPredictions = topPredStr,
                durationMs = durationMs,
                peakDb = peakDb,
                avgDb = avgDb,
                ambientBaselineDb = baselineDb,
                peakDeltaDb = peakDeltaDb,
                attackMs = attackMs,
                crestFactor = crestFactor,
                zeroCrossingRate = zeroCrossingRate,
                lowBandEnergyRatio = lowBandRatio,
                midBandEnergyRatio = midBandRatio,
                highBandEnergyRatio = highBandRatio,
                vocalBandEnergyRatio = vocalBandRatio,
                syllablePeaks = syllablePeaks
            )
        }

        private fun countDipSeparatedPeaks(
            envDb: FloatArray,
            minPeakFloorDb: Float,
            minDipDb: Float,
            minPeakGapFrames: Int
        ): Int {
            if (envDb.size < 3) return if ((envDb.maxOrNull() ?: 0f) >= minPeakFloorDb) 1 else 0

            val candidatePeaks = ArrayList<Int>()
            for (i in 1 until envDb.size - 1) {
                val v = envDb[i]
                if (v >= minPeakFloorDb && v >= envDb[i - 1] && v > envDb[i + 1]) {
                    candidatePeaks.add(i)
                }
            }
            if (candidatePeaks.isEmpty()) {
                val maxIdx = envDb.indices.maxByOrNull { envDb[it] } ?: return 0
                return if (envDb[maxIdx] >= minPeakFloorDb) 1 else 0
            }

            val accepted = ArrayList<Int>()
            accepted.add(candidatePeaks[0])

            for (k in 1 until candidatePeaks.size) {
                val curIdx = candidatePeaks[k]
                val prevIdx = accepted.last()
                if (curIdx - prevIdx < minPeakGapFrames) {
                    if (envDb[curIdx] > envDb[prevIdx]) {
                        accepted[accepted.lastIndex] = curIdx
                    }
                    continue
                }

                var valleyDb = Float.MAX_VALUE
                for (j in prevIdx..curIdx) {
                    if (envDb[j] < valleyDb) valleyDb = envDb[j]
                }

                if (envDb[prevIdx] - valleyDb >= minDipDb && envDb[curIdx] - valleyDb >= minDipDb) {
                    accepted.add(curIdx)
                } else if (envDb[curIdx] > envDb[prevIdx]) {
                    accepted[accepted.lastIndex] = curIdx
                }
            }
            return accepted.size
        }

        private data class SpectralRatios(
            val lowBandRatio: Float,
            val midBandRatio: Float,
            val highBandRatio: Float,
            val vocalBandRatio: Float
        )

        private fun computeSpectralBandRatios(samples: DoubleArray): SpectralRatios {
            if (samples.isEmpty()) return SpectralRatios(0f, 0f, 0f, 0f)

            val hann = DoubleArray(FFT_SIZE) { n ->
                0.5 * (1.0 - cos(2.0 * PI * n / (FFT_SIZE - 1)))
            }
            val maxWindows = 24
            val step = max(FFT_SIZE / 2, (samples.size - FFT_SIZE).coerceAtLeast(1) / maxWindows)
            val startPositions = ArrayList<Int>(maxWindows)
            if (samples.size <= FFT_SIZE) {
                startPositions.add(0)
            } else {
                var pos = 0
                while (pos + FFT_SIZE <= samples.size && startPositions.size < maxWindows) {
                    startPositions.add(pos)
                    pos += step
                }
            }

            val re = DoubleArray(FFT_SIZE)
            val im = DoubleArray(FFT_SIZE)
            var totalEnergy = 0.0
            var lowEnergy = 0.0
            var midEnergy = 0.0
            var highEnergy = 0.0
            var vocalEnergy = 0.0

            for (start in startPositions) {
                val end = min(start + FFT_SIZE, samples.size)
                val count = (end - start).coerceAtLeast(1)
                var winMean = 0.0
                for (i in 0 until count) winMean += samples[start + i]
                winMean /= count

                for (i in 0 until FFT_SIZE) {
                    re[i] = if (start + i < samples.size) (samples[start + i] - winMean) * hann[i] else 0.0
                    im[i] = 0.0
                }

                fftInPlace(re, im)

                for (bin in 3 until (FFT_SIZE / 2)) {
                    val power = re[bin] * re[bin] + im[bin] * im[bin]
                    totalEnergy += power
                    when {
                        bin <= 14 -> lowEnergy += power
                        bin <= 80 -> midEnergy += power
                        else -> highEnergy += power
                    }
                    if (bin in 10..80) {
                        vocalEnergy += power
                    }
                }
            }

            val safeTotal = totalEnergy.coerceAtLeast(1e-9)
            return SpectralRatios(
                lowBandRatio = (lowEnergy / safeTotal).toFloat().coerceIn(0f, 1f),
                midBandRatio = (midEnergy / safeTotal).toFloat().coerceIn(0f, 1f),
                highBandRatio = (highEnergy / safeTotal).toFloat().coerceIn(0f, 1f),
                vocalBandRatio = (vocalEnergy / safeTotal).toFloat().coerceIn(0f, 1f)
            )
        }

        private fun fftInPlace(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while ((j and bit) != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }

            var len = 2
            while (len <= n) {
                val halfLen = len shr 1
                val angle = -2.0 * PI / len
                val wLenRe = cos(angle)
                val wLenIm = sin(angle)
                var i = 0
                while (i < n) {
                    var wRe = 1.0
                    var wIm = 0.0
                    for (k in 0 until halfLen) {
                        val evenIdx = i + k
                        val oddIdx = i + k + halfLen
                        val tRe = wRe * re[oddIdx] - wIm * im[oddIdx]
                        val tIm = wRe * im[oddIdx] + wIm * re[oddIdx]
                        re[oddIdx] = re[evenIdx] - tRe
                        im[oddIdx] = im[evenIdx] - tIm
                        re[evenIdx] += tRe
                        im[evenIdx] += tIm
                        val nextWRe = wRe * wLenRe - wIm * wLenIm
                        wIm = wRe * wLenIm + wIm * wLenRe
                        wRe = nextWRe
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        private fun normRange(value: Float, minVal: Float, maxVal: Float): Float {
            if (maxVal <= minVal) return 0f
            return ((value - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
        }

        private fun fmt1(v: Float): String = String.format(Locale.US, "%.1f", v)
        private fun fmt2(v: Float): String = String.format(Locale.US, "%.2f", v)
        private fun fmt3(v: Float): String = String.format(Locale.US, "%.3f", v)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    private val _liveDb = MutableStateFlow(0)
    val liveDb: StateFlow<Int> = _liveDb.asStateFlow()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    @SuppressLint("MissingPermission")
    fun start(
        sessionStartMillis: Long,
        onEventRecorded: (SleepAudioEvent) -> Unit
    ) {
        if (!hasRecordPermission(appContext)) {
            _isMonitoring.value = false
            _liveDb.value = 0
            Log.w(TAG, "RECORD_AUDIO permission not granted; audio monitoring skipped.")
            return
        }
        if (monitorJob?.isActive == true) return

        monitorJob = scope.launch {
            var audioRecord: AudioRecord? = null
            try {
                val minBufBytes = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(SAMPLE_RATE)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBufBytes
                )

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "AudioRecord failed to initialize.")
                    _isMonitoring.value = false
                    return@launch
                }

                audioRecord.startRecording()
                _isMonitoring.value = true

                val frameShorts = ShortArray(FRAME_SAMPLES)
                val ringPreFrames = ArrayDeque<Pair<ShortArray, Float>>(PRE_BUFFER_FRAMES + 1)

                var smoothedDb = 45f
                var noiseFloorDb = 45f
                var warmupFrameCount = 0
                var warmupDbSum = 0f
                var lastUiEmitMs = 0L
                var cooldownUntilMs = 0L
                var lastLowFreqEventMs = 0L

                var capturingEvent = false
                var eventStartMs = 0L
                var quietTailMs = 0L
                var baselineAtTriggerDb = 45f
                val capturedFrames = ArrayList<Pair<ShortArray, Float>>(200)
                var recordedEventsCount = 0
                var recordedUnclassifiedCount = 0

                while (isActive) {
                    val readCount = audioRecord.read(frameShorts, 0, FRAME_SAMPLES)
                    if (readCount <= 0) continue

                    val frameCopy = frameShorts.copyOf(readCount)
                    val instantDb = computeFrameDb(frameCopy, readCount)

                    if (warmupFrameCount < WARMUP_FRAMES) {
                        warmupFrameCount++
                        warmupDbSum += instantDb
                        noiseFloorDb = (warmupDbSum / warmupFrameCount).coerceIn(26f, 75f)
                        smoothedDb = noiseFloorDb
                    } else {
                        smoothedDb = (smoothedDb * 0.72f) + (instantDb * 0.28f)
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastUiEmitMs >= 200L) {
                        _liveDb.value = smoothedDb.toInt().coerceIn(25, 99)
                        lastUiEmitMs = now
                    }

                    val triggerThresholdDb = maxOf(42f, noiseFloorDb + TRIGGER_DELTA_DB)
                    val activeFloorDb = noiseFloorDb + ACTIVE_FLOOR_DELTA_DB
                    val isAboveTrigger = warmupFrameCount >= WARMUP_FRAMES && instantDb >= triggerThresholdDb
                    val isAboveActiveFloor = instantDb >= activeFloorDb

                    if (!capturingEvent) {
                        if (ringPreFrames.size >= PRE_BUFFER_FRAMES) {
                            ringPreFrames.removeFirst()
                        }
                        ringPreFrames.addLast(frameCopy to instantDb)

                        if (!isAboveTrigger) {
                            val adaptWeight = if (instantDb < noiseFloorDb) 0.04f else 0.015f
                            noiseFloorDb = (noiseFloorDb * (1f - adaptWeight) + instantDb * adaptWeight).coerceIn(26f, 75f)
                        } else if (now >= cooldownUntilMs && recordedEventsCount < MAX_EVENTS_PER_SESSION) {
                            capturingEvent = true
                            eventStartMs = now
                            quietTailMs = 0L
                            baselineAtTriggerDb = noiseFloorDb
                            capturedFrames.clear()
                            capturedFrames.addAll(ringPreFrames)
                            capturedFrames.add(frameCopy to instantDb)
                        }
                    } else {
                        capturedFrames.add(frameCopy to instantDb)
                        if (isAboveActiveFloor) {
                            quietTailMs = 0L
                        } else {
                            quietTailMs += FRAME_MS
                        }

                        val elapsedCaptureMs = now - eventStartMs
                        if (quietTailMs >= QUIET_END_HOLD_MS || elapsedCaptureMs >= MAX_CAPTURE_MS) {
                            val recurringLowGapMs = if (lastLowFreqEventMs > 0L) (eventStartMs - lastLowFreqEventMs) else Long.MAX_VALUE
                            val outcome = evaluateFullEvent(
                                frames = capturedFrames,
                                baselineDb = baselineAtTriggerDb,
                                isRecurringBreathCadence = recurringLowGapMs in 1800L..6500L,
                                soundModel = soundModel
                            )

                            Log.d(
                                TAG,
                                "source=${outcome.classificationSource}, finalLabel=${outcome.finalLabel}, " +
                                    "tfliteTop=[${outcome.tfliteTopPredictions}], " +
                                    "scores[C=${fmt2(outcome.coughScore)}, S=${fmt2(outcome.snoreScore)}, T=${fmt2(outcome.talkScore)}, noise=${fmt2(outcome.tfliteRoomNoiseScore)}, margin=${fmt2(outcome.margin)}], " +
                                    "dsp[dur=${outcome.durationMs}ms, peakDb=${fmt1(outcome.peakDb)}, avgDb=${fmt1(outcome.avgDb)}, baseDb=${fmt1(outcome.ambientBaselineDb)}, " +
                                    "delta=+${fmt1(outcome.peakDeltaDb)}, low=${fmt2(outcome.lowBandEnergyRatio)}, mid=${fmt2(outcome.midBandEnergyRatio)}, " +
                                    "high=${fmt2(outcome.highBandEnergyRatio)}, zcr=${fmt3(outcome.zeroCrossingRate)}, syl=${outcome.syllablePeaks}]"
                            )

                            if (outcome.lowBandEnergyRatio >= 0.38f && outcome.durationMs >= 450L) {
                                lastLowFreqEventMs = eventStartMs
                            }

                            val isUnclassified = outcome.finalLabel == SleepAudioCategory.UNCLASSIFIED
                            val shouldSaveClip = outcome.durationMs >= MIN_ACTIVE_MS &&
                                outcome.peakDeltaDb >= TRIGGER_DELTA_DB &&
                                (!isUnclassified || recordedUnclassifiedCount < MAX_UNCLASSIFIED_PER_SESSION)

                            if (shouldSaveClip) {
                                val totalSamples = capturedFrames.sumOf { it.first.size }
                                val clipSamples = ShortArray(totalSamples)
                                var offset = 0
                                for ((fSamples, _) in capturedFrames) {
                                    System.arraycopy(fSamples, 0, clipSamples, offset, fSamples.size)
                                    offset += fSamples.size
                                }
                                val durationSecs = (outcome.durationMs / 1000f).let {
                                    if (it < 1f) 1 else it.toInt()
                                }

                                val savedPath = saveWavClip(
                                    sessionStartMillis = sessionStartMillis,
                                    timestampMillis = eventStartMs,
                                    samples = clipSamples
                                )
                                if (savedPath != null) {
                                    recordedEventsCount++
                                    if (isUnclassified) recordedUnclassifiedCount++
                                    val timeFmt = SimpleDateFormat("hh:mm a", Locale.US).apply {
                                        timeZone = TimeZone.getDefault()
                                    }.format(Date(eventStartMs))

                                    onEventRecorded(
                                        SleepAudioEvent(
                                            id = "evt_${eventStartMs}_$recordedEventsCount",
                                            sessionStartMillis = sessionStartMillis,
                                            timestampMillis = eventStartMs,
                                            formattedTime = timeFmt,
                                            category = outcome.finalLabel,
                                            peakDb = outcome.peakDb.toInt().coerceIn(30, 99),
                                            avgDb = outcome.avgDb.toInt().coerceIn(28, 99),
                                            durationSeconds = durationSecs,
                                            clipFilePath = savedPath,
                                            confidence = outcome.confidence,
                                            debugScores = "${outcome.classificationSource} | C:${fmt2(outcome.coughScore)} S:${fmt2(outcome.snoreScore)} T:${fmt2(outcome.talkScore)} | ${outcome.durationMs}ms"
                                        )
                                    )
                                }
                            }

                            capturingEvent = false
                            cooldownUntilMs = now + EVENT_COOLDOWN_MS
                            capturedFrames.clear()
                            ringPreFrames.clear()
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Microphone permission missing during capture: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Audio monitor stopped: ${e.message}")
            } finally {
                _isMonitoring.value = false
                _liveDb.value = 0
                try {
                    audioRecord?.stop()
                } catch (_: Exception) {}
                try {
                    audioRecord?.release()
                } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        monitorJob?.cancel()
        monitorJob = null
        _isMonitoring.value = false
        _liveDb.value = 0
    }

    fun release() {
        stop()
        soundModel.close()
    }

    private fun saveWavClip(
        sessionStartMillis: Long,
        timestampMillis: Long,
        samples: ShortArray
    ): String? {
        return try {
            val dir = File(appContext.filesDir, "sleep_audio_events/$sessionStartMillis")
            if (!dir.exists()) dir.mkdirs()

            val file = File(dir, "event_$timestampMillis.wav")
            val pcmDataBytes = samples.size * 2
            val byteBuffer = ByteBuffer.allocate(44 + pcmDataBytes).order(ByteOrder.LITTLE_ENDIAN)

            byteBuffer.put("RIFF".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(36 + pcmDataBytes)
            byteBuffer.put("WAVE".toByteArray(Charsets.US_ASCII))
            byteBuffer.put("fmt ".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(16)
            byteBuffer.putShort(1)
            byteBuffer.putShort(1)
            byteBuffer.putInt(SAMPLE_RATE)
            byteBuffer.putInt(SAMPLE_RATE * 2)
            byteBuffer.putShort(2)
            byteBuffer.putShort(16)
            byteBuffer.put("data".toByteArray(Charsets.US_ASCII))
            byteBuffer.putInt(pcmDataBytes)

            for (s in samples) {
                byteBuffer.putShort(s)
            }

            FileOutputStream(file).use { fos ->
                fos.write(byteBuffer.array())
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Exception) {}
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Error saving WAV sleep event clip: ${e.message}")
            null
        }
    }
}
