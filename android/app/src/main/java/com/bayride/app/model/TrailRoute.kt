package com.bayride.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Serializable
data class LatLon(
    val latitude: Double,
    val longitude: Double
)

@Serializable
enum class SurfaceType(
    val displayName: String,
    val shortName: String,
    val crr: Double
) {
    @SerialName("pavedSmooth")
    pavedSmooth(displayName = "Smooth Asphalt", shortName = "Paved", crr = 0.0040),

    @SerialName("pavedRough")
    pavedRough(displayName = "Rough Pavement", shortName = "Rough", crr = 0.0052),

    @SerialName("gravel")
    gravel(displayName = "Gravel", shortName = "Gravel", crr = 0.0085),

    @SerialName("dirt")
    dirt(displayName = "Dirt Trail", shortName = "Dirt", crr = 0.0120);

    /**
     * FTMS Op Code 0x11 expects Crr in 0.0001 resolution (unsigned byte 0..255).
     */
    val ftmsByte: Int
        get() = (crr * 10_000.0).roundToInt().coerceIn(0, 255)
}

@Serializable
enum class RouteDifficulty(
    val displayName: String,
    val colorArgb: Long
) {
    @SerialName("easy")
    easy(displayName = "Easy", colorArgb = 0xFF38D97AL),

    @SerialName("moderate")
    moderate(displayName = "Moderate", colorArgb = 0xFF00D4FFL),

    @SerialName("hard")
    hard(displayName = "Hard", colorArgb = 0xFFFF9F24L),

    @SerialName("epic")
    epic(displayName = "Epic", colorArgb = 0xFFFF4557L)
}

@Serializable
data class RoutePoint(
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double,
    val distanceMeters: Double,
    val gradePercent: Double,
    val headingDegrees: Double
) {
    val coordinate: LatLon
        get() = LatLon(latitude = latitude, longitude = longitude)
}

enum class RouteRegionGroup(val displayName: String) {
    ALL("All"),
    SF_MARIN("SF & Marin"),
    PENINSULA("Peninsula"),
    SOUTH_BAY("South Bay"),
    EAST_BAY("East Bay"),
    CUSTOM("Custom")
}

@Serializable
data class TrailRoute(
    val id: String,
    val name: String,
    val region: String,
    val subtitle: String,
    val description: String,
    val difficulty: RouteDifficulty,
    val surfaceType: SurfaceType,
    val elevationSource: String? = null,
    val totalDistanceMeters: Double,
    val totalElevationGainMeters: Double,
    val totalElevationLossMeters: Double,
    val maxGradePercent: Double,
    val averageGradePercent: Double,
    val isCustom: Boolean = false,
    val points: List<RoutePoint>
) {
    val elevationBadge: String
        get() {
            val src = elevationSource
            if (src != null) {
                if (src.contains("1m")) return "1m LiDAR"
                if (src.contains("lidar", ignoreCase = true)) return "LiDAR"
                if (src.contains("gpx", ignoreCase = true)) return "GPX"
                return "DEM"
            }
            return if (isCustom) "GPX" else "LiDAR"
        }

    val regionGroup: RouteRegionGroup
        get() {
            if (isCustom) return RouteRegionGroup.CUSTOM
            val r = region.lowercase()
            if (r.contains("south bay") || r.contains("palo alto") || r.contains("cupertino") ||
                r.contains("san jose") || r.contains("saratoga")
            ) {
                return RouteRegionGroup.SOUTH_BAY
            }
            if (r.contains("east bay") || r.contains("berkeley") || r.contains("oakland")) {
                return RouteRegionGroup.EAST_BAY
            }
            if (r.contains("peninsula") || r.contains("woodside") ||
                r.contains("crystal springs") || r.contains("coastside")
            ) {
                return RouteRegionGroup.PENINSULA
            }
            return RouteRegionGroup.SF_MARIN
        }

    val startCoordinate: LatLon
        get() = points.firstOrNull()?.coordinate ?: LatLon(37.8270, -122.4997)

    val minElevationMeters: Double
        get() = points.minOfOrNull { it.elevationMeters } ?: 0.0

    val maxElevationMeters: Double
        get() = points.maxOfOrNull { it.elevationMeters } ?: 0.0

    val coordinates: List<LatLon>
        get() = points.map { it.coordinate }

    data class Bounds(
        val minLat: Double,
        val maxLat: Double,
        val minLon: Double,
        val maxLon: Double
    ) {
        val center: LatLon
            get() = LatLon((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
        val latSpan: Double
            get() = max((maxLat - minLat) * 1.35, 0.015)
        val lonSpan: Double
            get() = max((maxLon - minLon) * 1.35, 0.015)
    }

    val bounds: Bounds
        get() {
            if (points.isEmpty()) {
                return Bounds(37.58, 37.98, -122.62, -122.22)
            }
            var minLat = points[0].latitude
            var maxLat = points[0].latitude
            var minLon = points[0].longitude
            var maxLon = points[0].longitude
            for (p in points) {
                minLat = min(minLat, p.latitude)
                maxLat = max(maxLat, p.latitude)
                minLon = min(minLon, p.longitude)
                maxLon = max(maxLon, p.longitude)
            }
            return Bounds(minLat, maxLat, minLon, maxLon)
        }

    companion object {
        fun gradeColorArgb(grade: Double): Long = when {
            grade < -2.0 -> 0xFF408FFFL
            grade < 2.0 -> 0xFF29D99EL
            grade < 5.0 -> 0xFFF5DB33L
            grade < 8.0 -> 0xFFFF8C24L
            grade < 12.0 -> 0xFFFA3D3DL
            else -> 0xFFB81FEBL
        }
    }
}

data class RoutePosition(
    val coordinate: LatLon,
    val elevationMeters: Double,
    val gradePercent: Double,
    val headingDegrees: Double,
    val distanceMeters: Double,
    val progressFraction: Double,
    val remainingDistanceMeters: Double,
    val upcomingMaxGradePercent: Double,
    val upcomingSteepDistanceMeters: Double?,
    val surfaceType: SurfaceType,
    val pointIndex: Int
)

data class ElevationBin(
    val distanceMeters: Double,
    val elevationMeters: Double,
    val gradePercent: Double,
    val fraction: Double
)

data class UpcomingClimbSummary(
    val maxGradePercent: Double,
    val distanceToSteepMeters: Double?
)

enum class TurnDirection(val shortLabel: String, val isLeft: Boolean) {
    SLIGHT_LEFT("Slight Left", true),
    LEFT("Turn Left", true),
    SHARP_LEFT("Sharp Left", true),
    HAIRPIN_LEFT("Hairpin Left", true),
    SLIGHT_RIGHT("Slight Right", false),
    RIGHT("Turn Right", false),
    SHARP_RIGHT("Sharp Right", false),
    HAIRPIN_RIGHT("Hairpin Right", false)
}

data class UpcomingTurnSummary(
    val direction: TurnDirection,
    val deltaDegrees: Double,
    val distanceMeters: Double
)
