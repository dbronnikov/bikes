import XCTest
@testable import BayRide

final class FITFileEncoderTests: XCTestCase {
    private struct DecodedMessage {
        let globalMessageNum: UInt16
        let fields: [UInt8: Data]
    }

    private struct FieldSpec {
        let num: UInt8
        let size: Int
        let baseType: UInt8
    }

    private struct DefSpec {
        let globalMessageNum: UInt16
        let fields: [FieldSpec]
    }

    func testEncodeAndDecodeRoundtripWithValidCRCs() throws {
        let start = Date(timeIntervalSince1970: 1_750_000_000)
        let s1 = TelemetrySample(
            timestamp: start,
            elapsedSeconds: 0,
            latitude: 37.8324,
            longitude: -122.4800,
            elevationMeters: 80.0,
            distanceMeters: 0.0,
            speedMetersPerSecond: 6.5,
            powerWatts: 245,
            cadenceRPM: 88,
            heartRateBPM: 152,
            gradePercent: 6.2,
            commandedTiltPercent: 6.2,
            caloriesAccumulated: 0
        )
        let s2 = TelemetrySample(
            timestamp: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            latitude: 37.8295,
            longitude: -122.4892,
            elevationMeters: 140.0,
            distanceMeters: 65.0,
            speedMetersPerSecond: 7.2,
            powerWatts: 290,
            cadenceRPM: 92,
            heartRateBPM: 164,
            gradePercent: 8.5,
            commandedTiltPercent: 8.5,
            caloriesAccumulated: 3.0
        )
        let ride = RideRecord(
            id: UUID(),
            routeId: "hawk_hill",
            routeName: "Hawk Hill Climb",
            workoutName: nil,
            startDate: start,
            endDate: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            movingSeconds: 10,
            totalDistanceMeters: 65.0,
            totalElevationGainMeters: 60.0,
            totalElevationLossMeters: 0.0,
            averagePowerWatts: 268,
            maxPowerWatts: 290,
            normalizedPowerWatts: 271,
            averageCadenceRPM: 90,
            maxCadenceRPM: 92,
            averageHeartRateBPM: 158,
            maxHeartRateBPM: 164,
            averageSpeedMPS: 6.85,
            maxSpeedMPS: 7.2,
            totalCalories: 3.0,
            intensityFactor: 1.08,
            tss: 0.3,
            samples: [s1, s2],
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: false
        )

        let data = FITFileEncoder.encode(ride: ride)
        let bytes = [UInt8](data)
        XCTAssertGreaterThan(bytes.count, 16)

        // 1. Validate 14-byte header and header CRC-16
        XCTAssertEqual(bytes[0], 14)
        XCTAssertEqual(bytes[1], FITFileEncoder.protocolVersion)
        XCTAssertEqual(String(bytes: bytes[8..<12], encoding: .ascii), ".FIT")
        let dataSize = Int(readUInt32LE(bytes, offset: 4))
        XCTAssertEqual(bytes.count, 14 + dataSize + 2)

        let expectedHeaderCRC = FITFileEncoder.crc16(bytes[0..<12])
        let actualHeaderCRC = readUInt16LE(bytes, offset: 12)
        XCTAssertEqual(actualHeaderCRC, expectedHeaderCRC, "Header CRC-16 mismatch")

        // 2. Validate trailing file CRC-16
        let expectedFileCRC = FITFileEncoder.crc16(bytes[0..<(14 + dataSize)])
        let actualFileCRC = readUInt16LE(bytes, offset: 14 + dataSize)
        XCTAssertEqual(actualFileCRC, expectedFileCRC, "File CRC-16 mismatch")

        // 3. Decode all definition & data messages
        let messages = try decodeMessages(Array(bytes[14..<(14 + dataSize)]))
        let globalIDs = Set(messages.map(\.globalMessageNum))
        XCTAssertEqual(globalIDs, Set([0, 49, 21, 20, 19, 18, 34]))

        // 4. Verify record message (Global 20) roundtrip
        let records = messages.filter { $0.globalMessageNum == 20 }
        XCTAssertEqual(records.count, 2)
        let r0 = records[0].fields
        let latDeg = Double(readInt32LE([UInt8](r0[0]!), offset: 0)) * 180.0 / 2_147_483_648.0
        let lonDeg = Double(readInt32LE([UInt8](r0[1]!), offset: 0)) * 180.0 / 2_147_483_648.0
        XCTAssertEqual(latDeg, s1.latitude, accuracy: 0.0001)
        XCTAssertEqual(lonDeg, s1.longitude, accuracy: 0.0001)
        XCTAssertEqual(r0[3]![0], 152) // HR
        XCTAssertEqual(r0[4]![0], 88)  // Cadence
        XCTAssertEqual(readUInt16LE([UInt8](r0[7]!), offset: 0), 245) // Power
        XCTAssertEqual(Double(readUInt16LE([UInt8](r0[2]!), offset: 0)) / 5.0 - 500.0, 80.0, accuracy: 0.25) // Altitude
        XCTAssertEqual(Double(readUInt16LE([UInt8](r0[6]!), offset: 0)) / 1000.0, 6.5, accuracy: 0.01) // Speed

        let r1 = records[1].fields
        XCTAssertEqual(Double(readUInt32LE([UInt8](r1[5]!), offset: 0)) / 100.0, 65.0, accuracy: 0.05) // Distance

        // 5. Verify lap message (Global 19): avg_power=19, max_power=20, total_ascent=21, total_descent=22
        let lap = try XCTUnwrap(messages.first { $0.globalMessageNum == 19 }?.fields)
        XCTAssertEqual(readUInt16LE([UInt8](lap[19]!), offset: 0), 268)
        XCTAssertEqual(readUInt16LE([UInt8](lap[20]!), offset: 0), 290)
        XCTAssertEqual(readUInt16LE([UInt8](lap[21]!), offset: 0), 60)
        XCTAssertEqual(readUInt16LE([UInt8](lap[22]!), offset: 0), 0)

        // 6. Verify session message (Global 18): sport=2, sub_sport=58, avg_power=20, max_power=21, total_ascent=22, total_descent=23
        let session = try XCTUnwrap(messages.first { $0.globalMessageNum == 18 }?.fields)
        XCTAssertEqual(session[5]![0], 2)   // cycling
        XCTAssertEqual(session[6]![0], 58)  // virtual_activity
        XCTAssertEqual(readUInt16LE([UInt8](session[20]!), offset: 0), 268)
        XCTAssertEqual(readUInt16LE([UInt8](session[21]!), offset: 0), 290)
        XCTAssertEqual(readUInt16LE([UInt8](session[22]!), offset: 0), 60)
        XCTAssertEqual(readUInt16LE([UInt8](session[23]!), offset: 0), 0)
        XCTAssertEqual(readUInt16LE([UInt8](session[34]!), offset: 0), 271)
    }

