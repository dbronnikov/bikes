package com.bayride.app.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class TelemetrySample(
    val id: String = UUID.randomUUID().toString(),
    val timestampEpochMillis: Long,
    val elapsedSeconds: Double,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double,
    val distanceMeters: Double,
    val speedMetersPerSecond: Double,
    val powerWatts: Int,
    val cadenceRPM: Double,
    val heartRateBPM: Int? = null,
    val gradePercent: Double,
    val commandedTiltPercent: Double,
    val caloriesAccumulated: Double,
    val ergTargetWatts: Int? = null,
    val leftRightBalancePercent: Double? = null,
    val coreTempCelsius: Double? = null,
    val virtualGear: Int? = null
)
