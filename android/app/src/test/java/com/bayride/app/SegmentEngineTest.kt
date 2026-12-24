package com.bayride.app

import com.bayride.app.engine.GhostEngine
import com.bayride.app.engine.SegmentEngine
import com.bayride.app.engine.SegmentTracker
import com.bayride.app.model.LatLon
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.model.SegmentSource
import com.bayride.app.model.StravaAthleteSegmentStats
import com.bayride.app.model.StravaDetailedSegment
import com.bayride.app.model.StravaLocalLegend
import com.bayride.app.model.StravaRouteSummary
import com.bayride.app.model.StravaSummarySegment
import com.bayride.app.model.StravaXoms
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentEngineTest {

    private fun testRoute(): TrailRoute {
        val points = (0..20).map { i ->
            val d = i * 100.0
            RoutePoint(
                latitude = 37.3800 + i * 0.0009,
                longitude = -122.2600,
                elevationMeters = 100.0 + i * 6.0,
                distanceMeters = d,
                gradePercent = 6.0,
                headingDegrees = 0.0
            )
        }
        return TrailRoute(
            id = "old_la_honda",
            name = "Old La Honda",
            region = "Peninsula",
            subtitle = "2.0 km",
            description = "Test route",
            difficulty = RouteDifficulty.moderate,
            surfaceType = SurfaceType.pavedSmooth,
            totalDistanceMeters = 2000.0,
            totalElevationGainMeters = 120.0,
            totalElevationLossMeters = 0.0,
            maxGradePercent = 8.0,
            averageGradePercent = 6.0,
            points = points
        )
    }

    private fun testSegment(route: TrailRoute): RouteSegment = RouteSegment(
        id = "olh_test",
        routeId = route.id,
        stravaSegmentId = 8109834L,
        name = "OLH Climb",
        startDistanceMeters = 500.0,
        endDistanceMeters = 1500.0,
        distanceMeters = 1000.0,
        averageGradePercent = 6.0,
        elevationGainMeters = 60.0,
        climbCategory = 2,
        startLatitude = route.points[5].latitude,
        startLongitude = route.points[5].longitude,
        endLatitude = route.points[15].latitude,
        endLongitude = route.points[15].longitude,
        verifiedStravaId = true,
        prElapsedSeconds = 220.0,
        komElapsedSeconds = 175.0
    )

    @Test
    fun trackerTransitionsIdleApproachingActiveCompletedAndExpiresBanner() {
        val route = testRoute()
        val seg = testSegment(route)
        val ghost = GhostEngine.physicsTargetTime(
            route = route,
            targetElapsedSeconds = 200.0,
            name = "PR Ghost",
            startDistanceMeters = seg.startDistanceMeters,
            endDistanceMeters = seg.endDistanceMeters,
            segment = seg
        )
        val tracker = SegmentTracker(listOf(seg))

        // Far away -> Idle
        val p1 = tracker.update(route, distanceMeters = 100.0, elapsedSeconds = 20.0, dt = 1.0, powerWatts = 250, heartRateBPM = 150, activeGhost = ghost)
        assertTrue(p1 is SegmentLivePhase.Idle)

        // Within 250m -> Approaching
        val p2 = tracker.update(route, distanceMeters = 320.0, elapsedSeconds = 60.0, dt = 1.0, powerWatts = 255, heartRateBPM = 155, activeGhost = ghost)
        assertTrue(p2 is SegmentLivePhase.Approaching)
        assertEquals(180.0, (p2 as SegmentLivePhase.Approaching).distanceToStartMeters, 0.5)

        // Cross start -> Active
        val p3 = tracker.update(route, distanceMeters = 510.0, elapsedSeconds = 95.0, dt = 1.0, powerWatts = 280, heartRateBPM = 165, activeGhost = ghost)
        assertTrue(p3 is SegmentLivePhase.Active)

        // Mid-segment -> Active with progress, ghost delta, and required watts
        val p4 = tracker.update(route, distanceMeters = 1000.0, elapsedSeconds = 190.0, dt = 1.0, powerWatts = 290, heartRateBPM = 170, activeGhost = ghost)
        assertTrue(p4 is SegmentLivePhase.Active)
        val active = p4 as SegmentLivePhase.Active
        assertEquals(500.0, active.remainingMeters, 0.5)
        assertEquals(0.5, active.progressFraction, 0.01)
        assertNotNull(active.ghostState)
        assertNotNull(active.requiredWattsToBeatGhost)

        // Finish segment -> Completed (faster than 220s PR)
        val p5 = tracker.update(route, distanceMeters = 1510.0, elapsedSeconds = 295.0, dt = 1.0, powerWatts = 310, heartRateBPM = 175, activeGhost = ghost)
        assertTrue(p5 is SegmentLivePhase.Completed)
        val done = (p5 as SegmentLivePhase.Completed).effort
        assertEquals(200.0, done.elapsedSeconds, 0.1)
        assertEquals(20.0, done.deltaVsPrSeconds!!, 0.1)
        assertTrue(done.isNewLocalPr)
        assertEquals(1, tracker.completedEfforts.size)

        // After 13s banner expires -> Idle
        val p6 = tracker.update(route, distanceMeters = 1650.0, elapsedSeconds = 308.0, dt = 13.0, powerWatts = 220, heartRateBPM = 160, activeGhost = ghost)
        assertTrue(p6 is SegmentLivePhase.Idle)
    }

    @Test
    fun matchesStravaStarredSegmentsOntoRouteViaGpsOverlap() {
        val route = testRoute()
        val starred = StravaSummarySegment(
            id = 555001L,
            name = "Starred Pitch",
            distance = 1000.0,
            averageGrade = 6.0,
            climbCategory = 3,
            startLatLng = listOf(route.points[4].latitude, route.points[4].longitude),
            endLatLng = listOf(route.points[14].latitude, route.points[14].longitude),
            starred = true
        )
        val nonMatching = StravaSummarySegment(
            id = 555002L,
            name = "Far Away Climb",
            distance = 1200.0,
            startLatLng = listOf(37.90, -122.60),
            endLatLng = listOf(37.91, -122.60),
            starred = true
        )

        val matched = SegmentEngine.matchStravaSegments(
            listOf(starred, nonMatching),
            route,
            source = SegmentSource.StravaStarred
        )
        assertEquals(1, matched.size)
        assertEquals(555001L, matched[0].stravaSegmentId)
        assertEquals(400.0, matched[0].startDistanceMeters, 1.0)
        assertEquals(1400.0, matched[0].endDistanceMeters, 1.0)
        assertTrue(matched[0].starred)
    }

    @Test
    fun decodesBundledCatalogSchemaAndDeepLinks() {
        val catalogJson = """
            {"version":1,"generatedAt":"2026-12-23T00:00:00Z","segments":[{"id":"olh_bridge_to_mailboxes","routeId":"old_la_honda","stravaSegmentId":8109834,"name":"Old La Honda (Bridge to Mailboxes)","startDistanceMeters":120.0,"endDistanceMeters":5320.0,"distanceMeters":5200.0,"averageGradePercent":7.7,"elevationGainMeters":395.0,"climbCategory":3,"startLatitude":37.3845,"startLongitude":-122.2591,"endLatitude":37.3674,"endLongitude":-122.2886,"verifiedStravaId":true}]}
        """.trimIndent()
        val parsed = SegmentEngine.decodeCatalog(catalogJson)
        assertEquals(1, parsed.size)
        assertEquals("strava://segments/8109834/leaderboard", parsed[0].stravaLeaderboardAppUri)
        assertEquals("https://www.strava.com/segments/8109834", parsed[0].stravaLeaderboardWebUrl)
        assertEquals("Cat 2", parsed[0].climbCategoryLabel)
    }

    @Test
    fun rideRecordBackwardsCompatibleJsonDecoding() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """
            {
              "id": "r1",
              "routeId": "hawk_hill",
              "routeName": "Hawk Hill",
              "startEpochMillis": 1000,
              "endEpochMillis": 2000,
              "elapsedSeconds": 100.0,
              "movingSeconds": 98.0,
              "totalDistanceMeters": 500.0,
              "totalElevationGainMeters": 40.0,
              "totalElevationLossMeters": 0.0,
              "averagePowerWatts": 250,
              "maxPowerWatts": 320,
              "normalizedPowerWatts": 255,
              "averageCadenceRPM": 85.0,
              "maxCadenceRPM": 95.0,
              "averageSpeedMPS": 5.0,
              "maxSpeedMPS": 6.5,
              "totalCalories": 25.0,
              "intensityFactor": 1.0,
              "tss": 10.0,
              "samples": []
            }
        """.trimIndent()

        val decoded = json.decodeFromString<RideRecord>(legacyJson)
        assertEquals("hawk_hill", decoded.routeId)
        assertTrue(decoded.completedSegments.orEmpty().isEmpty())
        assertEquals(null, decoded.ghostSummary)

        val reEncoded = json.encodeToString(decoded)
        val roundTripped = json.decodeFromString<RideRecord>(reEncoded)
        assertEquals("r1", roundTripped.id)
    }

    @Test
    fun matchSegmentValidatesEndpointAndPolylineOverlap() {
        val route = testRoute()
        val start = LatLon(route.points[3].latitude, route.points[3].longitude)
        val end = LatLon(route.points[12].latitude, route.points[12].longitude)
        val goodPoly = (3..12).map { LatLon(route.points[it].latitude, route.points[it].longitude) }
        val span = SegmentEngine.matchSegment(start, end, goodPoly, route)
        assertNotNull(span)
        assertEquals(300.0, span!!.first, 1.0)
        assertEquals(1200.0, span.second, 1.0)

        // Far-off polyline fails overlap check
        val badPoly = goodPoly.map { LatLon(it.latitude, it.longitude + 0.05) }
        assertEquals(null, SegmentEngine.matchSegment(start, end, badPoly, route))
    }

    @Test
    fun matchStravaRouteSegmentsAndEnrichDetail() {
        val route = testRoute()
        val seg = StravaSummarySegment(
            id = 999111L,
            name = "Route Pitch",
            distance = 1000.0,
            averageGrade = 6.0,
            startLatLng = listOf(route.points[5].latitude, route.points[5].longitude),
            endLatLng = listOf(route.points[15].latitude, route.points[15].longitude)
        )
        val routeSummary = StravaRouteSummary(
            id = 42L,
            name = "Test Strava Route",
            segments = listOf(seg)
        )
        val matched = SegmentEngine.matchStravaRouteSegments(routeSummary, route)
        assertEquals(1, matched.size)
        assertEquals(SegmentSource.StravaRoute, matched[0].source)

        val detail = StravaDetailedSegment(
            id = 999111L,
            name = "Route Pitch",
            starred = true,
            xoms = StravaXoms(kom = "14:45", qom = "17:20"),
            athleteSegmentStats = StravaAthleteSegmentStats(prElapsedTime = 1120, effortCount = 7),
            localLegend = StravaLocalLegend(title = "Bay Legend", effortCount = "12")
        )
        val enriched = SegmentEngine.enrich(matched[0], detail)
        assertEquals(true, enriched.starred)
        assertEquals(885.0, enriched.komElapsedSeconds!!, 0.1)
        assertEquals(1040.0, enriched.qomElapsedSeconds!!, 0.1)
        assertEquals(1120.0, enriched.prElapsedSeconds!!, 0.1)
        assertEquals("Bay Legend", enriched.localLegendName)
    }
}
