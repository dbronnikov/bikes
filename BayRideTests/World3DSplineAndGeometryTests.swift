import XCTest
import Metal
import simd
@testable import BayRide

final class World3DSplineAndGeometryTests: XCTestCase {
    private func sampleSwitchbackPack() -> WorldPack {
        // S-curve climbing road with drop-off guardrail on left and hillside on right
        var samples: [WorldCorridorSample] = []
        let count = 25
        for i in 0..<count {
            let d = Double(i) * 30.0
            let x = sin(Double(i) * 0.25) * 40.0
            let y = 80.0 + d * 0.08
            let z = -d * 0.92
            samples.append(WorldCorridorSample(
                distanceMeters: d,
                x: x,
                y: y,
                z: z,
                headingDegrees: 0.0,
                gradePercent: 8.0,
                leftOffsets: [-10, -25, -60, -130, -260, -450],
                leftElevations: [y - 2.0, y - 9.0, y - 24.0, y - 48.0, y - 70.0, 0.0],
                rightOffsets: [10, 25, 60, 130, 260, 450],
                rightElevations: [y + 2.5, y + 10.0, y + 26.0, y + 52.0, y + 84.0, y + 120.0],
                leftLandcover: .coastalScrub,
                rightLandcover: .redwoodForest,
                leftGuardrail: true,
                rightGuardrail: false
            ))
        }
        return WorldPack(
            schemaVersion: 1,
            routeId: "test_climb",
            biome: .coastalHeadlands,
            atmosphere: .goldenCoast,
            originLat: 37.832,
            originLon: -122.480,
            hasOceanWater: true,
            waterLevelMeters: 0.0,
            roadWidthMeters: 7.2,
            hasCenterline: true,
            corridorSamples: samples,
            landmarks: [
                WorldLandmark(
                    id: "ggb",
                    kind: .suspensionBridge,
                    name: "Golden Gate Bridge",
                    x: 150,
                    y: 0,
                    z: 1200,
                    yawDegrees: 10,
                    scale: 1.0,
                    primaryColorHex: "#C0362C"
                )
            ],
            waterBodies: []
        )
    }

    func testSplineContinuityAndOrthonormalBasis() {
        let pack = sampleSwitchbackPack()
        let spline = World3DSpline(pack: pack, resampleStepMeters: 2.5)
        XCTAssertGreaterThan(spline.samples.count, 200)

        var prevPos = spline.pose(atDistance: 0).position
        for step in 1...40 {
            let d = Double(step) * 15.0
            let pose = spline.pose(atDistance: d)
            XCTAssertEqual(simd_length(pose.forward), 1.0, accuracy: 0.001)
            XCTAssertEqual(simd_length(pose.right), 1.0, accuracy: 0.001)
            XCTAssertEqual(simd_length(pose.up), 1.0, accuracy: 0.001)
            // Right is strictly horizontal (y = 0) and orthogonal to forward
            XCTAssertEqual(pose.right.y, 0.0, accuracy: 0.001)
            XCTAssertEqual(simd_dot(pose.right, pose.forward), 0.0, accuracy: 0.002)
            XCTAssertGreaterThan(pose.up.y, 0.85)
            // Smooth forward progression (no wild jumps)
            let delta = simd_length(pose.position - prevPos)
            XCTAssertGreaterThan(delta, 5.0)
            XCTAssertLessThan(delta, 25.0)
            prevPos = pose.position
        }
    }

    func testRoadTerrainShoulderStitchingAndZeroTreeClipping() {
        let pack = sampleSwitchbackPack()
        let spline = World3DSpline(pack: pack, resampleStepMeters: 2.5)
        let scene = World3DGeometryBuilder.buildScene(spline: spline, surfaceType: .pavedSmooth)

        XCTAssertFalse(scene.roadMesh.isEmpty)
        XCTAssertFalse(scene.terrainMesh.isEmpty)
        XCTAssertFalse(scene.staticSceneryMesh.isEmpty)
        XCTAssertFalse(scene.waterMesh.isEmpty)
        XCTAssertFalse(scene.propBatches.isEmpty)
        XCTAssertFalse(scene.cyclistMeshes.bikeFrame.isEmpty)
        XCTAssertFalse(scene.cyclistMeshes.wheel.isEmpty)

        // 1. Verify terrain seamlessly stitches right below the road shoulder (<= 0.35m step, never above crown)
        let roadHalfW = scene.roadHalfWidth
        for d in stride(from: 20.0, to: spline.totalDistanceMeters - 20.0, by: 45.0) {
            let roadY = spline.pose(atDistance: d).position.y
            let leftShoulderY = spline.stitchedTerrainElevation(atDistance: d, lateralOffset: -(roadHalfW + 1.15), roadHalfWidth: roadHalfW)
            let rightShoulderY = spline.stitchedTerrainElevation(atDistance: d, lateralOffset: (roadHalfW + 1.15), roadHalfWidth: roadHalfW)
            XCTAssertLessThanOrEqual(leftShoulderY, roadY, "Left terrain shoulder must not poke above road")
            XCTAssertLessThanOrEqual(rightShoulderY, roadY, "Right terrain shoulder must not poke above road")
            XCTAssertEqual(roadY - leftShoulderY, 0.14, accuracy: 0.05)
            XCTAssertEqual(roadY - rightShoulderY, 0.14, accuracy: 0.05)
        }

        // 2. Verify NO carved terrain vertex within the road corridor ever pokes above the road surface!
        let grid = RoadSpatialGrid(samples: spline.samples)
        for v in scene.terrainMesh.vertices {
            if let near = grid.nearestRoadSample(toX: v.position.x, z: v.position.z, maxLocalRadiusCells: 2),
               near.horizontalDist <= roadHalfW + 4.5 {
                XCTAssertLessThanOrEqual(
                    v.position.y,
                    near.entry.y - 0.10,
                    "Carved terrain vertex poked through road at dist=\(near.horizontalDist)"
                )
            }
        }

        // 3. Verify EVERY tree, shrub, and house sits strictly outside road + shoulder clearance
        // AND is grounded below the exact rendered terrain triangle plane (zero floating props!).
        for batch in scene.propBatches where batch.kind != .milePost {
            for (pos, radius) in zip(batch.placementPositions, batch.placementRadii) {
                let distToRoad = grid.minHorizontalDistance(toX: pos.x, z: pos.z)
                XCTAssertGreaterThanOrEqual(
                    distToRoad,
                    roadHalfW + 4.4 + radius,
                    "Prop \(batch.kind) at \(pos) clipped within road clearance!"
                )
                let exactGroundY = scene.terrainSampler.exactTriangleHeight(x: pos.x, z: pos.z, fallback: pos.y)
                XCTAssertLessThanOrEqual(
                    pos.y,
                    exactGroundY - 0.15,
                    "Prop \(batch.kind) at \(pos) floats above rendered terrain triangle (groundY=\(exactGroundY))!"
                )
            }
        }

        // 4. Verify limbSegment uses pure white vertices so per-limb tintColor renders warm skin & dark bibs accurately
        XCTAssertFalse(scene.cyclistMeshes.limbSegment.vertices.isEmpty)
        for v in scene.cyclistMeshes.limbSegment.vertices {
            XCTAssertEqual(v.color.x, 1.0, accuracy: 0.001)
            XCTAssertEqual(v.color.y, 1.0, accuracy: 0.001)
            XCTAssertEqual(v.color.z, 1.0, accuracy: 0.001)
        }
    }

