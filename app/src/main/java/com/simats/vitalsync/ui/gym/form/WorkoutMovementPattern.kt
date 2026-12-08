package com.simats.vitalsync.ui.gym.form

/**
 * Offline movement archetypes covering all standard and custom gym exercises.
 */
enum class MovementPattern(val displayName: String) {
    SQUAT_LUNGE("Squat & Lunge"),
    HIP_HINGE("Hip Hinge"),
    HORIZONTAL_PUSH("Horizontal Push"),
    VERTICAL_PUSH("Vertical Push"),
    PULL_ROW("Pull & Row"),
    ARM_ISOLATION("Arm & Isolation"),
    CORE_STABILITY("Core & Stability"),
    FULL_BODY_TEMPO("Full-Body Tempo")
}

/**
 * Subtle visual equipment cue rendered by the offline vector canvas.
 */
enum class EquipmentVisual {
    BARBELL,
    DUMBBELL,
    CABLE_BAND,
    BODYWEIGHT,
    MAT
}

/**
 * Refined kinematic pose variant within a primary movement pattern.
 */
enum class MovementSubType {
    DEFAULT,
    LUNGE,
    PUSH_UP,
    LATERAL_UPRIGHT,
    VERTICAL_PULL,
    TRICEP_OVERHEAD,
    TRICEP_PUSHDOWN
}

/**
 * Resolved movement specification, rep-phase labels, and form cues for an exercise.
 */
data class WorkoutFormSpec(
    val pattern: MovementPattern,
    val subType: MovementSubType = MovementSubType.DEFAULT,
    val equipment: EquipmentVisual,
    val patternLabel: String,
    val eccentricPhaseLabel: String,
    val transitionPhaseLabel: String,
    val concentricPhaseLabel: String,
    val cues: List<String>,
    val repTempoSeconds: Int = 4,
    val isInferredFallback: Boolean = false
)

/**
 * Deterministic, 100% offline resolver that maps any exercise (including custom or
 * unrecognized names) to a movement archetype, equipment cue, phase labels, and form cues.
 */
object WorkoutFormResolver {

    private fun normalizeToken(raw: String): String {
        return raw.trim()
            .lowercase()
            .replace(Regex("[_-]+"), " ")
            .replace(Regex("\\s+"), " ")
    }

    fun resolve(
        exerciseName: String,
        targetMuscle: String = "",
        notes: String = "",
        equipmentHint: String = ""
    ): WorkoutFormSpec {
        val cleanName = normalizeToken(exerciseName)
        val cleanMuscle = normalizeToken(targetMuscle)
        val cleanNotes = normalizeToken(notes)
        val cleanEquip = normalizeToken(equipmentHint)
        val combinedText = listOf(cleanName, cleanMuscle, cleanNotes, cleanEquip)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        val equipment = inferEquipment(cleanName, combinedText)
        val (pattern, isFallback) = inferPattern(cleanName, cleanMuscle, combinedText)
        val subType = inferSubType(pattern, cleanName, cleanMuscle)

        return buildSpec(
            pattern = pattern,
            subType = subType,
            equipment = equipment,
            isFallback = isFallback
        )
    }

    private fun inferSubType(
        pattern: MovementPattern,
        name: String,
        muscle: String
    ): MovementSubType {
        return when (pattern) {
            MovementPattern.SQUAT_LUNGE -> {
                if (containsAny(name, "lunge", "split squat", "step up", "step-up")) {
                    MovementSubType.LUNGE
                } else {
                    MovementSubType.DEFAULT
                }
            }
            MovementPattern.HORIZONTAL_PUSH -> {
                if (containsAny(name, "push-up", "push up", "pushup")) {
                    MovementSubType.PUSH_UP
                } else {
                    MovementSubType.DEFAULT
                }
            }
            MovementPattern.VERTICAL_PUSH -> {
                if (containsAny(name, "lateral raise", "side raise", "front raise", "upright row", "raise")) {
                    MovementSubType.LATERAL_UPRIGHT
                } else {
                    MovementSubType.DEFAULT
                }
            }
            MovementPattern.PULL_ROW -> {
                if (containsAny(name, "pulldown", "pull-up", "pull up", "pullup", "chin-up", "chin up", "chinup")) {
                    MovementSubType.VERTICAL_PULL
                } else {
                    MovementSubType.DEFAULT
                }
            }
            MovementPattern.ARM_ISOLATION -> {
                when {
                    containsAny(name, "pushdown", "cable tricep") -> MovementSubType.TRICEP_PUSHDOWN
                    containsAny(name, "tricep", "skull", "overhead extension", "extension") ||
                        (containsAny(muscle, "tricep") && !containsAny(name, "curl")) ->
                        MovementSubType.TRICEP_OVERHEAD
                    else -> MovementSubType.DEFAULT
                }
            }
            else -> MovementSubType.DEFAULT
        }
    }

