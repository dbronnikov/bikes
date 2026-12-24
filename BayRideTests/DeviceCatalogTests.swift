import XCTest
import CoreBluetooth
@testable import BayRide

final class DeviceCatalogTests: XCTestCase {

    // MARK: - Catalog Coverage & Integrity

    func testCatalogHasAtLeast240UniqueProfilesAndCoversAllCategories() {
        let profiles = DeviceCatalog.allProfiles
        XCTAssertGreaterThanOrEqual(profiles.count, 240)

        let uniqueIDs = Set(profiles.map(\.id))
        XCTAssertEqual(uniqueIDs.count, profiles.count, "All device profile IDs must be unique")

        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .smartBike).count, 30)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .smartTrainer).count, 50)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .classicTrainer).count, 12)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .powerMeter).count, 32)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .speedCadence).count, 18)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .heartRateMonitor).count, 35)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .bikeComputer).count, 45)
        XCTAssertGreaterThanOrEqual(DeviceCatalog.profiles(in: .accessory).count, 22)

        let uniqueBrands = Set(profiles.map(\.brand))
        XCTAssertGreaterThanOrEqual(uniqueBrands.count, 60)

        XCTAssertNotNil(DeviceCatalog.profile(id: "wahoo_kickr_bike_pro"))
        XCTAssertNotNil(DeviceCatalog.profile(id: "keiser_m3i"))
        XCTAssertNotNil(DeviceCatalog.profile(id: "tacx_neo_2t"))
    }

    func testManufacturerIDConsistency() {
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Garmin"), 1)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Wahoo"), 32)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Tacx"), 89)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Garmin Tacx"), 89)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "4iiii"), 51)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Power2Max"), 99)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Campagnolo"), 100)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "NPE"), 101)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Favero"), 263)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Polar"), 123)
    }

    // MARK: - First-Class Garmin Tacx NEO 2T Smart Tests

    func testGarminTacxNEO2TSmartFirstClassSupport() throws {
        let neo2t = try XCTUnwrap(DeviceCatalog.profile(id: "tacx_neo_2t"))
        XCTAssertEqual(neo2t.brand, "Garmin Tacx")
        XCTAssertEqual(neo2t.modelName, "NEO 2T Smart (T2875)")
        XCTAssertEqual(neo2t.fitManufacturerID, 89)
        XCTAssertEqual(neo2t.fitProductID, 2875)
        XCTAssertEqual(DeviceCatalog.fitManufacturerID(forBrand: "Garmin Tacx"), 89)

        XCTAssertTrue(neo2t.supportedProtocols.contains(.ftms))
        XCTAssertTrue(neo2t.supportedProtocols.contains(.antFEC))
        XCTAssertTrue(neo2t.supportedProtocols.contains(.cps))
        XCTAssertTrue(neo2t.supportedProtocols.contains(.csc))

        XCTAssertTrue(neo2t.capabilities.supportsRoadFeel)
        XCTAssertTrue(neo2t.capabilities.supportsDownhillDrive)
        XCTAssertTrue(neo2t.capabilities.supportsLeftRightBalance)
        XCTAssertTrue(neo2t.capabilities.supportsVirtualShifting)
        XCTAssertFalse(neo2t.capabilities.supportsCalibration)
        XCTAssertEqual(neo2t.capabilities.minGradePercent, -5)
        XCTAssertEqual(neo2t.capabilities.maxGradePercent, 25)
        XCTAssertEqual(neo2t.capabilities.maxPowerWatts, 2200)

        XCTAssertEqual(DeviceCatalog.match(name: "Tacx Neo 2T 41289")?.id, "tacx_neo_2t")
        XCTAssertEqual(DeviceCatalog.match(name: "Garmin Tacx NEO 2T")?.id, "tacx_neo_2t")
        XCTAssertEqual(DeviceCatalog.match(name: "NEO 2T")?.id, "tacx_neo_2t")
        XCTAssertEqual(DeviceCatalog.match(name: "T2875")?.id, "tacx_neo_2t")
        XCTAssertEqual(
            DeviceCatalog.match(name: "Unknown", disManufacturer: "Garmin", disModel: "T2875")?.id,
            "tacx_neo_2t"
        )

        XCTAssertTrue(DeviceCatalog.search("Garmin").contains(where: { $0.id == "tacx_neo_2t" }))
        XCTAssertTrue(DeviceCatalog.search("Tacx").contains(where: { $0.id == "tacx_neo_2t" }))

        let neoSeriesIDs = [
            "tacx_neo_2t",
            "tacx_neo_3m",
            "tacx_neo_2",
            "tacx_neo_smart",
            "tacx_neo_bike_plus",
            "tacx_neo_bike_smart",
        ]
        for id in neoSeriesIDs {
            let profile = try XCTUnwrap(DeviceCatalog.profile(id: id), "Missing \(id)")
            XCTAssertEqual(profile.brand, "Garmin Tacx", "\(id) should use Garmin Tacx brand")
            XCTAssertTrue(profile.capabilities.supportsRoadFeel, "\(id) should support road feel")
            XCTAssertTrue(profile.capabilities.supportsDownhillDrive, "\(id) should support downhill drive")
            XCTAssertTrue(profile.capabilities.supportsLeftRightBalance, "\(id) should support L/R balance")
        }
    }

    func testTacxRoadSurfacePatternMapping() {
        XCTAssertEqual(TacxRoadSurfacePattern.from(surfaceType: .pavedSmooth), .off)
        XCTAssertEqual(TacxRoadSurfacePattern.from(surfaceType: .pavedRough), .concretePlates)
        XCTAssertEqual(TacxRoadSurfacePattern.from(surfaceType: .gravel), .gravel)
        XCTAssertEqual(TacxRoadSurfacePattern.from(surfaceType: .dirt), .offRoad)
        XCTAssertEqual(TacxRoadSurfacePattern.allCases.count, 10)
    }

    // MARK: - Matching Tests

    func testMatchIdentifiesKeyDevices() {
        XCTAssertEqual(
            DeviceCatalog.match(name: "KICKR BIKE PRO 1A2B")?.id,
            "wahoo_kickr_bike_pro"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "Tacx NEO 2T 4567")?.id,
            "tacx_neo_2t"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "ASSIOMA DUO 12345")?.id,
            "favero_assioma_duo"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "Polar H10 9A8B7C6D")?.id,
            "polar_h10"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "Garmin Edge 1050")?.id,
            "garmin_edge_1050"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "M3", manufacturerCompanyID: 0x0102)?.id,
            "keiser_m3i"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "PM5 432109876 BikeErg")?.id,
            "concept2_bikeerg"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "STERZO SMART")?.id,
            "elite_sterzo_smart"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "Zwift Click")?.id,
            "zwift_click"
        )
        XCTAssertEqual(
            DeviceCatalog.match(name: "CORE 12345")?.id,
            "core_body_temp"
        )
    }

    func testMatchIdentifiesExpandedCatalogDevicesAndUUIDFallbacks() {
        XCTAssertEqual(DeviceCatalog.match(name: "Van Rysel D500")?.id, "van_rysel_d500")
        XCTAssertEqual(DeviceCatalog.match(name: "Peloton Bike+")?.id, "peloton_bike_plus")
        XCTAssertEqual(DeviceCatalog.match(name: "Echelon EX-5")?.id, "echelon_connect_ex5")
        XCTAssertEqual(DeviceCatalog.match(name: "Shimano Di2")?.id, "shimano_di2_dfly")
        XCTAssertEqual(DeviceCatalog.match(name: "Garmin Varia")?.id, "garmin_varia_radar")
        XCTAssertEqual(DeviceCatalog.match(name: "Moxy SmO2")?.id, "moxy_smo2")
        XCTAssertEqual(DeviceCatalog.match(name: "Quarq TyreWiz")?.id, "quarq_tyrewiz")
        XCTAssertEqual(DeviceCatalog.match(name: "NPE CABLE")?.id, "npe_cable")

        let echelonUUID = CBUUID(string: "0BF669F0-45F2-11E7-9598-0800200C9A66")
        let di2UUID = CBUUID(string: "000018EF-5348-494D-414E-4F5F424C4500")
        let radarUUID = CBUUID(string: "6A4E3200-667B-11E3-949A-0800200C9A66")
        let moxyUUID = CBUUID(string: "6404D801-4CB9-11E8-9C2D-FA7AE01BBEBC")
        let antFECUUID = CBUUID(string: "6E40FEC1-B5A3-F393-E0A9-E50E24DCCA9E")

        XCTAssertNotNil(DeviceCatalog.match(name: nil, advertisedServiceUUIDs: [echelonUUID]))
        XCTAssertEqual(DeviceCatalog.match(name: nil, advertisedServiceUUIDs: [di2UUID])?.id, "shimano_di2_dfly")
        XCTAssertEqual(DeviceCatalog.match(name: nil, advertisedServiceUUIDs: [radarUUID])?.id, "garmin_varia_radar")
        XCTAssertEqual(DeviceCatalog.match(name: nil, advertisedServiceUUIDs: [moxyUUID])?.id, "moxy_smo2")
        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Unknown FE-C Trainer", advertisedServiceUUIDs: [antFECUUID]), .smartTrainer)
    }

    func testMatchDistinguishesSpecificWahooModels() {
        XCTAssertEqual(DeviceCatalog.match(name: "KICKR BIKE SHIFT 1234")?.id, "wahoo_kickr_bike_shift")
        XCTAssertEqual(DeviceCatalog.match(name: "KICKR HEADWIND 9999")?.id, "wahoo_kickr_headwind")
        XCTAssertEqual(DeviceCatalog.match(name: "KICKR CLIMB 8888")?.id, "wahoo_kickr_climb")
        XCTAssertEqual(DeviceCatalog.match(name: "KICKR CORE 7777")?.id, "wahoo_kickr_core")
        XCTAssertEqual(DeviceCatalog.match(name: "KICKR MOVE 6666")?.id, "wahoo_kickr_move")
    }

    // MARK: - Category Inference Tests

    func testInferCategoryForStandardServicesAndKeiser() {
        let ftms = CBUUID(string: "1826")
        let cps = CBUUID(string: "1818")
        let csc = CBUUID(string: "1816")
        let hrm = CBUUID(string: "180D")

        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Unknown Trainer", advertisedServiceUUIDs: [ftms]), .smartTrainer)
        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Smart Bike XYZ", advertisedServiceUUIDs: [ftms]), .smartBike)
        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Power Pod", advertisedServiceUUIDs: [cps]), .powerMeter)
        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Wheel Sensor", advertisedServiceUUIDs: [csc]), .speedCadence)
        XCTAssertEqual(DeviceCatalog.inferCategory(name: "Chest Strap", advertisedServiceUUIDs: [hrm]), .heartRateMonitor)
        XCTAssertEqual(DeviceCatalog.inferCategory(name: nil, advertisedServiceUUIDs: [], manufacturerCompanyID: 0x0102), .smartBike)
    }

    // MARK: - Search Tests

    func testSearchFiltersByQueryAndCategory() {
        let wahooAll = DeviceCatalog.search("Wahoo")
        XCTAssertFalse(wahooAll.isEmpty)
        XCTAssertTrue(wahooAll.allSatisfy { $0.brand == "Wahoo" || $0.displayName.localizedCaseInsensitiveContains("Wahoo") })

        let wahooHRMs = DeviceCatalog.search("Wahoo", category: .heartRateMonitor)
        XCTAssertGreaterThanOrEqual(wahooHRMs.count, 3)
        XCTAssertTrue(wahooHRMs.allSatisfy { $0.category == .heartRateMonitor })

        let allTrainers = DeviceCatalog.search("", category: .smartTrainer)
        XCTAssertEqual(allTrainers.count, DeviceCatalog.profiles(in: .smartTrainer).count)
    }

    // MARK: - Backward-Compatible Codable Tests

    func testRiderProfileLegacyJSONDecodesWithDefaults() throws {
        let legacyJSON = """
        {
          "riderWeightKg": 70.0,
          "bikeWeightKg": 7.5,
          "ftpWatts": 280,
          "maxHeartRate": 190,
          "trainerDifficulty": 0.8,
          "downhillGradeScale": 0.5,
          "unitSystem": "metric",
          "autoSaveHealthKit": true,
          "attachVirtualRouteToHealthKit": false,
          "autoUploadStrava": true,
          "stravaSportType": "VirtualRide",
          "powerSmoothing3s": false,
          "cda": 0.30
        }
        """.data(using: .utf8)!

        let decoded = try JSONDecoder().decode(RiderProfile.self, from: legacyJSON)
        XCTAssertEqual(decoded.riderWeightKg, 70.0)
        XCTAssertEqual(decoded.ftpWatts, 280)
        XCTAssertEqual(decoded.unitSystem, .metric)
        XCTAssertEqual(decoded.wheelCircumferenceMM, 2105)
        XCTAssertEqual(decoded.classicTrainerCurveId, "generic_fluid")
        XCTAssertTrue(decoded.preferPowerMeterSource)
        XCTAssertFalse(decoded.enableBikeComputerBridge)
        XCTAssertEqual(decoded.headwindMode, .heartRate)
        XCTAssertEqual(decoded.simulatorPresetId, "wahoo_kickr_bike_pro")
        XCTAssertTrue(decoded.roadFeelEnabled)
        XCTAssertEqual(decoded.roadFeelIntensity, 0.75)
    }

    func testRideRecordLegacyJSONDecodesWithNilMetadataAndDisplayLabel() throws {
        let record = RideRecord(
            id: UUID(),
            routeId: "route-1",
            routeName: "Hawk Hill",
            workoutName: nil,
            startDate: Date(timeIntervalSince1970: 1_700_000_000),
            endDate: Date(timeIntervalSince1970: 1_700_001_800),
            elapsedSeconds: 1800,
            movingSeconds: 1800,
            totalDistanceMeters: 15_000,
            totalElevationGainMeters: 420,
            totalElevationLossMeters: 410,
            averagePowerWatts: 220,
            maxPowerWatts: 480,
            normalizedPowerWatts: 240,
            averageCadenceRPM: 86,
            maxCadenceRPM: 108,
            averageHeartRateBPM: 152,
            maxHeartRateBPM: 178,
            averageSpeedMPS: 8.33,
            maxSpeedMPS: 16.5,
            totalCalories: 410,
            intensityFactor: 0.96,
            tss: 46.1,
            samples: [],
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: false
        )

        let encoder = JSONEncoder()
        let encodedData = try encoder.encode(record)
        var jsonObject = try XCTUnwrap(JSONSerialization.jsonObject(with: encodedData) as? [String: Any])
        jsonObject.removeValue(forKey: "primaryDeviceName")
        jsonObject.removeValue(forKey: "primaryDeviceManufacturer")
        jsonObject.removeValue(forKey: "primaryDeviceModel")
        jsonObject.removeValue(forKey: "connectedDevices")
        let legacyData = try JSONSerialization.data(withJSONObject: jsonObject)

        let decoded = try JSONDecoder().decode(RideRecord.self, from: legacyData)
        XCTAssertNil(decoded.primaryDeviceName)
        XCTAssertNil(decoded.primaryDeviceManufacturer)
        XCTAssertNil(decoded.primaryDeviceModel)
        XCTAssertNil(decoded.connectedDevices)
        XCTAssertEqual(decoded.deviceDisplayLabel, "Smart Bike / Trainer")

        var named = decoded
        named.primaryDeviceName = "Wahoo KICKR BIKE PRO"
        XCTAssertEqual(named.deviceDisplayLabel, "Wahoo KICKR BIKE PRO")
    }

    func testTelemetrySampleRoundTripAndLegacyJSON() throws {
        let now = Date(timeIntervalSince1970: 1_700_000_123)
        let rich = TelemetrySample(
            timestamp: now,
            elapsedSeconds: 12,
            latitude: 37.826,
            longitude: -122.499,
            elevationMeters: 150,
            distanceMeters: 100,
            speedMetersPerSecond: 8.2,
            powerWatts: 250,
            cadenceRPM: 90,
            heartRateBPM: 155,
            gradePercent: 4.5,
            commandedTiltPercent: 4.5,
            caloriesAccumulated: 3.1,
            ergTargetWatts: 250,
            leftRightBalancePercent: 49.5,
            coreTempCelsius: 37.8,
            virtualGear: 12
        )

        let data = try JSONEncoder().encode(rich)
        let decodedRich = try JSONDecoder().decode(TelemetrySample.self, from: data)
        XCTAssertEqual(decodedRich, rich)

        var jsonObject = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        jsonObject.removeValue(forKey: "leftRightBalancePercent")
        jsonObject.removeValue(forKey: "coreTempCelsius")
        jsonObject.removeValue(forKey: "virtualGear")
        let legacyData = try JSONSerialization.data(withJSONObject: jsonObject)

        let decodedLegacy = try JSONDecoder().decode(TelemetrySample.self, from: legacyData)
        XCTAssertNil(decodedLegacy.leftRightBalancePercent)
        XCTAssertNil(decodedLegacy.coreTempCelsius)
        XCTAssertNil(decodedLegacy.virtualGear)
        XCTAssertEqual(decodedLegacy.powerWatts, 250)
    }
}
