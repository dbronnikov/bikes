import Foundation
import CoreLocation

struct ElevationBin: Sendable, Equatable {
    let distanceMeters: Double
    let elevationMeters: Double
    let gradePercent: Double
    let fraction: Double
}

struct UpcomingClimbSummary: Sendable, Equatable {
    let maxGradePercent: Double
    let distanceToSteepMeters: Double?
}

enum TurnDirection: String, Sendable, Equatable {
    case slightLeft
    case left
    case sharpLeft
    case hairpinLeft
    case slightRight
    case right
    case sharpRight
    case hairpinRight

    var displayLabel: String {
        switch self {
        case .slightLeft: return "Bear Left"
        case .left: return "Turn Left"
        case .sharpLeft: return "Sharp Left"
        case .hairpinLeft: return "Hairpin Left"
        case .slightRight: return "Bear Right"
        case .right: return "Turn Right"
        case .sharpRight: return "Sharp Right"
        case .hairpinRight: return "Hairpin Right"
        }
    }

    var iconName: String {
        switch self {
        case .slightLeft: return "arrow.up.left"
        case .left, .sharpLeft: return "arrow.turn.up.left"
        case .hairpinLeft: return "arrow.uturn.left"
        case .slightRight: return "arrow.up.right"
        case .right, .sharpRight: return "arrow.turn.up.right"
        case .hairpinRight: return "arrow.uturn.right"
        }
    }

    var isLeft: Bool {
        switch self {
        case .slightLeft, .left, .sharpLeft, .hairpinLeft: return true
        default: return false
        }
    }
}

struct UpcomingTurnSummary: Sendable, Equatable {
    let direction: TurnDirection
    let deltaHeadingDegrees: Double
    let distanceMeters: Double
}

struct LookAheadSample: Sendable, Equatable {
    let distanceAheadMeters: Double
    let coordinate: CLLocationCoordinate2D
    let elevationMeters: Double
    let gradePercent: Double
    let headingDegrees: Double

    static func == (lhs: LookAheadSample, rhs: LookAheadSample) -> Bool {
        lhs.distanceAheadMeters == rhs.distanceAheadMeters &&
        lhs.coordinate.latitude == rhs.coordinate.latitude &&
        lhs.coordinate.longitude == rhs.coordinate.longitude &&
        lhs.elevationMeters == rhs.elevationMeters &&
        lhs.gradePercent == rhs.gradePercent &&
        lhs.headingDegrees == rhs.headingDegrees
    }
}

enum RouteEngine {
    static let bundledRouteOrder: [String] = [
        // SF & Marin
        "hawk_hill",
        "twin_peaks",
        "presidio_lands_end",
        "mount_tamalpais",
        "paradise_loop",
        "bofax_alpine_dam",
        "marin_headlands_loop",
        "tennessee_valley",
        // Peninsula
        "old_la_honda",
        "sawyer_camp",
        "kings_mountain",
        "canada_road",
        "tunitas_creek",
        // South Bay
        "page_mill",
        "montebello",
        "mount_hamilton",
        "highway_9_saratoga",
        // East Bay
        "mount_diablo",
        "tunnel_grizzly_peak",
        "redwood_pinehurst"
    ]

    static func loadBundledRoutes(from bundle: Bundle = .main) -> [TrailRoute] {
        var routesById: [String: TrailRoute] = [:]
        let decoder = JSONDecoder()

        for id in bundledRouteOrder {
            if let url = bundle.url(forResource: id, withExtension: "json")
                ?? bundle.url(forResource: id, withExtension: "json", subdirectory: "Routes"),
               let data = try? Data(contentsOf: url),
               let route = try? decoder.decode(TrailRoute.self, from: data) {
                routesById[route.id] = route
            }
        }

        // Preserve curated order first, then append any additional bundled JSON routes
        var ordered: [TrailRoute] = bundledRouteOrder.compactMap { routesById[$0] }
        let extraURLs = (bundle.urls(forResourcesWithExtension: "json", subdirectory: nil) ?? [])
            + (bundle.urls(forResourcesWithExtension: "json", subdirectory: "Routes") ?? [])
        for url in extraURLs {
            guard let data = try? Data(contentsOf: url),
                  let route = try? decoder.decode(TrailRoute.self, from: data),
                  routesById[route.id] == nil else {
                continue
            }
            routesById[route.id] = route
            ordered.append(route)
        }
        return ordered
    }

