package com.bayride.app

import com.bayride.app.engine.GhostEngine
import com.bayride.app.integrations.FitFileEncoder
import com.bayride.app.integrations.GhostCodecException
import com.bayride.app.integrations.GhostFileCodec
import com.bayride.app.model.GhostFilePayload
import com.bayride.app.model.GhostSample
import com.bayride.app.model.GhostSource
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.StravaStreamSet
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TelemetrySample
import com.bayride.app.model.TrailRoute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.math.abs

class GhostEngineTest {

    private fun sampleClimbRoute(lengthMeters: Double = 3000.0, gradePercent: Double = 7.0): TrailRoute {
        val steps = 30
        val points = (0..steps).map { i ->
            val d = lengthMeters * i / steps
            RoutePoint(
                latitude = 37.38 + (i * 0.0008),
                longitude = -122.26 - (i * 0.0006),
                elevationMeters = 100.0 + d * (gradePercent / 100.0),
                distanceMeters = d,
                gradePercent = gradePercent,
                headingDegrees = 315.0
            )
        }
        return TrailRoute(
            id = "test_climb",
            name = "Test Climb",
            region = "Peninsula",
            subtitle = "3.0 km • 210 m",
            description = "Synthetic climb for unit tests",
            difficulty = RouteDifficulty.hard,
            surfaceType = SurfaceType.pavedSmooth,
            totalDistanceMeters = lengthMeters,
            totalElevationGainMeters = lengthMeters * (gradePercent / 100.0),
            totalElevationLossMeters = 0.0,
            maxGradePercent = gradePercent,
            averageGradePercent = gradePercent,
            points = points
        )
    }

    @Test
    fun physicsTargetTimeSolvesWithinTightTolerance() {
        val route = sampleClimbRoute()
        val profile = RiderProfile(riderWeightKg = 72.0, bikeWeightKg = 8.0, ftpWatts = 280)
        val targetSeconds = 720.0

        val ghost = GhostEngine.physicsTargetTime(
            route = route,
            targetElapsedSeconds = targetSeconds,
            profile = profile,
            name = "KOM Pacer"
        )

        assertEquals(GhostSource.PhysicsTargetTime, ghost.source)
        assertEquals(route.totalDistanceMeters, ghost.totalDistanceMeters, 1.0)
        assertTrue(
            "Expected solved time close to $targetSeconds, got ${ghost.totalElapsedSeconds}",
            abs(ghost.totalElapsedSeconds - targetSeconds) < 3.0
        )
        assertNotNull(ghost.averagePowerWatts)
        assertTrue((ghost.averagePowerWatts ?: 0) in 100..600)
        assertTrue(ghost.samples.size >= 10)
    }

    @Test
    fun physicsTargetWkgScalesWithRiderWeight() {
        val route = sampleClimbRoute()
        val profile = RiderProfile(riderWeightKg = 70.0, bikeWeightKg = 8.0)

        val slow = GhostEngine.physicsTargetWkg(route, targetWkg = 2.5, profile = profile)
        val fast = GhostEngine.physicsTargetWkg(route, targetWkg = 4.0, profile = profile)

        assertEquals(GhostSource.PhysicsTargetWkg, slow.source)
        assertEquals(175, slow.averagePowerWatts)
        assertEquals(280, fast.averagePowerWatts)
        assertTrue("Higher W/kg should finish faster", fast.totalElapsedSeconds < slow.totalElapsedSeconds)
    }

    @Test
    fun evaluateReportsAheadAndBehindDeltasCorrectly() {
        val route = sampleClimbRoute(lengthMeters = 1000.0, gradePercent = 5.0)
        val track = GhostTrack(
            name = "Constant 5 m/s",
            source = GhostSource.LocalHistory,
            routeId = route.id,
            totalDistanceMeters = 1000.0,
            totalElapsedSeconds = 200.0,
            averagePowerWatts = 220,
            samples = listOf(
                GhostSample(distanceMeters = 0.0, elapsedSeconds = 0.0, powerWatts = 220, speedMPS = 5.0),
                GhostSample(distanceMeters = 500.0, elapsedSeconds = 100.0, powerWatts = 220, speedMPS = 5.0),
                GhostSample(distanceMeters = 1000.0, elapsedSeconds = 200.0, powerWatts = 220, speedMPS = 5.0)
            )
        )

        // Rider at 550m after 100s -> ahead by 50m and 10s
        val ahead = GhostEngine.evaluate(track, route, riderDistanceMeters = 550.0, riderElapsedSeconds = 100.0)
        assertTrue(ahead.isAhead)
        assertEquals(50.0, ahead.deltaMeters, 0.5)
        assertEquals(10.0, ahead.deltaSeconds, 0.5)
        assertEquals(500.0, ahead.ghostDistanceMeters, 0.5)
        assertEquals(0.5, ahead.ghostProgressFraction, 0.01)
        assertFalse(ahead.isFinished)

        // Rider at 400m after 100s -> behind by 100m and 20s
        val behind = GhostEngine.evaluate(track, route, riderDistanceMeters = 400.0, riderElapsedSeconds = 100.0)
        assertFalse(behind.isAhead)
        assertEquals(-100.0, behind.deltaMeters, 0.5)
        assertEquals(-20.0, behind.deltaSeconds, 0.5)
    }

