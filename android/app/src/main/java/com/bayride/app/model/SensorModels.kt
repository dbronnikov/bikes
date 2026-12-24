package com.bayride.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class SensorKind {
    @SerialName("smartBike")
    SMART_BIKE,

    @SerialName("smartTrainer")
    SMART_TRAINER,

    @SerialName("powerMeter")
    POWER_METER,

    @SerialName("speedCadence")
    SPEED_CADENCE,

    @SerialName("heartRateMonitor")
    HEART_RATE_MONITOR,

    @SerialName("bikeComputer")
    BIKE_COMPUTER,

    @SerialName("accessory")
    ACCESSORY
}

@Serializable
enum class DeviceCategory(
    val displayName: String,
    val shortName: String
) {
    @SerialName("smartBike")
    smartBike("Smart Bikes", "Smart Bike"),

    @SerialName("smartTrainer")
    smartTrainer("Smart Trainers", "Trainer"),

    @SerialName("classicTrainer")
    classicTrainer("Classic Trainers", "Classic"),

    @SerialName("powerMeter")
    powerMeter("Power Meters", "Power"),

    @SerialName("speedCadence")
    speedCadence("Speed & Cadence", "Spd/Cad"),

    @SerialName("heartRateMonitor")
    heartRateMonitor("Heart Rate Monitors", "HRM"),

    @SerialName("bikeComputer")
    bikeComputer("Bike Computers", "Computer"),

    @SerialName("accessory")
    accessory("Accessories", "Accessory")
}

@Serializable
enum class DeviceProtocolKind(
    val badgeLabel: String,
    val displayName: String
) {
    @SerialName("ftms")
    ftms("FTMS", "Bluetooth FTMS (Fitness Machine)"),

    @SerialName("antFEC")
    antFEC("ANT+ FE-C", "ANT+ FE-C over BLE (Tacx / Elite / Saris)"),

    @SerialName("wahooLegacy")
    wahooLegacy("WAHOO", "Wahoo Legacy Trainer Control"),

    @SerialName("cps")
    cps("CPS", "Bluetooth Cycling Power (CPS)"),

    @SerialName("csc")
    csc("CSC", "Bluetooth Speed & Cadence (CSC)"),

    @SerialName("hrm")
    hrm("HRM", "Bluetooth Heart Rate (HRM)"),

    @SerialName("concept2PM5")
    concept2PM5("PM5", "Concept2 PM5 BLE"),

    @SerialName("keiserBroadcast")
    keiserBroadcast("KEISER", "Keiser M3i Broadcast"),

    @SerialName("headwind")
    headwind("HEADWIND", "Wahoo Headwind Control"),

    @SerialName("sterzoSteering")
    sterzoSteering("STERZO", "Elite Sterzo Steering"),

    @SerialName("zwiftController")
    zwiftController("ZWIFT", "Zwift Controller Protocol"),

    @SerialName("coreTemp")
    coreTemp("CORE", "CORE Body Temperature"),

    @SerialName("bleBridgePeripheral")
    bleBridgePeripheral("BRIDGE", "BLE Bike Computer Bridge"),

    @SerialName("fitFileExchange")
    fitFileExchange("FIT", "FIT File Exchange"),

    @SerialName("echelonBLE")
    echelonBLE("ECHELON", "Echelon Proprietary BLE"),

    @SerialName("electronicShifting")
    electronicShifting("SHIFT", "Electronic Shifting (Di2 / AXS / EPS)"),

    @SerialName("cyclingRadar")
    cyclingRadar("RADAR", "Cycling Rearview Radar (BLE)"),

    @SerialName("muscleOxygen")
    muscleOxygen("SmO2", "Muscle Oxygen (Moxy / Train.Red)"),

    @SerialName("tirePressure")
    tirePressure("TPMS", "Tire Pressure (TyreWiz / Zipp AXS)")
}

@Serializable
enum class SensorSlot(val displayName: String) {
    @SerialName("controllableTrainer")
    controllableTrainer("Controllable Trainer"),

    @SerialName("powerMeter")
    powerMeter("Power Meter"),

    @SerialName("cadenceSensor")
    cadenceSensor("Cadence Sensor"),

    @SerialName("speedSensor")
    speedSensor("Speed Sensor"),

