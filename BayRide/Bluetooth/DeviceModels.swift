import Foundation
import CoreBluetooth

enum SensorKind: String, Sendable {
    case smartBike
    case smartTrainer
    case powerMeter
    case speedCadence
    case heartRateMonitor
    case bikeComputer
    case accessory
}

enum DeviceCategory: String, Codable, CaseIterable, Identifiable, Sendable {
    case smartBike
    case smartTrainer
    case classicTrainer
    case powerMeter
    case speedCadence
    case heartRateMonitor
    case bikeComputer
    case accessory

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .smartBike: return "Smart Bikes"
        case .smartTrainer: return "Smart Trainers"
        case .classicTrainer: return "Classic Trainers"
        case .powerMeter: return "Power Meters"
        case .speedCadence: return "Speed & Cadence"
        case .heartRateMonitor: return "Heart Rate Monitors"
        case .bikeComputer: return "Bike Computers"
        case .accessory: return "Accessories"
        }
    }

    var shortName: String {
        switch self {
        case .smartBike: return "Smart Bike"
        case .smartTrainer: return "Trainer"
        case .classicTrainer: return "Classic"
        case .powerMeter: return "Power"
        case .speedCadence: return "Spd/Cad"
        case .heartRateMonitor: return "HRM"
        case .bikeComputer: return "Computer"
        case .accessory: return "Accessory"
        }
    }

    var iconName: String {
        switch self {
        case .smartBike: return "bicycle"
        case .smartTrainer: return "gearshape.2.fill"
        case .classicTrainer: return "circle.dotted.circle"
        case .powerMeter: return "bolt.fill"
        case .speedCadence: return "speedometer"
        case .heartRateMonitor: return "heart.fill"
        case .bikeComputer: return "display"
        case .accessory: return "slider.horizontal.3"
        }
    }
}

enum DeviceProtocolKind: String, Codable, CaseIterable, Identifiable, Sendable {
    case ftms
    case antFEC
    case wahooLegacy
    case cps
    case csc
    case hrm
    case concept2PM5
    case keiserBroadcast
    case headwind
    case sterzoSteering
    case zwiftController
    case coreTemp
    case bleBridgePeripheral
    case fitFileExchange
    case echelonBLE
    case electronicShifting
    case cyclingRadar
    case muscleOxygen
    case tirePressure

    var id: String { rawValue }

    var badgeLabel: String {
        switch self {
        case .ftms: return "FTMS"
        case .antFEC: return "ANT+ FE-C"
        case .wahooLegacy: return "WAHOO"
        case .cps: return "CPS"
        case .csc: return "CSC"
        case .hrm: return "HRM"
        case .concept2PM5: return "PM5"
        case .keiserBroadcast: return "KEISER"
        case .headwind: return "HEADWIND"
        case .sterzoSteering: return "STERZO"
        case .zwiftController: return "ZWIFT"
        case .coreTemp: return "CORE"
        case .bleBridgePeripheral: return "BRIDGE"
        case .fitFileExchange: return "FIT"
        case .echelonBLE: return "ECHELON"
        case .electronicShifting: return "SHIFT"
        case .cyclingRadar: return "RADAR"
        case .muscleOxygen: return "SmO2"
        case .tirePressure: return "TPMS"
        }
    }

    var displayName: String {
        switch self {
        case .ftms: return "Bluetooth FTMS (Fitness Machine)"
        case .antFEC: return "ANT+ FE-C over BLE (Tacx / Elite / Saris)"
        case .wahooLegacy: return "Wahoo Legacy Trainer Control"
        case .cps: return "Bluetooth Cycling Power (CPS)"
        case .csc: return "Bluetooth Speed & Cadence (CSC)"
        case .hrm: return "Bluetooth Heart Rate (HRM)"
        case .concept2PM5: return "Concept2 PM5 BLE"
        case .keiserBroadcast: return "Keiser M3i Broadcast"
        case .headwind: return "Wahoo Headwind Control"
        case .sterzoSteering: return "Elite Sterzo Steering"
        case .zwiftController: return "Zwift Controller Protocol"
        case .coreTemp: return "CORE Body Temperature"
        case .bleBridgePeripheral: return "BLE Bike Computer Bridge"
        case .fitFileExchange: return "FIT File Exchange"
        case .echelonBLE: return "Echelon Proprietary BLE"
        case .electronicShifting: return "Electronic Shifting (Di2 / AXS / EPS)"
        case .cyclingRadar: return "Cycling Rearview Radar (BLE)"
        case .muscleOxygen: return "Muscle Oxygen (Moxy / Train.Red)"
        case .tirePressure: return "Tire Pressure (TyreWiz / Zipp AXS)"
        }
    }
}

