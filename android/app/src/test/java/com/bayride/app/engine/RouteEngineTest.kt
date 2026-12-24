package com.bayride.app.engine

import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.TurnDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RouteEngineTest {
    private fun sampleRoute(): TrailRoute = TrailRoute(
        id = "test_route",
        name = "Test Climb",
        region = "Marin",
        subtitle = "Test",
        description = "Synthetic test route",
        difficulty = RouteDifficulty.moderate,
        surfaceType = SurfaceType.pavedSmooth,
        elevationSource = "USGS 3DEP 1m LiDAR",
        totalDistanceMeters = 1000.0,
        totalElevationGainMeters = 50.0,
        totalElevationLossMeters = 0.0,
        maxGradePercent = 6.0,
        averageGradePercent = 5.0,
        isCustom = false,
        points = listOf(
            RoutePoint(
                latitude = 37.800,
                longitude = -122.400,
                elevationMeters = 10.0,
                distanceMeters = 0.0,
                gradePercent = 4.0,
                headingDegrees = 350.0
            ),
            RoutePoint(
                latitude = 37.810,
                longitude = -122.400,
                elevationMeters = 60.0,
                distanceMeters = 1000.0,
                gradePercent = 6.0,
                headingDegrees = 10.0
            )
        )
    )

    @Test
    fun headingWrapAroundInterpolation() {
        val midHeading = RouteEngine.interpolateHeading(fromDeg = 350.0, toDeg = 10.0, fraction = 0.5)
        assertEquals(0.0, midHeading, 0.001)

        val reverseHeading = RouteEngine.interpolateHeading(fromDeg = 10.0, toDeg = 350.0, fraction = 0.5)
        assertEquals(0.0, reverseHeading, 0.001)

        assertEquals(350.0, RouteEngine.normalizeDegrees(-10.0), 0.001)
        assertEquals(10.0, RouteEngine.normalizeDegrees(370.0), 0.001)
    }

    @Test
    fun routeInterpolationAndClamping() {
        val route = sampleRoute()
        val start = RouteEngine.position(route = route, distanceMeters = -50.0)
        assertEquals(0.0, start.distanceMeters, 0.001)
        assertEquals(0.0, start.progressFraction, 0.001)

        val mid = RouteEngine.position(route = route, distanceMeters = 500.0)
        assertEquals(37.805, mid.coordinate.latitude, 0.0001)
        assertEquals(35.0, mid.elevationMeters, 0.01)
        assertEquals(5.0, mid.gradePercent, 0.01)
        assertEquals(0.0, mid.headingDegrees, 0.01)
        assertEquals(0.5, mid.progressFraction, 0.001)

        val end = RouteEngine.position(route = route, distanceMeters = 1500.0)
        assertEquals(1000.0, end.distanceMeters, 0.001)
        assertEquals(1.0, end.progressFraction, 0.001)
        assertEquals(0.0, end.remainingDistanceMeters, 0.001)
        assertNull(end.upcomingSteepDistanceMeters)
    }

    @Test
    fun emptyRouteAndElevationProfileResampling() {
        val empty = sampleRoute().copy(points = emptyList(), totalDistanceMeters = 0.0)
        val pos = RouteEngine.position(empty, 100.0)
        assertEquals(0.0, pos.distanceMeters, 0.001)
        assertTrue(RouteEngine.resampleElevationProfile(empty, bins = 20).isEmpty())

        val route = sampleRoute()
        val profile = RouteEngine.resampleElevationProfile(route, bins = 11)
        assertEquals(11, profile.size)
        assertEquals(0.0, profile.first().fraction, 0.0001)
        assertEquals(1.0, profile.last().fraction, 0.0001)
        assertEquals(35.0, profile[5].elevationMeters, 0.01)
    }

    @Test
    fun upcomingClimbSummaryFindsPeakWithinLookahead() {
        val route = sampleRoute().copy(
            points = listOf(
                RoutePoint(37.800, -122.400, 10.0, 0.0, 2.0, 0.0),
                RoutePoint(37.802, -122.400, 20.0, 200.0, 11.0, 0.0),
                RoutePoint(37.808, -122.400, 80.0, 900.0, 18.0, 0.0)
            ),
            totalDistanceMeters = 900.0
        )
        val summary = RouteEngine.upcomingClimbSummary(route, distanceMeters = 50.0, lookaheadMeters = 450.0)
        assertEquals(11.0, summary.maxGradePercent, 0.001)
        assertEquals(150.0, summary.distanceToSteepMeters!!, 0.001)
    }

    @Test
    fun haversineBearingAndGaussianSmoothing() {
        val dist = RouteEngine.haversineMeters(37.800, -122.400, 37.801, -122.400)
        assertTrue("Expected ~111m, got $dist", dist in 109.0..113.0)

        val bearingNorth = RouteEngine.bearingDegrees(37.800, -122.400, 37.801, -122.400)
        assertEquals(0.0, bearingNorth, 0.5)

        val bearingEast = RouteEngine.bearingDegrees(37.800, -122.400, 37.800, -122.399)
        assertEquals(90.0, bearingEast, 0.5)

        val distances = doubleArrayOf(0.0, 20.0, 40.0, 60.0, 80.0)
        val noisy = doubleArrayOf(100.0, 100.0, 150.0, 100.0, 100.0)
        val smoothed = RouteEngine.gaussianSmooth(distances, noisy, sigmaMeters = 40.0)
        assertTrue("Spike should be attenuated: ${smoothed[2]}", smoothed[2] < 130.0 && smoothed[2] > 100.0)
    }

    @Test
    fun angularDeltaLookAheadPointsAndUpcomingTurnDetection() {
        assertEquals(20.0, RouteEngine.angularDeltaDegrees(350.0, 10.0), 0.001)
        assertEquals(-20.0, RouteEngine.angularDeltaDegrees(10.0, 350.0), 0.001)

        // Straight route has no turn
        val straight = sampleRoute()
        assertNull(RouteEngine.upcomingTurn(straight, distanceMeters = 100.0, lookaheadMeters = 220.0))

        val lookAhead = RouteEngine.lookAheadPoints(
            route = straight,
            startDistanceMeters = 100.0,
            maxDistanceAheadMeters = 100.0,
            stepMeters = 25.0
        )
        assertEquals(5, lookAhead.size)
        assertEquals(100.0, lookAhead.first().distanceMeters, 0.01)
        assertEquals(200.0, lookAhead.last().distanceMeters, 0.01)

        // Synthetic route with a 165-degree right hairpin around d=100m..145m
        val hairpin = sampleRoute().copy(
            totalDistanceMeters = 300.0,
            points = listOf(
                RoutePoint(37.8000, -122.4000, 10.0, 0.0, 5.0, 0.0),
                RoutePoint(37.8008, -122.4000, 15.0, 90.0, 6.0, 0.0),
                RoutePoint(37.8010, -122.3998, 17.0, 115.0, 8.0, 85.0),
                RoutePoint(37.8008, -122.3995, 20.0, 145.0, 7.0, 165.0),
                RoutePoint(37.8000, -122.3995, 28.0, 300.0, 5.0, 165.0)
            )
        )
        val turn = RouteEngine.upcomingTurn(hairpin, distanceMeters = 10.0, lookaheadMeters = 180.0)
        assertNotNull("Expected hairpin detection", turn)
        assertEquals(TurnDirection.HAIRPIN_RIGHT, turn!!.direction)
        assertTrue("Expected positive right-turn delta > 130 deg, got ${turn.deltaDegrees}", turn.deltaDegrees > 130.0)
    }

    @Test
    fun allTwentyBundledBayAreaRoutesLoadCleanly() {
        val candidates = listOf(
            File("src/main/assets/routes"),
            File("app/src/main/assets/routes")
        )
        val routesDir = candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/routes directory from ${File(".").absolutePath}")

        val routes = RouteEngine.loadBundledRoutesFromDirectory(routesDir)
        assertEquals("Expected all 20 bundled Bay Area routes", 20, routes.size)
        assertEquals(RouteEngine.bundledRouteOrder, routes.map { it.id })

        for (r in routes) {
            assertTrue("${r.id} should have >= 50 points", r.points.size >= 50)
            assertTrue("${r.id} distance too short", r.totalDistanceMeters > 1000.0)
            assertTrue("${r.id} gain too low", r.totalElevationGainMeters > 20.0)
            assertNotNull("${r.id} should record elevationSource", r.elevationSource)
            for (idx in r.points.indices) {
                val p = r.points[idx]
                assertTrue("${r.id} lat out of Bay Area bounds: ${p.latitude}", p.latitude in 37.0..38.3)
                assertTrue("${r.id} lon out of Bay Area bounds: ${p.longitude}", p.longitude in -123.0..-121.5)
                assertTrue("${r.id} grade out of bounds: ${p.gradePercent}", p.gradePercent in -15.0..20.0)
                if (idx > 0) {
                    val prev = r.points[idx - 1]
                    assertTrue("${r.id} distance went backwards at $idx", p.distanceMeters >= prev.distanceMeters)
                    val step = RouteEngine.haversineMeters(prev.latitude, prev.longitude, p.latitude, p.longitude)
                    assertTrue("${r.id} segment $idx spacing ${step}m exceeds 35m road-lock limit", step <= 35.0)
                    val elevJump = kotlin.math.abs(p.elevationMeters - prev.elevationMeters)
                    assertTrue("${r.id} segment $idx elevation jump ${elevJump}m exceeds 20m limit", elevJump <= 20.0)
                }
            }
        }
    }
}
