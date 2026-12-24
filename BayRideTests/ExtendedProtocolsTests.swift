import XCTest
@testable import BayRide

final class ExtendedProtocolsTests: XCTestCase {
    // MARK: - FTMS Extended Features, Ranges, Status, Control, Enhanced CPS

    func testFTMSFeatureSetParsing() {
        // Machine: cadence(1) | totalDistance(2) | inclination(3) | resistance(7) | HR(10) | power(14)
        let machine: UInt32 = (1 << 1) | (1 << 2) | (1 << 3) | (1 << 7) | (1 << 10) | (1 << 14)
        // Target: resistance(2) | power(3) | indoorBikeSim(13) | wheelCirc(14) | spinDown(15)
        let target: UInt32 = (1 << 2) | (1 << 3) | (1 << 13) | (1 << 14) | (1 << 15)
        var bytes: [UInt8] = []
        for shift in [0, 8, 16, 24] { bytes.append(UInt8((machine >> shift) & 0xFF)) }
        for shift in [0, 8, 16, 24] { bytes.append(UInt8((target >> shift) & 0xFF)) }

        let set = FTMSProtocol.parseFitnessMachineFeature(Data(bytes))
        XCTAssertNotNil(set)
        XCTAssertTrue(set!.supportsCadence)
        XCTAssertTrue(set!.supportsTotalDistance)
        XCTAssertTrue(set!.supportsInclination)
        XCTAssertTrue(set!.supportsResistanceLevel)
        XCTAssertTrue(set!.supportsHeartRateMeasurement)
        XCTAssertTrue(set!.supportsPowerMeasurement)
        XCTAssertTrue(set!.supportsResistanceTarget)
        XCTAssertTrue(set!.supportsPowerTarget)
        XCTAssertTrue(set!.supportsIndoorBikeSimulation)
        XCTAssertTrue(set!.supportsWheelCircumference)
        XCTAssertTrue(set!.supportsSpinDown)

        XCTAssertNil(FTMSProtocol.parseFitnessMachineFeature(Data([0, 1, 2])))
    }

    func testFTMSRangesParsing() {
        // Inclination: -15.0% (-150), +20.0% (200), 0.5% (5)
        var incBytes: [UInt8] = []
        FTMSProtocol.appendInt16LE(-150, to: &incBytes)
        FTMSProtocol.appendInt16LE(200, to: &incBytes)
        FTMSProtocol.appendUInt16LE(5, to: &incBytes)
        let inc = FTMSProtocol.parseSupportedInclinationRange(Data(incBytes))
        XCTAssertEqual(inc?.minPercent ?? 0, -15.0, accuracy: 0.001)
        XCTAssertEqual(inc?.maxPercent ?? 0, 20.0, accuracy: 0.001)
        XCTAssertEqual(inc?.incrementPercent ?? 0, 0.5, accuracy: 0.001)

        // Resistance: 0.0 (0), 20.0 (200), 0.1 (1)
        var resBytes: [UInt8] = []
        FTMSProtocol.appendInt16LE(0, to: &resBytes)
        FTMSProtocol.appendInt16LE(200, to: &resBytes)
        FTMSProtocol.appendUInt16LE(1, to: &resBytes)
        let res = FTMSProtocol.parseSupportedResistanceRange(Data(resBytes))
        XCTAssertEqual(res?.minLevel ?? -1, 0.0, accuracy: 0.001)
        XCTAssertEqual(res?.maxLevel ?? 0, 20.0, accuracy: 0.001)
        XCTAssertEqual(res?.increment ?? 0, 0.1, accuracy: 0.001)

        // Power: 0 W, 2200 W, 1 W
        var pwrBytes: [UInt8] = []
        FTMSProtocol.appendInt16LE(0, to: &pwrBytes)
        FTMSProtocol.appendInt16LE(2200, to: &pwrBytes)
        FTMSProtocol.appendUInt16LE(1, to: &pwrBytes)
        let pwr = FTMSProtocol.parseSupportedPowerRange(Data(pwrBytes))
        XCTAssertEqual(pwr, FTMSPowerRange(minWatts: 0, maxWatts: 2200, incrementWatts: 1))
    }

