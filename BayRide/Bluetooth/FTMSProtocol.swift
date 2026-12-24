import Foundation
import CoreBluetooth

enum FTMSUUIDs {
    static let ftmsService = CBUUID(string: "1826")
    static let fitnessMachineFeature = CBUUID(string: "2ACC")
    static let indoorBikeData = CBUUID(string: "2AD2")
    static let trainingStatus = CBUUID(string: "2AD3")
    static let supportedInclinationRange = CBUUID(string: "2AD5")
    static let supportedResistanceRange = CBUUID(string: "2AD6")
    static let supportedPowerRange = CBUUID(string: "2AD8")
    static let controlPoint = CBUUID(string: "2AD9")
    static let machineStatus = CBUUID(string: "2ADA")

    // Cycling Power Service
    static let cpsService = CBUUID(string: "1818")
    static let cyclingPowerMeasurement = CBUUID(string: "2A63")
    static let cpsFeature = CBUUID(string: "2A65")
    static let sensorLocation = CBUUID(string: "2A5D")
    static let cpsControlPoint = CBUUID(string: "2A66")

    // Device Information Service
    static let deviceInfoService = CBUUID(string: "180A")
    static let manufacturerName = CBUUID(string: "2A29")
    static let modelNumber = CBUUID(string: "2A24")
    static let serialNumber = CBUUID(string: "2A25")
    static let hardwareRevision = CBUUID(string: "2A27")
    static let firmwareRevision = CBUUID(string: "2A26")

    // Battery Service
    static let batteryService = CBUUID(string: "180F")
    static let batteryLevel = CBUUID(string: "2A19")
}

struct FTMSIndoorBikeData: Sendable, Equatable {
    var instantaneousSpeedKMH: Double?
    var averageSpeedKMH: Double?
    var instantaneousCadenceRPM: Double?
    var averageCadenceRPM: Double?
    var totalDistanceMeters: Int?
    var resistanceLevel: Int?
    var instantaneousPowerWatts: Int?
    var averagePowerWatts: Int?
    var heartRateBPM: Int?
    var elapsedTimeSeconds: Int?
    var remainingTimeSeconds: Int?
}

struct FTMSControlResponse: Sendable, Equatable {
    let requestOpCode: UInt8
    let resultCode: UInt8

    var isSuccess: Bool { resultCode == 0x01 }

    var resultDescription: String {
        switch resultCode {
        case 0x01: return "Success"
        case 0x02: return "Op code not supported"
        case 0x03: return "Invalid parameter"
        case 0x04: return "Operation failed"
        case 0x05: return "Control not permitted"
        default: return String(format: "Status 0x%02X", resultCode)
        }
    }
}

struct FTMSFeatureSet: Sendable, Equatable {
    let rawMachineFeatures: UInt32
    let rawTargetSettings: UInt32

    // Machine Features (bytes 0..3)
    var supportsCadence: Bool { (rawMachineFeatures & (1 << 1)) != 0 }
    var supportsTotalDistance: Bool { (rawMachineFeatures & (1 << 2)) != 0 }
    var supportsInclination: Bool { (rawMachineFeatures & (1 << 3)) != 0 }
    var supportsResistanceLevel: Bool { (rawMachineFeatures & (1 << 7)) != 0 }
    var supportsHeartRateMeasurement: Bool { (rawMachineFeatures & (1 << 10)) != 0 }
    var supportsPowerMeasurement: Bool { (rawMachineFeatures & (1 << 14)) != 0 }

    // Target Setting Features (bytes 4..7)
    var supportsResistanceTarget: Bool { (rawTargetSettings & (1 << 2)) != 0 }
    var supportsPowerTarget: Bool { (rawTargetSettings & (1 << 3)) != 0 }
    var supportsIndoorBikeSimulation: Bool { (rawTargetSettings & (1 << 13)) != 0 }
    var supportsWheelCircumference: Bool { (rawTargetSettings & (1 << 14)) != 0 }
    var supportsSpinDown: Bool { (rawTargetSettings & (1 << 15)) != 0 }
}

struct FTMSInclinationRange: Sendable, Equatable {
    let minPercent: Double
    let maxPercent: Double
    let incrementPercent: Double
}

struct FTMSResistanceRange: Sendable, Equatable {
    let minLevel: Double
    let maxLevel: Double
    let increment: Double
}

struct FTMSPowerRange: Sendable, Equatable {
    let minWatts: Int
    let maxWatts: Int
    let incrementWatts: Int
}

