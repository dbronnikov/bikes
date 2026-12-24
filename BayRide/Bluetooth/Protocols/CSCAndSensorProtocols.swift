import Foundation
import CoreBluetooth

// MARK: - Cycling Speed and Cadence (CSC - 0x1816)

enum CSCUUIDs {
    static let service = CBUUID(string: "1816")
    static let measurement = CBUUID(string: "2A5B")
    static let feature = CBUUID(string: "2A5C")
}

struct CSCMeasurement: Sendable, Equatable {
    let hasWheelData: Bool
    let cumulativeWheelRevolutions: UInt32?
    let lastWheelEventTime: UInt16? // 1/1024 s resolution
    let hasCrankData: Bool
    let cumulativeCrankRevolutions: UInt16?
    let lastCrankEventTime: UInt16? // 1/1024 s resolution
}

enum CSCProtocol {
    static func parseMeasurement(_ data: Data) -> CSCMeasurement? {
        let bytes = [UInt8](data)
        guard !bytes.isEmpty else { return nil }

        let flags = bytes[0]
        let hasWheel = (flags & 0x01) != 0
        let hasCrank = (flags & 0x02) != 0
        var offset = 1

        var wheelRevs: UInt32?
        var wheelTime: UInt16?
        if hasWheel {
            guard offset + 6 <= bytes.count else { return nil }
            wheelRevs = FTMSProtocol.readUInt32LE(bytes, offset: offset)
            wheelTime = FTMSProtocol.readUInt16LE(bytes, offset: offset + 4)
            offset += 6
        }

        var crankRevs: UInt16?
        var crankTime: UInt16?
        if hasCrank {
            guard offset + 4 <= bytes.count else { return nil }
            crankRevs = FTMSProtocol.readUInt16LE(bytes, offset: offset)
            crankTime = FTMSProtocol.readUInt16LE(bytes, offset: offset + 2)
        }

        return CSCMeasurement(
            hasWheelData: hasWheel,
            cumulativeWheelRevolutions: wheelRevs,
            lastWheelEventTime: wheelTime,
            hasCrankData: hasCrank,
            cumulativeCrankRevolutions: crankRevs,
            lastCrankEventTime: crankTime
        )
    }
}

struct CSCKinematicsResult: Sendable, Equatable {
    let speedKMH: Double?
    let cadenceRPM: Double?
}

/// Computes instantaneous speed and cadence from cumulative CSC wheel (UInt32) and
/// crank (UInt16) revolutions with 1/1024 s event time wraparound handling and idle timeout.
final class CSCKinematicsTracker {
    var wheelCircumferenceMM: Int
    let idleTimeoutSeconds: TimeInterval

    private var lastWheelRevs: UInt32?
    private var lastWheelTime: UInt16?
    private var lastWheelChangeDate: Date?
    private var lastSpeedKMH: Double?

    private var lastCrankRevs: UInt16?
    private var lastCrankTime: UInt16?
    private var lastCrankChangeDate: Date?
    private var lastCadenceRPM: Double?

    init(wheelCircumferenceMM: Int = 2105, idleTimeoutSeconds: TimeInterval = 4.0) {
        self.wheelCircumferenceMM = wheelCircumferenceMM
        self.idleTimeoutSeconds = idleTimeoutSeconds
    }

    func update(measurement: CSCMeasurement) -> CSCKinematicsResult {
        update(measurement: measurement, at: Date())
    }

