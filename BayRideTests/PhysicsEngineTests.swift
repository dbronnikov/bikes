import XCTest
@testable import BayRide

final class PhysicsEngineTests: XCTestCase {
    func testFlatSteadyStateSpeedAt250W() {
        let speedMPS = PhysicsEngine.steadyStateSpeed(
            powerWatts: 250,
            gradePercent: 0,
            elevationMeters: 0,
            crr: SurfaceType.pavedSmooth.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        let speedKMH = speedMPS * 3.6
        XCTAssertGreaterThan(speedKMH, 34.0)
        XCTAssertLessThan(speedKMH, 40.0)
    }

    func testClimbingSteadyStateSpeedAt8Percent250W() {
        let speedMPS = PhysicsEngine.steadyStateSpeed(
            powerWatts: 250,
            gradePercent: 8.0,
            elevationMeters: 200,
            crr: SurfaceType.pavedSmooth.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        let speedKMH = speedMPS * 3.6
        XCTAssertGreaterThan(speedKMH, 11.0)
        XCTAssertLessThan(speedKMH, 16.0)
    }

    func testDownhillCoastingAcceleratesFromRest() {
        var speed = 0.0
        for _ in 0..<100 { // 10 seconds
            speed = PhysicsEngine.integrateSpeed(
                currentSpeedMPS: speed,
                powerWatts: 0,
                gradePercent: -6.0,
                elevationMeters: 150,
                crr: SurfaceType.pavedSmooth.crr,
                totalMassKg: 83.5,
                cda: 0.32,
                dt: 0.1
            )
        }
        XCTAssertGreaterThan(speed, 4.0)
    }

    func testGravelIsSlowerThanSmoothAsphalt() {
        let paved = PhysicsEngine.steadyStateSpeed(
            powerWatts: 220,
            gradePercent: 0,
            crr: SurfaceType.pavedSmooth.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        let gravel = PhysicsEngine.steadyStateSpeed(
            powerWatts: 220,
            gradePercent: 0,
            crr: SurfaceType.gravel.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        XCTAssertLessThan(gravel, paved)
    }

    func testAltitudeIncreasesSpeedDueToLowerAirDensity() {
        let seaLevel = PhysicsEngine.steadyStateSpeed(
            powerWatts: 280,
            gradePercent: 0,
            elevationMeters: 0,
            crr: SurfaceType.pavedSmooth.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        let diabloAltitude = PhysicsEngine.steadyStateSpeed(
            powerWatts: 280,
            gradePercent: 0,
            elevationMeters: 1173,
            crr: SurfaceType.pavedSmooth.crr,
            totalMassKg: 83.5,
            cda: 0.32
        )
        XCTAssertGreaterThan(diabloAltitude, seaLevel)
    }
}