    @Test
    fun ghostFileCodecRoundTripsLocalHistoryAndUsesV1Schema() {
        val localTrack = GhostTrack(
            id = "local_42",
            name = "Morning OLH",
            source = GhostSource.LocalHistory,
            routeId = "old_la_honda",
            routeName = "Old La Honda",
            createdAt = "2026-12-23T12:00:00Z",
            totalDistanceMeters = 500.0,
            totalElapsedSeconds = 100.0,
            averagePowerWatts = 265,
            samples = listOf(
                GhostSample(0.0, 0.0, 260, 5.0, 120.0),
                GhostSample(250.0, 50.0, 270, 5.0, 140.0),
                GhostSample(500.0, 100.0, 265, 5.0, 160.0)
            )
        )

        val encoded = GhostFileCodec.encodeToString(localTrack).getOrThrow()
        val root = Json.parseToJsonElement(encoded).jsonObject
        assertEquals(GhostFilePayload.FORMAT_V1, root["format"]?.jsonPrimitive?.content)
        assertEquals("localHistory", root["source"]?.jsonPrimitive?.content)

        val decoded = GhostFileCodec.decodeBayRideGhost(encoded).getOrThrow()
        assertEquals(GhostSource.ImportedFile, decoded.source) // Imported tracks cannot be re-exported
        assertEquals(localTrack.name, decoded.name)
        assertEquals(localTrack.totalDistanceMeters, decoded.totalDistanceMeters, 0.1)
        assertEquals(localTrack.totalElapsedSeconds, decoded.totalElapsedSeconds, 0.1)
        assertEquals(3, decoded.samples.size)

        // Strict compliance: re-exporting an imported ghost is refused
        val reExport = GhostFileCodec.encode(decoded)
        assertTrue(reExport.isFailure)
        assertTrue(reExport.exceptionOrNull() is GhostCodecException.UnsupportedSource)
    }

