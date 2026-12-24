import XCTest
@testable import BayRide

final class RouteEngineTests: XCTestCase {
    private func sampleRoute() -> TrailRoute {
        TrailRoute(
            id: "test_route",
            name: "Test Climb",
            region: "Marin",
            subtitle: "Test",
            description: "Synthetic test route",
            difficulty: .moderate,
            surfaceType: .pavedSmooth,
            elevationSource: "USGS 3DEP 1m LiDAR",
            totalDistanceMeters: 1000,
            totalElevationGainMeters: 50,
            totalElevationLossMeters: 0,
            maxGradePercent: 6,
            averageGradePercent: 5,
            isCustom: false,
            points: [
                RoutePoint(latitude: 37.800, longitude: -122.400, elevationMeters: 10, distanceMeters: 0, gradePercent: 4, headingDegrees: 350),
                RoutePoint(latitude: 37.810, longitude: -122.400, elevationMeters: 60, distanceMeters: 1000, gradePercent: 6, headingDegrees: 10)
            ]
        )
    }

    func testHeadingWrapAroundInterpolation() {
        let midHeading = RouteEngine.interpolateHeading(from: 350, to: 10, fraction: 0.5)
        XCTAssertEqual(midHeading, 0.0, accuracy: 0.001)

        let reverseHeading = RouteEngine.interpolateHeading(from: 10, to: 350, fraction: 0.5)
        XCTAssertEqual(reverseHeading, 0.0, accuracy: 0.001)
    }

    func testRouteInterpolationAndClamping() {
        let route = sampleRoute()
        let start = RouteEngine.position(on: route, atDistance: -50)
        XCTAssertEqual(start.distanceMeters, 0)
        XCTAssertEqual(start.progressFraction, 0)

        let mid = RouteEngine.position(on: route, atDistance: 500)
        XCTAssertEqual(mid.coordinate.latitude, 37.805, accuracy: 0.0001)
        XCTAssertEqual(mid.elevationMeters, 35.0, accuracy: 0.01)
        XCTAssertEqual(mid.gradePercent, 5.0, accuracy: 0.01)
        XCTAssertEqual(mid.headingDegrees, 0.0, accuracy: 0.01)
        XCTAssertEqual(mid.progressFraction, 0.5, accuracy: 0.001)

        let end = RouteEngine.position(on: route, atDistance: 1500)
        XCTAssertEqual(end.distanceMeters, 1000)
        XCTAssertEqual(end.progressFraction, 1.0)
        XCTAssertEqual(end.remainingDistanceMeters, 0)
    }

