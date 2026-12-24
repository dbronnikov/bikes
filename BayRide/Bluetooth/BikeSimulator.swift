import Foundation
import Combine

struct SimulatorHardwarePreset: Identifiable, Equatable, Sendable {
    let id: String
    let name: String
    let manufacturer: String
    let model: String
    let category: DeviceCategory
    let protocolKind: DeviceProtocolKind
    let supportsTilt: Bool
    let minGradePercent: Double
    let maxGradePercent: Double
    let supportsLeftRightBalance: Bool
    let supportsVirtualShifting: Bool
    let hasEmbeddedHR: Bool
    let supportsRoadFeel: Bool
    let supportsDownhillDrive: Bool
    let description: String

    init(
        id: String,
        name: String,
        manufacturer: String,
        model: String,
        category: DeviceCategory,
        protocolKind: DeviceProtocolKind,
        supportsTilt: Bool,
        minGradePercent: Double,
        maxGradePercent: Double,
        supportsLeftRightBalance: Bool,
        supportsVirtualShifting: Bool,
        hasEmbeddedHR: Bool,
        supportsRoadFeel: Bool = false,
        supportsDownhillDrive: Bool = false,
        description: String
    ) {
        self.id = id
        self.name = name
        self.manufacturer = manufacturer
        self.model = model
        self.category = category
        self.protocolKind = protocolKind
        self.supportsTilt = supportsTilt
        self.minGradePercent = minGradePercent
        self.maxGradePercent = maxGradePercent
        self.supportsLeftRightBalance = supportsLeftRightBalance
        self.supportsVirtualShifting = supportsVirtualShifting
        self.hasEmbeddedHR = hasEmbeddedHR
        self.supportsRoadFeel = supportsRoadFeel
        self.supportsDownhillDrive = supportsDownhillDrive
        self.description = description
    }

