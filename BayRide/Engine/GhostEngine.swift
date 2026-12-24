import Foundation
import CoreLocation

enum GhostEngine {
    // MARK: - Constructors

    /// Builds a ghost track from a locally recorded BayRide RideRecord.
    static func fromRideRecord(
        _ ride: RideRecord,
        name: String? = nil,
        segmentId: String? = nil,
        segmentName: String? = nil
    ) -> GhostTrack? {
        guard ride.samples.count >= 2 else { return nil }
        let sorted = ride.samples.sorted { $0.elapsedSeconds < $1.elapsedSeconds }
        var samples: [GhostSample] = []
        samples.reserveCapacity(sorted.count)

        var lastDist = -1.0
        var lastTime = -1.0
        for s in sorted {
            let d = max(lastDist < 0 ? 0 : lastDist, s.distanceMeters)
            let t = max(lastTime < 0 ? 0 : lastTime, s.elapsedSeconds)
            if t == lastTime && d == lastDist { continue }
            samples.append(GhostSample(
                distanceMeters: d,
                elapsedSeconds: t,
                powerWatts: s.powerWatts,
                speedMPS: max(0, s.speedMetersPerSecond),
                elevationMeters: s.elevationMeters
            ))
            lastDist = d
            lastTime = t
        }
        guard samples.count >= 2, let last = samples.last, last.elapsedSeconds > 0 else { return nil }

        let avgPwr = ride.averagePowerWatts > 0 ? ride.averagePowerWatts : nil
        return GhostTrack(
            id: "local-\(ride.id.uuidString)",
            name: name ?? "Local Ride (\(RideRecord.formatDuration(last.elapsedSeconds)))",
            source: .localHistory,
            routeId: ride.routeId,
            routeName: ride.routeName,
            segmentId: segmentId,
            segmentName: segmentName,
            createdAt: ride.startDate,
            totalDistanceMeters: max(ride.totalDistanceMeters, last.distanceMeters),
            totalElapsedSeconds: last.elapsedSeconds,
            averagePowerWatts: avgPwr,
            samples: samples,
            startOffsetMeters: 0.0
        )
    }

    /// Finds the fastest locally recorded RideRecord for a given route and builds its ghost track.
    static func bestLocalGhost(for route: TrailRoute, from rides: [RideRecord]) -> GhostTrack? {
        let minDistance = route.totalDistanceMeters * 0.90
        let candidates = rides.filter {
            $0.routeId == route.id &&
            $0.totalDistanceMeters >= minDistance &&
            $0.samples.count >= 2 &&
            $0.elapsedSeconds > 0
        }
        guard let fastest = candidates.min(by: { $0.elapsedSeconds < $1.elapsedSeconds }) else {
            return nil
        }
        return fromRideRecord(
            fastest,
            name: "Local Best (\(RideRecord.formatDuration(fastest.elapsedSeconds)))"
        )
    }

