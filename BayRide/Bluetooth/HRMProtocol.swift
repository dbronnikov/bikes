import Foundation
import CoreBluetooth

enum HRMUUIDs {
    static let heartRateService = CBUUID(string: "180D")
    static let heartRateMeasurement = CBUUID(string: "2A37")
    static let bodySensorLocation = CBUUID(string: "2A38")
    static let heartRateControlPoint = CBUUID(string: "2A39")
}

enum HRBodySensorLocation: UInt8, Sendable {
    case other = 0
    case chest = 1
    case wrist = 2
    case finger = 3
    case hand = 4
    case earLobe = 5
    case foot = 6

    var displayName: String {
        switch self {
        case .other: return "Other"
        case .chest: return "Chest"
        case .wrist: return "Wrist"
        case .finger: return "Finger"
        case .hand: return "Hand"
        case .earLobe: return "Ear Lobe"
        case .foot: return "Foot"
        }
    }
}

struct HRMMeasurement: Sendable, Equatable {
    let bpm: Int
    let sensorContactSupported: Bool
    let sensorContactDetected: Bool
    let energyExpendedKJ: Int?
    let rrIntervalsMS: [Double]
}

enum HRMProtocol {
    /// Parses Bluetooth SIG Heart Rate Measurement (0x2A37).
    /// Bit 0 == 0 => uint8 BPM; Bit 0 == 1 => uint16 LE BPM.
    static func parseHeartRateMeasurement(_ data: Data) -> Int? {
        parseDetailedMeasurement(data)?.bpm
    }

    /// Parses full Bluetooth SIG Heart Rate Measurement (0x2A37) including sensor contact,
    /// energy expended, and RR intervals (1/1024 s converted to milliseconds).
    static func parseDetailedMeasurement(_ data: Data) -> HRMMeasurement? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }
        let flags = bytes[0]
        let is16Bit = (flags & 0x01) != 0
        var offset = 1

        let bpm: Int
        if is16Bit {
            guard bytes.count >= 3 else { return nil }
            bpm = Int(bytes[1]) | (Int(bytes[2]) << 8)
            offset += 2
        } else {
            bpm = Int(bytes[1])
            offset += 1
        }
        guard bpm > 0 && bpm < 250 else { return nil }

        // Bits 1..2: Sensor Contact Status (bit 2 = supported, bit 1 = detected)
        let contactSupported = (flags & 0x04) != 0
        let contactDetected = contactSupported && ((flags & 0x02) != 0)

        // Bit 3: Energy Expended Present (uint16 LE, kJ)
        var energyExpendedKJ: Int?
        if (flags & 0x08) != 0, offset + 2 <= bytes.count {
            let energy = Int(bytes[offset]) | (Int(bytes[offset + 1]) << 8)
            energyExpendedKJ = energy
            offset += 2
        }

        // Bit 4: RR-Interval Present (one or more uint16 LE values in 1/1024 s)
        var rrIntervalsMS: [Double] = []
        if (flags & 0x10) != 0 {
            while offset + 2 <= bytes.count {
                let raw = UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
                let ms = Double(raw) * 1000.0 / 1024.0
                rrIntervalsMS.append(ms)
                offset += 2
            }
        }

        return HRMMeasurement(
            bpm: bpm,
            sensorContactSupported: contactSupported,
            sensorContactDetected: contactDetected,
            energyExpendedKJ: energyExpendedKJ,
            rrIntervalsMS: rrIntervalsMS
        )
    }

    /// Parses Bluetooth SIG Body Sensor Location (0x2A38).
    static func parseBodySensorLocation(_ data: Data) -> HRBodySensorLocation? {
        guard let raw = data.first else { return nil }
        return HRBodySensorLocation(rawValue: raw)
    }

    /// Computes RMSSD (Root Mean Square of Successive Differences) in milliseconds.
    /// Requires at least 2 valid physiological RR intervals in 300...2000 ms.
    static func computeRMSSD(rrIntervalsMS: [Double]) -> Double? {
        let valid = rrIntervalsMS.filter { $0.isFinite && $0 >= 300.0 && $0 <= 2000.0 }
        guard valid.count >= 2 else { return nil }

        var sumSquaredDiffs = 0.0
        for i in 1..<valid.count {
            let diff = valid[i] - valid[i - 1]
            sumSquaredDiffs += diff * diff
        }
        return sqrt(sumSquaredDiffs / Double(valid.count - 1))
    }
}
