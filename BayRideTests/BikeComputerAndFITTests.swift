import XCTest
@testable import BayRide

final class BikeComputerAndFITTests: XCTestCase {

    // MARK: - BikeComputerBridge Packet Encoders

    func testCyclingPowerPacketRoundTripWithBalanceAndCrank() throws {
        let packet = BikeComputerBridge.encodeCyclingPowerPacket(
            watts: 312,
            leftRightBalancePercent: 48.5,
            crankRevolutions: 1234,
            crankEventTime1024: 45_678
        )
        let parsed = try XCTUnwrap(FTMSProtocol.parseCyclingPowerMeasurement(packet))
        XCTAssertEqual(parsed.instantaneousPowerWatts, 312)
        XCTAssertEqual(try XCTUnwrap(parsed.pedalPowerBalancePercent), 48.5, accuracy: 0.01)
        XCTAssertEqual(parsed.cumulativeCrankRevolutions, 1234)
        XCTAssertEqual(parsed.lastCrankEventTime, 45_678)
    }

    func testCyclingPowerPacketPowerOnly() throws {
        let packet = BikeComputerBridge.encodeCyclingPowerPacket(watts: 205)
        XCTAssertEqual(packet.count, 4)
        let parsed = try XCTUnwrap(FTMSProtocol.parseCyclingPowerMeasurement(packet))
        XCTAssertEqual(parsed.instantaneousPowerWatts, 205)
        XCTAssertNil(parsed.pedalPowerBalancePercent)
        XCTAssertNil(parsed.cumulativeCrankRevolutions)
        XCTAssertNil(parsed.lastCrankEventTime)
    }

    func testCyclingPowerPacketClampsNegativeWatts() throws {
        let packet = BikeComputerBridge.encodeCyclingPowerPacket(watts: -50)
        let parsed = try XCTUnwrap(FTMSProtocol.parseCyclingPowerMeasurement(packet))
        XCTAssertEqual(parsed.instantaneousPowerWatts, 0)
    }

    func testCSCPacketRoundTripWheelAndCrank() throws {
        let packet = BikeComputerBridge.encodeCSCPacket(
            wheelRevolutions: 98_765,
            wheelEventTime1024: 2048,
            crankRevolutions: 4321,
            crankEventTime1024: 1024
        )
        XCTAssertEqual(packet.count, 11)
        let parsed = try XCTUnwrap(CSCProtocol.parseMeasurement(packet))
        XCTAssertTrue(parsed.hasWheelData)
        XCTAssertEqual(parsed.cumulativeWheelRevolutions, 98_765)
        XCTAssertEqual(parsed.lastWheelEventTime, 2048)
        XCTAssertTrue(parsed.hasCrankData)
        XCTAssertEqual(parsed.cumulativeCrankRevolutions, 4321)
        XCTAssertEqual(parsed.lastCrankEventTime, 1024)
    }

    func testCSCPacketWheelOnly() throws {
        let packet = BikeComputerBridge.encodeCSCPacket(
            wheelRevolutions: 500,
            wheelEventTime1024: 10_000,
            crankRevolutions: nil,
            crankEventTime1024: nil
        )
        XCTAssertEqual(packet.count, 7)
        let parsed = try XCTUnwrap(CSCProtocol.parseMeasurement(packet))
        XCTAssertTrue(parsed.hasWheelData)
        XCTAssertEqual(parsed.cumulativeWheelRevolutions, 500)
        XCTAssertEqual(parsed.lastWheelEventTime, 10_000)
        XCTAssertFalse(parsed.hasCrankData)
        XCTAssertNil(parsed.cumulativeCrankRevolutions)
    }

    func testCSCPacketCrankOnly() throws {
        let packet = BikeComputerBridge.encodeCSCPacket(
            wheelRevolutions: nil,
            wheelEventTime1024: nil,
            crankRevolutions: 88,
            crankEventTime1024: 3000
        )
        XCTAssertEqual(packet.count, 5)
        let parsed = try XCTUnwrap(CSCProtocol.parseMeasurement(packet))
        XCTAssertFalse(parsed.hasWheelData)
        XCTAssertTrue(parsed.hasCrankData)
        XCTAssertEqual(parsed.cumulativeCrankRevolutions, 88)
        XCTAssertEqual(parsed.lastCrankEventTime, 3000)
    }

    func testHeartRatePacketRoundTrip() throws {
        let packet8 = BikeComputerBridge.encodeHeartRatePacket(bpm: 162)
        XCTAssertEqual(packet8.count, 2)
        XCTAssertEqual(HRMProtocol.parseHeartRateMeasurement(packet8), 162)

        let packetLow = BikeComputerBridge.encodeHeartRatePacket(bpm: 54)
        XCTAssertEqual(HRMProtocol.parseHeartRateMeasurement(packetLow), 54)
    }