    static let presets: [SimulatorHardwarePreset] = [
        SimulatorHardwarePreset(
            id: "wahoo_kickr_bike_pro",
            name: "Wahoo KICKR BIKE PRO",
            manufacturer: "Wahoo",
            model: "KICKR BIKE PRO",
            category: .smartBike,
            protocolKind: .ftms,
            supportsTilt: true,
            minGradePercent: -15.0,
            maxGradePercent: 20.0,
            supportsLeftRightBalance: false,
            supportsVirtualShifting: true,
            hasEmbeddedHR: false,
            supportsRoadFeel: false,
            supportsDownhillDrive: false,
            description: "Full FTMS smart bike with motorized tilt (-15% to +20%) and virtual shifting."
        ),
        SimulatorHardwarePreset(
            id: "garmin_tacx_neo_2t",
            name: "Garmin Tacx NEO 2T Smart",
            manufacturer: "Garmin Tacx",
            model: "NEO 2T Smart (T2875)",
            category: .smartTrainer,
            protocolKind: .ftms,
            supportsTilt: false,
            minGradePercent: -5.0,
            maxGradePercent: 25.0,
            supportsLeftRightBalance: true,
            supportsVirtualShifting: true,
            hasEmbeddedHR: false,
            supportsRoadFeel: true,
            supportsDownhillDrive: true,
            description: "Direct-drive FTMS + ANT+ FE-C trainer with Road Feel vibration, Downhill Drive (-5% to +25%), capacitive L/R balance, and no spindown needed."
        ),
        SimulatorHardwarePreset(
            id: "tacx_neo_2t_assioma",
            name: "Garmin Tacx NEO 2T + Assioma DUO",
            manufacturer: "Garmin Tacx",
            model: "NEO 2T",
            category: .smartTrainer,
            protocolKind: .ftms,
            supportsTilt: false,
            minGradePercent: -5.0,
            maxGradePercent: 25.0,
            supportsLeftRightBalance: true,
            supportsVirtualShifting: false,
            hasEmbeddedHR: false,
            supportsRoadFeel: true,
            supportsDownhillDrive: true,
            description: "Direct-drive FTMS trainer paired with dual-sided L/R balance power meter pedals."
        ),
        SimulatorHardwarePreset(
            id: "elite_justo_polar_sterzo",
            name: "Elite Justo + Polar H10 + Sterzo",
            manufacturer: "Elite",
            model: "Justo",
            category: .smartTrainer,
            protocolKind: .ftms,
            supportsTilt: false,
            minGradePercent: -10.0,
            maxGradePercent: 24.0,
            supportsLeftRightBalance: false,
            supportsVirtualShifting: false,
            hasEmbeddedHR: true,
            supportsRoadFeel: false,
            supportsDownhillDrive: false,
            description: "High-accuracy direct-drive trainer with chest-strap HRV and steering plate."
        ),
        SimulatorHardwarePreset(
            id: "classic_fluid_virtual_power",
            name: "Generic Fluid Trainer + Wahoo RPM CSC",
            manufacturer: "Generic",
            model: "Fluid Trainer",
            category: .classicTrainer,
            protocolKind: .csc,
            supportsTilt: false,
            minGradePercent: 0.0,
            maxGradePercent: 0.0,
            supportsLeftRightBalance: false,
            supportsVirtualShifting: false,
            hasEmbeddedHR: false,
            supportsRoadFeel: false,
            supportsDownhillDrive: false,
            description: "Classic fluid trainer using CSC wheel speed sensor and virtual power curve."
        ),
        SimulatorHardwarePreset(
            id: "concept2_bikeerg_tickr",
            name: "Concept2 BikeErg (PM5) + Wahoo TICKR",
            manufacturer: "Concept2",
            model: "BikeErg (PM5)",
            category: .smartBike,
            protocolKind: .concept2PM5,
            supportsTilt: false,
            minGradePercent: 0.0,
            maxGradePercent: 0.0,
            supportsLeftRightBalance: false,
            supportsVirtualShifting: false,
            hasEmbeddedHR: true,
            supportsRoadFeel: false,
            supportsDownhillDrive: false,
            description: "Air-resistance indoor bike streaming PM5 pace/power telemetry and heart rate."
        ),
        SimulatorHardwarePreset(
            id: "stages_sb20_headwind_bridge",
            name: "Stages SB20 + HEADWIND + Edge Bridge",
            manufacturer: "Stages",
            model: "SB20",
            category: .smartBike,
            protocolKind: .ftms,
            supportsTilt: false,
            minGradePercent: -10.0,
            maxGradePercent: 20.0,
            supportsLeftRightBalance: true,
            supportsVirtualShifting: true,
            hasEmbeddedHR: false,
            supportsRoadFeel: false,
            supportsDownhillDrive: false,
            description: "Smart bike with L/R balance, virtual shifting, smart fan, and bike computer bridge."
        )
    ]
}

/// Built-in virtual cycling hardware simulator supporting 7 hardware presets
/// so routes, 3D camera, tilt graphics, L/R balance, virtual shifting, ERG workouts,
/// HealthKit, and Strava uploads can be tested anytime without physical hardware.
@MainActor
final class BikeSimulator: ObservableObject {
    static let presets: [SimulatorHardwarePreset] = SimulatorHardwarePreset.presets

    @Published var isEnabled: Bool = true
    @Published var activePresetId: String = "wahoo_kickr_bike_pro"
    @Published var targetSimulatedPowerWatts: Double = 210
    @Published var targetSimulatedCadenceRPM: Double = 86

    @Published private(set) var powerWatts: Int = 0
    @Published private(set) var cadenceRPM: Double = 0
    @Published private(set) var heartRateBPM: Int = 68
    @Published private(set) var commandedGradePercent: Double = 0
    @Published private(set) var commandedCrr: Double = SurfaceType.pavedSmooth.crr
    @Published private(set) var ergTargetWatts: Int?
    @Published private(set) var leftRightBalancePercent: Double?
    @Published private(set) var virtualGear: Int?
    @Published private(set) var hrvRMSSDms: Double?
    @Published private(set) var batteryPercent: Int = 92
    @Published private(set) var coreTempCelsius: Double?
    @Published private(set) var activeRoadSurfacePattern: TacxRoadSurfacePattern = .off

