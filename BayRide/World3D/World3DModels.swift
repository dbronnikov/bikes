import Foundation
import simd
import SwiftUI

// MARK: - Cockpit Display & Camera Modes

enum CockpitViewMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case world3D = "world"
    case map3D = "map3d"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .world3D: return "3D World"
        case .map3D: return "3D Map"
        }
    }

    var shortLabel: String {
        switch self {
        case .world3D: return "World"
        case .map3D: return "3D Map"
        }
    }

    var iconName: String {
        switch self {
        case .world3D: return "cube.transparent.fill"
        case .map3D: return "map.fill"
        }
    }

    var toggled: CockpitViewMode {
        self == .world3D ? .map3D : .world3D
    }

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "world"
        switch raw.lowercased() {
        case "map", "map3d":
            self = .map3D
        default:
            // Seamlessly migrates legacy "street" preferences to 3D World
            self = .world3D
        }
    }
}

enum WorldCameraMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case roadPOV = "roadPOV"
    case riderChase = "riderChase"
    case scenicDrone = "drone"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .roadPOV: return "Road POV"
        case .riderChase: return "Rider Chase"
        case .scenicDrone: return "Scenic Drone"
        }
    }

    var shortLabel: String {
        switch self {
        case .roadPOV: return "Road POV"
        case .riderChase: return "Chase"
        case .scenicDrone: return "Drone"
        }
    }

    var iconName: String {
        switch self {
        case .roadPOV: return "road.lanes"
        case .riderChase: return "bicycle"
        case .scenicDrone: return "airplane"
        }
    }

    var next: WorldCameraMode {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }
}

// MARK: - Locked Shared World3D Pack Schema (v1)

enum WorldBiome: String, Codable, CaseIterable, Sendable {
    case coastalHeadlands
    case redwoodCanyon
    case urbanSkyline
    case mountainSummit
    case reservoirTrail

    var displayName: String {
        switch self {
        case .coastalHeadlands: return "Coastal Headlands"
        case .redwoodCanyon: return "Redwood Canyon"
        case .urbanSkyline: return "SF Skyline"
        case .mountainSummit: return "Mountain Summit"
        case .reservoirTrail: return "Reservoir Trail"
        }
    }
}

