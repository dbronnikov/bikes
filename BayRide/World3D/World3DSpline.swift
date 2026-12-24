import Foundation
import simd

struct WorldSplinePoint: Sendable {
    let distanceMeters: Double
    let position: SIMD3<Float>
    let forward: SIMD3<Float>
    let horizontalForward: SIMD3<Float>
    let right: SIMD3<Float>
    let up: SIMD3<Float>
    let headingDegrees: Float
    let gradePercent: Float
    let curvatureRadPerMeter: Float
}

struct WorldSplinePose: Sendable {
    let distanceMeters: Double
    let position: SIMD3<Float>
    let forward: SIMD3<Float>
    let horizontalForward: SIMD3<Float>
    let right: SIMD3<Float>
    let up: SIMD3<Float>
    let headingDegrees: Float
    let gradePercent: Float
    let curvatureRadPerMeter: Float

    /// Local-to-world basis matrix where local +X = right, +Y = up, -Z = forward.
    var basisMatrix: simd_float4x4 {
        let negF = -forward
        return simd_float4x4(
            SIMD4<Float>(right.x, right.y, right.z, 0),
            SIMD4<Float>(up.x, up.y, up.z, 0),
            SIMD4<Float>(negF.x, negF.y, negF.z, 0),
            SIMD4<Float>(position.x, position.y, position.z, 1)
        )
    }

    /// Level-banked local-to-world matrix with extra roll around forward axis (for cyclist corner lean).
    func bankedBasisMatrix(rollRadians: Float) -> simd_float4x4 {
        let cosR = cos(rollRadians)
        let sinR = sin(rollRadians)
        let bankedRight = simd_normalize(right * cosR + up * sinR)
        let bankedUp = simd_normalize(up * cosR - right * sinR)
        let negF = -forward
        return simd_float4x4(
            SIMD4<Float>(bankedRight.x, bankedRight.y, bankedRight.z, 0),
            SIMD4<Float>(bankedUp.x, bankedUp.y, bankedUp.z, 0),
            SIMD4<Float>(negF.x, negF.y, negF.z, 0),
            SIMD4<Float>(position.x, position.y, position.z, 1)
        )
    }
}

struct InterpolatedCorridor: Sendable {
    let leftOffsets: [Float]
    let leftElevations: [Float]
    let rightOffsets: [Float]
    let rightElevations: [Float]
    let leftLandcover: WorldLandcover
    let rightLandcover: WorldLandcover
    let leftGuardrail: Bool
    let rightGuardrail: Bool
}

/// Smooth Catmull-Rom 3D spline resampled densely (~2.5m) from a `WorldPack`'s corridor samples,
/// providing O(log N) continuous 60/120fps pose evaluation and exact terrain cross-section sampling.
final class World3DSpline: Sendable {
    let pack: WorldPack
    let samples: [WorldSplinePoint]
    let totalDistanceMeters: Double

