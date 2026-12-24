import XCTest
@testable import BayRide

final class TelemetryArbitratorTests: XCTestCase {

    // MARK: - PowerMatch Priority

    func testPowerMatchPrefersPowerMeterWhenEnabled() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: 220,
            trainerProtocol: .ftms,
            trainerName: "KICKR CORE",
            powerMeterWatts: 238,
            powerMeterName: "Assioma DUO",
            preferPowerMeterSource: true
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, 238)
        XCTAssertEqual(out.powerSourceLabel, "Assioma DUO")
        XCTAssertEqual(out.activeProtocolKind, .cps)
        XCTAssertFalse(out.isUsingVirtualPower)
    }

    func testPowerMatchPrefersTrainerWhenDisabled() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: 220,
            trainerProtocol: .ftms,
            trainerName: "KICKR CORE",
            powerMeterWatts: 238,
            powerMeterName: "Assioma DUO",
            preferPowerMeterSource: false
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, 220)
        XCTAssertEqual(out.powerSourceLabel, "KICKR CORE")
        XCTAssertEqual(out.activeProtocolKind, .ftms)
        XCTAssertFalse(out.isUsingVirtualPower)
    }

    func testFallbackFromPowerMeterToTrainerWhenPMNil() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: 195,
            trainerProtocol: .antFEC,
            trainerName: "Tacx NEO 2T",
            powerMeterWatts: nil,
            preferPowerMeterSource: true
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, 195)
        XCTAssertEqual(out.powerSourceLabel, "Tacx NEO 2T")
        XCTAssertEqual(out.activeProtocolKind, .antFEC)
        XCTAssertFalse(out.isUsingVirtualPower)
    }

    func testFallbackFromTrainerToPowerMeterWhenTrainerNil() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: nil,
            powerMeterWatts: 265,
            powerMeterName: "Quarq DZero",
            preferPowerMeterSource: false
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, 265)
        XCTAssertEqual(out.powerSourceLabel, "Quarq DZero")
        XCTAssertEqual(out.activeProtocolKind, .cps)
        XCTAssertFalse(out.isUsingVirtualPower)
    }

    func testFallbackToVirtualPowerFromCSCSpeed() {
        let speedKMH = 30.0
        let expectedWatts = VirtualPowerLibrary.watts(forSpeedKMH: speedKMH, curveId: "kurt_kinetic_road_machine")

        let input = TelemetrySourceInput(
            cscSpeedKMH: speedKMH,
            cscSensorName: "Wahoo RPM Speed",
            preferPowerMeterSource: true,
            classicTrainerCurveId: "kurt_kinetic_road_machine"
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, expectedWatts)
        XCTAssertEqual(out.powerSourceLabel, "Virtual Power")
        XCTAssertEqual(out.activeProtocolKind, .csc)
        XCTAssertTrue(out.isUsingVirtualPower)
    }

    func testNoPowerSourcesReturnsZeroAndNone() {
        let out = TelemetryArbitrator.arbitrate(TelemetrySourceInput())
        XCTAssertEqual(out.powerWatts, 0)
        XCTAssertEqual(out.cadenceRPM, 0)
        XCTAssertEqual(out.speedKMH, 0)
        XCTAssertNil(out.heartRateBPM)
        XCTAssertEqual(out.powerSourceLabel, "None")
        XCTAssertNil(out.activeProtocolKind)
        XCTAssertFalse(out.isUsingVirtualPower)
    }

    // MARK: - Cadence, Speed & Heart Rate Priority

    func testCadencePriorityCSCOverPowerMeterOverTrainer() {
        let all = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerCadenceRPM: 80,
                powerMeterCadenceRPM: 85,
                cscCadenceRPM: 92
            )
        )
        XCTAssertEqual(all.cadenceRPM, 92)

        let noCSC = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerCadenceRPM: 80,
                powerMeterCadenceRPM: 85
            )
        )
        XCTAssertEqual(noCSC.cadenceRPM, 85)

        let onlyTrainer = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(trainerCadenceRPM: 80)
        )
        XCTAssertEqual(onlyTrainer.cadenceRPM, 80)
    }

    func testSpeedPriorityCSCOverTrainer() {
        let both = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(trainerSpeedKMH: 28.5, cscSpeedKMH: 31.2)
        )
        XCTAssertEqual(both.speedKMH, 31.2)

        let trainerOnly = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(trainerSpeedKMH: 28.5)
        )
        XCTAssertEqual(trainerOnly.speedKMH, 28.5)
    }

    func testHeartRatePriorityHRMOverTrainerEmbedded() {
        let both = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(trainerHeartRateBPM: 148, hrmBPM: 155)
        )
        XCTAssertEqual(both.heartRateBPM, 155)

        let embeddedOnly = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(trainerHeartRateBPM: 148)
        )
        XCTAssertEqual(embeddedOnly.heartRateBPM, 148)
    }

    // MARK: - Extended Metric Passthrough

    func testExtendedMetricsPassthrough() {
        let input = TelemetrySourceInput(
            powerMeterLeftRightBalance: 49.5,
            hrmRMSSDms: 34.2,
            hrmContactDetected: true,
            coreTempCelsius: 38.4,
            steeringAngleDegrees: -12.5,
            virtualGear: 16,
            smo2Percent: 68.5,
            radarThreatCount: 2,
            radarNearestMeters: 42,
            drivetrainGearLabel: "2-7",
            tirePressurePSI: 72.4
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.leftRightBalancePercent, 49.5)
        XCTAssertEqual(out.hrvRMSSDms, 34.2)
        XCTAssertEqual(out.hrmContactDetected, true)
        XCTAssertEqual(out.coreTempCelsius, 38.4)
        XCTAssertEqual(out.steeringAngleDegrees, -12.5)
        XCTAssertEqual(out.virtualGear, 16)
        XCTAssertEqual(out.smo2Percent, 68.5)
        XCTAssertEqual(out.radarThreatCount, 2)
        XCTAssertEqual(out.radarNearestMeters, 42)
        XCTAssertEqual(out.drivetrainGearLabel, "2-7")
        XCTAssertEqual(out.tirePressurePSI, 72.4)
    }

    func testTrainerLeftRightBalanceUsedWhenNoPowerMeter() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: 245,
            trainerLeftRightBalance: 48.8,
            trainerProtocol: .ftms,
            trainerName: "Garmin Tacx NEO 2T Smart",
            powerMeterLeftRightBalance: nil
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.powerWatts, 245)
        XCTAssertEqual(out.leftRightBalancePercent, 48.8)
    }

    func testPowerMeterLeftRightBalanceOverridesTrainerBalance() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: 245,
            trainerLeftRightBalance: 48.8,
            trainerProtocol: .ftms,
            trainerName: "Garmin Tacx NEO 2T Smart",
            powerMeterWatts: 248,
            powerMeterLeftRightBalance: 51.2,
            powerMeterName: "Favero Assioma DUO"
        )

        let out = TelemetryArbitrator.arbitrate(input)
        XCTAssertEqual(out.leftRightBalancePercent, 51.2)
    }

    // MARK: - Metadata Ordering & Primary Device Selection

    func testBuildRecordedMetadataOrderingAndDeduplication() {
        let sharedCSCId = UUID()
        let connected: [SensorSlot: ConnectedDeviceInfo] = [
            .accessory: makeInfo(name: "Headwind", category: .accessory, slot: .accessory, proto: .headwind),
            .bikeComputer: makeInfo(name: "Edge 1050", category: .bikeComputer, slot: .bikeComputer, proto: .bleBridgePeripheral),
            .heartRateMonitor: makeInfo(name: "Polar H10", category: .heartRateMonitor, slot: .heartRateMonitor, proto: .hrm),
            .cadenceSensor: makeInfo(id: sharedCSCId, name: "CSC Combo", category: .speedCadence, slot: .cadenceSensor, proto: .csc),
            .speedSensor: makeInfo(id: sharedCSCId, name: "CSC Combo", category: .speedCadence, slot: .speedSensor, proto: .csc),
            .powerMeter: makeInfo(name: "Assioma DUO", category: .powerMeter, slot: .powerMeter, proto: .cps),
            .controllableTrainer: makeInfo(name: "KICKR BIKE PRO", category: .smartBike, slot: .controllableTrainer, proto: .ftms)
        ]

        let metadata = TelemetryArbitrator.buildRecordedMetadata(from: connected)
        let names = metadata.map(\.name)
        XCTAssertEqual(names, [
            "KICKR BIKE PRO",
            "Assioma DUO",
            "CSC Combo",
            "Polar H10",
            "Edge 1050",
            "Headwind"
        ])
    }

    func testSelectPrimaryDeviceRespectsPowerMeterPreference() {
        let trainer = makeInfo(name: "Tacx NEO 2T", category: .smartTrainer, slot: .controllableTrainer, proto: .ftms)
        let pm = makeInfo(name: "Assioma DUO", category: .powerMeter, slot: .powerMeter, proto: .cps)
        let hrm = makeInfo(name: "Polar H10", category: .heartRateMonitor, slot: .heartRateMonitor, proto: .hrm)

        let connected: [SensorSlot: ConnectedDeviceInfo] = [
            .controllableTrainer: trainer,
            .powerMeter: pm,
            .heartRateMonitor: hrm
        ]

        XCTAssertEqual(
            TelemetryArbitrator.selectPrimaryDevice(from: connected, preferPowerMeter: true)?.name,
            "Assioma DUO"
        )
        XCTAssertEqual(
            TelemetryArbitrator.selectPrimaryDevice(from: connected, preferPowerMeter: false)?.name,
            "Tacx NEO 2T"
        )
        XCTAssertEqual(
            TelemetryArbitrator.selectPrimaryDevice(from: [.heartRateMonitor: hrm], preferPowerMeter: true)?.name,
            "Polar H10"
        )
        XCTAssertNil(TelemetryArbitrator.selectPrimaryDevice(from: [:], preferPowerMeter: true))
    }

    // MARK: - Helpers

    private func makeInfo(
        id: UUID = UUID(),
        name: String,
        category: DeviceCategory,
        slot: SensorSlot,
        proto: DeviceProtocolKind
    ) -> ConnectedDeviceInfo {
        ConnectedDeviceInfo(
            id: id,
            name: name,
            category: category,
            slot: slot,
            protocolUsed: proto,
            brand: "TestBrand",
            model: name,
            firmwareVersion: "1.0",
            hardwareVersion: nil,
            serialNumber: nil,
            batteryPercent: 90,
            rssi: -60,
            capabilities: DeviceCapabilities(),
            fitManufacturerID: 255,
            lastUpdated: Date()
        )
    }
}
