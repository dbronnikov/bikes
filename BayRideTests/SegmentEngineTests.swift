import XCTest
import CoreLocation
@testable import BayRide

final class SegmentEngineTests: XCTestCase {
    private func makeRoute() -> TrailRoute {
        var pts: [RoutePoint] = []
        let count = 51 // 5000m in 100m steps heading due north
        for i in 0..<count {
            let d = Double(i) * 100.0
            let lat = 37.3800 + (d / 111_132.0)
            let lon = -122.2600
            pts.append(RoutePoint(
                latitude: lat,
                longitude: lon,
                elevationMeters: 100.0 + d * 0.06,
                distanceMeters: d,
                gradePercent: 6.0,
                headingDegrees: 0.0
            ))
        }
        return TrailRoute(
            id: "test_route",
            name: "Test Ridge",
            region: "Peninsula",
            subtitle: "5 km • 6%",
            description: "Linear north-bound test climb.",
            difficulty: .hard,
            surfaceType: .pavedSmooth,
            elevationSource: "1m LiDAR",
            totalDistanceMeters: 5000,
            totalElevationGainMeters: 300,
            totalElevationLossMeters: 0,
            maxGradePercent: 6.0,
            averageGradePercent: 6.0,
            isCustom: false,
            points: pts
        )
    }

    func testSegmentTrackerTransitionsApproachActiveCompleteIdle() {
        let route = makeRoute()
        let seg = RouteSegment(
            id: "climb_main",
            routeId: route.id,
            stravaSegmentId: 8109834,
            name: "Main Climb",
            startDistanceMeters: 1000,
            endDistanceMeters: 2000,
            distanceMeters: 1000,
            averageGradePercent: 6.0,
            elevationGainMeters: 60,
            climbCategory: 2,
            startLatitude: route.points[10].latitude,
            startLongitude: route.points[10].longitude,
            endLatitude: route.points[20].latitude,
            endLongitude: route.points[20].longitude,
            verifiedStravaId: true,
            prElapsedSeconds: 220,
            komElapsedSeconds: 180
        )

        let tracker = SegmentTracker()
        tracker.configure(segments: [seg], activeGhost: nil, profile: RiderProfile(), route: route)

        // Far from start -> idle
        let idle = tracker.update(distanceMeters: 500, elapsedSeconds: 100, powerWatts: 200, heartRateBPM: 140, speedMPS: 5.0)
        XCTAssertEqual(idle.phase, .idle)
        XCTAssertNil(idle.newlyCompleted)

        // Within 250m -> approaching
        let approaching = tracker.update(distanceMeters: 820, elapsedSeconds: 164, powerWatts: 210, heartRateBPM: 145, speedMPS: 5.0)
        if case .approaching(let s, let dist) = approaching.phase {
            XCTAssertEqual(s.id, "climb_main")
            XCTAssertEqual(dist, 180, accuracy: 0.1)
        } else {
            XCTFail("Expected .approaching phase, got \(approaching.phase)")
        }

        // Cross start -> active
        let entered = tracker.update(distanceMeters: 1010, elapsedSeconds: 200, powerWatts: 280, heartRateBPM: 162, speedMPS: 5.0)
        if case .active(let s, let elapsed, let remaining, _, _, _, _) = entered.phase {
            XCTAssertEqual(s.id, "climb_main")
            XCTAssertEqual(elapsed, 0, accuracy: 0.1)
            XCTAssertEqual(remaining, 990, accuracy: 0.1)
        } else {
            XCTFail("Expected .active phase, got \(entered.phase)")
        }

        // Mid segment -> active with progress
        let mid = tracker.update(distanceMeters: 1500, elapsedSeconds: 300, powerWatts: 290, heartRateBPM: 168, speedMPS: 5.0)
        if case .active(_, let elapsed, let remaining, let prog, _, _, _) = mid.phase {
            XCTAssertEqual(elapsed, 100, accuracy: 0.1)
            XCTAssertEqual(remaining, 500, accuracy: 0.1)
            XCTAssertEqual(prog, 0.5, accuracy: 0.01)
        } else {
            XCTFail("Expected .active phase, got \(mid.phase)")
        }

        // Cross finish -> completed with effort
        let done = tracker.update(distanceMeters: 2010, elapsedSeconds: 400, powerWatts: 300, heartRateBPM: 172, speedMPS: 5.0)
        guard let effort = done.newlyCompleted else {
            return XCTFail("Expected newly completed effort")
        }
        XCTAssertEqual(effort.segmentId, "climb_main")
        XCTAssertEqual(effort.elapsedSeconds, 200, accuracy: 0.1)
        XCTAssertEqual(effort.deltaVsPRSeconds ?? 0, 20, accuracy: 0.1)
        XCTAssertEqual(effort.deltaVsKOMSeconds ?? 0, -20, accuracy: 0.1)
        XCTAssertTrue(effort.isNewPR)
        if case .completed(let shown) = done.phase {
            XCTAssertEqual(shown.id, effort.id)
        } else {
            XCTFail("Expected .completed phase")
        }

        // Still shown 8s later
        let stillShown = tracker.update(distanceMeters: 2050, elapsedSeconds: 408, powerWatts: 180, heartRateBPM: 160, speedMPS: 5.0)
        if case .completed = stillShown.phase {
            // OK
        } else {
            XCTFail("Expected .completed banner to remain visible within 12s")
        }

        // Cleared back to idle after 12s
        let cleared = tracker.update(distanceMeters: 2100, elapsedSeconds: 413, powerWatts: 180, heartRateBPM: 155, speedMPS: 5.0)
        XCTAssertEqual(cleared.phase, .idle)
    }

