package com.bayride.app.engine

import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.WorkoutLibrary
import com.bayride.app.model.WorkoutStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutEngineTest {
    @Test
    fun rampInterpolationAndStepProgression() {
        val workout = StructuredWorkout(
            id = "test_w",
            name = "Test Workout",
            subtitle = "Ramp + Steady",
            category = "Test",
            steps = listOf(
                WorkoutStep(
                    name = "Ramp",
                    durationSeconds = 100,
                    startFTPPercent = 0.50,
                    endFTPPercent = 1.00,
                    cadenceTargetRPM = 85
                ),
                WorkoutStep(
                    name = "Steady",
                    durationSeconds = 100,
                    startFTPPercent = 0.80,
                    cadenceTargetRPM = 90
                )
            )
        )
        val engine = WorkoutEngine(workout)
        val ftp = 200

        // Start of ramp: 50% of 200W = 100W
        val start = engine.progress(ftp)
        assertEquals(100, start.targetWatts)
        assertEquals(85, start.cadenceTargetRPM)
        assertFalse(start.isComplete)

        // Halfway through ramp: 75% of 200W = 150W
        engine.advance(50.0)
        assertEquals(150, engine.progress(ftp).targetWatts)

        // Advance into steady block: 80% of 200W = 160W
        engine.advance(60.0)
        val p2 = engine.progress(ftp)
        assertEquals(1, p2.stepIndex)
        assertEquals(160, p2.targetWatts)
        assertEquals(90, p2.cadenceTargetRPM)

        // Bias +10% => 160 * 1.10 = 176W
        engine.adjustBias(0.10)
        assertEquals(176, engine.progress(ftp).targetWatts)

        // Skip to end
        val done = engine.skipToNextStep(ftp)
        assertTrue(done.isComplete)
        assertEquals(0.0, done.totalRemainingSeconds, 0.001)

        // Reset returns to start
        engine.reset()
        assertEquals(0.0, engine.elapsedSeconds, 0.001)
    }

    @Test
    fun biasIsClampedBetweenHalfAndOneAndHalf() {
        val workout = StructuredWorkout(
            id = "clamp_w",
            name = "Clamp Test",
            subtitle = "Test",
            category = "Test",
            steps = listOf(WorkoutStep(name = "Steady", durationSeconds = 60, startFTPPercent = 1.0))
        )
        val engine = WorkoutEngine(workout)
        engine.adjustBias(2.0)
        assertEquals(1.5, engine.biasPercent, 0.0001)
        engine.adjustBias(-5.0)
        assertEquals(0.5, engine.biasPercent, 0.0001)
        engine.biasPercent = 2.5
        assertEquals(1.5, engine.biasPercent, 0.0001)
    }

    @Test
    fun emptyWorkoutReturnsSafeCompleteProgress() {
        val workout = StructuredWorkout(
            id = "empty_w",
            name = "Empty",
            subtitle = "",
            category = "Test",
            steps = emptyList()
        )
        val engine = WorkoutEngine(workout)
        val p = engine.progress(ftp = 200)
        assertTrue(p.isComplete)
        assertEquals(130, p.targetWatts)
        assertEquals(0, p.stepCount)
    }

    @Test
    fun normalizedPowerIntensityFactorAndTSS() {
        // 1 hour at constant 250W with FTP 250W => NP=250, IF=1.0, TSS=100
        val series = List(3600) { 250 }
        val m = WorkoutEngine.metrics(powerSeries1Hz = series, durationSeconds = 3600.0, ftp = 250)
        assertEquals(250, m.normalizedPowerWatts)
        assertEquals(1.0, m.intensityFactor, 0.01)
        assertEquals(100.0, m.tss, 0.5)

        // Variable power should have NP >= average power
        val variable = List(600) { i -> if ((i / 60) % 2 == 0) 320 else 140 }
        val avg = variable.average()
        val np = WorkoutEngine.normalizedPower(variable).toDouble()
        assertTrue("Expected NP ($np) > avg ($avg)", np > avg)

        // Short (< 30s) and empty series fallbacks
        assertEquals(0, WorkoutEngine.normalizedPower(emptyList()))
        assertEquals(200, WorkoutEngine.normalizedPower(listOf(100, 200, 300)))
        val zeroFtp = WorkoutEngine.metrics(series, 3600.0, ftp = 0)
        assertEquals(0.0, zeroFtp.intensityFactor, 0.0001)
        assertEquals(0.0, zeroFtp.tss, 0.0001)
    }

    @Test
    fun builtInWorkoutsMatchCanonicalLibrary() {
        val workouts = WorkoutLibrary.builtInWorkouts
        assertEquals(5, workouts.size)
        val olh = workouts.first { it.id == "olh_sweet_spot_40" }
        val ss3 = olh.steps.first { it.name == "Sweet Spot 3" }
        assertEquals(480, ss3.durationSeconds)
        assertEquals(0.90, ss3.startFTPPercent, 0.0001)
        assertEquals(0.90, ss3.endFTPPercent, 0.0001)
        assertFalse("Sweet Spot 3 must be steady 0.90 matching Apple", ss3.isRamp)
        assertEquals(82, ss3.cadenceTargetRPM)
    }
}
