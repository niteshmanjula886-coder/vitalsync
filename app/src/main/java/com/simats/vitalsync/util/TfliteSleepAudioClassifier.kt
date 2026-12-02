package com.simats.vitalsync.util

import android.content.Context
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal data class TflitePredictionSummary(
    val snoreScore: Float,
    val talkScore: Float,
    val coughScore: Float,
    val roomNoiseScore: Float,
    val topRawPredictions: List<Pair<String, Float>>,
    val windowsEvaluated: Int
)

internal interface SleepSoundModel {
    val isReady: Boolean
    fun classifyClip(pcmSamples: ShortArray, sampleRateHz: Int = 16000): TflitePredictionSummary?
    fun close()
}

/**
 * Offline Stage 2 TensorFlow Lite audio classifier powered by YAMNet (521 AudioSet classes)
 * loaded from app/src/main/assets/yamnet.tflite + yamnet_label_list.txt.
 * Handles dynamic resampling to 16 kHz float32, overlapping 0.975s patches, and safe fallback
 * if the model asset or native TFLite runtime is unavailable.
 */
internal class TfliteSleepAudioClassifier(context: Context) : SleepSoundModel {

    companion object {
        private const val TAG = "TfliteSleepAudio"
        const val MODEL_ASSET = "yamnet.tflite"
        const val LABELS_ASSET = "yamnet_label_list.txt"
        const val MODEL_SAMPLE_RATE = 16000
        const val YAMNET_INPUT_SAMPLES = 15600 // 0.975s at 16 kHz
        const val YAMNET_HOP_SAMPLES = 7800    // 50% overlap

        private val SNORE_PRIMARY_LABELS = setOf("snoring", "snort")
        private val SNORE_CONTEXT_LABELS = setOf("breathing", "wheeze", "gasp", "pant")

        private val TALK_PRIMARY_LABELS = setOf(
            "speech",
            "child speech, kid speaking",
            "conversation",
            "narration, monologue",
            "babbling",
            "shout",
            "bellow",
            "whoop",
            "yell",
            "children shouting",
            "screaming",
            "whispering",
            "chatter",
            "hubbub, speech noise, speech babble"
        )
        private val TALK_SECONDARY_LABELS = setOf(
            "wail, moan",
            "groan",
            "grunt",
            "singing",
            "humming",
            "laughter"
        )

        private val COUGH_PRIMARY_LABELS = setOf("cough", "throat clearing")
        private val COUGH_SECONDARY_LABELS = setOf("sneeze")

        /**
         * Strips DC offset, converts 16-bit PCM to [-1f, 1f], resamples to 16 kHz if needed,
         * and applies gentle gain normalization so quiet bedside audio registers accurately in YAMNet.
         */
        internal fun prepareNormalized16kFloat(pcmSamples: ShortArray, sampleRateHz: Int): FloatArray {
            if (pcmSamples.isEmpty()) return FloatArray(0)

            var mean = 0.0
            for (s in pcmSamples) mean += s.toDouble()
            mean /= pcmSamples.size

            val sourceFloat = FloatArray(pcmSamples.size) { idx ->
                ((pcmSamples[idx].toDouble() - mean) / 32768.0).toFloat()
            }

            val audio16k = if (sampleRateHz == MODEL_SAMPLE_RATE || sampleRateHz <= 0) {
                sourceFloat
            } else {
                resampleLinear(sourceFloat, sampleRateHz, MODEL_SAMPLE_RATE)
            }

            var maxAbs = 0f
            for (v in audio16k) {
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
            if (maxAbs in 0.003f..0.28f) {
                val gain = (0.35f / maxAbs).coerceIn(1.0f, 12.0f)
                for (i in audio16k.indices) {
                    audio16k[i] = (audio16k[i] * gain).coerceIn(-1f, 1f)
                }
            }
            return audio16k
        }

        internal fun resampleLinear(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
            if (input.size <= 1 || fromRate == toRate || fromRate <= 0 || toRate <= 0) return input
            val ratio = fromRate.toDouble() / toRate.toDouble()
            val outLen = max(1, (input.size / ratio).toInt())
            val out = FloatArray(outLen)
            for (i in 0 until outLen) {
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
                val idx1 = min(idx0 + 1, input.lastIndex)
                val frac = (srcPos - idx0).toFloat()
                out[i] = input[idx0] * (1f - frac) + input[idx1] * frac
            }
            return out
        }

        /**
         * Maps raw AudioSet probability vectors across one or more 0.975s windows into our
         * Snoring, Dream Talk, Coughing, and Room Noise scores.
         */
        internal fun mapAudioSetWindows(
            windowProbabilities: List<FloatArray>,
            labels: List<String>
        ): TflitePredictionSummary? {
            if (windowProbabilities.isEmpty() || labels.isEmpty()) return null

            var bestSnore = 0f
            var bestTalk = 0f
            var bestCough = 0f
            var bestRoomNoise = 0f

            val classCount = min(labels.size, windowProbabilities[0].size)
            val maxPerClass = FloatArray(classCount)

            for (probs in windowProbabilities) {
                var winSnorePrimary = 0f
                var winSnoreContext = 0f
                var winTalkPrimary = 0f
                var winTalkSecondary = 0f
                var winCoughPrimary = 0f
                var winCoughSecondary = 0f
                var winNoise = 0f

                val limit = min(classCount, probs.size)
                for (i in 0 until limit) {
                    val p = probs[i].coerceIn(0f, 1f)
                    if (p > maxPerClass[i]) maxPerClass[i] = p

                    val name = labels[i].trim().lowercase(Locale.US)
                    when {
                        name in SNORE_PRIMARY_LABELS -> winSnorePrimary = max(winSnorePrimary, p)
                        name in SNORE_CONTEXT_LABELS -> winSnoreContext = max(winSnoreContext, p)
                        name in TALK_PRIMARY_LABELS -> winTalkPrimary = max(winTalkPrimary, p)
                        name in TALK_SECONDARY_LABELS -> winTalkSecondary = max(winTalkSecondary, p)
                        name in COUGH_PRIMARY_LABELS -> winCoughPrimary = max(winCoughPrimary, p)
                        name in COUGH_SECONDARY_LABELS -> winCoughSecondary = max(winCoughSecondary, p)
                        else -> winNoise = max(winNoise, p)
                    }
                }

                // Pure quiet breathing doesn't trigger Snoring unless snore/snort or strong breath context
                val snoreCombined = if (winSnorePrimary > 0.04f) {
                    min(1f, winSnorePrimary + 0.20f * winSnoreContext)
                } else {
                    min(0.28f, winSnoreContext * 0.35f)
                }
                val talkCombined = max(winTalkPrimary, winTalkSecondary * 0.65f)
                val coughCombined = max(winCoughPrimary, winCoughSecondary * 0.85f)

                bestSnore = max(bestSnore, snoreCombined)
                bestTalk = max(bestTalk, talkCombined)
                bestCough = max(bestCough, coughCombined)
                bestRoomNoise = max(bestRoomNoise, winNoise)
            }

            val topRaw = maxPerClass.indices
                .sortedByDescending { maxPerClass[it] }
                .take(3)
                .map { idx -> labels[idx] to maxPerClass[idx] }

            return TflitePredictionSummary(
                snoreScore = bestSnore.coerceIn(0f, 1f),
                talkScore = bestTalk.coerceIn(0f, 1f),
                coughScore = bestCough.coerceIn(0f, 1f),
                roomNoiseScore = bestRoomNoise.coerceIn(0f, 1f),
                topRawPredictions = topRaw,
                windowsEvaluated = windowProbabilities.size
            )
        }
    }

    private val lock = Any()
    private val labels: List<String>
    private var interpreter: Interpreter? = null
    private var isRank2Input: Boolean = false
    private var scoresTensorIndex: Int = 0
    private var numClasses: Int = 521

    override val isReady: Boolean
        get() = interpreter != null && labels.isNotEmpty()

    init {
        labels = loadLabelsSafely(context)
        interpreter = loadInterpreterSafely(context)
    }

    private fun loadLabelsSafely(context: Context): List<String> {
        return try {
            context.assets.open(LABELS_ASSET).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "YAMNet labels asset not available ($LABELS_ASSET): ${t.message}")
            emptyList()
        }
    }

