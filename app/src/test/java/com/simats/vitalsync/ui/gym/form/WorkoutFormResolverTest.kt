package com.simats.vitalsync.ui.gym.form

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutFormResolverTest {

    @Test
    fun `resolves standard compound and isolation archetypes accurately`() {
        assertEquals(MovementPattern.SQUAT_LUNGE, WorkoutFormResolver.resolve("Bulgarian Split Squat", "Quads").pattern)
        assertEquals(MovementPattern.SQUAT_LUNGE, WorkoutFormResolver.resolve("Leg Press", "Quadriceps").pattern)
        assertEquals(MovementPattern.HIP_HINGE, WorkoutFormResolver.resolve("Romanian Deadlift", "Hamstrings").pattern)
        assertEquals(MovementPattern.HIP_HINGE, WorkoutFormResolver.resolve("Barbell Hip Thrust", "Glutes").pattern)
        assertEquals(MovementPattern.HORIZONTAL_PUSH, WorkoutFormResolver.resolve("Incline Dumbbell Press", "Upper Chest").pattern)
        assertEquals(MovementPattern.HORIZONTAL_PUSH, WorkoutFormResolver.resolve("Cable Chest Fly", "Chest").pattern)
        assertEquals(MovementPattern.VERTICAL_PUSH, WorkoutFormResolver.resolve("Arnold Press", "Shoulders").pattern)
        assertEquals(MovementPattern.VERTICAL_PUSH, WorkoutFormResolver.resolve("Lateral Raises", "Side Delts").pattern)
        assertEquals(MovementPattern.PULL_ROW, WorkoutFormResolver.resolve("Lat Pulldown", "Lats").pattern)
        assertEquals(MovementPattern.PULL_ROW, WorkoutFormResolver.resolve("Face Pull", "Rear Delts").pattern)
        assertEquals(MovementPattern.ARM_ISOLATION, WorkoutFormResolver.resolve("Hammer Curl", "Biceps").pattern)
        assertEquals(MovementPattern.ARM_ISOLATION, WorkoutFormResolver.resolve("Tricep Pushdown", "Triceps").pattern)
        assertEquals(MovementSubType.TRICEP_PUSHDOWN, WorkoutFormResolver.resolve("Tricep Pushdown", "Triceps").subType)
        assertEquals(MovementSubType.TRICEP_OVERHEAD, WorkoutFormResolver.resolve("Dumbbell Triceps Extension", "Triceps").subType)
        assertEquals(MovementSubType.LATERAL_UPRIGHT, WorkoutFormResolver.resolve("Dumbbell Upright-Row", "Shoulders").subType)
        assertEquals(MovementSubType.VERTICAL_PULL, WorkoutFormResolver.resolve("Lat Pulldown", "Lats").subType)
        assertEquals(MovementSubType.PUSH_UP, WorkoutFormResolver.resolve("Push-Ups", "Chest").subType)
        assertEquals(MovementPattern.CORE_STABILITY, WorkoutFormResolver.resolve("Russian Twist", "Obliques").pattern)
        assertEquals(MovementPattern.CORE_STABILITY, WorkoutFormResolver.resolve("Ab Rollout", "Core").pattern)
    }

    @Test
    fun `infers pattern from custom exercise keywords or target muscle`() {
        val customPress = WorkoutFormResolver.resolve("My Custom Landmine Press", "Shoulders", "Explosive lock")
        assertEquals(MovementPattern.VERTICAL_PUSH, customPress.pattern)
        assertTrue(customPress.isInferredFallback)

        val customMuscleOnly = WorkoutFormResolver.resolve("Dragon Burner X", "Upper Back", "Squeeze hard")
        assertEquals(MovementPattern.PULL_ROW, customMuscleOnly.pattern)
        assertTrue(customMuscleOnly.isInferredFallback)
    }

    @Test
    fun `falls back cleanly to full body tempo for completely unknown or blank inputs`() {
        val unknown = WorkoutFormResolver.resolve("Quantum Finisher 3000", "Conditioning", "AMRAP")
        assertEquals(MovementPattern.FULL_BODY_TEMPO, unknown.pattern)
        assertTrue(unknown.isInferredFallback)
        assertFalse(unknown.cues.isEmpty())
        assertTrue(unknown.repTempoSeconds > 0)

        val blank = WorkoutFormResolver.resolve("", "", "")
        assertEquals(MovementPattern.FULL_BODY_TEMPO, blank.pattern)
        assertTrue(blank.cues.size >= 3)
    }

    @Test
    fun `every movement pattern resolves valid finite hierarchical rig keyframes`() {
        val sampleSpecs = listOf(
            WorkoutFormResolver.resolve("Barbell Squat", "Quads"),
            WorkoutFormResolver.resolve("Walking Lunge", "Legs"),
            WorkoutFormResolver.resolve("Romanian Deadlift", "Hamstrings"),
            WorkoutFormResolver.resolve("Barbell Bench Press", "Chest"),
            WorkoutFormResolver.resolve("Push-Ups", "Chest"),
            WorkoutFormResolver.resolve("Military Press", "Shoulders"),
            WorkoutFormResolver.resolve("Dumbbell Lateral Raise", "Side Delts"),
            WorkoutFormResolver.resolve("Barbell Row", "Back"),
            WorkoutFormResolver.resolve("Lat Pulldown", "Lats"),
            WorkoutFormResolver.resolve("Hammer Curl", "Biceps"),
            WorkoutFormResolver.resolve("Dumbbell Triceps Extension", "Triceps"),
            WorkoutFormResolver.resolve("Cable Tricep Pushdown", "Triceps"),
            WorkoutFormResolver.resolve("Plank Crunch", "Core"),
            WorkoutFormResolver.resolve("Custom Unknown Drill", "")
        )
        for (spec in sampleSpecs) {
            val (s0, s1) = WorkoutRigKeyframes.sideKeyframes(spec)
            val sMid = lerpSideRig(s0, s1, 0.5f)
            assertTrue(sMid.torsoDeg.isFinite())
            assertTrue(sMid.frontShoulderRelDeg.isFinite())
            assertTrue(sMid.frontElbowRelDeg.isFinite())

            val (f0, f1) = WorkoutRigKeyframes.frontKeyframes(spec)
            val fMid = lerpFrontRig(f0, f1, 0.5f)
            assertTrue(fMid.leftShoulderRelDeg.isFinite())
            assertTrue(fMid.rightElbowRelDeg.isFinite())
        }
    }
}
