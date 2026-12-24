import Foundation
import CoreBluetooth

// MARK: - Echelon Proprietary BLE

enum EchelonUUIDs {
    static let service = CBUUID(string: "0BF669F0-45F2-11E7-9598-0800200C9A66")
    static let writeChar = CBUUID(string: "0BF669F2-45F2-11E7-9598-0800200C9A66")
    static let notifyChar = CBUUID(string: "0BF669F4-45F2-11E7-9598-0800200C9A66")
}

struct EchelonTelemetry: Sendable, Equatable {
    let resistanceLevel: Int
    let cadenceRPM: Double
    let estimatedPowerWatts: Int
}

enum EchelonProtocol {
    /// Standard initialization handshake packets for Echelon Connect bikes.
    static func handshakePackets() -> [Data] {
        [
            Data([0xF0, 0xB0, 0x01, 0x01, 0xA2]),
            Data([0xF0, 0xA0, 0x01, 0x01, 0x92])
        ]
    }

    /// Parses Echelon resistance (`0xD2`) and sensor telemetry (`0xD1`) packets.
    static func parseSensorPacket(_ data: Data) -> EchelonTelemetry? {
        let bytes = [UInt8](data)
        guard bytes.count >= 5, bytes[0] == 0xF0 else { return nil }

        switch bytes[1] {
        case 0xD2:
            let resistance = max(1, min(32, Int(bytes[3])))
            return EchelonTelemetry(
                resistanceLevel: resistance,
                cadenceRPM: 0.0,
                estimatedPowerWatts: 0
            )

        case 0xD1:
            guard bytes.count >= 12 else { return nil }
            let cadenceRaw = (Int(bytes[9]) << 8) | Int(bytes[10])
            let cadence = Double(cadenceRaw)
            guard cadence >= 0.0, cadence <= 250.0 else { return nil }
            let resistance = max(1, min(32, Int(bytes[11])))
            let power = estimatePowerWatts(resistance: resistance, cadenceRPM: cadence)
            return EchelonTelemetry(
                resistanceLevel: resistance,
                cadenceRPM: cadence,
                estimatedPowerWatts: power
            )

        default:
            return nil
        }
    }

    /// Estimates power in watts from Echelon resistance (1...32) and cadence (RPM).
    /// Monotonically increasing in both resistance and cadence; returns 0 when cadence <= 0.
    static func estimatePowerWatts(resistance: Int, cadenceRPM: Double) -> Int {
        guard cadenceRPM.isFinite, cadenceRPM > 0.0 else { return 0 }
        let r = Double(max(1, min(32, resistance)))
        let resistanceFactor = 0.7 + 0.14 * r + 0.018 * r * r
        let watts = 15.0 * resistanceFactor * pow(cadenceRPM / 60.0, 1.5)
        return max(0, min(2000, Int(watts.rounded())))
    }
}

// MARK: - Electronic Shifting (Shimano Di2 / SRAM eTap AXS)

enum ElectronicShiftingUUIDs {
    static let shimanoDi2Service = CBUUID(string: "000018EF-5348-494D-414E-4F5F424C4500")
    static let shimanoGearChar = CBUUID(string: "00002AC2-5348-494D-414E-4F5F424C4500")
    static let sramAXSService = CBUUID(string: "D973F2E0-B19E-11E2-9E96-0800200C9A66")
    static let sramAXSDataChar = CBUUID(string: "D973F2E1-B19E-11E2-9E96-0800200C9A66")
}

struct ElectronicGearState: Sendable, Equatable {
    let frontGear: Int
    let rearGear: Int
    let batteryPercent: Int?

    var gearLabel: String { "\(frontGear)-\(rearGear)" }
}

enum ElectronicShiftingProtocol {
    /// Parses Shimano Di2 gear notification: `[frontGear, rearGear, optionalBatteryPercent]`.
    static func parseShimanoDi2(_ data: Data) -> ElectronicGearState? {
        parseGearPayload(data)
    }

    /// Parses SRAM eTap AXS gear notification: `[frontGear, rearGear, optionalBatteryPercent]`.
    static func parseSRAMAXS(_ data: Data) -> ElectronicGearState? {
        parseGearPayload(data)
    }

    private static func parseGearPayload(_ data: Data) -> ElectronicGearState? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }
        let front = Int(bytes[0])
        let rear = Int(bytes[1])
        guard (1...3).contains(front), (1...13).contains(rear) else { return nil }
        let battery: Int? = (bytes.count >= 3 && bytes[2] <= 100) ? Int(bytes[2]) : nil
        return ElectronicGearState(
            frontGear: front,
            rearGear: rear,
            batteryPercent: battery
        )
    }
}

// MARK: - Cycling Rearview Radar (Garmin Varia / Wahoo TRACKR / Bryton Gardia / Magene L508)

enum CyclingRadarUUIDs {
    static let service = CBUUID(string: "6A4E3200-667B-11E3-949A-0800200C9A66")
    static let measurement = CBUUID(string: "6A4E3203-667B-11E3-949A-0800200C9A66")
}

