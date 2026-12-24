package com.bayride.app.model

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

@Serializable
enum class PowerZone(
    val value: Int,
    val label: String,
    val colorArgb: Long
) {
    RECOVERY(1, "Recovery", 0xFF94A3B8L),
    ENDURANCE(2, "Endurance", 0xFF29ADFFL),
    TEMPO(3, "Tempo", 0xFF2ED985L),
    THRESHOLD(4, "Threshold", 0xFFFFC729L),
    VO2_MAX(5, "VO2 Max", 0xFFFF6B24L),
    ANAEROBIC(6, "Anaerobic", 0xFFFA385CL);

    val shortName: String
        get() = "Z$value"

    companion object {
        fun forFTPFraction(fraction: Double): PowerZone = when {
            fraction < 0.56 -> RECOVERY
            fraction < 0.76 -> ENDURANCE
            fraction < 0.91 -> TEMPO
            fraction < 1.06 -> THRESHOLD
            fraction < 1.21 -> VO2_MAX
            else -> ANAEROBIC
        }

        fun forWatts(watts: Int, ftp: Int): PowerZone {
            if (ftp <= 0) return ENDURANCE
            return forFTPFraction(watts.toDouble() / ftp.toDouble())
        }
    }
}

@Serializable
data class WorkoutStep(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val durationSeconds: Int,
    val startFTPPercent: Double,
    val endFTPPercent: Double = startFTPPercent,
    val cadenceTargetRPM: Int? = null
) {
    val isRamp: Boolean
        get() = abs(endFTPPercent - startFTPPercent) > 0.005

    val midpointFTPPercent: Double
        get() = (startFTPPercent + endFTPPercent) / 2.0

    val zone: PowerZone
        get() = PowerZone.forFTPFraction(midpointFTPPercent)
}

@Serializable
data class StructuredWorkout(
    val id: String,
    val name: String,
    val subtitle: String,
    val category: String,
    val steps: List<WorkoutStep>
) {
    val totalDurationSeconds: Int
        get() = steps.sumOf { it.durationSeconds }

    val formattedDuration: String
        get() {
            val minutes = totalDurationSeconds / 60
            val seconds = totalDurationSeconds % 60
            return if (seconds == 0) "$minutes min" else String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
        }

    val maxFTPPercent: Double
        get() = steps.maxOfOrNull { max(it.startFTPPercent, it.endFTPPercent) } ?: 1.0

    fun estimatedTSS(ftp: Int): Int {
        if (ftp <= 0 || totalDurationSeconds <= 0) return 0
        var sumFourth = 0.0
        for (step in steps) {
            val secs = max(1, step.durationSeconds)
            for (s in 0 until secs) {
                val frac = if (secs > 1) s.toDouble() / (secs - 1).toDouble() else 0.0
                val pct = step.startFTPPercent + frac * (step.endFTPPercent - step.startFTPPercent)
                val watts = pct * ftp.toDouble()
                sumFourth += watts.pow(4.0)
            }
        }
        val np = (sumFourth / totalDurationSeconds.toDouble()).pow(0.25)
        val intensityFactor = np / ftp.toDouble()
        val tss = (totalDurationSeconds.toDouble() * np * intensityFactor) / (ftp.toDouble() * 3600.0) * 100.0
        return tss.roundToInt()
    }
}

