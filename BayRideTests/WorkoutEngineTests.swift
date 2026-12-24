import XCTest
@testable import BayRide

final class WorkoutEngineTests: XCTestCase {
    func testRampInterpolationAndStepProgression() {
        let workout = StructuredWorkout(
            id: "test_w",
            name: "Test Workout",
            subtitle: "Ramp + Steady",
            category: "Test",
            steps: [
                WorkoutStep(name: "Ramp", durationSeconds: 100, startFTPPercent: 0.50, endFTPPercent: 1.00, cadenceTargetRPM: 85),
                WorkoutStep(name: "Steady", durationSeconds: 100, startFTPPercent: 0.80, cadenceTargetRPM: 90)
            ]
        )
        let engine = WorkoutEngine(workout: workout)
        let ftp = 200

        // Start of ramp: 50% of 200W = 100W
        XCTAssertEqual(engine.progress(ftp: ftp).targetWatts, 100)

        // Halfway through ramp: 75% of 200W = 150W
        engine.advance(by: 50)
        XCTAssertEqual(engine.progress(ftp: ftp).targetWatts, 150)

        // Advance into steady block: 80% of 200W = 160W
        engine.advance(by: 60)
        let p2 = engine.progress(ftp: ftp)
        XCTAssertEqual(p2.stepIndex, 1)
        XCTAssertEqual(p2.targetWatts, 160)

        // Bias +10% => 160 * 1.10 = 176W
        engine.adjustBias(deltaPercent: 0.10)
        XCTAssertEqual(engine.progress(ftp: ftp).targetWatts, 176)

        // Skip to end
        let done = engine.skipToNextStep(ftp: ftp)
        XCTAssertTrue(done.isComplete)
    }

    func testNormalizedPowerIntensityFactorAndTSS() {
        // 1 hour at constant 250W with FTP 250W => NP=250, IF=1.0, TSS=100
        let series = Array(repeating: 250, count: 3600)
        let m = WorkoutEngine.metrics(powerSeries1Hz: series, durationSeconds: 3600, ftp: 250)
        XCTAssertEqual(m.normalizedPowerWatts, 250)
        XCTAssertEqual(m.intensityFactor, 1.0, accuracy: 0.01)
        XCTAssertEqual(m.tss, 100.0, accuracy: 0.5)

        // Variable power should have NP >= average power
        var variable: [Int] = []
        for i in 0..<600 {
            variable.append((i / 60) % 2 == 0 ? 320 : 140)
        }
        let avg = Double(variable.reduce(0, +)) / Double(variable.count)
        let np = Double(WorkoutEngine.normalizedPower(powerSeries1Hz: variable))
        XCTAssertGreaterThan(np, avg)
    }
}
