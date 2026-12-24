import XCTest
import CoreLocation
@testable import BayRide

final class GhostEngineTests: XCTestCase {
    private func makeTestClimbRoute(lengthMeters: Double = 4000, gradePercent: Double = 7.0) -> TrailRoute {
        let count = 41
        var pts: [RoutePoint] = []
        let step = lengthMeters / Double(count - 1)
        let baseLat = 37.3845
        let baseLon = -122.2591
        for i in 0..<count {
            let d = Double(i) * step
            let elev = 100.0 + d * (gradePercent / 100.0)
            pts.append(RoutePoint(
                latitude: baseLat + Double(i) * 0.0008,
                longitude: baseLon - Double(i) * 0.0005,
                elevationMeters: elev,
                distanceMeters: d,
                gradePercent: gradePercent,
                headingDegrees: 325.0
            ))
        }
        return TrailRoute(
            id: "test_climb",
            name: "Test Climb",
            region: "Peninsula",
            subtitle: "4.0 km • 7%",
            description: "Synthetic climb for testing.",
            difficulty: .hard,
            surfaceType: .pavedSmooth,
            elevationSource: "1m LiDAR",
            totalDistanceMeters: lengthMeters,
            totalElevationGainMeters: lengthMeters * gradePercent / 100.0,
            totalElevationLossMeters: 0,
            maxGradePercent: gradePercent,
            averageGradePercent: gradePercent,
            isCustom: false,
            points: pts
        )
    }

    private func makeSampleRideRecord(route: TrailRoute, totalSeconds: Double = 1000) -> RideRecord {
        let start = Date(timeIntervalSince1970: 1_750_000_000)
        var samples: [TelemetrySample] = []
        let steps = 20
        for i in 0...steps {
            let f = Double(i) / Double(steps)
            let d = route.totalDistanceMeters * f
            let t = totalSeconds * f
            let pos = RouteEngine.position(on: route, atDistance: d)
            samples.append(TelemetrySample(
                timestamp: start.addingTimeInterval(t),
                elapsedSeconds: t,
                latitude: pos.coordinate.latitude,
                longitude: pos.coordinate.longitude,
                elevationMeters: pos.elevationMeters,
                distanceMeters: d,
                speedMetersPerSecond: route.totalDistanceMeters / totalSeconds,
                powerWatts: 250,
                cadenceRPM: 85,
                heartRateBPM: 160,
                gradePercent: pos.gradePercent,
                commandedTiltPercent: pos.gradePercent,
                caloriesAccumulated: 250.0 * t / 1000.0
            ))
        }
        return RideRecord(
            id: UUID(),
            routeId: route.id,
            routeName: route.name,
            workoutName: nil,
            startDate: start,
            endDate: start.addingTimeInterval(totalSeconds),
            elapsedSeconds: totalSeconds,
            movingSeconds: totalSeconds,
            totalDistanceMeters: route.totalDistanceMeters,
            totalElevationGainMeters: route.totalElevationGainMeters,
            totalElevationLossMeters: 0,
            averagePowerWatts: 250,
            maxPowerWatts: 300,
            normalizedPowerWatts: 255,
            averageCadenceRPM: 85,
            maxCadenceRPM: 95,
            averageHeartRateBPM: 160,
            maxHeartRateBPM: 175,
            averageSpeedMPS: route.totalDistanceMeters / totalSeconds,
            maxSpeedMPS: 6.0,
            totalCalories: 250,
            intensityFactor: 1.0,
            tss: 30,
            samples: samples,
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: true
        )
    }

    func testPhysicsTargetTimeSolverHitsExactTarget() {
        let route = makeTestClimbRoute(lengthMeters: 4000, gradePercent: 7.5)
        let profile = RiderProfile(riderWeightKg: 75.0, bikeWeightKg: 8.5, ftpWatts: 260)
        let targetSeconds = 960.0 // 16:00

        let ghost = GhostEngine.fromTargetTime(
            route: route,
            targetSeconds: targetSeconds,
            profile: profile,
            name: "KOM Goal"
        )

        XCTAssertEqual(ghost.source, .physicsTargetTime)
        XCTAssertEqual(ghost.totalElapsedSeconds, targetSeconds, accuracy: 1.0)
        XCTAssertEqual(ghost.totalDistanceMeters, route.totalDistanceMeters, accuracy: 1.0)
        XCTAssertNotNil(ghost.averagePowerWatts)
        XCTAssertGreaterThan(ghost.averagePowerWatts ?? 0, 150)
    }

    func testPhysicsTargetTimeHandlesSegmentSlice() {
        let route = makeTestClimbRoute(lengthMeters: 5000, gradePercent: 6.5)
        let profile = RiderProfile(riderWeightKg: 70.0, bikeWeightKg: 8.0)
        let ghost = GhostEngine.fromTargetTime(
            route: route,
            targetSeconds: 420.0,
            profile: profile,
            startDistanceMeters: 1000,
            endDistanceMeters: 3000,
            segmentId: "seg_mid",
            segmentName: "Mid Climb"
        )

        XCTAssertEqual(ghost.startOffsetMeters, 1000, accuracy: 0.1)
        XCTAssertEqual(ghost.totalDistanceMeters, 2000, accuracy: 1.0)
        XCTAssertEqual(ghost.totalElapsedSeconds, 420.0, accuracy: 1.0)
        XCTAssertEqual(ghost.segmentId, "seg_mid")
    }

