package com.bayride.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
enum class SegmentSource {
    @SerialName("bundled")
    Bundled,

    @SerialName("stravaStarred")
    StravaStarred,

    @SerialName("stravaRoute")
    StravaRoute
}

/**
 * On-disk catalog format shared between iOS and Android (`assets/segments/bay_area_segments.json`).
 */
@Serializable
data class BundledSegmentCatalog(
    val version: Int = 1,
    val generatedAt: String = "",
    val segments: List<BundledSegmentEntry> = emptyList()
)

@Serializable
data class BundledSegmentEntry(
    val id: String,
    val routeId: String,
    val stravaSegmentId: Long? = null,
    val name: String,
    val startDistanceMeters: Double,
    val endDistanceMeters: Double,
    val distanceMeters: Double,
    val averageGradePercent: Double,
    val elevationGainMeters: Double,
    val climbCategory: Int = 0,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val verifiedStravaId: Boolean = false
) {
    fun toRouteSegment(): RouteSegment = RouteSegment(
        id = id,
        routeId = routeId,
        stravaSegmentId = stravaSegmentId,
        name = name,
        source = SegmentSource.Bundled,
        startDistanceMeters = startDistanceMeters,
        endDistanceMeters = endDistanceMeters,
        distanceMeters = distanceMeters,
        averageGradePercent = averageGradePercent,
        elevationGainMeters = elevationGainMeters,
        climbCategory = climbCategory,
        startLatitude = startLatitude,
        startLongitude = startLongitude,
        endLatitude = endLatitude,
        endLongitude = endLongitude,
        verifiedStravaId = verifiedStravaId
    )
}

/**
 * Runtime segment aligned onto a specific [TrailRoute].
 */
@Serializable
data class RouteSegment(
    val id: String,
    val routeId: String,
    val stravaSegmentId: Long? = null,
    val name: String,
    val source: SegmentSource = SegmentSource.Bundled,
    val startDistanceMeters: Double,
    val endDistanceMeters: Double,
    val distanceMeters: Double,
    val averageGradePercent: Double,
    val elevationGainMeters: Double,
    val climbCategory: Int = 0,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val verifiedStravaId: Boolean = false,
    val starred: Boolean = false,
    val prElapsedSeconds: Double? = null,
    val prDate: String? = null,
    val prActivityId: Long? = null,
    val effortCount: Int? = null,
    val komElapsedSeconds: Double? = null,
    val qomElapsedSeconds: Double? = null,
    val komDisplay: String? = null,
    val qomDisplay: String? = null,
    val localLegendName: String? = null,
    val localLegendEfforts: Int? = null,
    val athleteEffortTrack: GhostTrack? = null
) {
    val climbCategoryLabel: String
        get() = when (climbCategory) {
            5 -> "HC"
            4 -> "Cat 1"
            3 -> "Cat 2"
            2 -> "Cat 3"
            1 -> "Cat 4"
            else -> "Flat"
        }

    val stravaLeaderboardAppUri: String?
        get() = stravaSegmentId?.takeIf { it > 0L }?.let { "strava://segments/$it/leaderboard" }

    val stravaLeaderboardWebUrl: String?
        get() = stravaSegmentId?.takeIf { it > 0L }?.let { "https://www.strava.com/segments/$it" }

    fun withDetail(detail: StravaDetailedSegment): RouteSegment = copy(
        name = detail.name.ifBlank { name },
        starred = detail.starred ?: starred,
        prElapsedSeconds = detail.athleteSegmentStats?.prElapsedTime?.toDouble() ?: prElapsedSeconds,
        prDate = detail.athleteSegmentStats?.prDate ?: prDate,
        prActivityId = detail.athleteSegmentStats?.prActivityId ?: prActivityId,
        effortCount = detail.athleteSegmentStats?.effortCount ?: effortCount,
        komDisplay = detail.xoms?.kom ?: komDisplay,
        qomDisplay = detail.xoms?.qom ?: qomDisplay,
        komElapsedSeconds = SegmentTimeParser.parseSeconds(detail.xoms?.kom) ?: komElapsedSeconds,
        qomElapsedSeconds = SegmentTimeParser.parseSeconds(detail.xoms?.qom) ?: qomElapsedSeconds,
        localLegendName = detail.localLegend?.title ?: localLegendName,
        localLegendEfforts = detail.localLegend?.effortCount?.toIntOrNull() ?: localLegendEfforts
    )
}

@Serializable
data class CompletedSegmentEffort(
    val segmentId: String,
    val stravaSegmentId: Long? = null,
    val name: String,
    val distanceMeters: Double,
    val averageGradePercent: Double,
    val climbCategory: Int = 0,
    val elapsedSeconds: Double,
    val averagePowerWatts: Int,
    val maxPowerWatts: Int,
    val averageHeartRateBPM: Int? = null,
    val prSeconds: Double? = null,
    val komSeconds: Double? = null,
    /** Positive = faster than PR (beat PR). */
    val deltaVsPrSeconds: Double? = null,
    /** Positive = faster than KOM (beat KOM). */
    val deltaVsKomSeconds: Double? = null,
    val ghostName: String? = null,
    /** Positive = faster than ghost (beat ghost). */
    val deltaVsGhostSeconds: Double? = null,
    val isNewLocalPr: Boolean = false
) {
    val stravaLeaderboardAppUri: String?
        get() = stravaSegmentId?.takeIf { it > 0L }?.let { "strava://segments/$it/leaderboard" }

    val stravaLeaderboardWebUrl: String?
        get() = stravaSegmentId?.takeIf { it > 0L }?.let { "https://www.strava.com/segments/$it" }
}

