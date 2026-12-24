#if os(macOS)
import AppKit
import Metal
import XCTest
@testable import BayRide

final class MacPlatformTests: XCTestCase {
    private func makeSampleRide(routeId: String = "hawk_hill", routeName: String = "Hawk Hill Climb") -> RideRecord {
        let start = Date(timeIntervalSince1970: 1_750_000_000)
        let s1 = TelemetrySample(
            timestamp: start,
            elapsedSeconds: 0,
            latitude: 37.8324,
            longitude: -122.4800,
            elevationMeters: 80.0,
            distanceMeters: 0.0,
            speedMetersPerSecond: 6.5,
            powerWatts: 245,
            cadenceRPM: 88,
            heartRateBPM: 152,
            gradePercent: 6.2,
            commandedTiltPercent: 6.2,
            caloriesAccumulated: 0
        )
        let s2 = TelemetrySample(
            timestamp: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            latitude: 37.8295,
            longitude: -122.4892,
            elevationMeters: 140.0,
            distanceMeters: 65.0,
            speedMetersPerSecond: 7.2,
            powerWatts: 290,
            cadenceRPM: 92,
            heartRateBPM: 164,
            gradePercent: 8.5,
            commandedTiltPercent: 8.5,
            caloriesAccumulated: 3.0
        )
        return RideRecord(
            id: UUID(),
            routeId: routeId,
            routeName: routeName,
            workoutName: nil,
            startDate: start,
            endDate: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            movingSeconds: 10,
            totalDistanceMeters: 65.0,
            totalElevationGainMeters: 60.0,
            totalElevationLossMeters: 0.0,
            averagePowerWatts: 268,
            maxPowerWatts: 290,
            normalizedPowerWatts: 271,
            averageCadenceRPM: 90,
            maxCadenceRPM: 92,
            averageHeartRateBPM: 158,
            maxHeartRateBPM: 164,
            averageSpeedMPS: 6.85,
            maxSpeedMPS: 7.2,
            totalCalories: 3.0,
            intensityFactor: 1.08,
            tss: 0.3,
            samples: [s1, s2],
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: true
        )
    }

    func testBundledBayAreaRoutesLoadInMacBundle() {
        let routes = RouteEngine.loadBundledRoutes(from: Bundle.main)
        XCTAssertGreaterThanOrEqual(routes.count, 20, "Expected at least 20 bundled Bay Area routes in macOS app bundle")
        let ids = Set(routes.map(\.id))
        XCTAssertTrue(ids.contains("hawk_hill"), "Missing hawk_hill route")
        XCTAssertTrue(ids.contains("old_la_honda"), "Missing old_la_honda route")
        XCTAssertTrue(ids.contains("mount_diablo"), "Missing mount_diablo route")
    }

    func testWorld3DPacksLoadAndMetalShadersCompileOnMac() throws {
        let routes = RouteEngine.loadBundledRoutes(from: Bundle.main)
        let hawkHill = try XCTUnwrap(routes.first(where: { $0.id == "hawk_hill" }))

        let pack = WorldPackLoader.loadOrSynthesizePack(for: hawkHill)
        XCTAssertEqual(pack.routeId, "hawk_hill")
        XCTAssertGreaterThanOrEqual(pack.corridorSamples.count, 2)

        if let device = MTLCreateSystemDefaultDevice() {
            let library = try World3DShaderSource.makeLibrary(device: device)
            XCTAssertFalse(library.functionNames.isEmpty, "Compiled Metal library should expose shader functions")
        }
    }

    func testPlatformGradeColorsProduceValidNSColors() throws {
        XCTAssertTrue(PlatformColor.self == NSColor.self, "PlatformColor should alias NSColor on macOS")

        let grades: [Double] = [-5.0, 0.0, 3.5, 6.5, 10.0, 14.0]
        var rgbKeys = Set<String>()

        for grade in grades {
            let color: NSColor = TrailRoute.gradePlatformColor(for: grade)
            let rgb = try XCTUnwrap(color.usingColorSpace(.deviceRGB), "Grade \(grade)% color failed deviceRGB conversion")
            XCTAssertGreaterThanOrEqual(rgb.redComponent, 0.0)
            XCTAssertLessThanOrEqual(rgb.redComponent, 1.0)
            XCTAssertGreaterThanOrEqual(rgb.greenComponent, 0.0)
            XCTAssertLessThanOrEqual(rgb.greenComponent, 1.0)
            XCTAssertGreaterThanOrEqual(rgb.blueComponent, 0.0)
            XCTAssertLessThanOrEqual(rgb.blueComponent, 1.0)
            XCTAssertGreaterThan(rgb.alphaComponent, 0.0)

            let key = String(format: "%.2f-%.2f-%.2f", rgb.redComponent, rgb.greenComponent, rgb.blueComponent)
            rgbKeys.insert(key)
        }

        XCTAssertEqual(rgbKeys.count, grades.count, "Expected distinct NSColor values across all 6 grade buckets")
    }

