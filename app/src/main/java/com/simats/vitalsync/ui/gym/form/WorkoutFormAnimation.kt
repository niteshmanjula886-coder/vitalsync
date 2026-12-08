package com.simats.vitalsync.ui.gym.form

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simats.vitalsync.ui.theme.VitalPrimaryMint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private enum class RepPhaseKind {
    ECCENTRIC,
    TRANSITION,
    CONCENTRIC
}

private data class RigPalette(
    val skin: Color,
    val skinFar: Color,
    val hair: Color,
    val singlet: Color,
    val shorts: Color,
    val shortsFar: Color,
    val shoe: Color,
    val sole: Color,
    val equipmentBar: Color,
    val equipmentPlate: Color,
    val highlight: Color,
    val baseline: Color
)

private data class RigSkeletonMetrics(
    val unit: Float,
    val thighLen: Float,
    val calfLen: Float,
    val torsoLen: Float,
    val neckLen: Float,
    val headRadius: Float,
    val upperArmLen: Float,
    val forearmLen: Float,
    val shoulderHalfW: Float,
    val hipHalfW: Float,
    val footHeight: Float
)

private class RigDrawCache {
    val bonePath = Path()
    val shoePath = Path()
    val torsoPath = Path()
    val trailPath = Path()
    val compactDash = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
    val expandedDash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

    private var cachedSize: Size = Size.Zero
    private var cachedMetrics: RigSkeletonMetrics? = null

    fun resolveMetrics(size: Size): RigSkeletonMetrics {
        val current = cachedMetrics
        if (current != null && cachedSize == size) {
            return current
        }
        val built = buildRigMetrics(size)
        cachedSize = size
        cachedMetrics = built
        return built
    }
}

private fun buildRigPalette(
    accentColor: Color,
    stageBackgroundColor: Color
): RigPalette {
    val isDarkStage = stageBackgroundColor.luminance() < 0.45f
    return RigPalette(
        skin = if (isDarkStage) Color(0xFFE6B698) else Color(0xFFDFAD8D),
        skinFar = if (isDarkStage) Color(0xFFC28E6E) else Color(0xFFBD8767),
        hair = if (isDarkStage) Color(0xFF232732) else Color(0xFF2D313B),
        singlet = accentColor,
        shorts = if (isDarkStage) Color(0xFF334155) else Color(0xFF1E293B),
        shortsFar = if (isDarkStage) Color(0xFF1E293B) else Color(0xFF0F172A),
        shoe = if (isDarkStage) Color(0xFF475569) else Color(0xFF334155),
        sole = Color(0xFFF8FAFC),
        equipmentBar = if (isDarkStage) Color(0xFFCBD5E1) else Color(0xFF475569),
        equipmentPlate = if (isDarkStage) Color(0xFF0F172A) else Color(0xFF1E293B),
        highlight = accentColor,
        baseline = accentColor.copy(alpha = if (isDarkStage) 0.42f else 0.50f)
    )
}

private fun buildRigMetrics(size: Size): RigSkeletonMetrics {
    val unit = minOf(size.height, size.width * 1.15f)
    return RigSkeletonMetrics(
        unit = unit,
        thighLen = unit * 0.165f,
        calfLen = unit * 0.160f,
        torsoLen = unit * 0.205f,
        neckLen = unit * 0.065f,
        headRadius = unit * 0.056f,
        upperArmLen = unit * 0.132f,
        forearmLen = unit * 0.126f,
        shoulderHalfW = unit * 0.088f,
        hipHalfW = unit * 0.056f,
        footHeight = unit * 0.024f
    )
}

/**
 * Maps linear cycle [0, 1) to smooth athletic pose progress [0, 1] and phase kind:
 * - 0.00..0.42: Eccentric (0 -> 1)
 * - 0.42..0.54: Transition pause (1)
 * - 0.54..0.92: Concentric (1 -> 0)
 * - 0.92..1.00: Lockout hold (0)
 */
private fun evaluateRepCycle(rawCycle: Float): Pair<Float, RepPhaseKind> {
    val wrapped = ((rawCycle % 1f) + 1f) % 1f
    return when {
        wrapped < 0.42f -> {
            val u = wrapped / 0.42f
            (0.5f - 0.5f * cos(u * PI).toFloat()) to RepPhaseKind.ECCENTRIC
        }
        wrapped < 0.54f -> 1f to RepPhaseKind.TRANSITION
        wrapped < 0.92f -> {
            val u = (wrapped - 0.54f) / 0.38f
            (0.5f + 0.5f * cos(u * PI).toFloat()) to RepPhaseKind.CONCENTRIC
        }
        else -> 0f to RepPhaseKind.TRANSITION
    }
}

private fun phaseDisplayText(kind: RepPhaseKind, spec: WorkoutFormSpec): String {
    return when (kind) {
        RepPhaseKind.ECCENTRIC -> spec.eccentricPhaseLabel
        RepPhaseKind.TRANSITION -> spec.transitionPhaseLabel
        RepPhaseKind.CONCENTRIC -> spec.concentricPhaseLabel
    }
}

/**
 * Mounts rememberInfiniteTransition only while playing so paused, collapsed, or off-screen
 * exercise cards incur zero frame callbacks. Reads State<Float> lazily inside DrawScope.
 */