    /// Builds a ghost track from Strava segment effort streams (distance vs time).
    static func fromSegmentEffort(
        effortId: Int64,
        segmentId: String? = nil,
        segmentName: String? = nil,
        distances: [Double],
        times: [Double],
        watts: [Int]? = nil,
        altitudes: [Double]? = nil,
        velocities: [Double]? = nil,
        startOffsetMeters: Double = 0.0,
        name: String? = nil
    ) -> GhostTrack? {
        let count = min(distances.count, times.count)
        guard count >= 2 else { return nil }

        let baseDist = distances[0]
        let baseTime = times[0]
        var samples: [GhostSample] = []
        samples.reserveCapacity(count)

        var lastDist = -1.0
        var lastTime = -1.0
        var wattSum = 0
        var wattCount = 0

        for i in 0..<count {
            let d = max(0, distances[i] - baseDist)
            let t = max(0, times[i] - baseTime)
            if i > 0 && d <= lastDist && t <= lastTime { continue }
            let clampedD = max(lastDist < 0 ? 0 : lastDist, d)
            let clampedT = max(lastTime < 0 ? 0 : lastTime, t)

            let speed: Double
            if let v = velocities, i < v.count, v[i] >= 0 {
                speed = v[i]
            } else if let prev = samples.last, clampedT > prev.elapsedSeconds {
                speed = max(0, (clampedD - prev.distanceMeters) / (clampedT - prev.elapsedSeconds))
            } else {
                speed = 0
            }

            let w: Int? = (watts != nil && i < watts!.count) ? watts![i] : nil
            if let w, w >= 0 {
                wattSum += w
                wattCount += 1
            }

            let elev = (altitudes != nil && i < altitudes!.count) ? altitudes![i] : 0.0
            samples.append(GhostSample(
                distanceMeters: clampedD,
                elapsedSeconds: clampedT,
                powerWatts: w,
                speedMPS: speed,
                elevationMeters: elev
            ))
            lastDist = clampedD
            lastTime = clampedT
        }

        guard samples.count >= 2, let last = samples.last, last.elapsedSeconds > 0 else { return nil }
        let avgWatts = wattCount > 0 ? Int((Double(wattSum) / Double(wattCount)).rounded()) : nil

        return GhostTrack(
            id: "strava-effort-\(effortId)",
            name: name ?? (segmentName.map { "\($0) Effort" } ?? "Strava Effort"),
            source: .stravaEffort,
            routeId: nil,
            routeName: nil,
            segmentId: segmentId,
            segmentName: segmentName,
            createdAt: Date(),
            totalDistanceMeters: last.distanceMeters,
            totalElapsedSeconds: last.elapsedSeconds,
            averagePowerWatts: avgWatts,
            samples: samples,
            startOffsetMeters: startOffsetMeters
        )
    }

    /// Generates a physics-derived ghost pacing at constant W/kg over the route or segment grade profile.
    static func fromTargetWkg(
        route: TrailRoute,
        wkg: Double,
        profile: RiderProfile,
        startDistanceMeters: Double = 0.0,
        endDistanceMeters: Double? = nil,
        name: String? = nil,
        segmentId: String? = nil,
        segmentName: String? = nil,
        stepMeters: Double = 25.0
    ) -> GhostTrack {
        let clampedWkg = max(0.5, min(10.0, wkg))
        let powerWatts = clampedWkg * max(35.0, profile.riderWeightKg)
        let routeTotal = max(route.totalDistanceMeters, route.points.last?.distanceMeters ?? 0)
        let startD = max(0, min(startDistanceMeters, routeTotal))
        let endD = max(startD + 1.0, min(endDistanceMeters ?? routeTotal, routeTotal))

        let samples = simulateConstantPower(
            route: route,
            powerWatts: powerWatts,
            profile: profile,
            startDistanceMeters: startD,
            endDistanceMeters: endD,
            stepMeters: stepMeters
        )

        let totalDist = samples.last?.distanceMeters ?? (endD - startD)
        let totalTime = samples.last?.elapsedSeconds ?? 1.0
        let label = name ?? String(format: "%.1f W/kg Pacer", clampedWkg)

        return GhostTrack(
            id: "wkg-\(route.id)-\(Int((clampedWkg * 10).rounded()))-\(Int(startD))",
            name: label,
            source: .physicsTargetWkg,
            routeId: route.id,
            routeName: route.name,
            segmentId: segmentId,
            segmentName: segmentName,
            createdAt: Date(),
            totalDistanceMeters: totalDist,
            totalElapsedSeconds: totalTime,
            averagePowerWatts: Int(powerWatts.rounded()),
            samples: samples,
            startOffsetMeters: startD
        )
    }