    static func interpolateHeading(from startDeg: Double, to endDeg: Double, fraction: Double) -> Double {
        let a = normalizeDegrees(startDeg)
        let b = normalizeDegrees(endDeg)
        var delta = b - a
        if delta > 180.0 {
            delta -= 360.0
        } else if delta < -180.0 {
            delta += 360.0
        }
        return normalizeDegrees(a + delta * fraction)
    }

    static func normalizeDegrees(_ deg: Double) -> Double {
        let mod = deg.truncatingRemainder(dividingBy: 360.0)
        return mod < 0 ? mod + 360.0 : mod
    }

    static func position(on route: TrailRoute, atDistance distanceMeters: Double) -> RoutePosition {
        let pts = route.points
        guard !pts.isEmpty else {
            return RoutePosition(
                coordinate: CLLocationCoordinate2D(latitude: 37.8270, longitude: -122.4997),
                elevationMeters: 0,
                gradePercent: 0,
                headingDegrees: 0,
                distanceMeters: 0,
                progressFraction: 0,
                remainingDistanceMeters: 0,
                upcomingMaxGradePercent: 0,
                upcomingSteepDistanceMeters: nil,
                surfaceType: route.surfaceType,
                pointIndex: 0
            )
        }

        let total = max(route.totalDistanceMeters, pts.last?.distanceMeters ?? 0)
        let clamped = max(0, min(distanceMeters, total))

        if pts.count == 1 || clamped <= pts[0].distanceMeters {
            let climb = upcomingClimbSummary(on: route, at: clamped, lookaheadMeters: 450)
            return RoutePosition(
                coordinate: pts[0].coordinate,
                elevationMeters: pts[0].elevationMeters,
                gradePercent: pts[0].gradePercent,
                headingDegrees: pts[0].headingDegrees,
                distanceMeters: clamped,
                progressFraction: 0,
                remainingDistanceMeters: max(0, total - clamped),
                upcomingMaxGradePercent: climb.maxGradePercent,
                upcomingSteepDistanceMeters: climb.distanceToSteepMeters,
                surfaceType: route.surfaceType,
                pointIndex: 0
            )
        }

        if clamped >= pts[pts.count - 1].distanceMeters {
            let last = pts[pts.count - 1]
            return RoutePosition(
                coordinate: last.coordinate,
                elevationMeters: last.elevationMeters,
                gradePercent: last.gradePercent,
                headingDegrees: last.headingDegrees,
                distanceMeters: total,
                progressFraction: 1.0,
                remainingDistanceMeters: 0,
                upcomingMaxGradePercent: last.gradePercent,
                upcomingSteepDistanceMeters: nil,
                surfaceType: route.surfaceType,
                pointIndex: pts.count - 1
            )
        }

        // Binary search for segment [low, low + 1] containing clamped distance
        var low = 0
        var high = pts.count - 1
        while low + 1 < high {
            let mid = (low + high) / 2
            if pts[mid].distanceMeters <= clamped {
                low = mid
            } else {
                high = mid
            }
        }

        let p0 = pts[low]
        let p1 = pts[low + 1]
        let segDist = p1.distanceMeters - p0.distanceMeters
        let frac = segDist > 0.0001 ? max(0, min(1, (clamped - p0.distanceMeters) / segDist)) : 0

        let lat = p0.latitude + frac * (p1.latitude - p0.latitude)
        let lon = p0.longitude + frac * (p1.longitude - p0.longitude)
        let elev = p0.elevationMeters + frac * (p1.elevationMeters - p0.elevationMeters)
        let grade = p0.gradePercent + frac * (p1.gradePercent - p0.gradePercent)
        let heading = interpolateHeading(from: p0.headingDegrees, to: p1.headingDegrees, fraction: frac)
        let progress = total > 0 ? clamped / total : 0
        let climb = upcomingClimbSummary(on: route, at: clamped, lookaheadMeters: 450)

        return RoutePosition(
            coordinate: CLLocationCoordinate2D(latitude: lat, longitude: lon),
            elevationMeters: elev,
            gradePercent: grade,
            headingDegrees: heading,
            distanceMeters: clamped,
            progressFraction: progress,
            remainingDistanceMeters: max(0, total - clamped),
            upcomingMaxGradePercent: climb.maxGradePercent,
            upcomingSteepDistanceMeters: climb.distanceToSteepMeters,
            surfaceType: route.surfaceType,
            pointIndex: low
        )
    }