    @SerialName("heartRateMonitor")
    heartRateMonitor("Heart Rate Monitor"),

    @SerialName("bikeComputer")
    bikeComputer("Bike Computer"),

    @SerialName("accessory")
    accessory("Accessory")
}

@Serializable
enum class HeadwindControlMode(val displayName: String) {
    @SerialName("off")
    off("Off"),

    @SerialName("manual")
    manual("Manual"),

    @SerialName("heartRate")
    heartRate("Heart Rate"),

    @SerialName("speed")
    speed("Speed")
}

@Serializable
enum class TacxRoadSurfacePattern(
    val code: Int,
    val displayName: String,
    val shortName: String
) {
    @SerialName("off")
    off(0, "Off", "Off"),

    @SerialName("concretePlates")
    concretePlates(1, "Concrete Plates", "Concrete"),

    @SerialName("cattleGrid")
    cattleGrid(2, "Cattle Grid", "Grid"),

    @SerialName("cobblestonesSoft")
    cobblestonesSoft(3, "Soft Cobbles", "Cobbles"),

    @SerialName("cobblestonesHard")
    cobblestonesHard(4, "Hard Cobbles", "Cobbles+"),

    @SerialName("brickRoad")
    brickRoad(5, "Brick Road", "Brick"),

    @SerialName("offRoad")
    offRoad(6, "Off-Road", "Off-Road"),

    @SerialName("gravel")
    gravel(7, "Gravel", "Gravel"),

    @SerialName("ice")
    ice(8, "Ice", "Ice"),

    @SerialName("woodenBoards")
    woodenBoards(9, "Wooden Boards", "Boards");

    companion object {
        fun fromCode(code: Int): TacxRoadSurfacePattern? = entries.firstOrNull { it.code == code }

        fun from(surfaceType: SurfaceType): TacxRoadSurfacePattern = when (surfaceType) {
            SurfaceType.pavedSmooth -> off
            SurfaceType.pavedRough -> concretePlates
            SurfaceType.gravel -> gravel
            SurfaceType.dirt -> offRoad
        }
    }
}

@Serializable
data class DeviceCapabilities(
    val supportsPower: Boolean = false,
    val supportsCadence: Boolean = false,
    val supportsSpeed: Boolean = false,
    val supportsHeartRate: Boolean = false,
    val supportsERG: Boolean = false,
    val supportsSIM: Boolean = false,
    val supportsTilt: Boolean = false,
    val supportsResistanceLevel: Boolean = false,
    val supportsLeftRightBalance: Boolean = false,
    val supportsHRV: Boolean = false,
    val supportsCalibration: Boolean = false,
    val supportsFanControl: Boolean = false,
    val supportsSteering: Boolean = false,
    val supportsVirtualShifting: Boolean = false,
    val supportsTemperature: Boolean = false,
    val supportsBattery: Boolean = false,
    val supportsBridgeBroadcast: Boolean = false,
    val minGradePercent: Double = -15.0,
    val maxGradePercent: Double = 20.0,
    val maxPowerWatts: Int = 2200,
    val supportsRoadFeel: Boolean = false,
    val supportsDownhillDrive: Boolean = false,
    val supportsRadar: Boolean = false,
    val supportsMuscleOxygen: Boolean = false,
    val supportsElectronicShifting: Boolean = false,
    val supportsTirePressure: Boolean = false
)

@Serializable
data class DeviceProfile(
    val id: String,
    val brand: String,
    val modelName: String,
    val category: DeviceCategory,
    val supportedProtocols: List<DeviceProtocolKind>,
    val capabilities: DeviceCapabilities,
    val fitManufacturerID: Int,
    val fitProductID: Int? = null,
    val nameMatchPatterns: List<String>,
    val pairingNotes: String
) {
    val displayName: String
        get() = "$brand $modelName"
}

@Serializable
data class ConnectedDeviceInfo(
    val id: String,
    val name: String,
    val category: DeviceCategory,
    val slot: SensorSlot,
    val protocolUsed: DeviceProtocolKind,
    val brand: String? = null,
    val model: String? = null,
    val firmwareVersion: String? = null,
    val hardwareVersion: String? = null,
    val serialNumber: String? = null,
    val batteryPercent: Int? = null,
    val rssi: Int = -60,
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val fitManufacturerID: Int? = null,
    val lastUpdatedEpochMillis: Long = System.currentTimeMillis()
)

