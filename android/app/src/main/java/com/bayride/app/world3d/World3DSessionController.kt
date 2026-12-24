package com.bayride.app.world3d

import android.content.Context
import android.util.Log
import com.bayride.app.engine.PhysicsEngine
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RoutePosition
import com.bayride.app.model.TrailRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Loads `<routeId>_world.json` (or synthesizes a procedural corridor for custom GPX routes),
 * builds GPU-ready [World3DSceneGeometry] off the main thread, and drives real-time telemetry
 * + virtual pacer progression for [World3DGlTextureView].
 */
class World3DSessionController(
    context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext

    private val _scene = MutableStateFlow<World3DSceneGeometry?>(null)
    val scene: StateFlow<World3DSceneGeometry?> = _scene.asStateFlow()

    private val _activeBiome = MutableStateFlow(WorldBiome.coastalHeadlands)
    val activeBiome: StateFlow<WorldBiome> = _activeBiome.asStateFlow()

    private val _defaultAtmosphere = MutableStateFlow(WorldAtmosphere.goldenCoast)
    val defaultAtmosphere: StateFlow<WorldAtmosphere> = _defaultAtmosphere.asStateFlow()

    private val _activeAtmosphere = MutableStateFlow(WorldAtmosphere.goldenCoast)
    val activeAtmosphere: StateFlow<WorldAtmosphere> = _activeAtmosphere.asStateFlow()

    private val _pacerGapMeters = MutableStateFlow(0.0)
    val pacerGapMeters: StateFlow<Double> = _pacerGapMeters.asStateFlow()

    private val _nearbyLandmarkName = MutableStateFlow<String?>(null)
    val nearbyLandmarkName: StateFlow<String?> = _nearbyLandmarkName.asStateFlow()

    val telemetryRef = AtomicReference(World3DRenderTelemetry())

    private var activeRouteId: String? = null
    private var loadJob: Job? = null
    private var hasExplicitAtmosphereOverride: Boolean = false
    private var lastHudPublishNanos: Long = 0L

    // Virtual Pacer state (steady ~82% FTP rider advancing continuously along the same spline, matching Apple)
    private var pacerDistanceMeters: Double = 18.0
    private var lastPacerUpdateNanos: Long = 0L

    /**
     * Sets an explicit session atmosphere override (from demo launch extras or the cockpit Sky toggle)
     * that will not be overwritten when the async WorldPack build finishes.
     * Matches iOS `World3DController.setAtmosphereOverride(_:)`.
     */
    fun setAtmosphereOverride(atmosphere: WorldAtmosphere) {
        hasExplicitAtmosphereOverride = true
        _activeAtmosphere.value = atmosphere
    }

    fun loadRoute(route: TrailRoute, initialDistanceMeters: Double = 0.0) {
        if (activeRouteId == route.id && (loadJob?.isActive == true || _scene.value != null)) {
            return
        }
        loadJob?.cancel()
        activeRouteId = route.id
        hasExplicitAtmosphereOverride = false
        _scene.value = null
        _nearbyLandmarkName.value = null
        pacerDistanceMeters = (initialDistanceMeters + 18.0).coerceAtMost(max(0.0, route.totalDistanceMeters))
        _pacerGapMeters.value = pacerDistanceMeters - initialDistanceMeters
        lastPacerUpdateNanos = System.nanoTime()

        loadJob = scope.launch {
            val t0 = System.nanoTime()
            val built = withContext(Dispatchers.Default) {
                val pack = WorldPackLoader.loadOrSynthesize(
                    route = route,
                    assetManager = appContext.assets
                )
                World3DGeometryBuilder.buildScene(pack)
            }
            if (activeRouteId != route.id) return@launch
            val buildMs = (System.nanoTime() - t0) / 1_000_000L
            _activeBiome.value = built.pack.biome
            _defaultAtmosphere.value = built.pack.atmosphere
            if (!hasExplicitAtmosphereOverride) {
                _activeAtmosphere.value = built.pack.atmosphere
            }
            _scene.value = built
            refreshScenicHud(initialDistanceMeters, built)
            Log.d(
                TAG,
                "Built 3D world for ${route.id} in ${buildMs}ms: biome=${built.pack.biome}, " +
                    "terrainVerts=${built.terrainMesh.vertexCount}, roadVerts=${built.roadMesh.vertexCount}, " +
                    "sceneryInstances=${built.sceneryBatches.sumOf { it.instanceCount }}, landmarks=${built.pack.landmarks.size}"
            )
        }
    }

    fun updateTelemetry(
        route: TrailRoute?,
        position: RoutePosition?,
        profile: RiderProfile,
        speedMPS: Double,
        cadenceRPM: Double,
        powerWatts: Int,
        elapsedSeconds: Double,
        isPaused: Boolean,
        cameraPreset: WorldCameraPreset,
        atmosphere: WorldAtmosphere,
        showPacer: Boolean
    ) {
        if (route == null) {
            if (activeRouteId != null) reset()
            return
        }
        if (activeRouteId != route.id) {
            loadRoute(route, position?.distanceMeters ?: 0.0)
        }

        val now = System.nanoTime()
        val dist = position?.distanceMeters ?: 0.0
        val grade = position?.gradePercent ?: 0.0
        val elev = position?.elevationMeters ?: 0.0

        // If demo seeding jumped distance significantly, reposition pacer naturally ~16m ahead
        val prevDist = telemetryRef.get().distanceMeters
        if (abs(dist - prevDist) > 80.0) {
            pacerDistanceMeters = (dist + 16.0).coerceAtMost(max(0.0, route.totalDistanceMeters))
        }

        // Compute steady Virtual Pacer speed (~82% FTP, matching Apple) on current grade & surface
        val pacerWatts = (profile.ftpWatts * 0.82).coerceAtLeast(140.0)
        val pacerSpeed = PhysicsEngine.steadyStateSpeed(
            powerWatts = pacerWatts,
            gradePercent = grade,
            elevationMeters = elev,
            crr = route.surfaceType.crr,
            totalMassKg = 82.0,
            cda = 0.32
        ).coerceIn(2.0, 14.5)

        if (!isPaused && lastPacerUpdateNanos > 0L) {
            val dt = ((now - lastPacerUpdateNanos) / 1_000_000_000.0).coerceIn(0.0, 0.5)
            val total = max(1.0, route.totalDistanceMeters)
            // Keep pacer rubber-banded softly within [-45m, +65m] (matching Apple World3DController)
            val gap = pacerDistanceMeters - dist
            val rubberBand = when {
                gap > 60.0 -> 0.88
                gap < -45.0 -> 1.14
                else -> 1.0
            }
            pacerDistanceMeters = (pacerDistanceMeters + pacerSpeed * rubberBand * dt).coerceIn(0.0, total)
        } else if (lastPacerUpdateNanos == 0L) {
            pacerDistanceMeters = (dist + 18.0).coerceAtMost(max(0.0, route.totalDistanceMeters))
        }
        lastPacerUpdateNanos = now

        if (now - lastHudPublishNanos >= 450_000_000L) {
            lastHudPublishNanos = now
            _pacerGapMeters.value = pacerDistanceMeters - dist
            _scene.value?.let { refreshScenicHud(dist, it) }
        }

        val effectiveAtmosphere = if (hasExplicitAtmosphereOverride) _activeAtmosphere.value else atmosphere
        telemetryRef.set(
            World3DRenderTelemetry(
                routeId = route.id,
                distanceMeters = dist,
                anchorNanos = now,
                speedMPS = speedMPS,
                cadenceRPM = cadenceRPM,
                powerWatts = powerWatts,
                ftpWatts = profile.ftpWatts,
                gradePercent = grade,
                isPaused = isPaused,
                elapsedSeconds = elapsedSeconds,
                cameraPreset = cameraPreset,
                atmosphere = effectiveAtmosphere,
                showPacer = showPacer,
                pacerDistanceMeters = pacerDistanceMeters,
                pacerSpeedMPS = pacerSpeed,
                surfaceType = route.surfaceType
            )
        )
    }

    private fun refreshScenicHud(distanceMeters: Double, sceneGeometry: World3DSceneGeometry) {
        _pacerGapMeters.value = pacerDistanceMeters - distanceMeters
        val pose = sceneGeometry.spline.sampleAt(distanceMeters)
        val horizForward = Vec3(pose.forward.x, 0f, pose.forward.z).normalized()
        var bestName: String? = null
        var bestScore = Float.MAX_VALUE
        for (lm in sceneGeometry.pack.landmarks) {
            val dx = lm.x.toFloat() - pose.position.x
            val dy = lm.y.toFloat() - pose.position.y
            val dz = lm.z.toFloat() - pose.position.z
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            if (d >= 9_500f) continue
            val invD = 1f / max(1f, d)
            val aheadDot = (dx * invD) * horizForward.x + (dz * invD) * horizForward.z
            if (aheadDot > 0.15f && d < bestScore) {
                bestScore = d
                bestName = lm.name
            }
        }
        _nearbyLandmarkName.value = bestName
    }

    fun reset() {
        loadJob?.cancel()
        loadJob = null
        activeRouteId = null
        hasExplicitAtmosphereOverride = false
        lastPacerUpdateNanos = 0L
        lastHudPublishNanos = 0L
        _pacerGapMeters.value = 0.0
        _nearbyLandmarkName.value = null
        _scene.value = null
    }

    companion object {
        private const val TAG = "World3DSessionCtrl"
    }
}
