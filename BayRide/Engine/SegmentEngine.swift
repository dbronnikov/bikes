import Foundation
import CoreLocation

enum SegmentEngine {
    static let approachDistanceMeters: Double = 250.0
    static let completedDisplayDurationSeconds: Double = 12.0

    // MARK: - Strava Deep Links

    static func stravaLeaderboardAppURL(segmentId: Int64) -> URL? {
        URL(string: "strava://segments/\(segmentId)/leaderboard")
    }

    static func stravaLeaderboardWebURL(segmentId: Int64) -> URL? {
        URL(string: "https://www.strava.com/segments/\(segmentId)")
    }

    // MARK: - Bundled Catalog Loading

    static func loadBundledSegments(from bundle: Bundle = .main) -> [RouteSegment] {
        guard let url = bundle.url(forResource: "bay_area_segments", withExtension: "json", subdirectory: "Segments")
            ?? bundle.url(forResource: "bay_area_segments", withExtension: "json"),
              let data = try? Data(contentsOf: url) else {
            return []
        }
        let decoder = JSONDecoder()
        if let catalog = try? decoder.decode(BundledSegmentCatalog.self, from: data) {
            return catalog.segments
        }
        if let array = try? decoder.decode([RouteSegment].self, from: data) {
            return array
        }
        return []
    }

    static func bundledSegments(for routeId: String, from bundle: Bundle = .main) -> [RouteSegment] {
        loadBundledSegments(from: bundle)
            .filter { $0.routeId == routeId }
            .sorted { $0.startDistanceMeters < $1.startDistanceMeters }
    }

    // MARK: - Google Encoded Polyline Decoder

    static func decodePolyline(_ encoded: String) -> [CLLocationCoordinate2D] {
        let bytes = Array(encoded.utf8)
        guard !bytes.isEmpty else { return [] }

        var coords: [CLLocationCoordinate2D] = []
        var index = 0
        var lat = 0
        var lon = 0

        while index < bytes.count {
            guard let dLat = decodePolylineValue(bytes: bytes, index: &index),
                  let dLon = decodePolylineValue(bytes: bytes, index: &index) else {
                break
            }
            lat += dLat
            lon += dLon
            coords.append(CLLocationCoordinate2D(
                latitude: Double(lat) * 1e-5,
                longitude: Double(lon) * 1e-5
            ))
        }
        return coords
    }

    private static func decodePolylineValue(bytes: [UInt8], index: inout Int) -> Int? {
        var result = 0
        var shift = 0
        var byte: Int
        repeat {
            guard index < bytes.count else { return nil }
            byte = Int(bytes[index]) - 63
            index += 1
            result |= (byte & 0x1F) << shift
            shift += 5
        } while byte >= 0x20
        return (result & 1) != 0 ? ~(result >> 1) : (result >> 1)
    }

    // MARK: - Polyline & Route Matching

    /// Matches a segment's start/end coordinates (and optional polyline/stream points)
    /// onto a `TrailRoute`, returning exact `(startDistanceMeters, endDistanceMeters)`.
    static func matchSegment(
        startCoordinate: CLLocationCoordinate2D,
        endCoordinate: CLLocationCoordinate2D,
        polyline: [CLLocationCoordinate2D] = [],
        onto route: TrailRoute,
        maxEndpointDistanceMeters: Double = 120.0,
        minOverlapFraction: Double = 0.65
    ) -> (startDistanceMeters: Double, endDistanceMeters: Double)? {
        guard route.points.count >= 2 else { return nil }

        guard let startMatch = closestRouteDistance(to: startCoordinate, on: route, searchFromIndex: 0),
              startMatch.distanceFromRoute <= maxEndpointDistanceMeters else {
            return nil
        }

        // End point must occur after the start point along the route direction.
        guard let endMatch = closestRouteDistance(to: endCoordinate, on: route, searchFromIndex: startMatch.pointIndex),
              endMatch.distanceFromRoute <= maxEndpointDistanceMeters,
              endMatch.routeDistanceMeters > startMatch.routeDistanceMeters + 25.0 else {
            return nil
        }

        // If polyline points are available, check corridor overlap so wrong-direction or diverging segments don't match.
        if polyline.count >= 3 {
            let sampleStep = max(1, polyline.count / 12)
            var checked = 0
            var matched = 0
            var lastIdx = startMatch.pointIndex

            var i = 0
            while i < polyline.count {
                checked += 1
                if let m = closestRouteDistance(
                    to: polyline[i],
                    on: route,
                    searchFromIndex: max(0, lastIdx - 2),
                    searchToIndex: min(route.points.count - 1, endMatch.pointIndex + 5)
                ), m.distanceFromRoute <= maxEndpointDistanceMeters {
                    matched += 1
                    lastIdx = max(lastIdx, m.pointIndex)
                }
                i += sampleStep
            }
            if checked > 0 && Double(matched) / Double(checked) < minOverlapFraction {
                return nil
            }
        }

        return (startMatch.routeDistanceMeters, endMatch.routeDistanceMeters)
    }

