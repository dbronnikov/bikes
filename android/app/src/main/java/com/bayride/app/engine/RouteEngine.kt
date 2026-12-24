package com.bayride.app.engine

import android.content.res.AssetManager
import com.bayride.app.model.ElevationBin
import com.bayride.app.model.LatLon
import com.bayride.app.model.RoutePosition
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.TurnDirection
import com.bayride.app.model.UpcomingClimbSummary
import com.bayride.app.model.UpcomingTurnSummary
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object RouteEngine {
    const val ROUTES_ASSET_DIR: String = "routes"

    private val json = Json { ignoreUnknownKeys = true }

    val bundledRouteOrder: List<String> = listOf(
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
    )

    fun decodeRouteJson(rawJson: String): TrailRoute? =
        runCatching { json.decodeFromString(TrailRoute.serializer(), rawJson) }.getOrNull()

    fun loadBundledRoutes(assetManager: AssetManager): List<TrailRoute> {
        val routesById = LinkedHashMap<String, TrailRoute>()

        for (id in bundledRouteOrder) {
            val raw = runCatching {
                assetManager.open("$ROUTES_ASSET_DIR/$id.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: continue
            val route = decodeRouteJson(raw) ?: continue
            routesById[route.id] = route
        }

        // Preserve curated order first, then append any additional bundled JSON routes
        val ordered = bundledRouteOrder.mapNotNull { routesById[it] }.toMutableList()
        val extraFiles = runCatching { assetManager.list(ROUTES_ASSET_DIR).orEmpty() }.getOrDefault(emptyArray())
        for (fileName in extraFiles.sorted()) {
            if (!fileName.endsWith(".json", ignoreCase = true)) continue
            val raw = runCatching {
                assetManager.open("$ROUTES_ASSET_DIR/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: continue
            val route = decodeRouteJson(raw) ?: continue
            if (!routesById.containsKey(route.id)) {
                routesById[route.id] = route
                ordered.add(route)
            }
        }
        return ordered
    }

    /**
     * Loads bundled routes directly from a filesystem directory (useful for JVM unit tests).
     */
    fun loadBundledRoutesFromDirectory(directory: File): List<TrailRoute> {
        if (!directory.isDirectory) return emptyList()
        val routesById = LinkedHashMap<String, TrailRoute>()

        for (id in bundledRouteOrder) {
            val file = File(directory, "$id.json")
            if (!file.isFile) continue
            val route = runCatching { decodeRouteJson(file.readText(Charsets.UTF_8)) }.getOrNull() ?: continue
            routesById[route.id] = route
        }

        val ordered = bundledRouteOrder.mapNotNull { routesById[it] }.toMutableList()
        val extraFiles = directory.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }
            .orEmpty()
            .sortedBy { it.name }
        for (file in extraFiles) {
            val route = runCatching { decodeRouteJson(file.readText(Charsets.UTF_8)) }.getOrNull() ?: continue
            if (!routesById.containsKey(route.id)) {
                routesById[route.id] = route
                ordered.add(route)
            }
        }
        return ordered
    }

    fun interpolateHeading(fromDeg: Double, toDeg: Double, fraction: Double): Double {
        val a = normalizeDegrees(fromDeg)
        val b = normalizeDegrees(toDeg)
        var delta = b - a
        if (delta > 180.0) {
            delta -= 360.0
        } else if (delta < -180.0) {
            delta += 360.0
        }
        return normalizeDegrees(a + delta * fraction)
    }

    fun normalizeDegrees(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    /**
     * Signed shortest angular delta from [fromDeg] to [toDeg] in [-180.0, 180.0].
     * Positive = clockwise / right turn, negative = counter-clockwise / left turn.
     */
    fun angularDeltaDegrees(fromDeg: Double, toDeg: Double): Double {
        var delta = normalizeDegrees(toDeg) - normalizeDegrees(fromDeg)
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return delta
    }

    /**
     * Samples forward positions along [route] starting at [startDistanceMeters] out to
     * [maxDistanceAheadMeters] in [stepMeters] increments (used for AR ground-plane road guide
     * and curve-steered vanishing point calculation).
     */
    fun lookAheadPoints(
        route: TrailRoute,
        startDistanceMeters: Double,
        maxDistanceAheadMeters: Double = 150.0,
        stepMeters: Double = 10.0
    ): List<RoutePosition> {
        if (route.points.size < 2 || maxDistanceAheadMeters <= 0.0 || stepMeters <= 0.0) {
            return emptyList()
        }
        val total = max(route.totalDistanceMeters, route.points.last().distanceMeters)
        val clampedStart = startDistanceMeters.coerceIn(0.0, total)
        val endDist = min(total, clampedStart + maxDistanceAheadMeters)
        if (endDist <= clampedStart + 0.5) return emptyList()

        val result = mutableListOf<RoutePosition>()
        var d = clampedStart
        while (d <= endDist - 0.1) {
            result.add(position(route, d))
            d += stepMeters
        }
        if (result.isEmpty() || abs(result.last().distanceMeters - endDist) > 1.0) {
            result.add(position(route, endDist))
        }
        return result
    }

    /**
     * Detects the most salient upcoming corner or hairpin within [lookaheadMeters].
     * Uses a 60m multi-step bend window to suppress GPS jitter while accurately measuring switchbacks.
     */
    fun upcomingTurn(
        route: TrailRoute,
        distanceMeters: Double,
        lookaheadMeters: Double = 220.0
    ): UpcomingTurnSummary? {
        if (route.points.size < 3 || lookaheadMeters < 30.0) return null
        val total = max(route.totalDistanceMeters, route.points.last().distanceMeters)
        if (distanceMeters >= total - 25.0) return null

        val bendWindow = 60.0
        val step = 10.0
        var bestAbsDelta = 0.0
        var bestDelta = 0.0
        var bestAheadDist = 0.0

        var ahead = 10.0
        while (ahead <= lookaheadMeters) {
            val dEntry = distanceMeters + ahead
            val dExit = min(total, dEntry + bendWindow)
            if (dExit - dEntry < 25.0) break

            val p0 = position(route, dEntry)
            val p1 = position(route, dEntry + (dExit - dEntry) / 3.0)
            val p2 = position(route, dEntry + (dExit - dEntry) * (2.0 / 3.0))
            val p3 = position(route, dExit)
            // Sum three sub-segments so 180-degree hairpins never alias across +-180 deg.
            val delta = angularDeltaDegrees(p0.headingDegrees, p1.headingDegrees) +
                angularDeltaDegrees(p1.headingDegrees, p2.headingDegrees) +
                angularDeltaDegrees(p2.headingDegrees, p3.headingDegrees)
            val absDelta = abs(delta)

            if (absDelta >= 28.0) {
                if (bestAbsDelta == 0.0) {
                    bestAbsDelta = absDelta
                    bestDelta = delta
                    bestAheadDist = ahead
                } else if (ahead - bestAheadDist <= 65.0 && absDelta > bestAbsDelta) {
                    bestAbsDelta = absDelta
                    bestDelta = delta
                    bestAheadDist = ahead
                } else if (bestAbsDelta >= 45.0 && ahead > bestAheadDist + 65.0) {
                    break
                }
            }
            ahead += step
        }

        if (bestAbsDelta < 28.0) return null
        val isLeft = bestDelta < 0.0
        val dir = when {
            bestAbsDelta >= 130.0 -> if (isLeft) TurnDirection.HAIRPIN_LEFT else TurnDirection.HAIRPIN_RIGHT
            bestAbsDelta >= 90.0 -> if (isLeft) TurnDirection.SHARP_LEFT else TurnDirection.SHARP_RIGHT
            bestAbsDelta >= 52.0 -> if (isLeft) TurnDirection.LEFT else TurnDirection.RIGHT
            else -> if (isLeft) TurnDirection.SLIGHT_LEFT else TurnDirection.SLIGHT_RIGHT
        }
        return UpcomingTurnSummary(
            direction = dir,
            deltaDegrees = bestDelta,
            distanceMeters = bestAheadDist
        )
    }

    fun position(route: TrailRoute, distanceMeters: Double): RoutePosition {
        val pts = route.points
        if (pts.isEmpty()) {
            return RoutePosition(
                coordinate = LatLon(latitude = 37.8270, longitude = -122.4997),
                elevationMeters = 0.0,
                gradePercent = 0.0,
                headingDegrees = 0.0,
                distanceMeters = 0.0,
                progressFraction = 0.0,
                remainingDistanceMeters = 0.0,
                upcomingMaxGradePercent = 0.0,
                upcomingSteepDistanceMeters = null,
                surfaceType = route.surfaceType,
                pointIndex = 0
            )
        }

        val total = max(route.totalDistanceMeters, pts.last().distanceMeters)
        val clamped = max(0.0, min(distanceMeters, total))

        if (pts.size == 1 || clamped <= pts[0].distanceMeters) {
            val climb = upcomingClimbSummary(route = route, distanceMeters = clamped, lookaheadMeters = 450.0)
            return RoutePosition(
                coordinate = pts[0].coordinate,
                elevationMeters = pts[0].elevationMeters,
                gradePercent = pts[0].gradePercent,
                headingDegrees = pts[0].headingDegrees,
                distanceMeters = clamped,
                progressFraction = 0.0,
                remainingDistanceMeters = max(0.0, total - clamped),
                upcomingMaxGradePercent = climb.maxGradePercent,
                upcomingSteepDistanceMeters = climb.distanceToSteepMeters,
                surfaceType = route.surfaceType,
                pointIndex = 0
            )
        }

        if (clamped >= pts[pts.size - 1].distanceMeters) {
            val last = pts[pts.size - 1]
            return RoutePosition(
                coordinate = last.coordinate,
                elevationMeters = last.elevationMeters,
                gradePercent = last.gradePercent,
                headingDegrees = last.headingDegrees,
                distanceMeters = total,
                progressFraction = 1.0,
                remainingDistanceMeters = 0.0,
                upcomingMaxGradePercent = last.gradePercent,
                upcomingSteepDistanceMeters = null,
                surfaceType = route.surfaceType,
                pointIndex = pts.size - 1
            )
        }

        // Binary search for segment [low, low + 1] containing clamped distance
        var low = 0
        var high = pts.size - 1
        while (low + 1 < high) {
            val mid = (low + high) / 2
            if (pts[mid].distanceMeters <= clamped) {
                low = mid
            } else {
                high = mid
            }
        }

        val p0 = pts[low]
        val p1 = pts[low + 1]
        val segDist = p1.distanceMeters - p0.distanceMeters
        val frac = if (segDist > 0.0001) {
            ((clamped - p0.distanceMeters) / segDist).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val lat = p0.latitude + frac * (p1.latitude - p0.latitude)
        val lon = p0.longitude + frac * (p1.longitude - p0.longitude)
        val elev = p0.elevationMeters + frac * (p1.elevationMeters - p0.elevationMeters)
        val grade = p0.gradePercent + frac * (p1.gradePercent - p0.gradePercent)
        val heading = interpolateHeading(fromDeg = p0.headingDegrees, toDeg = p1.headingDegrees, fraction = frac)
        val progress = if (total > 0.0) clamped / total else 0.0
        val climb = upcomingClimbSummary(route = route, distanceMeters = clamped, lookaheadMeters = 450.0)

        return RoutePosition(
            coordinate = LatLon(latitude = lat, longitude = lon),
            elevationMeters = elev,
            gradePercent = grade,
            headingDegrees = heading,
            distanceMeters = clamped,
            progressFraction = progress,
            remainingDistanceMeters = max(0.0, total - clamped),
            upcomingMaxGradePercent = climb.maxGradePercent,
            upcomingSteepDistanceMeters = climb.distanceToSteepMeters,
            surfaceType = route.surfaceType,
            pointIndex = low
        )
    }

    fun upcomingClimbSummary(
        route: TrailRoute,
        distanceMeters: Double,
        lookaheadMeters: Double = 450.0
    ): UpcomingClimbSummary {
        val pts = route.points
        if (pts.isEmpty()) {
            return UpcomingClimbSummary(maxGradePercent = 0.0, distanceToSteepMeters = null)
        }
        val endDist = distanceMeters + lookaheadMeters
        var maxGrade = -100.0
        var distToMax: Double? = null

        for (p in pts) {
            if (p.distanceMeters < distanceMeters) continue
            if (p.distanceMeters > endDist) break
            if (p.gradePercent > maxGrade) {
                maxGrade = p.gradePercent
                distToMax = max(0.0, p.distanceMeters - distanceMeters)
            }
        }
        if (maxGrade == -100.0) {
            return UpcomingClimbSummary(
                maxGradePercent = pts.last().gradePercent,
                distanceToSteepMeters = null
            )
        }
        return UpcomingClimbSummary(maxGradePercent = maxGrade, distanceToSteepMeters = distToMax)
    }

    fun resampleElevationProfile(route: TrailRoute, bins: Int = 90): List<ElevationBin> {
        if (route.points.size < 2 || bins < 2) return emptyList()
        val total = max(route.totalDistanceMeters, route.points.last().distanceMeters)
        if (total <= 0.0) return emptyList()

        val result = ArrayList<ElevationBin>(bins)
        for (i in 0 until bins) {
            val frac = i.toDouble() / (bins - 1).toDouble()
            val d = frac * total
            val pos = position(route = route, distanceMeters = d)
            result.add(
                ElevationBin(
                    distanceMeters = d,
                    elevationMeters = pos.elevationMeters,
                    gradePercent = pos.gradePercent,
                    fraction = frac
                )
            )
        }
        return result
    }

    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val r = 6_371_000.0
        val phi1 = lat1 * PI / 180.0
        val phi2 = lat2 * PI / 180.0
        val dphi = (lat2 - lat1) * PI / 180.0
        val dlam = (lon2 - lon1) * PI / 180.0
        val sinHalfPhi = sin(dphi / 2.0)
        val sinHalfLam = sin(dlam / 2.0)
        val a = sinHalfPhi * sinHalfPhi + cos(phi1) * cos(phi2) * sinHalfLam * sinHalfLam
        return 2.0 * r * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }

    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val phi1 = lat1 * PI / 180.0
        val phi2 = lat2 * PI / 180.0
        val dlam = (lon2 - lon1) * PI / 180.0
        val y = sin(dlam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dlam)
        return normalizeDegrees(atan2(y, x) * 180.0 / PI)
    }

    fun gaussianSmooth(
        distances: DoubleArray,
        values: DoubleArray,
        sigmaMeters: Double = 45.0
    ): DoubleArray {
        val n = values.size
        if (n <= 2 || distances.size != n) return values.copyOf()
        val twoSigmaSq = 2.0 * sigmaMeters * sigmaMeters
        val window = sigmaMeters * 3.0
        val out = DoubleArray(n)

        for (i in 0 until n) {
            val di = distances[i]
            var wSum = 0.0
            var vSum = 0.0

            var j = i
            while (j >= 0 && (di - distances[j]) <= window) {
                val delta = di - distances[j]
                val w = exp(-(delta * delta) / twoSigmaSq)
                wSum += w
                vSum += w * values[j]
                j -= 1
            }
            j = i + 1
            while (j < n && (distances[j] - di) <= window) {
                val delta = distances[j] - di
                val w = exp(-(delta * delta) / twoSigmaSq)
                wSum += w
                vSum += w * values[j]
                j += 1
            }
            out[i] = if (wSum > 0.0) vSum / wSum else values[i]
        }
        return out
    }

    fun gaussianSmooth(
        distances: List<Double>,
        values: List<Double>,
        sigmaMeters: Double = 45.0
    ): List<Double> = gaussianSmooth(distances.toDoubleArray(), values.toDoubleArray(), sigmaMeters).toList()
}
