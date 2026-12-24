package com.bayride.app.model

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID
import kotlin.math.max

@Serializable
data class RideRecord(
    val id: String = UUID.randomUUID().toString(),
    val routeId: String,
    val routeName: String,
    val workoutName: String? = null,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val elapsedSeconds: Double,
    val movingSeconds: Double,
    val totalDistanceMeters: Double,
    val totalElevationGainMeters: Double,
    val totalElevationLossMeters: Double,
    val averagePowerWatts: Int,
    val maxPowerWatts: Int,
    val normalizedPowerWatts: Int,
    val averageCadenceRPM: Double,
    val maxCadenceRPM: Double,
    val averageHeartRateBPM: Int? = null,
    val maxHeartRateBPM: Int? = null,
    val averageSpeedMPS: Double,
    val maxSpeedMPS: Double,
    val totalCalories: Double,
    val intensityFactor: Double,
    val tss: Double,
    val samples: List<TelemetrySample>,
    val savedToHealth: Boolean = false,
    val healthSessionId: String? = null,
    val stravaActivityId: Long? = null,
    val fitFileName: String? = null,
    val usedSimulator: Boolean = false,
    val primaryDeviceName: String? = null,
    val primaryDeviceManufacturer: String? = null,
    val primaryDeviceModel: String? = null,
    val connectedDevices: List<RecordedDeviceMetadata> = emptyList(),
    val completedSegments: List<CompletedSegmentEffort>? = emptyList(),
    val ghostSummary: GhostRaceSummary? = null
) {
    val deviceDisplayLabel: String
        get() = primaryDeviceName?.takeIf { it.isNotBlank() }
            ?: if (usedSimulator) "Virtual Simulator" else "Smart Bike / Trainer"

    val formattedDuration: String
        get() = formatDuration(elapsedSeconds)

    companion object {
        fun formatDuration(seconds: Double): String {
            val total = max(0.0, seconds).toInt()
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%02d:%02d", m, s)
            }
        }
    }
}

enum class RideControlMode(val label: String) {
    SIM("SIM"),
    ERG("ERG")
}

sealed class RideLifecycleState {
    data object Idle : RideLifecycleState()
    data object Riding : RideLifecycleState()
    data object Paused : RideLifecycleState()
    data class Finished(val record: RideRecord) : RideLifecycleState()
}