    func testFTMSMachineStatusParsing() {
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x01])), .reset)
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x02, 0x02])), .stoppedOrPausedByUser(0x02))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x03])), .stoppedBySafetyKey)
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x04])), .startedOrResumedByUser)
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x05, 0xD0, 0x07])), .targetSpeedChanged(20.0))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x06, 0x32, 0x00])), .targetInclinationChanged(5.0))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x07, 125])), .targetResistanceLevelChanged(12.5))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x08, 0xFA, 0x00])), .targetPowerChanged(250))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x12])), .indoorBikeSimulationChanged)
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x13, 0x3A, 0x52])), .wheelCircumferenceChanged(2105.0))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0x14, 0x02])), .spinDownStatus(0x02))
        XCTAssertEqual(FTMSProtocol.parseMachineStatus(Data([0xFE])), .unknown(0xFE))
        XCTAssertNil(FTMSProtocol.parseMachineStatus(Data()))
    }

    func testFTMSNewControlEncodersAndCustomGradeRange() {
        XCTAssertEqual([UInt8](FTMSProtocol.setTargetResistanceLevel(level: 12.5)), [0x04, 125])
        // 2105 mm -> 21050 (0x523A) LE
        XCTAssertEqual([UInt8](FTMSProtocol.setWheelCircumference(mm: 2105)), [0x12, 0x3A, 0x52])
        XCTAssertEqual([UInt8](FTMSProtocol.startSpinDown()), [0x13, 0x01])
        XCTAssertEqual([UInt8](FTMSProtocol.requestCPSZeroOffsetCalibration()), [0x0C])

        let cpsResp = FTMSProtocol.parseCPSControlResponse(Data([0x20, 0x0C, 0x01]))
        XCTAssertEqual(cpsResp?.requestOpCode, 0x0C)
        XCTAssertTrue(cpsResp?.isSuccess == true)
        XCTAssertNil(FTMSProtocol.parseCPSControlResponse(Data([0x80, 0x0C, 0x01])))

        // Custom minGrade/maxGrade clamping (-10% ... +15%)
        let simLow = [UInt8](FTMSProtocol.setIndoorBikeSimulation(gradePercent: -18.0, minGrade: -10.0, maxGrade: 15.0))
        XCTAssertEqual(FTMSProtocol.readInt16LE(simLow, offset: 3), -1000)
        let simHigh = [UInt8](FTMSProtocol.setIndoorBikeSimulation(gradePercent: 25.0, minGrade: -10.0, maxGrade: 15.0))
        XCTAssertEqual(FTMSProtocol.readInt16LE(simHigh, offset: 3), 1500)
    }

    func testEnhancedCPSMeasurementParsing() {
        // Flags: balance(0) | rightRef(1) | torque(2) | wheel(4) | crank(5)
        let flags: UInt16 = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020
        var bytes: [UInt8] = []
        FTMSProtocol.appendUInt16LE(flags, to: &bytes)
        FTMSProtocol.appendInt16LE(285, to: &bytes) // 285 W
        bytes.append(102) // 51.0% right balance
        FTMSProtocol.appendUInt16LE(640, to: &bytes) // 640 / 32 = 20.0 Nm
        // Wheel revs = 1000 (0x000003E8), time = 4096 (0x1000)
        bytes.append(contentsOf: [0xE8, 0x03, 0x00, 0x00, 0x00, 0x10])
        // Crank revs = 42, time = 2048
        FTMSProtocol.appendUInt16LE(42, to: &bytes)
        FTMSProtocol.appendUInt16LE(2048, to: &bytes)

        let cps = FTMSProtocol.parseCyclingPowerMeasurement(Data(bytes))
        XCTAssertNotNil(cps)
        XCTAssertEqual(cps?.instantaneousPowerWatts, 285)
        XCTAssertEqual(cps?.pedalPowerBalancePercent ?? 0, 51.0, accuracy: 0.001)
        XCTAssertEqual(cps?.pedalPowerBalanceIsRightReference, true)
        XCTAssertEqual(cps?.accumulatedTorqueNm ?? 0, 20.0, accuracy: 0.001)
        XCTAssertEqual(cps?.cumulativeWheelRevolutions, 1000)
        XCTAssertEqual(cps?.lastWheelEventTime, 4096)
        XCTAssertEqual(cps?.cumulativeCrankRevolutions, 42)
        XCTAssertEqual(cps?.lastCrankEventTime, 2048)
    }

    // MARK: - HRM Detailed, RR, RMSSD, Body Sensor Location

    func testHRMDetailedMeasurementAndRMSSD() {
        // Flags: 8-bit HR (0), contact supported + detected (0x06), energy expended (0x08), RR intervals (0x10)
        var bytes: [UInt8] = [0x1E, 155]
        FTMSProtocol.appendUInt16LE(420, to: &bytes) // 420 kJ
        FTMSProtocol.appendUInt16LE(800, to: &bytes) // 781.25 ms
        FTMSProtocol.appendUInt16LE(820, to: &bytes) // 800.78125 ms
        FTMSProtocol.appendUInt16LE(790, to: &bytes) // 771.484375 ms

        let m = HRMProtocol.parseDetailedMeasurement(Data(bytes))
        XCTAssertNotNil(m)
        XCTAssertEqual(m?.bpm, 155)
        XCTAssertTrue(m?.sensorContactSupported == true)
        XCTAssertTrue(m?.sensorContactDetected == true)
        XCTAssertEqual(m?.energyExpendedKJ, 420)
        XCTAssertEqual(m?.rrIntervalsMS.count, 3)

        let rmssd = HRMProtocol.computeRMSSD(rrIntervalsMS: [800, 810, 800, 810])
        XCTAssertNotNil(rmssd)
        XCTAssertEqual(rmssd!, 10.0, accuracy: 0.001)

        // Too few valid intervals (outlier filtered out)
        XCTAssertNil(HRMProtocol.computeRMSSD(rrIntervalsMS: [150, 800, 2500]))
        XCTAssertEqual(HRMProtocol.parseBodySensorLocation(Data([1])), .chest)
        XCTAssertEqual(HRBodySensorLocation.chest.displayName, "Chest")
    }

    // MARK: - ANT+ FE-C

    func testANTFECFrameChecksumAndPages() {
        // Page 16: General FE Data
        let p16 = ANTFECProtocol.encodeFrame(payload: [0x10, 25, 40, 120, 0xE8, 0x03, 148, 0x30])
        XCTAssertEqual(p16.count, 13)
        if case let .generalData(gd) = ANTFECProtocol.parseFrame(p16) {
            XCTAssertEqual(gd.elapsedTimeSeconds, 10.0, accuracy: 0.001)
            XCTAssertEqual(gd.distanceMeters, 120)
            XCTAssertEqual(gd.speedKMH ?? 0, 3.6, accuracy: 0.001)
            XCTAssertEqual(gd.heartRateBPM, 148)
            XCTAssertEqual(gd.feState, 3)
        } else {
            XCTFail("Expected generalData frame")
        }

        // Corrupted checksum should fail
        var bad = [UInt8](p16)
        bad[12] ^= 0xFF
        XCTAssertNil(ANTFECProtocol.parseFrame(Data(bad)))

        // Raw 8-byte fallback: Page 25 Stationary Bike Data (cadence 90, power 275 W = 0x0113)
        let p25Raw = Data([0x19, 7, 90, 0x10, 0x02, 0x13, 0x21, 0x00])
        if case let .stationaryBikeData(bike) = ANTFECProtocol.parseFrame(p25Raw) {
            XCTAssertEqual(bike.updateEventCount, 7)
            XCTAssertEqual(bike.instantaneousCadenceRPM ?? 0, 90.0, accuracy: 0.001)
            XCTAssertEqual(bike.accumulatedPowerWatts, 0x0210)
            XCTAssertEqual(bike.instantaneousPowerWatts, 275)
            XCTAssertEqual(bike.trainerStatusBits, 2)
        } else {
            XCTFail("Expected stationaryBikeData frame")
        }

        // Page 54: Capabilities (max res 500N, supports basic + target + sim = 0x07)
        let p54 = ANTFECProtocol.encodeFrame(payload: [0x36, 0xFF, 0xFF, 0xFF, 0xFF, 0xF4, 0x01, 0x07])
        if case let .capabilities(caps) = ANTFECProtocol.parseFrame(p54) {
            XCTAssertEqual(caps.maxResistanceNewtons, 500)
            XCTAssertTrue(caps.supportsBasicResistance)
            XCTAssertTrue(caps.supportsTargetPower)
            XCTAssertTrue(caps.supportsSimulation)
        } else {
            XCTFail("Expected capabilities frame")
        }

        // Page 71: Command Status (success = 0x00)
        let p71 = ANTFECProtocol.encodeFrame(payload: [0x47, 0x31, 3, 0x00, 0xFF, 0xFF, 0xFF, 0xFF])
        if case let .commandStatus(status) = ANTFECProtocol.parseFrame(p71) {
            XCTAssertEqual(status.lastReceivedCommandID, 0x31)
            XCTAssertEqual(status.sequenceNumber, 3)
            XCTAssertTrue(status.isSuccess)
        } else {
            XCTFail("Expected commandStatus frame")
        }
    }

    func testANTFECEncoders() {
        let basic = [UInt8](ANTFECProtocol.encodeBasicResistance(percent: 42.5))
        XCTAssertEqual(basic[4], 0x30)
        XCTAssertEqual(basic[11], 85)

        let erg = [UInt8](ANTFECProtocol.encodeTargetPower(watts: 250))
        XCTAssertEqual(erg[4], 0x31)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(erg, offset: 10), 1000)

        let wind = [UInt8](ANTFECProtocol.encodeWindResistance(coefficientKgM: 0.51, windSpeedKMH: 10, draftingFactor: 0.9))
        XCTAssertEqual(wind[4], 0x32)
        XCTAssertEqual(wind[9], 51)
        XCTAssertEqual(wind[10], 137)
        XCTAssertEqual(wind[11], 90)

        let track = [UInt8](ANTFECProtocol.encodeTrackResistance(gradePercent: 5.0, crr: 0.004))
        XCTAssertEqual(track[4], 0x33)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(track, offset: 9), 20_500)
        XCTAssertEqual(track[11], 80)

        let user = [UInt8](ANTFECProtocol.encodeUserConfiguration(riderWeightKg: 75.0, bikeWeightKg: 8.5, wheelDiameterMeters: 0.70))
        XCTAssertEqual(user[4], 0x37)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(user, offset: 5), 7500)
        XCTAssertEqual(user[10], 70)

        let req = [UInt8](ANTFECProtocol.encodeRequestDataPage(pageNumber: 0x36))
        XCTAssertEqual(req[4], 0x46)
        XCTAssertEqual(req[10], 0x36)
    }

    func testANTFECPages17_80_81_252AndTacxRoadSurface() {
        // Page 17 (0x11): General Settings (cycle 1.80 m, incline -2.50% = -250, resistance 45.0% = 90)
        let neg250 = UInt16(bitPattern: Int16(-250))
        let p17 = ANTFECProtocol.encodeFrame(payload: [
            0x11, 0xFF, 0xFF, 180,
            UInt8(neg250 & 0xFF), UInt8((neg250 >> 8) & 0xFF),
            90, 0xFF
        ])
        if case let .generalSettings(settings) = ANTFECProtocol.parseFrame(p17) {
            XCTAssertEqual(settings.cycleLengthMeters ?? 0, 1.80, accuracy: 0.001)
            XCTAssertEqual(settings.inclinePercent ?? 0, -2.50, accuracy: 0.001)
            XCTAssertEqual(settings.resistanceLevelPercent ?? 0, 45.0, accuracy: 0.001)
        } else {
            XCTFail("Expected generalSettings frame")
        }

        // Page 17 with invalid sentinels
        let p17Nil = ANTFECProtocol.encodeFrame(payload: [0x11, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F, 0xFF, 0xFF])
        if case let .generalSettings(settings) = ANTFECProtocol.parseFrame(p17Nil) {
            XCTAssertNil(settings.cycleLengthMeters)
            XCTAssertNil(settings.inclinePercent)
            XCTAssertNil(settings.resistanceLevelPercent)
        } else {
            XCTFail("Expected generalSettings frame with nil fields")
        }

        // Page 80 (0x50): Garmin Tacx (manufacturerID = 89, modelNumber = 2875 = 0x0B3B)
        let p80 = ANTFECProtocol.encodeFrame(payload: [
            0x50, 0xFF, 0xFF, 4,
            89, 0x00,
            0x3B, 0x0B
        ])
        if case let .manufacturerInfo(info) = ANTFECProtocol.parseFrame(p80) {
            XCTAssertEqual(info.hwRevision, 4)
            XCTAssertEqual(info.manufacturerID, 89)
            XCTAssertEqual(info.modelNumber, 2875)
        } else {
            XCTFail("Expected manufacturerInfo frame")
        }

        // Page 81 (0x51): Product Info (sw 3.12, serial 0x12345678)
        let p81 = ANTFECProtocol.encodeFrame(payload: [
            0x51, 0xFF, 12, 3,
            0x78, 0x56, 0x34, 0x12
        ])
        if case let .productInfo(prod) = ANTFECProtocol.parseFrame(p81) {
            XCTAssertEqual(prod.swRevision, "3.12")
            XCTAssertEqual(prod.serialNumber, 0x1234_5678)
        } else {
            XCTFail("Expected productInfo frame")
        }

        // Page 81 without supplemental revision and invalid serial
        let p81NoSup = ANTFECProtocol.encodeFrame(payload: [
            0x51, 0xFF, 0xFF, 5,
            0xFF, 0xFF, 0xFF, 0xFF
        ])
        if case let .productInfo(prod) = ANTFECProtocol.parseFrame(p81NoSup) {
            XCTAssertEqual(prod.swRevision, "5")
            XCTAssertNil(prod.serialNumber)
        } else {
            XCTFail("Expected productInfo frame without supplemental version")
        }

        // Page 252 (0xFC): Tacx Road Feel encoder + parser roundtrip
        let cobbles = ANTFECProtocol.encodeTacxRoadSurface(patternCode: 3, intensityPercent: 50)
        let cobblesBytes = [UInt8](cobbles)
        XCTAssertEqual(cobblesBytes.count, 13)
        XCTAssertEqual(cobblesBytes[4], 0xFC)
        XCTAssertEqual(cobblesBytes[9], 3)
        XCTAssertEqual(cobblesBytes[10], 128)
        XCTAssertEqual(cobblesBytes[12], ANTFECProtocol.xorChecksum(Array(cobblesBytes[0..<12])))
        if case let .tacxRoadSurface(surface) = ANTFECProtocol.parseFrame(cobbles) {
            XCTAssertEqual(surface, ANTFECTacxRoadSurface(patternRaw: 3, intensity: 128))
        } else {
            XCTFail("Expected tacxRoadSurface frame for cobbles")
        }

        // Gravel with intensity > 100 clamped to 255
        let gravel = ANTFECProtocol.encodeTacxRoadSurface(patternCode: 5, intensityPercent: 150)
        XCTAssertEqual([UInt8](gravel)[10], 255)
        XCTAssertEqual([UInt8](gravel)[12], ANTFECProtocol.xorChecksum(Array([UInt8](gravel)[0..<12])))

        // Pattern 0 (off) forces intensity byte to 0
        let off = ANTFECProtocol.encodeTacxRoadSurface(patternCode: 0, intensityPercent: 80)
        XCTAssertEqual([UInt8](off)[9], 0)
        XCTAssertEqual([UInt8](off)[10], 0)
        XCTAssertEqual([UInt8](off)[12], ANTFECProtocol.xorChecksum(Array([UInt8](off)[0..<12])))
    }

    // MARK: - Wahoo Legacy & Headwind

    func testWahooLegacyAndHeadwind() {
        XCTAssertEqual([UInt8](WahooLegacyProtocol.unlock()), [0x20, 0xEE, 0xFC])
        XCTAssertEqual([UInt8](WahooLegacyProtocol.setERGMode(watts: 300)), [0x42, 0x2C, 0x01])
        let sim = [UInt8](WahooLegacyProtocol.setSIMMode(weightKg: 75.0, crr: 0.004, cw: 0.51))
        XCTAssertEqual(sim.count, 7)
        XCTAssertEqual(sim[0], 0x43)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(sim, offset: 1), 7500)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(sim, offset: 3), 40)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(sim, offset: 5), 510)

        let gradeZero = [UInt8](WahooLegacyProtocol.setGrade(gradePercent: 0.0))
        XCTAssertEqual(gradeZero[0], 0x46)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(gradeZero, offset: 1), 32_768)

        let resFull = [UInt8](WahooLegacyProtocol.setResistance(percent: 100.0))
        XCTAssertEqual(resFull[0], 0x40)
        XCTAssertEqual(FTMSProtocol.readUInt16LE(resFull, offset: 1), 16_383)

        XCTAssertEqual([UInt8](WahooLegacyProtocol.setWheelCircumference(mm: 2105)), [0x48, 0x39, 0x08])
        XCTAssertTrue(WahooLegacyProtocol.parseResponse(Data([0x01, 0x42]))?.isSuccess == true)

        XCTAssertEqual([UInt8](WahooHeadwindProtocol.setOff()), [0x02, 0x00])
        XCTAssertEqual([UInt8](WahooHeadwindProtocol.setManualSpeed(percent: 120)), [0x02, 100])
        XCTAssertEqual([UInt8](WahooHeadwindProtocol.setHeartRateMode()), [0x04, 0x02])
        XCTAssertEqual([UInt8](WahooHeadwindProtocol.setSpeedMode()), [0x04, 0x03])
        XCTAssertEqual(WahooHeadwindProtocol.parseState(Data([0xFD, 0x01, 65, 0x02])), HeadwindState(speedPercent: 65, modeCode: 0x02))
        XCTAssertEqual(WahooHeadwindProtocol.recommendedFanPercent(heartRateBPM: 180, maxHR: 190, speedKMH: 0, mode: "heartRate"), 100)
        XCTAssertEqual(WahooHeadwindProtocol.recommendedFanPercent(heartRateBPM: nil, maxHR: 190, speedKMH: 22.5, mode: "speed"), 50)
        XCTAssertEqual(WahooHeadwindProtocol.recommendedFanPercent(heartRateBPM: 170, maxHR: 190, speedKMH: 30, mode: "off"), 0)
    }

    // MARK: - CSC Parser & Tracker Wraparound

    func testCSCParserAndWraparoundTracker() {
        var bytes: [UInt8] = [0x03] // wheel + crank
        bytes.append(contentsOf: [0xFF, 0xFF, 0xFF, 0xFF]) // wheel revs = UInt32.max
        FTMSProtocol.appendUInt16LE(65_000, to: &bytes)
        FTMSProtocol.appendUInt16LE(UInt16.max, to: &bytes) // crank revs = UInt16.max
        FTMSProtocol.appendUInt16LE(65_000, to: &bytes)

        let m1 = CSCProtocol.parseMeasurement(Data(bytes))!
        XCTAssertTrue(m1.hasWheelData)
        XCTAssertTrue(m1.hasCrankData)

        // Wrap both wheel (UInt32) and crank (UInt16) + 1/1024s timer (65000 -> 488 = delta 1024 = 1.0s)
        let m2 = CSCMeasurement(
            hasWheelData: true,
            cumulativeWheelRevolutions: 3, // delta = 4 revs
            lastWheelEventTime: 488,       // delta = 1024 ticks = 1.0s
            hasCrankData: true,
            cumulativeCrankRevolutions: 1, // delta = 2 revs
            lastCrankEventTime: 488        // delta = 1024 ticks = 1.0s
        )

        let tracker = CSCKinematicsTracker(wheelCircumferenceMM: 2105, idleTimeoutSeconds: 4.0)
        let t0 = Date(timeIntervalSince1970: 1000)
        _ = tracker.update(measurement: m1, at: t0)
        let res = tracker.update(measurement: m2, at: t0.addingTimeInterval(1.0))
        // 4 * 2.105 m/s * 3.6 = 30.312 km/h
        XCTAssertEqual(res.speedKMH ?? 0, 30.312, accuracy: 0.01)
        // 2 revs / 1.0s * 60 = 120 rpm
        XCTAssertEqual(res.cadenceRPM ?? 0, 120.0, accuracy: 0.1)

        // Idle timeout returns 0
        let idle = tracker.update(measurement: m2, at: t0.addingTimeInterval(6.0))
        XCTAssertEqual(idle.speedKMH, 0.0)
        XCTAssertEqual(idle.cadenceRPM, 0.0)
    }

    // MARK: - Virtual Power Curves

    func testVirtualPowerCurvesMonotonicity() {
        XCTAssertEqual(VirtualPowerLibrary.allCurves.count, 12)
        let uniqueIDs = Set(VirtualPowerLibrary.allCurves.map(\.id))
        XCTAssertEqual(uniqueIDs.count, 12)
        for curve in VirtualPowerLibrary.allCurves {
            var prev = -1
            for speed in stride(from: 0.0, through: 60.0, by: 5.0) {
                let watts = curve.watts(forSpeedKMH: speed)
                XCTAssertGreaterThanOrEqual(watts, prev, "Curve \(curve.id) not monotonic at \(speed) km/h")
                prev = watts
            }
            XCTAssertEqual(curve.watts(forSpeedKMH: 0.0), 0)
        }
        XCTAssertEqual(VirtualPowerLibrary.curve(id: "nonexistent").id, "generic_fluid")
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "kurt_kinetic_road_machine"), 180)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "kurt_kinetic_rock_and_roll"), 180)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "saris_magneto"), 150)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "tacx_boost"), 180)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "tacx_blue_matic"), 150)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "elite_qubo_fluid"), 180)
        XCTAssertGreaterThan(VirtualPowerLibrary.watts(forSpeedKMH: 30, curveId: "elite_novo_force"), 150)
    }

    // MARK: - Concept2 PM5, Keiser M3i, Sterzo, Zwift, CoreTemp, Standard Helpers

    func testConcept2PM5Parsing() {
        // elapsed = 60.00 s (6000 = 0x001770), distance = 500.5 m (5005 = 0x00138D)
        let gs = Concept2PM5Protocol.parseGeneralStatus(Data([0x70, 0x17, 0x00, 0x8D, 0x13, 0x00]))
        XCTAssertEqual(gs?.elapsedTimeSeconds ?? 0, 60.0, accuracy: 0.001)
        XCTAssertEqual(gs?.distanceMeters ?? 0, 500.5, accuracy: 0.001)

        // speed = 5.0 m/s (5000 = 0x1388), cadence = 85, HR = 152, pace = 100.00 s/500m (10000 = 0x2710 => 350 W)
        let add = Concept2PM5Protocol.parseAdditionalStatus(Data([0x70, 0x17, 0x00, 0x88, 0x13, 85, 152, 0x10, 0x27]))
        XCTAssertEqual(add?.cadenceRPM, 85.0)
        XCTAssertEqual(add?.heartRateBPM, 152)
        XCTAssertEqual(add?.paceSecondsPer500m ?? 0, 100.0, accuracy: 0.001)
        XCTAssertEqual(add?.powerWatts, 350)
    }

    func testKeiserM3iWithAndWithoutCompanyID() {
        let payload: [UInt8] = [
            0x06, 0x21, // build 6.33
            0x00, 0x01, // dataType, equipmentID
            0x52, 0x03, // cadence 85.0 rpm (850)
            0xE6, 0x05, // HR 151.0 bpm (1510)
            0xF0, 0x00, // power 240 W
            0x2C, 0x01, // calories 300
            0x05, 0x10, // duration
            0x00, 0x00, // distance
            14          // gear 14
        ]
        let withoutPrefix = KeiserM3iProtocol.parseManufacturerData(Data(payload))
        XCTAssertEqual(withoutPrefix?.buildMajor, 6)
        XCTAssertEqual(withoutPrefix?.buildMinor, 0x21)
        XCTAssertEqual(withoutPrefix?.cadenceRPM ?? 0, 85.0, accuracy: 0.01)
        XCTAssertEqual(withoutPrefix?.heartRateBPM, 151)
        XCTAssertEqual(withoutPrefix?.powerWatts, 240)
        XCTAssertEqual(withoutPrefix?.calories, 300)
        XCTAssertEqual(withoutPrefix?.gear, 14)

        var withPrefix: [UInt8] = [0x02, 0x01] // 0x0102 LE
        withPrefix.append(contentsOf: payload)
        XCTAssertEqual(KeiserM3iProtocol.parseManufacturerData(Data(withPrefix)), withoutPrefix)
    }

    func testSterzoAndZwiftController() {
        let angleBits = Float(18.5).bitPattern
        let angleData = Data([
            UInt8(angleBits & 0xFF),
            UInt8((angleBits >> 8) & 0xFF),
            UInt8((angleBits >> 16) & 0xFF),
            UInt8((angleBits >> 24) & 0xFF)
        ])
        XCTAssertEqual(SterzoProtocol.parseSteeringAngle(angleData) ?? 0, 18.5, accuracy: 0.01)

        let overBits = Float(90.0).bitPattern
        let overData = Data([
            UInt8(overBits & 0xFF),
            UInt8((overBits >> 8) & 0xFF),
            UInt8((overBits >> 16) & 0xFF),
            UInt8((overBits >> 24) & 0xFF)
        ])
        XCTAssertEqual(SterzoProtocol.parseSteeringAngle(overData) ?? 0, 45.0, accuracy: 0.01)
        XCTAssertEqual([UInt8](SterzoProtocol.activationChallengeResponse()), [0x03, 0x10])

        XCTAssertEqual(ZwiftControllerProtocol.handshake(), Data("RideOn".utf8))
        XCTAssertEqual(ZwiftControllerProtocol.parseEvent(Data([0x01])), .shiftUp)
        XCTAssertEqual(ZwiftControllerProtocol.parseEvent(Data([0x02])), .shiftDown)
        XCTAssertEqual(ZwiftControllerProtocol.parseEvent(Data([0x23, 0x03])), .steerLeft)
        XCTAssertEqual(ZwiftControllerProtocol.parseEvent(Data([0x23, 0x09])), .buttonPress(0x09))
    }

    func testCoreTempIEEE11073AndStandardHelpers() {
        // 37.8 C = mantissa 378 (0x00017A), exponent -1 (0xFF)
        let dataC = Data([0x00, 0x7A, 0x01, 0x00, 0xFF])
        XCTAssertEqual(CoreTempProtocol.parseTemperatureCelsius(dataC) ?? 0, 37.8, accuracy: 0.01)

        // 100.4 F = 38.0 C: mantissa 1004 (0x0003EC), exponent -1 (0xFF), flags bit 0 = 1
        let dataF = Data([0x01, 0xEC, 0x03, 0x00, 0xFF])
        XCTAssertEqual(CoreTempProtocol.parseTemperatureCelsius(dataF) ?? 0, 38.0, accuracy: 0.01)

        // Out of range (25.0 C) and NaN
        XCTAssertNil(CoreTempProtocol.parseTemperatureCelsius(Data([0x00, 0xFA, 0x00, 0x00, 0xFF])))
        XCTAssertNil(CoreTempProtocol.parseTemperatureCelsius(Data([0x00, 0xFF, 0xFF, 0x7F, 0x00])))

        XCTAssertEqual(BLEStandardHelpers.parseBatteryLevel(Data([87])), 87)
        XCTAssertNil(BLEStandardHelpers.parseBatteryLevel(Data([120])))
        XCTAssertEqual(BLEStandardHelpers.parseUTF8String(Data("Wahoo\0\0".utf8)), "Wahoo")
        XCTAssertNil(BLEStandardHelpers.parseUTF8String(Data("   \0".utf8)))
    }

    // MARK: - Echelon, Electronic Shifting, Radar, Muscle Oxygen, Tire Pressure

    func testEchelonProtocol() {
        let handshakes = EchelonProtocol.handshakePackets()
        XCTAssertEqual(handshakes.count, 2)
        XCTAssertTrue(handshakes.allSatisfy { $0.first == 0xF0 && $0.count == 5 })

        // Resistance packet (0xD2): level 18
        let resPacket = EchelonProtocol.parseSensorPacket(Data([0xF0, 0xD2, 0x01, 18, 0xDF]))
        XCTAssertEqual(resPacket, EchelonTelemetry(resistanceLevel: 18, cadenceRPM: 0.0, estimatedPowerWatts: 0))

        // Resistance clamped to 1...32
        XCTAssertEqual(EchelonProtocol.parseSensorPacket(Data([0xF0, 0xD2, 0x01, 0, 0x00]))?.resistanceLevel, 1)
        XCTAssertEqual(EchelonProtocol.parseSensorPacket(Data([0xF0, 0xD2, 0x01, 40, 0x00]))?.resistanceLevel, 32)

        // Sensor telemetry packet (0xD1): cadence 85 RPM, resistance 16
        let d1 = EchelonProtocol.parseSensorPacket(Data([0xF0, 0xD1, 0x09, 0, 0, 0, 0, 0, 0, 0x00, 85, 16, 0x00]))
        XCTAssertNotNil(d1)
        XCTAssertEqual(d1?.cadenceRPM, 85.0)
        XCTAssertEqual(d1?.resistanceLevel, 16)
        XCTAssertEqual(d1?.estimatedPowerWatts, EchelonProtocol.estimatePowerWatts(resistance: 16, cadenceRPM: 85.0))
        XCTAssertNil(EchelonProtocol.parseSensorPacket(Data([0xF0, 0xD1, 0x09, 0, 0])))

        // Power monotonicity in both resistance and cadence
        XCTAssertEqual(EchelonProtocol.estimatePowerWatts(resistance: 20, cadenceRPM: 0), 0)
        var prevResPower = 0
        for r in 1...32 {
            let p = EchelonProtocol.estimatePowerWatts(resistance: r, cadenceRPM: 80)
            XCTAssertGreaterThan(p, prevResPower, "Power must increase with resistance at \(r)")
            prevResPower = p
        }
        var prevCadPower = 0
        for cad in stride(from: 20.0, through: 130.0, by: 10.0) {
            let p = EchelonProtocol.estimatePowerWatts(resistance: 16, cadenceRPM: cad)
            XCTAssertGreaterThan(p, prevCadPower, "Power must increase with cadence at \(cad)")
            prevCadPower = p
        }
    }

    func testElectronicShiftingProtocol() {
        let di2 = ElectronicShiftingProtocol.parseShimanoDi2(Data([2, 7, 85]))
        XCTAssertEqual(di2, ElectronicGearState(frontGear: 2, rearGear: 7, batteryPercent: 85))
        XCTAssertEqual(di2?.gearLabel, "2-7")

        let sram = ElectronicShiftingProtocol.parseSRAMAXS(Data([1, 12]))
        XCTAssertEqual(sram, ElectronicGearState(frontGear: 1, rearGear: 12, batteryPercent: nil))
        XCTAssertEqual(sram?.gearLabel, "1-12")

        // Out-of-range gears and truncated payloads
        XCTAssertNil(ElectronicShiftingProtocol.parseShimanoDi2(Data([0, 5])))
        XCTAssertNil(ElectronicShiftingProtocol.parseSRAMAXS(Data([2, 14])))
        XCTAssertNil(ElectronicShiftingProtocol.parseShimanoDi2(Data([2])))
    }

    func testCyclingRadarProtocol() {
        XCTAssertNil(CyclingRadarProtocol.parsePacket(Data()))

        // Clear frame (header only, 0 targets)
        let clear = CyclingRadarProtocol.parsePacket(Data([0x00]))
        XCTAssertNotNil(clear)
        XCTAssertTrue(clear!.targets.isEmpty)
        XCTAssertEqual(clear?.highestThreat, RadarThreatLevel.none)
        XCTAssertNil(clear?.nearestMeters)

        // Single approaching target (threat=1 -> 0x40 | id=3 = 0x43, 45m, 55 km/h)
        let single = CyclingRadarProtocol.parsePacket(Data([0x01, 0x43, 45, 55]))
        XCTAssertEqual(single?.targets.count, 1)
        XCTAssertEqual(single?.targets.first, RadarTarget(id: 3, threatLevel: .approaching, distanceMeters: 45, speedKMH: 55))
        XCTAssertEqual(single?.highestThreat, .approaching)
        XCTAssertEqual(single?.nearestMeters, 45)

        // Multi-target + truncated trailing byte ignored
        let multi = CyclingRadarProtocol.parsePacket(Data([
            0x02,
            0x41, 80, 40, // id=1 approaching 80m
            0x82, 22, 95, // id=2 fastApproaching 22m
            0xFF          // truncated tail
        ]))
        XCTAssertEqual(multi?.targets.count, 2)
        XCTAssertEqual(multi?.highestThreat, .fastApproaching)
        XCTAssertEqual(multi?.nearestMeters, 22)
    }

    func testMuscleOxygenProtocol() {
        // SmO2 68.5% (685 = 0x02AD), tHb 12.45 g/dL (1245 = 0x04DD)
        let m = MuscleOxygenProtocol.parseMoxyPacket(Data([0xAD, 0x02, 0xDD, 0x04]))
        XCTAssertNotNil(m)
        XCTAssertEqual(m?.smo2Percent ?? 0, 68.5, accuracy: 0.001)
        XCTAssertEqual(m?.totalHemoglobinGDl ?? 0, 12.45, accuracy: 0.001)

        // SmO2 only (no tHb)
        let smo2Only = MuscleOxygenProtocol.parseMoxyPacket(Data([0xF4, 0x01]))
        XCTAssertEqual(smo2Only?.smo2Percent ?? 0, 50.0, accuracy: 0.001)
        XCTAssertNil(smo2Only?.totalHemoglobinGDl)

        // Out-of-range SmO2 (>100%) and invalid sentinel
        XCTAssertNil(MuscleOxygenProtocol.parseMoxyPacket(Data([0xEA, 0x03]))) // 100.2%
        XCTAssertNil(MuscleOxygenProtocol.parseMoxyPacket(Data([0xFF, 0xFF])))
        // Out-of-range tHb (>30.0 g/dL) dropped to nil while valid SmO2 kept
        let badTHb = MuscleOxygenProtocol.parseMoxyPacket(Data([0xF4, 0x01, 0xD0, 0x0B])) // 30.24 g/dL
        XCTAssertEqual(badTHb?.smo2Percent ?? 0, 50.0, accuracy: 0.001)
        XCTAssertNil(badTHb?.totalHemoglobinGDl)
    }

    func testTirePressureProtocol() {
        // 85.5 PSI (855 = 0x0357), front (1)
        let front = TirePressureProtocol.parsePacket(Data([0x57, 0x03, 1]))
        XCTAssertNotNil(front)
        XCTAssertEqual(front?.psi ?? 0, 85.5, accuracy: 0.001)
        XCTAssertEqual(front?.bar ?? 0, 85.5 * 0.0689476, accuracy: 0.0001)
        XCTAssertEqual(front?.isFront, true)

        // 42.0 PSI (420 = 0x01A4), rear (0)
        let rear = TirePressureProtocol.parsePacket(Data([0xA4, 0x01, 0]))
        XCTAssertEqual(rear?.psi ?? 0, 42.0, accuracy: 0.001)
        XCTAssertEqual(rear?.isFront, false)

        // Without position byte
        let unknown = TirePressureProtocol.parsePacket(Data([0xA4, 0x01]))
        XCTAssertEqual(unknown?.psi ?? 0, 42.0, accuracy: 0.001)
        XCTAssertNil(unknown?.isFront)

        // Bounds rejection (<5 PSI, >200 PSI, short packet)
        XCTAssertNil(TirePressureProtocol.parsePacket(Data([49, 0])))        // 4.9 PSI
        XCTAssertNil(TirePressureProtocol.parsePacket(Data([0xD1, 0x07])))   // 200.1 PSI
        XCTAssertNil(TirePressureProtocol.parsePacket(Data([0x50])))
    }
}
