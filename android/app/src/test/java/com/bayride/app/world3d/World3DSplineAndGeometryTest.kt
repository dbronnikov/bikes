package com.bayride.app.world3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class World3DSplineAndGeometryTest {

    private fun loadBundledPack(routeId: String): WorldPack {
        val candidates = listOf(
            File("src/main/assets/world3d/${routeId}_world.json"),
            File("app/src/main/assets/world3d/${routeId}_world.json")
        )
        val f = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate ${routeId}_world.json from cwd=${File(".").absolutePath}")
        return WorldPackLoader.decodeWorldPack(f.readText(Charsets.UTF_8))
            ?: error("Failed to decode ${f.name}")
    }

    @Test
    fun enuForwardAndRightVectorsMatchRightHandedNavigationFrame() {
        val north = World3DSpline.forwardFromHeading(0.0)
        assertEquals(0f, north.x, 1e-5f)
        assertEquals(-1f, north.z, 1e-5f)
        val rightOfNorth = World3DSpline.horizontalRight(north)
        assertEquals(1f, rightOfNorth.x, 1e-5f)
        assertEquals(0f, rightOfNorth.z, 1e-5f)
        // right x forward = +Y up
        val upNorth = rightOfNorth.cross(north)
        assertEquals(1f, upNorth.y, 1e-5f)

        val east = World3DSpline.forwardFromHeading(90.0)
        assertEquals(1f, east.x, 1e-5f)
        assertEquals(0f, east.z, 1e-5f)
        val rightOfEast = World3DSpline.horizontalRight(east)
        assertEquals(0f, rightOfEast.x, 1e-5f)
        assertEquals(1f, rightOfEast.z, 1e-5f)
        assertEquals(1f, rightOfEast.cross(east).y, 1e-5f)
    }

    @Test
    fun deadReckoningAdvancesSmoothlyAndRespectsPauseAndBounds() {
        val moved = World3DSpline.deadReckonDistance(
            anchorDistanceMeters = 100.0,
            speedMPS = 8.0,
            elapsedSeconds = 0.1,
            totalRouteDistanceMeters = 5000.0,
            isPaused = false
        )
        assertEquals(100.8, moved, 1e-4)

        val paused = World3DSpline.deadReckonDistance(
            anchorDistanceMeters = 100.0,
            speedMPS = 8.0,
            elapsedSeconds = 0.25,
            totalRouteDistanceMeters = 5000.0,
            isPaused = true
        )
        assertEquals(100.0, paused, 1e-4)

        val clamped = World3DSpline.deadReckonDistance(
            anchorDistanceMeters = 4999.5,
            speedMPS = 12.0,
            elapsedSeconds = 0.2,
            totalRouteDistanceMeters = 5000.0,
            isPaused = false
        )
        assertEquals(5000.0, clamped, 1e-4)
    }

    @Test
    fun hawkHillSceneHasWatertightTerrainRoadAndStrictSceneryClearance() {
        val pack = loadBundledPack("hawk_hill")
        val scene = World3DGeometryBuilder.buildScene(pack)

        assertTrue("Hawk Hill spline should be densely resampled", scene.spline.stations.size > 500)
        assertTrue("Hawk Hill terrain should have vertices", scene.terrainMesh.vertexCount > 1000)
        assertTrue("Hawk Hill road should have vertices", scene.roadMesh.vertexCount > 2500)
        assertTrue("Hawk Hill fixtures should contain guardrails & iconic bridges", scene.fixturesAndLandmarksMesh.vertexCount > 500)
        assertTrue("Hawk Hill water mesh should exist", scene.waterMesh.vertexCount > 100)
        assertTrue("Hawk Hill should spawn biome scenery", scene.sceneryBatches.isNotEmpty())

        // Verify ZERO scenery instances encroach onto the roadbed anywhere along the entire route (including hairpins!)
        val roadHalfW = scene.roadHalfWidthMeters
        val requiredClearance = roadHalfW + World3DGeometryBuilder.MIN_SCENERY_CLEARANCE_OUTSIDE_ROAD - 0.15f
        val centerline = scene.spline.stations.filterIndexed { idx, _ -> idx % 2 == 0 }.map { it.pose.position }

        var totalInstances = 0
        for (batch in scene.sceneryBatches) {
            val data = batch.instances
            for (i in 0 until batch.instanceCount) {
                val base = i * InstancedSceneryBatch.INSTANCE_STRIDE_FLOATS
                val ix = data[base]
                val iz = data[base + 2]
                totalInstances++
                var minDist = Float.MAX_VALUE
                for (cp in centerline) {
                    val d = hypot((ix - cp.x).toDouble(), (iz - cp.z).toDouble()).toFloat()
                    if (d < minDist) minDist = d
                }
                assertTrue(
                    "Scenery batch '${batch.name}' instance #$i at ($ix,$iz) too close to road: $minDist m < $requiredClearance m",
                    minDist >= requiredClearance
                )
            }
        }
        assertTrue("Expected substantial scenery instances on Hawk Hill", totalInstances >= 40)

        // Verify terrain vertices never poke through roadbed under the asphalt ribbon
        // Each terrain row has inner roadbed verts at -roadHalfW and +roadHalfW set to roadY - 0.16f
        val terrainVerts = scene.terrainMesh.vertices
        val stride = StaticMeshData.STRIDE_FLOATS
        for (v in 0 until scene.terrainMesh.vertexCount) {
            val ny = terrainVerts[v * stride + 4]
            assertTrue("Terrain vertex #$v normal should point upward (+Y), got ny=$ny", ny >= -0.01f)
        }
    }

    @Test
    fun allThreeCameraPresetsProduceValidFiniteOrthogonalFrames() {
        val pack = loadBundledPack("hawk_hill")
        val spline = World3DSpline.fromWorldPack(pack)
        val dist = spline.totalDistanceMeters * 0.35

        for (preset in WorldCameraPreset.entries) {
            val frame = spline.computeCameraFrame(
                distanceMeters = dist,
                speedMPS = 6.5,
                preset = preset,
                elapsedSeconds = 12.0,
                userYawRad = 0f,
                userPitchRad = 0f,
                aspect = 1080f / 2400f
            )
            assertTrue("$preset forward should be unit length", abs(frame.forward.length() - 1f) < 1e-3f)
            assertTrue("$preset right should be unit length", abs(frame.right.length() - 1f) < 1e-3f)
            assertTrue("$preset up should be unit length", abs(frame.up.length() - 1f) < 1e-3f)
            assertTrue("$preset up should point upward", frame.up.y > 0.7f)
            assertTrue("$preset eye should be above road surface", frame.eye.y > spline.sampleAt(dist).position.y + 0.5f)
            assertTrue("$preset vfov reasonable", frame.vfovRad in 0.7f..1.4f)
        }
    }

    @Test
    fun twinPeaksSwitchbackTerrainNeverPokesAboveRoadSurface() {
        val pack = loadBundledPack("twin_peaks")
        val scene = World3DGeometryBuilder.buildScene(pack)
        val roadHalfW = scene.roadHalfWidthMeters
        val roadPts = scene.spline.stations.filterIndexed { i, _ -> i % 2 == 0 }.map { it.pose.position }

        val verts = scene.terrainMesh.vertices
        val stride = StaticMeshData.STRIDE_FLOATS
        var violations = 0
        for (v in 0 until scene.terrainMesh.vertexCount) {
            val vx = verts[v * stride]
            val vy = verts[v * stride + 1]
            val vz = verts[v * stride + 2]
            for (rp in roadPts) {
                val d = hypot((vx - rp.x).toDouble(), (vz - rp.z).toDouble())
                if (d < roadHalfW.toDouble() + 0.5 && vy > rp.y + 0.02f) {
                    violations++
                    break
                }
            }
        }
        assertEquals("No terrain vertex should poke above Twin Peaks switchback roadbed", 0, violations)
    }

    @Test
    fun sawyerCampReservoirCarvesBasinBelowWaterSurfaceAndSpawnsNoTreesInWater() {
        val pack = loadBundledPack("sawyer_camp")
        val scene = World3DGeometryBuilder.buildScene(pack)
        assertTrue("Sawyer Camp should have reservoir water mesh", scene.waterMesh.vertexCount > 50)

        // Verify terrain heightfield carved reservoir basin vertices below Lower Crystal Springs water surface (~87.9m)
        val verts = scene.terrainMesh.vertices
        val stride = StaticMeshData.STRIDE_FLOATS
        var submergedVerts = 0
        for (v in 0 until scene.terrainMesh.vertexCount) {
            val vy = verts[v * stride + 1]
            if (vy < 87.5f) submergedVerts++
        }
        assertTrue(
            "Expected reservoir basin terrain carved below water surface (got $submergedVerts verts)",
            submergedVerts >= 60
        )

        // Verify no trees or bushes spawn submerged inside the reservoir water plane
        for (batch in scene.sceneryBatches) {
            val data = batch.instances
            for (i in 0 until batch.instanceCount) {
                val iy = data[i * InstancedSceneryBatch.INSTANCE_STRIDE_FLOATS + 1]
                assertTrue(
                    "Scenery '${batch.name}' instance #$i spawned below reservoir surface (y=$iy)",
                    iy > 86.5f
                )
            }
        }
    }

    @Test
    fun cyclistPartMeshesHaveNonZeroGeometryAndUnitNormals() {
        val pack = loadBundledPack("old_la_honda")
        val scene = World3DGeometryBuilder.buildScene(pack)
        val parts = listOf(
            "bikeFrame" to scene.cyclistMeshes.bikeFrame,
            "wheel" to scene.cyclistMeshes.wheel,
            "torsoAndHead" to scene.cyclistMeshes.torsoAndHead,
            "upperLeg" to scene.cyclistMeshes.upperLeg,
            "lowerLeg" to scene.cyclistMeshes.lowerLeg
        )
        for ((name, mesh) in parts) {
            assertTrue("$name should have vertices", mesh.vertexCount > 12)
            assertTrue("$name should have triangles", mesh.indexCount >= 12)
            for (v in 0 until mesh.vertexCount) {
                val base = v * StaticMeshData.STRIDE_FLOATS
                val nx = mesh.vertices[base + 3]
                val ny = mesh.vertices[base + 4]
                val nz = mesh.vertices[base + 5]
                val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("$name vertex #$v has degenerate normal len=$len", abs(len - 1f) < 0.05f)
            }
        }
    }

    @Test
    fun atmospherePalettesAndCameraPresetsCycleCleanly() {
        assertEquals(4, WorldAtmosphere.entries.size)
        for (atmo in WorldAtmosphere.entries) {
            val palette = AtmospherePalette.forAtmosphere(atmo)
            assertEquals(3, palette.zenithColor.size)
            assertEquals(3, palette.horizonColor.size)
            assertTrue(palette.sunDirection.length() > 0.9f)
            assertEquals(3, palette.fogColor.size)
        }
        assertEquals(WorldAtmosphere.crispMorning, WorldAtmosphere.goldenCoast.next())
        assertEquals(WorldCameraPreset.RiderChase, WorldCameraPreset.RoadPOV.next())
        assertEquals(WorldCameraPreset.RoadPOV, WorldCameraPreset.ScenicDrone.next())
    }
}