enum WorldAtmosphere: String, Codable, CaseIterable, Identifiable, Sendable {
    case goldenCoast
    case crispMorning
    case redwoodMist
    case sunsetRidge

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .goldenCoast: return "Golden Coast"
        case .crispMorning: return "Crisp Morning"
        case .redwoodMist: return "Redwood Mist"
        case .sunsetRidge: return "Sunset Ridge"
        }
    }

    var shortLabel: String {
        switch self {
        case .goldenCoast: return "Golden"
        case .crispMorning: return "Morning"
        case .redwoodMist: return "Mist"
        case .sunsetRidge: return "Sunset"
        }
    }

    var iconName: String {
        switch self {
        case .goldenCoast: return "sun.max.fill"
        case .crispMorning: return "sunrise.fill"
        case .redwoodMist: return "cloud.fog.fill"
        case .sunsetRidge: return "sunset.fill"
        }
    }

    var next: WorldAtmosphere {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }

    struct LightingPalette: Sendable {
        let sunDirection: SIMD3<Float>
        let sunColor: SIMD3<Float>
        let skyZenith: SIMD3<Float>
        let skyHorizon: SIMD3<Float>
        let fogColor: SIMD3<Float>
        let ambientSky: SIMD3<Float>
        let ambientGround: SIMD3<Float>
        let waterDeep: SIMD3<Float>
        let waterShallow: SIMD3<Float>
        let fogDensity: Float
        let cloudDensity: Float
        let exposure: Float
    }

    var palette: LightingPalette {
        switch self {
        case .goldenCoast:
            return LightingPalette(
                sunDirection: simd_normalize(SIMD3<Float>(-0.55, 0.44, 0.71)),
                sunColor: SIMD3<Float>(2.40, 1.98, 1.48),
                skyZenith: SIMD3<Float>(0.02, 0.14, 0.52),
                skyHorizon: SIMD3<Float>(0.38, 0.62, 0.88),
                fogColor: SIMD3<Float>(0.42, 0.60, 0.80),
                ambientSky: SIMD3<Float>(0.22, 0.36, 0.60),
                ambientGround: SIMD3<Float>(0.12, 0.10, 0.07),
                waterDeep: SIMD3<Float>(0.008, 0.055, 0.14),
                waterShallow: SIMD3<Float>(0.025, 0.16, 0.25),
                fogDensity: 0.000085,
                cloudDensity: 0.42,
                exposure: 1.06
            )
        case .crispMorning:
            return LightingPalette(
                sunDirection: simd_normalize(SIMD3<Float>(0.62, 0.52, 0.59)),
                sunColor: SIMD3<Float>(2.35, 2.25, 2.08),
                skyZenith: SIMD3<Float>(0.02, 0.18, 0.62),
                skyHorizon: SIMD3<Float>(0.36, 0.62, 0.92),
                fogColor: SIMD3<Float>(0.40, 0.60, 0.84),
                ambientSky: SIMD3<Float>(0.24, 0.40, 0.66),
                ambientGround: SIMD3<Float>(0.10, 0.12, 0.09),
                waterDeep: SIMD3<Float>(0.006, 0.065, 0.18),
                waterShallow: SIMD3<Float>(0.02, 0.19, 0.30),
                fogDensity: 0.000075,
                cloudDensity: 0.32,
                exposure: 1.08
            )
        case .redwoodMist:
            return LightingPalette(
                sunDirection: simd_normalize(SIMD3<Float>(0.34, 0.58, 0.74)),
                sunColor: SIMD3<Float>(1.85, 1.90, 1.72),
                skyZenith: SIMD3<Float>(0.10, 0.24, 0.42),
                skyHorizon: SIMD3<Float>(0.52, 0.66, 0.68),
                fogColor: SIMD3<Float>(0.44, 0.58, 0.60),
                ambientSky: SIMD3<Float>(0.28, 0.40, 0.44),
                ambientGround: SIMD3<Float>(0.07, 0.12, 0.07),
                waterDeep: SIMD3<Float>(0.015, 0.075, 0.12),
                waterShallow: SIMD3<Float>(0.04, 0.14, 0.18),
                fogDensity: 0.00024,
                cloudDensity: 0.56,
                exposure: 1.10
            )
        case .sunsetRidge:
            return LightingPalette(
                sunDirection: simd_normalize(SIMD3<Float>(-0.78, 0.22, 0.58)),
                sunColor: SIMD3<Float>(2.95, 1.32, 0.58),
                skyZenith: SIMD3<Float>(0.05, 0.08, 0.28),
                skyHorizon: SIMD3<Float>(0.86, 0.38, 0.18),
                fogColor: SIMD3<Float>(0.68, 0.36, 0.24),
                ambientSky: SIMD3<Float>(0.28, 0.18, 0.32),
                ambientGround: SIMD3<Float>(0.14, 0.08, 0.05),
                waterDeep: SIMD3<Float>(0.015, 0.03, 0.10),
                waterShallow: SIMD3<Float>(0.10, 0.08, 0.12),
                fogDensity: 0.000115,
                cloudDensity: 0.48,
                exposure: 1.12
            )
        }
    }
}

enum WorldLandcover: String, Codable, CaseIterable, Sendable {
    case water
    case coastalScrub
    case redwoodForest
    case oakWoodland
    case goldenChaparral
    case urbanHillside
    case bayShore

    var shaderCode: Float {
        switch self {
        case .water: return 0
        case .coastalScrub: return 1
        case .redwoodForest: return 2
        case .oakWoodland: return 3
        case .goldenChaparral: return 4
        case .urbanHillside: return 5
        case .bayShore: return 6
        }
    }
}

enum WorldLandmarkKind: String, Codable, CaseIterable, Sendable {
    case suspensionBridge
    case radioTower
    case skylineCluster
    case observatory
    case dam
}

struct WorldCorridorSample: Codable, Sendable, Equatable {
    let distanceMeters: Double
    let x: Double
    let y: Double
    let z: Double
    let headingDegrees: Double
    let gradePercent: Double
    let leftOffsets: [Double]
    let leftElevations: [Double]
    let rightOffsets: [Double]
    let rightElevations: [Double]
    let leftLandcover: WorldLandcover
    let rightLandcover: WorldLandcover
    let leftGuardrail: Bool
    let rightGuardrail: Bool

    enum CodingKeys: String, CodingKey {
        case distanceMeters, x, y, z, headingDegrees, gradePercent
        case leftOffsets, leftElevations, rightOffsets, rightElevations
        case leftLandcover, rightLandcover, leftGuardrail, rightGuardrail
    }

