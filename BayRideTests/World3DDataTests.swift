import XCTest
@testable import BayRide

final class World3DDataTests: XCTestCase {
    func testWorldPackSchemaDecodingIgnoresUnknownKeys() throws {
        let json = """
        {
          "schemaVersion": 1,
          "routeId": "hawk_hill",
          "biome": "coastalHeadlands",
          "atmosphere": "goldenCoast",
          "originLat": 37.832419,
          "originLon": -122.479991,
          "hasOceanWater": true,
          "waterLevelMeters": 0.0,
          "roadWidthMeters": 7.2,
          "hasCenterline": true,
          "futureMetadataField": "safe-to-ignore",
          "corridorSamples": [
            {
              "distanceMeters": 30.0,
              "x": 28.0,
              "y": 76.0,
              "z": -10.0,
              "headingDegrees": 70.0,
              "gradePercent": 2.0,
              "leftOffsets": [-10.0, -25.0, -60.0],
              "leftElevations": [74.0, 68.0, 52.0],
              "rightOffsets": [10.0, 25.0, 60.0],
              "rightElevations": [78.0, 86.0, 102.0],
              "leftLandcover": "coastalScrub",
              "rightLandcover": "coastalScrub",
              "leftGuardrail": true,
              "rightGuardrail": false,
              "unknownSampleKey": 123
            },
            {
              "distanceMeters": 0.0,
              "x": 0.0,
              "y": 75.74,
              "z": 0.0,
              "headingDegrees": 68.34,
              "gradePercent": -0.73,
              "leftOffsets": [-10.0, -25.0, -60.0],
              "leftElevations": [74.1, 68.0, 52.3],
              "rightOffsets": [10.0, 25.0, 60.0],
              "rightElevations": [78.4, 86.2, 102.5],
              "leftLandcover": "coastalScrub",
              "rightLandcover": "coastalScrub",
              "leftGuardrail": true,
              "rightGuardrail": false
            }
          ],
          "landmarks": [
            {
              "id": "golden_gate_bridge",
              "kind": "suspensionBridge",
              "name": "Golden Gate Bridge",
              "x": 152.0,
              "y": 0.0,
              "z": 1390.0,
              "yawDegrees": 11.0,
              "scale": 1.0,
              "primaryColorHex": "#C0362C"
            }
          ],
          "waterBodies": [
            {
              "id": "crystal_springs",
              "centerX": 420.0,
              "centerZ": -1800.0,
              "elevationMeters": 86.5,
              "radiusX": 600.0,
              "radiusZ": 2800.0
            }
          ]
        }
        """
        let pack = try JSONDecoder().decode(WorldPack.self, from: Data(json.utf8))
        XCTAssertEqual(pack.schemaVersion, 1)
        XCTAssertEqual(pack.routeId, "hawk_hill")
        XCTAssertEqual(pack.biome, .coastalHeadlands)
        XCTAssertEqual(pack.atmosphere, .goldenCoast)
        XCTAssertEqual(pack.corridorSamples.count, 2)
        // Guarantees ascending distance sort
        XCTAssertEqual(pack.corridorSamples[0].distanceMeters, 0.0, accuracy: 0.01)
        XCTAssertEqual(pack.corridorSamples[1].distanceMeters, 30.0, accuracy: 0.01)
        XCTAssertEqual(pack.landmarks.count, 1)
        XCTAssertEqual(pack.landmarks[0].kind, .suspensionBridge)
        XCTAssertEqual(pack.waterBodies.count, 1)
    }