    @Test
    fun ghostFileCodecStrictlyRefusesStravaExport() {
        val stravaTrack = GhostTrack(
            id = "strava_999",
            name = "Strava PR",
            source = GhostSource.StravaEffort,
            segmentId = "8109834",
            totalDistanceMeters = 1000.0,
            totalElapsedSeconds = 200.0,
            samples = listOf(
                GhostSample(0.0, 0.0, 290, 5.0, 100.0),
                GhostSample(1000.0, 200.0, 300, 5.0, 180.0)
            )
        )

        val result = GhostFileCodec.encode(stravaTrack)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GhostCodecException.StravaExportForbidden)
    }

    @Test
    fun ghostFileCodecRefusesPhysicsGhostExport() {
        val route = sampleClimbRoute(lengthMeters = 1000.0)
        val physicsTrack = GhostEngine.physicsTargetWkg(route, targetWkg = 3.5)
        val result = GhostFileCodec.encode(physicsTrack)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GhostCodecException.UnsupportedSource)
    }

    @Test
    fun ghostFileCodecParsesTimedGpx() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Friend Ride</name>
                <trkseg>
                  <trkpt lat="37.3800" lon="-122.2600"><ele>100</ele><time>2026-12-23T10:00:00Z</time><extensions><power>240</power></extensions></trkpt>
                  <trkpt lat="37.3810" lon="-122.2600"><ele>108</ele><time>2026-12-23T10:00:20Z</time><extensions><power>260</power></extensions></trkpt>
                  <trkpt lat="37.3820" lon="-122.2600"><ele>116</ele><time>2026-12-23T10:00:40Z</time><extensions><power>250</power></extensions></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val track = GhostFileCodec.decodeStream(ByteArrayInputStream(gpx.toByteArray(Charsets.UTF_8))).getOrThrow()
        assertEquals("Friend Ride", track.name)
        assertEquals(GhostSource.ImportedFile, track.source)
        assertEquals(40.0, track.totalElapsedSeconds, 0.1)
        assertEquals(3, track.samples.size)
        assertEquals(250, track.averagePowerWatts)
        assertTrue(track.totalDistanceMeters > 200.0)
    }

    @Test
    fun bestLocalGhostSelectsFastestCompletedRide() {
        val route = sampleClimbRoute(lengthMeters = 1000.0)
        fun ride(id: String, elapsed: Double, dist: Double) = RideRecord(
            id = id,
            routeId = route.id,
            routeName = route.name,
            startEpochMillis = 1000L,
            endEpochMillis = 1000L + (elapsed * 1000).toLong(),
            elapsedSeconds = elapsed,
            movingSeconds = elapsed,
            totalDistanceMeters = dist,
            totalElevationGainMeters = 70.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 240,
            maxPowerWatts = 320,
            normalizedPowerWatts = 245,
            averageCadenceRPM = 84.0,
            maxCadenceRPM = 96.0,
            averageSpeedMPS = dist / elapsed,
            maxSpeedMPS = 6.0,
            totalCalories = 100.0,
            intensityFactor = 0.9,
            tss = 20.0,
            samples = listOf(
                TelemetrySample(timestampEpochMillis = 1000L, elapsedSeconds = 0.0, latitude = 37.38, longitude = -122.26, elevationMeters = 100.0, distanceMeters = 0.0, speedMetersPerSecond = 5.0, powerWatts = 230, cadenceRPM = 82.0, gradePercent = 7.0, commandedTiltPercent = 7.0, caloriesAccumulated = 0.0),
                TelemetrySample(timestampEpochMillis = 2000L, elapsedSeconds = elapsed, latitude = 37.39, longitude = -122.27, elevationMeters = 170.0, distanceMeters = dist, speedMetersPerSecond = 5.0, powerWatts = 250, cadenceRPM = 86.0, gradePercent = 7.0, commandedTiltPercent = 7.0, caloriesAccumulated = 50.0)
            )
        )

        val rides = listOf(
            ride("short_abort", elapsed = 50.0, dist = 300.0), // Too short (<85%)
            ride("slow_full", elapsed = 240.0, dist = 1000.0),
            ride("fast_full", elapsed = 190.0, dist = 1000.0)
        )

        val best = GhostEngine.bestLocalGhost(rides, route)
        assertNotNull(best)
        assertEquals("local_fast_full", best!!.id)
        assertEquals(GhostSource.LocalHistory, best.source)
        assertEquals(190.0, best.totalElapsedSeconds, 0.1)
    }

    @Test
    fun fromStravaEffortStreamsCreatesNonExportableTrack() {
        val streams = StravaStreamSet(
            distance = listOf(0.0, 250.0, 500.0),
            time = listOf(0.0, 45.0, 90.0),
            watts = listOf(280.0, 300.0, 310.0),
            altitude = listOf(100.0, 120.0, 140.0)
        )
        val track = GhostEngine.fromStravaEffortStreams(
            effortId = 123L,
            segmentId = 8109834L,
            segmentName = "Old La Honda",
            routeId = "old_la_honda",
            routeStartOffsetMeters = 120.0,
            streams = streams,
            label = "My Strava PR"
        )
        assertNotNull(track)
        assertEquals(GhostSource.StravaEffort, track!!.source)
        assertFalse(track.isExportable)
        assertEquals(120.0, track.routeStartOffsetMeters, 0.1)
        assertEquals(297, track.averagePowerWatts)
    }

    @Test
    fun parseStravaTimeStringHandlesSecondsMinutesHours() {
        assertEquals(45.0, GhostEngine.parseStravaTimeString("45s")!!, 0.001)
        assertEquals(45.0, GhostEngine.parseStravaTimeString("45")!!, 0.001)
        assertEquals(270.0, GhostEngine.parseStravaTimeString("4:30")!!, 0.001)
        assertEquals(4520.0, GhostEngine.parseStravaTimeString("1:15:20")!!, 0.001)
        assertEquals(null, GhostEngine.parseStravaTimeString(null))
        assertEquals(null, GhostEngine.parseStravaTimeString("  "))
    }

    @Test
    fun ghostFileCodecDecodesTimedFitAndDispatchesByExtension() {
        val route = sampleClimbRoute(lengthMeters = 1000.0, gradePercent = 5.0)
        val fitBytes = FitFileEncoder.encodeCourse(route)

        val decoded = GhostFileCodec.importGhost(fitBytes, fileExtension = ".fit", fallbackName = "Course").getOrThrow()
        assertEquals(GhostSource.ImportedFile, decoded.source)
        assertEquals("Test Climb", decoded.name)
        assertTrue(decoded.totalDistanceMeters > 900.0)
        assertTrue(decoded.totalElapsedSeconds > 0.0)
        assertTrue(decoded.samples.size >= 2)
        // Non-null wire compatibility
        assertTrue(decoded.samples.all { it.speedMPS >= 0.0 && it.elevationMeters.isFinite() })

        // Auto-detect via decodeBytes
        val autoDetected = GhostFileCodec.decodeBytes(fitBytes).getOrThrow()
        assertEquals("Test Climb", autoDetected.name)
    }
}
