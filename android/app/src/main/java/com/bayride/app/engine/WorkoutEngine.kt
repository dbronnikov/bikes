package com.bayride.app.engine

import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.WorkoutMetrics
import com.bayride.app.model.WorkoutProgress
import com.bayride.app.model.WorkoutStep
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

class WorkoutEngine(val workout: StructuredWorkout) {
    var biasPercent: Double = 1.0
        set(value) {
            field = value.coerceIn(0.5, 1.5)
        }

    var elapsedSeconds: Double = 0.0
        private set

    fun reset() {
        elapsedSeconds = 0.0
    }

    fun advance(dt: Double) {
        if (dt <= 0.0) return
        val total = workout.totalDurationSeconds.toDouble()
        elapsedSeconds = min(total, elapsedSeconds + dt)
    }

    fun adjustBias(deltaPercent: Double) {
        biasPercent = (biasPercent + deltaPercent).roundedToHundredths().coerceIn(0.5, 1.5)
    }

    fun skipToNextStep(ftp: Int): WorkoutProgress {
        var cursor = 0.0
        for (step in workout.steps) {
            val next = cursor + step.durationSeconds.toDouble()
            if (elapsedSeconds < next - 0.001) {
                elapsedSeconds = next
                break
            }
            cursor = next
        }
        return progress(ftp)
    }

    fun progress(ftp: Int): WorkoutProgress {
        val total = workout.totalDurationSeconds.toDouble()
        if (workout.steps.isEmpty()) {
            val fallback = WorkoutStep(name = "Free", durationSeconds = 1, startFTPPercent = 0.65)
            return WorkoutProgress(
                stepIndex = 0,
                stepCount = 0,
                currentStep = fallback,
                stepElapsedSeconds = 0.0,
                stepRemainingSeconds = 0.0,
                totalElapsedSeconds = 0.0,
                totalRemainingSeconds = 0.0,
                targetWatts = max(40, (ftp.toDouble() * 0.65 * biasPercent).roundToInt()),
                cadenceTargetRPM = null,
                isComplete = true
            )
        }

        if (elapsedSeconds >= total) {
            val lastIdx = workout.steps.size - 1
            val last = workout.steps[lastIdx]
            val target = max(40, (ftp.toDouble() * last.endFTPPercent * biasPercent).roundToInt())
            return WorkoutProgress(
                stepIndex = lastIdx,
                stepCount = workout.steps.size,
                currentStep = last,
                stepElapsedSeconds = last.durationSeconds.toDouble(),
                stepRemainingSeconds = 0.0,
                totalElapsedSeconds = total,
                totalRemainingSeconds = 0.0,
                targetWatts = target,
                cadenceTargetRPM = last.cadenceTargetRPM,
                isComplete = true
            )
        }

        var cursor = 0.0
        for ((idx, step) in workout.steps.withIndex()) {
            val dur = max(1, step.durationSeconds).toDouble()
            val end = cursor + dur
            if (elapsedSeconds < end || idx == workout.steps.size - 1) {
                val inStep = (elapsedSeconds - cursor).coerceIn(0.0, dur)
                val frac = inStep / dur
                val ftpPct = step.startFTPPercent + frac * (step.endFTPPercent - step.startFTPPercent)
                val watts = max(40, (ftp.toDouble() * ftpPct * biasPercent).roundToInt())
                return WorkoutProgress(
                    stepIndex = idx,
                    stepCount = workout.steps.size,
                    currentStep = step,
                    stepElapsedSeconds = inStep,
                    stepRemainingSeconds = max(0.0, dur - inStep),
                    totalElapsedSeconds = elapsedSeconds,
                    totalRemainingSeconds = max(0.0, total - elapsedSeconds),
                    targetWatts = watts,
                    cadenceTargetRPM = step.cadenceTargetRPM,
                    isComplete = false
                )
            }
            cursor = end
        }

        val lastIdx = workout.steps.size - 1
        val last = workout.steps[lastIdx]
        return WorkoutProgress(
            stepIndex = lastIdx,
            stepCount = workout.steps.size,
            currentStep = last,
            stepElapsedSeconds = last.durationSeconds.toDouble(),
            stepRemainingSeconds = 0.0,
            totalElapsedSeconds = total,
            totalRemainingSeconds = 0.0,
            targetWatts = max(40, (ftp.toDouble() * last.endFTPPercent * biasPercent).roundToInt()),
            cadenceTargetRPM = last.cadenceTargetRPM,
            isComplete = true
        )
    }

    companion object {
        /**
         * Computes Normalized Power using 30-second rolling averages (assuming ~1 Hz samples).
         */
        fun normalizedPower(powerSeries1Hz: List<Int>): Int {
            if (powerSeries1Hz.isEmpty()) return 0
            val window = 30
            if (powerSeries1Hz.size < window) {
                val mean = powerSeries1Hz.sumOf { it.toLong() }.toDouble() / powerSeries1Hz.size.toDouble()
                return mean.roundToInt()
            }

            var rollingSum = 0.0
            var fourthPowerSum = 0.0
            var rollingCount = 0

            for (i in powerSeries1Hz.indices) {
                rollingSum += max(0, powerSeries1Hz[i]).toDouble()
                if (i >= window) {
                    rollingSum -= max(0, powerSeries1Hz[i - window]).toDouble()
                }
                if (i >= window - 1) {
                    val avg30 = rollingSum / window.toDouble()
                    fourthPowerSum += avg30.pow(4.0)
                    rollingCount += 1
                }
            }
            if (rollingCount == 0) return 0
            return (fourthPowerSum / rollingCount.toDouble()).pow(0.25).roundToInt()
        }

        fun metrics(powerSeries1Hz: List<Int>, durationSeconds: Double, ftp: Int): WorkoutMetrics {
            val np = normalizedPower(powerSeries1Hz)
            if (ftp <= 0 || durationSeconds <= 0.0) {
                return WorkoutMetrics(normalizedPowerWatts = np, intensityFactor = 0.0, tss = 0.0)
            }
            val intensity = np.toDouble() / ftp.toDouble()
            val tss = (durationSeconds * np.toDouble() * intensity) / (ftp.toDouble() * 3600.0) * 100.0
            return WorkoutMetrics(
                normalizedPowerWatts = np,
                intensityFactor = round(intensity * 100.0) / 100.0,
                tss = round(tss * 10.0) / 10.0
            )
        }
    }
}

private fun Double.roundedToHundredths(): Double = round(this * 100.0) / 100.0
