package com.bayride.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/**
 * Origin of a [GhostTrack].
 *
 * Compliance rule: Only [LocalHistory] tracks may be exported/shared as `.bayride-ghost` files.
 */
@Serializable
enum class GhostSource(val displayName: String, val shortLabel: String) {
    @SerialName("localHistory")
    LocalHistory(displayName = "Local Ride", shortLabel = "Local"),

    @SerialName("stravaEffort")
    StravaEffort(displayName = "Strava Effort", shortLabel = "Strava"),

    @SerialName("physicsTargetTime")
    PhysicsTargetTime(displayName = "Goal Time Pacer", shortLabel = "Target"),

    @SerialName("physicsTargetWkg")
    PhysicsTargetWkg(displayName = "W/kg Pacer", shortLabel = "W/kg"),

    @SerialName("importedFile")
    ImportedFile(displayName = "Imported Ghost", shortLabel = "Friend");

    val isExportable: Boolean
        get() = this == LocalHistory
}

@Serializable
data class GhostSample(
    val distanceMeters: Double,
    val elapsedSeconds: Double,
    val powerWatts: Int? = null,
    val speedMPS: Double = 0.0,
    val elevationMeters: Double = 0.0
)

@Serializable
data class GhostTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val source: GhostSource,
    val routeId: String? = null,
    val routeName: String? = null,
    val segmentId: String? = null,
    val segmentName: String? = null,
    val createdAt: String = Instant.now().toString(),
    val totalDistanceMeters: Double,
    val totalElapsedSeconds: Double,
    val averagePowerWatts: Int? = null,
    val samples: List<GhostSample>,
    /** Optional starting offset when a ghost applies only to a segment inside a route. */
    val routeStartOffsetMeters: Double = 0.0
) {
    val isExportable: Boolean
        get() = source.isExportable
}

/**
 * Cross-platform `.bayride-ghost` file payload (`bayride-ghost-v1`).
 */
@Serializable
data class GhostFilePayload(
    val format: String = FORMAT_V1,
    val id: String,
    val name: String,
    val source: GhostSource,
    val routeId: String? = null,
    val routeName: String? = null,
    val segmentId: String? = null,
    val segmentName: String? = null,
    val createdAt: String,
    val totalDistanceMeters: Double,
    val totalElapsedSeconds: Double,
    val averagePowerWatts: Int? = null,
    val samples: List<GhostSample>
) {
    companion object {
        const val FORMAT_V1 = "bayride-ghost-v1"
        const val FILE_EXTENSION = "bayride-ghost"
    }
}

/**
 * Instantaneous ghost comparison state computed during a ride.
 *
 * Sign conventions:
 * - [deltaSeconds] > 0 means the rider is AHEAD of the ghost (faster by that many seconds).
 * - [deltaSeconds] < 0 means the rider is BEHIND the ghost.
 * - [deltaMeters] > 0 means the rider is AHEAD of the ghost by that distance.
 */
data class GhostLiveState(
    val ghostDistanceMeters: Double,
    val ghostLatitude: Double,
    val ghostLongitude: Double,
    val ghostHeadingDegrees: Double,
    val ghostProgressFraction: Double,
    val deltaSeconds: Double,
    val deltaMeters: Double,
    val ghostPowerWatts: Int?,
    val ghostSpeedMPS: Double,
    val estimatedFinishSeconds: Double?,
    val isFinished: Boolean
) {
    val isAhead: Boolean
        get() = deltaSeconds >= 0.0

    val coordinate: LatLon
        get() = LatLon(latitude = ghostLatitude, longitude = ghostLongitude)
}

@Serializable
data class GhostRaceSummary(
    val ghostId: String,
    val ghostName: String,
    val source: GhostSource,
    val ghostTotalSeconds: Double,
    val riderTotalSeconds: Double,
    /** Positive = rider beat ghost; negative = rider finished behind ghost. */
    val deltaSeconds: Double,
    val ghostAveragePowerWatts: Int? = null,
    val riderAveragePowerWatts: Int? = null
) {
    val didWin: Boolean
        get() = deltaSeconds >= 0.0
}

/**
 * Convenience representation for UI pickers.
 */
sealed class GhostSelection {
    data object Off : GhostSelection()
    data object MyStravaPR : GhostSelection()
    data object LastStravaEffort : GhostSelection()
    data class LocalBest(val rideId: String? = null) : GhostSelection()
    data object KomPacer : GhostSelection()
    data object QomPacer : GhostSelection()
    data class CustomTargetTime(val targetSeconds: Double, val label: String = "Goal Time") : GhostSelection()
    data class CustomTargetWkg(val targetWkg: Double, val label: String? = null) : GhostSelection()
    data class Imported(val track: GhostTrack) : GhostSelection()
    data class SegmentEffort(val segmentId: Long, val effortId: Long, val label: String) : GhostSelection()
}