    static func matchStravaSegments(
        _ segments: [StravaSummarySegment],
        onto route: TrailRoute,
        streamsBySegmentId: [Int64: [CLLocationCoordinate2D]] = [:],
        maxEndpointDistanceMeters: Double = 120.0
    ) -> [RouteSegment] {
        var matched: [RouteSegment] = []
        for seg in segments {
            guard let startArr = seg.start_latlng, startArr.count >= 2,
                  let endArr = seg.end_latlng, endArr.count >= 2 else {
                continue
            }
            let startCoord = CLLocationCoordinate2D(latitude: startArr[0], longitude: startArr[1])
            let endCoord = CLLocationCoordinate2D(latitude: endArr[0], longitude: endArr[1])
            let poly = streamsBySegmentId[seg.id]
                ?? seg.map?.polyline.map(decodePolyline)
                ?? seg.map?.summary_polyline.map(decodePolyline)
                ?? []

            guard let span = matchSegment(
                startCoordinate: startCoord,
                endCoordinate: endCoord,
                polyline: poly,
                onto: route,
                maxEndpointDistanceMeters: maxEndpointDistanceMeters
            ) else {
                continue
            }

            let gain = seg.total_elevation_gain ?? max(0, (seg.elevation_high ?? 0) - (seg.elevation_low ?? 0))
            matched.append(RouteSegment(
                id: "strava_\(seg.id)",
                routeId: route.id,
                stravaSegmentId: seg.id,
                name: seg.name,
                startDistanceMeters: span.startDistanceMeters,
                endDistanceMeters: span.endDistanceMeters,
                distanceMeters: seg.distance ?? (span.endDistanceMeters - span.startDistanceMeters),
                averageGradePercent: seg.average_grade ?? 0.0,
                elevationGainMeters: gain,
                climbCategory: seg.climb_category ?? 0,
                startLatitude: startCoord.latitude,
                startLongitude: startCoord.longitude,
                endLatitude: endCoord.latitude,
                endLongitude: endCoord.longitude,
                verifiedStravaId: true,
                source: .stravaStarred,
                prElapsedSeconds: seg.athlete_segment_stats?.pr_elapsed_time.map(Double.init),
                prDate: seg.athlete_segment_stats?.pr_date,
                prActivityId: seg.athlete_segment_stats?.pr_activity_id,
                effortCount: seg.athlete_segment_stats?.effort_count,
                isStarred: seg.starred ?? true,
                polyline: seg.map?.polyline ?? seg.map?.summary_polyline
            ))
        }
        return matched.sorted { $0.startDistanceMeters < $1.startDistanceMeters }
    }

    static func matchStravaRouteSegments(
        _ routeDetail: StravaRouteDetail,
        onto route: TrailRoute
    ) -> [RouteSegment] {
        guard let segs = routeDetail.segments, !segs.isEmpty else { return [] }
        return matchStravaSegments(segs, onto: route).map { item in
            var copy = item
            copy.source = .stravaRoute
            return copy
        }
    }

