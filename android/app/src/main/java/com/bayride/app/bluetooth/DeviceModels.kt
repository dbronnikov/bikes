package com.bayride.app.bluetooth

import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind

/**
 * Convenience re-exports and Bluetooth-layer protocol state models matching Apple's
 * `DeviceModels.swift`, `FTMSProtocol.swift`, `HRMProtocol.swift`, `BikeSimulator.swift`,
 * and `BikeComputerBridge.swift`.
 *
 * Core serializable device types (`DeviceCategory`, `DeviceProtocolKind`, `SensorSlot`,
 * `HeadwindControlMode`, `TacxRoadSurfacePattern`, `DeviceCapabilities`, `DeviceProfile`,
 * `ConnectedDeviceInfo`, `RecordedDeviceMetadata`, `WheelCircumferencePreset`) live in
 * `com.bayride.app.model.SensorModels.kt` so model/engine/UI layers share them without
 * circular dependencies.
 */
data class FtmsFeatureSet(
    val rawMachineFeatures: Long,
    val rawTargetSettings: Long
) {
    // Machine Features (bytes 0..3)
    val supportsCadence: Boolean get() = (rawMachineFeatures and (1L shl 1)) != 0L
    val supportsTotalDistance: Boolean get() = (rawMachineFeatures and (1L shl 2)) != 0L
    val supportsInclination: Boolean get() = (rawMachineFeatures and (1L shl 3)) != 0L
    val supportsResistanceLevel: Boolean get() = (rawMachineFeatures and (1L shl 7)) != 0L
    val supportsHeartRateMeasurement: Boolean get() = (rawMachineFeatures and (1L shl 10)) != 0L
    val supportsPowerMeasurement: Boolean get() = (rawMachineFeatures and (1L shl 14)) != 0L

    // Target Setting Features (bytes 4..7)
    val supportsResistanceTarget: Boolean get() = (rawTargetSettings and (1L shl 2)) != 0L
    val supportsPowerTarget: Boolean get() = (rawTargetSettings and (1L shl 3)) != 0L
    val supportsIndoorBikeSimulation: Boolean get() = (rawTargetSettings and (1L shl 13)) != 0L
    val supportsWheelCircumference: Boolean get() = (rawTargetSettings and (1L shl 14)) != 0L
    val supportsSpinDown: Boolean get() = (rawTargetSettings and (1L shl 15)) != 0L
}

data class FtmsInclinationRange(
    val minPercent: Double,
    val maxPercent: Double,
    val incrementPercent: Double
)

data class FtmsResistanceRange(
    val minLevel: Double,
    val maxLevel: Double,
    val increment: Double
)

data class FtmsPowerRange(
    val minWatts: Int,
    val maxWatts: Int,
    val incrementWatts: Int
)

sealed class FtmsMachineStatusEvent {
    data object Reset : FtmsMachineStatusEvent()
    data class StoppedOrPausedByUser(val controlCode: Int) : FtmsMachineStatusEvent()
    data object StoppedBySafetyKey : FtmsMachineStatusEvent()
    data object StartedOrResumedByUser : FtmsMachineStatusEvent()
    data class TargetSpeedChanged(val speedKMH: Double) : FtmsMachineStatusEvent()
    data class TargetInclinationChanged(val inclinationPercent: Double) : FtmsMachineStatusEvent()
    data class TargetResistanceLevelChanged(val level: Double) : FtmsMachineStatusEvent()
    data class TargetPowerChanged(val watts: Int) : FtmsMachineStatusEvent()
    data object IndoorBikeSimulationChanged : FtmsMachineStatusEvent()
    data class SpinDownStatus(val statusCode: Int) : FtmsMachineStatusEvent()
    data class WheelCircumferenceChanged(val circumferenceMM: Double) : FtmsMachineStatusEvent()
    data class Unknown(val opCode: Int) : FtmsMachineStatusEvent()
}

