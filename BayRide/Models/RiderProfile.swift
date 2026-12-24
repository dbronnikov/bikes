import Foundation

enum UnitSystem: String, Codable, CaseIterable, Identifiable, Sendable {
    case imperial
    case metric

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .imperial: return "Imperial (mi, ft, mph)"
        case .metric: return "Metric (km, m, km/h)"
        }
    }
}

struct RiderProfile: Codable, Equatable, Sendable {
    var riderWeightKg: Double = 75.0
    var bikeWeightKg: Double = 8.5
    var ftpWatts: Int = 250
    var maxHeartRate: Int = 185
    var trainerDifficulty: Double = 1.0
    var downhillGradeScale: Double = 0.5
    var unitSystem: UnitSystem = .imperial
    var autoSaveHealthKit: Bool = true
    var attachVirtualRouteToHealthKit: Bool = true
    var autoUploadStrava: Bool = false
    var stravaSportType: String = "VirtualRide"
    var powerSmoothing3s: Bool = true
    var cda: Double = 0.32
    var wheelCircumferenceMM: Int = 2105
    var classicTrainerCurveId: String = "generic_fluid"
    var preferPowerMeterSource: Bool = true
    var enableBikeComputerBridge: Bool = false
    var headwindMode: HeadwindControlMode = .heartRate
    var simulatorPresetId: String = "wahoo_kickr_bike_pro"
    var preferredCockpitMode: CockpitViewMode = .world3D
    var preferredWorldCamera: WorldCameraMode = .roadPOV
    var preferredWorldAtmosphere: WorldAtmosphere? = nil
    var showVirtualPacer: Bool = true
    var showCockpitPiP: Bool = true
    var roadFeelEnabled: Bool = true
    var roadFeelIntensity: Double = 0.75

    init(
        riderWeightKg: Double = 75.0,
        bikeWeightKg: Double = 8.5,
        ftpWatts: Int = 250,
        maxHeartRate: Int = 185,
        trainerDifficulty: Double = 1.0,
        downhillGradeScale: Double = 0.5,
        unitSystem: UnitSystem = .imperial,
        autoSaveHealthKit: Bool = true,
        attachVirtualRouteToHealthKit: Bool = true,
        autoUploadStrava: Bool = false,
        stravaSportType: String = "VirtualRide",
        powerSmoothing3s: Bool = true,
        cda: Double = 0.32,
        wheelCircumferenceMM: Int = 2105,
        classicTrainerCurveId: String = "generic_fluid",
        preferPowerMeterSource: Bool = true,
        enableBikeComputerBridge: Bool = false,
        headwindMode: HeadwindControlMode = .heartRate,
        simulatorPresetId: String = "wahoo_kickr_bike_pro",
        preferredCockpitMode: CockpitViewMode = .world3D,
        preferredWorldCamera: WorldCameraMode = .roadPOV,
        preferredWorldAtmosphere: WorldAtmosphere? = nil,
        showVirtualPacer: Bool = true,
        showCockpitPiP: Bool = true,
        roadFeelEnabled: Bool = true,
        roadFeelIntensity: Double = 0.75
    ) {
        self.riderWeightKg = riderWeightKg
        self.bikeWeightKg = bikeWeightKg
        self.ftpWatts = ftpWatts
        self.maxHeartRate = maxHeartRate
        self.trainerDifficulty = trainerDifficulty
        self.downhillGradeScale = downhillGradeScale
        self.unitSystem = unitSystem
        self.autoSaveHealthKit = autoSaveHealthKit
        self.attachVirtualRouteToHealthKit = attachVirtualRouteToHealthKit
        self.autoUploadStrava = autoUploadStrava
        self.stravaSportType = stravaSportType
        self.powerSmoothing3s = powerSmoothing3s
        self.cda = cda
        self.wheelCircumferenceMM = wheelCircumferenceMM
        self.classicTrainerCurveId = classicTrainerCurveId
        self.preferPowerMeterSource = preferPowerMeterSource
        self.enableBikeComputerBridge = enableBikeComputerBridge
        self.headwindMode = headwindMode
        self.simulatorPresetId = simulatorPresetId
        self.preferredCockpitMode = preferredCockpitMode
        self.preferredWorldCamera = preferredWorldCamera
        self.preferredWorldAtmosphere = preferredWorldAtmosphere
        self.showVirtualPacer = showVirtualPacer
        self.showCockpitPiP = showCockpitPiP
        self.roadFeelEnabled = roadFeelEnabled
        self.roadFeelIntensity = roadFeelIntensity
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        riderWeightKg = try container.decodeIfPresent(Double.self, forKey: .riderWeightKg) ?? 75.0
        bikeWeightKg = try container.decodeIfPresent(Double.self, forKey: .bikeWeightKg) ?? 8.5
        ftpWatts = try container.decodeIfPresent(Int.self, forKey: .ftpWatts) ?? 250
        maxHeartRate = try container.decodeIfPresent(Int.self, forKey: .maxHeartRate) ?? 185
        trainerDifficulty = try container.decodeIfPresent(Double.self, forKey: .trainerDifficulty) ?? 1.0
        downhillGradeScale = try container.decodeIfPresent(Double.self, forKey: .downhillGradeScale) ?? 0.5
        unitSystem = try container.decodeIfPresent(UnitSystem.self, forKey: .unitSystem) ?? .imperial
        autoSaveHealthKit = try container.decodeIfPresent(Bool.self, forKey: .autoSaveHealthKit) ?? true
        attachVirtualRouteToHealthKit = try container.decodeIfPresent(Bool.self, forKey: .attachVirtualRouteToHealthKit) ?? true
        autoUploadStrava = try container.decodeIfPresent(Bool.self, forKey: .autoUploadStrava) ?? false
        stravaSportType = try container.decodeIfPresent(String.self, forKey: .stravaSportType) ?? "VirtualRide"
        powerSmoothing3s = try container.decodeIfPresent(Bool.self, forKey: .powerSmoothing3s) ?? true
        cda = try container.decodeIfPresent(Double.self, forKey: .cda) ?? 0.32
        wheelCircumferenceMM = try container.decodeIfPresent(Int.self, forKey: .wheelCircumferenceMM) ?? 2105
        classicTrainerCurveId = try container.decodeIfPresent(String.self, forKey: .classicTrainerCurveId) ?? "generic_fluid"
        preferPowerMeterSource = try container.decodeIfPresent(Bool.self, forKey: .preferPowerMeterSource) ?? true
        enableBikeComputerBridge = try container.decodeIfPresent(Bool.self, forKey: .enableBikeComputerBridge) ?? false
        headwindMode = try container.decodeIfPresent(HeadwindControlMode.self, forKey: .headwindMode) ?? .heartRate
        simulatorPresetId = try container.decodeIfPresent(String.self, forKey: .simulatorPresetId) ?? "wahoo_kickr_bike_pro"
        preferredCockpitMode = try container.decodeIfPresent(CockpitViewMode.self, forKey: .preferredCockpitMode) ?? .world3D
        preferredWorldCamera = try container.decodeIfPresent(WorldCameraMode.self, forKey: .preferredWorldCamera) ?? .roadPOV
        preferredWorldAtmosphere = try container.decodeIfPresent(WorldAtmosphere.self, forKey: .preferredWorldAtmosphere)
        showVirtualPacer = try container.decodeIfPresent(Bool.self, forKey: .showVirtualPacer) ?? true
        showCockpitPiP = try container.decodeIfPresent(Bool.self, forKey: .showCockpitPiP) ?? true
        roadFeelEnabled = try container.decodeIfPresent(Bool.self, forKey: .roadFeelEnabled) ?? true
        roadFeelIntensity = try container.decodeIfPresent(Double.self, forKey: .roadFeelIntensity) ?? 0.75
    }

