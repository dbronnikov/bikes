import XCTest
@testable import BayRide

final class FTMSProtocolTests: XCTestCase {
    func testParseIndoorBikeDataWithSpeedPresent() {
        // Flags: Bit 0 = 0 (Instantaneous Speed PRESENT), Bit 2 = 1 (Cadence), Bit 6 = 1 (Power), Bit 9 = 1 (HR)
        let flags: UInt16 = 0x0004 | 0x0040 | 0x0200
        var bytes: [UInt8] = []
        bytes.append(UInt8(flags & 0xFF))
        bytes.append(UInt8((flags >> 8) & 0xFF))
        // Speed: 32.50 km/h => 3250 (0x0CB2)
        bytes.append(0xB2); bytes.append(0x0C)
        // Cadence: 92.5 rpm => 185 (0x00B9)
        bytes.append(0xB9); bytes.append(0x00)
        // Power: 265 W (0x0109)
        bytes.append(0x09); bytes.append(0x01)
        // Heart Rate: 158 bpm
        bytes.append(158)

        let parsed = FTMSProtocol.parseIndoorBikeData(Data(bytes))
        XCTAssertNotNil(parsed)
        XCTAssertEqual(parsed!.instantaneousSpeedKMH!, 32.50, accuracy: 0.001)
        XCTAssertEqual(parsed!.instantaneousCadenceRPM!, 92.5, accuracy: 0.001)
        XCTAssertEqual(parsed!.instantaneousPowerWatts, 265)
        XCTAssertEqual(parsed!.heartRateBPM, 158)
    }

    func testParseIndoorBikeDataWithSpeedAbsentAndOptionalIntermediateFields() {
        // Flags: Bit 0 = 1 (Speed ABSENT), Bit 1 (Avg Speed), Bit 2 (Cadence), Bit 4 (Distance 3B),
        // Bit 5 (Resistance 2B), Bit 6 (Power 2B), Bit 8 (Energy 5B), Bit 9 (HR 1B)
        let flags: UInt16 = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020 | 0x0040 | 0x0100 | 0x0200
        var bytes: [UInt8] = [UInt8(flags & 0xFF), UInt8((flags >> 8) & 0xFF)]
        // Avg speed: 28.00 km/h => 2800
        bytes.append(contentsOf: [0xF0, 0x0A])
        // Cadence: 85.0 rpm => 170
        bytes.append(contentsOf: [0xAA, 0x00])
        // Total distance: 12,345 m (0x003039) LE
        bytes.append(contentsOf: [0x39, 0x30, 0x00])
        // Resistance: 42
        bytes.append(contentsOf: [42, 0x00])
        // Power: 210 W (0x00D2)
        bytes.append(contentsOf: [0xD2, 0x00])
        // Energy: 5 dummy bytes
        bytes.append(contentsOf: [100, 0, 50, 0, 1])
        // Heart Rate: 144 bpm
        bytes.append(144)

        let parsed = FTMSProtocol.parseIndoorBikeData(Data(bytes))
        XCTAssertNotNil(parsed)
        XCTAssertNil(parsed!.instantaneousSpeedKMH)
        XCTAssertEqual(parsed!.averageSpeedKMH!, 28.00, accuracy: 0.001)
        XCTAssertEqual(parsed!.instantaneousCadenceRPM!, 85.0, accuracy: 0.001)
        XCTAssertEqual(parsed!.totalDistanceMeters, 12_345)
        XCTAssertEqual(parsed!.resistanceLevel, 42)
        XCTAssertEqual(parsed!.instantaneousPowerWatts, 210)
        XCTAssertEqual(parsed!.heartRateBPM, 144)
    }

    func testParseIndoorBikeDataTruncatedPacketDoesNotCrash() {
        XCTAssertNil(FTMSProtocol.parseIndoorBikeData(Data([0x00])))
        let truncated = FTMSProtocol.parseIndoorBikeData(Data([0x40, 0x00, 0x10]))
        XCTAssertNotNil(truncated)
        XCTAssertNil(truncated?.instantaneousPowerWatts)
    }

    func testControlPointEncoders() {
        XCTAssertEqual([UInt8](FTMSProtocol.requestControl()), [0x00])
        XCTAssertEqual([UInt8](FTMSProtocol.startOrResume()), [0x07])
        XCTAssertEqual([UInt8](FTMSProtocol.setTargetPower(watts: 250)), [0x05, 0xFA, 0x00])

        // Simulation: wind 0, grade +12.5%, crr 0.0040 (40), cw 0.51 (51)
        let sim = [UInt8](FTMSProtocol.setIndoorBikeSimulation(
            windSpeedMPS: 0.0,
            gradePercent: 12.5,
            crr: 0.0040,
            cw: 0.51
        ))
        XCTAssertEqual(sim.count, 7)
        XCTAssertEqual(sim[0], 0x11)
        XCTAssertEqual(FTMSProtocol.readInt16LE(sim, offset: 1), 0)
        XCTAssertEqual(FTMSProtocol.readInt16LE(sim, offset: 3), 1250)
        XCTAssertEqual(sim[5], 40)
        XCTAssertEqual(sim[6], 51)

        // Grade clamping: -22% => -1500, +28% => +2000
        let minSim = [UInt8](FTMSProtocol.setIndoorBikeSimulation(gradePercent: -22.0))
        XCTAssertEqual(FTMSProtocol.readInt16LE(minSim, offset: 3), -1500)
        let maxSim = [UInt8](FTMSProtocol.setIndoorBikeSimulation(gradePercent: 28.0))
        XCTAssertEqual(FTMSProtocol.readInt16LE(maxSim, offset: 3), 2000)
    }

    func testParseControlResponseAndCPS() {
        let resp = FTMSProtocol.parseControlResponse(Data([0x80, 0x00, 0x01]))
        XCTAssertEqual(resp?.requestOpCode, 0x00)
        XCTAssertTrue(resp?.isSuccess == true)

        // CPS: flags Bit 5 = crank data present, power = 300W (0x012C), revs = 10, time = 2048
        let cpsData = Data([0x20, 0x00, 0x2C, 0x01, 0x0A, 0x00, 0x00, 0x08])
        let cps = FTMSProtocol.parseCyclingPowerMeasurement(cpsData)
        XCTAssertEqual(cps?.instantaneousPowerWatts, 300)
        XCTAssertEqual(cps?.cumulativeCrankRevolutions, 10)
        XCTAssertEqual(cps?.lastCrankEventTime, 2048)
    }

    func testHRMProtocol8BitAnd16Bit() {
        XCTAssertEqual(HRMProtocol.parseHeartRateMeasurement(Data([0x00, 152])), 152)
        XCTAssertEqual(HRMProtocol.parseHeartRateMeasurement(Data([0x01, 0xA2, 0x00])), 162)
        XCTAssertNil(HRMProtocol.parseHeartRateMeasurement(Data([0x00])))
    }
}