    /// Merges bundled segments with matched Strava segments, deduplicating by `stravaSegmentId`
    /// and enriching bundled entries with live Strava PR/KOM/star metadata.
    static func mergeSegments(bundled: [RouteSegment], matched: [RouteSegment]) -> [RouteSegment] {
        var result = bundled
        var indexByStravaId: [Int64: Int] = [:]
        for (i, seg) in result.enumerated() {
            if let sid = seg.stravaSegmentId {
                indexByStravaId[sid] = i
            }
        }

        for m in matched {
            if let sid = m.stravaSegmentId, let existingIdx = indexByStravaId[sid] {
                var enriched = result[existingIdx]
                enriched.prElapsedSeconds = m.prElapsedSeconds ?? enriched.prElapsedSeconds
                enriched.prDate = m.prDate ?? enriched.prDate
                enriched.prActivityId = m.prActivityId ?? enriched.prActivityId
                enriched.effortCount = m.effortCount ?? enriched.effortCount
                enriched.komElapsedSeconds = m.komElapsedSeconds ?? enriched.komElapsedSeconds
                enriched.qomElapsedSeconds = m.qomElapsedSeconds ?? enriched.qomElapsedSeconds
                enriched.komDisplayText = m.komDisplayText ?? enriched.komDisplayText
                enriched.qomDisplayText = m.qomDisplayText ?? enriched.qomDisplayText
                enriched.localLegendTitle = m.localLegendTitle ?? enriched.localLegendTitle
                enriched.isStarred = enriched.isStarred || m.isStarred
                enriched.polyline = m.polyline ?? enriched.polyline
                result[existingIdx] = enriched
            } else {
                result.append(m)
                if let sid = m.stravaSegmentId {
                    indexByStravaId[sid] = result.count - 1
                }
            }
        }

        return result.sorted { $0.startDistanceMeters < $1.startDistanceMeters }
    }

    /// Enriches a `RouteSegment` with data from a `StravaDetailedSegment`.
    static func enrich(_ segment: RouteSegment, with detail: StravaDetailedSegment) -> RouteSegment {
        var copy = segment
        copy.prElapsedSeconds = detail.athlete_segment_stats?.pr_elapsed_time.map(Double.init) ?? copy.prElapsedSeconds
        copy.prDate = detail.athlete_segment_stats?.pr_date ?? copy.prDate
        copy.prActivityId = detail.athlete_segment_stats?.pr_activity_id ?? copy.prActivityId
        copy.effortCount = detail.athlete_segment_stats?.effort_count ?? copy.effortCount
        copy.komDisplayText = detail.xoms?.kom ?? detail.xoms?.overall ?? copy.komDisplayText
        copy.qomDisplayText = detail.xoms?.qom ?? copy.qomDisplayText
        if let komSec = GhostEngine.parseStravaTimeString(detail.xoms?.kom ?? detail.xoms?.overall) {
            copy.komElapsedSeconds = komSec
        }
        if let qomSec = GhostEngine.parseStravaTimeString(detail.xoms?.qom) {
            copy.qomElapsedSeconds = qomSec
        }
        copy.localLegendTitle = detail.local_legend?.title ?? copy.localLegendTitle
        if let starred = detail.starred {
            copy.isStarred = starred
        }
        copy.polyline = detail.map?.polyline ?? copy.polyline
        return copy
    }

    private struct ClosestMatch {
        let pointIndex: Int
        let routeDistanceMeters: Double
        let distanceFromRoute: Double
    }

    private static func closestRouteDistance(
        to coord: CLLocationCoordinate2D,
        on route: TrailRoute,
        searchFromIndex: Int,
        searchToIndex: Int? = nil
    ) -> ClosestMatch? {
        let pts = route.points
        guard !pts.isEmpty else { return nil }
        let startIdx = max(0, min(searchFromIndex, pts.count - 1))
        let endIdx = max(startIdx, min(searchToIndex ?? (pts.count - 1), pts.count - 1))

        var bestIdx = startIdx
        var bestDist = Double.greatestFiniteMagnitude
        for i in startIdx...endIdx {
            let d = RouteEngine.haversineMeters(
                lat1: coord.latitude, lon1: coord.longitude,
                lat2: pts[i].latitude, lon2: pts[i].longitude
            )
            if d < bestDist {
                bestDist = d
                bestIdx = i
            }
        }
        return ClosestMatch(
            pointIndex: bestIdx,
            routeDistanceMeters: pts[bestIdx].distanceMeters,
            distanceFromRoute: bestDist
        )
    }
}

// MARK: - Stateful Live Segment Tracker

final class SegmentTracker {
    private(set) var segments: [RouteSegment] = []
    private(set) var completedEfforts: [CompletedSegmentEffort] = []
    private(set) var currentPhase: SegmentLivePhase = .idle

    private var route: TrailRoute?
    private var profile: RiderProfile = RiderProfile()
    private var activeGhost: GhostTrack?
    private var segmentGhosts: [String: GhostTrack] = [:]

    private var activeSegment: RouteSegment?
    private var activeStartElapsed: Double = 0.0
    private var powerSum: Int = 0
    private var powerCount: Int = 0
    private var maxPower: Int = 0
    private var hrSum: Int = 0
    private var hrCount: Int = 0
    private var completedSegmentIds = Set<String>()
    private var lastCompletedShownAt: Double = -999.0
    private var lastCompletedEffort: CompletedSegmentEffort?
    private var isDemoLocked: Bool = false