    func update(measurement: CSCMeasurement, at timestamp: Date) -> CSCKinematicsResult {
        var speedOut: Double?
        if measurement.hasWheelData,
           let revs = measurement.cumulativeWheelRevolutions,
           let eventTime = measurement.lastWheelEventTime {
            if let prevRevs = lastWheelRevs, let prevTime = lastWheelTime {
                let revDelta = revs &- prevRevs
                let timeDelta = eventTime &- prevTime
                if revDelta > 0 && timeDelta > 0 {
                    let dt = Double(timeDelta) / 1024.0
                    let distanceMeters = Double(revDelta) * (Double(wheelCircumferenceMM) / 1000.0)
                    let kmh = (distanceMeters / dt) * 3.6
                    if kmh.isFinite && kmh >= 0 && kmh < 150.0 {
                        lastSpeedKMH = kmh
                        speedOut = kmh
                    }
                    lastWheelChangeDate = timestamp
                } else if let changed = lastWheelChangeDate,
                          timestamp.timeIntervalSince(changed) >= idleTimeoutSeconds {
                    lastSpeedKMH = 0.0
                    speedOut = 0.0
                } else {
                    speedOut = lastSpeedKMH
                }
            } else {
                lastWheelChangeDate = timestamp
            }
            lastWheelRevs = revs
            lastWheelTime = eventTime
        }

        var cadenceOut: Double?
        if measurement.hasCrankData,
           let revs = measurement.cumulativeCrankRevolutions,
           let eventTime = measurement.lastCrankEventTime {
            if let prevRevs = lastCrankRevs, let prevTime = lastCrankTime {
                let revDelta = revs &- prevRevs
                let timeDelta = eventTime &- prevTime
                if revDelta > 0 && timeDelta > 0 {
                    let dt = Double(timeDelta) / 1024.0
                    let rpm = (Double(revDelta) / dt) * 60.0
                    if rpm.isFinite && rpm >= 0 && rpm < 250.0 {
                        lastCadenceRPM = rpm
                        cadenceOut = rpm
                    }
                    lastCrankChangeDate = timestamp
                } else if let changed = lastCrankChangeDate,
                          timestamp.timeIntervalSince(changed) >= idleTimeoutSeconds {
                    lastCadenceRPM = 0.0
                    cadenceOut = 0.0
                } else {
                    cadenceOut = lastCadenceRPM
                }
            } else {
                lastCrankChangeDate = timestamp
            }
            lastCrankRevs = revs
            lastCrankTime = eventTime
        }

        return CSCKinematicsResult(speedKMH: speedOut, cadenceRPM: cadenceOut)
    }

    func reset() {
        lastWheelRevs = nil
        lastWheelTime = nil
        lastWheelChangeDate = nil
        lastSpeedKMH = nil

        lastCrankRevs = nil
        lastCrankTime = nil
        lastCrankChangeDate = nil
        lastCadenceRPM = nil
    }
}

// MARK: - Virtual Power Curves (Classic Fluid/Magnetic Trainers & Rollers)

struct VirtualPowerCurve: Identifiable, Codable, Equatable, Sendable {
    let id: String
    let name: String
    let brand: String
    let description: String
    let c0: Double
    let c1: Double
    let c2: Double
    let c3: Double

    func watts(forSpeedKMH speedKMH: Double) -> Int {
        guard speedKMH.isFinite, speedKMH > 0.1 else { return 0 }
        let p = c0 + c1 * speedKMH + c2 * speedKMH * speedKMH + c3 * speedKMH * speedKMH * speedKMH
        return max(0, min(2000, Int(p.rounded())))
    }
}