    static func upcomingClimbSummary(
        on route: TrailRoute,
        at distanceMeters: Double,
        lookaheadMeters: Double = 450
    ) -> UpcomingClimbSummary {
        let pts = route.points
        guard !pts.isEmpty else {
            return UpcomingClimbSummary(maxGradePercent: 0, distanceToSteepMeters: nil)
        }
        let endDist = distanceMeters + lookaheadMeters
        var maxGrade = -100.0
        var distToMax: Double?

        for p in pts {
            if p.distanceMeters < distanceMeters { continue }
            if p.distanceMeters > endDist { break }
            if p.gradePercent > maxGrade {
                maxGrade = p.gradePercent
                distToMax = max(0, p.distanceMeters - distanceMeters)
            }
        }
        if maxGrade == -100.0 {
            return UpcomingClimbSummary(maxGradePercent: pts.last?.gradePercent ?? 0, distanceToSteepMeters: nil)
        }
        return UpcomingClimbSummary(maxGradePercent: maxGrade, distanceToSteepMeters: distToMax)
    }

    /// Samples evenly spaced look-ahead points ahead of `fromDistance` for AR road-guide projection
    /// and ultra-low 3D road-following cameras.
    static func lookAheadPoints(
        on route: TrailRoute,
        fromDistance: Double,
        windowMeters: Double = 140.0,
        stepMeters: Double = 8.0
    ) -> [LookAheadSample] {
        guard route.points.count >= 2, windowMeters > 0, stepMeters > 0 else { return [] }
        let total = max(route.totalDistanceMeters, route.points.last?.distanceMeters ?? 0)
        guard fromDistance < total else { return [] }

        var samples: [LookAheadSample] = []
        var offset = stepMeters
        while offset <= windowMeters {
            let targetDist = fromDistance + offset
            if targetDist > total { break }
            let pos = position(on: route, atDistance: targetDist)
            samples.append(
                LookAheadSample(
                    distanceAheadMeters: offset,
                    coordinate: pos.coordinate,
                    elevationMeters: pos.elevationMeters,
                    gradePercent: pos.gradePercent,
                    headingDegrees: pos.headingDegrees
                )
            )
            offset += stepMeters
        }
        return samples
    }