    init(pack: WorldPack, resampleStepMeters: Double = 2.5) {
        self.pack = pack
        let raw = pack.corridorSamples
        guard raw.count >= 2 else {
            let p = raw.first
            let pos = SIMD3<Float>(Float(p?.x ?? 0), Float(p?.y ?? 0), Float(p?.z ?? 0))
            let pt = WorldSplinePoint(
                distanceMeters: 0,
                position: pos,
                forward: SIMD3<Float>(0, 0, -1),
                horizontalForward: SIMD3<Float>(0, 0, -1),
                right: SIMD3<Float>(1, 0, 0),
                up: SIMD3<Float>(0, 1, 0),
                headingDegrees: 0,
                gradePercent: 0,
                curvatureRadPerMeter: 0
            )
            self.samples = [pt, pt]
            self.totalDistanceMeters = 0
            return
        }

        let maxDist = max(1.0, raw.last?.distanceMeters ?? 1.0)
        self.totalDistanceMeters = maxDist

        // Build Catmull-Rom resampled positions every ~resampleStepMeters
        let count = max(2, Int(ceil(maxDist / max(1.0, resampleStepMeters))) + 1)
        var rawPositions: [(d: Double, pos: SIMD3<Float>, grade: Float)] = []
        rawPositions.reserveCapacity(count)

        var segIdx = 0
        for i in 0..<count {
            let d = (i == count - 1) ? maxDist : min(maxDist, Double(i) * resampleStepMeters)
            while segIdx + 1 < raw.count - 1 && raw[segIdx + 1].distanceMeters < d {
                segIdx += 1
            }

            let i0 = max(0, segIdx - 1)
            let i1 = segIdx
            let i2 = min(raw.count - 1, segIdx + 1)
            let i3 = min(raw.count - 1, segIdx + 2)

            let d1 = raw[i1].distanceMeters
            let d2 = raw[i2].distanceMeters
            let span = max(0.001, d2 - d1)
            let t = Float(WorldMath.clamp((d - d1) / span, min: 0.0, max: 1.0))

            let p0 = SIMD3<Float>(Float(raw[i0].x), Float(raw[i0].y), Float(raw[i0].z))
            let p1 = SIMD3<Float>(Float(raw[i1].x), Float(raw[i1].y), Float(raw[i1].z))
            let p2 = SIMD3<Float>(Float(raw[i2].x), Float(raw[i2].y), Float(raw[i2].z))
            let p3 = SIMD3<Float>(Float(raw[i3].x), Float(raw[i3].y), Float(raw[i3].z))

            let pos = Self.catmullRom(p0: p0, p1: p1, p2: p2, p3: p3, t: t)
            let grade = Float(raw[i1].gradePercent + Double(t) * (raw[i2].gradePercent - raw[i1].gradePercent))
            rawPositions.append((d, pos, grade))
        }

        // Compute smooth tangents, level right vectors, and signed curvature
        var out: [WorldSplinePoint] = []
        out.reserveCapacity(rawPositions.count)

        var headings: [Float] = []
        headings.reserveCapacity(rawPositions.count)
        var forwards: [SIMD3<Float>] = []
        forwards.reserveCapacity(rawPositions.count)
        var horizForwards: [SIMD3<Float>] = []
        horizForwards.reserveCapacity(rawPositions.count)

        for i in 0..<rawPositions.count {
            let lo = max(0, i - 2)
            let hi = min(rawPositions.count - 1, i + 2)
            var diff = rawPositions[hi].pos - rawPositions[lo].pos
            if simd_length_squared(diff) < 1e-6 {
                diff = SIMD3<Float>(0, 0, -1)
            }
            let fwd = simd_normalize(diff)
            var hDiff = SIMD3<Float>(fwd.x, 0, fwd.z)
            if simd_length_squared(hDiff) < 1e-6 {
                hDiff = SIMD3<Float>(0, 0, -1)
            }
            let hFwd = simd_normalize(hDiff)
            // Compass heading: 0° = -Z (North), 90° = +X (East)
            var deg = atan2(hFwd.x, -hFwd.z) * 180.0 / .pi
            if deg < 0 { deg += 360.0 }

            forwards.append(fwd)
            horizForwards.append(hFwd)
            headings.append(deg)
        }

        let worldUp = SIMD3<Float>(0, 1, 0)
        for i in 0..<rawPositions.count {
            let fwd = forwards[i]
            let hFwd = horizForwards[i]
            var right = simd_cross(hFwd, worldUp)
            if simd_length_squared(right) < 1e-6 {
                right = SIMD3<Float>(1, 0, 0)
            } else {
                right = simd_normalize(right)
            }
            let up = simd_normalize(simd_cross(right, fwd))

            let lo = max(0, i - 3)
            let hi = min(rawPositions.count - 1, i + 3)
            let deltaDeg = WorldMath.shortestAngleDeltaDegrees(from: Double(headings[lo]), to: Double(headings[hi]))
            let deltaDist = max(1.0, rawPositions[hi].d - rawPositions[lo].d)
            let curv = Float((deltaDeg * .pi / 180.0) / deltaDist)

            out.append(WorldSplinePoint(
                distanceMeters: rawPositions[i].d,
                position: rawPositions[i].pos,
                forward: fwd,
                horizontalForward: hFwd,
                right: right,
                up: up,
                headingDegrees: headings[i],
                gradePercent: rawPositions[i].grade,
                curvatureRadPerMeter: curv
            ))
        }
        self.samples = out
    }