    func testMetalVertexAndUniformLayoutAndShaderPipelinesCompileCleanly() throws {
        // Verify exact 16-byte SIMD alignment matching World3DShaders.swift
        XCTAssertEqual(MemoryLayout<WorldVertex>.stride, 80)
        XCTAssertEqual(MemoryLayout<WorldInstanceData>.stride, 80)
        XCTAssertEqual(MemoryLayout<WorldFrameUniforms>.stride % 16, 0)
        XCTAssertEqual(MemoryLayout<WorldDrawUniforms>.stride % 16, 0)

        guard let device = MTLCreateSystemDefaultDevice() else { return }
        let library = try World3DShaderSource.makeLibrary(device: device)

        let skyVert = try XCTUnwrap(library.makeFunction(name: "worldSkyVertex"))
        let skyFrag = try XCTUnwrap(library.makeFunction(name: "worldSkyFragment"))
        let staticVert = try XCTUnwrap(library.makeFunction(name: "worldStaticVertex"))
        let instVert = try XCTUnwrap(library.makeFunction(name: "worldInstancedVertex"))
        let meshFrag = try XCTUnwrap(library.makeFunction(name: "worldMeshFragment"))

        let skyDesc = MTLRenderPipelineDescriptor()
        skyDesc.vertexFunction = skyVert
        skyDesc.fragmentFunction = skyFrag
        skyDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
        skyDesc.depthAttachmentPixelFormat = .depth32Float
        _ = try device.makeRenderPipelineState(descriptor: skyDesc)

        let meshDesc = MTLRenderPipelineDescriptor()
        meshDesc.vertexFunction = staticVert
        meshDesc.fragmentFunction = meshFrag
        meshDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
        meshDesc.depthAttachmentPixelFormat = .depth32Float
        _ = try device.makeRenderPipelineState(descriptor: meshDesc)

        let instDesc = MTLRenderPipelineDescriptor()
        instDesc.vertexFunction = instVert
        instDesc.fragmentFunction = meshFrag
        instDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
        instDesc.depthAttachmentPixelFormat = .depth32Float
        _ = try device.makeRenderPipelineState(descriptor: instDesc)
    }

    func testMetalPerspectiveAndLookAtMatricesMatchRightHandedClipSpace() {
        let proj = WorldMath.perspectiveRH(vfovRadians: Float(60.0 * .pi / 180.0), aspect: 16.0 / 9.0, near: 0.5, far: 1000.0)
        let view = WorldMath.lookAtRH(eye: SIMD3(0, 10, 0), target: SIMD3(0, 10, -20), up: SIMD3(0, 1, 0))
        let vp = proj * view

        // Point directly ahead at 20m -> center of screen (x=0, y=0) and Metal depth z in (0, 1)
        let clipAhead = vp * SIMD4<Float>(0, 10, -20, 1)
        let ndcAhead = SIMD3<Float>(clipAhead.x, clipAhead.y, clipAhead.z) / clipAhead.w
        XCTAssertEqual(ndcAhead.x, 0.0, accuracy: 0.001)
        XCTAssertEqual(ndcAhead.y, 0.0, accuracy: 0.001)
        XCTAssertGreaterThan(ndcAhead.z, 0.0)
        XCTAssertLessThan(ndcAhead.z, 1.0)

        // Point to the right (+X) -> ndc.x > 0
        let clipRight = vp * SIMD4<Float>(5, 10, -20, 1)
        XCTAssertGreaterThan(clipRight.x / clipRight.w, 0.1)
    }
}
