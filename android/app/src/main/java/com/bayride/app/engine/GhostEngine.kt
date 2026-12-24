package com.bayride.app.engine

import com.bayride.app.model.GhostLiveState
import com.bayride.app.model.GhostRaceSummary
import com.bayride.app.model.GhostSample
import com.bayride.app.model.GhostSource
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.StravaStreamSet
import com.bayride.app.model.TrailRoute
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin ghost builder and live evaluator for routes and segments.
 * Mirrors iOS `GhostEngine.swift`.
 */
object GhostEngine {
    private const val MIN_SOLVE_WATTS = 30.0
    private const val MAX_SOLVE_WATTS = 950.0
    private const val SAMPLE_STEP_METERS = 50.0

    /**
     * Builds a [GhostTrack] from a locally recorded [RideRecord].
     */
    fun fromLocalRide(ride: RideRecord, name: String? = null): GhostTrack? {
        if (ride.samples.size < 2) return null
        val sorted = ride.samples.sortedBy { it.elapsedSeconds }
        val startDist = sorted.first().distanceMeters
        val startTime = sorted.first().elapsedSeconds

        val ghostSamples = mutableListOf<GhostSample>()
        var lastDist = -1.0
        for (s in sorted) {
            val d = max(0.0, s.distanceMeters - startDist)
            val t = max(0.0, s.elapsedSeconds - startTime)
            if (ghostSamples.isEmpty() || d >= lastDist + 0.5 || t > ghostSamples.last().elapsedSeconds) {
                ghostSamples.add(
                    GhostSample(
                        distanceMeters = max(d, lastDist),
                        elapsedSeconds = t,
                        powerWatts = s.powerWatts,
                        speedMPS = s.speedMetersPerSecond,
                        elevationMeters = s.elevationMeters
                    )
                )
                lastDist = max(d, lastDist)
            }
        }
        if (ghostSamples.size < 2) return null

        val totalDist = max(ride.totalDistanceMeters, ghostSamples.last().distanceMeters)
        val totalTime = max(ride.elapsedSeconds, ghostSamples.last().elapsedSeconds)
        return GhostTrack(
            id = "local_${ride.id}",
            name = name ?: "Local Best • ${ride.routeName}",
            source = GhostSource.LocalHistory,
            routeId = ride.routeId,
            routeName = ride.routeName,
            createdAt = Instant.ofEpochMilli(ride.startEpochMillis).toString(),
            totalDistanceMeters = totalDist,
            totalElapsedSeconds = totalTime,
            averagePowerWatts = ride.averagePowerWatts,
            samples = ghostSamples
        )
    }

    /**
     * Finds the fastest local ride on [routeId] covering at least 85% of the route distance.
     */
    fun bestLocalGhost(
        rides: List<RideRecord>,
        route: TrailRoute
    ): GhostTrack? {
        val minDist = route.totalDistanceMeters * 0.85
        val best = rides
            .filter { it.routeId == route.id && it.totalDistanceMeters >= minDist && it.samples.size >= 2 }
            .minByOrNull { it.elapsedSeconds }
            ?: return null
        return fromLocalRide(best, name = "Local Best (${RideRecord.formatDuration(best.elapsedSeconds)})")
    }

