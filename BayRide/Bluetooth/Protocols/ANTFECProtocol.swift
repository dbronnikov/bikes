import Foundation
import CoreBluetooth

enum ANTFECUUIDs {
    static let service = CBUUID(string: "6E40FEC1-B5A3-F393-E0A9-E50E24DCCA9E")
    static let fe2cRX = CBUUID(string: "6E40FEC2-B5A3-F393-E0A9-E50E24DCCA9E") // trainer -> app notify
    static let fe2cTX = CBUUID(string: "6E40FEC3-B5A3-F393-E0A9-E50E24DCCA9E") // app -> trainer write
}

struct ANTFECGeneralData: Sendable, Equatable {
    let elapsedTimeSeconds: Double
    let distanceMeters: Int
    let speedKMH: Double?
    let heartRateBPM: Int?
    let feState: UInt8
}

struct ANTFECStationaryBikeData: Sendable, Equatable {
    let updateEventCount: UInt8
    let instantaneousCadenceRPM: Double?
    let accumulatedPowerWatts: UInt16
    let instantaneousPowerWatts: Int?
    let trainerStatusBits: UInt8
    let targetPowerLimitFlag: UInt8
}

struct ANTFECFECCapabilities: Sendable, Equatable {
    let maxResistanceNewtons: UInt16?
    let supportsBasicResistance: Bool
    let supportsTargetPower: Bool
    let supportsSimulation: Bool
}

struct ANTFECCommandStatus: Sendable, Equatable {
    let lastReceivedCommandID: UInt8
    let sequenceNumber: UInt8
    let statusByte: UInt8

    var isSuccess: Bool { statusByte == 0x00 }
}

struct ANTFECGeneralSettings: Sendable, Equatable {
    let cycleLengthMeters: Double?
    let inclinePercent: Double?
    let resistanceLevelPercent: Double?
}

struct ANTFECManufacturerInfo: Sendable, Equatable {
    let hwRevision: UInt8
    let manufacturerID: UInt16
    let modelNumber: UInt16
}

struct ANTFECProductInfo: Sendable, Equatable {
    let swRevision: String
    let serialNumber: UInt32?
}

struct ANTFECTacxRoadSurface: Sendable, Equatable {
    let patternRaw: UInt8
    let intensity: UInt8
}

enum ANTFECFrame: Sendable, Equatable {
    case generalData(ANTFECGeneralData)
    case generalSettings(ANTFECGeneralSettings)
    case stationaryBikeData(ANTFECStationaryBikeData)
    case capabilities(ANTFECFECCapabilities)
    case commandStatus(ANTFECCommandStatus)
    case manufacturerInfo(ANTFECManufacturerInfo)
    case productInfo(ANTFECProductInfo)
    case tacxRoadSurface(ANTFECTacxRoadSurface)
    case unknown(UInt8)
}

/// Full ANT+ FE-C over BLE frame codec (sync 0xA4, length 0x09, msgID 0x4F/0x4E,
/// channel 0x05, 8-byte data page payload, XOR checksum).
enum ANTFECProtocol {
    static let syncByte: UInt8 = 0xA4
    static let frameLengthField: UInt8 = 0x09
    static let messageIDAcknowledged: UInt8 = 0x4F
    static let messageIDBroadcast: UInt8 = 0x4E
    static let defaultChannel: UInt8 = 0x05

    static func xorChecksum(_ bytes: [UInt8]) -> UInt8 {
        bytes.reduce(0, ^)
    }

    static func encodeFrame(
        payload: [UInt8],
        messageID: UInt8 = 0x4F,
        channel: UInt8 = 0x05
    ) -> Data {
        var padded = Array(payload.prefix(8))
        while padded.count < 8 {
            padded.append(0xFF)
        }
        var frame: [UInt8] = [syncByte, frameLengthField, messageID, channel]
        frame.append(contentsOf: padded)
        frame.append(xorChecksum(frame))
        return Data(frame)
    }