    func testPolylineDecodeAndRouteMatching() {
        let route = makeRoute()
        // Pick segment along points 12..32 (1200m to 3200m)
        let start = route.points[12].coordinate
        let end = route.points[32].coordinate
        let onRoutePolyline = (12...32).map { route.points[$0].coordinate }

        let match = SegmentEngine.matchSegment(
            startCoordinate: start,
            endCoordinate: end,
            polyline: onRoutePolyline,
            onto: route
        )
        XCTAssertNotNil(match)
        XCTAssertEqual(match?.startDistanceMeters ?? 0, 1200, accuracy: 20)
        XCTAssertEqual(match?.endDistanceMeters ?? 0, 3200, accuracy: 20)

        // Opposite direction should fail matching
        let reverseMatch = SegmentEngine.matchSegment(
            startCoordinate: end,
            endCoordinate: start,
            polyline: onRoutePolyline.reversed(),
            onto: route
        )
        XCTAssertNil(reverseMatch)

        // Off-route segment should fail matching
        let farStart = CLLocationCoordinate2D(latitude: 37.90, longitude: -122.40)
        let farEnd = CLLocationCoordinate2D(latitude: 37.91, longitude: -122.40)
        XCTAssertNil(SegmentEngine.matchSegment(startCoordinate: farStart, endCoordinate: farEnd, onto: route))

        // Google encoded polyline sanity check (canonical "_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        let decoded = SegmentEngine.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        XCTAssertEqual(decoded.count, 3)
        XCTAssertEqual(decoded[0].latitude, 38.5, accuracy: 0.001)
        XCTAssertEqual(decoded[0].longitude, -120.2, accuracy: 0.001)
        XCTAssertEqual(decoded[2].latitude, 43.252, accuracy: 0.001)
        XCTAssertEqual(decoded[2].longitude, -126.453, accuracy: 0.001)
    }

    func testStravaDeepLinkURLs() {
        XCTAssertEqual(
            SegmentEngine.stravaLeaderboardAppURL(segmentId: 8109834)?.absoluteString,
            "strava://segments/8109834/leaderboard"
        )
        XCTAssertEqual(
            SegmentEngine.stravaLeaderboardWebURL(segmentId: 8109834)?.absoluteString,
            "https://www.strava.com/segments/8109834"
        )
    }

    func testMergeSegmentsDeduplicatesAndEnrichesBundledMetadata() {
        let bundled = [
            RouteSegment(
                id: "olh_local",
                routeId: "old_la_honda",
                stravaSegmentId: 8109834,
                name: "Old La Honda",
                startDistanceMeters: 100,
                endDistanceMeters: 5200,
                distanceMeters: 5100,
                averageGradePercent: 7.5,
                elevationGainMeters: 385,
                climbCategory: 3,
                startLatitude: 37.3845,
                startLongitude: -122.2591,
                endLatitude: 37.3674,
                endLongitude: -122.2886,
                verifiedStravaId: true
            )
        ]
        let matched = [
            RouteSegment(
                id: "strava_8109834",
                routeId: "old_la_honda",
                stravaSegmentId: 8109834,
                name: "Old La Honda (Bridge to Mailboxes)",
                startDistanceMeters: 120,
                endDistanceMeters: 5200,
                distanceMeters: 5080,
                averageGradePercent: 7.6,
                elevationGainMeters: 390,
                climbCategory: 3,
                startLatitude: 37.3845,
                startLongitude: -122.2591,
                endLatitude: 37.3674,
                endLongitude: -122.2886,
                verifiedStravaId: true,
                source: .stravaStarred,
                prElapsedSeconds: 1045,
                effortCount: 9,
                isStarred: true
            )
        ]

        let merged = SegmentEngine.mergeSegments(bundled: bundled, matched: matched)
        XCTAssertEqual(merged.count, 1)
        XCTAssertEqual(merged[0].id, "olh_local")
        XCTAssertEqual(merged[0].prElapsedSeconds, 1045)
        XCTAssertEqual(merged[0].effortCount, 9)
        XCTAssertTrue(merged[0].isStarred)
    }

    func testLoadBundledSegmentsHandlesCatalogGracefully() {
        let segments = SegmentEngine.loadBundledSegments()
        // If catalog is bundled in the test host, validate every entry has sensible geometry.
        for seg in segments {
            XCTAssertFalse(seg.id.isEmpty)
            XCTAssertFalse(seg.routeId.isEmpty)
            XCTAssertGreaterThan(seg.endDistanceMeters, seg.startDistanceMeters)
            XCTAssertGreaterThanOrEqual(seg.startDistanceMeters, 0)
        }
    }
}