    /**
     * Converts a Strava segment effort stream into a [GhostTrack].
     */
    fun fromStravaEffortStreams(
        effortId: Long,
        segmentId: Long,
        segmentName: String,
        routeId: String?,
        routeStartOffsetMeters: Double = 0.0,
        streams: StravaStreamSet,
        label: String = "Strava Effort"
    ): GhostTrack? {
        val distances = streams.distance
        val times = streams.time
        val count = min(distances.size, times.size)
        if (count < 2) return null

        val d0 = distances[0]
        val t0 = times[0]
        val samples = ArrayList<GhostSample>(count)
        for (i in 0 until count) {
            val d = max(0.0, distances[i] - d0)
            val t = max(0.0, times[i] - t0)
            val watts = streams.watts.getOrNull(i)?.roundToInt()
            val vel = streams.velocitySmooth.getOrNull(i)
                ?: if (i > 0) {
                    val dt = times[i] - times[i - 1]
                    if (dt > 0.05) max(0.0, (distances[i] - distances[i - 1]) / dt) else 0.0
                } else 0.0
            val elev = streams.altitude.getOrNull(i) ?: 0.0
            samples.add(
                GhostSample(
                    distanceMeters = d,
                    elapsedSeconds = t,
                    powerWatts = watts,
                    speedMPS = vel,
                    elevationMeters = elev
                )
            )
        }
        val powerVals = samples.mapNotNull { it.powerWatts }
        val avgPower = if (powerVals.isEmpty()) null else powerVals.average().roundToInt()
        return GhostTrack(
            id = "strava_effort_$effortId",
            name = label,
            source = GhostSource.StravaEffort,
            routeId = routeId,
            segmentId = segmentId.toString(),
            segmentName = segmentName,
            totalDistanceMeters = samples.last().distanceMeters,
            totalElapsedSeconds = samples.last().elapsedSeconds,
            averagePowerWatts = avgPower,
            samples = samples,
            routeStartOffsetMeters = routeStartOffsetMeters
        )
    }

    /**
     * Synthesizes a physics-paced [GhostTrack] riding at constant power over [route] (optionally
     * restricted to `[startDistanceMeters, endDistanceMeters]`) such that the total elapsed time
     * matches [targetElapsedSeconds] using binary search over [PhysicsEngine.steadyStateSpeed].
     */
    fun physicsTargetTime(
        route: TrailRoute,
        targetElapsedSeconds: Double,
        profile: RiderProfile = RiderProfile(),
        name: String = "Goal Time Pacer",
        startDistanceMeters: Double = 0.0,
        endDistanceMeters: Double = route.totalDistanceMeters,
        segment: RouteSegment? = null
    ): GhostTrack {
        val safeTarget = max(10.0, targetElapsedSeconds)
        val startD = startDistanceMeters.coerceIn(0.0, max(0.0, route.totalDistanceMeters - 10.0))
        val endD = endDistanceMeters.coerceIn(startD + 10.0, max(startD + 10.0, route.totalDistanceMeters))
        val span = endD - startD

        var lo = MIN_SOLVE_WATTS
        var hi = MAX_SOLVE_WATTS
        var bestPower = (lo + hi) * 0.5
        repeat(28) {
            val mid = (lo + hi) * 0.5
            val t = simulateElapsedTime(
                route = route,
                startD = startD,
                endD = endD,
                powerWatts = mid,
                profile = profile
            )
            if (t > safeTarget) {
                lo = mid
            } else {
                hi = mid
            }
            bestPower = mid
        }

        val samples = buildPhysicsSamples(
            route = route,
            startD = startD,
            endD = endD,
            powerWatts = bestPower,
            profile = profile
        )
        val simTotalTime = samples.lastOrNull()?.elapsedSeconds ?: safeTarget

        return GhostTrack(
            id = "physics_time_${segment?.id ?: route.id}_${safeTarget.roundToInt()}",
            name = name,
            source = GhostSource.PhysicsTargetTime,
            routeId = route.id,
            routeName = route.name,
            segmentId = segment?.id,
            segmentName = segment?.name,
            totalDistanceMeters = span,
            totalElapsedSeconds = simTotalTime,
            averagePowerWatts = bestPower.roundToInt(),
            samples = samples,
            routeStartOffsetMeters = startD
        )
    }