    /// Parses either a complete 13-byte ANT+ FE-C frame (validating sync, length,
    /// and XOR checksum) or a raw 8-byte data page payload fallback.
    static func parseFrame(_ data: Data) -> ANTFECFrame? {
        let bytes = [UInt8](data)
        let payload: [UInt8]

        if bytes.count == 8 {
            payload = bytes
        } else {
            guard bytes.count == 13,
                  bytes[0] == syncByte,
                  bytes[1] == frameLengthField,
                  bytes[2] == messageIDAcknowledged || bytes[2] == messageIDBroadcast else {
                return nil
            }
            let expectedChecksum = xorChecksum(Array(bytes[0..<12]))
            guard bytes[12] == expectedChecksum else { return nil }
            payload = Array(bytes[4..<12])
        }

        let pageNumber = payload[0]
        switch pageNumber {
        case 0x10: // Page 16: General FE Data
            let elapsed = Double(payload[2]) * 0.25
            let distance = Int(payload[3])
            let rawSpeed = UInt16(payload[4]) | (UInt16(payload[5]) << 8)
            let speedKMH: Double? = (rawSpeed == 0xFFFF) ? nil : Double(rawSpeed) * 0.0036
            let hrRaw = Int(payload[6])
            let hr: Int? = (hrRaw > 0 && hrRaw < 250) ? hrRaw : nil
            let feState = (payload[7] >> 4) & 0x07
            return .generalData(
                ANTFECGeneralData(
                    elapsedTimeSeconds: elapsed,
                    distanceMeters: distance,
                    speedKMH: speedKMH,
                    heartRateBPM: hr,
                    feState: feState
                )
            )

        case 0x11: // Page 17: General Settings
            let cycleLength: Double? = (payload[3] == 0xFF) ? nil : Double(payload[3]) * 0.01
            let rawIncline = Int16(bitPattern: UInt16(payload[4]) | (UInt16(payload[5]) << 8))
            let incline: Double? = (rawIncline == 0x7FFF) ? nil : Double(rawIncline) * 0.01
            let resistance: Double? = (payload[6] == 0xFF) ? nil : Double(payload[6]) * 0.5
            return .generalSettings(
                ANTFECGeneralSettings(
                    cycleLengthMeters: cycleLength,
                    inclinePercent: incline,
                    resistanceLevelPercent: resistance
                )
            )

        case 0x19: // Page 25: Specific Trainer / Stationary Bike Data
            let eventCount = payload[1]
            let cadence: Double? = (payload[2] == 0xFF) ? nil : Double(payload[2])
            let accumPower = UInt16(payload[3]) | (UInt16(payload[4]) << 8)
            let rawInstPower = Int(payload[5]) | (Int(payload[6] & 0x0F) << 8)
            let instPower: Int? = (rawInstPower == 0x0FFF) ? nil : rawInstPower
            let statusBits = (payload[6] >> 4) & 0x0F
            let limitFlag = payload[7] & 0x03
            return .stationaryBikeData(
                ANTFECStationaryBikeData(
                    updateEventCount: eventCount,
                    instantaneousCadenceRPM: cadence,
                    accumulatedPowerWatts: accumPower,
                    instantaneousPowerWatts: instPower,
                    trainerStatusBits: statusBits,
                    targetPowerLimitFlag: limitFlag
                )
            )

        case 0x36: // Page 54: FE Capabilities
            let rawMaxRes = UInt16(payload[5]) | (UInt16(payload[6]) << 8)
            let maxRes: UInt16? = (rawMaxRes == 0xFFFF) ? nil : rawMaxRes
            let caps = payload[7]
            return .capabilities(
                ANTFECFECCapabilities(
                    maxResistanceNewtons: maxRes,
                    supportsBasicResistance: (caps & 0x01) != 0,
                    supportsTargetPower: (caps & 0x02) != 0,
                    supportsSimulation: (caps & 0x04) != 0
                )
            )

        case 0x47: // Page 71: Command Status
            return .commandStatus(
                ANTFECCommandStatus(
                    lastReceivedCommandID: payload[1],
                    sequenceNumber: payload[2],
                    statusByte: payload[3]
                )
            )

        case 0x50: // Page 80: Manufacturer's Identification
            let hwRevision = payload[3]
            let manufacturerID = UInt16(payload[4]) | (UInt16(payload[5]) << 8)
            let modelNumber = UInt16(payload[6]) | (UInt16(payload[7]) << 8)
            return .manufacturerInfo(
                ANTFECManufacturerInfo(
                    hwRevision: hwRevision,
                    manufacturerID: manufacturerID,
                    modelNumber: modelNumber
                )
            )

        case 0x51: // Page 81: Product Information
            let swSupplemental = payload[2]
            let swMain = payload[3]
            let swRevision = (swSupplemental == 0xFF) ? "\(swMain)" : "\(swMain).\(swSupplemental)"
            let rawSerial = UInt32(payload[4])
                | (UInt32(payload[5]) << 8)
                | (UInt32(payload[6]) << 16)
                | (UInt32(payload[7]) << 24)
            let serialNumber: UInt32? = (rawSerial == 0xFFFF_FFFF) ? nil : rawSerial
            return .productInfo(
                ANTFECProductInfo(
                    swRevision: swRevision,
                    serialNumber: serialNumber
                )
            )

        case 0xFC: // Page 252: Garmin Tacx NEO Road Feel
            return .tacxRoadSurface(
                ANTFECTacxRoadSurface(
                    patternRaw: payload[5],
                    intensity: payload[6]
                )
            )

        default:
            return .unknown(pageNumber)
        }
    }