    var totalMassKg: Double {
        max(35.0, riderWeightKg + bikeWeightKg)
    }

    var speedUnitLabel: String {
        unitSystem == .imperial ? "mph" : "km/h"
    }

    var distanceUnitLabel: String {
        unitSystem == .imperial ? "mi" : "km"
    }

    var elevationUnitLabel: String {
        unitSystem == .imperial ? "ft" : "m"
    }

    func speedValue(fromMPS mps: Double) -> Double {
        unitSystem == .imperial ? mps * 2.236936 : mps * 3.6
    }

    func formatSpeed(_ mps: Double, includeUnit: Bool = false) -> String {
        let val = speedValue(fromMPS: max(0, mps))
        return includeUnit ? String(format: "%.1f %@", val, speedUnitLabel) : String(format: "%.1f", val)
    }

    func formatDistance(_ meters: Double, includeUnit: Bool = true, decimals: Int = 2) -> String {
        let val = unitSystem == .imperial ? meters / 1609.344 : meters / 1000.0
        let formatted = String(format: "%.\(decimals)f", max(0, val))
        return includeUnit ? "\(formatted) \(distanceUnitLabel)" : formatted
    }

    func formatElevation(_ meters: Double, includeUnit: Bool = true) -> String {
        let val = unitSystem == .imperial ? meters * 3.28084 : meters
        let rounded = Int(val.rounded())
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        let num = formatter.string(from: NSNumber(value: rounded)) ?? "\(rounded)"
        return includeUnit ? "\(num) \(elevationUnitLabel)" : num
    }

    func formatWeightKg(_ kg: Double) -> String {
        if unitSystem == .imperial {
            return String(format: "%.1f lb", kg * 2.20462)
        }
        return String(format: "%.1f kg", kg)
    }

    func formatWkg(watts: Double) -> String {
        guard riderWeightKg > 0 else { return "0.0" }
        return String(format: "%.2f", watts / riderWeightKg)
    }
}