enum VirtualPowerLibrary {
    static let allCurves: [VirtualPowerCurve] = [
        VirtualPowerCurve(
            id: "kurt_kinetic_road_machine",
            name: "Road Machine",
            brand: "Kurt Kinetic",
            description: "Classic progressive fluid resistance curve (~222 W at 30 km/h).",
            c0: 0.0, c1: 3.259, c2: 0.0, c3: 0.00460
        ),
        VirtualPowerCurve(
            id: "saris_fluid2",
            name: "Fluid2",
            brand: "Saris",
            description: "Popular progressive fluid unit (~213 W at 30 km/h).",
            c0: 0.0, c1: 2.800, c2: 0.020, c3: 0.00410
        ),
        VirtualPowerCurve(
            id: "tacx_blue_motion",
            name: "Blue Motion",
            brand: "Tacx",
            description: "Magnetic trainer at mid-resistance setting (~215 W at 30 km/h).",
            c0: 0.0, c1: 5.800, c2: 0.045, c3: 0.0
        ),
        VirtualPowerCurve(
            id: "generic_fluid",
            name: "Generic Fluid Trainer",
            brand: "Generic",
            description: "Balanced cubic fluid curve (~220 W at 30 km/h).",
            c0: 0.0, c1: 3.100, c2: 0.015, c3: 0.00420
        ),
        VirtualPowerCurve(
            id: "generic_magnetic",
            name: "Generic Magnetic Trainer",
            brand: "Generic",
            description: "Progressive magnetic resistance curve (~201 W at 30 km/h).",
            c0: 0.0, c1: 5.200, c2: 0.050, c3: 0.0
        ),
        VirtualPowerCurve(
            id: "indoor_rollers",
            name: "Indoor Rollers",
            brand: "Generic",
            description: "Low-inertia roller resistance curve (~189 W at 30 km/h).",
            c0: 0.0, c1: 4.500, c2: 0.060, c3: 0.0
        ),
        VirtualPowerCurve(
            id: "kurt_kinetic_rock_and_roll",
            name: "Rock and Roll Fluid",
            brand: "Kurt Kinetic",
            description: "Fluid unit on rocking frame (~226 W at 30 km/h).",
            c0: 0.0, c1: 3.350, c2: 0.0, c3: 0.00465
        ),
        VirtualPowerCurve(
            id: "saris_magneto",
            name: "Magneto",
            brand: "Saris",
            description: "Progressive magnetic trainer (~205 W at 30 km/h).",
            c0: 0.0, c1: 3.600, c2: 0.048, c3: 0.00200
        ),
        VirtualPowerCurve(
            id: "tacx_boost",
            name: "Boost (Pos 5)",
            brand: "Garmin Tacx",
            description: "Magnetic trainer at resistance position 5 (~240 W at 30 km/h).",
            c0: 0.0, c1: 6.200, c2: 0.060, c3: 0.0
        ),
        VirtualPowerCurve(
            id: "tacx_blue_matic",
            name: "Blue Matic (Pos 5)",
            brand: "Garmin Tacx",
            description: "Magnetic trainer at resistance position 5 (~198 W at 30 km/h).",
            c0: 0.0, c1: 5.100, c2: 0.050, c3: 0.0
        ),
        VirtualPowerCurve(
            id: "elite_qubo_fluid",
            name: "Qubo Fluid",
            brand: "Elite",
            description: "Progressive fluid resistance unit (~233 W at 30 km/h).",
            c0: 0.0, c1: 2.950, c2: 0.025, c3: 0.00450
        ),
        VirtualPowerCurve(
            id: "elite_novo_force",
            name: "Novo Force (Pos 4)",
            brand: "Elite",
            description: "Magnetic trainer at resistance position 4 (~190 W at 30 km/h).",
            c0: 0.0, c1: 4.900, c2: 0.048, c3: 0.0
        )
    ]

    static func curve(id: String) -> VirtualPowerCurve {
        allCurves.first(where: { $0.id == id })
            ?? allCurves.first(where: { $0.id == "generic_fluid" })
            ?? allCurves[0]
    }

    static func watts(forSpeedKMH speedKMH: Double, curveId: String) -> Int {
        curve(id: curveId).watts(forSpeedKMH: speedKMH)
    }
}

// MARK: - Concept2 PM5 (BikeErg / RowErg / SkiErg)

enum Concept2PM5UUIDs {
    static let service = CBUUID(string: "CE060000-43E5-11E4-916C-0800200C9A66")
    static let generalStatus = CBUUID(string: "CE060031-43E5-11E4-916C-0800200C9A66")
    static let additionalStatus = CBUUID(string: "CE060032-43E5-11E4-916C-0800200C9A66")
}

struct Concept2GeneralStatus: Sendable, Equatable {
    let elapsedTimeSeconds: Double
    let distanceMeters: Double
}

struct Concept2AdditionalStatus: Sendable, Equatable {
    let cadenceRPM: Double
    let paceSecondsPer500m: Double
    let powerWatts: Int
    let heartRateBPM: Int?
}

enum Concept2PM5Protocol {
    /// Parses PM5 General Status (CE060031): bytes 0..2 elapsed (0.01 s), bytes 3..5 distance (0.1 m).
    static func parseGeneralStatus(_ data: Data) -> Concept2GeneralStatus? {
        let bytes = [UInt8](data)
        guard bytes.count >= 6 else { return nil }
        let elapsedRaw = Int(bytes[0]) | (Int(bytes[1]) << 8) | (Int(bytes[2]) << 16)
        let distanceRaw = Int(bytes[3]) | (Int(bytes[4]) << 8) | (Int(bytes[5]) << 16)
        return Concept2GeneralStatus(
            elapsedTimeSeconds: Double(elapsedRaw) * 0.01,
            distanceMeters: Double(distanceRaw) * 0.1
        )
    }