@Composable
private fun rememberRigCycleProgress(
    isPlaying: Boolean,
    durationMs: Int,
    stateKey: String
): State<Float> {
    val safeDuration = durationMs.coerceIn(1800, 8000)
    var pausedOffset by rememberSaveable(stateKey) { mutableFloatStateOf(0.24f) }

    if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "RigTransition_$stateKey")
        val rawAnim = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = safeDuration, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "RigPhase"
        )
        val combined = remember(pausedOffset, rawAnim) {
            derivedStateOf { (pausedOffset + rawAnim.value) % 1f }
        }
        DisposableEffect(stateKey) {
            onDispose {
                pausedOffset = combined.value
            }
        }
        return combined
    }

    return remember(pausedOffset) { mutableFloatStateOf(pausedOffset) }
}

/**
 * Compact-plus-expandable offline rigged form guide card integrated inside Gym session cards.
 */
@Composable
fun WorkoutFormAnimationCard(
    exerciseName: String,
    targetMuscle: String = "",
    notes: String = "",
    modifier: Modifier = Modifier,
    instanceKey: String = "",
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    primaryTextColor: Color = MaterialTheme.colorScheme.onBackground,
    secondaryTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    stageBackgroundColor: Color = MaterialTheme.colorScheme.surface,
    defaultExpanded: Boolean = false
) {
    val spec = remember(exerciseName, targetMuscle, notes) {
        WorkoutFormResolver.resolve(
            exerciseName = exerciseName,
            targetMuscle = targetMuscle,
            notes = notes
        )
    }

    val stateKey = remember(instanceKey, exerciseName, targetMuscle) {
        "${instanceKey}|${exerciseName.trim()}|${targetMuscle.trim()}"
    }
    var isExpanded by rememberSaveable(stateKey) { mutableStateOf(defaultExpanded) }
    var isPlaying by rememberSaveable(stateKey) { mutableStateOf(defaultExpanded) }

    val safeDurationMs = (spec.repTempoSeconds.coerceIn(2, 8)) * 1000
    val progressState = rememberRigCycleProgress(
        isPlaying = isPlaying,
        durationMs = safeDurationMs,
        stateKey = stateKey
    )
    val progressProvider = remember(progressState) { { progressState.value } }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val next = !isExpanded
                        isExpanded = next
                        isPlaying = next
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(stageBackgroundColor)
                        .border(1.dp, borderColor.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    ExerciseFormCanvas(
                        spec = spec,
                        progressProvider = progressProvider,
                        isCompact = true,
                        stageBackgroundColor = stageBackgroundColor,
                        accentColor = VitalPrimaryMint,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(VitalPrimaryMint.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Form Guide",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = VitalPrimaryMint,
                            maxLines = 1
                        )
                    }

                    Text(
                        text = spec.patternLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    RepPhaseLabel(
                        spec = spec,
                        progressState = progressState,
                        isPlaying = isPlaying,
                        textColor = secondaryTextColor
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { isPlaying = !isPlaying },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause form preview" else "Play form preview",
                            tint = VitalPrimaryMint,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val next = !isExpanded
                            isExpanded = next
                            isPlaying = next
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse form guide" else "Expand form guide",
                            tint = secondaryTextColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(228.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(stageBackgroundColor)
                            .border(1.dp, borderColor.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                            .padding(10.dp)
                    ) {
                        ExerciseFormCanvas(
                            spec = spec,
                            progressProvider = progressProvider,
                            isCompact = false,
                            stageBackgroundColor = stageBackgroundColor,
                            accentColor = VitalPrimaryMint,
                            modifier = Modifier.fillMaxSize()
                        )

                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .clip(RoundedCornerShape(8.dp))
                                .background(containerColor.copy(alpha = 0.85f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Form & Range Path",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = secondaryTextColor
                            )
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(RoundedCornerShape(8.dp))
                                .background(VitalPrimaryMint.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${spec.repTempoSeconds}s Tempo",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = VitalPrimaryMint
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        spec.cues.forEach { cue ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircleOutline,
                                    contentDescription = null,
                                    tint = VitalPrimaryMint,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = cue,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = secondaryTextColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepPhaseLabel(
    spec: WorkoutFormSpec,
    progressState: State<Float>,
    isPlaying: Boolean,
    textColor: Color
) {
    val label by remember(spec, progressState, isPlaying) {
        derivedStateOf {
            if (!isPlaying) {
                "Paused - Tap play to resume"
            } else {
                val (_, phase) = evaluateRepCycle(progressState.value)
                phaseDisplayText(phase, spec)
            }
        }
    }

    Text(
        text = label,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = textColor,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Pure-Canvas hierarchical parent-child vector limb rig reading progressProvider inside DrawScope.
 */
@Composable
fun ExerciseFormCanvas(
    spec: WorkoutFormSpec,
    progressProvider: () -> Float,
    modifier: Modifier = Modifier,
    isCompact: Boolean = false,
    stageBackgroundColor: Color = MaterialTheme.colorScheme.surface,
    accentColor: Color = VitalPrimaryMint,
    @Suppress("UNUSED_PARAMETER") guideColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val palette = remember(accentColor, stageBackgroundColor) {
        buildRigPalette(accentColor, stageBackgroundColor)
    }
    val drawCache = remember { RigDrawCache() }
    val isFrontSymmetric = remember(spec) {
        spec.pattern == MovementPattern.VERTICAL_PUSH ||
            (spec.pattern == MovementPattern.PULL_ROW && spec.subType == MovementSubType.VERTICAL_PULL)
    }
    val sideKeyframes = remember(spec) { WorkoutRigKeyframes.sideKeyframes(spec) }
    val frontKeyframes = remember(spec) { WorkoutRigKeyframes.frontKeyframes(spec) }

    Canvas(modifier = modifier) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas

        val (poseT, phaseKind) = evaluateRepCycle(progressProvider())
        val metrics = drawCache.resolveMetrics(size)
        val effortAlpha = when (phaseKind) {
            RepPhaseKind.CONCENTRIC -> 0.42f
            RepPhaseKind.TRANSITION -> 0.34f
            RepPhaseKind.ECCENTRIC -> 0.20f
        }

        if (isFrontSymmetric) {
            drawFrontHierarchicalRig(
                spec = spec,
                poseStart = frontKeyframes.first,
                poseEnd = frontKeyframes.second,
                poseT = poseT,
                metrics = metrics,
                palette = palette,
                drawCache = drawCache,
                effortAlpha = effortAlpha,
                isCompact = isCompact
            )
        } else {
            drawSideHierarchicalRig(
                spec = spec,
                poseStart = sideKeyframes.first,
                poseEnd = sideKeyframes.second,
                poseT = poseT,
                metrics = metrics,
                palette = palette,
                drawCache = drawCache,
                effortAlpha = effortAlpha,
                isCompact = isCompact
            )
        }
    }
}

private fun worldVectorDown(deg: Float, length: Float): Offset {
    val rad = Math.toRadians(deg.toDouble())
    return Offset((-sin(rad) * length).toFloat(), (cos(rad) * length).toFloat())
}

private fun worldVectorUp(deg: Float, length: Float): Offset {
    val rad = Math.toRadians(deg.toDouble())
    return Offset((sin(rad) * length).toFloat(), (-cos(rad) * length).toFloat())
}

private fun DrawScope.drawBaseline(yPos: Float, palette: RigPalette, metrics: RigSkeletonMetrics) {
    drawLine(
        color = palette.baseline,
        start = Offset(size.width * 0.12f, yPos),
        end = Offset(size.width * 0.88f, yPos),
        strokeWidth = (metrics.unit * 0.022f).coerceIn(2f, 4.5f),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawTaperedBone(
    start: Offset,
    end: Offset,
    startRadius: Float,
    endRadius: Float,
    color: Color,
    reusePath: Path
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy)
    if (len < 0.5f) {
        drawCircle(color = color, radius = startRadius, center = start)
        return
    }
    val nx = -dy / len
    val ny = dx / len

    reusePath.reset()
    reusePath.moveTo(start.x + nx * startRadius, start.y + ny * startRadius)
    reusePath.lineTo(end.x + nx * endRadius, end.y + ny * endRadius)
    reusePath.lineTo(end.x - nx * endRadius, end.y - ny * endRadius)
    reusePath.lineTo(start.x - nx * startRadius, start.y - ny * startRadius)
    reusePath.close()

    drawPath(path = reusePath, color = color)
    drawCircle(color = color, radius = startRadius, center = start)
    drawCircle(color = color, radius = endRadius, center = end)
}

private fun DrawScope.drawMotionTrail(
    start: Offset,
    end: Offset,
    palette: RigPalette,
    drawCache: RigDrawCache,
    isCompact: Boolean
) {
    drawCache.trailPath.reset()
    drawCache.trailPath.moveTo(start.x, start.y)
    drawCache.trailPath.lineTo(end.x, end.y)

    drawPath(
        path = drawCache.trailPath,
        color = palette.highlight.copy(alpha = 0.56f),
        style = Stroke(
            width = if (isCompact) 1.8f else 2.8f,
            cap = StrokeCap.Round,
            pathEffect = if (isCompact) drawCache.compactDash else drawCache.expandedDash
        )
    )
    val dotR = if (isCompact) 2.2f else 3.6f
    drawCircle(color = palette.highlight.copy(alpha = 0.5f), radius = dotR, center = start)
    drawCircle(color = palette.highlight.copy(alpha = 0.88f), radius = dotR, center = end)
}

private fun DrawScope.drawSideSneakerLocal(
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    reusePath: Path
) {
    val u = metrics.unit
    val shoeW = u * 0.082f
    val shoeH = metrics.footHeight * 1.15f
    val heelX = -shoeW * 0.24f
    val toeX = shoeW * 0.82f
    val soleY = shoeH * 0.88f
    val topY = -shoeH * 0.15f

    reusePath.reset()
    reusePath.moveTo(heelX, soleY)
    reusePath.lineTo(toeX, soleY)
    reusePath.lineTo(toeX - shoeW * 0.12f, topY + shoeH * 0.25f)
    reusePath.lineTo(shoeW * 0.10f, topY)
    reusePath.lineTo(heelX, topY + shoeH * 0.15f)
    reusePath.close()

    drawPath(reusePath, palette.shoe)
    drawLine(
        color = palette.sole,
        start = Offset(heelX, soleY),
        end = Offset(toeX, soleY),
        strokeWidth = (u * 0.011f).coerceIn(1.5f, 3f),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawFrontSneakerLocal(
    metrics: RigSkeletonMetrics,
    palette: RigPalette
) {
    val u = metrics.unit
    val w = u * 0.056f
    val h = metrics.footHeight * 1.15f
    drawOval(
        color = palette.shoe,
        topLeft = Offset(-w * 0.5f, -h * 0.15f),
        size = Size(w, h)
    )
    drawLine(
        color = palette.sole,
        start = Offset(-w * 0.42f, h * 0.85f),
        end = Offset(w * 0.42f, h * 0.85f),
        strokeWidth = (u * 0.010f).coerceIn(1.5f, 2.8f),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawHeadAndNeckLocal(
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    isSideFacingRight: Boolean?,
    reusePath: Path
) {
    val r = metrics.headRadius
    val headCenter = Offset(0f, -metrics.neckLen)
    drawTaperedBone(Offset.Zero, headCenter, r * 0.44f, r * 0.40f, palette.skin, reusePath)
    drawCircle(color = palette.skin, radius = r, center = headCenter)

    when (isSideFacingRight) {
        null -> drawArc(
            color = palette.hair,
            startAngle = 195f,
            sweepAngle = 150f,
            useCenter = true,
            topLeft = Offset(headCenter.x - r * 1.02f, headCenter.y - r * 1.04f),
            size = Size(r * 2.04f, r * 1.75f)
        )
        true -> drawArc(
            color = palette.hair,
            startAngle = 140f,
            sweepAngle = 195f,
            useCenter = true,
            topLeft = Offset(headCenter.x - r * 1.03f, headCenter.y - r * 1.04f),
            size = Size(r * 2.02f, r * 1.85f)
        )
        false -> drawArc(
            color = palette.hair,
            startAngle = 205f,
            sweepAngle = 195f,
            useCenter = true,
            topLeft = Offset(headCenter.x - r * 0.99f, headCenter.y - r * 1.04f),
            size = Size(r * 2.02f, r * 1.85f)
        )
    }
}

private fun DrawScope.drawEquipmentLocal(
    equipment: EquipmentVisual,
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    verticalDumbbell: Boolean = false
) {
    val u = metrics.unit
    when (equipment) {
        EquipmentVisual.BARBELL -> {
            val barHalf = u * 0.11f
            val plateR = u * 0.044f
            drawLine(
                color = palette.equipmentBar,
                start = Offset(-barHalf, 0f),
                end = Offset(barHalf, 0f),
                strokeWidth = (u * 0.016f).coerceIn(2f, 4.5f),
                cap = StrokeCap.Round
            )
            drawCircle(color = palette.equipmentPlate, radius = plateR, center = Offset.Zero)
            drawCircle(color = palette.highlight.copy(alpha = 0.72f), radius = plateR * 0.4f, center = Offset.Zero)
        }
        EquipmentVisual.DUMBBELL -> {
            val half = u * 0.036f
            val plateW = u * 0.018f
            val plateH = u * 0.040f
            if (verticalDumbbell) {
                drawLine(palette.equipmentBar, Offset(0f, -half), Offset(0f, half), strokeWidth = (u * 0.015f).coerceIn(2f, 4f), cap = StrokeCap.Round)
                drawRect(palette.equipmentPlate, Offset(-plateH * 0.5f, -half - plateW * 0.5f), Size(plateH, plateW))
                drawRect(palette.equipmentPlate, Offset(-plateH * 0.5f, half - plateW * 0.5f), Size(plateH, plateW))
            } else {
                drawLine(palette.equipmentBar, Offset(-half, 0f), Offset(half, 0f), strokeWidth = (u * 0.015f).coerceIn(2f, 4f), cap = StrokeCap.Round)
                drawRect(palette.equipmentPlate, Offset(-half - plateW * 0.5f, -plateH * 0.5f), Size(plateW, plateH))
                drawRect(palette.equipmentPlate, Offset(half - plateW * 0.5f, -plateH * 0.5f), Size(plateW, plateH))
            }
        }
        EquipmentVisual.CABLE_BAND -> {
            drawCircle(color = palette.equipmentPlate, radius = u * 0.024f, center = Offset.Zero)
        }
        else -> Unit
    }
    drawCircle(color = palette.skin, radius = u * 0.022f, center = Offset.Zero)
}

private fun computeSidePelvis(
    spec: WorkoutFormSpec,
    pose: SideRigPose,
    metrics: RigSkeletonMetrics,
    canvasSize: Size,
    floorY: Float
): Offset {
    val ankleY = floorY - metrics.footHeight
    return when {
        spec.pattern == MovementPattern.HORIZONTAL_PUSH && spec.subType == MovementSubType.PUSH_UP -> {
            val legVec = worldVectorDown(pose.frontHipDeg, metrics.thighLen) +
                worldVectorDown(pose.frontHipDeg + pose.frontKneeRelDeg, metrics.calfLen)
            Offset(canvasSize.width * 0.24f - legVec.x, ankleY - legVec.y)
        }
        spec.pattern == MovementPattern.HORIZONTAL_PUSH -> {
            // Supine bench press anchored smoothly so front sneaker plants on floorY
            val legVec = worldVectorDown(pose.frontHipDeg, metrics.thighLen) +
                worldVectorDown(pose.frontHipDeg + pose.frontKneeRelDeg, metrics.calfLen)
            Offset(canvasSize.width * 0.58f, ankleY - legVec.y)
        }
        spec.pattern == MovementPattern.CORE_STABILITY -> {
            Offset(canvasSize.width * 0.50f, floorY - metrics.unit * 0.048f)
        }
        spec.pattern == MovementPattern.SQUAT_LUNGE && spec.subType == MovementSubType.LUNGE -> {
            val legVec = worldVectorDown(pose.frontHipDeg, metrics.thighLen) +
                worldVectorDown(pose.frontHipDeg + pose.frontKneeRelDeg, metrics.calfLen)
            Offset(canvasSize.width * 0.59f - legVec.x, ankleY - legVec.y)
        }
        else -> {
            val legVec = worldVectorDown(pose.frontHipDeg, metrics.thighLen) +
                worldVectorDown(pose.frontHipDeg + pose.frontKneeRelDeg, metrics.calfLen)
            Offset(canvasSize.width * 0.47f - legVec.x, ankleY - legVec.y)
        }
    }
}

private fun computeSideWorkingHandWorld(
    pelvis: Offset,
    pose: SideRigPose,
    metrics: RigSkeletonMetrics
): Offset {
    val shoulder = pelvis + worldVectorUp(pose.torsoDeg, metrics.torsoLen)
    val upperArmWorld = pose.torsoDeg + pose.frontShoulderRelDeg
    val elbow = shoulder + worldVectorDown(upperArmWorld, metrics.upperArmLen)
    val forearmWorld = upperArmWorld + pose.frontElbowRelDeg
    return elbow + worldVectorDown(forearmWorld, metrics.forearmLen)
}

private fun DrawScope.drawSideHierarchicalRig(
    spec: WorkoutFormSpec,
    poseStart: SideRigPose,
    poseEnd: SideRigPose,
    poseT: Float,
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    drawCache: RigDrawCache,
    effortAlpha: Float,
    isCompact: Boolean
) {
    val floorY = size.height * 0.88f
    drawBaseline(floorY, palette, metrics)

    val pose = lerpSideRig(poseStart, poseEnd, poseT)
    val u = metrics.unit
    val bonePath = drawCache.bonePath
    val shoePath = drawCache.shoePath
    val pelvis = computeSidePelvis(spec, pose, metrics, size, floorY)

    // Bench platform behind athlete for horizontal press
    if (spec.pattern == MovementPattern.HORIZONTAL_PUSH && spec.subType != MovementSubType.PUSH_UP) {
        val benchY = pelvis.y + u * 0.048f
        val benchLeft = pelvis.x - metrics.torsoLen - u * 0.08f
        val benchRight = pelvis.x + u * 0.07f
        drawLine(palette.equipmentPlate.copy(alpha = 0.78f), Offset(benchLeft, benchY), Offset(benchRight, benchY), strokeWidth = (u * 0.042f).coerceIn(4f, 10f), cap = StrokeCap.Round)
        drawLine(palette.equipmentBar.copy(alpha = 0.65f), Offset(benchLeft + u * 0.05f, benchY), Offset(benchLeft + u * 0.05f, floorY), strokeWidth = (u * 0.022f).coerceIn(2.5f, 5.5f), cap = StrokeCap.Round)
        drawLine(palette.equipmentBar.copy(alpha = 0.65f), Offset(benchRight - u * 0.04f, benchY), Offset(benchRight - u * 0.04f, floorY), strokeWidth = (u * 0.022f).coerceIn(2.5f, 5.5f), cap = StrokeCap.Round)
    }

    // Motion trajectory between exact start and end hand positions (or shoulder for push-up/core)
    val pelvisStart = computeSidePelvis(spec, poseStart, metrics, size, floorY)
    val pelvisEnd = computeSidePelvis(spec, poseEnd, metrics, size, floorY)
    val trailStart = if (spec.subType == MovementSubType.PUSH_UP || spec.pattern == MovementPattern.CORE_STABILITY) {
        pelvisStart + worldVectorUp(poseStart.torsoDeg, metrics.torsoLen)
    } else {
        computeSideWorkingHandWorld(pelvisStart, poseStart, metrics)
    }
    val trailEnd = if (spec.subType == MovementSubType.PUSH_UP || spec.pattern == MovementPattern.CORE_STABILITY) {
        pelvisEnd + worldVectorUp(poseEnd.torsoDeg, metrics.torsoLen)
    } else {
        computeSideWorkingHandWorld(pelvisEnd, poseEnd, metrics)
    }
    drawMotionTrail(trailStart, trailEnd, palette, drawCache, isCompact)

    // Cable pulley guide when cable equipment is used
    if (spec.equipment == EquipmentVisual.CABLE_BAND) {
        val curHand = computeSideWorkingHandWorld(pelvis, pose, metrics)
        drawLine(
            color = palette.equipmentBar.copy(alpha = 0.7f),
            start = curHand,
            end = Offset(curHand.x, size.height * 0.06f),
            strokeWidth = (u * 0.011f).coerceIn(1.5f, 3f),
            cap = StrokeCap.Round
        )
    }

    val isVerticalGrip = spec.pattern == MovementPattern.ARM_ISOLATION ||
        (spec.pattern == MovementPattern.SQUAT_LUNGE && spec.equipment == EquipmentVisual.DUMBBELL)

    // Hierarchical Back-to-Front Rig rooted at Pelvis
    withTransform({
        translate(left = pelvis.x, top = pelvis.y)
    }) {
        // 1. Back / Far Leg
        withTransform({
            rotate(degrees = pose.backHipDeg, pivot = Offset.Zero)
        }) {
            val shortsEnd = Offset(0f, metrics.thighLen * 0.58f)
            val knee = Offset(0f, metrics.thighLen)
            drawTaperedBone(Offset.Zero, shortsEnd, u * 0.052f, u * 0.042f, palette.shortsFar, bonePath)
            drawTaperedBone(shortsEnd, knee, u * 0.039f, u * 0.034f, palette.skinFar, bonePath)

            withTransform({
                translate(left = 0f, top = metrics.thighLen)
                rotate(degrees = pose.backKneeRelDeg, pivot = Offset.Zero)
            }) {
                val ankle = Offset(0f, metrics.calfLen)
                drawTaperedBone(Offset.Zero, ankle, u * 0.033f, u * 0.021f, palette.skinFar, bonePath)

                withTransform({
                    translate(left = 0f, top = metrics.calfLen)
                    rotate(degrees = -(pose.backHipDeg + pose.backKneeRelDeg), pivot = Offset.Zero)
                }) {
                    drawSideSneakerLocal(metrics, palette, shoePath)
                }
            }
        }

        // 2. Far Arm (behind torso)
        withTransform({
            rotate(degrees = pose.torsoDeg, pivot = Offset.Zero)
        }) {
            withTransform({
                translate(left = 0f, top = -metrics.torsoLen)
                rotate(degrees = pose.backShoulderRelDeg, pivot = Offset.Zero)
            }) {
                drawTaperedBone(Offset.Zero, Offset(0f, metrics.upperArmLen), u * 0.036f, u * 0.029f, palette.skinFar, bonePath)
                withTransform({
                    translate(left = 0f, top = metrics.upperArmLen)
                    rotate(degrees = pose.backElbowRelDeg, pivot = Offset.Zero)
                }) {
                    drawTaperedBone(Offset.Zero, Offset(0f, metrics.forearmLen), u * 0.028f, u * 0.021f, palette.skinFar, bonePath)
                }
            }
        }

        // 3. Torso + Neck + Head
        withTransform({
            rotate(degrees = pose.torsoDeg, pivot = Offset.Zero)
        }) {
            val shoulderAnchor = Offset(0f, -metrics.torsoLen)
            drawTaperedBone(Offset.Zero, shoulderAnchor, u * 0.052f, u * 0.068f, palette.singlet, bonePath)

            if (pose.highlight == RigHighlightTarget.CHEST ||
                pose.highlight == RigHighlightTarget.LATS_BACK ||
                pose.highlight == RigHighlightTarget.CORE ||
                pose.highlight == RigHighlightTarget.FULL_BODY
            ) {
                val glowY = when (pose.highlight) {
                    RigHighlightTarget.CHEST -> -metrics.torsoLen * 0.80f
                    RigHighlightTarget.CORE -> -metrics.torsoLen * 0.40f
                    else -> -metrics.torsoLen * 0.65f
                }
                drawOval(
                    color = palette.highlight.copy(alpha = effortAlpha),
                    topLeft = Offset(-u * 0.06f, glowY - u * 0.05f),
                    size = Size(u * 0.12f, u * 0.10f)
                )
            }

            withTransform({
                translate(left = 0f, top = -metrics.torsoLen)
                rotate(degrees = pose.headRelDeg, pivot = Offset.Zero)
            }) {
                drawHeadAndNeckLocal(metrics, palette, isSideFacingRight = true, reusePath = bonePath)
            }
        }

        // 4. Foreground Leg
        withTransform({
            rotate(degrees = pose.frontHipDeg, pivot = Offset.Zero)
        }) {
            val shortsEnd = Offset(0f, metrics.thighLen * 0.58f)
            val knee = Offset(0f, metrics.thighLen)
            drawTaperedBone(Offset.Zero, shortsEnd, u * 0.056f, u * 0.046f, palette.shorts, bonePath)
            drawTaperedBone(shortsEnd, knee, u * 0.041f, u * 0.036f, palette.skin, bonePath)

            if (pose.highlight == RigHighlightTarget.QUADS_GLUTES || pose.highlight == RigHighlightTarget.HAMSTRINGS) {
                drawOval(
                    color = palette.highlight.copy(alpha = effortAlpha),
                    topLeft = Offset(-u * 0.055f, metrics.thighLen * 0.25f),
                    size = Size(u * 0.11f, metrics.thighLen * 0.60f)
                )
            }

            withTransform({
                translate(left = 0f, top = metrics.thighLen)
                rotate(degrees = pose.frontKneeRelDeg, pivot = Offset.Zero)
            }) {
                val ankle = Offset(0f, metrics.calfLen)
                drawTaperedBone(Offset.Zero, ankle, u * 0.035f, u * 0.022f, palette.skin, bonePath)

                withTransform({
                    translate(left = 0f, top = metrics.calfLen)
                    rotate(degrees = -(pose.frontHipDeg + pose.frontKneeRelDeg), pivot = Offset.Zero)
                }) {
                    drawSideSneakerLocal(metrics, palette, shoePath)
                }
            }
        }

        // 5. Foreground Working Arm + Equipment (attached at Shoulder inside Torso transform)
        withTransform({
            rotate(degrees = pose.torsoDeg, pivot = Offset.Zero)
        }) {
            withTransform({
                translate(left = 0f, top = -metrics.torsoLen)
                rotate(degrees = pose.frontShoulderRelDeg, pivot = Offset.Zero)
            }) {
                val elbow = Offset(0f, metrics.upperArmLen)
                drawTaperedBone(Offset.Zero, elbow, u * 0.039f, u * 0.031f, palette.skin, bonePath)

                if (pose.highlight == RigHighlightTarget.BICEPS || pose.highlight == RigHighlightTarget.TRICEPS) {
                    drawOval(
                        color = palette.highlight.copy(alpha = effortAlpha),
                        topLeft = Offset(-u * 0.042f, metrics.upperArmLen * 0.22f),
                        size = Size(u * 0.084f, metrics.upperArmLen * 0.62f)
                    )
                }

                withTransform({
                    translate(left = 0f, top = metrics.upperArmLen)
                    rotate(degrees = pose.frontElbowRelDeg, pivot = Offset.Zero)
                }) {
                    val hand = Offset(0f, metrics.forearmLen)
                    drawTaperedBone(Offset.Zero, hand, u * 0.030f, u * 0.023f, palette.skin, bonePath)

                    withTransform({
                        translate(left = 0f, top = metrics.forearmLen)
                        rotate(
                            degrees = -(pose.torsoDeg + pose.frontShoulderRelDeg + pose.frontElbowRelDeg),
                            pivot = Offset.Zero
                        )
                    }) {
                        drawEquipmentLocal(spec.equipment, metrics, palette, verticalDumbbell = isVerticalGrip)
                    }
                }
            }
        }
    }
}

private fun computeFrontHandWorlds(
    pelvis: Offset,
    pose: FrontRigPose,
    metrics: RigSkeletonMetrics
): Pair<Offset, Offset> {
    val radTorso = Math.toRadians(pose.torsoTiltDeg.toDouble())
    val shoulderCenter = pelvis + worldVectorUp(pose.torsoTiltDeg, metrics.torsoLen)
    val shoulderAxisX = cos(radTorso).toFloat()
    val shoulderAxisY = sin(radTorso).toFloat()
    val shoulderL = Offset(
        shoulderCenter.x - shoulderAxisX * metrics.shoulderHalfW,
        shoulderCenter.y - shoulderAxisY * metrics.shoulderHalfW
    )
    val shoulderR = Offset(
        shoulderCenter.x + shoulderAxisX * metrics.shoulderHalfW,
        shoulderCenter.y + shoulderAxisY * metrics.shoulderHalfW
    )

    val upperLWorld = pose.torsoTiltDeg + pose.leftShoulderRelDeg
    val forearmLWorld = upperLWorld + pose.leftElbowRelDeg
    val handL = shoulderL + worldVectorDown(upperLWorld, metrics.upperArmLen) +
        worldVectorDown(forearmLWorld, metrics.forearmLen)

    val upperRWorld = pose.torsoTiltDeg + pose.rightShoulderRelDeg
    val forearmRWorld = upperRWorld + pose.rightElbowRelDeg
    val handR = shoulderR + worldVectorDown(upperRWorld, metrics.upperArmLen) +
        worldVectorDown(forearmRWorld, metrics.forearmLen)

    return handL to handR
}

private fun DrawScope.drawFrontLegLocal(
    hipAnchor: Offset,
    hipDeg: Float,
    kneeDeg: Float,
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    bonePath: Path
) {
    val u = metrics.unit
    withTransform({
        translate(left = hipAnchor.x, top = hipAnchor.y)
        rotate(degrees = hipDeg, pivot = Offset.Zero)
    }) {
        val shortsEnd = Offset(0f, metrics.thighLen * 0.56f)
        val knee = Offset(0f, metrics.thighLen)
        drawTaperedBone(Offset.Zero, shortsEnd, u * 0.048f, u * 0.040f, palette.shorts, bonePath)
        drawTaperedBone(shortsEnd, knee, u * 0.036f, u * 0.031f, palette.skin, bonePath)

        withTransform({
            translate(left = 0f, top = metrics.thighLen)
            rotate(degrees = kneeDeg, pivot = Offset.Zero)
        }) {
            val ankle = Offset(0f, metrics.calfLen)
            drawTaperedBone(Offset.Zero, ankle, u * 0.030f, u * 0.020f, palette.skin, bonePath)

            withTransform({
                translate(left = 0f, top = metrics.calfLen)
                rotate(degrees = -(hipDeg + kneeDeg), pivot = Offset.Zero)
            }) {
                drawFrontSneakerLocal(metrics, palette)
            }
        }
    }
}

private fun DrawScope.drawFrontArmLocal(
    shoulderX: Float,
    torsoTiltDeg: Float,
    shoulderDeg: Float,
    elbowDeg: Float,
    effectiveEquipment: EquipmentVisual,
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    bonePath: Path
) {
    val u = metrics.unit
    withTransform({
        translate(left = shoulderX, top = -metrics.torsoLen)
        rotate(degrees = shoulderDeg, pivot = Offset.Zero)
    }) {
        val elbow = Offset(0f, metrics.upperArmLen)
        drawTaperedBone(Offset.Zero, elbow, u * 0.036f, u * 0.028f, palette.skin, bonePath)

        withTransform({
            translate(left = 0f, top = metrics.upperArmLen)
            rotate(degrees = elbowDeg, pivot = Offset.Zero)
        }) {
            val hand = Offset(0f, metrics.forearmLen)
            drawTaperedBone(Offset.Zero, hand, u * 0.027f, u * 0.021f, palette.skin, bonePath)

            if (effectiveEquipment == EquipmentVisual.DUMBBELL) {
                withTransform({
                    translate(left = 0f, top = metrics.forearmLen)
                    rotate(degrees = -(torsoTiltDeg + shoulderDeg + elbowDeg), pivot = Offset.Zero)
                }) {
                    drawEquipmentLocal(EquipmentVisual.DUMBBELL, metrics, palette)
                }
            } else {
                drawCircle(color = palette.skin, radius = u * 0.021f, center = hand)
            }
        }
    }
}

private fun DrawScope.drawFrontHierarchicalRig(
    spec: WorkoutFormSpec,
    poseStart: FrontRigPose,
    poseEnd: FrontRigPose,
    poseT: Float,
    metrics: RigSkeletonMetrics,
    palette: RigPalette,
    drawCache: RigDrawCache,
    effortAlpha: Float,
    isCompact: Boolean
) {
    val floorY = size.height * 0.88f
    drawBaseline(floorY, palette, metrics)

    val pose = lerpFrontRig(poseStart, poseEnd, poseT)
    val u = metrics.unit
    val bonePath = drawCache.bonePath
    val torsoPath = drawCache.torsoPath
    val ankleY = floorY - metrics.footHeight

    val leftLegVec = worldVectorDown(pose.leftHipDeg, metrics.thighLen) +
        worldVectorDown(pose.leftHipDeg + pose.leftKneeRelDeg, metrics.calfLen)
    val pelvis = Offset(size.width * 0.50f, ankleY - leftLegVec.y)

    val (startHandL, startHandR) = computeFrontHandWorlds(pelvis, poseStart, metrics)
    val (endHandL, endHandR) = computeFrontHandWorlds(pelvis, poseEnd, metrics)
    drawMotionTrail(startHandL, endHandL, palette, drawCache, isCompact)
    drawMotionTrail(startHandR, endHandR, palette, drawCache, isCompact)

    val (curHandL, curHandR) = computeFrontHandWorlds(pelvis, pose, metrics)
    val effectiveEquipment = if (spec.pattern == MovementPattern.PULL_ROW && spec.subType == MovementSubType.VERTICAL_PULL) {
        EquipmentVisual.CABLE_BAND
    } else {
        spec.equipment
    }

    if (effectiveEquipment == EquipmentVisual.CABLE_BAND) {
        val midBar = Offset((curHandL.x + curHandR.x) * 0.5f, (curHandL.y + curHandR.y) * 0.5f)
        drawLine(palette.equipmentBar.copy(alpha = 0.72f), midBar, Offset(midBar.x, size.height * 0.05f), strokeWidth = 2f)
    }

    withTransform({
        translate(left = pelvis.x, top = pelvis.y)
    }) {
        val hipL = Offset(-metrics.hipHalfW, 0f)
        val hipR = Offset(metrics.hipHalfW, 0f)
        drawTaperedBone(hipL, hipR, u * 0.044f, u * 0.044f, palette.shorts, bonePath)

        drawFrontLegLocal(hipL, pose.leftHipDeg, pose.leftKneeRelDeg, metrics, palette, bonePath)
        drawFrontLegLocal(hipR, pose.rightHipDeg, pose.rightKneeRelDeg, metrics, palette, bonePath)

        withTransform({
            rotate(degrees = pose.torsoTiltDeg, pivot = Offset.Zero)
        }) {
            torsoPath.reset()
            torsoPath.moveTo(-metrics.shoulderHalfW - u * 0.018f, -metrics.torsoLen - u * 0.008f)
            torsoPath.lineTo(metrics.shoulderHalfW + u * 0.018f, -metrics.torsoLen - u * 0.008f)
            torsoPath.lineTo(metrics.hipHalfW, u * 0.015f)
            torsoPath.lineTo(-metrics.hipHalfW, u * 0.015f)
            torsoPath.close()
            drawPath(torsoPath, palette.singlet)

            if (pose.highlight == RigHighlightTarget.SHOULDERS) {
                drawCircle(palette.highlight.copy(alpha = effortAlpha), radius = u * 0.056f, center = Offset(-metrics.shoulderHalfW, -metrics.torsoLen))
                drawCircle(palette.highlight.copy(alpha = effortAlpha), radius = u * 0.056f, center = Offset(metrics.shoulderHalfW, -metrics.torsoLen))
            } else {
                drawOval(
                    color = palette.highlight.copy(alpha = effortAlpha),
                    topLeft = Offset(-metrics.shoulderHalfW * 0.85f, -metrics.torsoLen * 0.82f),
                    size = Size(metrics.shoulderHalfW * 1.7f, metrics.torsoLen * 0.48f)
                )
            }

            withTransform({
                translate(left = 0f, top = -metrics.torsoLen)
            }) {
                drawHeadAndNeckLocal(metrics, palette, isSideFacingRight = null, reusePath = bonePath)
            }

            drawFrontArmLocal(-metrics.shoulderHalfW, pose.torsoTiltDeg, pose.leftShoulderRelDeg, pose.leftElbowRelDeg, effectiveEquipment, metrics, palette, bonePath)
            drawFrontArmLocal(metrics.shoulderHalfW, pose.torsoTiltDeg, pose.rightShoulderRelDeg, pose.rightElbowRelDeg, effectiveEquipment, metrics, palette, bonePath)
        }
    }

    if (effectiveEquipment == EquipmentVisual.BARBELL || effectiveEquipment == EquipmentVisual.CABLE_BAND) {
        val barExtend = if (effectiveEquipment == EquipmentVisual.BARBELL) u * 0.11f else u * 0.045f
        drawLine(
            color = palette.equipmentBar,
            start = Offset(curHandL.x - barExtend, curHandL.y),
            end = Offset(curHandR.x + barExtend, curHandR.y),
            strokeWidth = (u * 0.016f).coerceIn(2f, 4.5f),
            cap = StrokeCap.Round
        )
        if (effectiveEquipment == EquipmentVisual.BARBELL) {
            val pW = u * 0.022f; val pH = u * 0.062f
            drawRect(palette.equipmentPlate, Offset(curHandL.x - barExtend, curHandL.y - pH * 0.5f), Size(pW, pH))
            drawRect(palette.equipmentPlate, Offset(curHandR.x + barExtend - pW, curHandR.y - pH * 0.5f), Size(pW, pH))
        }
    }
}