    func configure(
        segments: [RouteSegment],
        activeGhost: GhostTrack?,
        profile: RiderProfile,
        route: TrailRoute
    ) {
        self.segments = segments.sorted { $0.startDistanceMeters < $1.startDistanceMeters }
        self.activeGhost = activeGhost
        self.profile = profile
        self.route = route
        self.segmentGhosts.removeAll()
        self.completedEfforts.removeAll()
        self.completedSegmentIds.removeAll()
        self.activeSegment = nil
        self.lastCompletedEffort = nil
        self.lastCompletedShownAt = -999.0
        self.currentPhase = .idle
        self.isDemoLocked = false

        if let ghost = activeGhost, let segId = ghost.segmentId {
            segmentGhosts[segId] = ghost
        }
    }

    func reset() {
        segments.removeAll()
        completedEfforts.removeAll()
        completedSegmentIds.removeAll()
        segmentGhosts.removeAll()
        activeSegment = nil
        activeGhost = nil
        lastCompletedEffort = nil
        lastCompletedShownAt = -999.0
        currentPhase = .idle
        isDemoLocked = false
    }

    func seedDemoPhase(_ phase: SegmentLivePhase, completed: [CompletedSegmentEffort] = []) {
        self.currentPhase = phase
        self.completedEfforts = completed
        self.isDemoLocked = true
    }