sealed class SegmentLivePhase {
    data object Idle : SegmentLivePhase()

    data class Approaching(
        val segment: RouteSegment,
        val distanceToStartMeters: Double
    ) : SegmentLivePhase()

    data class Active(
        val segment: RouteSegment,
        val elapsedSeconds: Double,
        val remainingMeters: Double,
        val progressFraction: Double,
        val ghostState: GhostLiveState? = null,
        val estimatedFinishSeconds: Double? = null,
        val requiredWattsToBeatGhost: Int? = null
    ) : SegmentLivePhase()

    data class Completed(
        val effort: CompletedSegmentEffort,
        val remainingBannerSeconds: Double
    ) : SegmentLivePhase()
}

// MARK: - Strava API v3 DTOs

@Serializable
data class StravaLatLng(
    val latitude: Double,
    val longitude: Double
)

@Serializable
data class StravaMapSummary(
    val id: String? = null,
    val polyline: String? = null,
    @SerialName("summary_polyline") val summaryPolyline: String? = null
)

@Serializable
data class StravaXoms(
    val kom: String? = null,
    val qom: String? = null,
    val overall: String? = null
)

@Serializable
data class StravaAthleteSegmentStats(
    @SerialName("pr_elapsed_time") val prElapsedTime: Int? = null,
    @SerialName("pr_date") val prDate: String? = null,
    @SerialName("pr_activity_id") val prActivityId: Long? = null,
    @SerialName("effort_count") val effortCount: Int? = null
)

@Serializable
data class StravaLocalLegend(
    @SerialName("athlete_id") val athleteId: Long? = null,
    val title: String? = null,
    @SerialName("effort_count") val effortCount: String? = null,
    @SerialName("effort_description") val effortDescription: String? = null
)

@Serializable
data class StravaSummarySegment(
    val id: Long,
    val name: String,
    @SerialName("activity_type") val activityType: String? = null,
    val distance: Double = 0.0,
    @SerialName("average_grade") val averageGrade: Double = 0.0,
    @SerialName("maximum_grade") val maximumGrade: Double = 0.0,
    @SerialName("elevation_high") val elevationHigh: Double? = null,
    @SerialName("elevation_low") val elevationLow: Double? = null,
    @SerialName("total_elevation_gain") val totalElevationGain: Double? = null,
    @SerialName("climb_category") val climbCategory: Int = 0,
    @SerialName("start_latlng") val startLatLng: List<Double>? = null,
    @SerialName("end_latlng") val endLatLng: List<Double>? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val starred: Boolean = false,
    @SerialName("athlete_pr_effort") val athletePrEffort: StravaPrEffortSummary? = null,
    val map: StravaMapSummary? = null
) {
    val startCoordinate: LatLon?
        get() = startLatLng?.takeIf { it.size >= 2 }?.let { LatLon(it[0], it[1]) }

    val endCoordinate: LatLon?
        get() = endLatLng?.takeIf { it.size >= 2 }?.let { LatLon(it[0], it[1]) }
}

@Serializable
data class StravaPrEffortSummary(
    val id: Long? = null,
    @SerialName("elapsed_time") val elapsedTime: Int? = null,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("start_date_local") val startDateLocal: String? = null
)

@Serializable
data class StravaDetailedSegment(
    val id: Long,
    val name: String,
    @SerialName("activity_type") val activityType: String? = null,
    val distance: Double = 0.0,
    @SerialName("average_grade") val averageGrade: Double = 0.0,
    @SerialName("maximum_grade") val maximumGrade: Double = 0.0,
    @SerialName("total_elevation_gain") val totalElevationGain: Double? = null,
    @SerialName("elevation_high") val elevationHigh: Double? = null,
    @SerialName("elevation_low") val elevationLow: Double? = null,
    @SerialName("climb_category") val climbCategory: Int = 0,
    @SerialName("start_latlng") val startLatLng: List<Double>? = null,
    @SerialName("end_latlng") val endLatLng: List<Double>? = null,
    val starred: Boolean? = null,
    @SerialName("effort_count") val effortCount: Int? = null,
    @SerialName("athlete_count") val athleteCount: Int? = null,
    @SerialName("star_count") val starCount: Int? = null,
    val map: StravaMapSummary? = null,
    val xoms: StravaXoms? = null,
    @SerialName("athlete_segment_stats") val athleteSegmentStats: StravaAthleteSegmentStats? = null,
    @SerialName("local_legend") val localLegend: StravaLocalLegend? = null
) {
    val startCoordinate: LatLon?
        get() = startLatLng?.takeIf { it.size >= 2 }?.let { LatLon(it[0], it[1]) }

    val endCoordinate: LatLon?
        get() = endLatLng?.takeIf { it.size >= 2 }?.let { LatLon(it[0], it[1]) }
}