    @MainActor
    func testIdleSleepGuardReferenceCounting() {
        let sleepGuard = IdleSleepGuard.shared
        while sleepGuard.isActive {
            sleepGuard.release()
        }
        defer {
            while sleepGuard.isActive {
                sleepGuard.release()
            }
        }

        XCTAssertFalse(sleepGuard.isActive)

        sleepGuard.acquire(reason: "BayRideMacTests outer session")
        XCTAssertTrue(sleepGuard.isActive)

        sleepGuard.acquire(reason: "BayRideMacTests nested session")
        XCTAssertTrue(sleepGuard.isActive)

        sleepGuard.release()
        XCTAssertTrue(sleepGuard.isActive, "Guard must remain active until nested acquires are released")

        sleepGuard.release()
        XCTAssertFalse(sleepGuard.isActive)

        // Extra release must stay clamped at 0 without crashing or going negative.
        sleepGuard.release()
        XCTAssertFalse(sleepGuard.isActive)

        // Verify counter did not go negative.
        sleepGuard.acquire(reason: "BayRideMacTests post-underflow check")
        XCTAssertTrue(sleepGuard.isActive)
        sleepGuard.release()
        XCTAssertFalse(sleepGuard.isActive)
    }

    @MainActor
    func testCockpitUIStateTransitions() {
        let ui = CockpitUIState()

        // Initial defaults
        XCTAssertEqual(ui.viewMode, .world3D)
        XCTAssertEqual(ui.mapCameraPreset, .street3D)
        XCTAssertEqual(ui.mapStyle, .hybrid3D)
        XCTAssertFalse(ui.showSimulatorDrawer)
        XCTAssertTrue(ui.showPiP)
        XCTAssertFalse(ui.showEndConfirmation)

        // View mode toggle round-trip
        ui.toggleViewMode()
        XCTAssertEqual(ui.viewMode, .map3D)
        ui.toggleViewMode()
        XCTAssertEqual(ui.viewMode, .world3D)

        // Map camera preset cycle round-trip
        let cameraCount = ChaseCameraPreset.allCases.count
        var seenCameras = Set<ChaseCameraPreset>([ui.mapCameraPreset])
        for _ in 0..<(cameraCount - 1) {
            ui.cycleMapCamera()
            seenCameras.insert(ui.mapCameraPreset)
        }
        XCTAssertEqual(seenCameras.count, cameraCount)
        ui.cycleMapCamera()
        XCTAssertEqual(ui.mapCameraPreset, .street3D)

        // Map style cycle round-trip
        let styleCount = CockpitMapStyle.allCases.count
        var seenStyles = Set<CockpitMapStyle>([ui.mapStyle])
        for _ in 0..<(styleCount - 1) {
            ui.cycleMapStyle()
            seenStyles.insert(ui.mapStyle)
        }
        XCTAssertEqual(seenStyles.count, styleCount)
        ui.cycleMapStyle()
        XCTAssertEqual(ui.mapStyle, .hybrid3D)
    }

    @MainActor
    func testHealthKitGracefullyUnavailableOnMac() async {
        let service = HealthKitService()
        XCTAssertFalse(service.isAvailable)
        XCTAssertFalse(service.isAuthorized)
        XCTAssertFalse(service.statusMessage.isEmpty)

        let ftp = await service.fetchLatestFTP()
        XCTAssertNil(ftp)

        let ride = makeSampleRide()
        do {
            _ = try await service.saveRide(ride, includeRoute: true)
            XCTFail("Expected HealthKitError.unavailable when saving a ride on macOS")
        } catch HealthKitError.unavailable {
            // Expected on macOS
        } catch {
            XCTFail("Expected HealthKitError.unavailable, got \(error)")
        }
    }