    init(
        distanceMeters: Double,
        x: Double,
        y: Double,
        z: Double,
        headingDegrees: Double,
        gradePercent: Double,
        leftOffsets: [Double],
        leftElevations: [Double],
        rightOffsets: [Double],
        rightElevations: [Double],
        leftLandcover: WorldLandcover,
        rightLandcover: WorldLandcover,
        leftGuardrail: Bool,
        rightGuardrail: Bool
    ) {
        self.distanceMeters = distanceMeters
        self.x = x
        self.y = y
        self.z = z
        self.headingDegrees = headingDegrees
        self.gradePercent = gradePercent
        self.leftOffsets = leftOffsets
        self.leftElevations = leftElevations
        self.rightOffsets = rightOffsets
        self.rightElevations = rightElevations
        self.leftLandcover = leftLandcover
        self.rightLandcover = rightLandcover
        self.leftGuardrail = leftGuardrail
        self.rightGuardrail = rightGuardrail
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        distanceMeters = try c.decode(Double.self, forKey: .distanceMeters)
        x = try c.decode(Double.self, forKey: .x)
        y = try c.decode(Double.self, forKey: .y)
        z = try c.decode(Double.self, forKey: .z)
        headingDegrees = try c.decode(Double.self, forKey: .headingDegrees)
        gradePercent = try c.decodeIfPresent(Double.self, forKey: .gradePercent) ?? 0
        leftOffsets = try c.decodeIfPresent([Double].self, forKey: .leftOffsets) ?? [-10, -25, -60, -130, -260, -450]
        leftElevations = try c.decodeIfPresent([Double].self, forKey: .leftElevations) ?? Array(repeating: y, count: leftOffsets.count)
        rightOffsets = try c.decodeIfPresent([Double].self, forKey: .rightOffsets) ?? [10, 25, 60, 130, 260, 450]
        rightElevations = try c.decodeIfPresent([Double].self, forKey: .rightElevations) ?? Array(repeating: y, count: rightOffsets.count)
        leftLandcover = (try? c.decode(WorldLandcover.self, forKey: .leftLandcover)) ?? .coastalScrub
        rightLandcover = (try? c.decode(WorldLandcover.self, forKey: .rightLandcover)) ?? .coastalScrub
        leftGuardrail = try c.decodeIfPresent(Bool.self, forKey: .leftGuardrail) ?? false
        rightGuardrail = try c.decodeIfPresent(Bool.self, forKey: .rightGuardrail) ?? false
    }
}

struct WorldLandmark: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let kind: WorldLandmarkKind
    let name: String
    let x: Double
    let y: Double
    let z: Double
    let yawDegrees: Double
    let scale: Double
    let primaryColorHex: String

    enum CodingKeys: String, CodingKey {
        case id, kind, name, x, y, z, yawDegrees, scale, primaryColorHex
    }

    init(
        id: String,
        kind: WorldLandmarkKind,
        name: String,
        x: Double,
        y: Double,
        z: Double,
        yawDegrees: Double = 0,
        scale: Double = 1.0,
        primaryColorHex: String = "#C0362C"
    ) {
        self.id = id
        self.kind = kind
        self.name = name
        self.x = x
        self.y = y
        self.z = z
        self.yawDegrees = yawDegrees
        self.scale = scale
        self.primaryColorHex = primaryColorHex
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.decode(WorldLandmarkKind.self, forKey: .kind)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? id
        x = try c.decode(Double.self, forKey: .x)
        y = try c.decode(Double.self, forKey: .y)
        z = try c.decode(Double.self, forKey: .z)
        yawDegrees = try c.decodeIfPresent(Double.self, forKey: .yawDegrees) ?? 0
        scale = try c.decodeIfPresent(Double.self, forKey: .scale) ?? 1.0
        primaryColorHex = try c.decodeIfPresent(String.self, forKey: .primaryColorHex) ?? "#C0362C"
    }
}

struct WorldWaterBody: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let centerX: Double
    let centerZ: Double
    let elevationMeters: Double
    let radiusX: Double
    let radiusZ: Double
}

struct WorldPack: Codable, Sendable, Equatable {
    let schemaVersion: Int
    let routeId: String
    let biome: WorldBiome
    let atmosphere: WorldAtmosphere
    let originLat: Double
    let originLon: Double
    let hasOceanWater: Bool
    let waterLevelMeters: Double
    let roadWidthMeters: Double
    let hasCenterline: Bool
    let corridorSamples: [WorldCorridorSample]
    let landmarks: [WorldLandmark]
    let waterBodies: [WorldWaterBody]