    /// Binary-searches constant rider power over the LiDAR grade profile so the ghost finishes
    /// in the exact `targetSeconds` (powers KOM/QOM pacers and custom goal times).
    static func fromTargetTime(
        route: TrailRoute,
        targetSeconds: Double,
        profile: RiderProfile,
        startDistanceMeters: Double = 0.0,
        endDistanceMeters: Double? = nil,
        name: String? = nil,
        segmentId: String? = nil,
        segmentName: String? = nil,
        stepMeters: Double = 25.0
    ) -> GhostTrack {
        let clampedTarget = max(5.0, targetSeconds)
        let routeTotal = max(route.totalDistanceMeters, route.points.last?.distanceMeters ?? 0)
        let startD = max(0, min(startDistanceMeters, routeTotal))
        let endD = max(startD + 1.0, min(endDistanceMeters ?? routeTotal, routeTotal))

        var loPower = 15.0
        var hiPower = 2500.0
        let coastTime = simulateDuration(
            route: route,
            powerWatts: loPower,
            profile: profile,
            startDistanceMeters: startD,
            endDistanceMeters: endD,
            stepMeters: stepMeters
        )
        let maxTime = simulateDuration(
            route: route,
            powerWatts: hiPower,
            profile: profile,
            startDistanceMeters: startD,
            endDistanceMeters: endD,
            stepMeters: stepMeters
        )

        let solvedPower: Double
        var samples: [GhostSample]

        if clampedTarget >= coastTime {
            // Very slow target (or steep downhill): scale sample times proportionally from low-power coast.
            solvedPower = loPower
            let base = simulateConstantPower(
                route: route,
                powerWatts: loPower,
                profile: profile,
                startDistanceMeters: startD,
                endDistanceMeters: endD,
                stepMeters: stepMeters
            )
            let baseEnd = max(0.01, base.last?.elapsedSeconds ?? clampedTarget)
            let factor = clampedTarget / baseEnd
            samples = base.map {
                GhostSample(
                    distanceMeters: $0.distanceMeters,
                    elapsedSeconds: $0.elapsedSeconds * factor,
                    powerWatts: Int(loPower.rounded()),
                    speedMPS: $0.speedMPS / factor,
                    elevationMeters: $0.elevationMeters
                )
            }
        } else if clampedTarget <= maxTime {
            // Extremely fast target beyond 2500W: scale sample times proportionally to hit exact target.
            solvedPower = hiPower
            let base = simulateConstantPower(
                route: route,
                powerWatts: hiPower,
                profile: profile,
                startDistanceMeters: startD,
                endDistanceMeters: endD,
                stepMeters: stepMeters
            )
            let baseEnd = max(0.01, base.last?.elapsedSeconds ?? clampedTarget)
            let factor = clampedTarget / baseEnd
            samples = base.map {
                GhostSample(
                    distanceMeters: $0.distanceMeters,
                    elapsedSeconds: $0.elapsedSeconds * factor,
                    powerWatts: Int(hiPower.rounded()),
                    speedMPS: $0.speedMPS / factor,
                    elevationMeters: $0.elevationMeters
                )
            }
        } else {
            for _ in 0..<40 {
                let mid = (loPower + hiPower) * 0.5
                let t = simulateDuration(
                    route: route,
                    powerWatts: mid,
                    profile: profile,
                    startDistanceMeters: startD,
                    endDistanceMeters: endD,
                    stepMeters: stepMeters
                )
                if t > clampedTarget {
                    loPower = mid
                } else {
                    hiPower = mid
                }
            }
            solvedPower = (loPower + hiPower) * 0.5
            samples = simulateConstantPower(
                route: route,
                powerWatts: solvedPower,
                profile: profile,
                startDistanceMeters: startD,
                endDistanceMeters: endD,
                stepMeters: stepMeters
            )
        }

        let totalDist = samples.last?.distanceMeters ?? (endD - startD)
        let totalTime = samples.last?.elapsedSeconds ?? clampedTarget
        let label = name ?? "Goal \(RideRecord.formatDuration(clampedTarget))"

        return GhostTrack(
            id: "goal-\(route.id)-\(Int(clampedTarget.rounded()))-\(Int(startD))",
            name: label,
            source: .physicsTargetTime,
            routeId: route.id,
            routeName: route.name,
            segmentId: segmentId,
            segmentName: segmentName,
            createdAt: Date(),
            totalDistanceMeters: totalDist,
            totalElapsedSeconds: totalTime,
            averagePowerWatts: Int(solvedPower.rounded()),
            samples: samples,
            startOffsetMeters: startD
        )
    }

