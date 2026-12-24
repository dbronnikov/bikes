import Foundation
import SwiftUI

enum PowerZone: Int, CaseIterable, Codable, Sendable {
    case recovery = 1
    case endurance = 2
    case tempo = 3
    case threshold = 4
    case vo2Max = 5
    case anaerobic = 6

    static func zone(forFTPFraction fraction: Double) -> PowerZone {
        switch fraction {
        case ..<0.56: return .recovery
        case 0.56..<0.76: return .endurance
        case 0.76..<0.91: return .tempo
        case 0.91..<1.06: return .threshold
        case 1.06..<1.21: return .vo2Max
        default: return .anaerobic
        }
    }

    static func zone(watts: Int, ftp: Int) -> PowerZone {
        guard ftp > 0 else { return .endurance }
        return zone(forFTPFraction: Double(watts) / Double(ftp))
    }

    var shortName: String {
        "Z\(rawValue)"
    }

    var label: String {
        switch self {
        case .recovery: return "Recovery"
        case .endurance: return "Endurance"
        case .tempo: return "Tempo"
        case .threshold: return "Threshold"
        case .vo2Max: return "VO2 Max"
        case .anaerobic: return "Anaerobic"
        }
    }

    var color: Color {
        switch self {
        case .recovery: return Color(red: 0.58, green: 0.64, blue: 0.72)
        case .endurance: return Color(red: 0.16, green: 0.68, blue: 1.00)
        case .tempo: return Color(red: 0.18, green: 0.85, blue: 0.52)
        case .threshold: return Color(red: 1.00, green: 0.78, blue: 0.16)
        case .vo2Max: return Color(red: 1.00, green: 0.42, blue: 0.14)
        case .anaerobic: return Color(red: 0.98, green: 0.22, blue: 0.36)
        }
    }
}

struct WorkoutStep: Identifiable, Codable, Sendable, Equatable {
    let id: UUID
    let name: String
    let durationSeconds: Int
    let startFTPPercent: Double
    let endFTPPercent: Double
    let cadenceTargetRPM: Int?

    init(
        id: UUID = UUID(),
        name: String,
        durationSeconds: Int,
        startFTPPercent: Double,
        endFTPPercent: Double? = nil,
        cadenceTargetRPM: Int? = nil
    ) {
        self.id = id
        self.name = name
        self.durationSeconds = durationSeconds
        self.startFTPPercent = startFTPPercent
        self.endFTPPercent = endFTPPercent ?? startFTPPercent
        self.cadenceTargetRPM = cadenceTargetRPM
    }

    var isRamp: Bool {
        abs(endFTPPercent - startFTPPercent) > 0.005
    }

    var midpointFTPPercent: Double {
        (startFTPPercent + endFTPPercent) / 2.0
    }

    var zone: PowerZone {
        PowerZone.zone(forFTPFraction: midpointFTPPercent)
    }
}

struct StructuredWorkout: Identifiable, Codable, Sendable, Equatable {
    let id: String
    let name: String
    let subtitle: String
    let category: String
    let steps: [WorkoutStep]

    var totalDurationSeconds: Int {
        steps.reduce(0) { $0 + $1.durationSeconds }
    }

    var formattedDuration: String {
        let minutes = totalDurationSeconds / 60
        let seconds = totalDurationSeconds % 60
        return seconds == 0 ? "\(minutes) min" : String(format: "%d:%02d", minutes, seconds)
    }

    var maxFTPPercent: Double {
        steps.map { max($0.startFTPPercent, $0.endFTPPercent) }.max() ?? 1.0
    }

