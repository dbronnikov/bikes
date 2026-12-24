import Foundation

struct WorkoutProgress: Sendable, Equatable {
    let stepIndex: Int
    let stepCount: Int
    let currentStep: WorkoutStep
    let stepElapsedSeconds: Double
    let stepRemainingSeconds: Double
    let totalElapsedSeconds: Double
    let totalRemainingSeconds: Double
    let targetWatts: Int
    let cadenceTargetRPM: Int?
    let isComplete: Bool
}

struct WorkoutMetrics: Sendable, Equatable {
    let normalizedPowerWatts: Int
    let intensityFactor: Double
    let tss: Double
}

final class WorkoutEngine {
    let workout: StructuredWorkout
    var biasPercent: Double = 1.0 {
        didSet {
            biasPercent = max(0.5, min(1.5, biasPercent))
        }
    }

    private(set) var elapsedSeconds: Double = 0.0

    init(workout: StructuredWorkout) {
        self.workout = workout
    }

    func reset() {
        elapsedSeconds = 0.0
    }

    func advance(by dt: Double) {
        guard dt > 0 else { return }
        let total = Double(workout.totalDurationSeconds)
        elapsedSeconds = min(total, elapsedSeconds + dt)
    }

    func adjustBias(deltaPercent: Double) {
        biasPercent = max(0.5, min(1.5, (biasPercent + deltaPercent).roundedToHundredths()))
    }

    func skipToNextStep(ftp: Int) -> WorkoutProgress {
        var cursor = 0.0
        for step in workout.steps {
            let next = cursor + Double(step.durationSeconds)
            if elapsedSeconds < next - 0.001 {
                elapsedSeconds = next
                break
            }
            cursor = next
        }
        return progress(ftp: ftp)
    }

    func progress(ftp: Int) -> WorkoutProgress {
        let total = Double(workout.totalDurationSeconds)
        guard !workout.steps.isEmpty else {
            let fallback = WorkoutStep(name: "Free", durationSeconds: 1, startFTPPercent: 0.65)
            return WorkoutProgress(
                stepIndex: 0,
                stepCount: 0,
                currentStep: fallback,
                stepElapsedSeconds: 0,
                stepRemainingSeconds: 0,
                totalElapsedSeconds: 0,
                totalRemainingSeconds: 0,
                targetWatts: max(40, Int((Double(ftp) * 0.65 * biasPercent).rounded())),
                cadenceTargetRPM: nil,
                isComplete: true
            )
        }

        if elapsedSeconds >= total {
            let lastIdx = workout.steps.count - 1
            let last = workout.steps[lastIdx]
            let target = max(40, Int((Double(ftp) * last.endFTPPercent * biasPercent).rounded()))
            return WorkoutProgress(
                stepIndex: lastIdx,
                stepCount: workout.steps.count,
                currentStep: last,
                stepElapsedSeconds: Double(last.durationSeconds),
                stepRemainingSeconds: 0,
                totalElapsedSeconds: total,
                totalRemainingSeconds: 0,
                targetWatts: target,
                cadenceTargetRPM: last.cadenceTargetRPM,
                isComplete: true
            )
        }

        var cursor = 0.0
        for (idx, step) in workout.steps.enumerated() {
            let dur = Double(max(1, step.durationSeconds))
            let end = cursor + dur
            if elapsedSeconds < end || idx == workout.steps.count - 1 {
                let inStep = max(0.0, min(dur, elapsedSeconds - cursor))
                let frac = inStep / dur
                let ftpPct = step.startFTPPercent + frac * (step.endFTPPercent - step.startFTPPercent)
                let watts = max(40, Int((Double(ftp) * ftpPct * biasPercent).rounded()))
                return WorkoutProgress(
                    stepIndex: idx,
                    stepCount: workout.steps.count,
                    currentStep: step,
                    stepElapsedSeconds: inStep,
                    stepRemainingSeconds: max(0.0, dur - inStep),
                    totalElapsedSeconds: elapsedSeconds,
                    totalRemainingSeconds: max(0.0, total - elapsedSeconds),
                    targetWatts: watts,
                    cadenceTargetRPM: step.cadenceTargetRPM,
                    isComplete: false
                )
            }
            cursor = end
        }

        let last = workout.steps[workout.steps.count - 1]
        return WorkoutProgress(
            stepIndex: workout.steps.count - 1,
            stepCount: workout.steps.count,
            currentStep: last,
            stepElapsedSeconds: Double(last.durationSeconds),
            stepRemainingSeconds: 0,
            totalElapsedSeconds: total,
            totalRemainingSeconds: 0,
            targetWatts: max(40, Int((Double(ftp) * last.endFTPPercent * biasPercent).rounded())),
            cadenceTargetRPM: last.cadenceTargetRPM,
            isComplete: true
        )
    }

    // MARK: - Power Analytics (NP, IF, TSS)

    /// Computes Normalized Power using 30-second rolling averages (assuming ~1 Hz samples).
    static func normalizedPower(powerSeries1Hz: [Int]) -> Int {
        guard !powerSeries1Hz.isEmpty else { return 0 }
        let window = 30
        if powerSeries1Hz.count < window {
            let mean = Double(powerSeries1Hz.reduce(0, +)) / Double(powerSeries1Hz.count)
            return Int(mean.rounded())
        }

        var rollingSum = 0.0
        var fourthPowerSum = 0.0
        var rollingCount = 0

        for i in 0..<powerSeries1Hz.count {
            rollingSum += Double(max(0, powerSeries1Hz[i]))
            if i >= window {
                rollingSum -= Double(max(0, powerSeries1Hz[i - window]))
            }
            if i >= window - 1 {
                let avg30 = rollingSum / Double(window)
                fourthPowerSum += pow(avg30, 4.0)
                rollingCount += 1
            }
        }
        guard rollingCount > 0 else { return 0 }
        return Int(pow(fourthPowerSum / Double(rollingCount), 0.25).rounded())
    }

    static func metrics(powerSeries1Hz: [Int], durationSeconds: Double, ftp: Int) -> WorkoutMetrics {
        let np = normalizedPower(powerSeries1Hz: powerSeries1Hz)
        guard ftp > 0, durationSeconds > 0 else {
            return WorkoutMetrics(normalizedPowerWatts: np, intensityFactor: 0, tss: 0)
        }
        let intensity = Double(np) / Double(ftp)
        let tss = (durationSeconds * Double(np) * intensity) / (Double(ftp) * 3600.0) * 100.0
        return WorkoutMetrics(
            normalizedPowerWatts: np,
            intensityFactor: (intensity * 100.0).rounded() / 100.0,
            tss: (tss * 10.0).rounded() / 10.0
        )
    }
}

private extension Double {
    func roundedToHundredths() -> Double {
        (self * 100.0).rounded() / 100.0
    }
}
