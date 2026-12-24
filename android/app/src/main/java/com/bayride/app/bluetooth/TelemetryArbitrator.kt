package com.bayride.app.bluetooth

import com.bayride.app.bluetooth.protocols.VirtualPowerLibrary
import com.bayride.app.model.ConnectedDeviceInfo
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.RecordedDeviceMetadata
import com.bayride.app.model.SensorSlot
import kotlin.math.max

data class TelemetrySourceInput(
    val trainerPowerWatts: Int? = null,
    val trainerCadenceRPM: Double? = null,
    val trainerSpeedKMH: Double? = null,
    val trainerHeartRateBPM: Int? = null,
    val trainerLeftRightBalance: Double? = null,
    val trainerProtocol: DeviceProtocolKind? = null,
    val trainerName: String? = null,

    val powerMeterWatts: Int? = null,
    val powerMeterCadenceRPM: Double? = null,
    val powerMeterLeftRightBalance: Double? = null,
    val powerMeterName: String? = null,

    val cscSpeedKMH: Double? = null,
    val cscCadenceRPM: Double? = null,
    val cscSensorName: String? = null,

    val hrmBPM: Int? = null,
    val hrmRmssdMs: Double? = null,
    val hrmContactDetected: Boolean? = null,
    val hrmName: String? = null,

    val coreTempCelsius: Double? = null,
    val steeringAngleDegrees: Double? = null,
    val virtualGear: Int? = null,
    val smo2Percent: Double? = null,
    val radarThreatCount: Int = 0,
    val radarNearestMeters: Int? = null,
    val drivetrainGearLabel: String? = null,
    val tirePressurePSI: Double? = null,

    val preferPowerMeterSource: Boolean = true,
    val classicTrainerCurveId: String = "generic_fluid"
)

data class ArbitratedTelemetry(
    val powerWatts: Int,
    val cadenceRPM: Double,
    val speedKMH: Double,
    val heartRateBPM: Int?,
    val leftRightBalancePercent: Double?,
    val hrvRmssdMs: Double?,
    val hrmContactDetected: Boolean?,
    val coreTempCelsius: Double?,
    val steeringAngleDegrees: Double?,
    val virtualGear: Int?,
    val smo2Percent: Double?,
    val radarThreatCount: Int,
    val radarNearestMeters: Int?,
    val drivetrainGearLabel: String?,
    val tirePressurePSI: Double?,
    val powerSourceLabel: String,
    val activeProtocolKind: DeviceProtocolKind?,
    val isUsingVirtualPower: Boolean
)

/**
 * Multi-sensor telemetry arbitrator supporting PowerMatch (dedicated power meter preference),
 * CSC speed/cadence precedence, virtual power fallback for classic trainers, and
 * deterministic device metadata ordering for FIT `device_info` records.
 */
object TelemetryArbitrator {
    val metadataOrder: List<SensorSlot> = listOf(
        SensorSlot.controllableTrainer,
        SensorSlot.powerMeter,
        SensorSlot.speedSensor,
        SensorSlot.cadenceSensor,
        SensorSlot.heartRateMonitor,
        SensorSlot.bikeComputer,
        SensorSlot.accessory
    )

    private data class PowerCandidate(
        val watts: Int,
        val label: String,
        val protocol: DeviceProtocolKind?
    )

