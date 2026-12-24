import XCTest
@testable import BayRide

@MainActor
final class RideSessionControllerTests: XCTestCase {
    private func makeRoute(id: String = "test_climb", surface: SurfaceType = .gravel) -> TrailRoute {
        let points = [
            RoutePoint(latitude: 37.8324, longitude: -122.4800, elevationMeters: 50, distanceMeters: 0, gradePercent: 5.0, headingDegrees: 270),
            RoutePoint(latitude: 37.8324, longitude: -122.4850, elevationMeters: 72, distanceMeters: 440, gradePercent: 5.0, headingDegrees: 270),
            RoutePoint(latitude: 37.8324, longitude: -122.4900, elevationMeters: 94, distanceMeters: 880, gradePercent: 5.0, headingDegrees: 270)
        ]
        return TrailRoute(
            id: id,
            name: "Test Cobble Climb",
            region: "Marin",
            subtitle: "0.9 km",
            description: "Unit test route",
            difficulty: .moderate,
            surfaceType: surface,
            elevationSource: "Test",
            totalDistanceMeters: 880,
            totalElevationGainMeters: 44,
            totalElevationLossMeters: 0,
            maxGradePercent: 5.0,
            averageGradePercent: 5.0,
            isCustom: false,
            points: points
        )
    }

    func testStartRideSimModePauseResumeAndFinish() {
        let bt = BluetoothManager()
        let sim = BikeSimulator()
        let controller = RideSessionController(bluetooth: bt, simulator: sim)
        var profile = RiderProfile()
        profile.simulatorPresetId = "garmin_tacx_neo_2t"
        profile.roadFeelEnabled = true
        profile.roadFeelIntensity = 0.8

        let route = makeRoute(surface: .gravel)
        controller.startRide(route: route, workout: nil, profile: profile, useSimulator: true)

        XCTAssertTrue(controller.isActiveRidePresented)
        XCTAssertEqual(controller.controlMode, .sim)
        XCTAssertEqual(controller.lifecycle, .riding)
        XCTAssertTrue(controller.activeSupportsRoadFeel)
        XCTAssertEqual(controller.activeRoadSurfacePattern, .gravel)

        // Toggle SIM -> ERG turns Road Feel off
        controller.toggleControlMode()
        XCTAssertEqual(controller.controlMode, .erg)
        XCTAssertEqual(controller.activeRoadSurfacePattern, .off)
        let beforeErg = controller.manualERGTargetWatts
        controller.adjustERG(deltaWatts: 10)
        XCTAssertEqual(controller.manualERGTargetWatts, beforeErg + 10)

        // Toggle back to SIM restores Road Feel
        controller.toggleControlMode()
        XCTAssertEqual(controller.controlMode, .sim)
        XCTAssertEqual(controller.activeRoadSurfacePattern, .gravel)

        // Pause & resume
        controller.togglePause()
        XCTAssertTrue(controller.isPaused)
        controller.togglePause()
        XCTAssertEqual(controller.lifecycle, .riding)

        // Finish & dismiss
        controller.finishRide()
        guard case .finished(let record) = controller.lifecycle else {
            return XCTFail("Expected finished lifecycle state")
        }
        XCTAssertEqual(record.routeId, route.id)
        XCTAssertTrue(record.usedSimulator)

        controller.dismissRide()
        XCTAssertFalse(controller.isActiveRidePresented)
        XCTAssertNil(controller.activeRoute)
        XCTAssertEqual(controller.activeRoadSurfacePattern, .off)
    }

    func testSeedDemoProgressGhostAndSegment() {
        let bt = BluetoothManager()
        let sim = BikeSimulator()
        let controller = RideSessionController(bluetooth: bt, simulator: sim)
        let route = makeRoute(surface: .pavedSmooth)

        controller.startRide(route: route, workout: nil, profile: RiderProfile(), useSimulator: true)
        controller.seedDemoProgress(fraction: 0.5, powerWatts: 260, cadenceRPM: 88, heartRateBPM: 162)
        XCTAssertEqual(controller.displayedPowerWatts, 260)
        XCTAssertEqual(controller.cadenceRPM, 88)
        XCTAssertEqual(controller.heartRateBPM, 162)
        XCTAssertEqual(controller.distanceMeters, 440, accuracy: 5.0)

        controller.seedDemoGhost("kom")
        XCTAssertNotNil(controller.activeGhost)
        XCTAssertNotNil(controller.activeGhostState)

        controller.seedDemoSegment("active")
        if case .active(let seg, _, _, _, _, _, _) = controller.segmentLivePhase {
            XCTAssertFalse(seg.name.isEmpty)
        } else {
            XCTFail("Expected active segment phase")
        }

        controller.dismissRide()
    }
}