    private fun loadModelByteBuffer(context: Context): ByteBuffer? {
        try {
            val afd = context.assets.openFd(MODEL_ASSET)
            afd.use { fd ->
                FileInputStream(fd.fileDescriptor).use { fis ->
                    val channel = fis.channel
                    val mapped: MappedByteBuffer = channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        fd.startOffset,
                        fd.declaredLength
                    )
                    return mapped
                }
            }
        } catch (_: Throwable) {
            return try {
                val bytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
                ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                    put(bytes)
                    rewind()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Offline TFLite model asset not found ($MODEL_ASSET): ${t.message}")
                null
            }
        }
    }

    private fun loadInterpreterSafely(context: Context): Interpreter? {
        if (labels.isEmpty()) return null
        val modelBuffer = loadModelByteBuffer(context) ?: return null
        return try {
            val options = Interpreter.Options().apply {
                setNumThreads(2)
            }
            val interp = Interpreter(modelBuffer, options)
            val inTensor = interp.getInputTensor(0)
            val inShape = inTensor.shape()
            isRank2Input = inShape.size >= 2
            val targetShape = if (isRank2Input) intArrayOf(1, YAMNET_INPUT_SAMPLES) else intArrayOf(YAMNET_INPUT_SAMPLES)
            if (!inShape.contentEquals(targetShape)) {
                interp.resizeInput(0, targetShape)
            }
            interp.allocateTensors()

            val outCount = interp.outputTensorCount
            scoresTensorIndex = 0
            for (idx in 0 until outCount) {
                val t = interp.getOutputTensor(idx)
                val shape = t.shape()
                val tName = try { t.name().lowercase(Locale.US) } catch (_: Throwable) { "" }
                if (shape.lastOrNull() == labels.size || tName.contains("score")) {
                    scoresTensorIndex = idx
                    numClasses = shape.lastOrNull() ?: labels.size
                    break
                }
            }

            Log.i(
                TAG,
                "Loaded offline TFLite model $MODEL_ASSET (labels=${labels.size}, inputRank=${inShape.size}, " +
                    "scoresOutIdx=$scoresTensorIndex, classes=$numClasses)"
            )
            interp
        } catch (t: Throwable) {
            Log.w(TAG, "TFLite initialization failed; falling back to DSP rules: ${t.message}")
            null
        }
    }

    override fun classifyClip(pcmSamples: ShortArray, sampleRateHz: Int): TflitePredictionSummary? {
        val interp = interpreter ?: return null
        if (pcmSamples.isEmpty() || labels.isEmpty()) return null

        return try {
            val float16k = prepareNormalized16kFloat(pcmSamples, sampleRateHz)
            if (float16k.isEmpty()) return null

            val patchStarts = ArrayList<Int>(6)
            if (float16k.size <= YAMNET_INPUT_SAMPLES) {
                patchStarts.add(0)
            } else {
                var pos = 0
                while (pos < float16k.size && patchStarts.size < 6) {
                    patchStarts.add(pos)
                    if (pos + YAMNET_INPUT_SAMPLES >= float16k.size) break
                    pos += YAMNET_HOP_SAMPLES
                }
            }

            val windowScoreVectors = ArrayList<FloatArray>(patchStarts.size)
            val inputBuffer = ByteBuffer.allocateDirect(YAMNET_INPUT_SAMPLES * 4).order(ByteOrder.nativeOrder())

            synchronized(lock) {
                val activeInterp = interpreter ?: return null
                for (start in patchStarts) {
                    inputBuffer.clear()
                    for (i in 0 until YAMNET_INPUT_SAMPLES) {
                        val sampleIdx = start + i
                        val v = if (sampleIdx < float16k.size) float16k[sampleIdx] else 0f
                        inputBuffer.putFloat(v)
                    }
                    inputBuffer.rewind()

                    val outCount = activeInterp.outputTensorCount
                    val outputBuffers = HashMap<Int, Any>(outCount)
                    for (outIdx in 0 until outCount) {
                        val outTensor = activeInterp.getOutputTensor(outIdx)
                        val byteSize = outTensor.numBytes().coerceAtLeast(numClasses * 4)
                        val buf = ByteBuffer.allocateDirect(byteSize).order(ByteOrder.nativeOrder())
                        outputBuffers[outIdx] = buf
                    }

                    activeInterp.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputBuffers)

                    val scoreBuf = (outputBuffers[scoresTensorIndex] as? ByteBuffer)?.apply { rewind() } ?: continue
                    val outTensor = activeInterp.getOutputTensor(scoresTensorIndex)
                    if (outTensor.dataType() != DataType.FLOAT32) continue

                    val totalFloats = scoreBuf.remaining() / 4
                    val classes = numClasses.coerceAtLeast(1)
                    val frames = (totalFloats / classes).coerceAtLeast(1)
                    val maxPatchProbs = FloatArray(classes)
                    for (f in 0 until frames) {
                        for (c in 0 until classes) {
                            val prob = scoreBuf.getFloat()
                            if (prob > maxPatchProbs[c]) maxPatchProbs[c] = prob
                        }
                    }
                    windowScoreVectors.add(maxPatchProbs)
                }
            }

            mapAudioSetWindows(windowScoreVectors, labels)
        } catch (t: Throwable) {
            Log.w(TAG, "TFLite inference skipped for event (${t.message}); using Stage 1 DSP fallback.")
            null
        }
    }

    override fun close() {
        synchronized(lock) {
            try {
                interpreter?.close()
            } catch (_: Throwable) {
            } finally {
                interpreter = null
            }
        }
    }
}