    private fun inferEquipment(name: String, combined: String): EquipmentVisual {
        return when {
            containsAny(combined, "cable", "pulldown", "pushdown", "face pull", "band", "pec deck", "machine") ->
                EquipmentVisual.CABLE_BAND
            containsAny(name, "plank", "crunch", "sit-up", "situp", "dead bug", "bird dog", "russian twist", "ab ", "hollow", "flutter") ->
                EquipmentVisual.MAT
            containsAny(combined, "push-up", "pushup", "push up", "pull-up", "pullup", "pull up", "chin-up", "chinup", "chin up", "dip", "bodyweight", "burpee", "jumping") ->
                EquipmentVisual.BODYWEIGHT
            containsAny(combined, "dumbbell", "db ", "kettlebell", "kb ", "goblet", "arnold", "lateral raise", "front raise", "hammer") ->
                EquipmentVisual.DUMBBELL
            containsAny(combined, "barbell", "bb ", "bench press", "deadlift", "squat", "romanian", "hip thrust", "rdl", "overhead press", "ohp") ->
                EquipmentVisual.BARBELL
            else -> EquipmentVisual.DUMBBELL
        }
    }

    private fun inferPattern(
        name: String,
        muscle: String,
        combined: String
    ): Pair<MovementPattern, Boolean> {
        if (name.isBlank() && muscle.isBlank() && combined.isBlank()) {
            return MovementPattern.FULL_BODY_TEMPO to true
        }

        // 1. High-specificity compound and isolation phrases (match exercise name first)
        if (containsAny(
                name,
                "bulgarian split squat", "goblet squat", "front squat", "back squat",
                "hack squat", "leg press", "split squat", "walking lunge", "reverse lunge",
                "step up", "step-up", "lunge", "squat", "leg extension", "pistol"
            )
        ) {
            return MovementPattern.SQUAT_LUNGE to false
        }

        if (containsAny(
                name,
                "romanian deadlift", "stiff leg deadlift", "sumo deadlift", "deadlift",
                "rdl", "hip thrust", "glute bridge", "kettlebell swing", "kb swing",
                "good morning", "back extension", "hyperextension", "leg curl", "hamstring curl"
            )
        ) {
            return MovementPattern.HIP_HINGE to false
        }

        if (containsAny(
                name,
                "overhead press", "shoulder press", "military press", "arnold press",
                "push press", "pike push", "handstand push", "lateral raise", "side raise",
                "front raise", "upright row", "ohp", "shoulder"
            )
        ) {
            return MovementPattern.VERTICAL_PUSH to false
        }

        if (containsAny(
                name,
                "bench press", "incline press", "decline press", "chest press", "floor press",
                "push-up", "push up", "pushup", "chest fly", "pec fly", "pec deck",
                "cable fly", "dumbbell fly", "dips", "dip"
            )
        ) {
            return MovementPattern.HORIZONTAL_PUSH to false
        }

        if (containsAny(
                name,
                "barbell row", "dumbbell row", "cable row", "seated row", "t-bar row",
                "pendlay row", "lat pulldown", "pulldown", "pull-up", "pull up", "pullup",
                "chin-up", "chin up", "chinup", "face pull", "rear delt fly", "reverse fly",
                "pullover", "row"
            )
        ) {
            return MovementPattern.PULL_ROW to false
        }

        if (containsAny(
                name,
                "bicep curl", "hammer curl", "preacher curl", "concentration curl", "curl",
                "tricep extension", "tricep pushdown", "skull crusher", "skullcrusher",
                "kickback", "calf raise", "wrist curl", "tricep", "bicep"
            )
        ) {
            return MovementPattern.ARM_ISOLATION to false
        }

        if (containsAny(
                name,
                "plank", "crunch", "leg raise", "knee raise", "russian twist",
                "ab rollout", "ab wheel", "rollout", "sit-up", "situp", "sit up",
                "dead bug", "bird dog", "hollow hold", "mountain climber", "flutter kick",
                "pallof", "side bend", "bicycle"
            )
        ) {
            return MovementPattern.CORE_STABILITY to false
        }

        // 2. Broad action keyword inference for custom exercise names
        if (containsAny(name, "press", "push")) {
            return if (containsAny(combined, "shoulder", "delt", "overhead")) {
                MovementPattern.VERTICAL_PUSH to true
            } else {
                MovementPattern.HORIZONTAL_PUSH to true
            }
        }
        if (containsAny(name, "pull", "pulldown")) {
            return MovementPattern.PULL_ROW to true
        }
        if (containsAny(name, "raise")) {
            return when {
                containsAny(name, "calf") -> MovementPattern.ARM_ISOLATION to true
                containsAny(name, "leg", "knee") -> MovementPattern.CORE_STABILITY to true
                else -> MovementPattern.VERTICAL_PUSH to true
            }
        }
        if (containsAny(name, "fly", "flye")) {
            return if (containsAny(combined, "rear", "back")) {
                MovementPattern.PULL_ROW to true
            } else {
                MovementPattern.HORIZONTAL_PUSH to true
            }
        }
        if (containsAny(name, "extension", "thrust", "hinge", "swing")) {
            return if (containsAny(combined, "tricep")) {
                MovementPattern.ARM_ISOLATION to true
            } else {
                MovementPattern.HIP_HINGE to true
            }
        }

        // 3. Muscle group & equipment context fallback for completely custom names
        return when {
            containsAny(muscle, "chest", "pec") -> MovementPattern.HORIZONTAL_PUSH to true
            containsAny(muscle, "shoulder", "delt") -> MovementPattern.VERTICAL_PUSH to true
            containsAny(muscle, "back", "lat", "rhomboid", "trap") -> MovementPattern.PULL_ROW to true
            containsAny(muscle, "quad", "leg", "thigh") -> MovementPattern.SQUAT_LUNGE to true
            containsAny(muscle, "hamstring", "glute", "lower back") -> MovementPattern.HIP_HINGE to true
            containsAny(muscle, "bicep", "tricep", "arm", "forearm", "calf", "calves") -> MovementPattern.ARM_ISOLATION to true
            containsAny(muscle, "ab", "core", "oblique", "midsection") -> MovementPattern.CORE_STABILITY to true
            containsAny(combined, "chest", "pec") -> MovementPattern.HORIZONTAL_PUSH to true
            containsAny(combined, "shoulder", "delt") -> MovementPattern.VERTICAL_PUSH to true
            containsAny(combined, "back", "lat") -> MovementPattern.PULL_ROW to true
            containsAny(combined, "quad", "squat", "leg") -> MovementPattern.SQUAT_LUNGE to true
            containsAny(combined, "glute", "hamstring") -> MovementPattern.HIP_HINGE to true
            containsAny(combined, "core", "ab") -> MovementPattern.CORE_STABILITY to true
            else -> MovementPattern.FULL_BODY_TEMPO to true
        }
    }