    fun arbitrate(input: TelemetrySourceInput): ArbitratedTelemetry {
        val pmCandidate = input.powerMeterWatts?.let {
            PowerCandidate(
                watts = max(0, it),
                label = nonEmptyLabel(input.powerMeterName, "Power Meter"),
                protocol = DeviceProtocolKind.cps
            )
        }
        val trainerCandidate = input.trainerPowerWatts?.let {
            PowerCandidate(
                watts = max(0, it),
                label = nonEmptyLabel(input.trainerName, "Trainer"),
                protocol = input.trainerProtocol
            )
        }

        val powerWatts: Int
        val powerSourceLabel: String
        val activeProtocolKind: DeviceProtocolKind?
        val isUsingVirtualPower: Boolean

        if (input.preferPowerMeterSource) {
            when {
                pmCandidate != null -> {
                    powerWatts = pmCandidate.watts
                    powerSourceLabel = pmCandidate.label
                    activeProtocolKind = pmCandidate.protocol
                    isUsingVirtualPower = false
                }
                trainerCandidate != null -> {
                    powerWatts = trainerCandidate.watts
                    powerSourceLabel = trainerCandidate.label
                    activeProtocolKind = trainerCandidate.protocol
                    isUsingVirtualPower = false
                }
                input.cscSpeedKMH != null -> {
                    powerWatts = VirtualPowerLibrary.watts(input.cscSpeedKMH, input.classicTrainerCurveId)
                    powerSourceLabel = "Virtual Power"
                    activeProtocolKind = DeviceProtocolKind.csc
                    isUsingVirtualPower = true
                }
                else -> {
                    powerWatts = 0
                    powerSourceLabel = "None"
                    activeProtocolKind = input.trainerProtocol
                    isUsingVirtualPower = false
                }
            }
        } else {
            when {
                trainerCandidate != null -> {
                    powerWatts = trainerCandidate.watts
                    powerSourceLabel = trainerCandidate.label
                    activeProtocolKind = trainerCandidate.protocol
                    isUsingVirtualPower = false
                }
                pmCandidate != null -> {
                    powerWatts = pmCandidate.watts
                    powerSourceLabel = pmCandidate.label
                    activeProtocolKind = pmCandidate.protocol
                    isUsingVirtualPower = false
                }
                input.cscSpeedKMH != null -> {
                    powerWatts = VirtualPowerLibrary.watts(input.cscSpeedKMH, input.classicTrainerCurveId)
                    powerSourceLabel = "Virtual Power"
                    activeProtocolKind = DeviceProtocolKind.csc
                    isUsingVirtualPower = true
                }
                else -> {
                    powerWatts = 0
                    powerSourceLabel = "None"
                    activeProtocolKind = input.trainerProtocol
                    isUsingVirtualPower = false
                }
            }
        }

        // Cadence priority: CSC > Power Meter > Trainer
        val cadenceRPM = max(
            0.0,
            input.cscCadenceRPM ?: input.powerMeterCadenceRPM ?: input.trainerCadenceRPM ?: 0.0
        )

        // Speed priority: CSC > Trainer
        val speedKMH = max(
            0.0,
            input.cscSpeedKMH ?: input.trainerSpeedKMH ?: 0.0
        )

        // Heart rate priority: dedicated HRM > Trainer embedded HR
        val heartRateBPM = input.hrmBPM ?: input.trainerHeartRateBPM

        return ArbitratedTelemetry(
            powerWatts = powerWatts,
            cadenceRPM = cadenceRPM,
            speedKMH = speedKMH,
            heartRateBPM = heartRateBPM,
            leftRightBalancePercent = input.powerMeterLeftRightBalance ?: input.trainerLeftRightBalance,
            hrvRmssdMs = input.hrmRmssdMs,
            hrmContactDetected = input.hrmContactDetected,
            coreTempCelsius = input.coreTempCelsius,
            steeringAngleDegrees = input.steeringAngleDegrees,
            virtualGear = input.virtualGear,
            smo2Percent = input.smo2Percent,
            radarThreatCount = input.radarThreatCount,
            radarNearestMeters = input.radarNearestMeters,
            drivetrainGearLabel = input.drivetrainGearLabel,
            tirePressurePSI = input.tirePressurePSI,
            powerSourceLabel = powerSourceLabel,
            activeProtocolKind = activeProtocolKind,
            isUsingVirtualPower = isUsingVirtualPower
        )
    }

    fun buildRecordedMetadata(
        connected: Map<SensorSlot, ConnectedDeviceInfo>
    ): List<RecordedDeviceMetadata> {
        val result = mutableListOf<RecordedDeviceMetadata>()
        val seenIds = mutableSetOf<String>()

        for (slot in metadataOrder) {
            val info = connected[slot] ?: continue
            if (!seenIds.add(info.id)) continue
            result.add(
                RecordedDeviceMetadata(
                    id = info.id,
                    name = info.name,
                    category = info.category,
                    protocolUsed = info.protocolUsed,
                    manufacturer = info.brand,
                    model = info.model,
                    firmwareVersion = info.firmwareVersion,
                    batteryPercent = info.batteryPercent,
                    fitManufacturerID = info.fitManufacturerID
                )
            )
        }
        return result
    }

    fun selectPrimaryDevice(
        connected: Map<SensorSlot, ConnectedDeviceInfo>,
        preferPowerMeter: Boolean
    ): ConnectedDeviceInfo? {
        val priority = if (preferPowerMeter) {
            listOf(
                SensorSlot.powerMeter,
                SensorSlot.controllableTrainer,
                SensorSlot.speedSensor,
                SensorSlot.cadenceSensor,
                SensorSlot.heartRateMonitor,
                SensorSlot.bikeComputer,
                SensorSlot.accessory
            )
        } else {
            listOf(
                SensorSlot.controllableTrainer,
                SensorSlot.powerMeter,
                SensorSlot.speedSensor,
                SensorSlot.cadenceSensor,
                SensorSlot.heartRateMonitor,
                SensorSlot.bikeComputer,
                SensorSlot.accessory
            )
        }
        for (slot in priority) {
            val info = connected[slot]
            if (info != null) return info
        }
        return null
    }

    private fun nonEmptyLabel(raw: String?, fallback: String): String {
        val trimmed = raw?.trim()
        return if (trimmed.isNullOrEmpty()) fallback else trimmed
    }
}
