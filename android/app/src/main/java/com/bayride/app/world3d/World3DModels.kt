package com.bayride.app.world3d

import android.content.res.AssetManager
import android.util.Log
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object CockpitViewModeSerializer : KSerializer<CockpitViewMode> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("CockpitViewMode", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: CockpitViewMode) {
        encoder.encodeString(
            when (value) {
                CockpitViewMode.World3D -> "world3D"
                CockpitViewMode.Map3D -> "map3D"
            }
        )
    }

    override fun deserialize(decoder: Decoder): CockpitViewMode {
        return when (decoder.decodeString().trim().lowercase()) {
            "map3d", "mapfirst", "map" -> CockpitViewMode.Map3D
            else -> CockpitViewMode.World3D
        }
    }
}

/**
 * Primary cockpit view mode (shared parity with iOS `CockpitViewMode`).
 * Lenient serializer seamlessly migrates legacy persisted `"streetFirst"` / `"mapFirst"` values.
 */
@Serializable(with = CockpitViewModeSerializer::class)
enum class CockpitViewMode(val label: String) {
    World3D("3D World"),
    Map3D("3D Map");

    fun toggled(): CockpitViewMode = when (this) {
        World3D -> Map3D
        Map3D -> World3D
    }
}

/**
 * 3D World camera perspectives (shared parity with iOS `WorldCameraPreset`).
 */
@Serializable
enum class WorldCameraPreset(val label: String) {
    @SerialName("roadPOV")
    RoadPOV("Road POV"),

    @SerialName("riderChase")
    RiderChase("Rider Chase"),

    @SerialName("drone")
    ScenicDrone("Drone");

    fun next(): WorldCameraPreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Serializable
enum class WorldBiome {
    @SerialName("coastalHeadlands")
    coastalHeadlands,

    @SerialName("redwoodCanyon")
    redwoodCanyon,

    @SerialName("urbanSkyline")
    urbanSkyline,

    @SerialName("mountainSummit")
    mountainSummit,

    @SerialName("reservoirTrail")
    reservoirTrail
}

@Serializable
enum class WorldAtmosphere(val label: String) {
    @SerialName("goldenCoast")
    goldenCoast("Golden"),

    @SerialName("crispMorning")
    crispMorning("Morning"),

    @SerialName("redwoodMist")
    redwoodMist("Mist"),

    @SerialName("sunsetRidge")
    sunsetRidge("Sunset");