    /// Binary-searches the steady power required to cover `[fromDistance, toDistance]`
    /// in `targetRemainingSeconds` on the active route's grade profile.
    static func requiredWattsToBeatGhost(
        route: TrailRoute,
        fromDistance: Double,
        toDistance: Double,
        targetRemainingSeconds: Double,
        profile: RiderProfile
    ) -> Int? {
        guard toDistance > fromDistance + 5.0, targetRemainingSeconds > 0.5 else {
            return nil
        }
        var lo = 20.0
        var hi = 2000.0
        let step = max(25.0, (toDistance - fromDistance) / 40.0)
        for _ in 0..<24 {
            let mid = (lo + hi) * 0.5
            let t = simulateDuration(
                route: route,
                powerWatts: mid,
                profile: profile,
                startDistanceMeters: fromDistance,
                endDistanceMeters: toDistance,
                stepMeters: step
            )
            if t > targetRemainingSeconds {
                lo = mid
            } else {
                hi = mid
            }
        }
        return Int(((lo + hi) * 0.5).rounded())
    }

    // MARK: - Live Evaluation

    /// Evaluates the ghost's position and live deltas relative to the rider.
    /// Note: `riderDistanceMeters` and `riderElapsedSeconds` are relative to the start of the route
    /// (for full-route ghosts) or the start of the segment (when `ghost.startOffsetMeters > 0`
    /// and the caller passes segment-relative elapsed time & distance, OR route distance if already offset).
    static func evaluate(
        ghost: GhostTrack,
        on route: TrailRoute,
        riderDistanceMeters: Double,
        riderElapsedSeconds: Double
    ) -> GhostLiveState {
        let localRiderDist = max(0.0, riderDistanceMeters - ghost.startOffsetMeters)
        let clampedElapsed = max(0.0, riderElapsedSeconds)
        let totalGhostDist = max(0.001, ghost.totalDistanceMeters)
        let totalGhostTime = max(0.001, ghost.totalElapsedSeconds)

        let timeSample = sampleAtTime(ghost: ghost, elapsedSeconds: clampedElapsed)
        let ghostLocalDist = min(totalGhostDist, max(0.0, timeSample.distanceMeters))
        let ghostRouteDist = ghost.startOffsetMeters + ghostLocalDist
        let ghostPos = RouteEngine.position(on: route, atDistance: ghostRouteDist)

        let ghostTimeAtRiderDist = timeAtDistance(ghost: ghost, distanceMeters: localRiderDist)
        let deltaSeconds = ghostTimeAtRiderDist - clampedElapsed
        let deltaMeters = localRiderDist - ghostLocalDist
        let progress = min(1.0, max(0.0, ghostLocalDist / totalGhostDist))

        let estimatedFinish: Double
        if localRiderDist > 50.0 && ghostTimeAtRiderDist > 2.0 {
            let paceRatio = clampedElapsed / ghostTimeAtRiderDist
            let projected = totalGhostTime * paceRatio
            estimatedFinish = max(clampedElapsed, min(totalGhostTime * 4.0, projected))
        } else {
            estimatedFinish = max(clampedElapsed, totalGhostTime - deltaSeconds)
        }

        return GhostLiveState(
            ghostDistanceMeters: ghostRouteDist,
            ghostCoordinate: ghostPos.coordinate,
            ghostHeadingDegrees: ghostPos.headingDegrees,
            ghostProgressFraction: progress,
            deltaSeconds: deltaSeconds,
            deltaMeters: deltaMeters,
            ghostPowerWatts: timeSample.powerWatts,
            ghostSpeedMPS: timeSample.speedMPS,
            estimatedFinishSeconds: estimatedFinish,
            isFinished: clampedElapsed >= totalGhostTime
        )
    }