@Serializable
data class StravaSegmentEffort(
    val id: Long,
    val name: String? = null,
    @SerialName("elapsed_time") val elapsedTime: Int = 0,
    @SerialName("moving_time") val movingTime: Int = 0,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("start_date_local") val startDateLocal: String? = null,
    val distance: Double = 0.0,
    @SerialName("average_watts") val averageWatts: Double? = null,
    @SerialName("average_cadence") val averageCadence: Double? = null,
    @SerialName("average_heartrate") val averageHeartrate: Double? = null,
    @SerialName("max_heartrate") val maxHeartrate: Double? = null,
    @SerialName("pr_rank") val prRank: Int? = null,
    @SerialName("kom_rank") val komRank: Int? = null,
    val segment: StravaSummarySegment? = null
)

@Serializable
data class StravaStreamSet(
    val latlng: List<LatLon> = emptyList(),
    val distance: List<Double> = emptyList(),
    val altitude: List<Double> = emptyList(),
    val time: List<Double> = emptyList(),
    val watts: List<Double> = emptyList(),
    val heartrate: List<Double> = emptyList(),
    val cadence: List<Double> = emptyList(),
    @SerialName("velocity_smooth") val velocitySmooth: List<Double> = emptyList()
)

@Serializable
data class StravaRouteSummary(
    val id: Long,
    @SerialName("id_str") val idStr: String? = null,
    val name: String,
    val description: String? = null,
    val distance: Double = 0.0,
    @SerialName("elevation_gain") val elevationGain: Double = 0.0,
    val type: Int? = null,
    @SerialName("sub_type") val subType: Int? = null,
    val starred: Boolean? = null,
    val map: StravaMapSummary? = null,
    val segments: List<StravaSummarySegment> = emptyList()
) {
    val effectiveId: Long
        get() = idStr?.toLongOrNull() ?: id
}

@Serializable
data class StravaAthleteProfile(
    val id: Long,
    val firstname: String? = null,
    val lastname: String? = null,
    val summit: Boolean = false,
    val ftp: Int? = null,
    val weight: Double? = null
) {
    val fullName: String?
        get() = listOfNotNull(firstname, lastname).joinToString(" ").trim().takeIf { it.isNotEmpty() }
}

sealed class StravaSegmentEffortsResult {
    data class Success(val efforts: List<StravaSegmentEffort>) : StravaSegmentEffortsResult()
    data class SubscriptionRequired(val message: String) : StravaSegmentEffortsResult()
}

data class ImportedStravaRoute(
    val route: TrailRoute,
    val matchedSegments: List<RouteSegment>
)

sealed class StravaException(message: String) : Exception(message) {
    class SubscriptionRequired(
        message: String = "Strava subscription required to fetch segment effort streams."
    ) : StravaException(message)

    class ScopeUpgradeRequired(
        message: String = "Reconnect Strava to grant permissions for segments and routes."
    ) : StravaException(message)
}

/**
 * Helper to parse Strava XOM strings like `"14:23"`, `"1:02:15"`, `"45s"` into seconds.
 */
object SegmentTimeParser {
    fun parseSeconds(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().lowercase()
        if (cleaned.endsWith("s") && !cleaned.contains(":")) {
            return cleaned.removeSuffix("s").trim().toDoubleOrNull()
        }
        val parts = cleaned.split(":").map { it.trim() }
        if (parts.isEmpty() || parts.any { it.toDoubleOrNull() == null }) return null
        return when (parts.size) {
            1 -> parts[0].toDouble()
            2 -> parts[0].toDouble() * 60.0 + parts[1].toDouble()
            3 -> parts[0].toDouble() * 3600.0 + parts[1].toDouble() * 60.0 + parts[2].toDouble()
            else -> null
        }
    }

    fun formatDelta(deltaSeconds: Double): String {
        val sign = if (deltaSeconds >= 0.0) "-" else "+"
        // Note: display convention in cycling: beating ghost by 12s shows "-0:12" (faster) or "+0:12" ahead
        val total = abs(deltaSeconds).toInt()
        val m = total / 60
        val s = total % 60
        return if (m >= 60) {
            val h = m / 60
            val rm = m % 60
            String.format(java.util.Locale.US, "%s%d:%02d:%02d", sign, h, rm, s)
        } else {
            String.format(java.util.Locale.US, "%s%d:%02d", sign, m, s)
        }
    }

    fun formatAheadBehindDelta(deltaSeconds: Double): String {
        val sign = if (deltaSeconds >= 0.0) "+" else "-"
        val total = abs(deltaSeconds).toInt()
        val m = total / 60
        val s = total % 60
        return if (m >= 60) {
            val h = m / 60
            val rm = m % 60
            String.format(java.util.Locale.US, "%s%d:%02d:%02d", sign, h, rm, s)
        } else {
            String.format(java.util.Locale.US, "%s%d:%02d", sign, m, s)
        }
    }
}