    // MARK: - FIT Course Encode / Decode Round-Trip

    func testEncodeAndDecodeCourseRoundTrip() throws {
        let coords: [(Double, Double, Double)] = [
            (37.83240, -122.48000, 80.0),
            (37.83180, -122.48200, 95.0),
            (37.83110, -122.48400, 112.0),
            (37.83040, -122.48600, 128.0),
            (37.82950, -122.48820, 145.0)
        ]

        var cumulativeDist = 0.0
        var routePoints: [RoutePoint] = []
        for i in 0..<coords.count {
            if i > 0 {
                cumulativeDist += RouteEngine.haversineMeters(
                    lat1: coords[i - 1].0, lon1: coords[i - 1].1,
                    lat2: coords[i].0, lon2: coords[i].1
                )
            }
            routePoints.append(RoutePoint(
                latitude: coords[i].0,
                longitude: coords[i].1,
                elevationMeters: coords[i].2,
                distanceMeters: cumulativeDist,
                gradePercent: i == 0 ? 0.0 : 8.0,
                headingDegrees: 245.0
            ))
        }

        let sourceRoute = TrailRoute(
            id: "hawk_hill_test",
            name: "Hawk Hill Test Course",
            region: "Marin Headlands",
            subtitle: "Test climb",
            description: "Synthetic FIT course round-trip test.",
            difficulty: .moderate,
            surfaceType: .pavedSmooth,
            elevationSource: "Test",
            totalDistanceMeters: cumulativeDist,
            totalElevationGainMeters: 65.0,
            totalElevationLossMeters: 0.0,
            maxGradePercent: 8.0,
            averageGradePercent: 7.8,
            isCustom: false,
            points: routePoints
        )

        let fitData = FITFileEncoder.encodeCourse(route: sourceRoute)

        let summary = try FITFileDecoder.inspectMetadata(data: fitData)
        XCTAssertEqual(summary.fileType, 6)
        XCTAssertEqual(summary.courseName, "Hawk Hill Test Course")
        XCTAssertEqual(summary.recordCount, coords.count)

        let decodedRoute = try FITFileDecoder.parseRoute(data: fitData)
        XCTAssertEqual(decodedRoute.name, "Hawk Hill Test Course")
        XCTAssertEqual(decodedRoute.points.count, coords.count)
        XCTAssertEqual(decodedRoute.totalDistanceMeters, cumulativeDist, accuracy: 2.0)

        for i in 0..<coords.count {
            XCTAssertEqual(decodedRoute.points[i].latitude, coords[i].0, accuracy: 0.0001)
            XCTAssertEqual(decodedRoute.points[i].longitude, coords[i].1, accuracy: 0.0001)
            XCTAssertEqual(decodedRoute.points[i].elevationMeters, coords[i].2, accuracy: 15.0)
        }
        XCTAssertGreaterThan(decodedRoute.totalElevationGainMeters, 40.0)
    }

    // MARK: - FIT Activity with device_info (Global 23)