    fun next(): WorldAtmosphere {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Serializable
enum class WorldLandcover {
    @SerialName("water")
    water,

    @SerialName("coastalScrub")
    coastalScrub,

    @SerialName("redwoodForest")
    redwoodForest,

    @SerialName("oakWoodland")
    oakWoodland,

    @SerialName("goldenChaparral")
    goldenChaparral,

    @SerialName("urbanHillside")
    urbanHillside,

    @SerialName("bayShore")
    bayShore
}

@Serializable
enum class WorldLandmarkKind {
    @SerialName("suspensionBridge")
    suspensionBridge,

    @SerialName("radioTower")
    radioTower,

    @SerialName("skylineCluster")
    skylineCluster,

    @SerialName("observatory")
    observatory,

    @SerialName("dam")
    dam
}

/**
 * Locked shared World3D corridor cross-section sample (identical to iOS `WorldCorridorSample` and
 * `scripts/build_world_data.py`). Right-handed ENU: +X East, +Y Up, -Z North.
 */
@Serializable
data class WorldCorridorSample(
    val distanceMeters: Double,
    val x: Double,
    val y: Double,
    val z: Double,
    val headingDegrees: Double,
    val gradePercent: Double,
    val leftOffsets: List<Double> = emptyList(),
    val leftElevations: List<Double> = emptyList(),
    val rightOffsets: List<Double> = emptyList(),
    val rightElevations: List<Double> = emptyList(),
    val leftLandcover: WorldLandcover = WorldLandcover.coastalScrub,
    val rightLandcover: WorldLandcover = WorldLandcover.coastalScrub,
    val leftGuardrail: Boolean = false,
    val rightGuardrail: Boolean = false
)

@Serializable
data class WorldLandmark(
    val id: String,
    val kind: WorldLandmarkKind,
    val name: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yawDegrees: Double = 0.0,
    val scale: Double = 1.0,
    val primaryColorHex: String = "#C0362C"
)

@Serializable
data class WorldWaterBody(
    val id: String,
    val centerX: Double,
    val centerZ: Double,
    val elevationMeters: Double,
    val radiusX: Double,
    val radiusZ: Double
)

/**
 * Locked shared `<routeId>_world.json` schema (`assets/world3d/<routeId>_world.json`).
 */
@Serializable
data class WorldPack(
    val schemaVersion: Int = 1,
    val routeId: String,
    val biome: WorldBiome = WorldBiome.coastalHeadlands,
    val atmosphere: WorldAtmosphere = WorldAtmosphere.goldenCoast,
    val originLat: Double,
    val originLon: Double,
    val hasOceanWater: Boolean = true,
    val waterLevelMeters: Double = 0.0,
    val roadWidthMeters: Double = 7.2,
    val hasCenterline: Boolean = true,
    val corridorSamples: List<WorldCorridorSample> = emptyList(),
    val landmarks: List<WorldLandmark> = emptyList(),
    val waterBodies: List<WorldWaterBody> = emptyList()
)

/**
 * Atmospheric lighting & California sky palette driving all 5 GLSL ES 3.00 shaders.
 */
data class AtmospherePalette(
    val sunDirection: Vec3,
    val sunColor: FloatArray,
    val zenithColor: FloatArray,
    val horizonColor: FloatArray,
    val fogColor: FloatArray,
    val groundAmbient: FloatArray,
    val fogDensity: Float,
    val cloudCoverage: Float,
    val waterDeepColor: FloatArray,
    val waterShallowColor: FloatArray
) {
    companion object {
        fun forAtmosphere(atmosphere: WorldAtmosphere): AtmospherePalette = when (atmosphere) {
            WorldAtmosphere.goldenCoast -> AtmospherePalette(
                sunDirection = Vec3(-0.58f, 0.44f, 0.68f).normalized(),
                sunColor = floatArrayOf(1.36f, 1.12f, 0.82f),
                zenithColor = floatArrayOf(0.05f, 0.24f, 0.68f),
                horizonColor = floatArrayOf(0.74f, 0.82f, 0.90f),
                fogColor = floatArrayOf(0.66f, 0.78f, 0.88f),
                groundAmbient = floatArrayOf(0.18f, 0.20f, 0.18f),
                fogDensity = 0.00016f,
                cloudCoverage = 0.36f,
                waterDeepColor = floatArrayOf(0.02f, 0.11f, 0.26f),
                waterShallowColor = floatArrayOf(0.06f, 0.28f, 0.44f)
            )

            WorldAtmosphere.crispMorning -> AtmospherePalette(
                sunDirection = Vec3(0.62f, 0.56f, 0.55f).normalized(),
                sunColor = floatArrayOf(1.28f, 1.24f, 1.14f),
                zenithColor = floatArrayOf(0.04f, 0.22f, 0.72f),
                horizonColor = floatArrayOf(0.64f, 0.82f, 0.96f),
                fogColor = floatArrayOf(0.60f, 0.78f, 0.92f),
                groundAmbient = floatArrayOf(0.18f, 0.22f, 0.24f),
                fogDensity = 0.00012f,
                cloudCoverage = 0.24f,
                waterDeepColor = floatArrayOf(0.02f, 0.13f, 0.34f),
                waterShallowColor = floatArrayOf(0.07f, 0.34f, 0.52f)
            )

            WorldAtmosphere.redwoodMist -> AtmospherePalette(
                sunDirection = Vec3(-0.35f, 0.62f, 0.70f).normalized(),
                sunColor = floatArrayOf(1.10f, 1.12f, 1.04f),
                zenithColor = floatArrayOf(0.14f, 0.32f, 0.48f),
                horizonColor = floatArrayOf(0.68f, 0.79f, 0.80f),
                fogColor = floatArrayOf(0.64f, 0.76f, 0.76f),
                groundAmbient = floatArrayOf(0.14f, 0.22f, 0.17f),
                fogDensity = 0.00028f,
                cloudCoverage = 0.56f,
                waterDeepColor = floatArrayOf(0.04f, 0.14f, 0.22f),
                waterShallowColor = floatArrayOf(0.10f, 0.28f, 0.32f)
            )

            WorldAtmosphere.sunsetRidge -> AtmospherePalette(
                sunDirection = Vec3(-0.78f, 0.22f, 0.58f).normalized(),
                sunColor = floatArrayOf(1.52f, 0.78f, 0.38f),
                zenithColor = floatArrayOf(0.08f, 0.12f, 0.38f),
                horizonColor = floatArrayOf(0.94f, 0.52f, 0.30f),
                fogColor = floatArrayOf(0.82f, 0.50f, 0.36f),
                groundAmbient = floatArrayOf(0.22f, 0.14f, 0.16f),
                fogDensity = 0.00020f,
                cloudCoverage = 0.44f,
                waterDeepColor = floatArrayOf(0.05f, 0.09f, 0.22f),
                waterShallowColor = floatArrayOf(0.24f, 0.18f, 0.28f)
            )
        }
    }
}

/**
 * Per-frame telemetry snapshot fed into [World3DGlTextureView] (read lock-free by the GL thread).
 */
data class World3DRenderTelemetry(
    val routeId: String = "",
    val distanceMeters: Double = 0.0,
    val anchorNanos: Long = System.nanoTime(),
    val speedMPS: Double = 0.0,
    val cadenceRPM: Double = 85.0,
    val powerWatts: Int = 200,
    val ftpWatts: Int = 250,
    val gradePercent: Double = 0.0,
    val isPaused: Boolean = false,
    val elapsedSeconds: Double = 0.0,
    val cameraPreset: WorldCameraPreset = WorldCameraPreset.RoadPOV,
    val atmosphere: WorldAtmosphere = WorldAtmosphere.goldenCoast,
    val showPacer: Boolean = true,
    val pacerDistanceMeters: Double = 28.0,
    val pacerSpeedMPS: Double = 5.5,
    val surfaceType: SurfaceType = SurfaceType.pavedSmooth
)

/**
 * Loads pre-built real-DEM `<routeId>_world.json` packs from `assets/world3d/` (or filesystem dir in tests)
 * and synthesizes a complete procedural ENU corridor pack for any custom user-imported GPX route.
 */
object WorldPackLoader {
    const val WORLD3D_ASSET_DIR = "world3d"
    private const val TAG = "WorldPackLoader"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun decodeWorldPack(rawJson: String): WorldPack? =
        runCatching { json.decodeFromString(WorldPack.serializer(), rawJson) }
            .onFailure { Log.w(TAG, "Failed to decode WorldPack", it) }
            .getOrNull()

    fun loadOrSynthesize(
        route: TrailRoute,
        assetManager: AssetManager? = null,
        directory: File? = null
    ): WorldPack {
        val fileName = "${route.id}_world.json"
        val raw = when {
            directory != null -> {
                val f = File(directory, fileName)
                if (f.isFile) runCatching { f.readText(Charsets.UTF_8) }.getOrNull() else null
            }
            assetManager != null -> {
                runCatching {
                    assetManager.open("$WORLD3D_ASSET_DIR/$fileName")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                }.getOrNull()
            }
            else -> null
        }

        val decoded = raw?.let { decodeWorldPack(it) }
        if (decoded != null && decoded.corridorSamples.size >= 2) {
            return decoded
        }
        return synthesizeProceduralWorldPack(route)
    }

    /**
     * Synthesizes a realistic, watertight ENU corridor world pack for any custom GPX route
     * using real route elevation & curvature with natural California hillside cross-sections.
     */
    fun synthesizeProceduralWorldPack(route: TrailRoute): WorldPack {
        val pts = route.points
        if (pts.isEmpty()) {
            return WorldPack(
                routeId = route.id,
                originLat = 37.8270,
                originLon = -122.4997
            )
        }
        val originLat = pts.first().latitude
        val originLon = pts.first().longitude
        val cosLat = cos(originLat * PI / 180.0)

        val biome = when {
            route.surfaceType == SurfaceType.gravel || route.surfaceType == SurfaceType.dirt ->
                WorldBiome.reservoirTrail
            route.maxElevationMeters >= 650.0 -> WorldBiome.mountainSummit
            route.region.contains("Peninsula", ignoreCase = true) ||
                route.name.contains("Redwood", ignoreCase = true) -> WorldBiome.redwoodCanyon
            route.region.contains("San Francisco", ignoreCase = true) -> WorldBiome.urbanSkyline
            else -> WorldBiome.coastalHeadlands
        }
        val atmosphere = when (biome) {
            WorldBiome.redwoodCanyon -> WorldAtmosphere.redwoodMist
            WorldBiome.mountainSummit -> WorldAtmosphere.sunsetRidge
            WorldBiome.reservoirTrail -> WorldAtmosphere.crispMorning
            else -> WorldAtmosphere.goldenCoast
        }
        val landcover = when (biome) {
            WorldBiome.coastalHeadlands -> WorldLandcover.coastalScrub
            WorldBiome.redwoodCanyon -> WorldLandcover.redwoodForest
            WorldBiome.urbanSkyline -> WorldLandcover.urbanHillside
            WorldBiome.mountainSummit -> WorldLandcover.goldenChaparral
            WorldBiome.reservoirTrail -> WorldLandcover.oakWoodland
        }

        val offsetsL = listOf(-10.0, -25.0, -60.0, -130.0, -260.0, -450.0)
        val offsetsR = listOf(10.0, 25.0, 60.0, 130.0, 260.0, 450.0)
        val isPaved = route.surfaceType == SurfaceType.pavedSmooth || route.surfaceType == SurfaceType.pavedRough
        val hasOcean = route.minElevationMeters < 180.0 && biome != WorldBiome.mountainSummit

        val samples = ArrayList<WorldCorridorSample>(pts.size)
        for (p in pts) {
            val x = (p.longitude - originLon) * 111_320.0 * cosLat
            val z = -(p.latitude - originLat) * 111_320.0
            val y = p.elevationMeters
            val phase = p.distanceMeters * 0.0028

            // Gentle hillside slope: upslope on right, downslope valley on left
            val leftSlope = -0.14 - 0.08 * sin(phase)
            val rightSlope = 0.16 + 0.09 * cos(phase * 0.8)

            val leftElevs = offsetsL.map { off ->
                val d = -off
                val ridge = sin(phase * 1.4 + d * 0.015) * (d * 0.05)
                val target = y + d * leftSlope + ridge
                if (hasOcean) max(0.0, target) else target
            }
            val rightElevs = offsetsR.map { off ->
                val ridge = cos(phase * 1.1 + off * 0.014) * (off * 0.06)
                y + off * rightSlope + ridge
            }

            val leftDrop = (y - leftElevs[1]) / 25.0
            val rightDrop = (y - rightElevs[1]) / 25.0

            samples.add(
                WorldCorridorSample(
                    distanceMeters = p.distanceMeters,
                    x = x,
                    y = y,
                    z = z,
                    headingDegrees = p.headingDegrees,
                    gradePercent = p.gradePercent,
                    leftOffsets = offsetsL,
                    leftElevations = leftElevs,
                    rightOffsets = offsetsR,
                    rightElevations = rightElevs,
                    leftLandcover = landcover,
                    rightLandcover = landcover,
                    leftGuardrail = isPaved && leftDrop > 0.20,
                    rightGuardrail = isPaved && rightDrop > 0.20
                )
            )
        }

        return WorldPack(
            schemaVersion = 1,
            routeId = route.id,
            biome = biome,
            atmosphere = atmosphere,
            originLat = originLat,
            originLon = originLon,
            hasOceanWater = hasOcean,
            waterLevelMeters = 0.0,
            roadWidthMeters = if (isPaved) 7.0 else 4.2,
            hasCenterline = isPaved,
            corridorSamples = samples,
            landmarks = emptyList(),
            waterBodies = emptyList()
        )
    }
}
