package com.bayride.app.world3d

import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class World3DDataTest {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun resolveAssetsDir(subPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$subPath"),
            File("app/src/main/assets/$subPath")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/$subPath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun all20BundledWorldPacksDecodeCleanlyAndHaveValidCorridors() {
        val worldDir = resolveAssetsDir("world3d")
        val routeDir = resolveAssetsDir("routes")

        val worldFiles = worldDir.listFiles { f -> f.isFile && f.name.endsWith("_world.json") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertEquals("Expected all 20 Bay Area world packs in assets/world3d", 20, worldFiles.size)

        val routeFiles = routeDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty()
        assertTrue("Expected bundled route json files", routeFiles.size >= 20)

        for (file in worldFiles) {
            val pack = WorldPackLoader.decodeWorldPack(file.readText(Charsets.UTF_8))
            assertNotNull("Failed to decode ${file.name}", pack)
            pack!!
            assertTrue("${file.name} routeId blank", pack.routeId.isNotBlank())
            assertTrue("${file.name} needs >= 20 corridor samples", pack.corridorSamples.size >= 20)
            assertTrue("${file.name} roadWidthMeters out of range", pack.roadWidthMeters in 3.0..12.0)

            var prevDist = -1.0
            for (s in pack.corridorSamples) {
                assertTrue(
                    "${file.name} distanceMeters not ascending ($prevDist -> ${s.distanceMeters})",
                    s.distanceMeters > prevDist
                )
                prevDist = s.distanceMeters
                assertEquals("${file.name} leftOffsets/leftElevations mismatch", s.leftOffsets.size, s.leftElevations.size)
                assertEquals("${file.name} rightOffsets/rightElevations mismatch", s.rightOffsets.size, s.rightElevations.size)
                assertTrue("${file.name} leftOffsets empty", s.leftOffsets.isNotEmpty())
                assertTrue("${file.name} rightOffsets empty", s.rightOffsets.isNotEmpty())
                assertTrue("${file.name} non-finite coordinates", s.x.isFinite() && s.y.isFinite() && s.z.isFinite())
            }
        }
    }

    @Test
    fun iconicRoutesExposeExpectedBiomesLandmarksAndWaterBodies() {
        val worldDir = resolveAssetsDir("world3d")

        fun loadPack(id: String): WorldPack {
            val f = File(worldDir, "${id}_world.json")
            assertTrue("Missing ${f.name}", f.isFile)
            return WorldPackLoader.decodeWorldPack(f.readText(Charsets.UTF_8))
                ?: error("Failed to decode ${f.name}")
        }

        val hawkHill = loadPack("hawk_hill")
        assertEquals(WorldBiome.coastalHeadlands, hawkHill.biome)
        assertTrue("Hawk Hill should have ocean water", hawkHill.hasOceanWater)
        assertTrue(
            "Hawk Hill should include Golden Gate Bridge landmark",
            hawkHill.landmarks.any { it.kind == WorldLandmarkKind.suspensionBridge }
        )
        assertTrue(
            "Hawk Hill should include SF skyline landmark",
            hawkHill.landmarks.any { it.kind == WorldLandmarkKind.skylineCluster }
        )

        val oldLaHonda = loadPack("old_la_honda")
        assertEquals(WorldBiome.redwoodCanyon, oldLaHonda.biome)
        assertEquals(WorldAtmosphere.redwoodMist, oldLaHonda.atmosphere)

        val twinPeaks = loadPack("twin_peaks")
        assertEquals(WorldBiome.urbanSkyline, twinPeaks.biome)
        assertTrue(
            "Twin Peaks should include Sutro Tower landmark",
            twinPeaks.landmarks.any { it.kind == WorldLandmarkKind.radioTower }
        )

        val sawyerCamp = loadPack("sawyer_camp")
        assertEquals(WorldBiome.reservoirTrail, sawyerCamp.biome)
        assertTrue("Sawyer Camp should include reservoir waterBodies", sawyerCamp.waterBodies.isNotEmpty())

        val mtHamilton = loadPack("mount_hamilton")
        assertTrue(
            "Mount Hamilton should include Lick Observatory landmark",
            mtHamilton.landmarks.any { it.kind == WorldLandmarkKind.observatory }
        )
    }

    @Test
    fun customGpxRouteSynthesizesValidProceduralWorldPack() {
        val customRoute = TrailRoute(
            id = "custom_gpx_test",
            name = "Custom Redwood Loop",
            region = "Peninsula",
            subtitle = "Imported GPX",
            description = "User imported test route",
            difficulty = RouteDifficulty.hard,
            surfaceType = SurfaceType.pavedSmooth,
            elevationSource = "GPX",
            totalDistanceMeters = 600.0,
            totalElevationGainMeters = 45.0,
            totalElevationLossMeters = 0.0,
            maxGradePercent = 9.0,
            averageGradePercent = 7.5,
            isCustom = true,
            points = List(13) { i ->
                val d = i * 50.0
                RoutePoint(
                    latitude = 37.3900 + i * 0.00045,
                    longitude = -122.2500 + i * 0.00012,
                    elevationMeters = 120.0 + i * 3.75,
                    distanceMeters = d,
                    gradePercent = 7.5,
                    headingDegrees = 12.0
                )
            }
        )

        val pack = WorldPackLoader.loadOrSynthesize(customRoute)
        assertEquals("custom_gpx_test", pack.routeId)
        assertEquals(WorldBiome.redwoodCanyon, pack.biome)
        assertEquals(13, pack.corridorSamples.size)

        val scene = World3DGeometryBuilder.buildScene(pack)
        assertTrue("Procedural terrain mesh should have vertices", scene.terrainMesh.vertexCount > 50)
        assertTrue("Procedural road mesh should have vertices", scene.roadMesh.vertexCount > 100)
        assertTrue("Procedural scenery should spawn biome trees", scene.sceneryBatches.isNotEmpty())
    }

    @Test
    fun legacyRiderProfileJsonDecodesWithBackwardCompatibility() {
        // Legacy Phase 2 RiderProfile JSON with old "streetFirst" & removed streetview fields
        val legacyPhase2Json = """
            {
              "riderWeightKg": 68.5,
              "bikeWeightKg": 7.8,
              "ftpWatts": 285,
              "maxHeartRate": 192,
              "unitSystem": "metric",
              "preferredCockpitMode": "streetFirst",
              "showARRoadGuide": true,
              "showMiniMapPiP": false,
              "streetImageryDiskCacheMB": 300
            }
        """.trimIndent()

        val decoded = json.decodeFromString(RiderProfile.serializer(), legacyPhase2Json)
        assertEquals(68.5, decoded.riderWeightKg, 1e-4)
        assertEquals(285, decoded.ftpWatts)
        assertEquals(CockpitViewMode.World3D, decoded.preferredCockpitMode)
        assertEquals(WorldCameraPreset.RoadPOV, decoded.preferredWorldCamera)
        assertEquals(null, decoded.preferredAtmosphere)
        assertEquals(true, decoded.showVirtualPacer)
        assertEquals(false, decoded.showMiniMapPiP)

        // Legacy Phase 2 MapFirst should migrate cleanly to Map3D
        val legacyMapJson = """{"preferredCockpitMode": "mapFirst"}"""
        val decodedMap = json.decodeFromString(RiderProfile.serializer(), legacyMapJson)
        assertEquals(CockpitViewMode.Map3D, decodedMap.preferredCockpitMode)
    }
}
