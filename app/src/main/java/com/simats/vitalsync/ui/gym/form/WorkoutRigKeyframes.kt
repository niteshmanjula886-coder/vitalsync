package com.simats.vitalsync.ui.gym.form

/**
 * Muscle/region highlight target for subtle active-effort visual feedback.
 */
internal enum class RigHighlightTarget {
    QUADS_GLUTES,
    HAMSTRINGS,
    CHEST,
    SHOULDERS,
    LATS_BACK,
    BICEPS,
    TRICEPS,
    CORE,
    FULL_BODY
}

/**
 * Hierarchical joint angles (in degrees) for side/3-4 profile exercises.
 * Convention in Compose DrawScope (+X right, +Y down, clockwise +):
 * - Torso bone points UP (0, -torsoLen): 0 deg = vertical up, +deg = lean forward-right, -90 deg = supine left.
 * - Limb bones point DOWN (0, +len): 0 deg = straight down; -deg = forward-right (CCW); +deg = backward-left (CW).
 * - Child angles (kneeRelDeg, elbowRelDeg) rotate relative to their parent limb pivot.
 */
internal data class SideRigPose(
    val torsoDeg: Float,
    val headRelDeg: Float,
    val frontHipDeg: Float,
    val frontKneeRelDeg: Float,
    val backHipDeg: Float,
    val backKneeRelDeg: Float,
    val frontShoulderRelDeg: Float,
    val frontElbowRelDeg: Float,
    val backShoulderRelDeg: Float,
    val backElbowRelDeg: Float,
    val highlight: RigHighlightTarget
)

/**
 * Hierarchical joint angles (in degrees) for front-facing symmetric exercises.
 * Left arm positive deg abducts outward-left; right arm negative deg abducts outward-right.
 */
internal data class FrontRigPose(
    val torsoTiltDeg: Float,
    val leftHipDeg: Float,
    val leftKneeRelDeg: Float,
    val rightHipDeg: Float,
    val rightKneeRelDeg: Float,
    val leftShoulderRelDeg: Float,
    val leftElbowRelDeg: Float,
    val rightShoulderRelDeg: Float,
    val rightElbowRelDeg: Float,
    val highlight: RigHighlightTarget
)

internal fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun lerpSideRig(a: SideRigPose, b: SideRigPose, t: Float): SideRigPose = SideRigPose(
    torsoDeg = lerpFloat(a.torsoDeg, b.torsoDeg, t),
    headRelDeg = lerpFloat(a.headRelDeg, b.headRelDeg, t),
    frontHipDeg = lerpFloat(a.frontHipDeg, b.frontHipDeg, t),
    frontKneeRelDeg = lerpFloat(a.frontKneeRelDeg, b.frontKneeRelDeg, t),
    backHipDeg = lerpFloat(a.backHipDeg, b.backHipDeg, t),
    backKneeRelDeg = lerpFloat(a.backKneeRelDeg, b.backKneeRelDeg, t),
    frontShoulderRelDeg = lerpFloat(a.frontShoulderRelDeg, b.frontShoulderRelDeg, t),
    frontElbowRelDeg = lerpFloat(a.frontElbowRelDeg, b.frontElbowRelDeg, t),
    backShoulderRelDeg = lerpFloat(a.backShoulderRelDeg, b.backShoulderRelDeg, t),
    backElbowRelDeg = lerpFloat(a.backElbowRelDeg, b.backElbowRelDeg, t),
    highlight = b.highlight
)