    /// Parses PM5 Additional Status 1 (CE060032):
    /// bytes 0..2 elapsed (0.01 s), bytes 3..4 speed (0.001 m/s), byte 5 stroke/cadence (rpm),
    /// byte 6 heart rate (255 = invalid), bytes 7..8 current pace (0.01 s / 500m).
    /// Power is computed via the official Concept2 formula: P = 2.80 / (pace / 500)^3.
    static func parseAdditionalStatus(_ data: Data) -> Concept2AdditionalStatus? {
        let bytes = [UInt8](data)
        guard bytes.count >= 9 else { return nil }
        let speedMPS = Double(FTMSProtocol.readUInt16LE(bytes, offset: 3)) * 0.001
        let cadence = Double(bytes[5])
        let hrRaw = Int(bytes[6])
        let hr: Int? = (hrRaw > 0 && hrRaw < 250) ? hrRaw : nil
        let paceSec = Double(FTMSProtocol.readUInt16LE(bytes, offset: 7)) * 0.01

        let watts: Int
        if paceSec > 0.0 {
            let speedFromPace = 500.0 / paceSec
            watts = max(0, min(2500, Int((2.80 * speedFromPace * speedFromPace * speedFromPace).rounded())))
        } else if speedMPS > 0.0 {
            watts = max(0, min(2500, Int((2.80 * speedMPS * speedMPS * speedMPS).rounded())))
        } else {
            watts = 0
        }

        return Concept2AdditionalStatus(
            cadenceRPM: cadence,
            paceSecondsPer500m: paceSec,
            powerWatts: watts,
            heartRateBPM: hr
        )
    }
}

// MARK: - Keiser M3i Passive Manufacturer Data Broadcast

struct KeiserM3iBroadcast: Sendable, Equatable {
    let cadenceRPM: Double
    let heartRateBPM: Int?
    let powerWatts: Int
    let calories: Int
    let gear: Int?
    let buildMajor: UInt8
    let buildMinor: UInt8
}

enum KeiserM3iProtocol {
    static let manufacturerCompanyID: UInt16 = 0x0102

    /// Parses Keiser M3i BLE manufacturer advertisement data.
    /// Accepts payloads both with and without the 2-byte LE company ID prefix (0x02, 0x01).
    static func parseManufacturerData(_ data: Data) -> KeiserM3iBroadcast? {
        let bytes = [UInt8](data)
        guard bytes.count >= 12 else { return nil }

        let offset: Int
        if bytes.count >= 14, FTMSProtocol.readUInt16LE(bytes, offset: 0) == manufacturerCompanyID {
            offset = 2
        } else {
            offset = 0
        }
        guard bytes.count >= offset + 12 else { return nil }

        let buildMajor = bytes[offset]
        let buildMinor = bytes[offset + 1]
        let cadenceRaw = FTMSProtocol.readUInt16LE(bytes, offset: offset + 4)
        let hrRaw = FTMSProtocol.readUInt16LE(bytes, offset: offset + 6)
        let power = Int(FTMSProtocol.readUInt16LE(bytes, offset: offset + 8))
        let calories = Int(FTMSProtocol.readUInt16LE(bytes, offset: offset + 10))
        let hr: Int? = (hrRaw > 0 && hrRaw < 2500) ? Int((Double(hrRaw) / 10.0).rounded()) : nil

        let gear: Int?
        if bytes.count > offset + 16, bytes[offset + 16] > 0 {
            gear = Int(bytes[offset + 16])
        } else {
            gear = nil
        }

        return KeiserM3iBroadcast(
            cadenceRPM: Double(cadenceRaw) * 0.1,
            heartRateBPM: hr,
            powerWatts: power,
            calories: calories,
            gear: gear,
            buildMajor: buildMajor,
            buildMinor: buildMinor
        )
    }
}

// MARK: - Elite Sterzo Smart Steering

enum SterzoUUIDs {
    static let service = CBUUID(string: "347B0001-7635-408B-8918-8FF3949CE592")
    static let steeringAngle = CBUUID(string: "347B0030-7635-408B-8918-8FF3949CE592")
    static let controlPoint = CBUUID(string: "347B0031-7635-408B-8918-8FF3949CE592")
    static let challenge = CBUUID(string: "347B0032-7635-408B-8918-8FF3949CE592")
}