    /**
     * Synthesizes a physics-paced [GhostTrack] riding at a steady [targetWkg] W/kg.
     */
    fun physicsTargetWkg(
        route: TrailRoute,
        targetWkg: Double,
        profile: RiderProfile = RiderProfile(),
        name: String? = null,
        startDistanceMeters: Double = 0.0,
        endDistanceMeters: Double = route.totalDistanceMeters,
        segment: RouteSegment? = null
    ): GhostTrack {
        val clampedWkg = targetWkg.coerceIn(0.5, 10.0)
        val watts = clampedWkg * max(35.0, profile.riderWeightKg)
        val startD = startDistanceMeters.coerceIn(0.0, max(0.0, route.totalDistanceMeters - 10.0))
        val endD = endDistanceMeters.coerceIn(startD + 10.0, max(startD + 10.0, route.totalDistanceMeters))
        val samples = buildPhysicsSamples(
            route = route,
            startD = startD,
            endD = endD,
            powerWatts = watts,
            profile = profile
        )
        val totalTime = samples.lastOrNull()?.elapsedSeconds ?: 1.0
        val label = name ?: String.format(java.util.Locale.US, "%.1f W/kg Pacer", clampedWkg)
        return GhostTrack(
            id = "physics_wkg_${segment?.id ?: route.id}_${(clampedWkg * 10).roundToInt()}",
            name = label,
            source = GhostSource.PhysicsTargetWkg,
            routeId = route.id,
            routeName = route.name,
            segmentId = segment?.id,
            segmentName = segment?.name,
            totalDistanceMeters = endD - startD,
            totalElapsedSeconds = totalTime,
            averagePowerWatts = watts.roundToInt(),
            samples = samples,
            routeStartOffsetMeters = startD
        )
    }

    /**
     * Computes live ghost position and rider deltas at `(riderDistanceMeters, riderElapsedSeconds)`.
     *
     * Note: If the ghost has a non-zero [GhostTrack.routeStartOffsetMeters], pass the rider's
     * route distance and segment elapsed time (or use [evaluateOnRoute] with `segmentElapsedSeconds`).
     */
    fun evaluate(
        track: GhostTrack,
        route: TrailRoute,
        riderDistanceMeters: Double,
        riderElapsedSeconds: Double
    ): GhostLiveState {
        val samples = track.samples
        val totalDist = max(1.0, track.totalDistanceMeters)
        val totalTime = max(1.0, track.totalElapsedSeconds)

        if (samples.isEmpty()) {
            val pos = RouteEngine.position(route, riderDistanceMeters)
            return GhostLiveState(
                ghostDistanceMeters = track.routeStartOffsetMeters,
                ghostLatitude = pos.coordinate.latitude,
                ghostLongitude = pos.coordinate.longitude,
                ghostHeadingDegrees = pos.headingDegrees,
                ghostProgressFraction = 0.0,
                deltaSeconds = 0.0,
                deltaMeters = 0.0,
                ghostPowerWatts = track.averagePowerWatts,
                ghostSpeedMPS = 0.0,
                estimatedFinishSeconds = totalTime,
                isFinished = false
            )
        }

        val localRiderDist = max(0.0, riderDistanceMeters - track.routeStartOffsetMeters)
        val clampedElapsed = max(0.0, riderElapsedSeconds)

        val ghostStateAtTime = sampleAtTime(samples, clampedElapsed)
        val ghostDistLocal = ghostStateAtTime.distanceMeters
        val ghostTimeAtRiderDist = timeAtDistance(samples, min(localRiderDist, totalDist))
        val isFinished = clampedElapsed >= totalTime

        // Positive deltaSeconds = rider reached this distance sooner than ghost (ahead!)
        val deltaSeconds = if (localRiderDist >= totalDist) {
            totalTime - clampedElapsed
        } else {
            ghostTimeAtRiderDist - clampedElapsed
        }
        val deltaMeters = min(localRiderDist, totalDist) - ghostDistLocal

        val ghostRouteDist = (track.routeStartOffsetMeters + ghostDistLocal)
            .coerceIn(0.0, max(route.totalDistanceMeters, track.routeStartOffsetMeters + totalDist))
        val ghostPos = RouteEngine.position(route, ghostRouteDist)

        val avgRiderSpeed = if (clampedElapsed > 1.0 && localRiderDist > 1.0) {
            localRiderDist / clampedElapsed
        } else {
            0.0
        }
        val estimatedFinish = when {
            localRiderDist >= totalDist -> clampedElapsed
            avgRiderSpeed > 0.5 -> {
                val remaining = max(0.0, totalDist - localRiderDist)
                clampedElapsed + (remaining / avgRiderSpeed)
            }
            else -> totalTime - deltaSeconds
        }

        return GhostLiveState(
            ghostDistanceMeters = ghostRouteDist,
            ghostLatitude = ghostPos.coordinate.latitude,
            ghostLongitude = ghostPos.coordinate.longitude,
            ghostHeadingDegrees = ghostPos.headingDegrees,
            ghostProgressFraction = (ghostDistLocal / totalDist).coerceIn(0.0, 1.0),
            deltaSeconds = deltaSeconds,
            deltaMeters = deltaMeters,
            ghostPowerWatts = ghostStateAtTime.powerWatts ?: track.averagePowerWatts,
            ghostSpeedMPS = ghostStateAtTime.speedMPS,
            estimatedFinishSeconds = estimatedFinish,
            isFinished = isFinished
        )
    }