object WorkoutLibrary {
    val builtInWorkouts: List<StructuredWorkout> = listOf(
        StructuredWorkout(
            id = "bayfront_endurance_45",
            name = "Bayfront Endurance 45m",
            subtitle = "Aerobic base builder with gentle tempo lifts",
            category = "Endurance",
            steps = listOf(
                WorkoutStep(name = "Warmup Ramp", durationSeconds = 420, startFTPPercent = 0.48, endFTPPercent = 0.68, cadenceTargetRPM = 85),
                WorkoutStep(name = "Zone 2 Cruise", durationSeconds = 600, startFTPPercent = 0.68, cadenceTargetRPM = 88),
                WorkoutStep(name = "Tempo Lift", durationSeconds = 300, startFTPPercent = 0.78, cadenceTargetRPM = 90),
                WorkoutStep(name = "Zone 2 Cruise", durationSeconds = 480, startFTPPercent = 0.66, cadenceTargetRPM = 86),
                WorkoutStep(name = "Tempo Lift", durationSeconds = 300, startFTPPercent = 0.80, cadenceTargetRPM = 90),
                WorkoutStep(name = "Zone 2 Settle", durationSeconds = 300, startFTPPercent = 0.65, cadenceTargetRPM = 85),
                WorkoutStep(name = "Cooldown Ramp", durationSeconds = 300, startFTPPercent = 0.62, endFTPPercent = 0.42, cadenceTargetRPM = 80)
            )
        ),
        StructuredWorkout(
            id = "olh_sweet_spot_40",
            name = "Old La Honda Sweet Spot 40m",
            subtitle = "3×8 min climbing blocks at 88–92% FTP",
            category = "Sweet Spot",
            steps = listOf(
                WorkoutStep(name = "Warmup Ramp", durationSeconds = 360, startFTPPercent = 0.45, endFTPPercent = 0.75, cadenceTargetRPM = 85),
                WorkoutStep(name = "Sweet Spot 1", durationSeconds = 480, startFTPPercent = 0.88, endFTPPercent = 0.90, cadenceTargetRPM = 82),
                WorkoutStep(name = "Recovery Spin", durationSeconds = 180, startFTPPercent = 0.52, cadenceTargetRPM = 85),
                WorkoutStep(name = "Sweet Spot 2", durationSeconds = 480, startFTPPercent = 0.90, endFTPPercent = 0.92, cadenceTargetRPM = 80),
                WorkoutStep(name = "Recovery Spin", durationSeconds = 180, startFTPPercent = 0.52, cadenceTargetRPM = 85),
                WorkoutStep(name = "Sweet Spot 3", durationSeconds = 480, startFTPPercent = 0.90, cadenceTargetRPM = 82),
                WorkoutStep(name = "Cooldown", durationSeconds = 240, startFTPPercent = 0.60, endFTPPercent = 0.42, cadenceTargetRPM = 80)
            )
        ),
        StructuredWorkout(
            id = "hawk_hill_vo2_35",
            name = "Hawk Hill VO2 Repeats 35m",
            subtitle = "5×2 min punches at 115% FTP with full recovery",
            category = "VO2 Max",
            steps = listOf(
                WorkoutStep(name = "Warmup Ramp", durationSeconds = 420, startFTPPercent = 0.45, endFTPPercent = 0.75, cadenceTargetRPM = 88),
                WorkoutStep(name = "Primer", durationSeconds = 60, startFTPPercent = 1.05, cadenceTargetRPM = 95),
                WorkoutStep(name = "Easy Spin", durationSeconds = 120, startFTPPercent = 0.50, cadenceTargetRPM = 85),
                WorkoutStep(name = "VO2 Rep 1", durationSeconds = 120, startFTPPercent = 1.15, cadenceTargetRPM = 95),
                WorkoutStep(name = "Recovery 1", durationSeconds = 150, startFTPPercent = 0.48, cadenceTargetRPM = 82),
                WorkoutStep(name = "VO2 Rep 2", durationSeconds = 120, startFTPPercent = 1.15, cadenceTargetRPM = 95),
                WorkoutStep(name = "Recovery 2", durationSeconds = 150, startFTPPercent = 0.48, cadenceTargetRPM = 82),
                WorkoutStep(name = "VO2 Rep 3", durationSeconds = 120, startFTPPercent = 1.15, cadenceTargetRPM = 95),
                WorkoutStep(name = "Recovery 3", durationSeconds = 150, startFTPPercent = 0.48, cadenceTargetRPM = 82),
                WorkoutStep(name = "VO2 Rep 4", durationSeconds = 120, startFTPPercent = 1.16, cadenceTargetRPM = 96),
                WorkoutStep(name = "Recovery 4", durationSeconds = 150, startFTPPercent = 0.48, cadenceTargetRPM = 82),
                WorkoutStep(name = "VO2 Rep 5", durationSeconds = 120, startFTPPercent = 1.18, cadenceTargetRPM = 96),
                WorkoutStep(name = "Cooldown Ramp", durationSeconds = 300, startFTPPercent = 0.58, endFTPPercent = 0.40, cadenceTargetRPM = 80)
            )
        ),
        StructuredWorkout(
            id = "diablo_threshold_50",
            name = "Mt. Diablo Threshold 50m",
            subtitle = "2×15 min sustained climb efforts at 96–100% FTP",
            category = "Threshold",
            steps = listOf(
                WorkoutStep(name = "Warmup Ramp", durationSeconds = 480, startFTPPercent = 0.45, endFTPPercent = 0.72, cadenceTargetRPM = 85),
                WorkoutStep(name = "Threshold 1", durationSeconds = 900, startFTPPercent = 0.96, cadenceTargetRPM = 82),
                WorkoutStep(name = "Easy Valley Spin", durationSeconds = 420, startFTPPercent = 0.52, cadenceTargetRPM = 86),
                WorkoutStep(name = "Threshold 2", durationSeconds = 900, startFTPPercent = 0.98, endFTPPercent = 1.00, cadenceTargetRPM = 82),
                WorkoutStep(name = "Cooldown Ramp", durationSeconds = 300, startFTPPercent = 0.60, endFTPPercent = 0.40, cadenceTargetRPM = 80)
            )
        ),
        StructuredWorkout(
            id = "quick_erg_demo_10",
            name = "Quick 10-Min ERG Demo",
            subtitle = "Short ramp & zone sampler to test ERG + simulator",
            category = "Demo",
            steps = listOf(
                WorkoutStep(name = "Warmup Ramp", durationSeconds = 120, startFTPPercent = 0.50, endFTPPercent = 0.75, cadenceTargetRPM = 85),
                WorkoutStep(name = "Tempo Block", durationSeconds = 120, startFTPPercent = 0.85, cadenceTargetRPM = 88),
                WorkoutStep(name = "Threshold Push", durationSeconds = 120, startFTPPercent = 1.00, cadenceTargetRPM = 90),
                WorkoutStep(name = "VO2 Kick", durationSeconds = 60, startFTPPercent = 1.18, cadenceTargetRPM = 95),
                WorkoutStep(name = "Easy Spin", durationSeconds = 60, startFTPPercent = 0.50, cadenceTargetRPM = 82),
                WorkoutStep(name = "Cooldown Ramp", durationSeconds = 120, startFTPPercent = 0.60, endFTPPercent = 0.42, cadenceTargetRPM = 78)
            )
        )
    )
}

data class WorkoutProgress(
    val stepIndex: Int,
    val stepCount: Int,
    val currentStep: WorkoutStep,
    val stepElapsedSeconds: Double,
    val stepRemainingSeconds: Double,
    val totalElapsedSeconds: Double,
    val totalRemainingSeconds: Double,
    val targetWatts: Int,
    val cadenceTargetRPM: Int?,
    val isComplete: Boolean
)

data class WorkoutMetrics(
    val normalizedPowerWatts: Int,
    val intensityFactor: Double,
    val tss: Double
)