enum SensorSlot: String, Codable, CaseIterable, Identifiable, Sendable {
    case controllableTrainer
    case powerMeter
    case cadenceSensor
    case speedSensor
    case heartRateMonitor
    case bikeComputer
    case accessory

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .controllableTrainer: return "Controllable Trainer"
        case .powerMeter: return "Power Meter"
        case .cadenceSensor: return "Cadence Sensor"
        case .speedSensor: return "Speed Sensor"
        case .heartRateMonitor: return "Heart Rate Monitor"
        case .bikeComputer: return "Bike Computer"
        case .accessory: return "Accessory"
        }
    }

    var iconName: String {
        switch self {
        case .controllableTrainer: return "bicycle"
        case .powerMeter: return "bolt.fill"
        case .cadenceSensor: return "arrow.triangle.2.circlepath"
        case .speedSensor: return "speedometer"
        case .heartRateMonitor: return "heart.fill"
        case .bikeComputer: return "display"
        case .accessory: return "slider.horizontal.3"
        }
    }
}

enum HeadwindControlMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case off
    case manual
    case heartRate
    case speed

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .off: return "Off"
        case .manual: return "Manual"
        case .heartRate: return "Heart Rate"
        case .speed: return "Speed"
        }
    }
}

enum TacxRoadSurfacePattern: UInt8, Codable, CaseIterable, Identifiable, Sendable {
    case off = 0
    case concretePlates = 1
    case cattleGrid = 2
    case cobblestonesSoft = 3
    case cobblestonesHard = 4
    case brickRoad = 5
    case offRoad = 6
    case gravel = 7
    case ice = 8
    case woodenBoards = 9

    var id: UInt8 { rawValue }

    var displayName: String {
        switch self {
        case .off: return "Off"
        case .concretePlates: return "Concrete Plates"
        case .cattleGrid: return "Cattle Grid"
        case .cobblestonesSoft: return "Soft Cobbles"
        case .cobblestonesHard: return "Hard Cobbles"
        case .brickRoad: return "Brick Road"
        case .offRoad: return "Off-Road"
        case .gravel: return "Gravel"
        case .ice: return "Ice"
        case .woodenBoards: return "Wooden Boards"
        }
    }

    var shortName: String {
        switch self {
        case .off: return "Off"
        case .concretePlates: return "Concrete"
        case .cattleGrid: return "Grid"
        case .cobblestonesSoft: return "Cobbles"
        case .cobblestonesHard: return "Cobbles+"
        case .brickRoad: return "Brick"
        case .offRoad: return "Off-Road"
        case .gravel: return "Gravel"
        case .ice: return "Ice"
        case .woodenBoards: return "Boards"
        }
    }

    static func from(surfaceType: SurfaceType) -> TacxRoadSurfacePattern {
        switch surfaceType {
        case .pavedSmooth: return .off
        case .pavedRough: return .concretePlates
        case .gravel: return .gravel
        case .dirt: return .offRoad
        }
    }
}

struct DeviceCapabilities: Codable, Equatable, Sendable {
    var supportsPower: Bool
    var supportsCadence: Bool
    var supportsSpeed: Bool
    var supportsHeartRate: Bool
    var supportsERG: Bool
    var supportsSIM: Bool
    var supportsTilt: Bool
    var supportsResistanceLevel: Bool
    var supportsLeftRightBalance: Bool
    var supportsHRV: Bool
    var supportsCalibration: Bool
    var supportsFanControl: Bool
    var supportsSteering: Bool
    var supportsVirtualShifting: Bool
    var supportsTemperature: Bool
    var supportsBattery: Bool
    var supportsBridgeBroadcast: Bool
    var minGradePercent: Double
    var maxGradePercent: Double
    var maxPowerWatts: Int
    var supportsRoadFeel: Bool
    var supportsDownhillDrive: Bool
    var supportsRadar: Bool
    var supportsMuscleOxygen: Bool
    var supportsElectronicShifting: Bool
    var supportsTirePressure: Bool

    init(
        supportsPower: Bool = false,
        supportsCadence: Bool = false,
        supportsSpeed: Bool = false,
        supportsHeartRate: Bool = false,
        supportsERG: Bool = false,
        supportsSIM: Bool = false,
        supportsTilt: Bool = false,
        supportsResistanceLevel: Bool = false,
        supportsLeftRightBalance: Bool = false,
        supportsHRV: Bool = false,
        supportsCalibration: Bool = false,
        supportsFanControl: Bool = false,
        supportsSteering: Bool = false,
        supportsVirtualShifting: Bool = false,
        supportsTemperature: Bool = false,
        supportsBattery: Bool = false,
        supportsBridgeBroadcast: Bool = false,
        minGradePercent: Double = -15.0,
        maxGradePercent: Double = 20.0,
        maxPowerWatts: Int = 2200,
        supportsRoadFeel: Bool = false,
        supportsDownhillDrive: Bool = false,
        supportsRadar: Bool = false,
        supportsMuscleOxygen: Bool = false,
        supportsElectronicShifting: Bool = false,
        supportsTirePressure: Bool = false
    ) {
        self.supportsPower = supportsPower
        self.supportsCadence = supportsCadence
        self.supportsSpeed = supportsSpeed
        self.supportsHeartRate = supportsHeartRate
        self.supportsERG = supportsERG
        self.supportsSIM = supportsSIM
        self.supportsTilt = supportsTilt
        self.supportsResistanceLevel = supportsResistanceLevel
        self.supportsLeftRightBalance = supportsLeftRightBalance
        self.supportsHRV = supportsHRV
        self.supportsCalibration = supportsCalibration
        self.supportsFanControl = supportsFanControl
        self.supportsSteering = supportsSteering
        self.supportsVirtualShifting = supportsVirtualShifting
        self.supportsTemperature = supportsTemperature
        self.supportsBattery = supportsBattery
        self.supportsBridgeBroadcast = supportsBridgeBroadcast
        self.minGradePercent = minGradePercent
        self.maxGradePercent = maxGradePercent
        self.maxPowerWatts = maxPowerWatts
        self.supportsRoadFeel = supportsRoadFeel
        self.supportsDownhillDrive = supportsDownhillDrive
        self.supportsRadar = supportsRadar
        self.supportsMuscleOxygen = supportsMuscleOxygen
        self.supportsElectronicShifting = supportsElectronicShifting
        self.supportsTirePressure = supportsTirePressure
    }
}