    /**
     * Estimates constant power required over the remaining distance of a route/segment to finish
     * strictly ahead of [targetTotalSeconds].
     */
    fun requiredWattsToFinishIn(
        route: TrailRoute,
        currentDistanceMeters: Double,
        endDistanceMeters: Double,
        remainingSeconds: Double,
        profile: RiderProfile = RiderProfile()
    ): Int? {
        if (remainingSeconds <= 1.0 || endDistanceMeters <= currentDistanceMeters + 5.0) return null
        var lo = MIN_SOLVE_WATTS
        var hi = 1200.0
        repeat(20) {
            val mid = (lo + hi) * 0.5
            val t = simulateElapsedTime(route, currentDistanceMeters, endDistanceMeters, mid, profile)
            if (t > remainingSeconds) lo = mid else hi = mid
        }
        return ((lo + hi) * 0.5).roundToInt()
    }

    fun buildSummary(
        track: GhostTrack,
        riderElapsedSeconds: Double,
        riderAveragePowerWatts: Int?
    ): GhostRaceSummary = GhostRaceSummary(
        ghostId = track.id,
        ghostName = track.name,
        source = track.source,
        ghostTotalSeconds = track.totalElapsedSeconds,
        riderTotalSeconds = riderElapsedSeconds,
        deltaSeconds = track.totalElapsedSeconds - riderElapsedSeconds,
        ghostAveragePowerWatts = track.averagePowerWatts,
        riderAveragePowerWatts = riderAveragePowerWatts
    )

    internal fun simulateElapsedTime(
        route: TrailRoute,
        startD: Double,
        endD: Double,
        powerWatts: Double,
        profile: RiderProfile
    ): Double {
        var t = 0.0
        var d = startD
        while (d < endD) {
            val step = min(SAMPLE_STEP_METERS, endD - d)
            val pos = RouteEngine.position(route, d + step * 0.5)
            val speed = max(
                0.8,
                PhysicsEngine.steadyStateSpeed(
                    powerWatts = powerWatts,
                    gradePercent = pos.gradePercent,
                    elevationMeters = pos.elevationMeters,
                    crr = route.surfaceType.crr,
                    totalMassKg = profile.totalMassKg,
                    cda = profile.cda
                )
            )
            t += step / speed
            d += step
        }
        return t
    }

    private fun buildPhysicsSamples(
        route: TrailRoute,
        startD: Double,
        endD: Double,
        powerWatts: Double,
        profile: RiderProfile
    ): List<GhostSample> {
        val span = endD - startD
        val step = min(SAMPLE_STEP_METERS, max(10.0, span / 80.0))
        val samples = mutableListOf<GhostSample>()
        var t = 0.0
        var d = startD
        val startPos = RouteEngine.position(route, startD)
        val initialSpeed = max(
            0.8,
            PhysicsEngine.steadyStateSpeed(
                powerWatts = powerWatts,
                gradePercent = startPos.gradePercent,
                elevationMeters = startPos.elevationMeters,
                crr = route.surfaceType.crr,
                totalMassKg = profile.totalMassKg,
                cda = profile.cda
            )
        )
        samples.add(
            GhostSample(
                distanceMeters = 0.0,
                elapsedSeconds = 0.0,
                powerWatts = powerWatts.roundToInt(),
                speedMPS = initialSpeed,
                elevationMeters = startPos.elevationMeters
            )
        )

        while (d < endD - 0.01) {
            val ds = min(step, endD - d)
            val midPos = RouteEngine.position(route, d + ds * 0.5)
            val speed = max(
                0.8,
                PhysicsEngine.steadyStateSpeed(
                    powerWatts = powerWatts,
                    gradePercent = midPos.gradePercent,
                    elevationMeters = midPos.elevationMeters,
                    crr = route.surfaceType.crr,
                    totalMassKg = profile.totalMassKg,
                    cda = profile.cda
                )
            )
            t += ds / speed
            d += ds
            val endPos = RouteEngine.position(route, d)
            samples.add(
                GhostSample(
                    distanceMeters = d - startD,
                    elapsedSeconds = t,
                    powerWatts = powerWatts.roundToInt(),
                    speedMPS = speed,
                    elevationMeters = endPos.elevationMeters
                )
            )
        }
        return samples
    }