    func testPhysicsTargetWkgFasterForHigherWkg() {
        let route = makeTestClimbRoute(lengthMeters: 3500, gradePercent: 7.0)
        let profile = RiderProfile(riderWeightKg: 75.0, bikeWeightKg: 8.5)

        let slow = GhostEngine.fromTargetWkg(route: route, wkg: 2.5, profile: profile)
        let fast = GhostEngine.fromTargetWkg(route: route, wkg: 4.0, profile: profile)

        XCTAssertEqual(slow.source, .physicsTargetWkg)
        XCTAssertGreaterThan(slow.totalElapsedSeconds, fast.totalElapsedSeconds)
        XCTAssertEqual(fast.averagePowerWatts, 300)
    }

    func testLiveEvaluationDeltaAheadAndBehind() {
        let route = makeTestClimbRoute(lengthMeters: 4000, gradePercent: 5.0)
        let ride = makeSampleRideRecord(route: route, totalSeconds: 1000) // constant 4 m/s
        guard let ghost = GhostEngine.fromRideRecord(ride) else {
            return XCTFail("Expected ghost track from ride record")
        }

        // Rider is at 2000m in 450s (ghost takes 500s to reach 2000m) -> rider ahead +50s, +200m
        let ahead = GhostEngine.evaluate(
            ghost: ghost,
            on: route,
            riderDistanceMeters: 2000,
            riderElapsedSeconds: 450
        )
        XCTAssertEqual(ahead.deltaSeconds, 50.0, accuracy: 0.5)
        XCTAssertEqual(ahead.deltaMeters, 200.0, accuracy: 1.0)
        XCTAssertTrue(ahead.isAhead)
        XCTAssertFalse(ahead.isFinished)

        // Rider is at 1600m in 500s (ghost is at 2000m) -> rider behind -100s, -400m
        let behind = GhostEngine.evaluate(
            ghost: ghost,
            on: route,
            riderDistanceMeters: 1600,
            riderElapsedSeconds: 500
        )
        XCTAssertEqual(behind.deltaSeconds, -100.0, accuracy: 0.5)
        XCTAssertEqual(behind.deltaMeters, -400.0, accuracy: 1.0)
        XCTAssertFalse(behind.isAhead)
    }

    func testGhostFileCodecRoundTripForLocalRide() throws {
        let route = makeTestClimbRoute(lengthMeters: 3000, gradePercent: 6.0)
        let ride = makeSampleRideRecord(route: route, totalSeconds: 600)
        guard let ghost = GhostEngine.fromRideRecord(ride, name: "Morning OLH") else {
            return XCTFail("Expected ghost track")
        }

        let data = try GhostFileCodec.encode(ghost)
        let jsonObject = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        XCTAssertEqual(jsonObject?["format"] as? String, "bayride-ghost-v1")
        XCTAssertEqual(jsonObject?["source"] as? String, "localHistory")

        let decoded = try GhostFileCodec.decode(data: data)
        XCTAssertEqual(decoded.source, .importedFile)
        XCTAssertEqual(decoded.name, "Morning OLH")
        XCTAssertEqual(decoded.totalDistanceMeters, ghost.totalDistanceMeters, accuracy: 0.1)
        XCTAssertEqual(decoded.totalElapsedSeconds, ghost.totalElapsedSeconds, accuracy: 0.1)
        XCTAssertEqual(decoded.samples.count, ghost.samples.count)
    }

    func testGhostFileCodecRefusesExportOfStravaAndNonLocalGhosts() {
        let samples = [
            GhostSample(distanceMeters: 0, elapsedSeconds: 0, powerWatts: 250, speedMPS: 5, elevationMeters: 100),
            GhostSample(distanceMeters: 1000, elapsedSeconds: 200, powerWatts: 260, speedMPS: 5, elevationMeters: 150)
        ]

        let stravaGhost = GhostTrack(
            id: "strava-effort-123",
            name: "Strava PR",
            source: .stravaEffort,
            totalDistanceMeters: 1000,
            totalElapsedSeconds: 200,
            averagePowerWatts: 255,
            samples: samples
        )
        XCTAssertThrowsError(try GhostFileCodec.encode(stravaGhost)) { error in
            XCTAssertEqual(error as? GhostCodecError, .exportNotAllowedForSource(.stravaEffort))
        }

        let importedGhost = GhostTrack(
            id: "imp-1",
            name: "Friend Ghost",
            source: .importedFile,
            totalDistanceMeters: 1000,
            totalElapsedSeconds: 200,
            samples: samples
        )
        XCTAssertThrowsError(try GhostFileCodec.encode(importedGhost)) { error in
            XCTAssertEqual(error as? GhostCodecError, .exportNotAllowedForSource(.importedFile))
        }

        let physicsGhost = GhostTrack(
            id: "goal-1",
            name: "KOM Pacer",
            source: .physicsTargetTime,
            totalDistanceMeters: 1000,
            totalElapsedSeconds: 200,
            samples: samples
        )
        XCTAssertThrowsError(try GhostFileCodec.encode(physicsGhost)) { error in
            XCTAssertEqual(error as? GhostCodecError, .exportNotAllowedForSource(.physicsTargetTime))
        }
    }

