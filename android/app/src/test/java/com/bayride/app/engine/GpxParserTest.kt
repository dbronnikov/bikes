package com.bayride.app.engine

import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.SurfaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxParserTest {
    @Test
    fun parsesTrackWithAccurateDistanceAndElevation() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Synthetic Marin Climb</name>
                <trkseg>
                  <trkpt lat="37.8270" lon="-122.4900"><ele>100</ele></trkpt>
                  <trkpt lat="37.8280" lon="-122.4900"><ele>108</ele></trkpt>
                  <trkpt lat="37.8290" lon="-122.4900"><ele>116</ele></trkpt>
                  <trkpt lat="37.8300" lon="-122.4900"><ele>124</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val route = GpxParser.parse(gpx.toByteArray(Charsets.UTF_8)).getOrThrow()
        assertEquals("Synthetic Marin Climb", route.name)
        assertTrue(route.isCustom)
        assertEquals(4, route.points.size)
        assertTrue("Expected > 300m, got ${route.totalDistanceMeters}", route.totalDistanceMeters > 300.0)
        assertTrue("Expected < 360m, got ${route.totalDistanceMeters}", route.totalDistanceMeters < 360.0)
        assertTrue("Expected > 10m gain, got ${route.totalElevationGainMeters}", route.totalElevationGainMeters > 10.0)
        assertEquals(RouteDifficulty.easy, route.difficulty)
        for (pt in route.points) {
            assertTrue(pt.gradePercent in -15.0..20.0)
        }
    }

    @Test
    fun parsesRteptIgnoresTrackPointNameAndDeduplicatesWithinOneMeter() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <rte>
                <rtept lat="37.8270" lon="-122.4900"><name>Waypoint A</name><ele>50</ele></rtept>
                <rtept lat="37.8270001" lon="-122.4900001"><name>Duplicate</name><ele>50</ele></rtept>
                <rtept lat="37.8280" lon="-122.4900"><name>Waypoint B</name><ele>60</ele></rtept>
              </rte>
            </gpx>
        """.trimIndent()

        val route = GpxParser.parse(
            bytes = gpx.toByteArray(Charsets.UTF_8),
            fallbackName = "Fallback Route Name",
            surfaceType = SurfaceType.gravel
        ).getOrThrow()

        assertEquals("Fallback Route Name", route.name)
        assertEquals(SurfaceType.gravel, route.surfaceType)
        assertEquals(2, route.points.size)
    }

    @Test
    fun clampsExtremeGradesAndSmoothsElevationSpike() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Steep Spike Test</name>
                <trkseg>
                  <trkpt lat="37.8000" lon="-122.4000"><ele>0</ele></trkpt>
                  <trkpt lat="37.8010" lon="-122.4000"><ele>500</ele></trkpt>
                  <trkpt lat="37.8020" lon="-122.4000"><ele>0</ele></trkpt>
                  <trkpt lat="37.8030" lon="-122.4000"><ele>-500</ele></trkpt>
                  <trkpt lat="37.8040" lon="-122.4000"><ele>0</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val route = GpxParser.parse(gpx.toByteArray(Charsets.UTF_8)).getOrThrow()
        assertTrue(route.points[1].elevationMeters < 500.0)
        for (pt in route.points) {
            assertTrue("Grade ${pt.gradePercent} out of [-15, 20]", pt.gradePercent in -15.0..20.0)
        }
        assertEquals(20.0, route.maxGradePercent, 0.001)
        assertEquals(RouteDifficulty.epic, route.difficulty)

        val hardGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Hard Punchy Climb</name>
                <trkseg>
                  <trkpt lat="37.8000" lon="-122.4000"><ele>0</ele></trkpt>
                  <trkpt lat="37.8010" lon="-122.4000"><ele>20</ele></trkpt>
                  <trkpt lat="37.8020" lon="-122.4000"><ele>40</ele></trkpt>
                  <trkpt lat="37.8030" lon="-122.4000"><ele>60</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()
        val hardRoute = GpxParser.parse(hardGpx.toByteArray(Charsets.UTF_8)).getOrThrow()
        assertEquals(RouteDifficulty.hard, hardRoute.difficulty)
    }

    @Test
    fun failsOnTooFewPointsAndAfterDeduplicationAndInvalidXml() {
        val onePointGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1"><trk><trkseg>
              <trkpt lat="37.8270" lon="-122.4900"><ele>100</ele></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val res1 = GpxParser.parse(onePointGpx.toByteArray(Charsets.UTF_8))
        assertTrue(res1.isFailure)
        assertTrue(res1.exceptionOrNull() is GpxParserException.TooFewTrackPoints)

        val duplicateOnlyGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1"><trk><trkseg>
              <trkpt lat="37.8270" lon="-122.4900"><ele>100</ele></trkpt>
              <trkpt lat="37.8270001" lon="-122.4900001"><ele>100</ele></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val res2 = GpxParser.parse(duplicateOnlyGpx.toByteArray(Charsets.UTF_8))
        assertTrue(res2.isFailure)
        assertTrue(res2.exceptionOrNull() is GpxParserException.TooFewTrackPoints)

        val invalidXml = "<gpx><trk><trkseg><trkpt lat=\"37.8\">".toByteArray(Charsets.UTF_8)
        val res3 = GpxParser.parse(invalidXml)
        assertTrue(res3.isFailure)
        assertTrue(res3.exceptionOrNull() is GpxParserException.InvalidXml)
    }
}