    func testGPXParserParsesTrackWithAccurateDistanceAndElevation() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1">
          <trk>
            <name>Synthetic Marin Climb</name>
            <trkseg>
              <trkpt lat="37.8270" lon="-122.4900"><ele>100</ele></trkpt>
              <trkpt lat="37.8280" lon="-122.4900"><ele>108</ele></trkpt>
              <trkpt lat="37.8290" lon="-122.4900"><ele>116</ele></trkpt>
              <trkpt lat="37.8300" lon="-122.4900"><ele>124</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
        """
        let route = try GPXParser.parse(data: Data(gpx.utf8))
        XCTAssertEqual(route.name, "Synthetic Marin Climb")
        XCTAssertTrue(route.isCustom)
        XCTAssertEqual(route.points.count, 4)
        XCTAssertGreaterThan(route.totalDistanceMeters, 300)
        XCTAssertLessThan(route.totalDistanceMeters, 360)
        XCTAssertGreaterThan(route.totalElevationGainMeters, 10)
        for pt in route.points {
            XCTAssertGreaterThanOrEqual(pt.gradePercent, -15.0)
            XCTAssertLessThanOrEqual(pt.gradePercent, 20.0)
        }
    }

    func testAllTwentyBundledBayAreaRoutesLoadCleanly() {
        let routes = RouteEngine.loadBundledRoutes(from: Bundle.main)
        XCTAssertEqual(routes.count, 20, "Expected all 20 bundled Bay Area routes")
        for r in routes {
            XCTAssertGreaterThanOrEqual(r.points.count, 50, "\(r.id) should have >= 50 points")
            XCTAssertGreaterThan(r.totalDistanceMeters, 1000, "\(r.id) distance too short")
            XCTAssertGreaterThan(r.totalElevationGainMeters, 20, "\(r.id) gain too low")
            XCTAssertNotNil(r.elevationSource, "\(r.id) should record elevationSource")
            for (idx, p) in r.points.enumerated() {
                XCTAssertTrue((37.0...38.3).contains(p.latitude), "\(r.id) lat out of Bay Area bounds")
                XCTAssertTrue((-123.0...(-121.5)).contains(p.longitude), "\(r.id) lon out of Bay Area bounds")
                XCTAssertTrue((-15.0...20.0).contains(p.gradePercent), "\(r.id) grade out of bounds")
                if idx > 0 {
                    let prev = r.points[idx - 1]
                    XCTAssertGreaterThanOrEqual(p.distanceMeters, prev.distanceMeters, "\(r.id) distance went backwards at \(idx)")
                    let step = RouteEngine.haversineMeters(
                        lat1: prev.latitude, lon1: prev.longitude,
                        lat2: p.latitude, lon2: p.longitude
                    )
                    XCTAssertLessThanOrEqual(step, 35.0, "\(r.id) segment \(idx) spacing \(step)m exceeds 35m road-lock limit")
                    let elevJump = abs(p.elevationMeters - prev.elevationMeters)
                    XCTAssertLessThanOrEqual(elevJump, 20.0, "\(r.id) segment \(idx) elevation jump \(elevJump)m exceeds 20m limit")
                }
            }
        }
    }

    func testUpcomingTurnDetectsHairpinAndStraightSegments() {
        // Synthetic 160° right hairpin around 120m
        let pts: [RoutePoint] = [
            RoutePoint(latitude: 37.8000, longitude: -122.4000, elevationMeters: 10, distanceMeters: 0, gradePercent: 4, headingDegrees: 0),
            RoutePoint(latitude: 37.8005, longitude: -122.4000, elevationMeters: 13, distanceMeters: 55, gradePercent: 5, headingDegrees: 5),
            RoutePoint(latitude: 37.8010, longitude: -122.3998, elevationMeters: 16, distanceMeters: 110, gradePercent: 6, headingDegrees: 80),
            RoutePoint(latitude: 37.8008, longitude: -122.3992, elevationMeters: 19, distanceMeters: 165, gradePercent: 6, headingDegrees: 160),
            RoutePoint(latitude: 37.8002, longitude: -122.3990, elevationMeters: 22, distanceMeters: 220, gradePercent: 5, headingDegrees: 165)
        ]
        let hairpinRoute = TrailRoute(
            id: "hairpin",
            name: "Hairpin",
            region: "Marin",
            subtitle: "Test",
            description: "Test",
            difficulty: .hard,
            surfaceType: .pavedSmooth,
            elevationSource: "LiDAR",
            totalDistanceMeters: 220,
            totalElevationGainMeters: 12,
            totalElevationLossMeters: 0,
            maxGradePercent: 6,
            averageGradePercent: 5,
            isCustom: false,
            points: pts
        )

        let turn = RouteEngine.upcomingTurn(on: hairpinRoute, at: 10, lookaheadMeters: 180)
        XCTAssertNotNil(turn)
        XCTAssertEqual(turn?.direction, .hairpinRight)
        XCTAssertGreaterThan(turn?.deltaHeadingDegrees ?? 0, 115)

        let lookAhead = RouteEngine.lookAheadPoints(on: hairpinRoute, fromDistance: 10, windowMeters: 100, stepMeters: 10)
        XCTAssertEqual(lookAhead.count, 10)
        XCTAssertEqual(lookAhead.first?.distanceAheadMeters ?? 0, 10, accuracy: 0.01)

        // Straight route has no turn
        let straight = sampleRoute()
        XCTAssertNil(RouteEngine.upcomingTurn(on: straight, at: 50, lookaheadMeters: 200))
    }

    func testRiderProfileWorldPreferencesDecodeWithBackwardCompatibility() throws {
        // Legacy profile JSON with old "street" mode migrates seamlessly to .world3D
        let legacyJSON = """
        {
          "riderWeightKg": 72.0,
          "ftpWatts": 265,
          "unitSystem": "metric",
          "preferredCockpitMode": "street"
        }
        """
        let profile = try JSONDecoder().decode(RiderProfile.self, from: Data(legacyJSON.utf8))
        XCTAssertEqual(profile.riderWeightKg, 72.0)
        XCTAssertEqual(profile.ftpWatts, 265)
        XCTAssertEqual(profile.preferredCockpitMode, .world3D)
        XCTAssertEqual(profile.preferredWorldCamera, .roadPOV)
        XCTAssertNil(profile.preferredWorldAtmosphere)
        XCTAssertTrue(profile.showVirtualPacer)
        XCTAssertTrue(profile.showCockpitPiP)
    }
}