    func testEncodeActivityWithConnectedDevicesEmitsDeviceInfo() throws {
        let start = Date(timeIntervalSince1970: 1_750_000_000)
        let s1 = TelemetrySample(
            timestamp: start,
            elapsedSeconds: 0,
            latitude: 37.8324,
            longitude: -122.4800,
            elevationMeters: 80.0,
            distanceMeters: 0.0,
            speedMetersPerSecond: 6.0,
            powerWatts: 220,
            cadenceRPM: 86,
            heartRateBPM: 148,
            gradePercent: 5.0,
            commandedTiltPercent: 5.0,
            caloriesAccumulated: 0
        )
        let s2 = TelemetrySample(
            timestamp: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            latitude: 37.8318,
            longitude: -122.4810,
            elevationMeters: 86.0,
            distanceMeters: 60.0,
            speedMetersPerSecond: 6.0,
            powerWatts: 240,
            cadenceRPM: 88,
            heartRateBPM: 152,
            gradePercent: 6.0,
            commandedTiltPercent: 6.0,
            caloriesAccumulated: 2.5
        )
        let devices: [RecordedDeviceMetadata] = [
            RecordedDeviceMetadata(
                id: "dev-bike",
                name: "Wahoo KICKR BIKE PRO",
                category: .smartBike,
                protocolUsed: .ftms,
                manufacturer: "Wahoo Fitness",
                model: "KICKR BIKE PRO",
                firmwareVersion: "1.4.2",
                batteryPercent: nil,
                fitManufacturerID: 32
            ),
            RecordedDeviceMetadata(
                id: "dev-hrm",
                name: "Polar H10",
                category: .heartRateMonitor,
                protocolUsed: .hrm,
                manufacturer: "Polar",
                model: "H10",
                firmwareVersion: "3.1",
                batteryPercent: 85,
                fitManufacturerID: 123
            )
        ]

        let ride = RideRecord(
            id: UUID(),
            routeId: "hawk_hill",
            routeName: "Hawk Hill",
            workoutName: nil,
            startDate: start,
            endDate: start.addingTimeInterval(10),
            elapsedSeconds: 10,
            movingSeconds: 10,
            totalDistanceMeters: 60.0,
            totalElevationGainMeters: 6.0,
            totalElevationLossMeters: 0.0,
            averagePowerWatts: 230,
            maxPowerWatts: 240,
            normalizedPowerWatts: 231,
            averageCadenceRPM: 87,
            maxCadenceRPM: 88,
            averageHeartRateBPM: 150,
            maxHeartRateBPM: 152,
            averageSpeedMPS: 6.0,
            maxSpeedMPS: 6.0,
            totalCalories: 2.5,
            intensityFactor: 0.92,
            tss: 0.2,
            samples: [s1, s2],
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: false,
            primaryDeviceName: "Wahoo KICKR BIKE PRO",
            primaryDeviceManufacturer: "Wahoo Fitness",
            primaryDeviceModel: "KICKR BIKE PRO",
            connectedDevices: devices
        )

        let fitData = FITFileEncoder.encode(ride: ride)
        let summary = try FITFileDecoder.inspectMetadata(data: fitData)
        XCTAssertEqual(summary.fileType, 4)
        XCTAssertEqual(summary.recordCount, 2)
        XCTAssertEqual(summary.deviceInfoCount, 2)
        XCTAssertEqual(summary.sport, 2)
        XCTAssertEqual(summary.subSport, 58)
        XCTAssertEqual(try XCTUnwrap(summary.totalDistanceMeters), 60.0, accuracy: 0.1)
        XCTAssertEqual(try XCTUnwrap(summary.totalAscentMeters), 6.0, accuracy: 0.5)
    }

    // MARK: - FIT Decoder Error Handling

    func testDecoderRejectsCorruptedCRC() throws {
        let route = TrailRoute(
            id: "crc_test",
            name: "CRC Test",
            region: "Bay Area",
            subtitle: "",
            description: "",
            difficulty: .easy,
            surfaceType: .pavedSmooth,
            elevationSource: nil,
            totalDistanceMeters: 150,
            totalElevationGainMeters: 10,
            totalElevationLossMeters: 0,
            maxGradePercent: 5,
            averageGradePercent: 5,
            isCustom: false,
            points: [
                RoutePoint(latitude: 37.80, longitude: -122.40, elevationMeters: 10, distanceMeters: 0, gradePercent: 0, headingDegrees: 90),
                RoutePoint(latitude: 37.80, longitude: -122.3983, elevationMeters: 20, distanceMeters: 150, gradePercent: 5, headingDegrees: 90)
            ]
        )
        var corrupted = FITFileEncoder.encodeCourse(route: route)
        corrupted[corrupted.count - 1] ^= 0xFF

        XCTAssertThrowsError(try FITFileDecoder.inspectMetadata(data: corrupted)) { error in
            XCTAssertEqual(error as? FITDecoderError, .crcMismatch)
        }
    }

    func testDecoderRejectsTruncatedAndInvalidFiles() {
        XCTAssertThrowsError(try FITFileDecoder.inspectMetadata(data: Data([0x0E, 0x20, 0x00]))) { error in
            XCTAssertEqual(error as? FITDecoderError, .tooShort)
        }

        var badSig = Data(repeating: 0, count: 20)
        badSig[0] = 14
        badSig[8] = 0x58 // 'X'
        badSig[9] = 0x59 // 'Y'
        badSig[10] = 0x5A // 'Z'
        badSig[11] = 0x51 // 'Q'
        XCTAssertThrowsError(try FITFileDecoder.inspectMetadata(data: badSig)) { error in
            XCTAssertEqual(error as? FITDecoderError, .invalidSignature)
        }

        var truncatedPayload = Data(repeating: 0, count: 20)
        truncatedPayload[0] = 14
        truncatedPayload[4] = 100 // claims 100 payload bytes
        truncatedPayload[8] = UInt8(ascii: ".")
        truncatedPayload[9] = UInt8(ascii: "F")
        truncatedPayload[10] = UInt8(ascii: "I")
        truncatedPayload[11] = UInt8(ascii: "T")
        XCTAssertThrowsError(try FITFileDecoder.inspectMetadata(data: truncatedPayload)) { error in
            XCTAssertEqual(error as? FITDecoderError, .tooShort)
        }
    }
}