    // MARK: - Data Page Encoders

    /// Page 48 (0x30): Basic Resistance (0.5% resolution, 0...100%).
    static func encodeBasicResistance(percent: Double) -> Data {
        let clamped = max(0.0, min(100.0, percent))
        let raw = UInt8((clamped * 2.0).rounded())
        return encodeFrame(payload: [0x30, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, raw])
    }

    /// Page 49 (0x31): Target Power (0.25 W resolution, 0...4000 W).
    static func encodeTargetPower(watts: Int) -> Data {
        let clamped = max(0, min(4000, watts))
        let raw = UInt16(clamped * 4)
        return encodeFrame(payload: [
            0x31, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
            UInt8(raw & 0xFF),
            UInt8((raw >> 8) & 0xFF)
        ])
    }

    /// Page 50 (0x32): Wind Resistance.
    static func encodeWindResistance(
        coefficientKgM: Double = 0.51,
        windSpeedKMH: Double = 0.0,
        draftingFactor: Double = 1.0
    ) -> Data {
        let coeffRaw = UInt8(max(0, min(186, Int((coefficientKgM * 100.0).rounded()))))
        let windRaw = UInt8(max(0, min(254, Int((windSpeedKMH + 127.0).rounded()))))
        let draftRaw = UInt8(max(0, min(100, Int((draftingFactor * 100.0).rounded()))))
        return encodeFrame(payload: [0x32, 0xFF, 0xFF, 0xFF, 0xFF, coeffRaw, windRaw, draftRaw])
    }

    /// Page 51 (0x33): Track Resistance (grade in 0.01% with +200% offset; crr in 5e-5 units).
    static func encodeTrackResistance(gradePercent: Double, crr: Double = 0.004) -> Data {
        let clampedGrade = max(-200.0, min(200.0, gradePercent))
        let gradeRaw = UInt16(max(0, min(40_000, Int(((clampedGrade + 200.0) * 100.0).rounded()))))
        let crrRaw = UInt8(max(0, min(254, Int((crr / 0.00005).rounded()))))
        return encodeFrame(payload: [
            0x33, 0xFF, 0xFF, 0xFF, 0xFF,
            UInt8(gradeRaw & 0xFF),
            UInt8((gradeRaw >> 8) & 0xFF),
            crrRaw
        ])
    }

    /// Page 55 (0x37): User Configuration.
    static func encodeUserConfiguration(
        riderWeightKg: Double,
        bikeWeightKg: Double = 8.0,
        wheelDiameterMeters: Double = 0.70
    ) -> Data {
        let userRaw = UInt16(max(0, min(65_534, Int((riderWeightKg * 100.0).rounded()))))
        let bikeRaw = UInt16(max(0, min(0x0FFE, Int((bikeWeightKg / 0.05).rounded()))))
        let wheelMMTotal = max(0, Int((wheelDiameterMeters * 1000.0).rounded()))
        let wheelCM = UInt8(max(0, min(254, wheelMMTotal / 10)))
        let wheelOffsetMM = UInt8(max(0, min(10, wheelMMTotal % 10)))

        let byte4 = (UInt8(bikeRaw & 0x0F) << 4) | (wheelOffsetMM & 0x0F)
        let byte5 = UInt8((bikeRaw >> 4) & 0xFF)
        return encodeFrame(payload: [
            0x37,
            UInt8(userRaw & 0xFF),
            UInt8((userRaw >> 8) & 0xFF),
            0xFF,
            byte4,
            byte5,
            wheelCM,
            0x00
        ])
    }

    /// Page 70 (0x46): Request Data Page (single transmission).
    static func encodeRequestDataPage(pageNumber: UInt8) -> Data {
        encodeFrame(payload: [0x46, 0xFF, 0xFF, 0xFF, 0xFF, 0x01, pageNumber, 0x01])
    }

    /// Page 252 (0xFC): Garmin Tacx NEO Road Feel surface simulation.
    static func encodeTacxRoadSurface(patternCode: UInt8, intensityPercent: Int) -> Data {
        let clamped = max(0, min(100, intensityPercent))
        let intensityByte: UInt8 = (patternCode == 0)
            ? 0
            : UInt8((Double(clamped) / 100.0 * 255.0).rounded())
        return encodeFrame(payload: [0xFC, 0xFF, 0xFF, 0xFF, 0xFF, patternCode, intensityByte, 0xFF])
    }
}