struct DeviceProfile: Identifiable, Codable, Equatable, Sendable {
    let id: String
    let brand: String
    let modelName: String
    let category: DeviceCategory
    let supportedProtocols: [DeviceProtocolKind]
    let capabilities: DeviceCapabilities
    let fitManufacturerID: UInt16
    let fitProductID: UInt16?
    let nameMatchPatterns: [String]
    let pairingNotes: String

    var displayName: String { "\(brand) \(modelName)" }
}

struct ConnectedDeviceInfo: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var name: String
    var category: DeviceCategory
    var slot: SensorSlot
    var protocolUsed: DeviceProtocolKind
    var brand: String?
    var model: String?
    var firmwareVersion: String?
    var hardwareVersion: String?
    var serialNumber: String?
    var batteryPercent: Int?
    var rssi: Int
    var capabilities: DeviceCapabilities
    var fitManufacturerID: UInt16?
    var lastUpdated: Date
}

struct RecordedDeviceMetadata: Codable, Equatable, Sendable, Identifiable {
    let id: String
    let name: String
    let category: DeviceCategory
    let protocolUsed: DeviceProtocolKind
    let manufacturer: String?
    let model: String?
    let firmwareVersion: String?
    let batteryPercent: Int?
    let fitManufacturerID: UInt16?
}

struct DiscoveredSensor: Identifiable, Equatable, Sendable {
    let id: UUID
    let name: String
    let kind: SensorKind
    var rssi: Int
    var category: DeviceCategory
    var matchedProfileId: String?
    var brand: String?
    var advertisedProtocols: [DeviceProtocolKind]
    var isPassiveBroadcast: Bool
    var suggestedSlots: [SensorSlot]

    init(
        id: UUID,
        name: String,
        kind: SensorKind,
        rssi: Int,
        category: DeviceCategory = .smartBike,
        matchedProfileId: String? = nil,
        brand: String? = nil,
        advertisedProtocols: [DeviceProtocolKind] = [],
        isPassiveBroadcast: Bool = false,
        suggestedSlots: [SensorSlot] = [.controllableTrainer]
    ) {
        self.id = id
        self.name = name
        self.kind = kind
        self.rssi = rssi
        self.category = category
        self.matchedProfileId = matchedProfileId
        self.brand = brand
        self.advertisedProtocols = advertisedProtocols
        self.isPassiveBroadcast = isPassiveBroadcast
        self.suggestedSlots = suggestedSlots
    }
}

enum SensorConnectionState: Equatable, Sendable {
    case disconnected
    case connecting
    case discoveringServices
    case ready
    case failed(String)

    var label: String {
        switch self {
        case .disconnected: return "Disconnected"
        case .connecting: return "Connecting…"
        case .discoveringServices: return "Configuring…"
        case .ready: return "Connected"
        case .failed(let msg): return "Error: \(msg)"
        }
    }

    var isConnected: Bool {
        if case .ready = self { return true }
        return false
    }
}

struct WheelCircumferencePreset: Identifiable, Equatable, Sendable {
    let id: String
    let label: String
    let millimeters: Int

    static let presets: [WheelCircumferencePreset] = [
        WheelCircumferencePreset(id: "700x23c", label: "700x23c", millimeters: 2096),
        WheelCircumferencePreset(id: "700x25c", label: "700x25c", millimeters: 2105),
        WheelCircumferencePreset(id: "700x28c", label: "700x28c", millimeters: 2136),
        WheelCircumferencePreset(id: "700x32c", label: "700x32c", millimeters: 2155),
        WheelCircumferencePreset(id: "650bx42", label: "650b x 42", millimeters: 2120),
        WheelCircumferencePreset(id: "29_mtb", label: "29\" MTB", millimeters: 2288),
        WheelCircumferencePreset(id: "27_5_mtb", label: "27.5\" MTB", millimeters: 2180),
    ]
}