    enum CodingKeys: String, CodingKey {
        case schemaVersion, routeId, biome, atmosphere, originLat, originLon
        case hasOceanWater, waterLevelMeters, roadWidthMeters, hasCenterline
        case corridorSamples, landmarks, waterBodies
    }

    init(
        schemaVersion: Int = 1,
        routeId: String,
        biome: WorldBiome,
        atmosphere: WorldAtmosphere,
        originLat: Double,
        originLon: Double,
        hasOceanWater: Bool,
        waterLevelMeters: Double = 0.0,
        roadWidthMeters: Double = 7.2,
        hasCenterline: Bool = true,
        corridorSamples: [WorldCorridorSample],
        landmarks: [WorldLandmark] = [],
        waterBodies: [WorldWaterBody] = []
    ) {
        self.schemaVersion = schemaVersion
        self.routeId = routeId
        self.biome = biome
        self.atmosphere = atmosphere
        self.originLat = originLat
        self.originLon = originLon
        self.hasOceanWater = hasOceanWater
        self.waterLevelMeters = waterLevelMeters
        self.roadWidthMeters = roadWidthMeters
        self.hasCenterline = hasCenterline
        self.corridorSamples = corridorSamples
        self.landmarks = landmarks
        self.waterBodies = waterBodies
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decodeIfPresent(Int.self, forKey: .schemaVersion) ?? 1
        routeId = try c.decode(String.self, forKey: .routeId)
        biome = (try? c.decode(WorldBiome.self, forKey: .biome)) ?? .coastalHeadlands
        atmosphere = (try? c.decode(WorldAtmosphere.self, forKey: .atmosphere)) ?? .goldenCoast
        originLat = try c.decode(Double.self, forKey: .originLat)
        originLon = try c.decode(Double.self, forKey: .originLon)
        hasOceanWater = try c.decodeIfPresent(Bool.self, forKey: .hasOceanWater) ?? false
        waterLevelMeters = try c.decodeIfPresent(Double.self, forKey: .waterLevelMeters) ?? 0.0
        roadWidthMeters = try c.decodeIfPresent(Double.self, forKey: .roadWidthMeters) ?? 7.2
        hasCenterline = try c.decodeIfPresent(Bool.self, forKey: .hasCenterline) ?? true
        let rawSamples = try c.decodeIfPresent([WorldCorridorSample].self, forKey: .corridorSamples) ?? []
        corridorSamples = rawSamples.sorted { $0.distanceMeters < $1.distanceMeters }
        landmarks = try c.decodeIfPresent([WorldLandmark].self, forKey: .landmarks) ?? []
        waterBodies = try c.decodeIfPresent([WorldWaterBody].self, forKey: .waterBodies) ?? []
    }
}

// MARK: - ENU Coordinate & Math Utilities

enum WorldMath {
    /// Right-handed ENU local coordinates matching the locked BayRide contract:
    /// +X = East, +Y = Up (elevationMeters), -Z = North (+Z = South).
    static func enuPosition(
        latitude: Double,
        longitude: Double,
        elevationMeters: Double,
        originLat: Double,
        originLon: Double
    ) -> SIMD3<Double> {
        let cosLat = cos(originLat * .pi / 180.0)
        let x = (longitude - originLon) * 111_320.0 * cosLat
        let y = elevationMeters
        let z = -(latitude - originLat) * 111_320.0
        return SIMD3<Double>(x, y, z)
    }

    static func shortestAngleDeltaDegrees(from startDeg: Double, to endDeg: Double) -> Double {
        let a = RouteEngine.normalizeDegrees(startDeg)
        let b = RouteEngine.normalizeDegrees(endDeg)
        var delta = b - a
        if delta > 180.0 { delta -= 360.0 }
        if delta < -180.0 { delta += 360.0 }
        return delta
    }

    static func clamp<T: Comparable>(_ value: T, min minVal: T, max maxVal: T) -> T {
        Swift.max(minVal, Swift.min(maxVal, value))
    }