enum SterzoProtocol {
    /// Parses Float32 LE steering angle in degrees, clamped to -45...45.
    static func parseSteeringAngle(_ data: Data) -> Double? {
        let bytes = [UInt8](data)
        guard bytes.count >= 4 else { return nil }
        let bits = FTMSProtocol.readUInt32LE(bytes, offset: 0)
        let angle = Double(Float(bitPattern: bits))
        guard angle.isFinite else { return nil }
        return max(-45.0, min(45.0, angle))
    }

    static func activationChallengeResponse() -> Data {
        Data([0x03, 0x10])
    }
}

// MARK: - Zwift Play / Click / Ride Controller

enum ZwiftControllerUUIDs {
    static let service = CBUUID(string: "00000001-19CA-4651-86E5-FA29DCDD09D1")
    static let asyncChar = CBUUID(string: "00000002-19CA-4651-86E5-FA29DCDD09D1")
    static let syncRX = CBUUID(string: "00000003-19CA-4651-86E5-FA29DCDD09D1")
    static let syncTX = CBUUID(string: "00000004-19CA-4651-86E5-FA29DCDD09D1")
}

enum ZwiftControllerEvent: Sendable, Equatable {
    case shiftUp
    case shiftDown
    case steerLeft
    case steerRight
    case buttonPress(UInt8)
    case unknown(Data)
}

enum ZwiftControllerProtocol {
    static func handshake() -> Data {
        Data("RideOn".utf8)
    }

    static func parseEvent(_ data: Data) -> ZwiftControllerEvent {
        let bytes = [UInt8](data)
        guard !bytes.isEmpty else { return .unknown(data) }

        let code: UInt8
        if bytes.count >= 2 && (bytes[0] == 0x23 || bytes[0] == 0x07) {
            code = bytes[1]
        } else if bytes.count == 1 {
            code = bytes[0]
        } else {
            return .unknown(data)
        }

        switch code {
        case 0x01: return .shiftUp
        case 0x02: return .shiftDown
        case 0x03: return .steerLeft
        case 0x04: return .steerRight
        default:
            return bytes.count >= 2 ? .buttonPress(code) : .unknown(data)
        }
    }
}

// MARK: - CORE Body Temperature Sensor (Health Thermometer 0x1809)

enum CoreTempUUIDs {
    static let healthThermometerService = CBUUID(string: "1809")
    static let temperatureMeasurement = CBUUID(string: "2A1C")
}

enum CoreTempProtocol {
    /// Parses IEEE-11073 32-bit FLOAT LE temperature measurement (0x2A1C) with flags byte.
    /// Converts Fahrenheit to Celsius if bit 0 is set and validates physiological range 30...45 C.
    static func parseTemperatureCelsius(_ data: Data) -> Double? {
        let bytes = [UInt8](data)
        guard bytes.count >= 5 else { return nil }

        let isFahrenheit = (bytes[0] & 0x01) != 0
        let raw = FTMSProtocol.readUInt32LE(bytes, offset: 1)
        let unsignedMantissa = raw & 0x00FF_FFFF
        // Reject IEEE-11073 special values: NaN, NRes, +INF, -INF, RFU
        switch unsignedMantissa {
        case 0x007F_FFFF, 0x0080_0000, 0x007F_FFFE, 0x0080_0002, 0x0080_0001:
            return nil
        default:
            break
        }

        let mantissa: Int32
        if (unsignedMantissa & 0x0080_0000) != 0 {
            mantissa = Int32(bitPattern: unsignedMantissa | 0xFF00_0000)
        } else {
            mantissa = Int32(unsignedMantissa)
        }
        let exponent = Int8(bitPattern: bytes[4])
        var temp = Double(mantissa) * pow(10.0, Double(exponent))
        if isFahrenheit {
            temp = (temp - 32.0) * 5.0 / 9.0
        }

        guard temp.isFinite, temp >= 30.0, temp <= 45.0 else { return nil }
        return temp
    }
}

// MARK: - Standard BLE Helpers (Battery / Device Information Service)

enum BLEStandardHelpers {
    static func parseBatteryLevel(_ data: Data) -> Int? {
        guard let raw = data.first, raw <= 100 else { return nil }
        return Int(raw)
    }

    static func parseUTF8String(_ data: Data) -> String? {
        let cleaned = data.split(separator: 0x00, omittingEmptySubsequences: true)
        guard let first = cleaned.first,
              let string = String(data: Data(first), encoding: .utf8)?
                .trimmingCharacters(in: .whitespacesAndNewlines),
              !string.isEmpty else {
            return nil
        }
        return string
    }
}