    // MARK: - Minimal FIT Binary Decoder Helper

    private func decodeMessages(_ bytes: [UInt8]) throws -> [DecodedMessage] {
        var defs: [UInt8: DefSpec] = [:]
        var out: [DecodedMessage] = []
        var offset = 0

        while offset < bytes.count {
            let header = bytes[offset]
            offset += 1
            let local = header & 0x0F
            let isDefinition = (header & 0x40) != 0
            if isDefinition {
                offset += 1 // reserved
                let arch = bytes[offset]
                XCTAssertEqual(arch, 0, "Expected little-endian architecture")
                offset += 1
                let global = readUInt16LE(bytes, offset: offset)
                offset += 2
                let count = Int(bytes[offset])
                offset += 1
                var fields: [FieldSpec] = []
                for _ in 0..<count {
                    fields.append(FieldSpec(
                        num: bytes[offset],
                        size: Int(bytes[offset + 1]),
                        baseType: bytes[offset + 2]
                    ))
                    offset += 3
                }
                defs[local] = DefSpec(globalMessageNum: global, fields: fields)
            } else {
                let def = try XCTUnwrap(defs[local], "Missing definition for local message \(local)")
                var fieldMap: [UInt8: Data] = [:]
                for f in def.fields {
                    let slice = Data(bytes[offset..<(offset + f.size)])
                    fieldMap[f.num] = slice
                    offset += f.size
                }
                out.append(DecodedMessage(globalMessageNum: def.globalMessageNum, fields: fieldMap))
            }
        }
        return out
    }

    private func readUInt16LE(_ bytes: [UInt8], offset: Int) -> UInt16 {
        UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
    }

    private func readUInt32LE(_ bytes: [UInt8], offset: Int) -> UInt32 {
        UInt32(bytes[offset])
            | (UInt32(bytes[offset + 1]) << 8)
            | (UInt32(bytes[offset + 2]) << 16)
            | (UInt32(bytes[offset + 3]) << 24)
    }

    private func readInt32LE(_ bytes: [UInt8], offset: Int) -> Int32 {
        Int32(bitPattern: readUInt32LE(bytes, offset: offset))
    }
}