    /// Evaluates the smooth 3D pose at any continuous distance along the route in O(log N).
    func pose(atDistance distanceMeters: Double) -> WorldSplinePose {
        guard samples.count >= 2 else {
            let s = samples[0]
            return WorldSplinePose(
                distanceMeters: 0,
                position: s.position,
                forward: s.forward,
                horizontalForward: s.horizontalForward,
                right: s.right,
                up: s.up,
                headingDegrees: s.headingDegrees,
                gradePercent: s.gradePercent,
                curvatureRadPerMeter: s.curvatureRadPerMeter
            )
        }

        let d = WorldMath.clamp(distanceMeters, min: 0.0, max: totalDistanceMeters)
        var low = 0
        var high = samples.count - 1
        while low + 1 < high {
            let mid = (low + high) / 2
            if samples[mid].distanceMeters <= d {
                low = mid
            } else {
                high = mid
            }
        }

        let a = samples[low]
        let b = samples[high]
        let span = max(0.0001, b.distanceMeters - a.distanceMeters)
        let t = Float(WorldMath.clamp((d - a.distanceMeters) / span, min: 0.0, max: 1.0))

        let pos = simd_mix(a.position, b.position, SIMD3<Float>(repeating: t))
        let fwd = simd_normalize(simd_mix(a.forward, b.forward, SIMD3<Float>(repeating: t)))
        var hFwd = SIMD3<Float>(fwd.x, 0, fwd.z)
        if simd_length_squared(hFwd) < 1e-6 {
            hFwd = a.horizontalForward
        } else {
            hFwd = simd_normalize(hFwd)
        }
        let right = simd_normalize(simd_cross(hFwd, SIMD3<Float>(0, 1, 0)))
        let up = simd_normalize(simd_cross(right, fwd))
        let hdg = Float(RouteEngine.interpolateHeading(from: Double(a.headingDegrees), to: Double(b.headingDegrees), fraction: Double(t)))
        let grade = a.gradePercent + t * (b.gradePercent - a.gradePercent)
        let curv = a.curvatureRadPerMeter + t * (b.curvatureRadPerMeter - a.curvatureRadPerMeter)

        return WorldSplinePose(
            distanceMeters: d,
            position: pos,
            forward: fwd,
            horizontalForward: hFwd,
            right: right,
            up: up,
            headingDegrees: hdg,
            gradePercent: grade,
            curvatureRadPerMeter: curv
        )
    }

    /// Interpolates the real DEM corridor cross-section at `distanceMeters`.
    func corridor(atDistance distanceMeters: Double) -> InterpolatedCorridor {
        let raw = pack.corridorSamples
        guard !raw.isEmpty else {
            return InterpolatedCorridor(
                leftOffsets: [-10, -25, -60, -130, -260, -450],
                leftElevations: [0, 0, 0, 0, 0, 0],
                rightOffsets: [10, 25, 60, 130, 260, 450],
                rightElevations: [0, 0, 0, 0, 0, 0],
                leftLandcover: .coastalScrub,
                rightLandcover: .coastalScrub,
                leftGuardrail: false,
                rightGuardrail: false
            )
        }

        let d = WorldMath.clamp(distanceMeters, min: 0.0, max: totalDistanceMeters)
        if raw.count == 1 || d <= raw[0].distanceMeters {
            let s = raw[0]
            return InterpolatedCorridor(
                leftOffsets: s.leftOffsets.map(Float.init),
                leftElevations: s.leftElevations.map(Float.init),
                rightOffsets: s.rightOffsets.map(Float.init),
                rightElevations: s.rightElevations.map(Float.init),
                leftLandcover: s.leftLandcover,
                rightLandcover: s.rightLandcover,
                leftGuardrail: s.leftGuardrail,
                rightGuardrail: s.rightGuardrail
            )
        }

        var low = 0
        var high = raw.count - 1
        while low + 1 < high {
            let mid = (low + high) / 2
            if raw[mid].distanceMeters <= d {
                low = mid
            } else {
                high = mid
            }
        }

        let a = raw[low]
        let b = raw[high]
        let span = max(0.001, b.distanceMeters - a.distanceMeters)
        let t = Float(WorldMath.clamp((d - a.distanceMeters) / span, min: 0.0, max: 1.0))

        let leftCount = min(a.leftOffsets.count, b.leftOffsets.count, a.leftElevations.count, b.leftElevations.count)
        let rightCount = min(a.rightOffsets.count, b.rightOffsets.count, a.rightElevations.count, b.rightElevations.count)

        var lOff = [Float](repeating: 0, count: leftCount)
        var lElev = [Float](repeating: 0, count: leftCount)
        for i in 0..<leftCount {
            lOff[i] = Float(a.leftOffsets[i]) + t * Float(b.leftOffsets[i] - a.leftOffsets[i])
            lElev[i] = Float(a.leftElevations[i]) + t * Float(b.leftElevations[i] - a.leftElevations[i])
        }

        var rOff = [Float](repeating: 0, count: rightCount)
        var rElev = [Float](repeating: 0, count: rightCount)
        for i in 0..<rightCount {
            rOff[i] = Float(a.rightOffsets[i]) + t * Float(b.rightOffsets[i] - a.rightOffsets[i])
            rElev[i] = Float(a.rightElevations[i]) + t * Float(b.rightElevations[i] - a.rightElevations[i])
        }

        return InterpolatedCorridor(
            leftOffsets: lOff,
            leftElevations: lElev,
            rightOffsets: rOff,
            rightElevations: rElev,
            leftLandcover: t < 0.5 ? a.leftLandcover : b.leftLandcover,
            rightLandcover: t < 0.5 ? a.rightLandcover : b.rightLandcover,
            leftGuardrail: a.leftGuardrail || b.leftGuardrail,
            rightGuardrail: a.rightGuardrail || b.rightGuardrail
        )
    }

