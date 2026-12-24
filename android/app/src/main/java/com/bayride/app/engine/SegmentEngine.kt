package com.bayride.app.engine

import android.content.res.AssetManager
import com.bayride.app.model.BundledSegmentCatalog
import com.bayride.app.model.CompletedSegmentEffort
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.LatLon
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.model.SegmentSource
import com.bayride.app.model.StravaDetailedSegment
import com.bayride.app.model.StravaRouteSummary
import com.bayride.app.model.StravaSummarySegment
import com.bayride.app.model.TrailRoute
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Loads bundled Bay Area segments, matches Strava segments onto any [TrailRoute] via GPS overlap,
 * and drives the live [SegmentLivePhase] state machine during a ride.
 */
object SegmentEngine {
    const val SEGMENTS_ASSET_PATH = "segments/bay_area_segments.json"
    const val APPROACH_THRESHOLD_METERS = 250.0
    const val COMPLETED_BANNER_DURATION_SECONDS = 12.0
    const val MAX_MATCH_ENDPOINT_DISTANCE_METERS = 180.0

    private val json = Json { ignoreUnknownKeys = true }

    fun decodeCatalog(rawJson: String): List<RouteSegment> =
        runCatching {
            json.decodeFromString<BundledSegmentCatalog>(rawJson).segments.map { it.toRouteSegment() }
        }.getOrDefault(emptyList())