    private fun buildSpec(
        pattern: MovementPattern,
        subType: MovementSubType,
        equipment: EquipmentVisual,
        isFallback: Boolean
    ): WorkoutFormSpec {
        return when (pattern) {
            MovementPattern.SQUAT_LUNGE -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Lowering (Eccentric)",
                transitionPhaseLabel = "Hold Bottom Depth",
                concentricPhaseLabel = "Driving Up (Concentric)",
                cues = listOf(
                    "Brace core and keep your chest upright as hips sit back and down.",
                    "Track knees smoothly in line with your toes without caving inward.",
                    "Drive evenly through mid-foot to stand tall without locking knees hard."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.HIP_HINGE -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Hinging Back (Eccentric)",
                transitionPhaseLabel = "Stretch Hamstrings",
                concentricPhaseLabel = "Locking Hips (Concentric)",
                cues = listOf(
                    "Keep a neutral spine and push hips strictly backward with soft knees.",
                    "Keep the weight close to your thighs and shins throughout the hinge.",
                    "Squeeze glutes cleanly to stand tall instead of hyperextending lower back."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.HORIZONTAL_PUSH -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Lowering (Eccentric)",
                transitionPhaseLabel = "Control Bottom",
                concentricPhaseLabel = "Pressing Up (Concentric)",
                cues = listOf(
                    "Pull shoulder blades gently back and down before starting each rep.",
                    "Lower with elbows angled ~45 degrees from your torso under control.",
                    "Press smoothly back to full arm extension without shrugging shoulders."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.VERTICAL_PUSH -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Lowering (Eccentric)",
                transitionPhaseLabel = "Control Start Position",
                concentricPhaseLabel = "Pressing Overhead (Concentric)",
                cues = listOf(
                    "Tighten glutes and abs so your lower back stays neutral under load.",
                    "Guide elbows slightly forward as you press smoothly overhead or raise.",
                    "Lower slowly back to shoulder level with steady tempo and no momentum."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.PULL_ROW -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Extending (Eccentric)",
                transitionPhaseLabel = "Squeeze Back",
                concentricPhaseLabel = "Pulling In (Concentric)",
                cues = listOf(
                    "Initiate the pull by drawing shoulder blades back and down first.",
                    "Lead with your elbows toward your hips/ribs rather than yanking hands.",
                    "Pause briefly at peak contraction, then control the return stretch."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.ARM_ISOLATION -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Lowering (Eccentric)",
                transitionPhaseLabel = "Peak Contraction",
                concentricPhaseLabel = "Curling / Extending (Concentric)",
                cues = listOf(
                    "Keep upper arms/elbows steady at your sides to isolate the target muscle.",
                    "Avoid swinging your torso or hips to lift through the sticking point.",
                    "Use a full, controlled 2-second lowering phase on every repetition."
                ),
                repTempoSeconds = 3,
                isInferredFallback = isFallback
            )

            MovementPattern.CORE_STABILITY -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Controlled Return (Eccentric)",
                transitionPhaseLabel = "Brace & Hold",
                concentricPhaseLabel = "Engaging Core (Concentric)",
                cues = listOf(
                    "Exhale gently and tuck ribs toward pelvis to keep your lower back flat.",
                    "Move through the torso or hips deliberately without neck strain.",
                    "Maintain steady breathing while keeping tension across your midsection."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )

            MovementPattern.FULL_BODY_TEMPO -> WorkoutFormSpec(
                pattern = pattern,
                subType = subType,
                equipment = equipment,
                patternLabel = pattern.displayName,
                eccentricPhaseLabel = "Controlled Prep (Eccentric)",
                transitionPhaseLabel = "Pause & Balance",
                concentricPhaseLabel = "Athletic Drive (Concentric)",
                cues = listOf(
                    "Maintain tall posture, engaged core, and even balance across both feet.",
                    "Keep joints aligned and move smoothly through a steady 2-1-2 rep tempo.",
                    "Exhale on effort and avoid rushing through the transition phase."
                ),
                repTempoSeconds = 4,
                isInferredFallback = isFallback
            )
        }
    }

    private fun containsAny(text: String, vararg needles: String): Boolean {
        if (text.isEmpty()) return false
        return needles.any { text.contains(it) }
    }
}