    /// Evaluates stitched terrain elevation (matching the terrain mesh) at `(distanceMeters, lateralOffset)`.
    /// Negative `lateralOffset` is left of centerline; positive is right.
    func stitchedTerrainElevation(
        atDistance distanceMeters: Double,
        lateralOffset: Float,
        roadHalfWidth: Float
    ) -> Float {
        let p = pose(atDistance: distanceMeters)
        let c = corridor(atDistance: distanceMeters)
        let shoulderOffset = roadHalfWidth + 1.15
        let shoulderY = p.position.y - 0.14
        let absLat = abs(lateralOffset)

        if absLat <= shoulderOffset {
            return shoulderY
        }

        let offsets = lateralOffset < 0 ? c.leftOffsets.map(abs) : c.rightOffsets.map(abs)
        let elevs = lateralOffset < 0 ? c.leftElevations : c.rightElevations
        guard !offsets.isEmpty, offsets.count == elevs.count else {
            return shoulderY
        }

        // First DEM knot blends gently from road shoulder so terrain never steps or pokes above road edge
        let firstOff = max(shoulderOffset + 1.5, offsets[0])
        let firstElev = Self.sanitizedFirstElevation(rawElev: elevs[0], roadY: p.position.y)

        if absLat <= firstOff {
            let t = WorldMath.clamp((absLat - shoulderOffset) / max(0.5, firstOff - shoulderOffset), min: 0, max: 1)
            let smooth = t * t * (3.0 - 2.0 * t)
            return shoulderY + smooth * (firstElev - shoulderY)
        }

        for i in 0..<(offsets.count - 1) {
            let o0 = (i == 0) ? firstOff : offsets[i]
            let o1 = max(o0 + 1.0, offsets[i + 1])
            let e0 = (i == 0) ? firstElev : elevs[i]
            let e1 = elevs[i + 1]
            if absLat <= o1 {
                let t = WorldMath.clamp((absLat - o0) / max(0.5, o1 - o0), min: 0, max: 1)
                return e0 + t * (e1 - e0)
            }
        }

        // Distant horizon skirt past outermost DEM knot
        let lastOff = offsets.last ?? 450
        let lastElev = elevs.last ?? shoulderY
        let extra = absLat - lastOff
        let targetBase: Float = pack.hasOceanWater ? Float(pack.waterLevelMeters) - 8.0 : (lastElev - 45.0)
        let skirtT = WorldMath.clamp(extra / 950.0, min: 0, max: 1)
        return lastElev + skirtT * (targetBase - lastElev)
    }

    static func sanitizedFirstElevation(rawElev: Float, roadY: Float) -> Float {
        // Keep near-shoulder transition natural without abrupt cliff spikes or road-burying bumps
        WorldMath.clamp(rawElev, min: roadY - 6.0, max: roadY + 4.5)
    }

    private static func catmullRom(
        p0: SIMD3<Float>,
        p1: SIMD3<Float>,
        p2: SIMD3<Float>,
        p3: SIMD3<Float>,
        t: Float
    ) -> SIMD3<Float> {
        let t2 = t * t
        let t3 = t2 * t
        let a = 2.0 * p1
        let b = (-p0 + p2) * t
        let c = (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
        let d = (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3
        return 0.5 * (a + b + c + d)
    }
}