enum class HrBodySensorLocation(val code: Int, val displayName: String) {
    OTHER(0, "Other"),
    CHEST(1, "Chest"),
    WRIST(2, "Wrist"),
    FINGER(3, "Finger"),
    HAND(4, "Hand"),
    EAR_LOBE(5, "Ear Lobe"),
    FOOT(6, "Foot");

    companion object {
        fun fromCode(code: Int): HrBodySensorLocation? = entries.firstOrNull { it.code == code }
    }
}

data class HrmMeasurement(
    val bpm: Int,
    val sensorContactSupported: Boolean,
    val sensorContactDetected: Boolean,
    val energyExpendedKJ: Int? = null,
    val rrIntervalsMS: List<Double> = emptyList()
)

data class SimulatorHardwarePreset(
    val id: String,
    val name: String,
    val manufacturer: String,
    val model: String,
    val category: DeviceCategory,
    val protocolKind: DeviceProtocolKind,
    val supportsTilt: Boolean,
    val minGradePercent: Double,
    val maxGradePercent: Double,
    val supportsLeftRightBalance: Boolean,
    val supportsVirtualShifting: Boolean,
    val hasEmbeddedHR: Boolean,
    val supportsRoadFeel: Boolean = false,
    val supportsDownhillDrive: Boolean = false,
    val description: String
) {
    companion object {
        val presets: List<SimulatorHardwarePreset> = listOf(
            SimulatorHardwarePreset(
                id = "wahoo_kickr_bike_pro",
                name = "Wahoo KICKR BIKE PRO",
                manufacturer = "Wahoo",
                model = "KICKR BIKE PRO",
                category = DeviceCategory.smartBike,
                protocolKind = DeviceProtocolKind.ftms,
                supportsTilt = true,
                minGradePercent = -15.0,
                maxGradePercent = 20.0,
                supportsLeftRightBalance = false,
                supportsVirtualShifting = true,
                hasEmbeddedHR = false,
                supportsRoadFeel = false,
                supportsDownhillDrive = false,
                description = "Full FTMS smart bike with motorized tilt (-15% to +20%) and virtual shifting."
            ),
            SimulatorHardwarePreset(
                id = "garmin_tacx_neo_2t",
                name = "Garmin Tacx NEO 2T Smart",
                manufacturer = "Garmin Tacx",
                model = "NEO 2T Smart (T2875)",
                category = DeviceCategory.smartTrainer,
                protocolKind = DeviceProtocolKind.ftms,
                supportsTilt = false,
                minGradePercent = -5.0,
                maxGradePercent = 25.0,
                supportsLeftRightBalance = true,
                supportsVirtualShifting = true,
                hasEmbeddedHR = false,
                supportsRoadFeel = true,
                supportsDownhillDrive = true,
                description = "Direct-drive FTMS + ANT+ FE-C trainer with Road Feel vibration, Downhill Drive (-5% to +25%), capacitive L/R balance, and no spindown needed."
            ),
            SimulatorHardwarePreset(
                id = "tacx_neo_2t_assioma",
                name = "Garmin Tacx NEO 2T + Assioma DUO",
                manufacturer = "Garmin Tacx",
                model = "NEO 2T",
                category = DeviceCategory.smartTrainer,
                protocolKind = DeviceProtocolKind.ftms,
                supportsTilt = false,
                minGradePercent = -5.0,
                maxGradePercent = 25.0,
                supportsLeftRightBalance = true,
                supportsVirtualShifting = false,
                hasEmbeddedHR = false,
                supportsRoadFeel = true,
                supportsDownhillDrive = true,
                description = "Direct-drive FTMS trainer paired with dual-sided L/R balance power meter pedals."
            ),
            SimulatorHardwarePreset(
                id = "elite_justo_polar_sterzo",
                name = "Elite Justo + Polar H10 + Sterzo",
                manufacturer = "Elite",
                model = "Justo",
                category = DeviceCategory.smartTrainer,
                protocolKind = DeviceProtocolKind.ftms,
                supportsTilt = false,
                minGradePercent = -10.0,
                maxGradePercent = 24.0,
                supportsLeftRightBalance = false,
                supportsVirtualShifting = false,
                hasEmbeddedHR = true,
                supportsRoadFeel = false,
                supportsDownhillDrive = false,
                description = "High-accuracy direct-drive trainer with chest-strap HRV and steering plate."
            ),
            SimulatorHardwarePreset(
                id = "classic_fluid_virtual_power",
                name = "Generic Fluid Trainer + Wahoo RPM CSC",
                manufacturer = "Generic",
                model = "Fluid Trainer",
                category = DeviceCategory.classicTrainer,
                protocolKind = DeviceProtocolKind.csc,
                supportsTilt = false,
                minGradePercent = 0.0,
                maxGradePercent = 0.0,
                supportsLeftRightBalance = false,
                supportsVirtualShifting = false,
                hasEmbeddedHR = false,
                supportsRoadFeel = false,
                supportsDownhillDrive = false,
                description = "Classic fluid trainer using CSC wheel speed sensor and virtual power curve."
            ),
            SimulatorHardwarePreset(
                id = "concept2_bikeerg_tickr",
                name = "Concept2 BikeErg (PM5) + Wahoo TICKR",
                manufacturer = "Concept2",
                model = "BikeErg (PM5)",
                category = DeviceCategory.smartBike,
                protocolKind = DeviceProtocolKind.concept2PM5,
                supportsTilt = false,
                minGradePercent = 0.0,
                maxGradePercent = 0.0,
                supportsLeftRightBalance = false,
                supportsVirtualShifting = false,
                hasEmbeddedHR = true,
                supportsRoadFeel = false,
                supportsDownhillDrive = false,
                description = "Air-resistance indoor bike streaming PM5 pace/power telemetry and heart rate."
            ),
            SimulatorHardwarePreset(
                id = "stages_sb20_headwind_bridge",
                name = "Stages SB20 + HEADWIND + Edge Bridge",
                manufacturer = "Stages",
                model = "SB20",
                category = DeviceCategory.smartBike,
                protocolKind = DeviceProtocolKind.ftms,
                supportsTilt = false,
                minGradePercent = -10.0,
                maxGradePercent = 20.0,
                supportsLeftRightBalance = true,
                supportsVirtualShifting = true,
                hasEmbeddedHR = false,
                supportsRoadFeel = false,
                supportsDownhillDrive = false,
                description = "Smart bike with L/R balance, virtual shifting, smart fan, and bike computer bridge."
            )
        )
    }
}

sealed class BikeComputerBridgeState {
    data object Idle : BikeComputerBridgeState()
    data object PoweredOff : BikeComputerBridgeState()
    data object Unauthorized : BikeComputerBridgeState()
    data object Unsupported : BikeComputerBridgeState()
    data object Advertising : BikeComputerBridgeState()
    data object Streaming : BikeComputerBridgeState()
    data class Error(val message: String) : BikeComputerBridgeState()

    val label: String
        get() = when (this) {
            Idle -> "Off"
            PoweredOff -> "Bluetooth Off"
            Unauthorized -> "Unauthorized"
            Unsupported -> "Unsupported"
            Advertising -> "Advertising"
            Streaming -> "Streaming"
            is Error -> "Error: $message"
        }

    val isActive: Boolean
        get() = this is Advertising || this is Streaming
}

data class BikeComputerBridgeUiState(
    val isEnabled: Boolean = false,
    val broadcastName: String = "BayRide Sensor Bridge",
    val broadcastHeartRate: Boolean = true,
    val bridgeState: BikeComputerBridgeState = BikeComputerBridgeState.Idle,
    val subscriberCount: Int = 0,
    val packetsSent: Int = 0,
    val statusMessage: String = "Bridge off"
)