    var activePreset: SimulatorHardwarePreset {
        SimulatorHardwarePreset.presets.first(where: { $0.id == activePresetId })
            ?? SimulatorHardwarePreset.presets[0]
    }

    private var smoothedPower: Double = 0
    private var smoothedHR: Double = 68
    private var phase: Double = 0

    func resetForRide() {
        smoothedPower = targetSimulatedPowerWatts * 0.5
        smoothedHR = 82
        phase = 0
        let preset = activePreset
        leftRightBalancePercent = preset.supportsLeftRightBalance ? 50.0 : nil
        virtualGear = preset.supportsVirtualShifting ? 14 : nil
        hrvRMSSDms = 42.0
        coreTempCelsius = 37.2
        activeRoadSurfacePattern = .off
    }

    func applyRoadSurface(pattern: TacxRoadSurfacePattern, intensityPercent: Int) {
        activeRoadSurfacePattern = activePreset.supportsRoadFeel ? pattern : .off
    }

    func applySimulationParameters(gradePercent: Double, crr: Double) {
        let preset = activePreset
        commandedGradePercent = max(preset.minGradePercent, min(preset.maxGradePercent, gradePercent))
        commandedCrr = crr
        ergTargetWatts = nil
    }

    func applyERGTarget(watts: Int) {
        ergTargetWatts = max(0, min(2500, watts))
        commandedGradePercent = 0
    }

    func applyPreset(watts: Double, cadence: Double) {
        targetSimulatedPowerWatts = watts
        targetSimulatedCadenceRPM = cadence
    }

    func step(dt: Double, ftp: Int) {
        guard dt > 0 else { return }
        phase += dt

        let preset = activePreset
        let targetPower: Double
        if let erg = ergTargetWatts {
            targetPower = Double(erg)
        } else {
            targetPower = targetSimulatedPowerWatts
        }

        // Smooth power response with subtle ±3W pedal-stroke realism
        let powerAlpha = min(1.0, dt / 1.2)
        smoothedPower += (targetPower - smoothedPower) * powerAlpha
        let powerJitter = targetPower > 10 ? sin(phase * 3.1) * 2.5 + cos(phase * 7.3) * 1.2 : 0
        let outPower = max(0, Int((smoothedPower + powerJitter).rounded()))
        powerWatts = outPower

        // Cadence follows target (coasts to 0 when target power is 0)
        if targetPower <= 5 {
            cadenceRPM = 0
        } else {
            let cadenceJitter = sin(phase * 1.9) * 1.2
            cadenceRPM = max(30, min(140, targetSimulatedCadenceRPM + cadenceJitter))
        }

        // Physiological heart rate lag model (~15s time constant)
        let ftpSafe = max(100.0, Double(ftp))
        let intensity = min(1.25, Double(outPower) / ftpSafe)
        let targetHR = 62.0 + intensity * 108.0
        let hrAlpha = min(1.0, dt / 15.0)
        smoothedHR += (targetHR - smoothedHR) * hrAlpha
        heartRateBPM = max(48, min(205, Int(smoothedHR.rounded())))

        // HRV RMSSD inversely correlated with intensity
        let simulatedRMSSD = max(8.0, min(90.0, 56.0 - intensity * 36.0 + sin(phase * 0.4) * 2.0))
        hrvRMSSDms = simulatedRMSSD

        // Dual-sided L/R pedal balance when supported by preset
        if preset.supportsLeftRightBalance {
            leftRightBalancePercent = targetPower > 5 ? (50.0 + sin(phase * 0.5) * 1.1) : 50.0
        } else {
            leftRightBalancePercent = nil
        }

        // Virtual gear shifting model (1...24) when supported by preset
        if preset.supportsVirtualShifting {
            let gradeFactor = commandedGradePercent * 0.55
            let powerFactor = (Double(outPower) - ftpSafe * 0.65) / 45.0
            let gear = Int((14.0 - gradeFactor + powerFactor).rounded())
            virtualGear = max(1, min(24, gear))
        } else {
            virtualGear = nil
        }

        // Gentle core temperature rise with intensity
        coreTempCelsius = min(39.2, 37.1 + intensity * 1.25 + sin(phase * 0.08) * 0.05)
    }
}