    static func buildSummary(ghost: GhostTrack, riderElapsedSeconds: Double) -> GhostRaceSummary {
        let delta = ghost.totalElapsedSeconds - riderElapsedSeconds
        return GhostRaceSummary(
            ghostId: ghost.id,
            ghostName: ghost.name,
            ghostSource: ghost.source,
            ghostTotalSeconds: ghost.totalElapsedSeconds,
            riderTotalSeconds: riderElapsedSeconds,
            deltaSeconds: delta,
            didWin: delta >= 0,
            averageGhostPowerWatts: ghost.averagePowerWatts
        )
    }

    /// Parses Strava `xoms` time strings such as `"14:22"`, `"1:04:12"`, `"45s"`, or `"12:03.4"`.
    static func parseStravaTimeString(_ text: String?) -> Double? {
        guard let raw = text?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let cleaned = raw.lowercased()
            .replacingOccurrences(of: " ", with: "")
        if cleaned.hasSuffix("s"), let secs = Double(cleaned.dropLast()), !cleaned.contains(":") {
            return secs > 0 ? secs : nil
        }
        let parts = cleaned.split(separator: ":").compactMap { Double($0) }
        guard !parts.isEmpty else { return nil }
        switch parts.count {
        case 1: return parts[0] > 0 ? parts[0] : nil
        case 2: return parts[0] * 60.0 + parts[1]
        case 3: return parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
        default: return nil
        }
    }

    // MARK: - Interpolation Helpers

    private static func sampleAtTime(ghost: GhostTrack, elapsedSeconds: Double) -> GhostSample {
        let samples = ghost.samples
        guard let first = samples.first, let last = samples.last else {
            return GhostSample(
                distanceMeters: 0,
                elapsedSeconds: 0,
                powerWatts: ghost.averagePowerWatts,
                speedMPS: 0,
                elevationMeters: 0
            )
        }
        if elapsedSeconds <= first.elapsedSeconds { return first }
        if elapsedSeconds >= last.elapsedSeconds { return last }

        var lo = 0
        var hi = samples.count - 1
        while lo + 1 < hi {
            let mid = (lo + hi) / 2
            if samples[mid].elapsedSeconds <= elapsedSeconds {
                lo = mid
            } else {
                hi = mid
            }
        }
        let a = samples[lo]
        let b = samples[hi]
        let dt = b.elapsedSeconds - a.elapsedSeconds
        let f = dt > 0.0001 ? (elapsedSeconds - a.elapsedSeconds) / dt : 0.0

        let pwr: Int?
        if let pa = a.powerWatts, let pb = b.powerWatts {
            pwr = Int((Double(pa) + f * Double(pb - pa)).rounded())
        } else {
            pwr = a.powerWatts ?? b.powerWatts
        }

        return GhostSample(
            distanceMeters: a.distanceMeters + f * (b.distanceMeters - a.distanceMeters),
            elapsedSeconds: elapsedSeconds,
            powerWatts: pwr,
            speedMPS: a.speedMPS + f * (b.speedMPS - a.speedMPS),
            elevationMeters: a.elevationMeters + f * (b.elevationMeters - a.elevationMeters)
        )
    }

    private static func timeAtDistance(ghost: GhostTrack, distanceMeters: Double) -> Double {
        let samples = ghost.samples
        guard let first = samples.first, let last = samples.last else { return 0 }
        if distanceMeters <= first.distanceMeters { return first.elapsedSeconds }
        if distanceMeters >= last.distanceMeters {
            return ghost.totalElapsedSeconds
        }

        var lo = 0
        var hi = samples.count - 1
        while lo + 1 < hi {
            let mid = (lo + hi) / 2
            if samples[mid].distanceMeters <= distanceMeters {
                lo = mid
            } else {
                hi = mid
            }
        }
        let a = samples[lo]
        let b = samples[hi]
        let dd = b.distanceMeters - a.distanceMeters
        let f = dd > 0.0001 ? (distanceMeters - a.distanceMeters) / dd : 0.0
        return a.elapsedSeconds + f * (b.elapsedSeconds - a.elapsedSeconds)
    }