    @MainActor
    func testStravaServiceMacInitialization() {
        let service = StravaService()
        XCTAssertFalse(service.statusMessage.isEmpty)
    }

    func testFITCourseAndActivityRoundTripOnMac() throws {
        let routes = RouteEngine.loadBundledRoutes(from: Bundle.main)
        let route = try XCTUnwrap(routes.first(where: { $0.id == "hawk_hill" }))

        // Course .FIT encode -> temp file -> decode round-trip
        let courseData = FITFileEncoder.encodeCourse(route: route)
        XCTAssertGreaterThan(courseData.count, 16)

        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("bayride_mac_test_\(UUID().uuidString).fit")
        defer { try? FileManager.default.removeItem(at: tempURL) }

        try courseData.write(to: tempURL, options: .atomic)
        let decoded = try FITFileDecoder.parseRoute(url: tempURL)

        XCTAssertGreaterThanOrEqual(decoded.points.count, 2)
        let tolerance = max(50.0, route.totalDistanceMeters * 0.05)
        XCTAssertEqual(decoded.totalDistanceMeters, route.totalDistanceMeters, accuracy: tolerance)

        // Activity .FIT encoding sanity check on macOS
        let activityData = FITFileEncoder.encode(ride: makeSampleRide(routeId: route.id, routeName: route.name))
        let bytes = [UInt8](activityData)
        XCTAssertGreaterThan(bytes.count, 16)
        XCTAssertEqual(bytes[0], 14)
        XCTAssertEqual(String(bytes: bytes[8..<12], encoding: .ascii), ".FIT")
    }

    @MainActor
    func testMacCommandActionsAtmosphereOverrideAndMapStyleAndModeToggle() {
        let bt = BluetoothManager()
        let sim = BikeSimulator()
        let ride = RideSessionController(bluetooth: bt, simulator: sim)
        let world = World3DController()
        let ui = CockpitUIState()

        let routes = RouteEngine.loadBundledRoutes(from: Bundle.main)
        if let route = routes.first {
            ride.startRide(route: route, workout: nil, profile: RiderProfile(), useSimulator: true)
        }
        defer { ride.dismissRide() }

        // Cmd+E toggles SIM <-> ERG
        XCTAssertEqual(ride.controlMode, .sim)
        BayRideMacCommandActions.toggleControlMode(rideController: ride)
        XCTAssertEqual(ride.controlMode, .erg)
        BayRideMacCommandActions.toggleControlMode(rideController: ride)
        XCTAssertEqual(ride.controlMode, .sim)

        // Shift+Cmd+E triggers finish confirmation dialog
        XCTAssertFalse(ui.showEndConfirmation)
        BayRideMacCommandActions.requestFinishRide(cockpitUI: ui)
        XCTAssertTrue(ui.showEndConfirmation)

        // Cmd+L cycles World3D atmosphere in .world3D mode
        ui.viewMode = .world3D
        let initialAtm = world.activeAtmosphere
        BayRideMacCommandActions.cycleAtmosphereOrMapStyle(cockpitUI: ui, worldController: world)
        XCTAssertEqual(world.activeAtmosphere, initialAtm.next)

        // Cmd+L cycles Map style in .map3D mode without mutating atmosphere
        let overriddenAtm = world.activeAtmosphere
        ui.viewMode = .map3D
        let initialStyle = ui.mapStyle
        BayRideMacCommandActions.cycleAtmosphereOrMapStyle(cockpitUI: ui, worldController: world)
        XCTAssertEqual(ui.mapStyle, initialStyle.next)
        XCTAssertEqual(world.activeAtmosphere, overriddenAtm)
    }

    @MainActor
    func testPlatformFileExportCopyOverwritesAndReportsMissingSourceError() throws {
        let fm = FileManager.default
        let dir = fm.temporaryDirectory.appendingPathComponent("bayride_export_test_\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: dir) }

        let source = dir.appendingPathComponent("source.fit")
        let dest = dir.appendingPathComponent("dest.fit")
        try Data([1, 2, 3, 4]).write(to: source)
        try Data([9, 9]).write(to: dest)

        try PlatformFileExport.copyFile(from: source, to: dest)
        XCTAssertEqual(try Data(contentsOf: dest), Data([1, 2, 3, 4]))

        let missing = dir.appendingPathComponent("does_not_exist.fit")
        XCTAssertThrowsError(try PlatformFileExport.copyFile(from: missing, to: dest))
    }
}
#endif