enum FTMSMachineStatusEvent: Sendable, Equatable {
    case reset
    case stoppedOrPausedByUser(UInt8)
    case stoppedBySafetyKey
    case startedOrResumedByUser
    case targetSpeedChanged(Double)
    case targetInclinationChanged(Double)
    case targetResistanceLevelChanged(Double)
    case targetPowerChanged(Int)
    case indoorBikeSimulationChanged
    case spinDownStatus(UInt8)
    case wheelCircumferenceChanged(Double)
    case unknown(UInt8)
}

struct CPSMeasurement: Sendable, Equatable {
    let instantaneousPowerWatts: Int
    let cumulativeCrankRevolutions: UInt16?
    let lastCrankEventTime: UInt16? // 1/1024 s resolution
    let pedalPowerBalancePercent: Double?
    let pedalPowerBalanceIsRightReference: Bool?
    let accumulatedTorqueNm: Double?
    let cumulativeWheelRevolutions: UInt32?
    let lastWheelEventTime: UInt16? // 1/2048 s resolution

    init(
        instantaneousPowerWatts: Int,
        cumulativeCrankRevolutions: UInt16? = nil,
        lastCrankEventTime: UInt16? = nil,
        pedalPowerBalancePercent: Double? = nil,
        pedalPowerBalanceIsRightReference: Bool? = nil,
        accumulatedTorqueNm: Double? = nil,
        cumulativeWheelRevolutions: UInt32? = nil,
        lastWheelEventTime: UInt16? = nil
    ) {
        self.instantaneousPowerWatts = instantaneousPowerWatts
        self.cumulativeCrankRevolutions = cumulativeCrankRevolutions
        self.lastCrankEventTime = lastCrankEventTime
        self.pedalPowerBalancePercent = pedalPowerBalancePercent
        self.pedalPowerBalanceIsRightReference = pedalPowerBalanceIsRightReference
        self.accumulatedTorqueNm = accumulatedTorqueNm
        self.cumulativeWheelRevolutions = cumulativeWheelRevolutions
        self.lastWheelEventTime = lastWheelEventTime
    }
}

enum FTMSProtocol {
    static let minGradePercent: Double = -15.0
    static let maxGradePercent: Double = 20.0

    // MARK: - Indoor Bike Data (0x2AD2) Parsing

    /// Parses Bluetooth SIG FTMS Indoor Bike Data (0x2AD2) characteristic payload.
    /// IMPORTANT: Bit 0 ("More Data") is INVERTED per Bluetooth SIG FTMS specification:
    /// Instantaneous Speed is present when (flags & 0x0001) == 0.
    static func parseIndoorBikeData(_ data: Data) -> FTMSIndoorBikeData? {
        let bytes = [UInt8](data)
        guard bytes.count >= 2 else { return nil }

        let flags = readUInt16LE(bytes, offset: 0)
        var offset = 2
        var result = FTMSIndoorBikeData()

        // Bit 0 == 0 => Instantaneous Speed present (uint16, 0.01 km/h)
        if (flags & 0x0001) == 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.instantaneousSpeedKMH = Double(readUInt16LE(bytes, offset: offset)) * 0.01
            offset += 2
        }