    fun loadBundledSegments(assetManager: AssetManager): List<RouteSegment> {
        val raw = runCatching {
            assetManager.open(SEGMENTS_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return emptyList()
        return decodeCatalog(raw)
    }

    fun loadBundledSegmentsFromFile(file: File): List<RouteSegment> {
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        return decodeCatalog(raw)
    }

    fun segmentsForRoute(bundledSegments: List<RouteSegment>, routeId: String): List<RouteSegment> =
        bundledSegments
            .filter { it.routeId == routeId }
            .sortedBy { it.startDistanceMeters }

    /**
     * Matches a list of Strava summary segments (e.g., Starred Segments or Route segments) onto [route]
     * using start/end GPS proximity and optional polyline overlap.
     */
    fun matchStravaSegments(
        stravaSegments: List<StravaSummarySegment>,
        route: TrailRoute,
        source: SegmentSource = SegmentSource.StravaStarred,
        maxEndpointDistanceMeters: Double = MAX_MATCH_ENDPOINT_DISTANCE_METERS
    ): List<RouteSegment> {
        if (route.points.size < 2 || stravaSegments.isEmpty()) return emptyList()
        val matched = mutableListOf<RouteSegment>()

        for (seg in stravaSegments) {
            val startCoord = seg.startCoordinate ?: continue
            val endCoord = seg.endCoordinate ?: continue

            val startMatch = nearestRoutePoint(route, startCoord) ?: continue
            if (startMatch.distanceFromRouteMeters > maxEndpointDistanceMeters) continue

            val endMatch = nearestRoutePointAfter(route, startMatch.routeDistanceMeters, endCoord) ?: continue
            if (endMatch.distanceFromRouteMeters > maxEndpointDistanceMeters) continue

            val span = endMatch.routeDistanceMeters - startMatch.routeDistanceMeters
            if (span < 50.0) continue

            // Sanity check segment length vs route overlap span (allow generous GPS/smoothing tolerance)
            if (seg.distance > 100.0) {
                val ratio = span / seg.distance
                if (ratio < 0.65 || ratio > 1.45) continue
            }

            // Optional polyline overlap verification if summary polyline is present
            val poly = seg.map?.polyline ?: seg.map?.summaryPolyline
            if (!poly.isNullOrBlank()) {
                val decoded = decodePolyline(poly)
                if (decoded.size >= 3) {
                    val mid = decoded[decoded.size / 2]
                    val midMatch = nearestRoutePoint(route, mid)
                    if (midMatch != null && midMatch.distanceFromRouteMeters > maxEndpointDistanceMeters * 1.5) {
                        continue
                    }
                }
            }

            matched.add(
                RouteSegment(
                    id = "strava_${seg.id}",
                    routeId = route.id,
                    stravaSegmentId = seg.id,
                    name = seg.name,
                    source = source,
                    startDistanceMeters = startMatch.routeDistanceMeters,
                    endDistanceMeters = endMatch.routeDistanceMeters,
                    distanceMeters = if (seg.distance > 0.0) seg.distance else span,
                    averageGradePercent = seg.averageGrade,
                    elevationGainMeters = seg.totalElevationGain ?: max(
                        0.0,
                        (seg.elevationHigh ?: 0.0) - (seg.elevationLow ?: 0.0)
                    ),
                    climbCategory = seg.climbCategory,
                    startLatitude = startCoord.latitude,
                    startLongitude = startCoord.longitude,
                    endLatitude = endCoord.latitude,
                    endLongitude = endCoord.longitude,
                    verifiedStravaId = true,
                    starred = seg.starred,
                    prElapsedSeconds = seg.athletePrEffort?.elapsedTime?.toDouble(),
                    prDate = seg.athletePrEffort?.startDateLocal ?: seg.athletePrEffort?.startDate
                )
            )
        }
        return matched.sortedBy { it.startDistanceMeters }
    }

    /**
     * Merges bundled segments with matched Strava segments, deduplicating by `stravaSegmentId`.
     * Starred/detail metadata enriches bundled entries when IDs collide.
     */
    fun mergeSegments(
        bundled: List<RouteSegment>,
        stravaMatched: List<RouteSegment>
    ): List<RouteSegment> {
        val byStravaId = LinkedHashMap<Long, RouteSegment>()
        val unlinked = mutableListOf<RouteSegment>()

        for (seg in bundled) {
            val sid = seg.stravaSegmentId
            if (sid != null) byStravaId[sid] = seg else unlinked.add(seg)
        }
        for (seg in stravaMatched) {
            val sid = seg.stravaSegmentId
            if (sid != null) {
                val existing = byStravaId[sid]
                byStravaId[sid] = if (existing != null) {
                    existing.copy(
                        starred = seg.starred || existing.starred,
                        prElapsedSeconds = seg.prElapsedSeconds ?: existing.prElapsedSeconds,
                        prDate = seg.prDate ?: existing.prDate,
                        komElapsedSeconds = seg.komElapsedSeconds ?: existing.komElapsedSeconds,
                        qomElapsedSeconds = seg.qomElapsedSeconds ?: existing.qomElapsedSeconds
                    )
                } else {
                    seg
                }
            } else {
                unlinked.add(seg)
            }
        }
        return (byStravaId.values + unlinked).sortedBy { it.startDistanceMeters }
    }

    fun stravaLeaderboardAppUri(segmentId: Long): String =
        "strava://segments/$segmentId/leaderboard"

    fun stravaLeaderboardWebUrl(segmentId: Long): String =
        "https://www.strava.com/segments/$segmentId"

    /**
     * Decodes a Google encoded polyline string into a list of [LatLon].
     */
    fun decodePolyline(encoded: String): List<LatLon> {
        val result = mutableListOf<LatLon>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0
        while (index < len) {
            var b: Int
            var shift = 0
            var acc = 0
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                acc = acc or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlat = if (acc and 1 != 0) (acc shr 1).inv() else acc shr 1
            lat += dlat

            shift = 0
            acc = 0
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                acc = acc or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if (acc and 1 != 0) (acc shr 1).inv() else acc shr 1
            lng += dlng

            result.add(LatLon(lat / 1e5, lng / 1e5))
        }
        return result
    }

    /**
     * Matches a segment's start/end coordinates (and optional polyline/stream points)
     * onto a [TrailRoute], returning exact `(startDistanceMeters, endDistanceMeters)`.
     * Matches iOS `SegmentEngine.matchSegment(...)`.
     */
    fun matchSegment(
        startCoordinate: LatLon,
        endCoordinate: LatLon,
        polyline: List<LatLon> = emptyList(),
        route: TrailRoute,
        maxEndpointDistanceMeters: Double = 120.0,
        minOverlapFraction: Double = 0.65
    ): Pair<Double, Double>? {
        if (route.points.size < 2) return null

        val startMatch = closestRouteDistance(startCoordinate, route, searchFromIndex = 0) ?: return null
        if (startMatch.distanceFromRouteMeters > maxEndpointDistanceMeters) return null

        val endMatch = closestRouteDistance(endCoordinate, route, searchFromIndex = startMatch.pointIndex) ?: return null
        if (endMatch.distanceFromRouteMeters > maxEndpointDistanceMeters ||
            endMatch.routeDistanceMeters <= startMatch.routeDistanceMeters + 25.0
        ) {
            return null
        }

        if (polyline.size >= 3) {
            val sampleStep = max(1, polyline.size / 12)
            var checked = 0
            var matched = 0
            var lastIdx = startMatch.pointIndex
            var i = 0
            while (i < polyline.size) {
                checked += 1
                val m = closestRouteDistance(
                    target = polyline[i],
                    route = route,
                    searchFromIndex = max(0, lastIdx - 2),
                    searchToIndex = min(route.points.lastIndex, endMatch.pointIndex + 5)
                )
                if (m != null && m.distanceFromRouteMeters <= maxEndpointDistanceMeters) {
                    matched += 1
                    lastIdx = max(lastIdx, m.pointIndex)
                }
                i += sampleStep
            }
            if (checked > 0 && matched.toDouble() / checked.toDouble() < minOverlapFraction) {
                return null
            }
        }

        return startMatch.routeDistanceMeters to endMatch.routeDistanceMeters
    }

    /**
     * Matches segments embedded inside a Strava route onto [route], tagging source as [SegmentSource.StravaRoute].
     * Matches iOS `SegmentEngine.matchStravaRouteSegments(...)`.
     */
    fun matchStravaRouteSegments(
        routeDetail: StravaRouteSummary,
        route: TrailRoute
    ): List<RouteSegment> {
        if (routeDetail.segments.isEmpty()) return emptyList()
        return matchStravaSegments(
            stravaSegments = routeDetail.segments,
            route = route,
            source = SegmentSource.StravaRoute
        )
    }

    /**
     * Enriches a [RouteSegment] with metadata from a [StravaDetailedSegment].
     * Matches iOS `SegmentEngine.enrich(_:with:)`.
     */
    fun enrich(segment: RouteSegment, detail: StravaDetailedSegment): RouteSegment {
        val base = segment.withDetail(detail)
        val komText = detail.xoms?.kom ?: detail.xoms?.overall ?: base.komDisplay
        val komSeconds = GhostEngine.parseStravaTimeString(komText) ?: base.komElapsedSeconds
        val qomSeconds = GhostEngine.parseStravaTimeString(detail.xoms?.qom) ?: base.qomElapsedSeconds
        return base.copy(
            komDisplay = komText,
            komElapsedSeconds = komSeconds,
            qomElapsedSeconds = qomSeconds
        )
    }

    private data class RouteMatch(
        val pointIndex: Int,
        val routeDistanceMeters: Double,
        val distanceFromRouteMeters: Double
    )

    private fun closestRouteDistance(
        target: LatLon,
        route: TrailRoute,
        searchFromIndex: Int,
        searchToIndex: Int? = null
    ): RouteMatch? {
        val pts = route.points
        if (pts.isEmpty()) return null
        val startIdx = searchFromIndex.coerceIn(0, pts.lastIndex)
        val endIdx = (searchToIndex ?: pts.lastIndex).coerceIn(startIdx, pts.lastIndex)
        var bestIdx = startIdx
        var bestDist = Double.POSITIVE_INFINITY
        for (i in startIdx..endIdx) {
            val d = RouteEngine.haversineMeters(
                pts[i].latitude,
                pts[i].longitude,
                target.latitude,
                target.longitude
            )
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return RouteMatch(bestIdx, pts[bestIdx].distanceMeters, bestDist)
    }

    private fun nearestRoutePoint(route: TrailRoute, target: LatLon): RouteMatch? {
        if (route.points.isEmpty()) return null
        var bestIdx = 0
        var bestDist = Double.POSITIVE_INFINITY
        var bestRouteDist = 0.0
        for (i in route.points.indices) {
            val p = route.points[i]
            val d = RouteEngine.haversineMeters(p.latitude, p.longitude, target.latitude, target.longitude)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
                bestRouteDist = p.distanceMeters
            }
        }
        return RouteMatch(bestIdx, bestRouteDist, bestDist)
    }

    private fun nearestRoutePointAfter(
        route: TrailRoute,
        minRouteDistanceMeters: Double,
        target: LatLon
    ): RouteMatch? {
        var bestIdx = 0
        var bestDist = Double.POSITIVE_INFINITY
        var bestRouteDist = 0.0
        var found = false
        for (i in route.points.indices) {
            val p = route.points[i]
            if (p.distanceMeters <= minRouteDistanceMeters) continue
            val d = RouteEngine.haversineMeters(p.latitude, p.longitude, target.latitude, target.longitude)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
                bestRouteDist = p.distanceMeters
                found = true
            }
        }
        return if (found) RouteMatch(bestIdx, bestRouteDist, bestDist) else null
    }
}

/**
 * Stateful live tracker for segments along an active [TrailRoute].
 */
class SegmentTracker(
    segments: List<RouteSegment> = emptyList(),
    private val approachThresholdMeters: Double = SegmentEngine.APPROACH_THRESHOLD_METERS,
    private val bannerDurationSeconds: Double = SegmentEngine.COMPLETED_BANNER_DURATION_SECONDS
) {
    private var orderedSegments: List<RouteSegment> = segments.sortedBy { it.startDistanceMeters }
    private val completedIds = mutableSetOf<String>()
    private val completedEffortsList = mutableListOf<CompletedSegmentEffort>()

    private var activeSegment: RouteSegment? = null
    private var activeStartElapsedSeconds: Double = 0.0
    private var activePowerSum: Double = 0.0
    private var activePowerCount: Int = 0
    private var activeMaxPower: Int = 0
    private var activeHrSum: Long = 0L
    private var activeHrCount: Int = 0

    private var lastCompletedEffort: CompletedSegmentEffort? = null
    private var bannerRemainingSeconds: Double = 0.0

    var currentPhase: SegmentLivePhase = SegmentLivePhase.Idle
        private set

    val completedEfforts: List<CompletedSegmentEffort>
        get() = completedEffortsList.toList()

    val segments: List<RouteSegment>
        get() = orderedSegments

    fun reset(segments: List<RouteSegment> = orderedSegments) {
        orderedSegments = segments.sortedBy { it.startDistanceMeters }
        completedIds.clear()
        completedEffortsList.clear()
        activeSegment = null
        activeStartElapsedSeconds = 0.0
        activePowerSum = 0.0
        activePowerCount = 0
        activeMaxPower = 0
        activeHrSum = 0L
        activeHrCount = 0
        lastCompletedEffort = null
        bannerRemainingSeconds = 0.0
        currentPhase = SegmentLivePhase.Idle
    }

    /**
     * Advances the tracker on each ride tick.
     *
     * @param route active route
     * @param distanceMeters rider's current distance along [route]
     * @param elapsedSeconds ride elapsed time in seconds
     * @param dt tick delta in seconds
     * @param powerWatts current raw power
     * @param heartRateBPM optional current HR
     * @param profile rider profile for required-watts physics estimate
     * @param activeGhost optional ghost track (used for live delta inside the active segment)
     */
    fun update(
        route: TrailRoute,
        distanceMeters: Double,
        elapsedSeconds: Double,
        dt: Double,
        powerWatts: Int,
        heartRateBPM: Int?,
        profile: RiderProfile = RiderProfile(),
        activeGhost: GhostTrack? = null
    ): SegmentLivePhase {
        // Count down completed banner timer
        if (lastCompletedEffort != null && bannerRemainingSeconds > 0.0) {
            bannerRemainingSeconds = max(0.0, bannerRemainingSeconds - dt)
            if (bannerRemainingSeconds <= 0.0) {
                lastCompletedEffort = null
            }
        }

        // Check active segment completion or progress update
        val active = activeSegment
        if (active != null) {
            activePowerSum += powerWatts
            activePowerCount += 1
            activeMaxPower = max(activeMaxPower, powerWatts)
            if (heartRateBPM != null) {
                activeHrSum += heartRateBPM.toLong()
                activeHrCount += 1
            }

            if (distanceMeters >= active.endDistanceMeters) {
                val segElapsed = max(1.0, elapsedSeconds - activeStartElapsedSeconds)
                val avgWatts = if (activePowerCount > 0) (activePowerSum / activePowerCount).roundToInt() else 0
                val avgHr = if (activeHrCount > 0) (activeHrSum.toDouble() / activeHrCount).roundToInt() else null
                val segGhost = resolveSegmentGhost(active, activeGhost)
                val deltaPr = active.prElapsedSeconds?.let { it - segElapsed }
                val deltaKom = active.komElapsedSeconds?.let { it - segElapsed }
                val deltaGhost = segGhost?.let { it.totalElapsedSeconds - segElapsed }
                val effort = CompletedSegmentEffort(
                    segmentId = active.id,
                    stravaSegmentId = active.stravaSegmentId,
                    name = active.name,
                    distanceMeters = active.distanceMeters,
                    averageGradePercent = active.averageGradePercent,
                    climbCategory = active.climbCategory,
                    elapsedSeconds = segElapsed,
                    averagePowerWatts = avgWatts,
                    maxPowerWatts = activeMaxPower,
                    averageHeartRateBPM = avgHr,
                    prSeconds = active.prElapsedSeconds,
                    komSeconds = active.komElapsedSeconds,
                    deltaVsPrSeconds = deltaPr,
                    deltaVsKomSeconds = deltaKom,
                    ghostName = segGhost?.name,
                    deltaVsGhostSeconds = deltaGhost,
                    isNewLocalPr = deltaPr != null && deltaPr > 0.0
                )
                completedIds.add(active.id)
                completedEffortsList.add(effort)
                activeSegment = null
                lastCompletedEffort = effort
                bannerRemainingSeconds = bannerDurationSeconds
                currentPhase = SegmentLivePhase.Completed(effort, bannerRemainingSeconds)
                return currentPhase
            } else {
                val segElapsed = max(0.0, elapsedSeconds - activeStartElapsedSeconds)
                val segLength = max(1.0, active.endDistanceMeters - active.startDistanceMeters)
                val progressed = (distanceMeters - active.startDistanceMeters).coerceIn(0.0, segLength)
                val remaining = max(0.0, active.endDistanceMeters - distanceMeters)
                val fraction = (progressed / segLength).coerceIn(0.0, 1.0)
                val segGhost = resolveSegmentGhost(active, activeGhost)
                val ghostState = segGhost?.let { g ->
                    val ghostElapsedRef = if (g.segmentId == active.id || g.routeStartOffsetMeters > 0.0) {
                        segElapsed
                    } else {
                        elapsedSeconds
                    }
                    GhostEngine.evaluate(g, route, distanceMeters, ghostElapsedRef)
                }
                val estimatedFinish = ghostState?.estimatedFinishSeconds ?: run {
                    val avgSpeed = if (segElapsed > 1.0 && progressed > 1.0) progressed / segElapsed else 0.0
                    if (avgSpeed > 0.5) segElapsed + (remaining / avgSpeed) else null
                }
                val requiredWatts = segGhost?.let { g ->
                    val targetRemaining = g.totalElapsedSeconds - segElapsed
                    if (targetRemaining > 2.0 && remaining > 5.0) {
                        GhostEngine.requiredWattsToFinishIn(
                            route = route,
                            currentDistanceMeters = distanceMeters,
                            endDistanceMeters = active.endDistanceMeters,
                            remainingSeconds = targetRemaining,
                            profile = profile
                        )
                    } else {
                        null
                    }
                }
                currentPhase = SegmentLivePhase.Active(
                    segment = active,
                    elapsedSeconds = segElapsed,
                    remainingMeters = remaining,
                    progressFraction = fraction,
                    ghostState = ghostState,
                    estimatedFinishSeconds = estimatedFinish,
                    requiredWattsToBeatGhost = requiredWatts
                )
                return currentPhase
            }
        }

        // Start a segment when crossing its start distance
        val entered = orderedSegments.firstOrNull { seg ->
            seg.id !in completedIds &&
                distanceMeters >= seg.startDistanceMeters &&
                distanceMeters < seg.endDistanceMeters
        }
        if (entered != null) {
            activeSegment = entered
            activeStartElapsedSeconds = elapsedSeconds
            activePowerSum = powerWatts.toDouble()
            activePowerCount = 1
            activeMaxPower = powerWatts
            activeHrSum = heartRateBPM?.toLong() ?: 0L
            activeHrCount = if (heartRateBPM != null) 1 else 0
            lastCompletedEffort = null
            bannerRemainingSeconds = 0.0
            val remaining = max(0.0, entered.endDistanceMeters - distanceMeters)
            currentPhase = SegmentLivePhase.Active(
                segment = entered,
                elapsedSeconds = 0.0,
                remainingMeters = remaining,
                progressFraction = 0.0
            )
            return currentPhase
        }

        // Keep showing completed banner if active
        val banner = lastCompletedEffort
        if (banner != null && bannerRemainingSeconds > 0.0) {
            currentPhase = SegmentLivePhase.Completed(banner, bannerRemainingSeconds)
            return currentPhase
        }

        // Check approaching segment within 250m
        val upcoming = orderedSegments
            .filter { it.id !in completedIds && it.startDistanceMeters > distanceMeters }
            .minByOrNull { it.startDistanceMeters }
        if (upcoming != null) {
            val distToStart = upcoming.startDistanceMeters - distanceMeters
            if (distToStart <= approachThresholdMeters) {
                currentPhase = SegmentLivePhase.Approaching(upcoming, distToStart)
                return currentPhase
            }
        }

        currentPhase = SegmentLivePhase.Idle
        return currentPhase
    }

    fun seedDemoPhase(phase: SegmentLivePhase) {
        currentPhase = phase
        when (phase) {
            is SegmentLivePhase.Completed -> {
                lastCompletedEffort = phase.effort
                bannerRemainingSeconds = phase.remainingBannerSeconds
                if (completedEffortsList.none { it.segmentId == phase.effort.segmentId }) {
                    completedEffortsList.add(phase.effort)
                }
            }
            is SegmentLivePhase.Active -> {
                activeSegment = phase.segment
                activeStartElapsedSeconds = 0.0
            }
            else -> Unit
        }
    }

    private fun resolveSegmentGhost(segment: RouteSegment, activeGhost: GhostTrack?): GhostTrack? {
        if (activeGhost != null && (activeGhost.segmentId == null || activeGhost.segmentId == segment.id)) {
            return activeGhost
        }
        return segment.athleteEffortTrack
    }
}