    func testGhostFileCodecDecodesTimedGPX() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1">
          <trk>
            <name>Hawk Hill GPX</name>
            <trkseg>
              <trkpt lat="37.8270" lon="-122.4997">
                <ele>20.0</ele>
                <time>2026-06-01T10:00:00Z</time>
                <extensions><power>240</power></extensions>
              </trkpt>
              <trkpt lat="37.8280" lon="-122.4997">
                <ele>30.0</ele>
                <time>2026-06-01T10:00:30Z</time>
                <extensions><power>280</power></extensions>
              </trkpt>
              <trkpt lat="37.8290" lon="-122.4997">
                <ele>42.0</ele>
                <time>2026-06-01T10:01:00Z</time>
                <extensions><power>260</power></extensions>
              </trkpt>
            </trkseg>
          </trk>
        </gpx>
        """
        let ghost = try GhostFileCodec.decodeTimedGPX(data: Data(gpx.utf8))
        XCTAssertEqual(ghost.source, .importedFile)
        XCTAssertEqual(ghost.name, "Hawk Hill GPX")
        XCTAssertEqual(ghost.totalElapsedSeconds, 60.0, accuracy: 0.1)
        XCTAssertEqual(ghost.averagePowerWatts, 260)
        XCTAssertGreaterThan(ghost.totalDistanceMeters, 200.0)
        XCTAssertEqual(ghost.samples.count, 3)
    }

    func testGhostFileCodecDecodesTimedFITFromEncoder() throws {
        let route = makeTestClimbRoute(lengthMeters: 2000, gradePercent: 5.0)
        let ride = makeSampleRideRecord(route: route, totalSeconds: 400)
        let fitData = FITFileEncoder.encode(ride: ride)

        let ghost = try GhostFileCodec.decodeTimedFIT(data: fitData, fallbackName: "FIT Climb")
        XCTAssertEqual(ghost.source, .importedFile)
        XCTAssertEqual(ghost.totalElapsedSeconds, 400.0, accuracy: 1.0)
        XCTAssertEqual(ghost.totalDistanceMeters, 2000.0, accuracy: 5.0)
        XCTAssertEqual(ghost.averagePowerWatts, 250)
        XCTAssertEqual(ghost.samples.count, ride.samples.count)
    }

    func testParseStravaTimeString() {
        XCTAssertEqual(GhostEngine.parseStravaTimeString("14:22"), 862)
        XCTAssertEqual(GhostEngine.parseStravaTimeString("1:04:12"), 3852)
        XCTAssertEqual(GhostEngine.parseStravaTimeString("45s"), 45)
        XCTAssertNil(GhostEngine.parseStravaTimeString(nil))
        XCTAssertNil(GhostEngine.parseStravaTimeString(""))
    }

    func testRideRecordBackwardCompatibleDecoding() throws {
        let route = makeTestClimbRoute(lengthMeters: 1000, gradePercent: 5.0)
        var ride = makeSampleRideRecord(route: route, totalSeconds: 200)
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        let data = try encoder.encode(ride)

        // Strip new fields to simulate legacy persisted RideRecord
        var dict = try JSONSerialization.jsonObject(with: data) as! [String: Any]
        dict.removeValue(forKey: "completedSegments")
        dict.removeValue(forKey: "ghostSummary")
        let legacyData = try JSONSerialization.data(withJSONObject: dict)

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let decodedLegacy = try decoder.decode(RideRecord.self, from: legacyData)
        XCTAssertNil(decodedLegacy.completedSegments)
        XCTAssertNil(decodedLegacy.ghostSummary)

        // Verify new fields round-trip cleanly
        ride.completedSegments = [
            CompletedSegmentEffort(
                segmentId: "seg_1",
                stravaSegmentId: 8109834,
                segmentName: "Old La Honda",
                elapsedSeconds: 1020,
                distanceMeters: 5200,
                averagePowerWatts: 285,
                averageSpeedMPS: 5.1,
                prElapsedSeconds: 1050,
                deltaVsPRSeconds: 30
            )
        ]
        ride.ghostSummary = GhostRaceSummary(
            ghostId: "goal-1",
            ghostName: "PR Pacer",
            ghostSource: .physicsTargetTime,
            ghostTotalSeconds: 1050,
            riderTotalSeconds: 1020,
            deltaSeconds: 30,
            didWin: true,
            averageGhostPowerWatts: 275
        )
        let enrichedData = try encoder.encode(ride)
        let decodedEnriched = try decoder.decode(RideRecord.self, from: enrichedData)
        XCTAssertEqual(decodedEnriched.completedSegments?.count, 1)
        XCTAssertEqual(decodedEnriched.completedSegments?.first?.isNewPR, true)
        XCTAssertEqual(decodedEnriched.ghostSummary?.didWin, true)
    }
}