        // Bit 1 => Average Speed present (uint16, 0.01 km/h)
        if (flags & 0x0002) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.averageSpeedKMH = Double(readUInt16LE(bytes, offset: offset)) * 0.01
            offset += 2
        }

        // Bit 2 => Instantaneous Cadence present (uint16, 0.5 rpm)
        if (flags & 0x0004) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.instantaneousCadenceRPM = Double(readUInt16LE(bytes, offset: offset)) * 0.5
            offset += 2
        }

        // Bit 3 => Average Cadence present (uint16, 0.5 rpm)
        if (flags & 0x0008) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.averageCadenceRPM = Double(readUInt16LE(bytes, offset: offset)) * 0.5
            offset += 2
        }

        // Bit 4 => Total Distance present (uint24, 1 m)
        if (flags & 0x0010) != 0 {
            guard offset + 3 <= bytes.count else { return result }
            let d = Int(bytes[offset])
                | (Int(bytes[offset + 1]) << 8)
                | (Int(bytes[offset + 2]) << 16)
            result.totalDistanceMeters = d
            offset += 3
        }

        // Bit 5 => Resistance Level present (sint16)
        if (flags & 0x0020) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.resistanceLevel = Int(readInt16LE(bytes, offset: offset))
            offset += 2
        }

        // Bit 6 => Instantaneous Power present (sint16, 1 W)
        if (flags & 0x0040) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.instantaneousPowerWatts = max(0, Int(readInt16LE(bytes, offset: offset)))
            offset += 2
        }

        // Bit 7 => Average Power present (sint16, 1 W)
        if (flags & 0x0080) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.averagePowerWatts = Int(readInt16LE(bytes, offset: offset))
            offset += 2
        }

        // Bit 8 => Expended Energy present (uint16 total + uint16/hr + uint8/min = 5 bytes)
        if (flags & 0x0100) != 0 {
            guard offset + 5 <= bytes.count else { return result }
            offset += 5
        }

        // Bit 9 => Heart Rate present (uint8, 1 bpm)
        if (flags & 0x0200) != 0 {
            guard offset + 1 <= bytes.count else { return result }
            let hr = Int(bytes[offset])
            if hr > 0 && hr < 250 {
                result.heartRateBPM = hr
            }
            offset += 1
        }

        // Bit 10 => Metabolic Equivalent present (uint8)
        if (flags & 0x0400) != 0 {
            guard offset + 1 <= bytes.count else { return result }
            offset += 1
        }

        // Bit 11 => Elapsed Time present (uint16, 1 s)
        if (flags & 0x0800) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.elapsedTimeSeconds = Int(readUInt16LE(bytes, offset: offset))
            offset += 2
        }

        // Bit 12 => Remaining Time present (uint16, 1 s)
        if (flags & 0x1000) != 0 {
            guard offset + 2 <= bytes.count else { return result }
            result.remainingTimeSeconds = Int(readUInt16LE(bytes, offset: offset))
            offset += 2
        }

        return result
    }

    // MARK: - Feature & Range Parsers (0x2ACC, 0x2AD5, 0x2AD6, 0x2AD8, 0x2ADA)

    static func parseFitnessMachineFeature(_ data: Data) -> FTMSFeatureSet? {
        let bytes = [UInt8](data)
        guard bytes.count >= 8 else { return nil }
        let machine = readUInt32LE(bytes, offset: 0)
        let target = readUInt32LE(bytes, offset: 4)
        return FTMSFeatureSet(rawMachineFeatures: machine, rawTargetSettings: target)
    }

    static func parseSupportedInclinationRange(_ data: Data) -> FTMSInclinationRange? {
        let bytes = [UInt8](data)
        guard bytes.count >= 6 else { return nil }
        return FTMSInclinationRange(
            minPercent: Double(readInt16LE(bytes, offset: 0)) * 0.1,
            maxPercent: Double(readInt16LE(bytes, offset: 2)) * 0.1,
            incrementPercent: Double(readUInt16LE(bytes, offset: 4)) * 0.1
        )
    }

    static func parseSupportedResistanceRange(_ data: Data) -> FTMSResistanceRange? {
        let bytes = [UInt8](data)
        guard bytes.count >= 6 else { return nil }
        return FTMSResistanceRange(
            minLevel: Double(readInt16LE(bytes, offset: 0)) * 0.1,
            maxLevel: Double(readInt16LE(bytes, offset: 2)) * 0.1,
            increment: Double(readUInt16LE(bytes, offset: 4)) * 0.1
        )
    }

    static func parseSupportedPowerRange(_ data: Data) -> FTMSPowerRange? {
        let bytes = [UInt8](data)
        guard bytes.count >= 6 else { return nil }
        return FTMSPowerRange(
            minWatts: Int(readInt16LE(bytes, offset: 0)),
            maxWatts: Int(readInt16LE(bytes, offset: 2)),
            incrementWatts: Int(readUInt16LE(bytes, offset: 4))
        )
    }

    static func parseMachineStatus(_ data: Data) -> FTMSMachineStatusEvent? {
        let bytes = [UInt8](data)
        guard let opCode = bytes.first else { return nil }

        switch opCode {
        case 0x01:
            return .reset
        case 0x02:
            guard bytes.count >= 2 else { return nil }
            return .stoppedOrPausedByUser(bytes[1])
        case 0x03:
            return .stoppedBySafetyKey
        case 0x04:
            return .startedOrResumedByUser
        case 0x05:
            guard bytes.count >= 3 else { return nil }
            return .targetSpeedChanged(Double(readUInt16LE(bytes, offset: 1)) * 0.01)
        case 0x06:
            guard bytes.count >= 3 else { return nil }
            return .targetInclinationChanged(Double(readInt16LE(bytes, offset: 1)) * 0.1)
        case 0x07:
            guard bytes.count >= 2 else { return nil }
            return .targetResistanceLevelChanged(Double(bytes[1]) * 0.1)
        case 0x08:
            guard bytes.count >= 3 else { return nil }
            return .targetPowerChanged(Int(readInt16LE(bytes, offset: 1)))
        case 0x12:
            return .indoorBikeSimulationChanged
        case 0x13:
            guard bytes.count >= 3 else { return nil }
            return .wheelCircumferenceChanged(Double(readUInt16LE(bytes, offset: 1)) * 0.1)
        case 0x14:
            guard bytes.count >= 2 else { return nil }
            return .spinDownStatus(bytes[1])
        default:
            return .unknown(opCode)
        }
    }

    // MARK: - Control Point (0x2AD9) Command Encoders

    static func requestControl() -> Data {
        Data([0x00])
    }

    static func reset() -> Data {
        Data([0x01])
    }

    /// Op Code 0x04: Set Target Resistance Level (uint8, 0.1 resolution).
    static func setTargetResistanceLevel(level: Double) -> Data {
        let raw = UInt8(max(0, min(255, Int((level * 10.0).rounded()))))
        return Data([0x04, raw])
    }

    static func setTargetPower(watts: Int) -> Data {
        let clamped = Int16(max(0, min(2500, watts)))
        var bytes: [UInt8] = [0x05]
        appendInt16LE(clamped, to: &bytes)
        return Data(bytes)
    }

    static func startOrResume() -> Data {
        Data([0x07])
    }

    static func stopOrPause(pause: Bool) -> Data {
        Data([0x08, pause ? 0x02 : 0x01])
    }

    /// Encodes FTMS Op Code 0x11: Set Indoor Bike Simulation Parameters.
    /// On Wahoo KICKR BIKE PRO, the grade parameter drives BOTH electromagnetic
    /// resistance AND the motorized physical tilt actuator (-15% to +20%).
    static func setIndoorBikeSimulation(
        windSpeedMPS: Double = 0.0,
        gradePercent: Double,
        crr: Double = SurfaceType.pavedSmooth.crr,
        cw: Double = 0.51,
        minGrade: Double = FTMSProtocol.minGradePercent,
        maxGrade: Double = FTMSProtocol.maxGradePercent
    ) -> Data {
        let lowGrade = min(minGrade, maxGrade)
        let highGrade = max(minGrade, maxGrade)
        let windRaw = Int16(max(-32767.0, min(32767.0, (windSpeedMPS * 1000.0).rounded())))
        let clampedGrade = max(lowGrade, min(highGrade, gradePercent))
        let gradeRaw = Int16((clampedGrade * 100.0).rounded())
        let crrRaw = UInt8(max(0, min(255, Int((crr * 10_000.0).rounded()))))
        let cwRaw = UInt8(max(0, min(255, Int((cw * 100.0).rounded()))))

        var bytes: [UInt8] = [0x11]
        appendInt16LE(windRaw, to: &bytes)
        appendInt16LE(gradeRaw, to: &bytes)
        bytes.append(crrRaw)
        bytes.append(cwRaw)
        return Data(bytes)
    }

    /// Op Code 0x12: Set Wheel Circumference (uint16 LE, 0.1 mm resolution).
    static func setWheelCircumference(mm: Int) -> Data {
        let raw = UInt16(max(0, min(Int(UInt16.max), mm * 10)))
        var bytes: [UInt8] = [0x12]
        appendUInt16LE(raw, to: &bytes)
        return Data(bytes)
    }

    /// Op Code 0x13: Start Spin Down Calibration procedure (parameter 0x01 = Start).
    static func startSpinDown() -> Data {
        Data([0x13, 0x01])
    }

    static func parseControlResponse(_ data: Data) -> FTMSControlResponse? {
        let bytes = [UInt8](data)
        guard bytes.count >= 3, bytes[0] == 0x80 else { return nil }
        return FTMSControlResponse(requestOpCode: bytes[1], resultCode: bytes[2])
    }

    /// CPS Control Point (0x2A66) Op Code 0x0C: Request Zero-Offset Calibration.
    static func requestCPSZeroOffsetCalibration() -> Data {
        Data([0x0C])
    }

    /// Parses CPS Control Point (0x2A66) response (response code 0x20, reqOp, resultCode).
    static func parseCPSControlResponse(_ data: Data) -> FTMSControlResponse? {
        let bytes = [UInt8](data)
        guard bytes.count >= 3, bytes[0] == 0x20 else { return nil }
        return FTMSControlResponse(requestOpCode: bytes[1], resultCode: bytes[2])
    }

    // MARK: - Cycling Power Service (0x2A63) Parser

    static func parseCyclingPowerMeasurement(_ data: Data) -> CPSMeasurement? {
        let bytes = [UInt8](data)
        guard bytes.count >= 4 else { return nil }

        let flags = readUInt16LE(bytes, offset: 0)
        let power = max(0, Int(readInt16LE(bytes, offset: 2)))
        var offset = 4

        var balancePercent: Double?
        var balanceRightRef: Bool?
        // Bit 0: Pedal Power Balance (1 byte, 0.5% resolution); Bit 1: reference (1 = right)
        if (flags & 0x0001) != 0 {
            guard offset + 1 <= bytes.count else {
                return CPSMeasurement(instantaneousPowerWatts: power)
            }
            balancePercent = Double(bytes[offset]) * 0.5
            balanceRightRef = (flags & 0x0002) != 0
            offset += 1
        }

        var torqueNm: Double?
        // Bit 2: Accumulated Torque (uint16 LE, 1/32 Nm)
        if (flags & 0x0004) != 0 {
            guard offset + 2 <= bytes.count else {
                return CPSMeasurement(
                    instantaneousPowerWatts: power,
                    pedalPowerBalancePercent: balancePercent,
                    pedalPowerBalanceIsRightReference: balanceRightRef
                )
            }
            torqueNm = Double(readUInt16LE(bytes, offset: offset)) / 32.0
            offset += 2
        }

        var wheelRevs: UInt32?
        var wheelTime: UInt16?
        // Bit 4: Wheel Revolution Data (uint32 LE revs + uint16 LE last event time 1/2048s)
        if (flags & 0x0010) != 0 {
            guard offset + 6 <= bytes.count else {
                return CPSMeasurement(
                    instantaneousPowerWatts: power,
                    pedalPowerBalancePercent: balancePercent,
                    pedalPowerBalanceIsRightReference: balanceRightRef,
                    accumulatedTorqueNm: torqueNm
                )
            }
            wheelRevs = readUInt32LE(bytes, offset: offset)
            wheelTime = readUInt16LE(bytes, offset: offset + 4)
            offset += 6
        }

        var crankRevs: UInt16?
        var crankTime: UInt16?
        // Bit 5: Crank Revolution Data (uint16 revs + uint16 last event time 1/1024s)
        if (flags & 0x0020) != 0, offset + 4 <= bytes.count {
            crankRevs = readUInt16LE(bytes, offset: offset)
            crankTime = readUInt16LE(bytes, offset: offset + 2)
        }

        return CPSMeasurement(
            instantaneousPowerWatts: power,
            cumulativeCrankRevolutions: crankRevs,
            lastCrankEventTime: crankTime,
            pedalPowerBalancePercent: balancePercent,
            pedalPowerBalanceIsRightReference: balanceRightRef,
            accumulatedTorqueNm: torqueNm,
            cumulativeWheelRevolutions: wheelRevs,
            lastWheelEventTime: wheelTime
        )
    }

    // MARK: - Little-Endian Helpers

    static func readUInt16LE(_ bytes: [UInt8], offset: Int) -> UInt16 {
        UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
    }

    static func readInt16LE(_ bytes: [UInt8], offset: Int) -> Int16 {
        Int16(bitPattern: readUInt16LE(bytes, offset: offset))
    }

    static func readUInt32LE(_ bytes: [UInt8], offset: Int) -> UInt32 {
        UInt32(bytes[offset])
            | (UInt32(bytes[offset + 1]) << 8)
            | (UInt32(bytes[offset + 2]) << 16)
            | (UInt32(bytes[offset + 3]) << 24)
    }

    static func appendUInt16LE(_ value: UInt16, to bytes: inout [UInt8]) {
        bytes.append(UInt8(value & 0xFF))
        bytes.append(UInt8((value >> 8) & 0xFF))
    }

    static func appendInt16LE(_ value: Int16, to bytes: inout [UInt8]) {
        appendUInt16LE(UInt16(bitPattern: value), to: &bytes)
    }
}