    func update(
        distanceMeters: Double,
        elapsedSeconds: Double,
        powerWatts: Int,
        heartRateBPM: Int?,
        speedMPS: Double
    ) -> (phase: SegmentLivePhase, newlyCompleted: CompletedSegmentEffort?) {
        if isDemoLocked {
            return (currentPhase, nil)
        }
        guard !segments.isEmpty else {
            currentPhase = .idle
            return (.idle, nil)
        }

        // 1. If currently inside an active segment, track progress & check finish crossing.
        if let seg = activeSegment {
            powerSum += max(0, powerWatts)
            powerCount += 1
            maxPower = max(maxPower, powerWatts)
            if let hr = heartRateBPM, hr > 0 {
                hrSum += hr
                hrCount += 1
            }

            let segElapsed = max(0.0, elapsedSeconds - activeStartElapsed)
            let segLen = max(1.0, seg.endDistanceMeters - seg.startDistanceMeters)
            let traveled = max(0.0, distanceMeters - seg.startDistanceMeters)

            if distanceMeters >= seg.endDistanceMeters {
                let avgPower = powerCount > 0 ? Int((Double(powerSum) / Double(powerCount)).rounded()) : nil
                let avgHR = hrCount > 0 ? Int((Double(hrSum) / Double(hrCount)).rounded()) : nil
                let avgSpeed = segElapsed > 0 ? segLen / segElapsed : max(0, speedMPS)

                let ghostForSeg = ghost(for: seg)
                let ghostDelta: Double? = ghostForSeg.map { $0.totalElapsedSeconds - segElapsed }
                let deltaPR = seg.prElapsedSeconds.map { $0 - segElapsed }
                let deltaKOM = seg.komElapsedSeconds.map { $0 - segElapsed }

                let effort = CompletedSegmentEffort(
                    segmentId: seg.id,
                    stravaSegmentId: seg.stravaSegmentId,
                    segmentName: seg.name,
                    elapsedSeconds: segElapsed,
                    distanceMeters: segLen,
                    averagePowerWatts: avgPower,
                    maxPowerWatts: maxPower > 0 ? maxPower : nil,
                    averageHeartRateBPM: avgHR,
                    averageSpeedMPS: avgSpeed,
                    prElapsedSeconds: seg.prElapsedSeconds,
                    komElapsedSeconds: seg.komElapsedSeconds,
                    deltaVsPRSeconds: deltaPR,
                    deltaVsKOMSeconds: deltaKOM,
                    ghostDeltaSeconds: ghostDelta,
                    completedAt: Date()
                )
                completedEfforts.append(effort)
                completedSegmentIds.insert(seg.id)
                activeSegment = nil
                lastCompletedEffort = effort
                lastCompletedShownAt = elapsedSeconds
                currentPhase = .completed(effort: effort)
                return (currentPhase, effort)
            }

            let remaining = max(0.0, seg.endDistanceMeters - distanceMeters)
            let progress = min(1.0, max(0.0, traveled / segLen))

            var ghostState: GhostLiveState?
            var requiredWatts: Int?
            if let route, let segGhost = ghost(for: seg) {
                let state = GhostEngine.evaluate(
                    ghost: segGhost,
                    on: route,
                    riderDistanceMeters: distanceMeters,
                    riderElapsedSeconds: segGhost.segmentId != nil ? segElapsed : elapsedSeconds
                )
                ghostState = state
                let targetRemaining = segGhost.totalElapsedSeconds - segElapsed
                if targetRemaining > 1.0 && remaining > 10.0 {
                    requiredWatts = GhostEngine.requiredWattsToBeatGhost(
                        route: route,
                        fromDistance: distanceMeters,
                        toDistance: seg.endDistanceMeters,
                        targetRemainingSeconds: targetRemaining,
                        profile: profile
                    )
                }
            }

            let eta: Double
            if let gs = ghostState {
                eta = gs.estimatedFinishSeconds
            } else if traveled > 20.0 && segElapsed > 2.0 {
                eta = segElapsed * (segLen / traveled)
            } else if speedMPS > 1.0 {
                eta = segElapsed + remaining / speedMPS
            } else {
                eta = segElapsed + remaining / 5.0
            }

            currentPhase = .active(
                segment: seg,
                elapsedSeconds: segElapsed,
                remainingMeters: remaining,
                progressFraction: progress,
                ghostState: ghostState,
                estimatedFinishSeconds: eta,
                requiredWattsToBeatGhost: requiredWatts
            )
            return (currentPhase, nil)
        }

        // 2. Check if entering a segment right now.
        if let entering = segments.first(where: {
            !completedSegmentIds.contains($0.id) &&
            distanceMeters >= $0.startDistanceMeters &&
            distanceMeters < $0.endDistanceMeters
        }) {
            activeSegment = entering
            activeStartElapsed = elapsedSeconds
            powerSum = max(0, powerWatts)
            powerCount = 1
            maxPower = max(0, powerWatts)
            hrSum = heartRateBPM ?? 0
            hrCount = (heartRateBPM ?? 0) > 0 ? 1 : 0

            let segLen = max(1.0, entering.endDistanceMeters - entering.startDistanceMeters)
            let remaining = max(0.0, entering.endDistanceMeters - distanceMeters)
            let progress = min(1.0, max(0.0, (distanceMeters - entering.startDistanceMeters) / segLen))
            let eta = speedMPS > 1.0 ? remaining / speedMPS : remaining / 5.0
            let ghostState: GhostLiveState? = {
                guard let route, let segGhost = ghost(for: entering) else { return nil }
                return GhostEngine.evaluate(
                    ghost: segGhost,
                    on: route,
                    riderDistanceMeters: distanceMeters,
                    riderElapsedSeconds: segGhost.segmentId != nil ? 0 : elapsedSeconds
                )
            }()

            currentPhase = .active(
                segment: entering,
                elapsedSeconds: 0.0,
                remainingMeters: remaining,
                progressFraction: progress,
                ghostState: ghostState,
                estimatedFinishSeconds: eta,
                requiredWattsToBeatGhost: nil
            )
            return (currentPhase, nil)
        }

        // 3. Keep showing completed banner for 12s after crossing finish (unless entering another segment above).
        if let effort = lastCompletedEffort,
           (elapsedSeconds - lastCompletedShownAt) < SegmentEngine.completedDisplayDurationSeconds {
            currentPhase = .completed(effort: effort)
            return (currentPhase, nil)
        }

        // 4. Check approaching segment (< 250 m ahead).
        if let upcoming = segments.first(where: {
            !completedSegmentIds.contains($0.id) &&
            $0.startDistanceMeters > distanceMeters &&
            ($0.startDistanceMeters - distanceMeters) <= SegmentEngine.approachDistanceMeters
        }) {
            let distToStart = max(0.0, upcoming.startDistanceMeters - distanceMeters)
            currentPhase = .approaching(segment: upcoming, distanceToStartMeters: distToStart)
            return (currentPhase, nil)
        }

        currentPhase = .idle
        return (.idle, nil)
    }

    private func ghost(for segment: RouteSegment) -> GhostTrack? {
        if let dedicated = segmentGhosts[segment.id] {
            return dedicated
        }
        if let active = activeGhost {
            if active.segmentId == segment.id {
                return active
            }
            if active.segmentId == nil {
                return active
            }
        }
        return nil
    }
}