    /// Detects the next notable bend or hairpin within `lookaheadMeters` using cumulative signed heading change.
    static func upcomingTurn(
        on route: TrailRoute,
        at distanceMeters: Double,
        lookaheadMeters: Double = 200.0,
        minTurnDegrees: Double = 32.0
    ) -> UpcomingTurnSummary? {
        guard route.points.count >= 3 else { return nil }
        let total = max(route.totalDistanceMeters, route.points.last?.distanceMeters ?? 0)
        let clampedStart = max(0, min(distanceMeters, total))
        let baseHeading = position(on: route, atDistance: clampedStart).headingDegrees

        let step = 15.0
        var bestAbsDelta = 0.0
        var bestSignedDelta = 0.0
        var bestDist: Double?
        var prevHeading = baseHeading
        var cumulative = 0.0

        var offset = step
        while offset <= lookaheadMeters {
            let d = clampedStart + offset
            if d >= total { break }
            let h = position(on: route, atDistance: d).headingDegrees
            var stepDelta = normalizeDegrees(h) - normalizeDegrees(prevHeading)
            if stepDelta > 180.0 { stepDelta -= 360.0 }
            if stepDelta < -180.0 { stepDelta += 360.0 }

            // If turning back the opposite direction after already accumulating a clear turn, stop at apex
            if abs(cumulative) >= minTurnDegrees && (cumulative * stepDelta) < -8.0 {
                break
            }
            cumulative += stepDelta
            prevHeading = h

            let absCum = abs(cumulative)
            if absCum > bestAbsDelta {
                bestAbsDelta = absCum
                bestSignedDelta = cumulative
                if bestDist == nil && absCum >= minTurnDegrees * 0.65 {
                    bestDist = offset
                }
            }
            offset += step
        }

        guard bestAbsDelta >= minTurnDegrees else { return nil }
        let distToTurn = bestDist ?? max(15.0, min(lookaheadMeters, offset * 0.6))
        let direction: TurnDirection
        if bestSignedDelta < 0 {
            switch bestAbsDelta {
            case 115...: direction = .hairpinLeft
            case 65..<115: direction = .sharpLeft
            case 42..<65: direction = .left
            default: direction = .slightLeft
            }
        } else {
            switch bestAbsDelta {
            case 115...: direction = .hairpinRight
            case 65..<115: direction = .sharpRight
            case 42..<65: direction = .right
            default: direction = .slightRight
            }
        }

        return UpcomingTurnSummary(
            direction: direction,
            deltaHeadingDegrees: bestSignedDelta,
            distanceMeters: distToTurn
        )
    }

    static func resampleElevationProfile(for route: TrailRoute, bins: Int = 90) -> [ElevationBin] {
        guard route.points.count >= 2, bins >= 2 else { return [] }
        let total = max(route.totalDistanceMeters, route.points.last?.distanceMeters ?? 0)
        guard total > 0 else { return [] }

        var result: [ElevationBin] = []
        result.reserveCapacity(bins)
        for i in 0..<bins {
            let frac = Double(i) / Double(bins - 1)
            let d = frac * total
            let pos = position(on: route, atDistance: d)
            result.append(
                ElevationBin(
                    distanceMeters: d,
                    elevationMeters: pos.elevationMeters,
                    gradePercent: pos.gradePercent,
                    fraction: frac
                )
            )
        }
        return result
    }

    static func haversineMeters(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ) -> Double {
        let r = 6_371_000.0
        let phi1 = lat1 * .pi / 180.0
        let phi2 = lat2 * .pi / 180.0
        let dphi = (lat2 - lat1) * .pi / 180.0
        let dlam = (lon2 - lon1) * .pi / 180.0
        let a = sin(dphi / 2) * sin(dphi / 2) + cos(phi1) * cos(phi2) * sin(dlam / 2) * sin(dlam / 2)
        return 2.0 * r * atan2(sqrt(a), sqrt(max(0, 1.0 - a)))
    }

    static func bearingDegrees(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ) -> Double {
        let phi1 = lat1 * .pi / 180.0
        let phi2 = lat2 * .pi / 180.0
        let dlam = (lon2 - lon1) * .pi / 180.0
        let y = sin(dlam) * cos(phi2)
        let x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dlam)
        return normalizeDegrees(atan2(y, x) * 180.0 / .pi)
    }

    static func gaussianSmooth(distances: [Double], values: [Double], sigmaMeters: Double = 45.0) -> [Double] {
        let n = values.count
        guard n > 2, distances.count == n else { return values }
        let twoSigmaSq = 2.0 * sigmaMeters * sigmaMeters
        let window = sigmaMeters * 3.0
        var out = [Double](repeating: 0, count: n)

        for i in 0..<n {
            let di = distances[i]
            var wSum = 0.0
            var vSum = 0.0

            var j = i
            while j >= 0 && (di - distances[j]) <= window {
                let delta = di - distances[j]
                let w = exp(-(delta * delta) / twoSigmaSq)
                wSum += w
                vSum += w * values[j]
                j -= 1
            }
            j = i + 1
            while j < n && (distances[j] - di) <= window {
                let delta = distances[j] - di
                let w = exp(-(delta * delta) / twoSigmaSq)
                wSum += w
                vSum += w * values[j]
                j += 1
            }
            out[i] = wSum > 0 ? vSum / wSum : values[i]
        }
        return out
    }
}
