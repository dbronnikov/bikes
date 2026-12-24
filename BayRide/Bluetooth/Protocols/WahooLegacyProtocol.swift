import Foundation
import CoreBluetooth

enum WahooLegacyUUIDs {
    static let trainerControl = CBUUID(string: "A026E005-0A7D-4AB3-97FA-F1500F9FEB8B")
    static let headwindService = CBUUID(string: "A026EE0C-0A7D-4AB3-97FA-F1500F9FEB8B")
    static let headwindCharacteristic = CBUUID(string: "A026E038-0A7D-4AB3-97FA-F1500F9FEB8B")
}

struct WahooLegacyResponse: Sendable, Equatable {
    let status: UInt8
    let opCode: UInt8

    var isSuccess: Bool { status == 0x01 }
}

enum WahooLegacyProtocol {
    /// Unlocks legacy Wahoo trainer control point.
    static func unlock() -> Data {
        Data([0x20, 0xEE, 0xFC])
    }

    /// Op Code 0x42: Set ERG mode target power (uint16 LE watts).
    static func setERGMode(watts: Int) -> Data {
        let clamped = UInt16(max(0, min(2500, watts)))
        return Data([0x42, UInt8(clamped & 0xFF), UInt8((clamped >> 8) & 0xFF)])
    }

    /// Op Code 0x43: Set SIM mode parameters (weight * 100, crr * 10000, cw * 1000).
    static func setSIMMode(weightKg: Double, crr: Double, cw: Double) -> Data {
        let w = UInt16(max(0, min(65_535, Int((weightKg * 100.0).rounded()))))
        let r = UInt16(max(0, min(65_535, Int((crr * 10_000.0).rounded()))))
        let c = UInt16(max(0, min(65_535, Int((cw * 1000.0).rounded()))))
        return Data([
            0x43,
            UInt8(w & 0xFF), UInt8((w >> 8) & 0xFF),
            UInt8(r & 0xFF), UInt8((r >> 8) & 0xFF),
            UInt8(c & 0xFF), UInt8((c >> 8) & 0xFF)
        ])
    }

    /// Op Code 0x46: Set grade ((clamp(-1, 1, gradePercent / 100) + 1) * 32768).
    static func setGrade(gradePercent: Double) -> Data {
        let normalized = max(-1.0, min(1.0, gradePercent / 100.0))
        let scaled = UInt16(max(0, min(Int(UInt16.max), Int(((normalized + 1.0) * 32_768.0).rounded()))))
        return Data([0x46, UInt8(scaled & 0xFF), UInt8((scaled >> 8) & 0xFF)])
    }

    /// Op Code 0x40: Set resistance level (clamp(0, 1, percent / 100) * 16383).
    static func setResistance(percent: Double) -> Data {
        let normalized = max(0.0, min(1.0, percent / 100.0))
        let scaled = UInt16(max(0, min(16_383, Int((normalized * 16_383.0).rounded()))))
        return Data([0x40, UInt8(scaled & 0xFF), UInt8((scaled >> 8) & 0xFF)])
    }

    /// Op Code 0x48: Set wheel circumference in mm (uint16 LE).
    static func setWheelCircumference(mm: Int) -> Data {
        let clamped = UInt16(max(0, min(Int(UInt16.max), mm)))
        return Data([0x48, UInt8(clamped & 0xFF), UInt8((clamped >> 8) & 0xFF)])
    }

    static func parseResponse(_ data: Data) -> WahooLegacyResponse? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }
        return WahooLegacyResponse(status: bytes[0], opCode: bytes[1])
    }
}

struct HeadwindState: Sendable, Equatable {
    let speedPercent: Int
    let modeCode: UInt8
}

enum WahooHeadwindProtocol {
    static func setOff() -> Data {
        Data([0x02, 0x00])
    }

    static func setManualSpeed(percent: Int) -> Data {
        let clamped = UInt8(max(0, min(100, percent)))
        return Data([0x02, clamped])
    }

    static func setHeartRateMode() -> Data {
        Data([0x04, 0x02])
    }

    static func setSpeedMode() -> Data {
        Data([0x04, 0x03])
    }

    /// Parses Wahoo Headwind status notifications (supports 4-byte [0xFD, ?, speed, mode],
    /// 3-byte [header, speed, mode], or 2-byte [speed, mode]).
    static func parseState(_ data: Data) -> HeadwindState? {
        let bytes = [UInt8](data)
        if bytes.count >= 4, bytes[0] == 0xFD {
            return HeadwindState(speedPercent: max(0, min(100, Int(bytes[2]))), modeCode: bytes[3])
        } else if bytes.count >= 3 {
            return HeadwindState(speedPercent: max(0, min(100, Int(bytes[1]))), modeCode: bytes[2])
        } else if bytes.count == 2 {
            return HeadwindState(speedPercent: max(0, min(100, Int(bytes[0]))), modeCode: bytes[1])
        }
        return nil
    }

    /// Computes recommended fan speed percentage (0...100) for modes:
    /// "off", "manual", "heartRate", "speed".
    static func recommendedFanPercent(
        heartRateBPM: Int?,
        maxHR: Int,
        speedKMH: Double,
        mode: String
    ) -> Int {
        switch mode {
        case "off":
            return 0
        case "manual":
            return 50
        case "heartRate":
            guard let hr = heartRateBPM, maxHR > 0 else { return 0 }
            let low = Double(maxHR) * 0.50
            let high = Double(maxHR) * 0.90
            guard high > low else { return 0 }
            let ratio = max(0.0, min(1.0, (Double(hr) - low) / (high - low)))
            return Int((ratio * 100.0).rounded())
        case "speed":
            let clamped = max(0.0, min(45.0, speedKMH))
            return Int(((clamped / 45.0) * 100.0).rounded())
        default:
            return 0
        }
    }
}