    /// Right-handed Metal perspective projection mapping view-space Z in [-near, -far] -> NDC Z in [0, 1].
    static func perspectiveRH(vfovRadians: Float, aspect: Float, near: Float, far: Float) -> simd_float4x4 {
        let yScale = 1.0 / tan(vfovRadians * 0.5)
        let xScale = yScale / max(0.2, aspect)
        let zScale = far / (near - far)
        let wz = (far * near) / (near - far)
        return simd_float4x4(
            SIMD4<Float>(xScale, 0, 0, 0),
            SIMD4<Float>(0, yScale, 0, 0),
            SIMD4<Float>(0, 0, zScale, -1),
            SIMD4<Float>(0, 0, wz, 0)
        )
    }

    /// Right-handed lookAt view matrix (+X right, +Y up, looking down -Z).
    static func lookAtRH(eye: SIMD3<Float>, target: SIMD3<Float>, up: SIMD3<Float>) -> simd_float4x4 {
        let f = simd_normalize(target - eye)
        let r = simd_normalize(simd_cross(f, up))
        let u = simd_cross(r, f)
        return simd_float4x4(
            SIMD4<Float>(r.x, u.x, -f.x, 0),
            SIMD4<Float>(r.y, u.y, -f.y, 0),
            SIMD4<Float>(r.z, u.z, -f.z, 0),
            SIMD4<Float>(-simd_dot(r, eye), -simd_dot(u, eye), simd_dot(f, eye), 1)
        )
    }

    static func translation(_ t: SIMD3<Float>) -> simd_float4x4 {
        var m = matrix_identity_float4x4
        m.columns.3 = SIMD4<Float>(t.x, t.y, t.z, 1)
        return m
    }

    static func scale(_ s: SIMD3<Float>) -> simd_float4x4 {
        simd_float4x4(
            SIMD4<Float>(s.x, 0, 0, 0),
            SIMD4<Float>(0, s.y, 0, 0),
            SIMD4<Float>(0, 0, s.z, 0),
            SIMD4<Float>(0, 0, 0, 1)
        )
    }

    static func rotationY(_ radians: Float) -> simd_float4x4 {
        let c = cos(radians)
        let s = sin(radians)
        return simd_float4x4(
            SIMD4<Float>(c, 0, -s, 0),
            SIMD4<Float>(0, 1, 0, 0),
            SIMD4<Float>(s, 0, c, 0),
            SIMD4<Float>(0, 0, 0, 1)
        )
    }

    static func rotationX(_ radians: Float) -> simd_float4x4 {
        let c = cos(radians)
        let s = sin(radians)
        return simd_float4x4(
            SIMD4<Float>(1, 0, 0, 0),
            SIMD4<Float>(0, c, s, 0),
            SIMD4<Float>(0, -s, c, 0),
            SIMD4<Float>(0, 0, 0, 1)
        )
    }

    static func rotationZ(_ radians: Float) -> simd_float4x4 {
        let c = cos(radians)
        let s = sin(radians)
        return simd_float4x4(
            SIMD4<Float>(c, s, 0, 0),
            SIMD4<Float>(-s, c, 0, 0),
            SIMD4<Float>(0, 0, 1, 0),
            SIMD4<Float>(0, 0, 0, 1)
        )
    }

    static func colorFromHex(_ hex: String) -> SIMD3<Float> {
        let cleaned = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var rgb: UInt64 = 0
        guard Scanner(string: cleaned).scanHexInt64(&rgb), cleaned.count == 6 else {
            return SIMD3<Float>(0.75, 0.21, 0.17)
        }
        let r = Float((rgb >> 16) & 0xFF) / 255.0
        let g = Float((rgb >> 8) & 0xFF) / 255.0
        let b = Float(rgb & 0xFF) / 255.0
        return SIMD3<Float>(r, g, b)
    }
}

// MARK: - World Pack Loader & Custom GPX Fallback Synthesizer

enum WorldPackLoader {
    static func loadBundledPack(forRouteId routeId: String, bundle: Bundle = .main) -> WorldPack? {
        let name = "\(routeId)_world"
        let url = bundle.url(forResource: name, withExtension: "json")
            ?? bundle.url(forResource: name, withExtension: "json", subdirectory: "World3D")
            ?? bundle.url(forResource: name, withExtension: "json", subdirectory: "Resources/World3D")
        guard let url, let data = try? Data(contentsOf: url) else {
            return nil
        }
        return try? JSONDecoder().decode(WorldPack.self, from: data)
    }

    static func loadOrSynthesizePack(for route: TrailRoute, bundle: Bundle = .main) -> WorldPack {
        if let bundled = loadBundledPack(forRouteId: route.id, bundle: bundle),
           bundled.corridorSamples.count >= 2 {
            return bundled
        }
        return synthesizeProceduralPack(for: route)
    }