    // MARK: - Physics Simulation

    private static func simulateDuration(
        route: TrailRoute,
        powerWatts: Double,
        profile: RiderProfile,
        startDistanceMeters: Double,
        endDistanceMeters: Double,
        stepMeters: Double
    ) -> Double {
        let span = max(0.0, endDistanceMeters - startDistanceMeters)
        guard span > 0 else { return 0 }
        let step = max(5.0, stepMeters)
        let steps = max(1, Int(ceil(span / step)))
        let h = span / Double(steps)
        let crr = route.surfaceType.crr
        let totalMass = profile.totalMassKg
        let cda = profile.cda

        var elapsed = 0.0
        for i in 0..<steps {
            let midDist = startDistanceMeters + (Double(i) + 0.5) * h
            let pos = RouteEngine.position(on: route, atDistance: midDist)
            let v = max(
                0.8,
                PhysicsEngine.steadyStateSpeed(
                    powerWatts: powerWatts,
                    gradePercent: pos.gradePercent,
                    elevationMeters: pos.elevationMeters,
                    crr: crr,
                    totalMassKg: totalMass,
                    cda: cda
                )
            )
            elapsed += h / v
        }
        return elapsed
    }

    private static func simulateConstantPower(
        route: TrailRoute,
        powerWatts: Double,
        profile: RiderProfile,
        startDistanceMeters: Double,
        endDistanceMeters: Double,
        stepMeters: Double
    ) -> [GhostSample] {
        let span = max(1.0, endDistanceMeters - startDistanceMeters)
        let step = max(5.0, stepMeters)
        let steps = max(2, Int(ceil(span / step)))
        let h = span / Double(steps)
        let crr = route.surfaceType.crr
        let totalMass = profile.totalMassKg
        let cda = profile.cda
        let roundedPower = Int(powerWatts.rounded())

        var samples: [GhostSample] = []
        samples.reserveCapacity(steps + 1)

        let startPos = RouteEngine.position(on: route, atDistance: startDistanceMeters)
        let startV = max(
            0.8,
            PhysicsEngine.steadyStateSpeed(
                powerWatts: powerWatts,
                gradePercent: startPos.gradePercent,
                elevationMeters: startPos.elevationMeters,
                crr: crr,
                totalMassKg: totalMass,
                cda: cda
            )
        )
        samples.append(GhostSample(
            distanceMeters: 0.0,
            elapsedSeconds: 0.0,
            powerWatts: roundedPower,
            speedMPS: startV,
            elevationMeters: startPos.elevationMeters
        ))

        var elapsed = 0.0
        for i in 1...steps {
            let relDist = Double(i) * h
            let routeDist = startDistanceMeters + relDist
            let midPos = RouteEngine.position(on: route, atDistance: routeDist - h * 0.5)
            let v = max(
                0.8,
                PhysicsEngine.steadyStateSpeed(
                    powerWatts: powerWatts,
                    gradePercent: midPos.gradePercent,
                    elevationMeters: midPos.elevationMeters,
                    crr: crr,
                    totalMassKg: totalMass,
                    cda: cda
                )
            )
            elapsed += h / v
            let pos = RouteEngine.position(on: route, atDistance: routeDist)
            samples.append(GhostSample(
                distanceMeters: relDist,
                elapsedSeconds: elapsed,
                powerWatts: roundedPower,
                speedMPS: v,
                elevationMeters: pos.elevationMeters
            ))
        }
        return samples
    }
}
