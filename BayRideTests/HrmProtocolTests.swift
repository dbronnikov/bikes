import XCTest
@testable import BayRide

final class HrmProtocolTests: XCTestCase {
    func testParseHeartRate8BitBasic() {
        let data = Data([0x00, 152])
        XCTAssertEqual(HRMProtocol.parseHeartRateMeasurement(data), 152)

        let detailed = HRMProtocol.parseDetailedMeasurement(data)
        XCTAssertEqual(detailed?.bpm, 152)
        XCTAssertEqual(detailed?.sensorContactSupported, false)
        XCTAssertEqual(detailed?.sensorContactDetected, false)
        XCTAssertNil(detailed?.energyExpendedKJ)
        XCTAssertEqual(detailed?.rrIntervalsMS, [])
    }

    func testParseHeartRate16BitWithContactEnergyAndRRIntervals() {
        // Flags: 0x01 (16-bit) | 0x04 (contact supported) | 0x02 (contact detected) | 0x08 (energy) | 0x10 (RR) = 0x1F
        // BPM = 178 (0x00B2)
        // Energy = 420 kJ (0x01A4)
        // RR = 1024 (1000.0 ms), 512 (500.0 ms)
        let bytes: [UInt8] = [
            0x1F,
            0xB2, 0x00,
            0xA4, 0x01,
            0x00, 0x04,
            0x00, 0x02
        ]
        let parsed = HRMProtocol.parseDetailedMeasurement(Data(bytes))
        XCTAssertNotNil(parsed)
        XCTAssertEqual(parsed?.bpm, 178)
        XCTAssertEqual(parsed?.sensorContactSupported, true)
        XCTAssertEqual(parsed?.sensorContactDetected, true)
        XCTAssertEqual(parsed?.energyExpendedKJ, 420)
        XCTAssertEqual(parsed?.rrIntervalsMS.count, 2)
        XCTAssertEqual(parsed?.rrIntervalsMS[0] ?? 0, 1000.0, accuracy: 0.01)
        XCTAssertEqual(parsed?.rrIntervalsMS[1] ?? 0, 500.0, accuracy: 0.01)
    }

    func testParseHeartRateContactLostAndOutOfRangeRejected() {
        // Contact supported (0x04) but NOT detected
        let lost = HRMProtocol.parseDetailedMeasurement(Data([0x04, 140]))
        XCTAssertEqual(lost?.sensorContactSupported, true)
        XCTAssertEqual(lost?.sensorContactDetected, false)

        // Zero and >= 250 rejected, truncated rejected
        XCTAssertNil(HRMProtocol.parseHeartRateMeasurement(Data([0x00, 0])))
        XCTAssertNil(HRMProtocol.parseHeartRateMeasurement(Data([0x01, 0xFA, 0x00])))
        XCTAssertNil(HRMProtocol.parseHeartRateMeasurement(Data([0x01, 140])))
        XCTAssertNil(HRMProtocol.parseHeartRateMeasurement(Data([0x00])))
    }

    func testParseBodySensorLocation() {
        XCTAssertEqual(HRMProtocol.parseBodySensorLocation(Data([1])), .chest)
        XCTAssertEqual(HRMProtocol.parseBodySensorLocation(Data([2])), .wrist)
        XCTAssertEqual(HRMProtocol.parseBodySensorLocation(Data([5])), .earLobe)
        XCTAssertNil(HRMProtocol.parseBodySensorLocation(Data([99])))
        XCTAssertNil(HRMProtocol.parseBodySensorLocation(Data()))
    }

    func testComputeRMSSDFiltersPhysiologicalRange() {
        // Valid diffs: 20, -20, 20 -> sqrt((400+400+400)/3) = 20.0 ms
        let rmssd = HRMProtocol.computeRMSSD(rrIntervalsMS: [800, 820, 800, 820, 150, 2500])
        XCTAssertNotNil(rmssd)
        XCTAssertEqual(rmssd ?? 0, 20.0, accuracy: 0.001)

        // Fewer than 2 valid samples -> nil
        XCTAssertNil(HRMProtocol.computeRMSSD(rrIntervalsMS: [800, 120, 2600]))
        XCTAssertNil(HRMProtocol.computeRMSSD(rrIntervalsMS: []))
    }
}