    private fun sampleAtTime(samples: List<GhostSample>, elapsedSeconds: Double): GhostSample {
        if (elapsedSeconds <= samples.first().elapsedSeconds) return samples.first()
        if (elapsedSeconds >= samples.last().elapsedSeconds) return samples.last()

        var lo = 0
        var hi = samples.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (samples[mid].elapsedSeconds <= elapsedSeconds) lo = mid else hi = mid
        }
        val a = samples[lo]
        val b = samples[hi]
        val dt = b.elapsedSeconds - a.elapsedSeconds
        val f = if (dt > 1e-6) ((elapsedSeconds - a.elapsedSeconds) / dt).coerceIn(0.0, 1.0) else 0.0
        val dist = a.distanceMeters + f * (b.distanceMeters - a.distanceMeters)
        val speed = a.speedMPS + f * (b.speedMPS - a.speedMPS)
        val power = if (a.powerWatts != null && b.powerWatts != null) {
            (a.powerWatts + f * (b.powerWatts - a.powerWatts)).roundToInt()
        } else {
            a.powerWatts ?: b.powerWatts
        }
        val elev = a.elevationMeters + f * (b.elevationMeters - a.elevationMeters)
        return GhostSample(
            distanceMeters = dist,
            elapsedSeconds = elapsedSeconds,
            powerWatts = power,
            speedMPS = speed,
            elevationMeters = elev
        )
    }

    private fun timeAtDistance(samples: List<GhostSample>, distanceMeters: Double): Double {
        if (distanceMeters <= samples.first().distanceMeters) return samples.first().elapsedSeconds
        if (distanceMeters >= samples.last().distanceMeters) return samples.last().elapsedSeconds

        var lo = 0
        var hi = samples.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (samples[mid].distanceMeters <= distanceMeters) lo = mid else hi = mid
        }
        val a = samples[lo]
        val b = samples[hi]
        val dd = b.distanceMeters - a.distanceMeters
        val f = if (dd > 1e-6) ((distanceMeters - a.distanceMeters) / dd).coerceIn(0.0, 1.0) else 0.0
        return a.elapsedSeconds + f * (b.elapsedSeconds - a.elapsedSeconds)
    }

    fun parseStravaTimeString(text: String?): Double? {
        val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cleaned = raw.lowercase(java.util.Locale.US).replace(" ", "")
        if (cleaned.endsWith("s") && !cleaned.contains(":")) {
            val secs = cleaned.dropLast(1).toDoubleOrNull()
            return if (secs != null && secs > 0.0) secs else null
        }
        val parts = cleaned.split(":").mapNotNull { it.toDoubleOrNull() }
        if (parts.isEmpty()) return null
        return when (parts.size) {
            1 -> if (parts[0] > 0.0) parts[0] else null
            2 -> parts[0] * 60.0 + parts[1]
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            else -> null
        }
    }

    fun formatGapMeters(deltaMeters: Double): String {
        val sign = if (deltaMeters >= 0.0) "+" else "-"
        return String.format(java.util.Locale.US, "%s%.0fm", sign, abs(deltaMeters))
    }
}