internal fun lerpFrontRig(a: FrontRigPose, b: FrontRigPose, t: Float): FrontRigPose = FrontRigPose(
    torsoTiltDeg = lerpFloat(a.torsoTiltDeg, b.torsoTiltDeg, t),
    leftHipDeg = lerpFloat(a.leftHipDeg, b.leftHipDeg, t),
    leftKneeRelDeg = lerpFloat(a.leftKneeRelDeg, b.leftKneeRelDeg, t),
    rightHipDeg = lerpFloat(a.rightHipDeg, b.rightHipDeg, t),
    rightKneeRelDeg = lerpFloat(a.rightKneeRelDeg, b.rightKneeRelDeg, t),
    leftShoulderRelDeg = lerpFloat(a.leftShoulderRelDeg, b.leftShoulderRelDeg, t),
    leftElbowRelDeg = lerpFloat(a.leftElbowRelDeg, b.leftElbowRelDeg, t),
    rightShoulderRelDeg = lerpFloat(a.rightShoulderRelDeg, b.rightShoulderRelDeg, t),
    rightElbowRelDeg = lerpFloat(a.rightElbowRelDeg, b.rightElbowRelDeg, t),
    highlight = b.highlight
)

internal object WorkoutRigKeyframes {

    fun sideKeyframes(spec: WorkoutFormSpec): Pair<SideRigPose, SideRigPose> {
        return when (spec.pattern) {
            MovementPattern.SQUAT_LUNGE -> {
                if (spec.subType == MovementSubType.LUNGE) {
                    val top = SideRigPose(
                        torsoDeg = 4f, headRelDeg = -2f,
                        frontHipDeg = -22f, frontKneeRelDeg = 20f,
                        backHipDeg = 22f, backKneeRelDeg = 12f,
                        frontShoulderRelDeg = -4f, frontElbowRelDeg = -10f,
                        backShoulderRelDeg = 4f, backElbowRelDeg = -8f,
                        highlight = RigHighlightTarget.QUADS_GLUTES
                    )
                    val bottom = SideRigPose(
                        torsoDeg = 8f, headRelDeg = -5f,
                        frontHipDeg = -78f, frontKneeRelDeg = 82f,
                        backHipDeg = 28f, backKneeRelDeg = 72f,
                        frontShoulderRelDeg = -6f, frontElbowRelDeg = -14f,
                        backShoulderRelDeg = 6f, backElbowRelDeg = -10f,
                        highlight = RigHighlightTarget.QUADS_GLUTES
                    )
                    top to bottom
                } else {
                    val isGoblet = spec.equipment == EquipmentVisual.DUMBBELL
                    val top = SideRigPose(
                        torsoDeg = 6f, headRelDeg = -4f,
                        frontHipDeg = -10f, frontKneeRelDeg = 12f,
                        backHipDeg = -8f, backKneeRelDeg = 10f,
                        frontShoulderRelDeg = if (isGoblet) -28f else 18f,
                        frontElbowRelDeg = if (isGoblet) -95f else -148f,
                        backShoulderRelDeg = if (isGoblet) -24f else 14f,
                        backElbowRelDeg = if (isGoblet) -92f else -144f,
                        highlight = RigHighlightTarget.QUADS_GLUTES
                    )
                    val bottom = SideRigPose(
                        torsoDeg = 26f, headRelDeg = -16f,
                        frontHipDeg = -82f, frontKneeRelDeg = 102f,
                        backHipDeg = -78f, backKneeRelDeg = 98f,
                        frontShoulderRelDeg = if (isGoblet) -48f else 10f,
                        frontElbowRelDeg = if (isGoblet) -92f else -152f,
                        backShoulderRelDeg = if (isGoblet) -44f else 8f,
                        backElbowRelDeg = if (isGoblet) -90f else -148f,
                        highlight = RigHighlightTarget.QUADS_GLUTES
                    )
                    top to bottom
                }
            }

            MovementPattern.HIP_HINGE -> {
                val top = SideRigPose(
                    torsoDeg = 5f, headRelDeg = -3f,
                    frontHipDeg = -8f, frontKneeRelDeg = 10f,
                    backHipDeg = -6f, backKneeRelDeg = 8f,
                    frontShoulderRelDeg = -8f, frontElbowRelDeg = -4f,
                    backShoulderRelDeg = -4f, backElbowRelDeg = -4f,
                    highlight = RigHighlightTarget.HAMSTRINGS
                )
                val bottom = SideRigPose(
                    torsoDeg = 58f, headRelDeg = -28f,
                    frontHipDeg = -20f, frontKneeRelDeg = 26f,
                    backHipDeg = -18f, backKneeRelDeg = 24f,
                    frontShoulderRelDeg = -55f, frontElbowRelDeg = -6f,
                    backShoulderRelDeg = -52f, backElbowRelDeg = -6f,
                    highlight = RigHighlightTarget.HAMSTRINGS
                )
                top to bottom
            }

            MovementPattern.HORIZONTAL_PUSH -> {
                if (spec.subType == MovementSubType.PUSH_UP) {
                    val top = SideRigPose(
                        torsoDeg = 68f, headRelDeg = -24f,
                        frontHipDeg = 68f, frontKneeRelDeg = 0f,
                        backHipDeg = 70f, backKneeRelDeg = 0f,
                        frontShoulderRelDeg = -68f, frontElbowRelDeg = -4f,
                        backShoulderRelDeg = -66f, backElbowRelDeg = -4f,
                        highlight = RigHighlightTarget.CHEST
                    )
                    val bottom = SideRigPose(
                        torsoDeg = 82f, headRelDeg = -30f,
                        frontHipDeg = 82f, frontKneeRelDeg = 0f,
                        backHipDeg = 84f, backKneeRelDeg = 0f,
                        frontShoulderRelDeg = -132f, frontElbowRelDeg = 52f,
                        backShoulderRelDeg = -130f, backElbowRelDeg = 50f,
                        highlight = RigHighlightTarget.CHEST
                    )
                    top to bottom
                } else {
                    val top = SideRigPose(
                        torsoDeg = -90f, headRelDeg = 10f,
                        frontHipDeg = -86f, frontKneeRelDeg = 86f,
                        backHipDeg = -84f, backKneeRelDeg = 84f,
                        frontShoulderRelDeg = -90f, frontElbowRelDeg = -2f,
                        backShoulderRelDeg = -88f, backElbowRelDeg = -2f,
                        highlight = RigHighlightTarget.CHEST
                    )
                    val bottom = SideRigPose(
                        torsoDeg = -90f, headRelDeg = 10f,
                        frontHipDeg = -86f, frontKneeRelDeg = 86f,
                        backHipDeg = -84f, backKneeRelDeg = 84f,
                        frontShoulderRelDeg = -18f, frontElbowRelDeg = -74f,
                        backShoulderRelDeg = -16f, backElbowRelDeg = -74f,
                        highlight = RigHighlightTarget.CHEST
                    )
                    top to bottom
                }
            }

            MovementPattern.PULL_ROW -> {
                val start = SideRigPose(
                    torsoDeg = 46f, headRelDeg = -24f,
                    frontHipDeg = -22f, frontKneeRelDeg = 32f,
                    backHipDeg = -20f, backKneeRelDeg = 30f,
                    frontShoulderRelDeg = -48f, frontElbowRelDeg = -4f,
                    backShoulderRelDeg = -44f, backElbowRelDeg = -4f,
                    highlight = RigHighlightTarget.LATS_BACK
                )
                val pulled = SideRigPose(
                    torsoDeg = 44f, headRelDeg = -22f,
                    frontHipDeg = -22f, frontKneeRelDeg = 32f,
                    backHipDeg = -20f, backKneeRelDeg = 30f,
                    frontShoulderRelDeg = 18f, frontElbowRelDeg = -92f,
                    backShoulderRelDeg = 14f, backElbowRelDeg = -88f,
                    highlight = RigHighlightTarget.LATS_BACK
                )
                start to pulled
            }

            MovementPattern.ARM_ISOLATION -> {
                when (spec.subType) {
                    MovementSubType.TRICEP_OVERHEAD -> {
                        val lowered = SideRigPose(
                            torsoDeg = 4f, headRelDeg = -2f,
                            frontHipDeg = -6f, frontKneeRelDeg = 8f,
                            backHipDeg = 6f, backKneeRelDeg = 6f,
                            frontShoulderRelDeg = -166f, frontElbowRelDeg = 114f,
                            backShoulderRelDeg = -162f, backElbowRelDeg = 110f,
                            highlight = RigHighlightTarget.TRICEPS
                        )
                        val extended = SideRigPose(
                            torsoDeg = 4f, headRelDeg = -2f,
                            frontHipDeg = -6f, frontKneeRelDeg = 8f,
                            backHipDeg = 6f, backKneeRelDeg = 6f,
                            frontShoulderRelDeg = -172f, frontElbowRelDeg = 8f,
                            backShoulderRelDeg = -168f, backElbowRelDeg = 8f,
                            highlight = RigHighlightTarget.TRICEPS
                        )
                        lowered to extended
                    }
                    MovementSubType.TRICEP_PUSHDOWN -> {
                        val top = SideRigPose(
                            torsoDeg = 10f, headRelDeg = -4f,
                            frontHipDeg = -10f, frontKneeRelDeg = 14f,
                            backHipDeg = 8f, backKneeRelDeg = 10f,
                            frontShoulderRelDeg = -8f, frontElbowRelDeg = -112f,
                            backShoulderRelDeg = -4f, backElbowRelDeg = -108f,
                            highlight = RigHighlightTarget.TRICEPS
                        )
                        val pressed = SideRigPose(
                            torsoDeg = 10f, headRelDeg = -4f,
                            frontHipDeg = -10f, frontKneeRelDeg = 14f,
                            backHipDeg = 8f, backKneeRelDeg = 10f,
                            frontShoulderRelDeg = -12f, frontElbowRelDeg = -10f,
                            backShoulderRelDeg = -8f, backElbowRelDeg = -10f,
                            highlight = RigHighlightTarget.TRICEPS
                        )
                        top to pressed
                    }
                    else -> {
                        val hang = SideRigPose(
                            torsoDeg = 4f, headRelDeg = -2f,
                            frontHipDeg = -6f, frontKneeRelDeg = 8f,
                            backHipDeg = 4f, backKneeRelDeg = 6f,
                            frontShoulderRelDeg = -6f, frontElbowRelDeg = -12f,
                            backShoulderRelDeg = 2f, backElbowRelDeg = -10f,
                            highlight = RigHighlightTarget.BICEPS
                        )
                        val curled = SideRigPose(
                            torsoDeg = 5f, headRelDeg = -3f,
                            frontHipDeg = -6f, frontKneeRelDeg = 8f,
                            backHipDeg = 4f, backKneeRelDeg = 6f,
                            frontShoulderRelDeg = -14f, frontElbowRelDeg = -118f,
                            backShoulderRelDeg = 2f, backElbowRelDeg = -20f,
                            highlight = RigHighlightTarget.BICEPS
                        )
                        hang to curled
                    }
                }
            }

            MovementPattern.CORE_STABILITY -> {
                val extended = SideRigPose(
                    torsoDeg = -80f, headRelDeg = 26f,
                    frontHipDeg = -68f, frontKneeRelDeg = 42f,
                    backHipDeg = -66f, backKneeRelDeg = 40f,
                    frontShoulderRelDeg = -36f, frontElbowRelDeg = -108f,
                    backShoulderRelDeg = -34f, backElbowRelDeg = -104f,
                    highlight = RigHighlightTarget.CORE
                )
                val crunched = SideRigPose(
                    torsoDeg = -46f, headRelDeg = 14f,
                    frontHipDeg = -110f, frontKneeRelDeg = 78f,
                    backHipDeg = -106f, backKneeRelDeg = 74f,
                    frontShoulderRelDeg = -58f, frontElbowRelDeg = -86f,
                    backShoulderRelDeg = -54f, backElbowRelDeg = -82f,
                    highlight = RigHighlightTarget.CORE
                )
                extended to crunched
            }

            else -> {
                // FULL_BODY_TEMPO universal athletic squat-to-reach rep cycle
                val tall = SideRigPose(
                    torsoDeg = 4f, headRelDeg = -2f,
                    frontHipDeg = -10f, frontKneeRelDeg = 12f,
                    backHipDeg = -8f, backKneeRelDeg = 10f,
                    frontShoulderRelDeg = -18f, frontElbowRelDeg = -18f,
                    backShoulderRelDeg = -14f, backElbowRelDeg = -16f,
                    highlight = RigHighlightTarget.FULL_BODY
                )
                val dynamicDrive = SideRigPose(
                    torsoDeg = 18f, headRelDeg = -10f,
                    frontHipDeg = -58f, frontKneeRelDeg = 76f,
                    backHipDeg = -54f, backKneeRelDeg = 72f,
                    frontShoulderRelDeg = -126f, frontElbowRelDeg = -16f,
                    backShoulderRelDeg = -120f, backElbowRelDeg = -16f,
                    highlight = RigHighlightTarget.FULL_BODY
                )
                tall to dynamicDrive
            }
        }
    }