    /// Synthesizes a complete, smooth 3D terrain corridor pack for any custom user-imported GPX/FIT route.
    static func synthesizeProceduralPack(for route: TrailRoute) -> WorldPack {
        let originLat = route.points.first?.latitude ?? 37.8270
        let originLon = route.points.first?.longitude ?? -122.4997

        let biome: WorldBiome
        let atmosphere: WorldAtmosphere
        let landcover: WorldLandcover
        if route.surfaceType == .gravel || route.surfaceType == .dirt {
            biome = .reservoirTrail
            atmosphere = .crispMorning
            landcover = .oakWoodland
        } else if route.maxElevationMeters > 700 {
            biome = .mountainSummit
            atmosphere = .goldenCoast
            landcover = .goldenChaparral
        } else if route.region.localizedCaseInsensitiveContains("peninsula") || route.region.localizedCaseInsensitiveContains("woodside") {
            biome = .redwoodCanyon
            atmosphere = .redwoodMist
            landcover = .redwoodForest
        } else {
            biome = .coastalHeadlands
            atmosphere = .goldenCoast
            landcover = .coastalScrub
        }

        let leftOffsets = [-10.0, -25.0, -60.0, -130.0, -260.0, -450.0]
        let rightOffsets = [10.0, 25.0, 60.0, 130.0, 260.0, 450.0]
        let hasOcean = route.minElevationMeters < 85.0

        let totalDist = max(100.0, route.totalDistanceMeters)
        let sampleCount = max(2, min(420, Int((totalDist / 30.0).rounded()) + 1))

        var samples: [WorldCorridorSample] = []
        samples.reserveCapacity(sampleCount)

        for i in 0..<sampleCount {
            let d = (Double(i) / Double(max(1, sampleCount - 1))) * totalDist
            let pos = RouteEngine.position(on: route, atDistance: d)
            let enu = WorldMath.enuPosition(
                latitude: pos.coordinate.latitude,
                longitude: pos.coordinate.longitude,
                elevationMeters: pos.elevationMeters,
                originLat: originLat,
                originLon: originLon
            )

            // Smooth natural side-hill cross-section: gentle upslope on right, rolling canyon/valley drop on left
            let wave = sin(d * 0.0045) * 0.4 + cos(d * 0.0019) * 0.6
            let leftElevs = leftOffsets.map { off -> Double in
                let a = abs(off)
                let drop = a * (0.14 + 0.08 * max(0, wave))
                let raw = pos.elevationMeters - drop + sin(d * 0.011 + a * 0.02) * min(12.0, a * 0.06)
                return max(hasOcean ? -2.0 : 0.0, raw)
            }
            let rightElevs = rightOffsets.map { off -> Double in
                let rise = off * (0.16 + 0.07 * max(0, -wave))
                return pos.elevationMeters + rise + cos(d * 0.009 + off * 0.018) * min(14.0, off * 0.07)
            }

            let leftDrop = pos.elevationMeters - (leftElevs.count > 1 ? leftElevs[1] : pos.elevationMeters)
            let isPaved = (route.surfaceType == .pavedSmooth || route.surfaceType == .pavedRough)
            samples.append(WorldCorridorSample(
                distanceMeters: d,
                x: enu.x,
                y: enu.y,
                z: enu.z,
                headingDegrees: pos.headingDegrees,
                gradePercent: pos.gradePercent,
                leftOffsets: leftOffsets,
                leftElevations: leftElevs,
                rightOffsets: rightOffsets,
                rightElevations: rightElevs,
                leftLandcover: landcover,
                rightLandcover: landcover,
                leftGuardrail: isPaved && leftDrop > 5.0,
                rightGuardrail: false
            ))
        }

        let roadWidth = (route.surfaceType == .gravel || route.surfaceType == .dirt) ? 4.8 : 7.2
        return WorldPack(
            schemaVersion: 1,
            routeId: route.id,
            biome: biome,
            atmosphere: atmosphere,
            originLat: originLat,
            originLon: originLon,
            hasOceanWater: hasOcean,
            waterLevelMeters: 0.0,
            roadWidthMeters: roadWidth,
            hasCenterline: route.surfaceType == .pavedSmooth || route.surfaceType == .pavedRough,
            corridorSamples: samples,
            landmarks: [],
            waterBodies: []
        )
    }
}