    func estimatedTSS(ftp: Int) -> Int {
        guard ftp > 0, totalDurationSeconds > 0 else { return 0 }
        var sumFourth = 0.0
        for step in steps {
            let secs = max(1, step.durationSeconds)
            for s in 0..<secs {
                let frac = secs > 1 ? Double(s) / Double(secs - 1) : 0.0
                let pct = step.startFTPPercent + frac * (step.endFTPPercent - step.startFTPPercent)
                let watts = pct * Double(ftp)
                sumFourth += pow(watts, 4)
            }
        }
        let np = pow(sumFourth / Double(totalDurationSeconds), 0.25)
        let intensityFactor = np / Double(ftp)
        let tss = (Double(totalDurationSeconds) * np * intensityFactor) / (Double(ftp) * 3600.0) * 100.0
        return Int(tss.rounded())
    }
}

enum WorkoutLibrary {
    static let builtInWorkouts: [StructuredWorkout] = [
        StructuredWorkout(
            id: "bayfront_endurance_45",
            name: "Bayfront Endurance 45m",
            subtitle: "Aerobic base builder with gentle tempo lifts",
            category: "Endurance",
            steps: [
                WorkoutStep(name: "Warmup Ramp", durationSeconds: 420, startFTPPercent: 0.48, endFTPPercent: 0.68, cadenceTargetRPM: 85),
                WorkoutStep(name: "Zone 2 Cruise", durationSeconds: 600, startFTPPercent: 0.68, cadenceTargetRPM: 88),
                WorkoutStep(name: "Tempo Lift", durationSeconds: 300, startFTPPercent: 0.78, cadenceTargetRPM: 90),
                WorkoutStep(name: "Zone 2 Cruise", durationSeconds: 480, startFTPPercent: 0.66, cadenceTargetRPM: 86),
                WorkoutStep(name: "Tempo Lift", durationSeconds: 300, startFTPPercent: 0.80, cadenceTargetRPM: 90),
                WorkoutStep(name: "Zone 2 Settle", durationSeconds: 300, startFTPPercent: 0.65, cadenceTargetRPM: 85),
                WorkoutStep(name: "Cooldown Ramp", durationSeconds: 300, startFTPPercent: 0.62, endFTPPercent: 0.42, cadenceTargetRPM: 80)
            ]
        ),
        StructuredWorkout(
            id: "olh_sweet_spot_40",
            name: "Old La Honda Sweet Spot 40m",
            subtitle: "3×8 min climbing blocks at 88–92% FTP",
            category: "Sweet Spot",
            steps: [
                WorkoutStep(name: "Warmup Ramp", durationSeconds: 360, startFTPPercent: 0.45, endFTPPercent: 0.75, cadenceTargetRPM: 85),
                WorkoutStep(name: "Sweet Spot 1", durationSeconds: 480, startFTPPercent: 0.88, endFTPPercent: 0.90, cadenceTargetRPM: 82),
                WorkoutStep(name: "Recovery Spin", durationSeconds: 180, startFTPPercent: 0.52, cadenceTargetRPM: 85),
                WorkoutStep(name: "Sweet Spot 2", durationSeconds: 480, startFTPPercent: 0.90, endFTPPercent: 0.92, cadenceTargetRPM: 80),
                WorkoutStep(name: "Recovery Spin", durationSeconds: 180, startFTPPercent: 0.52, cadenceTargetRPM: 85),
                WorkoutStep(name: "Sweet Spot 3", durationSeconds: 480, startFTPPercent: 0.90, cadenceTargetRPM: 82),
                WorkoutStep(name: "Cooldown", durationSeconds: 240, startFTPPercent: 0.60, endFTPPercent: 0.42, cadenceTargetRPM: 80)
            ]
        ),
        StructuredWorkout(
            id: "hawk_hill_vo2_35",
            name: "Hawk Hill VO2 Repeats 35m",
            subtitle: "5×2 min punches at 115% FTP with full recovery",
            category: "VO2 Max",
            steps: [
                WorkoutStep(name: "Warmup Ramp", durationSeconds: 420, startFTPPercent: 0.45, endFTPPercent: 0.75, cadenceTargetRPM: 88),
                WorkoutStep(name: "Primer", durationSeconds: 60, startFTPPercent: 1.05, cadenceTargetRPM: 95),
                WorkoutStep(name: "Easy Spin", durationSeconds: 120, startFTPPercent: 0.50, cadenceTargetRPM: 85),
                WorkoutStep(name: "VO2 Rep 1", durationSeconds: 120, startFTPPercent: 1.15, cadenceTargetRPM: 95),
                WorkoutStep(name: "Recovery 1", durationSeconds: 150, startFTPPercent: 0.48, cadenceTargetRPM: 82),
                WorkoutStep(name: "VO2 Rep 2", durationSeconds: 120, startFTPPercent: 1.15, cadenceTargetRPM: 95),
                WorkoutStep(name: "Recovery 2", durationSeconds: 150, startFTPPercent: 0.48, cadenceTargetRPM: 82),
                WorkoutStep(name: "VO2 Rep 3", durationSeconds: 120, startFTPPercent: 1.15, cadenceTargetRPM: 95),
                WorkoutStep(name: "Recovery 3", durationSeconds: 150, startFTPPercent: 0.48, cadenceTargetRPM: 82),
                WorkoutStep(name: "VO2 Rep 4", durationSeconds: 120, startFTPPercent: 1.16, cadenceTargetRPM: 96),
                WorkoutStep(name: "Recovery 4", durationSeconds: 150, startFTPPercent: 0.48, cadenceTargetRPM: 82),
                WorkoutStep(name: "VO2 Rep 5", durationSeconds: 120, startFTPPercent: 1.18, cadenceTargetRPM: 96),
                WorkoutStep(name: "Cooldown Ramp", durationSeconds: 300, startFTPPercent: 0.58, endFTPPercent: 0.40, cadenceTargetRPM: 80)
            ]
        ),
        StructuredWorkout(
            id: "diablo_threshold_50",
            name: "Mt. Diablo Threshold 50m",
            subtitle: "2×15 min sustained climb efforts at 96–100% FTP",
            category: "Threshold",
            steps: [
                WorkoutStep(name: "Warmup Ramp", durationSeconds: 480, startFTPPercent: 0.45, endFTPPercent: 0.72, cadenceTargetRPM: 85),
                WorkoutStep(name: "Threshold 1", durationSeconds: 900, startFTPPercent: 0.96, cadenceTargetRPM: 82),
                WorkoutStep(name: "Easy Valley Spin", durationSeconds: 420, startFTPPercent: 0.52, cadenceTargetRPM: 86),
                WorkoutStep(name: "Threshold 2", durationSeconds: 900, startFTPPercent: 0.98, endFTPPercent: 1.00, cadenceTargetRPM: 82),
                WorkoutStep(name: "Cooldown Ramp", durationSeconds: 300, startFTPPercent: 0.60, endFTPPercent: 0.40, cadenceTargetRPM: 80)
            ]
        ),
        StructuredWorkout(
            id: "quick_erg_demo_10",
            name: "Quick 10-Min ERG Demo",
            subtitle: "Short ramp & zone sampler to test ERG + simulator",
            category: "Demo",
            steps: [
                WorkoutStep(name: "Warmup Ramp", durationSeconds: 120, startFTPPercent: 0.50, endFTPPercent: 0.75, cadenceTargetRPM: 85),
                WorkoutStep(name: "Tempo Block", durationSeconds: 120, startFTPPercent: 0.85, cadenceTargetRPM: 88),
                WorkoutStep(name: "Threshold Push", durationSeconds: 120, startFTPPercent: 1.00, cadenceTargetRPM: 90),
                WorkoutStep(name: "VO2 Kick", durationSeconds: 60, startFTPPercent: 1.18, cadenceTargetRPM: 95),
                WorkoutStep(name: "Easy Spin", durationSeconds: 60, startFTPPercent: 0.50, cadenceTargetRPM: 82),
                WorkoutStep(name: "Cooldown Ramp", durationSeconds: 120, startFTPPercent: 0.60, endFTPPercent: 0.42, cadenceTargetRPM: 78)
            ]
        )
    ]
}