    fun frontKeyframes(spec: WorkoutFormSpec): Pair<FrontRigPose, FrontRigPose> {
        return when {
            spec.pattern == MovementPattern.VERTICAL_PUSH && spec.subType == MovementSubType.LATERAL_UPRIGHT -> {
                val start = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 6f, leftKneeRelDeg = -4f,
                    rightHipDeg = -6f, rightKneeRelDeg = 4f,
                    leftShoulderRelDeg = 12f, leftElbowRelDeg = 8f,
                    rightShoulderRelDeg = -12f, rightElbowRelDeg = -8f,
                    highlight = RigHighlightTarget.SHOULDERS
                )
                val raised = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 6f, leftKneeRelDeg = -4f,
                    rightHipDeg = -6f, rightKneeRelDeg = 4f,
                    leftShoulderRelDeg = 82f, leftElbowRelDeg = 10f,
                    rightShoulderRelDeg = -82f, rightElbowRelDeg = -10f,
                    highlight = RigHighlightTarget.SHOULDERS
                )
                start to raised
            }

            spec.pattern == MovementPattern.PULL_ROW && spec.subType == MovementSubType.VERTICAL_PULL -> {
                val topReach = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 7f, leftKneeRelDeg = -5f,
                    rightHipDeg = -7f, rightKneeRelDeg = 5f,
                    leftShoulderRelDeg = 158f, leftElbowRelDeg = 14f,
                    rightShoulderRelDeg = -158f, rightElbowRelDeg = -14f,
                    highlight = RigHighlightTarget.LATS_BACK
                )
                val pulled = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 7f, leftKneeRelDeg = -5f,
                    rightHipDeg = -7f, rightKneeRelDeg = 5f,
                    leftShoulderRelDeg = 48f, leftElbowRelDeg = 126f,
                    rightShoulderRelDeg = -48f, rightElbowRelDeg = -126f,
                    highlight = RigHighlightTarget.LATS_BACK
                )
                topReach to pulled
            }

            else -> {
                // VERTICAL_PUSH (Military / Overhead Press)
                val racked = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 6f, leftKneeRelDeg = -4f,
                    rightHipDeg = -6f, rightKneeRelDeg = 4f,
                    leftShoulderRelDeg = 50f, leftElbowRelDeg = 124f,
                    rightShoulderRelDeg = -50f, rightElbowRelDeg = -124f,
                    highlight = RigHighlightTarget.SHOULDERS
                )
                val overhead = FrontRigPose(
                    torsoTiltDeg = 0f,
                    leftHipDeg = 6f, leftKneeRelDeg = -4f,
                    rightHipDeg = -6f, rightKneeRelDeg = 4f,
                    leftShoulderRelDeg = 166f, leftElbowRelDeg = 12f,
                    rightShoulderRelDeg = -166f, rightElbowRelDeg = -12f,
                    highlight = RigHighlightTarget.SHOULDERS
                )
                racked to overhead
            }
        }
    }
}