enum RadarThreatLevel: UInt8, Sendable, Equatable, Comparable {
    case none = 0
    case approaching = 1
    case fastApproaching = 2

    static func < (lhs: RadarThreatLevel, rhs: RadarThreatLevel) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

struct RadarTarget: Sendable, Equatable {
    let id: UInt8
    let threatLevel: RadarThreatLevel
    let distanceMeters: Int
    let speedKMH: Int
}

struct RadarFrame: Sendable, Equatable {
    let targets: [RadarTarget]

    var highestThreat: RadarThreatLevel {
        targets.map(\.threatLevel).max() ?? .none
    }

    var nearestMeters: Int? {
        targets.map(\.distanceMeters).min()
    }
}

enum CyclingRadarProtocol {
    /// Parses a radar measurement packet consisting of a 1-byte header followed by
    /// 3-byte target tuples `[idAndThreat, distanceMeters, speedKMH]`.
    /// Upper 2 bits of `idAndThreat` encode `RadarThreatLevel`; lower 6 bits encode target ID.
    /// Returns `nil` for empty data and ignores truncated trailing bytes.
    static func parsePacket(_ data: Data) -> RadarFrame? {
        let bytes = [UInt8](data)
        guard !bytes.isEmpty else { return nil }

        var targets: [RadarTarget] = []
        var offset = 1
        while offset + 3 <= bytes.count {
            let idAndThreat = bytes[offset]
            let threatRaw = (idAndThreat >> 6) & 0x03
            let id = idAndThreat & 0x3F
            let threat = RadarThreatLevel(rawValue: threatRaw) ?? .none
            let distanceMeters = Int(bytes[offset + 1])
            let speedKMH = Int(bytes[offset + 2])
            targets.append(
                RadarTarget(
                    id: id,
                    threatLevel: threat,
                    distanceMeters: distanceMeters,
                    speedKMH: speedKMH
                )
            )
            offset += 3
        }

        return RadarFrame(targets: targets)
    }
}

// MARK: - Muscle Oxygen (Moxy SmO2 / Train.Red)

enum MuscleOxygenUUIDs {
    static let moxyService = CBUUID(string: "6404D801-4CB9-11E8-9C2D-FA7AE01BBEBC")
    static let moxyDataChar = CBUUID(string: "6404D804-4CB9-11E8-9C2D-FA7AE01BBEBC")
}

struct MuscleOxygenMeasurement: Sendable, Equatable {
    let smo2Percent: Double
    let totalHemoglobinGDl: Double?
}

enum MuscleOxygenProtocol {
    /// Parses a Moxy SmO2 packet:
    /// bytes 0..1: uint16 LE SmO2 in 0.1% (valid 0...100%, 0xFFFF = invalid)
    /// bytes 2..3 (optional): uint16 LE tHb in 0.01 g/dL (valid 0...30 g/dL, 0xFFFF = invalid)
    static func parseMoxyPacket(_ data: Data) -> MuscleOxygenMeasurement? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }

        let smo2Raw = UInt16(bytes[0]) | (UInt16(bytes[1]) << 8)
        guard smo2Raw != 0xFFFF else { return nil }
        let smo2 = Double(smo2Raw) * 0.1
        guard smo2 >= 0.0, smo2 <= 100.0 else { return nil }

        var thb: Double?
        if bytes.count >= 4 {
            let thbRaw = UInt16(bytes[2]) | (UInt16(bytes[3]) << 8)
            if thbRaw != 0xFFFF {
                let candidate = Double(thbRaw) * 0.01
                if candidate >= 0.0 && candidate <= 30.0 {
                    thb = candidate
                }
            }
        }

        return MuscleOxygenMeasurement(
            smo2Percent: smo2,
            totalHemoglobinGDl: thb
        )
    }
}

// MARK: - Tire Pressure Monitoring (Quarq/SRAM TyreWiz / Zipp AXS)

enum TirePressureUUIDs {
    static let service = CBUUID(string: "D973F2E0-B19E-11E2-9E96-0800200C9A66")
}

struct TirePressureReading: Sendable, Equatable {
    let psi: Double
    let isFront: Bool?

    var bar: Double { psi * 0.0689476 }
}

enum TirePressureProtocol {
    /// Parses a tire pressure reading:
    /// bytes 0..1: uint16 LE pressure in 0.1 PSI (validated 5...200 PSI)
    /// byte 2 (optional): 0 = rear, 1 = front
    static func parsePacket(_ data: Data) -> TirePressureReading? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }

        let rawPSI = UInt16(bytes[0]) | (UInt16(bytes[1]) << 8)
        let psi = Double(rawPSI) * 0.1
        guard psi >= 5.0, psi <= 200.0 else { return nil }

        let isFront: Bool?
        if bytes.count >= 3 {
            switch bytes[2] {
            case 0: isFront = false
            case 1: isFront = true
            default: isFront = nil
            }
        } else {
            isFront = nil
        }

        return TirePressureReading(psi: psi, isFront: isFront)
    }
}