@Serializable
data class RecordedDeviceMetadata(
    val id: String,
    val name: String,
    val category: DeviceCategory,
    val protocolUsed: DeviceProtocolKind,
    val manufacturer: String? = null,
    val model: String? = null,
    val firmwareVersion: String? = null,
    val batteryPercent: Int? = null,
    val fitManufacturerID: Int? = null
)

@Serializable
data class WheelCircumferencePreset(
    val id: String,
    val label: String,
    val millimeters: Int
) {
    companion object {
        val presets: List<WheelCircumferencePreset> = listOf(
            WheelCircumferencePreset(id = "700x23c", label = "700x23c", millimeters = 2096),
            WheelCircumferencePreset(id = "700x25c", label = "700x25c", millimeters = 2105),
            WheelCircumferencePreset(id = "700x28c", label = "700x28c", millimeters = 2136),
            WheelCircumferencePreset(id = "700x32c", label = "700x32c", millimeters = 2155),
            WheelCircumferencePreset(id = "650bx42", label = "650b x 42", millimeters = 2120),
            WheelCircumferencePreset(id = "29_mtb", label = "29\" MTB", millimeters = 2288),
            WheelCircumferencePreset(id = "27_5_mtb", label = "27.5\" MTB", millimeters = 2180)
        )
    }
}

data class DiscoveredSensor(
    val id: String,
    val name: String,
    val kind: SensorKind,
    val rssi: Int,
    val category: DeviceCategory = DeviceCategory.smartBike,
    val matchedProfileId: String? = null,
    val brand: String? = null,
    val advertisedProtocols: List<DeviceProtocolKind> = emptyList(),
    val isPassiveBroadcast: Boolean = false,
    val suggestedSlots: List<SensorSlot> = listOf(SensorSlot.controllableTrainer)
)

sealed class SensorConnectionState {
    data object Disconnected : SensorConnectionState()
    data object Connecting : SensorConnectionState()
    data object DiscoveringServices : SensorConnectionState()
    data object Ready : SensorConnectionState()
    data class Failed(val message: String) : SensorConnectionState()

    val label: String
        get() = when (this) {
            Disconnected -> "Disconnected"
            Connecting -> "Connecting…"
            DiscoveringServices -> "Configuring…"
            Ready -> "Connected"
            is Failed -> "Error: $message"
        }

    val isConnected: Boolean
        get() = this is Ready
}

enum class BluetoothAvailability {
    PoweredOn,
    PoweredOff,
    Unauthorized,
    Unsupported,
    Unknown
}

data class FtmsIndoorBikeData(
    val instantaneousSpeedKMH: Double? = null,
    val averageSpeedKMH: Double? = null,
    val instantaneousCadenceRPM: Double? = null,
    val averageCadenceRPM: Double? = null,
    val totalDistanceMeters: Int? = null,
    val resistanceLevel: Int? = null,
    val instantaneousPowerWatts: Int? = null,
    val averagePowerWatts: Int? = null,
    val heartRateBPM: Int? = null,
    val elapsedTimeSeconds: Int? = null,
    val remainingTimeSeconds: Int? = null
)

data class FtmsControlResponse(
    val requestOpCode: Int,
    val resultCode: Int
) {
    val isSuccess: Boolean
        get() = resultCode == 0x01

    val resultDescription: String
        get() = when (resultCode) {
            0x01 -> "Success"
            0x02 -> "Op code not supported"
            0x03 -> "Invalid parameter"
            0x04 -> "Operation failed"
            0x05 -> "Control not permitted"
            else -> String.format(java.util.Locale.US, "Status 0x%02X", resultCode)
        }
}

data class CpsMeasurement(
    val instantaneousPowerWatts: Int,
    val cumulativeCrankRevolutions: Int? = null,
    val lastCrankEventTime: Int? = null,
    val pedalPowerBalancePercent: Double? = null,
    val pedalPowerBalanceIsRightReference: Boolean? = null,
    val accumulatedTorqueNm: Double? = null,
    val cumulativeWheelRevolutions: Long? = null,
    val lastWheelEventTime: Int? = null
)