    func testProceduralFallbackSynthesizesValidPackForCustomGPXRoute() {
        let custom = TrailRoute(
            id: "custom_gpx_climb",
            name: "Custom Santa Cruz Climb",
            region: "Peninsula",
            subtitle: "User GPX",
            description: "Imported GPX climb",
            difficulty: .hard,
            surfaceType: .pavedSmooth,
            elevationSource: "GPX",
            totalDistanceMeters: 1200,
            totalElevationGainMeters: 90,
            totalElevationLossMeters: 0,
            maxGradePercent: 9.5,
            averageGradePercent: 7.5,
            isCustom: true,
            points: (0..<13).map { i in
                let d = Double(i) * 100.0
                return RoutePoint(
                    latitude: 37.380 + d / 111_320.0,
                    longitude: -122.260 + sin(Double(i) * 0.3) * 0.0005,
                    elevationMeters: 120.0 + d * 0.075,
                    distanceMeters: d,
                    gradePercent: 7.5,
                    headingDegrees: 0.0
                )
            }
        )

        let pack = WorldPackLoader.loadOrSynthesizePack(for: custom, bundle: .main)
        XCTAssertEqual(pack.routeId, "custom_gpx_climb")
        XCTAssertEqual(pack.biome, .redwoodCanyon)
        XCTAssertGreaterThanOrEqual(pack.corridorSamples.count, 20)
        XCTAssertTrue(pack.hasCenterline)
        for s in pack.corridorSamples {
            XCTAssertEqual(s.leftOffsets.count, s.leftElevations.count)
            XCTAssertEqual(s.rightOffsets.count, s.rightElevations.count)
            XCTAssertGreaterThanOrEqual(s.leftOffsets.count, 4)
        }
    }

    func testAllTwentyBundledWorldPacksDecodeAndValidateCleanly() {
        let routes = RouteEngine.loadBundledRoutes(from: .main)
        XCTAssertEqual(routes.count, 20)

        var totalLandmarks = 0
        var totalSamples = 0
        for route in routes {
            guard let pack = WorldPackLoader.loadBundledPack(forRouteId: route.id, bundle: .main) else {
                XCTFail("Missing bundled World3D pack \(route.id)_world.json")
                continue
            }
            XCTAssertEqual(pack.schemaVersion, 1, "\(route.id) schemaVersion mismatch")
            XCTAssertEqual(pack.routeId, route.id, "\(route.id) routeId mismatch")
            XCTAssertGreaterThanOrEqual(pack.corridorSamples.count, 25, "\(route.id) too few corridor samples")
            XCTAssertGreaterThan(pack.roadWidthMeters, 3.0, "\(route.id) invalid road width")

            var prevDist = -1.0
            for s in pack.corridorSamples {
                XCTAssertGreaterThanOrEqual(s.distanceMeters, prevDist, "\(route.id) corridorSamples not sorted")
                prevDist = s.distanceMeters
                XCTAssertEqual(s.leftOffsets.count, s.leftElevations.count, "\(route.id) mismatched left corridor")
                XCTAssertEqual(s.rightOffsets.count, s.rightElevations.count, "\(route.id) mismatched right corridor")
                XCTAssertTrue(s.x.isFinite && s.y.isFinite && s.z.isFinite, "\(route.id) non-finite coords")
            }
            totalSamples += pack.corridorSamples.count
            totalLandmarks += pack.landmarks.count
        }
        XCTAssertGreaterThan(totalSamples, 2000)
        XCTAssertGreaterThan(totalLandmarks, 0)
    }

    @MainActor
    func testAtmosphereOverrideSurvivesAsyncWorldSessionBuild() async throws {
        let routes = RouteEngine.loadBundledRoutes(from: .main)
        let hawk = try XCTUnwrap(routes.first { $0.id == "hawk_hill" })
        let controller = World3DController()
        controller.startSession(for: hawk, initialPosition: nil, profile: RiderProfile())
        // Simulate -demoAtmosphere sunsetRidge arriving immediately before async pack build finishes
        controller.setAtmosphereOverride(.sunsetRidge)

        // Wait up to 3s for async WorldPack build to finish
        for _ in 0..<60 {
            if !controller.isBuildingWorld && controller.sceneRevision > 0 { break }
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertFalse(controller.isBuildingWorld)
        XCTAssertGreaterThan(controller.sceneRevision, 0)
        XCTAssertEqual(controller.activeAtmosphere, .sunsetRidge, "Explicit atmosphere override must not be overwritten by async pack default")
        controller.stopSession()
    }
}
