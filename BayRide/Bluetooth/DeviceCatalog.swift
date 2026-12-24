import Foundation
import CoreBluetooth

enum DeviceCatalog {
    // Standard & vendor BLE service UUIDs used for category inference
    private static let ftmsUUID = CBUUID(string: "1826")
    private static let cpsUUID = CBUUID(string: "1818")
    private static let cscUUID = CBUUID(string: "1816")
    private static let hrmUUID = CBUUID(string: "180D")
    private static let concept2PM5UUID = CBUUID(string: "CE060000-43E5-11E4-916C-0800200C9A66")
    private static let wahooHeadwindUUID = CBUUID(string: "A026EE0C-0A7D-4AB3-97FA-F1500F9FEB8B")
    private static let eliteSterzoUUID = CBUUID(string: "347B0001-7635-408B-8918-8FF3949CE592")
    private static let zwiftServiceUUID = CBUUID(string: "0000FC82-0000-1000-8000-00805F9B34FB")
    private static let zwiftControllerServiceUUID = CBUUID(string: "00000001-19CA-4651-86E5-FA29DCDD09D1")
    private static let coreTempUUID = CBUUID(string: "00002100-5B1E-4347-B07C-97B514DAE121")
    private static let healthThermometerUUID = CBUUID(string: "1809")
    private static let moxyUUID = CBUUID(string: "6404D801-4CB9-11E8-9C2D-FA7AE01BBEBC")
    private static let echelonUUID = CBUUID(string: "0BF669F0-45F2-11E7-9598-0800200C9A66")
    private static let shimanoDi2UUID = CBUUID(string: "000018EF-5348-494D-414E-4F5F424C4500")
    private static let cyclingRadarUUID = CBUUID(string: "6A4E3200-667B-11E3-949A-0800200C9A66")
    private static let antFECUUID = CBUUID(string: "6E40FEC1-B5A3-F393-E0A9-E50E24DCCA9E")

    static let keiserCompanyID: UInt16 = 0x0102

    // MARK: - Manufacturer IDs (Garmin FIT SDK)

    private static let brandManufacturerIDs: [String: UInt16] = [
        "tacx": 89,
        "garmin tacx": 89,
        "garmin": 1,
        "srm": 6,
        "quarq": 7,
        "suunto": 23,
        "wahoo": 32,
        "concept2": 40,
        "shimano": 41,
        "saris": 50,
        "cycleops": 50,
        "powertap": 50,
        "4iiii": 51,
        "kinetic": 57,
        "kurt kinetic": 57,
        "rotor": 60,
        "bkool": 67,
        "stages": 69,
        "sigma": 70,
        "wattbike": 73,
        "elite": 86,
        "power2max": 99,
        "campagnolo": 100,
        "npe": 101,
        "polar": 123,
        "look": 255,
        "xplova": 255,
        "van rysel": 255,
        "cycplus": 255,
        "sigeyi": 255,
        "xcadey": 255,
        "train.red": 255,
        "velocomp": 255,
        "magene": 257,
        "lezyne": 259,
        "zwift": 260,
        "favero": 263,
        "bryton": 267,
        "sram": 268,
        "hammerhead": 289,
        "coros": 294,
    ]

    static func fitManufacturerID(forBrand brand: String) -> UInt16 {
        let normalized = brand.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        // Check Tacx before Garmin so "Garmin Tacx" always resolves to Tacx (89).
        if normalized.contains("tacx") {
            return 89
        }
        if let exact = brandManufacturerIDs[normalized] {
            return exact
        }
        for (key, value) in brandManufacturerIDs where key != "garmin" {
            if normalized.contains(key) {
                return value
            }
        }
        if normalized.contains("garmin") {
            return 1
        }
        return 255
    }

    // MARK: - Capability Templates

    private static func smartBikeCaps(
        tilt: Bool = true,
        virtualShifting: Bool = true,
        minGrade: Double = -15.0,
        maxGrade: Double = 20.0,
        maxPower: Int = 2200,
        lrBalance: Bool = false,
        roadFeel: Bool = false,
        downhillDrive: Bool = false
    ) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsPower: true,
            supportsCadence: true,
            supportsSpeed: true,
            supportsERG: true,
            supportsSIM: true,
            supportsTilt: tilt,
            supportsResistanceLevel: true,
            supportsLeftRightBalance: lrBalance,
            supportsVirtualShifting: virtualShifting,
            minGradePercent: minGrade,
            maxGradePercent: maxGrade,
            maxPowerWatts: maxPower,
            supportsRoadFeel: roadFeel,
            supportsDownhillDrive: downhillDrive
        )
    }

    private static func studioBikeCaps(maxPower: Int = 1500, erg: Bool = false) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsPower: true,
            supportsCadence: true,
            supportsSpeed: true,
            supportsERG: erg,
            supportsResistanceLevel: true,
            minGradePercent: 0,
            maxGradePercent: 0,
            maxPowerWatts: maxPower
        )
    }

    private static func smartTrainerCaps(
        minGrade: Double = -10.0,
        maxGrade: Double = 20.0,
        maxPower: Int = 2200,
        calibration: Bool = true,
        virtualShifting: Bool = false,
        sim: Bool = true,
        lrBalance: Bool = false,
        roadFeel: Bool = false,
        downhillDrive: Bool = false
    ) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsPower: true,
            supportsCadence: true,
            supportsSpeed: true,
            supportsERG: true,
            supportsSIM: sim,
            supportsResistanceLevel: true,
            supportsLeftRightBalance: lrBalance,
            supportsCalibration: calibration,
            supportsVirtualShifting: virtualShifting,
            minGradePercent: minGrade,
            maxGradePercent: maxGrade,
            maxPowerWatts: maxPower,
            supportsRoadFeel: roadFeel,
            supportsDownhillDrive: downhillDrive
        )
    }

    private static let classicTrainerCaps = DeviceCapabilities(
        supportsPower: true,
        supportsSpeed: true,
        minGradePercent: 0,
        maxGradePercent: 0,
        maxPowerWatts: 1500
    )

    private static func powerMeterCaps(
        lrBalance: Bool,
        cadence: Bool = true
    ) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsPower: true,
            supportsCadence: cadence,
            supportsLeftRightBalance: lrBalance,
            supportsCalibration: true,
            supportsBattery: true,
            minGradePercent: 0,
            maxGradePercent: 0,
            maxPowerWatts: 2500
        )
    }

    private static let speedOnlyCaps = DeviceCapabilities(
        supportsSpeed: true,
        supportsBattery: true,
        minGradePercent: 0,
        maxGradePercent: 0,
        maxPowerWatts: 0
    )

    private static let cadenceOnlyCaps = DeviceCapabilities(
        supportsCadence: true,
        supportsBattery: true,
        minGradePercent: 0,
        maxGradePercent: 0,
        maxPowerWatts: 0
    )

    private static let speedCadenceCaps = DeviceCapabilities(
        supportsCadence: true,
        supportsSpeed: true,
        supportsBattery: true,
        minGradePercent: 0,
        maxGradePercent: 0,
        maxPowerWatts: 0
    )

    private static func hrmCaps(hrv: Bool = true, battery: Bool = true) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsHeartRate: true,
            supportsHRV: hrv,
            supportsBattery: battery,
            minGradePercent: 0,
            maxGradePercent: 0,
            maxPowerWatts: 0
        )
    }

    private static let bikeComputerCaps = DeviceCapabilities(
        supportsPower: true,
        supportsCadence: true,
        supportsSpeed: true,
        supportsHeartRate: true,
        supportsBattery: true,
        supportsBridgeBroadcast: true,
        minGradePercent: 0,
        maxGradePercent: 0,
        maxPowerWatts: 0
    )

    private static func watchComputerCaps(supportsHRBroadcast: Bool = true) -> DeviceCapabilities {
        DeviceCapabilities(
            supportsPower: supportsHRBroadcast,
            supportsCadence: supportsHRBroadcast,
            supportsSpeed: supportsHRBroadcast,
            supportsHeartRate: true,
            supportsBattery: true,
            supportsBridgeBroadcast: supportsHRBroadcast,
            minGradePercent: 0,
            maxGradePercent: 0,
            maxPowerWatts: 0
        )
    }

    // MARK: - Complete Device Catalog

    static let allProfiles: [DeviceProfile] = [
        // ---------------------------------------------------------------------
        // MARK: Smart Bikes (41)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "wahoo_kickr_bike_pro",
            brand: "Wahoo",
            modelName: "KICKR BIKE PRO",
            category: .smartBike,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: true, virtualShifting: true, minGrade: -15, maxGrade: 20, maxPower: 2500),
            fitManufacturerID: 32,
            fitProductID: 1004,
            nameMatchPatterns: ["kickr bike pro", "wahoo kickr bike pro"],
            pairingNotes: "Connects over FTMS with full ERG, SIM, and automatic tilt grade control (-15% to +20%)."
        ),
        DeviceProfile(
            id: "wahoo_kickr_bike_v2",
            brand: "Wahoo",
            modelName: "KICKR BIKE v2",
            category: .smartBike,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: true, virtualShifting: true, minGrade: -15, maxGrade: 20, maxPower: 2500),
            fitManufacturerID: 32,
            fitProductID: 1003,
            nameMatchPatterns: ["kickr bike v2", "kickr bike"],
            pairingNotes: "Supports FTMS control, virtual shifting, and built-in incline/decline tilt motor."
        ),
        DeviceProfile(
            id: "wahoo_kickr_bike_v1",
            brand: "Wahoo",
            modelName: "KICKR BIKE v1",
            category: .smartBike,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: true, virtualShifting: true, minGrade: -15, maxGrade: 20, maxPower: 2200),
            fitManufacturerID: 32,
            fitProductID: 1001,
            nameMatchPatterns: ["kickr bike v1", "wahoo kickr bike v1"],
            pairingNotes: "First-generation smart bike with integrated tilt motor, FTMS ERG/SIM, and programmable shifters."
        ),
        DeviceProfile(
            id: "wahoo_kickr_bike_shift",
            brand: "Wahoo",
            modelName: "KICKR BIKE SHIFT",
            category: .smartBike,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -15, maxGrade: 20, maxPower: 2400),
            fitManufacturerID: 32,
            fitProductID: 1005,
            nameMatchPatterns: ["kickr bike shift", "bike shift"],
            pairingNotes: "Pairs via FTMS with ERG/SIM and electronic virtual shifting; no physical tilt actuator."
        ),
        DeviceProfile(
            id: "tacx_neo_bike_plus",
            brand: "Garmin Tacx",
            modelName: "NEO Bike Plus (T8000S)",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -5, maxGrade: 25, maxPower: 2200, lrBalance: true, roadFeel: true, downhillDrive: true),
            fitManufacturerID: 89,
            fitProductID: 8001,
            nameMatchPatterns: ["garmin tacx neo bike plus", "neo bike plus", "tacx neo bike plus", "t8000s"],
            pairingNotes: "Dual FTMS and ANT+ FE-C smart bike with Road Feel vibration, Downhill Drive (-5% to +25% on mains), capacitive L/R balance, and programmable virtual shifters."
        ),
        DeviceProfile(
            id: "tacx_neo_bike_smart",
            brand: "Garmin Tacx",
            modelName: "NEO Bike Smart (T8000)",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -5, maxGrade: 25, maxPower: 2200, lrBalance: true, roadFeel: true, downhillDrive: true),
            fitManufacturerID: 89,
            fitProductID: 8000,
            nameMatchPatterns: ["garmin tacx neo bike smart", "neo bike smart", "neo bike", "tacx neo bike", "t8000"],
            pairingNotes: "FTMS and ANT+ FE-C controllable smart bike with Road Feel, Downhill Drive, up to 25% simulated grade, and L/R pedal balance."
        ),
        DeviceProfile(
            id: "stages_sb20",
            brand: "Stages",
            modelName: "SB20",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -10, maxGrade: 20, maxPower: 2200, lrBalance: true),
            fitManufacturerID: 69,
            fitProductID: 20,
            nameMatchPatterns: ["stages sb20", "sb20", "stagesbike"],
            pairingNotes: "Ensure firmware is current; pair the StagesBike FTMS channel rather than individual crank arms."
        ),
        DeviceProfile(
            id: "stages_sc3",
            brand: "Stages",
            modelName: "SC3",
            category: .smartBike,
            supportedProtocols: [.cps, .ftms],
            capabilities: studioBikeCaps(maxPower: 2000),
            fitManufacturerID: 69,
            fitProductID: 30,
            nameMatchPatterns: ["stages sc3", "sc3"],
            pairingNotes: "Commercial studio bike with Stages Power meter; pedal to wake the EcoSCRN console and broadcast BLE CPS."
        ),
        DeviceProfile(
            id: "stages_sc2",
            brand: "Stages",
            modelName: "SC2",
            category: .smartBike,
            supportedProtocols: [.cps],
            capabilities: studioBikeCaps(maxPower: 1800),
            fitManufacturerID: 69,
            fitProductID: 25,
            nameMatchPatterns: ["stages sc2", "sc2"],
            pairingNotes: "Studio bike equipped with optional Stages Power meter crank arm broadcasting Bluetooth CPS."
        ),
        DeviceProfile(
            id: "wattbike_atom",
            brand: "Wattbike",
            modelName: "Atom",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: 0, maxGrade: 25, maxPower: 2000),
            fitManufacturerID: 73,
            fitProductID: 10,
            nameMatchPatterns: ["wattbike atom next gen", "wattbike atom"],
            pairingNotes: "Connects directly via FTMS with handlebar gear buttons and automatic ERG/SIM modes."
        ),
        DeviceProfile(
            id: "wattbike_atom_v1",
            brand: "Wattbike",
            modelName: "Atom v1",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: 0, maxGrade: 25, maxPower: 2000),
            fitManufacturerID: 73,
            fitProductID: 9,
            nameMatchPatterns: ["wattbike atom v1", "atom v1"],
            pairingNotes: "Original Wattbike Atom; ensure firmware is updated for reliable BLE FTMS gradient control."
        ),
        DeviceProfile(
            id: "wattbike_atomx",
            brand: "Wattbike",
            modelName: "AtomX",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: 0, maxGrade: 25, maxPower: 2500, lrBalance: true),
            fitManufacturerID: 73,
            fitProductID: 15,
            nameMatchPatterns: ["wattbike atomx", "atomx"],
            pairingNotes: "Commercial smart bike with touchscreen console, shifters, and FTMS ERG/SIM compatibility."
        ),
        DeviceProfile(
            id: "wattbike_proton",
            brand: "Wattbike",
            modelName: "Proton",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: 0, maxGrade: 25, maxPower: 1800),
            fitManufacturerID: 73,
            fitProductID: 18,
            nameMatchPatterns: ["wattbike proton", "proton"],
            pairingNotes: "Compact adjustable smart bike supporting FTMS, virtual gears, and dual-sided power telemetry."
        ),
        DeviceProfile(
            id: "wattbike_next_gen",
            brand: "Wattbike",
            modelName: "Next Gen / Pro",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: 0, maxGrade: 25, maxPower: 2500, lrBalance: true),
            fitManufacturerID: 73,
            fitProductID: 12,
            nameMatchPatterns: ["wattbike next gen", "wattbike pro", "wattbike"],
            pairingNotes: "Wait for the console Bluetooth icon to turn blue, then pair over FTMS."
        ),
        DeviceProfile(
            id: "concept2_bikeerg",
            brand: "Concept2",
            modelName: "BikeErg (PM5)",
            category: .smartBike,
            supportedProtocols: [.ftms, .concept2PM5, .cps],
            capabilities: studioBikeCaps(maxPower: 2000),
            fitManufacturerID: 40,
            fitProductID: 5,
            nameMatchPatterns: ["pm5", "bikeerg", "concept2"],
            pairingNotes: "Press Connect on the PM5 monitor to advertise BLE FTMS and Concept2 PM5 telemetry."
        ),
        DeviceProfile(
            id: "keiser_m3i",
            brand: "Keiser",
            modelName: "M3i",
            category: .smartBike,
            supportedProtocols: [.keiserBroadcast],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                supportsHeartRate: true,
                supportsResistanceLevel: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 1800
            ),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["keiser m3i", "keiser", "m3i"],
            pairingNotes: "Passive manufacturer broadcast (company ID 0x0102). Pedal to wake the console; no manual resistance control."
        ),
        DeviceProfile(
            id: "keiser_m3i_studio_plus",
            brand: "Keiser",
            modelName: "M3i Studio Plus",
            category: .smartBike,
            supportedProtocols: [.keiserBroadcast, .ftms],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                supportsHeartRate: true,
                supportsResistanceLevel: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 1800
            ),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["m3i studio plus", "keiser m3i studio", "m3i studio"],
            pairingNotes: "Studio edition supporting M3i passive broadcast and optional M Series Converter FTMS bridge."
        ),
        DeviceProfile(
            id: "peloton_bike_plus",
            brand: "Peloton",
            modelName: "Bike+ (FTMS/DFC/QZ)",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: false, minGrade: -5, maxGrade: 15, maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["peloton bike+", "peloton bike plus", "bike+"],
            pairingNotes: "Connects via FTMS bridge hardware (Data Fitness Connector) or QZ (qdomyos-zwift) relay app for power, cadence, and auto-follow resistance."
        ),
        DeviceProfile(
            id: "peloton_bike",
            brand: "Peloton",
            modelName: "Bike (FTMS/DFC/QZ)",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["peloton bike", "peloton"],
            pairingNotes: "Pair through a DFC (Data Fitness Connector) cable or QZ companion app to expose standard BLE FTMS/CPS metrics."
        ),
        DeviceProfile(
            id: "body_bike_smart_plus",
            brand: "Body Bike",
            modelName: "Smart+",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["body bike smart+", "body bike", "bodybike"],
            pairingNotes: "Pedal for 5 seconds to power up the internal dynamo generator and enable FTMS/CPS advertising."
        ),
        DeviceProfile(
            id: "technogym_ride",
            brand: "Technogym",
            modelName: "Ride",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -3, maxGrade: 15, maxPower: 1800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["technogym ride"],
            pairingNotes: "Enable Bluetooth Smart Bike / FTMS broadcast on the console settings screen."
        ),
        DeviceProfile(
            id: "technogym_skillbike",
            brand: "Technogym",
            modelName: "Skillbike",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -3, maxGrade: 15, maxPower: 2500, lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["technogym skillbike", "skillbike"],
            pairingNotes: "Commercial smart bike with real gearshift feel; enable third-party FTMS pairing in the Skillbike console."
        ),
        DeviceProfile(
            id: "technogym_group_cycle",
            brand: "Technogym",
            modelName: "Group Cycle",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 1800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["technogym group cycle", "group cycle"],
            pairingNotes: "Pedal to wake the self-powered console and select BLE FTMS/CPS broadcast."
        ),
        DeviceProfile(
            id: "schwinn_ic4",
            brand: "Schwinn",
            modelName: "IC4 / Bowflex C6",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["ic bike", "schwinn ic4", "bowflex c6", "ic4", "c6"],
            pairingNotes: "Broadcasts FTMS power, cadence, and resistance level; adjust the magnetic knob manually."
        ),
        DeviceProfile(
            id: "schwinn_ic8",
            brand: "Schwinn",
            modelName: "IC8 / 800IC",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["schwinn ic8", "800ic", "ic8"],
            pairingNotes: "International twin of the IC4; broadcasts FTMS power, cadence, and resistance level (0–100)."
        ),
        DeviceProfile(
            id: "bowflex_c7",
            brand: "Bowflex",
            modelName: "C7",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["bowflex c7", "c7"],
            pairingNotes: "Disconnect the JRNY console session if active, then pair over standard Bluetooth FTMS."
        ),
        DeviceProfile(
            id: "renpho_ai_smart_bike",
            brand: "Renpho",
            modelName: "AI Smart Bike",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: false, minGrade: -5, maxGrade: 15, maxPower: 1000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["renpho", "ai smart bike", "r-q002"],
            pairingNotes: "Plug in and rotate pedals briefly to wake FTMS BLE advertising with ERG support."
        ),
        DeviceProfile(
            id: "echelon_connect_ex3",
            brand: "Echelon",
            modelName: "Connect EX-3",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon ex-3", "echelon ex3", "ech-ex3"],
            pairingNotes: "Uses Echelon's proprietary BLE service (0BF669F0) natively in BayRide or via FTMS bridge."
        ),
        DeviceProfile(
            id: "echelon_connect_ex5",
            brand: "Echelon",
            modelName: "Connect EX-5",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon ex-5", "echelon ex5", "ech-ex5"],
            pairingNotes: "Supports Echelon proprietary BLE (0BF669F0) directly or via FTMS bridge mode."
        ),
        DeviceProfile(
            id: "echelon_connect_ex5s",
            brand: "Echelon",
            modelName: "Connect EX-5s",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1300),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon ex-5s", "echelon ex5s", "ech-ex5s"],
            pairingNotes: "Close the Echelon tablet app before scanning; uses Echelon BLE (0BF669F0) or FTMS bridge."
        ),
        DeviceProfile(
            id: "echelon_connect_ex7s",
            brand: "Echelon",
            modelName: "Connect EX-7s",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon ex-7s", "echelon ex7s", "ech-ex7s"],
            pairingNotes: "Supports Echelon proprietary BLE framing (0BF669F0) or FTMS bridge relay."
        ),
        DeviceProfile(
            id: "echelon_connect_ex8s",
            brand: "Echelon",
            modelName: "Connect EX-8s",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon ex-8s", "echelon ex8s", "ech-ex8", "echelon"],
            pairingNotes: "Disconnect the Echelon tablet app before scanning so the bike can advertise via Echelon BLE (0BF669F0)."
        ),
        DeviceProfile(
            id: "echelon_connect_gt_plus",
            brand: "Echelon",
            modelName: "GT+",
            category: .smartBike,
            supportedProtocols: [.echelonBLE, .ftms],
            capabilities: studioBikeCaps(maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["echelon gt+", "echelon gt plus", "ech-gt"],
            pairingNotes: "Pedal to wake the magnetic flywheel controller and pair via Echelon proprietary BLE."
        ),
        DeviceProfile(
            id: "life_fitness_icg_ic7",
            brand: "Life Fitness",
            modelName: "ICG IC7",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["icg ic7", "life fitness ic7", "ic7"],
            pairingNotes: "Activate Coach By Color console Bluetooth connect menu to broadcast BLE power and cadence."
        ),
        DeviceProfile(
            id: "life_fitness_icg_ic8",
            brand: "Life Fitness",
            modelName: "ICG IC8",
            category: .smartBike,
            supportedProtocols: [.ftms, .cps],
            capabilities: studioBikeCaps(maxPower: 3800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["icg ic8", "life fitness ic8", "ic8 power trainer"],
            pairingNotes: "Power trainer built for high-wattage sprints; pair over FTMS/CPS from the console connect screen."
        ),
        DeviceProfile(
            id: "zycle_zbike_2",
            brand: "Zycle",
            modelName: "ZBike 2.0",
            category: .smartBike,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["zycle zbike 2.0", "zbike 2.0", "zbike 2"],
            pairingNotes: "Connects over FTMS with electronic handlebar shifters and up to 20% simulated grade."
        ),
        DeviceProfile(
            id: "zycle_zbike_infinity",
            brand: "Zycle",
            modelName: "ZBike Infinity",
            category: .smartBike,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["zycle zbike infinity", "zbike infinity", "zbike"],
            pairingNotes: "Belt-driven smart bike with wireless shifters and full FTMS ERG/SIM support."
        ),
        DeviceProfile(
            id: "carol_bike",
            brand: "CAROL",
            modelName: "Bike",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 1500, erg: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["carol bike", "carol"],
            pairingNotes: "Enable Free Ride / FTMS mode on the CAROL console to stream power, cadence, and resistance."
        ),
        DeviceProfile(
            id: "truekinetix_truebike",
            brand: "TrueKinetix",
            modelName: "TrueBike",
            category: .smartBike,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartBikeCaps(tilt: false, virtualShifting: true, minGrade: -5, maxGrade: 25, maxPower: 2200, lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["truekinetix", "truebike"],
            pairingNotes: "Robotic direct-drive smart bike without a flywheel; pairs over FTMS with virtual gears."
        ),
        DeviceProfile(
            id: "nordictrack_s22i_s27i",
            brand: "NordicTrack",
            modelName: "S22i / S27i",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: smartBikeCaps(tilt: true, virtualShifting: false, minGrade: -10, maxGrade: 20, maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["nordictrack s22i", "nordictrack s27i", "s22i", "s27i", "nordictrack"],
            pairingNotes: "Connects via QZ companion bridge to expose FTMS incline (-10% to +20%), resistance, and power."
        ),
        DeviceProfile(
            id: "domyos_bike_500_900",
            brand: "Domyos",
            modelName: "Bike 500 / 900",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 1000, erg: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["domyos-bike", "domyos bike", "domyos 500", "domyos 900", "biking 500", "biking 900"],
            pairingNotes: "Decathlon smart exercise bikes broadcasting native BLE FTMS resistance control."
        ),
        DeviceProfile(
            id: "yesoul_s3_m1",
            brand: "Yesoul",
            modelName: "S3 / M1",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 1000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["yesoul s3", "yesoul m1", "yesoul"],
            pairingNotes: "Pedal to wake BLE advertising; broadcasts power, cadence, and resistance level via FTMS."
        ),
        DeviceProfile(
            id: "horizon_gr7",
            brand: "Horizon",
            modelName: "GR7",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["horizon gr7", "gr7"],
            pairingNotes: "Connects over standard Bluetooth FTMS for cadence, power, speed, and resistance level."
        ),
        DeviceProfile(
            id: "merach_s26_s28",
            brand: "Merach",
            modelName: "S26 / S28",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 1000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["merach s26", "merach s28", "merach"],
            pairingNotes: "Indoor cycling bike broadcasting Bluetooth FTMS power, speed, and cadence."
        ),
        DeviceProfile(
            id: "assault_airbike",
            brand: "Assault",
            modelName: "AirBike",
            category: .smartBike,
            supportedProtocols: [.ftms],
            capabilities: studioBikeCaps(maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["assault airbike", "assault bike", "airbike"],
            pairingNotes: "AirBike Classic/Pro/Elite consoles with BLE transmit live wattage, RPM, and calories."
        ),

        // ---------------------------------------------------------------------
        // MARK: Smart Trainers (64)
        // ---------------------------------------------------------------------
        // -- Garmin Tacx --
        DeviceProfile(
            id: "tacx_neo_2t",
            brand: "Garmin Tacx",
            modelName: "NEO 2T Smart (T2875)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(
                minGrade: -5,
                maxGrade: 25,
                maxPower: 2200,
                calibration: false,
                virtualShifting: true,
                sim: true,
                lrBalance: true,
                roadFeel: true,
                downhillDrive: true
            ),
            fitManufacturerID: 89,
            fitProductID: 2875,
            nameMatchPatterns: [
                "garmin tacx neo 2t",
                "tacx neo 2t smart",
                "tacx neo 2t",
                "tacx neo2t",
                "garmin neo 2t",
                "neo 2t",
                "neo2t",
                "t2875",
                "tacx smart 2875",
                "tacx neo"
            ],
            pairingNotes: "Dual FTMS and ANT+ FE-C over BLE direct-drive trainer. Includes capacitive L/R pedal balance, Road Feel vibration simulation, and Downhill Drive (-5% to +25% grade when plugged into mains power). No spindown calibration required."
        ),
        DeviceProfile(
            id: "tacx_neo_3m",
            brand: "Garmin Tacx",
            modelName: "NEO 3M (T2880)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(
                minGrade: -5,
                maxGrade: 25,
                maxPower: 2200,
                calibration: false,
                virtualShifting: true,
                sim: true,
                lrBalance: true,
                roadFeel: true,
                downhillDrive: true
            ),
            fitManufacturerID: 89,
            fitProductID: 2880,
            nameMatchPatterns: ["garmin tacx neo 3m", "tacx neo 3m", "neo 3m", "t2880"],
            pairingNotes: "Integrated motion plates, self-calibrating virtual flywheel, Road Feel, Downhill Drive, L/R balance, and dual FTMS / ANT+ FE-C up to +25% grade."
        ),
        DeviceProfile(
            id: "tacx_neo_2",
            brand: "Garmin Tacx",
            modelName: "NEO 2 Smart (T2850)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(
                minGrade: -5,
                maxGrade: 25,
                maxPower: 2200,
                calibration: false,
                virtualShifting: true,
                sim: true,
                lrBalance: true,
                roadFeel: true,
                downhillDrive: true
            ),
            fitManufacturerID: 89,
            fitProductID: 2850,
            nameMatchPatterns: ["garmin tacx neo 2", "tacx neo 2 smart", "tacx neo 2", "neo 2 smart", "t2850"],
            pairingNotes: "Direct-drive NEO series trainer with capacitive L/R pedal balance, Road Feel, Downhill Drive on mains power, and no spindown calibration needed."
        ),
        DeviceProfile(
            id: "tacx_neo_smart",
            brand: "Garmin Tacx",
            modelName: "NEO Smart (T2800)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(
                minGrade: -5,
                maxGrade: 25,
                maxPower: 2200,
                calibration: false,
                virtualShifting: false,
                sim: true,
                lrBalance: true,
                roadFeel: true,
                downhillDrive: true
            ),
            fitManufacturerID: 89,
            fitProductID: 2800,
            nameMatchPatterns: ["garmin tacx neo smart", "tacx neo smart", "t2800"],
            pairingNotes: "Original NEO direct-drive trainer with Road Feel, Downhill Drive, and L/R balance; update firmware via Tacx Training app for FTMS stability."
        ),
        DeviceProfile(
            id: "tacx_flux_2",
            brand: "Garmin Tacx",
            modelName: "FLUX 2 Smart (T2980)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 16, maxPower: 2000),
            fitManufacturerID: 89,
            fitProductID: 2980,
            nameMatchPatterns: ["garmin tacx flux 2", "tacx flux 2", "flux 2", "t2980"],
            pairingNotes: "Direct-drive FTMS and ANT+ FE-C trainer; calibrate via the Tacx Training app after moving."
        ),
        DeviceProfile(
            id: "tacx_flux_s",
            brand: "Garmin Tacx",
            modelName: "FLUX S Smart (T2900S)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 10, maxPower: 1500),
            fitManufacturerID: 89,
            fitProductID: 2901,
            nameMatchPatterns: ["garmin tacx flux s", "tacx flux s", "flux s", "t2900s", "tacx flux"],
            pairingNotes: "Direct-drive FTMS trainer supporting up to 10% simulated incline."
        ),
        DeviceProfile(
            id: "tacx_flux_smart",
            brand: "Garmin Tacx",
            modelName: "FLUX Smart (T2900)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1500),
            fitManufacturerID: 89,
            fitProductID: 2900,
            nameMatchPatterns: ["garmin tacx flux smart", "tacx flux smart", "t2900"],
            pairingNotes: "First-generation FLUX direct-drive trainer supporting FTMS and ANT+ FE-C over BLE."
        ),
        DeviceProfile(
            id: "tacx_flow_smart",
            brand: "Garmin Tacx",
            modelName: "Flow Smart (T2240)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps, .csc],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 6, maxPower: 800),
            fitManufacturerID: 89,
            fitProductID: 2240,
            nameMatchPatterns: ["garmin tacx flow", "tacx flow", "flow smart", "t2240"],
            pairingNotes: "Wheel-on smart trainer; keep rear tire pressure consistent for reliable power estimates."
        ),
        DeviceProfile(
            id: "tacx_vortex_smart",
            brand: "Garmin Tacx",
            modelName: "Vortex Smart (T2180)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 7, maxPower: 950),
            fitManufacturerID: 89,
            fitProductID: 2180,
            nameMatchPatterns: ["garmin tacx vortex", "tacx vortex smart", "vortex smart", "t2180"],
            pairingNotes: "Wheel-on interactive trainer; calibrate roller tension after a 10-minute warmup."
        ),
        DeviceProfile(
            id: "tacx_bushido_smart",
            brand: "Garmin Tacx",
            modelName: "Bushido Smart (T2780)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1400),
            fitManufacturerID: 89,
            fitProductID: 2780,
            nameMatchPatterns: ["garmin tacx bushido", "tacx bushido smart", "bushido smart", "t2780"],
            pairingNotes: "Self-powered wheel-on smart trainer; pedal briskly to wake Bluetooth LE advertising."
        ),
        DeviceProfile(
            id: "tacx_bushido_vortex",
            brand: "Garmin Tacx",
            modelName: "Bushido / Vortex (Legacy)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1400),
            fitManufacturerID: 89,
            fitProductID: 2180,
            nameMatchPatterns: ["tacx bushido", "tacx vortex", "bushido", "vortex"],
            pairingNotes: "Older firmware may need the Tacx Utility app update to enable Bluetooth FTMS."
        ),
        DeviceProfile(
            id: "tacx_genius_smart",
            brand: "Garmin Tacx",
            modelName: "Genius Smart (T2080)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 89,
            fitProductID: 2080,
            nameMatchPatterns: ["garmin tacx genius", "tacx genius", "genius smart", "t2080"],
            pairingNotes: "High-power wheel-on motor brake trainer supporting descents and grades up to 20%."
        ),
        DeviceProfile(
            id: "tacx_satori_smart",
            brand: "Garmin Tacx",
            modelName: "Satori Smart (T2400)",
            category: .smartTrainer,
            supportedProtocols: [.cps, .csc, .antFEC],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                supportsResistanceLevel: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 950
            ),
            fitManufacturerID: 89,
            fitProductID: 2400,
            nameMatchPatterns: ["garmin tacx satori", "tacx satori", "satori smart", "t2400"],
            pairingNotes: "Manual 10-position lever magnetic trainer with integrated BLE/ANT+ speed, cadence, and power broadcast."
        ),
        // -- Wahoo --
        DeviceProfile(
            id: "wahoo_kickr_v6",
            brand: "Wahoo",
            modelName: "KICKR v6",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 20, maxPower: 2200, calibration: false, virtualShifting: true),
            fitManufacturerID: 32,
            fitProductID: 600,
            nameMatchPatterns: ["kickr v6", "wahoo kickr"],
            pairingNotes: "Auto-calibrates during spin-downs. Supports FTMS ERG, SIM, and optional Zwift virtual shifting."
        ),
        DeviceProfile(
            id: "wahoo_kickr_v5",
            brand: "Wahoo",
            modelName: "KICKR v5",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 20, maxPower: 2200, calibration: false, virtualShifting: false),
            fitManufacturerID: 32,
            fitProductID: 590,
            nameMatchPatterns: ["kickr v5", "wahoo kickr v5"],
            pairingNotes: "Auto-calibrating direct-drive trainer with AXIS feet and +/-1% power accuracy."
        ),
        DeviceProfile(
            id: "wahoo_kickr_legacy",
            brand: "Wahoo",
            modelName: "KICKR v1–v4 (Legacy)",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 20, maxPower: 2200, calibration: true),
            fitManufacturerID: 32,
            fitProductID: 550,
            nameMatchPatterns: ["kickr v4", "kickr v3", "kickr v2", "kickr v1", "kickr 2018", "kickr 2017", "kickr 2016", "kickr 2014"],
            pairingNotes: "Update firmware for FTMS support; falls back to Wahoo Legacy control on older revisions."
        ),
        DeviceProfile(
            id: "wahoo_kickr_move",
            brand: "Wahoo",
            modelName: "KICKR MOVE",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 20, maxPower: 2200, calibration: false, virtualShifting: true),
            fitManufacturerID: 32,
            fitProductID: 610,
            nameMatchPatterns: ["kickr move"],
            pairingNotes: "Direct-drive smart trainer with fore-aft rail movement and full FTMS control."
        ),
        DeviceProfile(
            id: "wahoo_kickr_core",
            brand: "Wahoo",
            modelName: "KICKR CORE",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800, virtualShifting: true),
            fitManufacturerID: 32,
            fitProductID: 500,
            nameMatchPatterns: ["kickr core"],
            pairingNotes: "Perform a spindown periodically in Wahoo app for best accuracy."
        ),
        DeviceProfile(
            id: "wahoo_kickr_core_zwift_one",
            brand: "Wahoo",
            modelName: "KICKR CORE Zwift One",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800, virtualShifting: true),
            fitManufacturerID: 32,
            fitProductID: 505,
            nameMatchPatterns: ["kickr core zwift one", "core zwift one"],
            pairingNotes: "Pre-installed Zwift Cog with virtual shifting support; pair controller buttons separately."
        ),
        DeviceProfile(
            id: "wahoo_kickr_snap",
            brand: "Wahoo",
            modelName: "KICKR SNAP",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 12, maxPower: 1500),
            fitManufacturerID: 32,
            fitProductID: 400,
            nameMatchPatterns: ["kickr snap"],
            pairingNotes: "Wheel-on trainer; warm up tire for 10 minutes before running a spindown calibration."
        ),
        DeviceProfile(
            id: "wahoo_kickr_rollr",
            brand: "Wahoo",
            modelName: "KICKR ROLLR",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .wahooLegacy, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1500, calibration: false),
            fitManufacturerID: 32,
            fitProductID: 620,
            nameMatchPatterns: ["kickr rollr"],
            pairingNotes: "Smart roller trainer; pair a separate crank/pedal power meter for closed-loop ERG accuracy."
        ),
        // -- Elite --
        DeviceProfile(
            id: "elite_justo_2",
            brand: "Elite",
            modelName: "Justo 2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 24, maxPower: 2300, calibration: false),
            fitManufacturerID: 86,
            fitProductID: 120,
            nameMatchPatterns: ["elite justo 2", "justo 2"],
            pairingNotes: "Features auto-calibration and integrated optical torque sensor; connects over FTMS."
        ),
        DeviceProfile(
            id: "elite_justo",
            brand: "Elite",
            modelName: "Justo",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 24, maxPower: 2300, calibration: false),
            fitManufacturerID: 86,
            fitProductID: 118,
            nameMatchPatterns: ["elite justo", "justo"],
            pairingNotes: "Auto-calibrating direct-drive trainer with dual BLE channels."
        ),
        DeviceProfile(
            id: "elite_direto_xr",
            brand: "Elite",
            modelName: "Direto XR",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 24, maxPower: 2300),
            fitManufacturerID: 86,
            fitProductID: 110,
            nameMatchPatterns: ["direto xr", "direto"],
            pairingNotes: "Includes integrated OTS optical power meter; connects over FTMS."
        ),
        DeviceProfile(
            id: "elite_direto_x",
            brand: "Elite",
            modelName: "Direto X",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 18, maxPower: 2100),
            fitManufacturerID: 86,
            fitProductID: 108,
            nameMatchPatterns: ["elite direto x", "direto x"],
            pairingNotes: "Direct-drive FTMS trainer with OTS optical torque sensor and +/-1.5% accuracy."
        ),
        DeviceProfile(
            id: "elite_drivo_2",
            brand: "Elite",
            modelName: "Drivo II",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 24, maxPower: 2300),
            fitManufacturerID: 86,
            fitProductID: 100,
            nameMatchPatterns: ["elite drivo", "drivo ii", "drivo 2", "drivo"],
            pairingNotes: "Flagship optical-power direct-drive trainer supporting FTMS and ANT+ FE-C."
        ),
        DeviceProfile(
            id: "elite_suito_t",
            brand: "Elite",
            modelName: "Suito-T",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 15, maxPower: 1900),
            fitManufacturerID: 86,
            fitProductID: 105,
            nameMatchPatterns: ["suito-t", "suito"],
            pairingNotes: "Compact direct-drive FTMS trainer with simulated gradients up to 15%."
        ),
        DeviceProfile(
            id: "elite_avanti",
            brand: "Elite",
            modelName: "Avanti",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 18, maxPower: 2100),
            fitManufacturerID: 86,
            fitProductID: 122,
            nameMatchPatterns: ["elite avanti", "avanti"],
            pairingNotes: "Supports dual Bluetooth connections and integrated cadence/optical power sensing."
        ),
        DeviceProfile(
            id: "elite_turno",
            brand: "Elite",
            modelName: "Turno",
            category: .smartTrainer,
            supportedProtocols: [.cps, .csc, .antFEC],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 1580
            ),
            fitManufacturerID: 86,
            fitProductID: 96,
            nameMatchPatterns: ["elite turno", "turno"],
            pairingNotes: "Direct-drive fluid trainer with Misuro B+ sensor transmitting power, speed, and cadence."
        ),
        DeviceProfile(
            id: "elite_rampa",
            brand: "Elite",
            modelName: "Rampa",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 800),
            fitManufacturerID: 86,
            fitProductID: 90,
            nameMatchPatterns: ["elite rampa", "rampa"],
            pairingNotes: "Wheel-on interactive smart trainer with Elastogel roller and BLE FTMS control."
        ),
        DeviceProfile(
            id: "elite_qubo_digital_smart_b",
            brand: "Elite",
            modelName: "Qubo Digital Smart B+",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 6, maxPower: 1600),
            fitManufacturerID: 86,
            fitProductID: 85,
            nameMatchPatterns: ["qubo digital smart", "qubo digital"],
            pairingNotes: "Wheel-on smart trainer with Crono Compass frame and BLE/ANT+ resistance control."
        ),
        DeviceProfile(
            id: "elite_tuo",
            brand: "Elite",
            modelName: "Tuo",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1300),
            fitManufacturerID: 86,
            fitProductID: 102,
            nameMatchPatterns: ["elite tuo", "tuo"],
            pairingNotes: "Wheel-on interactive FTMS trainer; calibrate after warming the roller."
        ),
        DeviceProfile(
            id: "elite_nero",
            brand: "Elite",
            modelName: "Nero",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 7, maxPower: 830),
            fitManufacturerID: 86,
            fitProductID: 95,
            nameMatchPatterns: ["elite nero", "nero"],
            pairingNotes: "Interactive smart rollers with floating frame and FTMS resistance control."
        ),
        DeviceProfile(
            id: "elite_arion_digital_smart_b",
            brand: "Elite",
            modelName: "Arion Digital Smart B+",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 5, maxPower: 750),
            fitManufacturerID: 86,
            fitProductID: 88,
            nameMatchPatterns: ["arion digital", "elite arion"],
            pairingNotes: "Interactive smart rollers with parabolic drums and BLE FTMS resistance control."
        ),
        DeviceProfile(
            id: "elite_square_smart_frame",
            brand: "Elite",
            modelName: "Square Smart Frame",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 24, maxPower: 2300, calibration: false, virtualShifting: true),
            fitManufacturerID: 86,
            fitProductID: 130,
            nameMatchPatterns: ["elite square", "square smart frame"],
            pairingNotes: "Belt-driven modular smart bike frame with programmable virtual shifting; pair alongside rear trainer."
        ),
        // -- Saris --
        DeviceProfile(
            id: "saris_h3",
            brand: "Saris",
            modelName: "H3 / H3+ / H4",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 50,
            fitProductID: 300,
            nameMatchPatterns: ["saris h3", "saris h4", "h3+", "cycleops h3", "h3", "h4"],
            pairingNotes: "Wait for green blinking LED before scanning; connects directly over FTMS."
        ),
        DeviceProfile(
            id: "saris_h2",
            brand: "Saris",
            modelName: "H2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 50,
            fitProductID: 290,
            nameMatchPatterns: ["saris h2", "cycleops h2", "h2"],
            pairingNotes: "Direct-drive smart trainer with integrated cadence and FTMS ERG/SIM control."
        ),
        DeviceProfile(
            id: "saris_hammer",
            brand: "Saris",
            modelName: "Hammer",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 50,
            fitProductID: 280,
            nameMatchPatterns: ["hammer", "saris hammer", "cycleops hammer"],
            pairingNotes: "Ensure firmware supports Bluetooth FTMS via the Saris Utility app."
        ),
        DeviceProfile(
            id: "saris_m2",
            brand: "Saris",
            modelName: "M2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1500),
            fitManufacturerID: 50,
            fitProductID: 250,
            nameMatchPatterns: ["saris m2", "cycleops m2"],
            pairingNotes: "Wheel-on smart trainer; tighten clutch knob until it clicks before riding."
        ),
        DeviceProfile(
            id: "saris_magnus",
            brand: "Saris",
            modelName: "Magnus",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1500),
            fitManufacturerID: 50,
            fitProductID: 240,
            nameMatchPatterns: ["saris magnus", "cycleops magnus", "magnus"],
            pairingNotes: "Wheel-on smart trainer; update firmware via Saris Utility app for stable FTMS."
        ),
        // -- JetBlack & Zwift --
        DeviceProfile(
            id: "jetblack_victory",
            brand: "JetBlack",
            modelName: "Victory",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800, virtualShifting: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["jetblack victory", "victory"],
            pairingNotes: "Direct-drive FTMS trainer supporting virtual shifting and BLE heart rate bridging."
        ),
        DeviceProfile(
            id: "jetblack_volt",
            brand: "JetBlack",
            modelName: "Volt",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["jetblack volt", "volt"],
            pairingNotes: "Direct-drive trainer; connects over FTMS with ERG and SIM modes."
        ),
        DeviceProfile(
            id: "jetblack_volt_v2",
            brand: "JetBlack",
            modelName: "Volt v2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["jetblack volt v2", "volt v2"],
            pairingNotes: "Updated Volt direct-drive trainer with improved spindle electronics and FTMS support."
        ),
        DeviceProfile(
            id: "zwift_hub",
            brand: "Zwift",
            modelName: "Hub / Hub One",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 16, maxPower: 1800, virtualShifting: true),
            fitManufacturerID: 260,
            fitProductID: 1,
            nameMatchPatterns: ["zwift hub one", "zwift hub"],
            pairingNotes: "Pairs over FTMS for power, cadence, ERG, and SIM grade control."
        ),
        DeviceProfile(
            id: "zwift_ride_smart_frame",
            brand: "Zwift",
            modelName: "Ride Smart Frame",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .zwiftController],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 20, maxPower: 2200, calibration: false, virtualShifting: true),
            fitManufacturerID: 260,
            fitProductID: 20,
            nameMatchPatterns: ["zwift ride smart frame", "ride smart frame"],
            pairingNotes: "Dedicated smart frame paired with a direct-drive FTMS trainer; handlebar controls connect over Zwift Controller BLE."
        ),
        // -- Van Rysel --
        DeviceProfile(
            id: "van_rysel_d100",
            brand: "Van Rysel",
            modelName: "D100",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 6, maxPower: 600, virtualShifting: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["van rysel d100", "d100"],
            pairingNotes: "Compact direct-drive FTMS trainer supporting grades up to 6% and optional virtual shifting."
        ),
        DeviceProfile(
            id: "van_rysel_d500",
            brand: "Van Rysel",
            modelName: "D500",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 12, maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["van rysel d500", "d500"],
            pairingNotes: "Mid-range direct-drive trainer broadcasting power, cadence, and FTMS ERG/SIM resistance up to 12%."
        ),
        DeviceProfile(
            id: "van_rysel_d900",
            brand: "Van Rysel",
            modelName: "D900",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["van rysel d900", "d900"],
            pairingNotes: "High-output direct-drive FTMS trainer with simulated gradients up to 20% and 2000W peak."
        ),
        // -- ThinkRider --
        DeviceProfile(
            id: "thinkrider_x7_pro",
            brand: "ThinkRider",
            modelName: "X7 Pro",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["thinkrider x7", "thinkrider", "x7 pro"],
            pairingNotes: "Direct-drive smart trainer with built-in slight lateral rock and FTMS control."
        ),
        DeviceProfile(
            id: "thinkrider_x5_2_neo",
            brand: "ThinkRider",
            modelName: "X5-2 Neo",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 15, maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["thinkrider x5-2", "thinkrider x5", "x5-2 neo", "x5-2"],
            pairingNotes: "Direct-drive trainer with leaf-spring sway and Bluetooth FTMS / ANT+ FE-C."
        ),
        DeviceProfile(
            id: "thinkrider_x2_max",
            brand: "ThinkRider",
            modelName: "X2 Max",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 18, maxPower: 2000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["thinkrider x2 max", "thinkrider x2", "x2 max"],
            pairingNotes: "Compact direct-drive FTMS trainer with +/-2% accuracy."
        ),
        DeviceProfile(
            id: "thinkrider_a1",
            brand: "ThinkRider",
            modelName: "A1",
            category: .smartTrainer,
            supportedProtocols: [.cps, .csc, .antFEC],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 1200
            ),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["thinkrider a1", "a1"],
            pairingNotes: "Direct-drive fixed-resistance trainer broadcasting power, speed, and cadence over BLE CPS."
        ),
        // -- Magene --
        DeviceProfile(
            id: "magene_t300_t600",
            brand: "Magene",
            modelName: "T300 / T600",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -10, maxGrade: 22, maxPower: 2600),
            fitManufacturerID: 257,
            fitProductID: 600,
            nameMatchPatterns: ["magene t300", "magene t600", "t300", "t600"],
            pairingNotes: "Connects over FTMS. Use Magene Utility app to run spindown and firmware updates."
        ),
        DeviceProfile(
            id: "magene_t200",
            brand: "Magene",
            modelName: "T200",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1800),
            fitManufacturerID: 257,
            fitProductID: 200,
            nameMatchPatterns: ["magene t200", "t200"],
            pairingNotes: "Quiet direct-drive smart trainer supporting FTMS ERG and SIM up to 15%."
        ),
        DeviceProfile(
            id: "magene_t100",
            brand: "Magene",
            modelName: "T100",
            category: .smartTrainer,
            supportedProtocols: [.cps, .csc, .antFEC],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 700
            ),
            fitManufacturerID: 257,
            fitProductID: 100,
            nameMatchPatterns: ["magene t100", "t100"],
            pairingNotes: "Entry direct-drive fluid/magnetic trainer broadcasting power, cadence, and speed over BLE."
        ),
        DeviceProfile(
            id: "magene_gravat_2",
            brand: "Magene",
            modelName: "Gravat 2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 2500),
            fitManufacturerID: 257,
            fitProductID: 250,
            nameMatchPatterns: ["magene gravat", "gravat 2", "gravat"],
            pairingNotes: "Direct-drive FTMS trainer; calibrate via the Magene Utility app."
        ),
        // -- Cycplus --
        DeviceProfile(
            id: "cycplus_t2",
            brand: "Cycplus",
            modelName: "T2",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 15, maxPower: 2200, calibration: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus t2", "t2 trainer"],
            pairingNotes: "BLDC motor direct-drive trainer with self-calibration, virtual flywheel, and FTMS control."
        ),
        DeviceProfile(
            id: "cycplus_t2h",
            brand: "Cycplus",
            modelName: "T2H",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 15, maxPower: 2200, calibration: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus t2h", "t2h"],
            pairingNotes: "Updated T2 direct-drive BLDC smart trainer with integrated handle and FTMS control."
        ),
        DeviceProfile(
            id: "cycplus_t3",
            brand: "Cycplus",
            modelName: "T3",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 27, maxPower: 2500, calibration: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus t3", "t3 trainer"],
            pairingNotes: "Flagship BLDC direct-drive smart trainer supporting up to 27% simulated grade and self-calibration."
        ),
        // -- Xplova --
        DeviceProfile(
            id: "xplova_noza_v",
            brand: "Xplova",
            modelName: "NOZA V",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: -5, maxGrade: 20, maxPower: 2200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xplova noza v", "noza v"],
            pairingNotes: "Direct-drive smart trainer with integrated rocking feet and +/-2% power accuracy."
        ),
        DeviceProfile(
            id: "xplova_noza_s",
            brand: "Xplova",
            modelName: "NOZA S",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 18, maxPower: 2500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xplova noza s", "noza s"],
            pairingNotes: "Direct-drive FTMS trainer; use the Xplova Workout app for spindown calibration."
        ),
        DeviceProfile(
            id: "xplova_noza_one",
            brand: "Xplova",
            modelName: "NOZA One",
            category: .smartTrainer,
            supportedProtocols: [.cps, .csc, .antFEC],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 800
            ),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xplova noza one", "noza one"],
            pairingNotes: "Battery-powered direct-drive trainer broadcasting BLE CPS speed, cadence, and estimated power."
        ),
        // -- Zycle --
        DeviceProfile(
            id: "zycle_zpro",
            brand: "Zycle",
            modelName: "ZPro",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 15, maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["zycle zpro", "zpro"],
            pairingNotes: "Wheel-on smart trainer supporting Bluetooth FTMS and ANT+ FE-C."
        ),
        DeviceProfile(
            id: "zycle_zdrive",
            brand: "Zycle",
            modelName: "ZDrive",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 20, maxPower: 1800),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["zycle zdrive", "zdrive"],
            pairingNotes: "Direct-drive FTMS smart trainer with USB connectivity and up to 20% incline simulation."
        ),
        DeviceProfile(
            id: "zycle_zroller",
            brand: "Zycle",
            modelName: "ZRoller",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1200),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["zycle zroller", "zroller"],
            pairingNotes: "Interactive smart roller trainer supporting Bluetooth FTMS ERG/SIM resistance."
        ),
        // -- Specialty & Legacy Trainers --
        DeviceProfile(
            id: "4iiii_fliiiight",
            brand: "4iiii",
            modelName: "Fliiiight",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 7, maxPower: 2200),
            fitManufacturerID: 51,
            fitProductID: 100,
            nameMatchPatterns: ["4iiii fliiiight", "fliiiight"],
            pairingNotes: "Non-contact magnetic rim trainer; install rim magnets and pair over FTMS."
        ),
        DeviceProfile(
            id: "insideride_emotion_smart",
            brand: "InsideRide",
            modelName: "E-Motion Smart Rollers",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1000),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["insideride", "e-motion", "emotion smart"],
            pairingNotes: "Floating-frame smart rollers with Smart Control wireless resistance over BLE FTMS."
        ),
        DeviceProfile(
            id: "trutrainer_smartload",
            brand: "TruTrainer",
            modelName: "SmartLoad Rollers",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 12, maxPower: 1500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["trutrainer", "smartload"],
            pairingNotes: "Precision aluminum smart rollers with internal flywheel and FTMS resistance module."
        ),
        DeviceProfile(
            id: "bkool_smart_pro",
            brand: "Bkool",
            modelName: "Smart Pro",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 20, maxPower: 1200),
            fitManufacturerID: 67,
            fitProductID: 10,
            nameMatchPatterns: ["bkool smart pro", "bkool"],
            pairingNotes: "Ensure Bluetooth FTMS mode is enabled in Bkool Toolkit."
        ),
        DeviceProfile(
            id: "bkool_smart_go",
            brand: "Bkool",
            modelName: "Smart Go",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 8, maxPower: 800),
            fitManufacturerID: 67,
            fitProductID: 12,
            nameMatchPatterns: ["bkool smart go", "smart go"],
            pairingNotes: "Entry wheel-on smart trainer; enable FTMS compatibility via the Bkool Toolkit app."
        ),
        DeviceProfile(
            id: "bkool_smart_air",
            brand: "Bkool",
            modelName: "Smart Air",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .antFEC, .cps],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 25, maxPower: 3000),
            fitManufacturerID: 67,
            fitProductID: 15,
            nameMatchPatterns: ["bkool smart air", "smart air"],
            pairingNotes: "High-power direct-drive trainer supporting up to 3000W and 25% simulated incline."
        ),
        DeviceProfile(
            id: "kinetic_road_machine_control",
            brand: "Kurt Kinetic",
            modelName: "Road Machine Control",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1800),
            fitManufacturerID: 57,
            fitProductID: 20,
            nameMatchPatterns: ["kinetic control", "road machine control", "kurt kinetic control"],
            pairingNotes: "Update firmware using Kinetic Fit app to enable standard FTMS control."
        ),
        DeviceProfile(
            id: "kinetic_rock_and_roll_control",
            brand: "Kurt Kinetic",
            modelName: "Rock and Roll Control",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 10, maxPower: 1800),
            fitManufacturerID: 57,
            fitProductID: 22,
            nameMatchPatterns: ["rock and roll control", "r&r control"],
            pairingNotes: "Lateral-sway wheel-on smart trainer with FTMS ERG and SIM control."
        ),
        DeviceProfile(
            id: "kinetic_r1",
            brand: "Kurt Kinetic",
            modelName: "R1",
            category: .smartTrainer,
            supportedProtocols: [.ftms, .cps, .antFEC],
            capabilities: smartTrainerCaps(minGrade: 0, maxGrade: 20, maxPower: 2000),
            fitManufacturerID: 57,
            fitProductID: 30,
            nameMatchPatterns: ["kinetic r1", "kurt kinetic r1"],
            pairingNotes: "Direct-drive smart trainer featuring built-in Rock and Roll lateral movement."
        ),

        // ---------------------------------------------------------------------
        // MARK: Classic Trainers (15)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "kinetic_road_machine",
            brand: "Kurt Kinetic",
            modelName: "Road Machine",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 57,
            fitProductID: 1,
            nameMatchPatterns: ["road machine", "inride"],
            pairingNotes: "Pair a wheel speed sensor or Kinetic inRide pod and choose the matching virtual power curve."
        ),
        DeviceProfile(
            id: "kinetic_rock_and_roll_fluid",
            brand: "Kurt Kinetic",
            modelName: "Rock and Roll Fluid",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 57,
            fitProductID: 2,
            nameMatchPatterns: ["rock and roll fluid", "kinetic rock and roll"],
            pairingNotes: "Pair a rear-wheel BLE speed sensor and select the Kinetic Fluid virtual power curve."
        ),
        DeviceProfile(
            id: "saris_fluid2",
            brand: "Saris",
            modelName: "CycleOps Fluid2",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 50,
            fitProductID: 2,
            nameMatchPatterns: ["fluid2", "cycleops fluid2", "saris fluid2"],
            pairingNotes: "Requires a rear-wheel BLE speed sensor; power is estimated from speed using the Fluid2 curve."
        ),
        DeviceProfile(
            id: "saris_magneto",
            brand: "Saris",
            modelName: "Magneto",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 50,
            fitProductID: 3,
            nameMatchPatterns: ["saris magneto", "cycleops magneto", "magneto"],
            pairingNotes: "Progressive magnetic wheel-on trainer; pair a rear-wheel BLE speed sensor for virtual power."
        ),
        DeviceProfile(
            id: "tacx_boost",
            brand: "Garmin Tacx",
            modelName: "Boost (T2500)",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 89,
            fitProductID: 2500,
            nameMatchPatterns: ["garmin tacx boost", "tacx boost", "t2500"],
            pairingNotes: "Pair the included Speed Sensor 2 (BLE CSC) and select your handlebar resistance lever position."
        ),
        DeviceProfile(
            id: "tacx_blue_motion",
            brand: "Garmin Tacx",
            modelName: "Blue Motion (T2600)",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 89,
            fitProductID: 2600,
            nameMatchPatterns: ["garmin tacx blue motion", "blue motion", "tacx blue", "t2600"],
            pairingNotes: "Pair a rear-wheel speed sensor and set resistance lever position as specified by the curve."
        ),
        DeviceProfile(
            id: "tacx_blue_matic",
            brand: "Garmin Tacx",
            modelName: "Blue Matic (T2650)",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 89,
            fitProductID: 2650,
            nameMatchPatterns: ["garmin tacx blue matic", "tacx blue matic", "blue matic", "t2650"],
            pairingNotes: "10-position magnetic trainer; pair a rear-wheel BLE speed sensor for virtual power estimation."
        ),
        DeviceProfile(
            id: "tacx_galaxia_antares",
            brand: "Garmin Tacx",
            modelName: "Galaxia / Antares Rollers",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 89,
            fitProductID: 1100,
            nameMatchPatterns: ["tacx galaxia", "tacx antares", "galaxia", "antares"],
            pairingNotes: "Conical free-motion rollers; pair a wheel speed sensor or power meter for live telemetry."
        ),
        DeviceProfile(
            id: "elite_qubo_fluid",
            brand: "Elite",
            modelName: "Qubo Fluid",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 86,
            fitProductID: 50,
            nameMatchPatterns: ["qubo fluid", "elite qubo fluid"],
            pairingNotes: "Fluid Elastogel roller trainer; pair a rear-wheel speed sensor or Misuro B+ pod."
        ),
        DeviceProfile(
            id: "elite_novo_force",
            brand: "Elite",
            modelName: "Novo Force",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 86,
            fitProductID: 52,
            nameMatchPatterns: ["novo force", "elite novo"],
            pairingNotes: "8-level magnetic resistance trainer; pair with a BLE speed sensor for virtual power."
        ),
        DeviceProfile(
            id: "minoura_magride",
            brand: "Minoura",
            modelName: "MagRide",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["minoura magride", "magride", "minoura"],
            pairingNotes: "Classic magnetic wheel-on trainer; pair a BLE rear-wheel speed sensor."
        ),
        DeviceProfile(
            id: "feedback_omnium_overdrive",
            brand: "Feedback Sports",
            modelName: "Omnium Over-Drive",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["omnium over-drive", "omnium overdrive", "feedback omnium"],
            pairingNotes: "Portable fork-mount roller trainer; pair a rear-wheel speed sensor or bike power meter."
        ),
        DeviceProfile(
            id: "generic_fluid_trainer",
            brand: "Generic",
            modelName: "Fluid Trainer",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["generic fluid", "fluid trainer"],
            pairingNotes: "Use with any BLE rear-wheel speed sensor for virtual power estimation."
        ),
        DeviceProfile(
            id: "generic_magnetic_trainer",
            brand: "Generic",
            modelName: "Magnetic Trainer",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["generic magnetic", "magnetic trainer"],
            pairingNotes: "Use with a BLE speed sensor and keep the handlebar resistance lever at the middle setting."
        ),
        DeviceProfile(
            id: "indoor_rollers",
            brand: "Generic",
            modelName: "Indoor Rollers",
            category: .classicTrainer,
            supportedProtocols: [.csc],
            capabilities: classicTrainerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["indoor rollers", "rollers"],
            pairingNotes: "Pair a wheel speed sensor or power meter for distance, speed, and power estimation."
        ),

        // ---------------------------------------------------------------------
        // MARK: Power Meters (45)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "garmin_rally_vector",
            brand: "Garmin",
            modelName: "Rally RS/RK/XC & Vector 3",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 1,
            fitProductID: 3630,
            nameMatchPatterns: ["garmin rally", "vector 3", "vector"],
            pairingNotes: "Spin the cranks to wake; pairs via Cycling Power Service with left/right balance."
        ),
        DeviceProfile(
            id: "garmin_rally_rs200_rs100",
            brand: "Garmin",
            modelName: "Rally RS200 / RS100",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 1,
            fitProductID: 3631,
            nameMatchPatterns: ["rally rs200", "rally rs100", "rally rs"],
            pairingNotes: "SPD-SL road pedal power meters; RS200 reports full L/R balance and cycling dynamics."
        ),
        DeviceProfile(
            id: "garmin_rally_rk200_rk100",
            brand: "Garmin",
            modelName: "Rally RK200 / RK100",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 1,
            fitProductID: 3632,
            nameMatchPatterns: ["rally rk200", "rally rk100", "rally rk"],
            pairingNotes: "LOOK KEO road pedal power meters broadcasting standard Bluetooth CPS."
        ),
        DeviceProfile(
            id: "garmin_rally_xc200_xc100",
            brand: "Garmin",
            modelName: "Rally XC200 / XC100",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 1,
            fitProductID: 3633,
            nameMatchPatterns: ["rally xc200", "rally xc100", "rally xc"],
            pairingNotes: "SPD gravel/MTB pedal power meters broadcasting standard Bluetooth CPS."
        ),
        DeviceProfile(
            id: "garmin_vector_3s",
            brand: "Garmin",
            modelName: "Vector 3S",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 1,
            fitProductID: 2787,
            nameMatchPatterns: ["vector 3s"],
            pairingNotes: "Single-sided pedal power meter broadcasting doubled left power and cadence over CPS."
        ),
        DeviceProfile(
            id: "favero_assioma_duo",
            brand: "Favero",
            modelName: "Assioma DUO",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 263,
            fitProductID: 1,
            nameMatchPatterns: ["assioma duo", "favero assioma", "assioma"],
            pairingNotes: "Pair the left pedal (primary) over Bluetooth CPS to receive combined power, cadence, and balance."
        ),
        DeviceProfile(
            id: "favero_assioma_uno",
            brand: "Favero",
            modelName: "Assioma UNO",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 263,
            fitProductID: 2,
            nameMatchPatterns: ["assioma uno"],
            pairingNotes: "Single-sided road power pedal broadcasting power and cadence over BLE CPS."
        ),
        DeviceProfile(
            id: "favero_assioma_duo_shi",
            brand: "Favero",
            modelName: "Assioma DUO-Shi",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 263,
            fitProductID: 3,
            nameMatchPatterns: ["assioma duo-shi", "duo-shi"],
            pairingNotes: "Dual-sided spindle power meters for Shimano SPD-SL pedal bodies; pair the left spindle."
        ),
        DeviceProfile(
            id: "favero_assioma_pro_mx",
            brand: "Favero",
            modelName: "Assioma PRO MX-2 / MX-1",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 263,
            fitProductID: 10,
            nameMatchPatterns: ["assioma pro mx-2", "assioma pro mx-1", "assioma pro mx", "pro mx-2", "pro mx-1"],
            pairingNotes: "SPD MTB/gravel power pedals; spin cranks to wake before pairing over BLE CPS."
        ),
        DeviceProfile(
            id: "quarq_dzero_axs",
            brand: "Quarq",
            modelName: "DZero DUB / SRAM AXS",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 7,
            fitProductID: 100,
            nameMatchPatterns: ["quarq dzero", "quarq", "dzero dub", "dzero"],
            pairingNotes: "Backpedal once to wake the spider. Pairs via standard Bluetooth CPS."
        ),
        DeviceProfile(
            id: "quarq_dfour",
            brand: "Quarq",
            modelName: "DFour DUB",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 7,
            fitProductID: 105,
            nameMatchPatterns: ["quarq dfour", "dfour"],
            pairingNotes: "4-bolt Shimano chainring-compatible spider power meter with auto-zero calibration."
        ),
        DeviceProfile(
            id: "sram_red_axs_pm",
            brand: "SRAM",
            modelName: "RED AXS Power Meter",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 268,
            fitProductID: 10,
            nameMatchPatterns: ["sram red axs", "red axs power", "red axs"],
            pairingNotes: "Integrated spider power meter broadcasting dual-sided estimated balance over BLE CPS."
        ),
        DeviceProfile(
            id: "sram_force_axs_pm",
            brand: "SRAM",
            modelName: "Force AXS Power Meter",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 268,
            fitProductID: 12,
            nameMatchPatterns: ["sram force axs", "force axs power", "force axs"],
            pairingNotes: "Spider or spindle-based AXS power meter; backpedal to wake BLE CPS."
        ),
        DeviceProfile(
            id: "sram_rival_axs_pm",
            brand: "SRAM",
            modelName: "Rival AXS Power Meter",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 268,
            fitProductID: 14,
            nameMatchPatterns: ["sram rival axs", "rival axs power", "rival axs"],
            pairingNotes: "Left-side DUB spindle power meter broadcasting doubled power and cadence over CPS."
        ),
        DeviceProfile(
            id: "sram_eagle_axs_pm",
            brand: "SRAM",
            modelName: "XX SL / X0 Eagle AXS Power Meter",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 268,
            fitProductID: 18,
            nameMatchPatterns: ["xx sl", "x0 eagle axs", "eagle axs power"],
            pairingNotes: "MTB T-Type spider/spindle power meter broadcasting BLE CPS with MagicZero auto-zero."
        ),
        DeviceProfile(
            id: "stages_power_lr",
            brand: "Stages",
            modelName: "Power Gen 3 L / LR / R",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 69,
            fitProductID: 1,
            nameMatchPatterns: ["stages power", "stages gen 3", "stages lr", "stages l", "stages r", "stages"],
            pairingNotes: "Rotate crank to wake; pair the left arm for combined LR output over CPS."
        ),
        DeviceProfile(
            id: "4iiii_precision_3_plus",
            brand: "4iiii",
            modelName: "Precision 3+ / Pro",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 51,
            fitProductID: 30,
            nameMatchPatterns: ["4iiii precision", "precision 3+ pro", "precision 3+", "precision 3", "4iiii"],
            pairingNotes: "Rotate crank arms twice to wake the pod before scanning."
        ),
        DeviceProfile(
            id: "4iiii_podiiiium",
            brand: "4iiii",
            modelName: "Podiiiium / Podiiiium Pro",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 51,
            fitProductID: 20,
            nameMatchPatterns: ["podiiiium"],
            pairingNotes: "Rechargeable crank-arm power meter broadcasting over Bluetooth CPS."
        ),
        DeviceProfile(
            id: "wahoo_powrlink_zero",
            brand: "Wahoo",
            modelName: "POWRLINK ZERO Dual / Single",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 32,
            fitProductID: 700,
            nameMatchPatterns: ["powrlink zero dual", "powrlink zero single", "powrlink zero", "powrlink"],
            pairingNotes: "Wake pedals by spinning cranks; auto-zero calibration runs before riding."
        ),
        DeviceProfile(
            id: "shimano_dura_ace_r9200p",
            brand: "Shimano",
            modelName: "Dura-Ace R9200-P",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 41,
            fitProductID: 9200,
            nameMatchPatterns: ["r9200-p", "fc-r9200", "dura-ace r9200"],
            pairingNotes: "Press the control button or spin cranks to wake Bluetooth LE advertising."
        ),
        DeviceProfile(
            id: "shimano_ultegra_r8100p",
            brand: "Shimano",
            modelName: "Ultegra R8100-P",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 41,
            fitProductID: 8100,
            nameMatchPatterns: ["r8100-p", "fc-r8100", "ultegra r8100"],
            pairingNotes: "Dual-sided crank power meter broadcasting power, cadence, and L/R balance over BLE CPS."
        ),
        DeviceProfile(
            id: "shimano_dura_ace_r9100p",
            brand: "Shimano",
            modelName: "Dura-Ace R9100-P",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 41,
            fitProductID: 9100,
            nameMatchPatterns: ["r9100-p", "fc-r9100", "shimano power"],
            pairingNotes: "Press the transmitter unit button to wake Bluetooth LE CPS advertising."
        ),
        DeviceProfile(
            id: "rotor_inpower",
            brand: "Rotor",
            modelName: "INpower DM",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 60,
            fitProductID: 1,
            nameMatchPatterns: ["inpower dm", "inpower", "rotor"],
            pairingNotes: "Connects over Bluetooth CPS; ensure BLE mode is enabled in Rotor Power app."
        ),
        DeviceProfile(
            id: "rotor_2inpower_dm",
            brand: "Rotor",
            modelName: "2INpower DM",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 60,
            fitProductID: 2,
            nameMatchPatterns: ["2inpower dm", "2inpower"],
            pairingNotes: "Dual-sided axle + crank power meter broadcasting L/R balance over BLE CPS."
        ),
        DeviceProfile(
            id: "rotor_inspider",
            brand: "Rotor",
            modelName: "INspider",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 60,
            fitProductID: 5,
            nameMatchPatterns: ["inspider", "rotor inspider"],
            pairingNotes: "Direct-mount spider power meter broadcasting combined power, cadence, and balance."
        ),
        DeviceProfile(
            id: "srm_origin",
            brand: "SRM",
            modelName: "Origin",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 6,
            fitProductID: 100,
            nameMatchPatterns: ["srm origin", "srm power"],
            pairingNotes: "Rotate cranks to activate the Bluetooth CPS channel."
        ),
        DeviceProfile(
            id: "srm_pm9",
            brand: "SRM",
            modelName: "PM9",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 6,
            fitProductID: 109,
            nameMatchPatterns: ["srm pm9", "pm9"],
            pairingNotes: "Accelerometer-based spider power meter with dual-BLE CPS and magnetless cadence."
        ),
        DeviceProfile(
            id: "srm_x_power",
            brand: "SRM",
            modelName: "X-Power",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 6,
            fitProductID: 120,
            nameMatchPatterns: ["srm x-power", "x-power"],
            pairingNotes: "SPD off-road pedal power meter transmitting power, cadence, and L/R balance over BLE CPS."
        ),
        DeviceProfile(
            id: "power2max_ng",
            brand: "Power2Max",
            modelName: "NG",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 99,
            fitProductID: 10,
            nameMatchPatterns: ["power2max ng", "p2m ng"],
            pairingNotes: "Rechargeable spider power meter with +/-1% accuracy and standard BLE CPS."
        ),
        DeviceProfile(
            id: "power2max_ngeco",
            brand: "Power2Max",
            modelName: "NGeco",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 99,
            fitProductID: 11,
            nameMatchPatterns: ["power2max ngeco", "ngeco", "power2max"],
            pairingNotes: "Coin-cell spider power meter broadcasting power and cadence over BLE CPS."
        ),
        DeviceProfile(
            id: "look_exakt",
            brand: "LOOK",
            modelName: "Exakt",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["look exakt", "exakt"],
            pairingNotes: "KEO blade power pedals; spin cranks to wake BLE CPS."
        ),
        DeviceProfile(
            id: "powertap_p1_p2",
            brand: "PowerTap",
            modelName: "P2",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 50,
            fitProductID: 52,
            nameMatchPatterns: ["powertap p2", "powertap"],
            pairingNotes: "Wake pedals by rotating crank arms; left pedal relays combined power."
        ),
        DeviceProfile(
            id: "powertap_p1",
            brand: "PowerTap",
            modelName: "P1",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 50,
            fitProductID: 50,
            nameMatchPatterns: ["powertap p1"],
            pairingNotes: "Dual-sided AAA pedal power meter broadcasting combined power and balance over BLE CPS."
        ),
        DeviceProfile(
            id: "powertap_c1",
            brand: "PowerTap",
            modelName: "C1",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 50,
            fitProductID: 55,
            nameMatchPatterns: ["powertap c1"],
            pairingNotes: "Chainring-mounted power meter broadcasting power, cadence, and estimated balance."
        ),
        DeviceProfile(
            id: "powertap_g3",
            brand: "PowerTap",
            modelName: "G3",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false, cadence: false),
            fitManufacturerID: 50,
            fitProductID: 40,
            nameMatchPatterns: ["powertap g3"],
            pairingNotes: "Rear-hub power meter; use with a Bluetooth-capable hub cap to advertise BLE CPS."
        ),
        DeviceProfile(
            id: "magene_p505_pes",
            brand: "Magene",
            modelName: "PES P505",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 257,
            fitProductID: 505,
            nameMatchPatterns: ["magene p505", "p505", "pes-p505", "magene pes"],
            pairingNotes: "Spider-based BLE CPS power meter with cadence and estimated left/right balance."
        ),
        DeviceProfile(
            id: "magene_p325_cs",
            brand: "Magene",
            modelName: "P325 CS",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 257,
            fitProductID: 325,
            nameMatchPatterns: ["magene p325", "p325 cs", "p325"],
            pairingNotes: "Dual-sided crankset power meter broadcasting BLE CPS with L/R balance."
        ),
        DeviceProfile(
            id: "sigeyi_axo",
            brand: "Sigeyi",
            modelName: "AXO",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["sigeyi axo", "sigeyi"],
            pairingNotes: "Spider-based power meter broadcasting BLE CPS with cadence and estimated balance."
        ),
        DeviceProfile(
            id: "xcadey_xpower_s",
            brand: "XCadey",
            modelName: "XPOWER-S",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xcadey xpower", "xpower-s", "xcadey"],
            pairingNotes: "Spider-based power meter compatible with standard BLE Cycling Power Service."
        ),
        DeviceProfile(
            id: "specialized_power_cranks",
            brand: "Specialized",
            modelName: "Power Cranks",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["specialized power", "s-works power cranks"],
            pairingNotes: "Dual- or single-sided S-Works crank-arm power meter broadcasting over BLE CPS."
        ),
        DeviceProfile(
            id: "giant_power_pro",
            brand: "Giant",
            modelName: "Power Pro",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["giant power pro", "power pro"],
            pairingNotes: "Dual-sided rechargeable Shimano crank power meter broadcasting BLE CPS."
        ),
        DeviceProfile(
            id: "verve_infocrank",
            brand: "Verve",
            modelName: "InfoCrank",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["verve infocrank", "infocrank"],
            pairingNotes: "Independent dual-sided crank power meter with BLE CPS firmware support."
        ),
        DeviceProfile(
            id: "velocomp_powerpod_ble",
            brand: "Velocomp",
            modelName: "PowerPod BLE",
            category: .powerMeter,
            supportedProtocols: [.cps],
            capabilities: powerMeterCaps(lrBalance: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["powerpod ble", "powerpod", "velocomp powerpod"],
            pairingNotes: "Opposing-force aerodynamic power meter mounted on handlebars; broadcasts over BLE CPS."
        ),

        // ---------------------------------------------------------------------
        // MARK: Speed & Cadence Sensors (20)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "wahoo_rpm_speed",
            brand: "Wahoo",
            modelName: "RPM Speed",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedOnlyCaps,
            fitManufacturerID: 32,
            fitProductID: 201,
            nameMatchPatterns: ["wahoo spd", "rpm speed"],
            pairingNotes: "Hub-mounted wheel speed sensor. Configure wheel circumference in Settings for accurate speed."
        ),
        DeviceProfile(
            id: "wahoo_rpm_cadence",
            brand: "Wahoo",
            modelName: "RPM Cadence",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: cadenceOnlyCaps,
            fitManufacturerID: 32,
            fitProductID: 202,
            nameMatchPatterns: ["wahoo cad", "rpm cadence"],
            pairingNotes: "Crank-arm or shoe-mounted cadence sensor advertising over BLE CSC."
        ),
        DeviceProfile(
            id: "wahoo_blue_sc",
            brand: "Wahoo",
            modelName: "Blue SC",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 32,
            fitProductID: 200,
            nameMatchPatterns: ["blue sc", "wahoo sc"],
            pairingNotes: "Combined chainstay speed and cadence sensor using magnets."
        ),
        DeviceProfile(
            id: "garmin_speed_2",
            brand: "Garmin",
            modelName: "Speed Sensor 2",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedOnlyCaps,
            fitManufacturerID: 1,
            fitProductID: 3340,
            nameMatchPatterns: ["garmin speed", "speed sensor 2", "spd-"],
            pairingNotes: "Spin wheel twice to wake BLE CSC broadcast."
        ),
        DeviceProfile(
            id: "garmin_cadence_2",
            brand: "Garmin",
            modelName: "Cadence Sensor 2",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: cadenceOnlyCaps,
            fitManufacturerID: 1,
            fitProductID: 3341,
            nameMatchPatterns: ["garmin cadence", "cadence sensor 2", "cad-"],
            pairingNotes: "Spin crank twice to wake BLE CSC broadcast."
        ),
        DeviceProfile(
            id: "magene_s3_plus",
            brand: "Magene",
            modelName: "S3+ / S314",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 257,
            fitProductID: 314,
            nameMatchPatterns: ["magene s3", "s3+", "s314"],
            pairingNotes: "Reinstall battery to switch between speed mode (green LED) and cadence mode (red LED)."
        ),
        DeviceProfile(
            id: "coospo_bk467_bk805",
            brand: "Coospo",
            modelName: "BK467 / BK805",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["bk467", "bk805"],
            pairingNotes: "Broadcasts standard BLE Cycling Speed & Cadence (0x1816)."
        ),
        DeviceProfile(
            id: "bontrager_duotrap_s",
            brand: "Bontrager",
            modelName: "DuoTrap S",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["duotrap s", "duotrap", "bontrager"],
            pairingNotes: "Integrated frame speed & cadence sensor for Trek bikes."
        ),
        DeviceProfile(
            id: "bontrager_interchange_combo",
            brand: "Bontrager",
            modelName: "Interchange Digital Combo",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["interchange digital", "bontrager combo"],
            pairingNotes: "Dual speed and cadence sensor mounted on the rear chainstay."
        ),
        DeviceProfile(
            id: "polar_speed_cadence_ble",
            brand: "Polar",
            modelName: "Cadence/Speed BLE",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 123,
            fitProductID: 10,
            nameMatchPatterns: ["polar cad", "polar spd", "polar speed", "polar cadence"],
            pairingNotes: "Pairs over standard BLE CSC service (0x1816)."
        ),
        DeviceProfile(
            id: "bryton_smart_sc",
            brand: "Bryton",
            modelName: "Smart Speed/Cadence",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 267,
            fitProductID: 20,
            nameMatchPatterns: ["bryton spd", "bryton cad", "bryton smart"],
            pairingNotes: "Spin wheel or crank to wake; uses BLE CSC."
        ),
        DeviceProfile(
            id: "igpsport_spd70_cad70",
            brand: "iGPSPORT",
            modelName: "SPD70 / CAD70",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["spd70", "cad70", "igpsport spd", "igpsport cad"],
            pairingNotes: "Wake sensor with a quick rotation before scanning."
        ),
        DeviceProfile(
            id: "xoss_vortex",
            brand: "XOSS",
            modelName: "Vortex",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xoss vortex"],
            pairingNotes: "Switch between speed and cadence modes via the XOSS app; broadcasts standard BLE CSC."
        ),
        DeviceProfile(
            id: "cycplus_c3",
            brand: "Cycplus",
            modelName: "C3",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus c3", "cycplus spd", "cycplus cad"],
            pairingNotes: "Toggle physical switch to select speed or cadence mode before pairing."
        ),
        DeviceProfile(
            id: "cateye_isc12",
            brand: "Cateye",
            modelName: "ISC-12",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["isc-12", "cateye isc"],
            pairingNotes: "Integrated chainstay speed and cadence sensor broadcasting Bluetooth LE CSC."
        ),
        DeviceProfile(
            id: "giant_ridesense",
            brand: "Giant",
            modelName: "RideSense",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["ridesense", "giant ridesense"],
            pairingNotes: "Frame-integrated ANT+/BLE speed and cadence sensor for Giant and Liv bikes."
        ),
        DeviceProfile(
            id: "sigma_duo_magnetless",
            brand: "Sigma",
            modelName: "Duo Magnetless",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 70,
            fitProductID: 15,
            nameMatchPatterns: ["sigma duo", "duo magnetless"],
            pairingNotes: "Magnetless hub speed and crank cadence sensors using BLE CSC (0x1816)."
        ),
        DeviceProfile(
            id: "lezyne_cadence_speed_flow",
            brand: "Lezyne",
            modelName: "Cadence Speed Flow",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 259,
            fitProductID: 20,
            nameMatchPatterns: ["cadence speed flow", "lezyne csc"],
            pairingNotes: "Dual speed and cadence sensor broadcasting standard Bluetooth Smart CSC."
        ),
        DeviceProfile(
            id: "moofit_sc",
            brand: "Moofit",
            modelName: "Speed / Cadence",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: speedCadenceCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["moofit cs", "moofit spd", "moofit cad"],
            pairingNotes: "Reinsert battery to toggle speed vs. cadence mode; pairs over BLE CSC."
        ),
        DeviceProfile(
            id: "stages_cadence",
            brand: "Stages",
            modelName: "Cadence",
            category: .speedCadence,
            supportedProtocols: [.csc],
            capabilities: cadenceOnlyCaps,
            fitManufacturerID: 69,
            fitProductID: 15,
            nameMatchPatterns: ["stages cadence"],
            pairingNotes: "Magnetless crank-arm cadence sensor broadcasting over BLE CSC."
        ),

        // ---------------------------------------------------------------------
        // MARK: Heart Rate Monitors (43)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "wahoo_tickr",
            brand: "Wahoo",
            modelName: "TICKR",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 32,
            fitProductID: 100,
            nameMatchPatterns: ["wahoo tickr", "tickr"],
            pairingNotes: "Moisten chest strap electrodes before snapping in the pod."
        ),
        DeviceProfile(
            id: "wahoo_tickr_gen2",
            brand: "Wahoo",
            modelName: "TICKR Gen 2",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 32,
            fitProductID: 103,
            nameMatchPatterns: ["tickr gen 2", "tickr 2"],
            pairingNotes: "Supports up to 3 simultaneous Bluetooth LE connections with RR-interval HRV data."
        ),
        DeviceProfile(
            id: "wahoo_tickr_x",
            brand: "Wahoo",
            modelName: "TICKR X",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 32,
            fitProductID: 101,
            nameMatchPatterns: ["tickr x"],
            pairingNotes: "Supports up to 3 concurrent Bluetooth connections with RR-interval HRV data."
        ),
        DeviceProfile(
            id: "wahoo_tickr_fit",
            brand: "Wahoo",
            modelName: "TICKR FIT",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 32,
            fitProductID: 102,
            nameMatchPatterns: ["tickr fit"],
            pairingNotes: "Optical armband; hold button until blue LED pulses."
        ),
        DeviceProfile(
            id: "wahoo_trackr_hr",
            brand: "Wahoo",
            modelName: "TRACKR HEART RATE",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 32,
            fitProductID: 110,
            nameMatchPatterns: ["trackr hr", "trackr heart rate"],
            pairingNotes: "Rechargeable chest strap supporting multi-channel BLE HRM."
        ),
        DeviceProfile(
            id: "polar_h10",
            brand: "Polar",
            modelName: "H10",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 123,
            fitProductID: 100,
            nameMatchPatterns: ["polar h10", "h10"],
            pairingNotes: "Reference-grade ECG chest strap with dual Bluetooth LE channels and accurate HRV."
        ),
        DeviceProfile(
            id: "polar_h9",
            brand: "Polar",
            modelName: "H9",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 123,
            fitProductID: 99,
            nameMatchPatterns: ["polar h9", "h9"],
            pairingNotes: "Single Bluetooth LE HRM channel with ECG accuracy."
        ),
        DeviceProfile(
            id: "polar_h7",
            brand: "Polar",
            modelName: "H7",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 123,
            fitProductID: 95,
            nameMatchPatterns: ["polar h7", "h7"],
            pairingNotes: "Classic single-channel BLE ECG chest strap broadcasting heart rate and RR intervals."
        ),
        DeviceProfile(
            id: "polar_verity_sense",
            brand: "Polar",
            modelName: "Verity Sense",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 123,
            fitProductID: 105,
            nameMatchPatterns: ["verity sense", "polar verity"],
            pairingNotes: "Optical armband; select Heart Rate mode (green LED) to broadcast live BPM."
        ),
        DeviceProfile(
            id: "polar_oh1_plus",
            brand: "Polar",
            modelName: "OH1+",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 123,
            fitProductID: 103,
            nameMatchPatterns: ["polar oh1", "oh1+", "oh1"],
            pairingNotes: "Optical arm/temple strap broadcasting standard BLE Heart Rate Service."
        ),
        DeviceProfile(
            id: "garmin_hrm_pro_plus",
            brand: "Garmin",
            modelName: "HRM-Pro Plus",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 1,
            fitProductID: 4135,
            nameMatchPatterns: ["hrm-pro plus", "hrm-pro+", "hrm pro plus"],
            pairingNotes: "Supports up to 3 concurrent Bluetooth LE HRM connections."
        ),
        DeviceProfile(
            id: "garmin_hrm_pro",
            brand: "Garmin",
            modelName: "HRM-Pro",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 1,
            fitProductID: 3300,
            nameMatchPatterns: ["hrm-pro", "hrm pro"],
            pairingNotes: "Dual BLE HRM chest strap; wet electrodes before wearing."
        ),
        DeviceProfile(
            id: "garmin_hrm_dual",
            brand: "Garmin",
            modelName: "HRM-Dual",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 1,
            fitProductID: 3299,
            nameMatchPatterns: ["hrm-dual", "hrm dual"],
            pairingNotes: "Dual Bluetooth LE + ANT+ chest strap."
        ),
        DeviceProfile(
            id: "garmin_hrm_fit",
            brand: "Garmin",
            modelName: "HRM-Fit",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 1,
            fitProductID: 4440,
            nameMatchPatterns: ["hrm-fit", "hrm fit"],
            pairingNotes: "Clip-on sports bra heart rate monitor with multi-channel BLE."
        ),
        DeviceProfile(
            id: "coospo_h808s",
            brand: "Coospo",
            modelName: "H808S",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["h808s", "coospo h808"],
            pairingNotes: "Chest strap with audio beep on wear; connects via BLE HRM."
        ),
        DeviceProfile(
            id: "coospo_h9z",
            brand: "Coospo",
            modelName: "H9Z",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["h9z", "coospo h9z"],
            pairingNotes: "Rechargeable chest strap with HR zone LED and dual BLE HRM support."
        ),
        DeviceProfile(
            id: "coospo_h6",
            brand: "Coospo",
            modelName: "H6",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["coospo h6", "h6"],
            pairingNotes: "Affordable BLE + ANT+ ECG chest strap."
        ),
        DeviceProfile(
            id: "coospo_hw807",
            brand: "Coospo",
            modelName: "HW807",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["hw807"],
            pairingNotes: "Optical armband with HR zone LED indicator."
        ),
        DeviceProfile(
            id: "coospo_hw9",
            brand: "Coospo",
            modelName: "HW9",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["hw9"],
            pairingNotes: "Optical armband supporting dual BLE heart rate broadcasting."
        ),
        DeviceProfile(
            id: "coospo_hw706",
            brand: "Coospo",
            modelName: "HW706",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["hw706"],
            pairingNotes: "Lightweight optical armband broadcasting standard Bluetooth LE HRM."
        ),
        DeviceProfile(
            id: "magene_h603",
            brand: "Magene",
            modelName: "H603",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 257,
            fitProductID: 603,
            nameMatchPatterns: ["magene h603", "h603"],
            pairingNotes: "Split-design chest strap HRM with dual BLE/ANT+ and HRV RR-interval support."
        ),
        DeviceProfile(
            id: "magene_h303",
            brand: "Magene",
            modelName: "H303",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 257,
            fitProductID: 303,
            nameMatchPatterns: ["magene h303", "h303"],
            pairingNotes: "Chest strap HRM supporting standard Bluetooth LE Heart Rate Service."
        ),
        DeviceProfile(
            id: "magene_h64",
            brand: "Magene",
            modelName: "H64",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 257,
            fitProductID: 64,
            nameMatchPatterns: ["magene h64", "h64"],
            pairingNotes: "Lightweight BLE + ANT+ chest strap."
        ),
        DeviceProfile(
            id: "coros_hrm",
            brand: "Coros",
            modelName: "Heart Rate Monitor",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 294,
            fitProductID: 100,
            nameMatchPatterns: ["coros hr", "coros heart rate", "coros hrm"],
            pairingNotes: "Optical armband wakes automatically when placed on the arm."
        ),
        DeviceProfile(
            id: "scosche_rhythm",
            brand: "Scosche",
            modelName: "Rhythm+ / Rhythm24",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["rhythm24", "rhythm+", "rhythm", "scosche"],
            pairingNotes: "Optical forearm heart rate monitor using standard BLE HRM."
        ),
        DeviceProfile(
            id: "scosche_rhythm_plus_2",
            brand: "Scosche",
            modelName: "Rhythm+ 2.0",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["rhythm+ 2.0", "rhythm+2", "rhythm 2.0"],
            pairingNotes: "Updated optical armband with multi-color sensor array and dual BLE/ANT+ broadcast."
        ),
        DeviceProfile(
            id: "whoop_4",
            brand: "WHOOP",
            modelName: "4.0 (Broadcast HR)",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["whoop 4", "whoop"],
            pairingNotes: "Enable 'Broadcast Heart Rate' in the WHOOP app settings before scanning."
        ),
        DeviceProfile(
            id: "suunto_smart_belt",
            brand: "Suunto",
            modelName: "Smart Heart Rate Belt",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 23,
            fitProductID: 50,
            nameMatchPatterns: ["suunto smart", "suunto hr"],
            pairingNotes: "Compact chest strap broadcasting BLE HRM and RR intervals."
        ),
        DeviceProfile(
            id: "myzone_mz_switch",
            brand: "Myzone",
            modelName: "MZ-Switch",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["mz-switch", "myzone"],
            pairingNotes: "Supports chest, wrist, and forearm optical wear with BLE HRM broadcast."
        ),
        DeviceProfile(
            id: "myzone_mz_3",
            brand: "Myzone",
            modelName: "MZ-3",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["mz-3", "myzone mz-3"],
            pairingNotes: "Classic ECG chest strap broadcasting live BPM over BLE Heart Rate Service."
        ),
        DeviceProfile(
            id: "sigma_r1_duo",
            brand: "Sigma",
            modelName: "R1 Duo",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 70,
            fitProductID: 10,
            nameMatchPatterns: ["r1 duo", "sigma r1"],
            pairingNotes: "Dual BLE + ANT+ ECG chest strap with RR-interval HRV telemetry."
        ),
        DeviceProfile(
            id: "decathlon_kiprun_hrb_500",
            brand: "Decathlon",
            modelName: "Kalenji Dual / Kiprun HRB 500",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["kalenji", "kiprun hrb", "hrb 500", "decathlon hrm"],
            pairingNotes: "Dual BLE + ANT+ chest strap broadcasting standard Bluetooth HRM."
        ),
        DeviceProfile(
            id: "4iiii_viiiiva",
            brand: "4iiii",
            modelName: "Viiiiva (HRM + ANT+ Bridge)",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm, .bleBridgePeripheral],
            capabilities: DeviceCapabilities(
                supportsHeartRate: true,
                supportsHRV: true,
                supportsBattery: true,
                supportsBridgeBroadcast: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 0
            ),
            fitManufacturerID: 51,
            fitProductID: 1,
            nameMatchPatterns: ["viiiiva", "4iiii viiiiva"],
            pairingNotes: "Chest strap HRM that also bridges ANT+ power/cadence/speed sensors to iOS over Bluetooth LE."
        ),
        DeviceProfile(
            id: "xoss_x2_pro",
            brand: "XOSS",
            modelName: "X2 Pro",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xoss x2 pro", "xoss x2"],
            pairingNotes: "Rechargeable chest strap HRM broadcasting BLE + ANT+ heart rate."
        ),
        DeviceProfile(
            id: "igpsport_hr70",
            brand: "iGPSPORT",
            modelName: "HR70",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["igpsport hr70", "hr70"],
            pairingNotes: "Optical armband with HR zone LEDs broadcasting standard BLE HRM."
        ),
        DeviceProfile(
            id: "igpsport_hr40",
            brand: "iGPSPORT",
            modelName: "HR40",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["igpsport hr40", "hr40"],
            pairingNotes: "Chest strap HRM supporting BLE + ANT+ heart rate broadcasting."
        ),
        DeviceProfile(
            id: "bryton_smart_hrm",
            brand: "Bryton",
            modelName: "Smart HRM",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 267,
            fitProductID: 15,
            nameMatchPatterns: ["bryton hrm", "bryton hr"],
            pairingNotes: "Dual BLE + ANT+ ECG chest strap."
        ),
        DeviceProfile(
            id: "cycplus_h1",
            brand: "Cycplus",
            modelName: "H1",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus h1"],
            pairingNotes: "Optical armband heart rate sensor broadcasting Bluetooth LE HRM."
        ),
        DeviceProfile(
            id: "cycplus_h2",
            brand: "Cycplus",
            modelName: "H2",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus h2"],
            pairingNotes: "Chest strap HRM with BLE + ANT+ connectivity."
        ),
        DeviceProfile(
            id: "frontier_x2",
            brand: "Fourth Frontier",
            modelName: "Frontier X2",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["frontier x2", "frontier x"],
            pairingNotes: "Continuous ECG chest strap broadcasting live BPM and HRV over Bluetooth LE."
        ),
        DeviceProfile(
            id: "powr_labs_hrm",
            brand: "Powr Labs",
            modelName: "Heart Rate Monitor",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["powr labs"],
            pairingNotes: "Chest strap HRM broadcasting standard Bluetooth LE Heart Rate Service."
        ),
        DeviceProfile(
            id: "moofit_hr6",
            brand: "Moofit",
            modelName: "HR6",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["moofit hr6", "hr6"],
            pairingNotes: "Budget dual BLE + ANT+ chest strap heart rate monitor."
        ),
        DeviceProfile(
            id: "apple_watch_hr_bridge",
            brand: "Apple",
            modelName: "Apple Watch (HR Broadcast Bridge)",
            category: .heartRateMonitor,
            supportedProtocols: [.hrm],
            capabilities: hrmCaps(hrv: false, battery: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["watch hr", "heartcast", "blueheart"],
            pairingNotes: "Run an Apple Watch BLE HR broadcast companion app to advertise Heart Rate Service."
        ),

        // ---------------------------------------------------------------------
        // MARK: Bike Computers & Watches (57)
        // ---------------------------------------------------------------------
        // -- Garmin Edge --
        DeviceProfile(
            id: "garmin_edge_1050",
            brand: "Garmin",
            modelName: "Edge 1050",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 4440,
            nameMatchPatterns: ["edge 1050", "garmin edge 1050"],
            pairingNotes: "Enable Bike Computer Bridge mode in BayRide or import completed FIT files via Garmin Connect."
        ),
        DeviceProfile(
            id: "garmin_edge_1040",
            brand: "Garmin",
            modelName: "Edge 1040",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 3843,
            nameMatchPatterns: ["edge 1040", "garmin edge 1040"],
            pairingNotes: "Pair with BayRide BLE Bridge to mirror live power, cadence, speed, and heart rate."
        ),
        DeviceProfile(
            id: "garmin_edge_840",
            brand: "Garmin",
            modelName: "Edge 840",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 4062,
            nameMatchPatterns: ["edge 840", "garmin edge 840"],
            pairingNotes: "Use BLE Bridge broadcast or share FIT ride files directly."
        ),
        DeviceProfile(
            id: "garmin_edge_540",
            brand: "Garmin",
            modelName: "Edge 540",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 4061,
            nameMatchPatterns: ["edge 540", "garmin edge 540"],
            pairingNotes: "Pair via BLE Bridge or exchange workouts and rides as FIT files."
        ),
        DeviceProfile(
            id: "garmin_edge_explore_2",
            brand: "Garmin",
            modelName: "Edge Explore 2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 4169,
            nameMatchPatterns: ["edge explore 2", "edge explore"],
            pairingNotes: "Supports FIT ride exchange and live sensor bridging via BayRide."
        ),
        DeviceProfile(
            id: "garmin_edge_130_plus",
            brand: "Garmin",
            modelName: "Edge 130 Plus",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 3558,
            nameMatchPatterns: ["edge 130 plus", "edge 130"],
            pairingNotes: "Compact monochrome bike computer supporting BLE sensor bridging and FIT sync."
        ),
        DeviceProfile(
            id: "garmin_edge_1030_plus",
            brand: "Garmin",
            modelName: "Edge 1030 Plus",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 3570,
            nameMatchPatterns: ["edge 1030 plus"],
            pairingNotes: "Large-screen cycling computer supporting BLE bridge mirroring and FIT file exchange."
        ),
        DeviceProfile(
            id: "garmin_edge_1030_830_530",
            brand: "Garmin",
            modelName: "Edge 1030/830/530",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 1,
            fitProductID: 3121,
            nameMatchPatterns: ["edge 1030", "edge 830", "edge 530", "garmin edge"],
            pairingNotes: "Supports FIT file import/export and live sensor bridging."
        ),
        // -- Garmin Watches --
        DeviceProfile(
            id: "garmin_forerunner_965_265",
            brand: "Garmin",
            modelName: "Forerunner 965/265",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 1,
            fitProductID: 4315,
            nameMatchPatterns: ["forerunner 965", "forerunner 265", "forerunner"],
            pairingNotes: "Enable 'Broadcast Heart Rate' on the watch to stream HR directly over BLE."
        ),
        DeviceProfile(
            id: "garmin_forerunner_955_255_165",
            brand: "Garmin",
            modelName: "Forerunner 955 / 255 / 165",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 1,
            fitProductID: 4024,
            nameMatchPatterns: ["forerunner 955", "forerunner 255", "forerunner 165"],
            pairingNotes: "Broadcast live heart rate over BLE during indoor rides or sync FIT files."
        ),
        DeviceProfile(
            id: "garmin_fenix_8_epix",
            brand: "Garmin",
            modelName: "Fenix 8 / Epix Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 1,
            fitProductID: 4532,
            nameMatchPatterns: ["fenix 8", "epix pro", "fenix", "epix"],
            pairingNotes: "Supports BLE heart rate broadcast during indoor sessions and FIT file sync."
        ),
        DeviceProfile(
            id: "garmin_fenix_7_pro",
            brand: "Garmin",
            modelName: "Fenix 7 Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 1,
            fitProductID: 4375,
            nameMatchPatterns: ["fenix 7 pro", "fenix 7"],
            pairingNotes: "Enable BLE Heart Rate Broadcast or import completed indoor activities via FIT."
        ),
        DeviceProfile(
            id: "garmin_enduro_3",
            brand: "Garmin",
            modelName: "Enduro 3",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 1,
            fitProductID: 4575,
            nameMatchPatterns: ["enduro 3", "garmin enduro"],
            pairingNotes: "Solar endurance GPS watch supporting BLE HR broadcast and FIT activity sync."
        ),
        DeviceProfile(
            id: "garmin_venu_3",
            brand: "Garmin",
            modelName: "Venu 3",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 1,
            fitProductID: 4260,
            nameMatchPatterns: ["venu 3", "garmin venu"],
            pairingNotes: "Broadcast wrist optical heart rate over BLE during indoor rides."
        ),
        DeviceProfile(
            id: "garmin_instinct_3_2",
            brand: "Garmin",
            modelName: "Instinct 3 / 2",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 1,
            fitProductID: 3888,
            nameMatchPatterns: ["instinct 3", "instinct 2", "garmin instinct"],
            pairingNotes: "Rugged GPS watch supporting live BLE heart rate broadcasting."
        ),
        // -- Wahoo --
        DeviceProfile(
            id: "wahoo_elemnt_ace",
            brand: "Wahoo",
            modelName: "ELEMNT ACE",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 32,
            fitProductID: 900,
            nameMatchPatterns: ["elemnt ace", "wahoo elemnt ace"],
            pairingNotes: "Use BayRide BLE Bridge to feed trainer metrics or export FIT files to Wahoo."
        ),
        DeviceProfile(
            id: "wahoo_elemnt_roam",
            brand: "Wahoo",
            modelName: "ELEMNT ROAM",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 32,
            fitProductID: 850,
            nameMatchPatterns: ["elemnt roam", "roam"],
            pairingNotes: "Connects via BLE Bridge or FIT file exchange."
        ),
        DeviceProfile(
            id: "wahoo_elemnt_roam_v2",
            brand: "Wahoo",
            modelName: "ELEMNT ROAM v2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 32,
            fitProductID: 852,
            nameMatchPatterns: ["elemnt roam v2", "roam v2", "roam 2"],
            pairingNotes: "Dual-band GPS cycling computer supporting BLE Bridge mirroring and FIT exchange."
        ),
        DeviceProfile(
            id: "wahoo_elemnt_bolt",
            brand: "Wahoo",
            modelName: "ELEMNT BOLT",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 32,
            fitProductID: 820,
            nameMatchPatterns: ["elemnt bolt", "bolt"],
            pairingNotes: "Pair with BLE Bridge to mirror live ride telemetry on your handlebars."
        ),
        DeviceProfile(
            id: "wahoo_elemnt_bolt_v2",
            brand: "Wahoo",
            modelName: "ELEMNT BOLT v2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 32,
            fitProductID: 822,
            nameMatchPatterns: ["elemnt bolt v2", "bolt v2", "bolt 2"],
            pairingNotes: "Color-screen aerodynamic bike computer compatible with BLE Bridge and FIT export."
        ),
        DeviceProfile(
            id: "wahoo_elemnt_rival",
            brand: "Wahoo",
            modelName: "ELEMNT RIVAL",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 32,
            fitProductID: 810,
            nameMatchPatterns: ["elemnt rival", "rival"],
            pairingNotes: "Supports BLE heart rate broadcasting and FIT activity export."
        ),
        // -- Hammerhead & Coros --
        DeviceProfile(
            id: "hammerhead_karoo_3_2",
            brand: "Hammerhead",
            modelName: "Karoo 3 / Karoo 2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 289,
            fitProductID: 3,
            nameMatchPatterns: ["karoo 3", "karoo 2", "hammerhead karoo", "karoo"],
            pairingNotes: "Pair with BayRide's BLE Bike Computer Bridge or upload FIT ride summaries."
        ),
        DeviceProfile(
            id: "coros_dura_pace_3",
            brand: "Coros",
            modelName: "Dura / Pace 3",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .bleBridgePeripheral, .fitFileExchange],
            capabilities: watchComputerCaps(),
            fitManufacturerID: 294,
            fitProductID: 300,
            nameMatchPatterns: ["coros dura", "pace 3", "dura"],
            pairingNotes: "Use Coros HR broadcast for live BPM or sync FIT files."
        ),
        DeviceProfile(
            id: "coros_pace_pro",
            brand: "Coros",
            modelName: "PACE Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 294,
            fitProductID: 310,
            nameMatchPatterns: ["coros pace pro", "pace pro"],
            pairingNotes: "AMOLED GPS watch supporting BLE heart rate broadcasting and FIT export."
        ),
        DeviceProfile(
            id: "coros_apex_2_pro",
            brand: "Coros",
            modelName: "APEX 2 Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 294,
            fitProductID: 220,
            nameMatchPatterns: ["apex 2 pro", "coros apex"],
            pairingNotes: "Enable Broadcast HR from the quick menu to stream optical BPM over BLE."
        ),
        DeviceProfile(
            id: "coros_vertix_2s",
            brand: "Coros",
            modelName: "VERTIX 2S",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 294,
            fitProductID: 250,
            nameMatchPatterns: ["vertix 2s", "coros vertix"],
            pairingNotes: "Adventure GPS watch with live BLE HR broadcasting and FIT activity export."
        ),
        // -- Bryton --
        DeviceProfile(
            id: "bryton_rider_s800_s500",
            brand: "Bryton",
            modelName: "Rider S800 / S500",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 267,
            fitProductID: 800,
            nameMatchPatterns: ["rider s800", "rider s500", "bryton rider"],
            pairingNotes: "Supports FIT ride file exchange and BLE bridged sensor feeds."
        ),
        DeviceProfile(
            id: "bryton_rider_750_se",
            brand: "Bryton",
            modelName: "Rider 750 SE",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 267,
            fitProductID: 750,
            nameMatchPatterns: ["rider 750 se", "rider 750"],
            pairingNotes: "Color touchscreen bike computer supporting FIT file exchange and BLE Bridge sensors."
        ),
        DeviceProfile(
            id: "bryton_rider_460",
            brand: "Bryton",
            modelName: "Rider 460",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 267,
            fitProductID: 460,
            nameMatchPatterns: ["rider 460"],
            pairingNotes: "Monochrome GPS cycling computer compatible with FIT files and BLE Bridge."
        ),
        DeviceProfile(
            id: "bryton_rider_420",
            brand: "Bryton",
            modelName: "Rider 420",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 267,
            fitProductID: 420,
            nameMatchPatterns: ["rider 420"],
            pairingNotes: "Supports FIT activity sync and BLE bridged cadence/speed/power telemetry."
        ),
        // -- iGPSPORT --
        DeviceProfile(
            id: "igpsport_igs800_bsc300",
            brand: "iGPSPORT",
            modelName: "iGS800 / BSC300",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["igs800", "bsc300", "igpsport"],
            pairingNotes: "Exchange FIT files or pair via BLE bridge peripheral mode."
        ),
        DeviceProfile(
            id: "igpsport_igs630s",
            brand: "iGPSPORT",
            modelName: "iGS630S",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["igs630s", "igs630"],
            pairingNotes: "Dual-band GPS cycling computer supporting FIT exchange and BLE Bridge sensors."
        ),
        DeviceProfile(
            id: "igpsport_binavi",
            brand: "iGPSPORT",
            modelName: "BiNavi",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["binavi"],
            pairingNotes: "Navigation-focused cycling computer supporting FIT files and BLE sensor mirroring."
        ),
        DeviceProfile(
            id: "igpsport_bsc200",
            brand: "iGPSPORT",
            modelName: "BSC200",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["bsc200"],
            pairingNotes: "Compact cycling computer supporting FIT upload and BLE Bridge sensor streams."
        ),
        // -- Stages, Sigma, Lezyne --
        DeviceProfile(
            id: "stages_dash_m200_l200",
            brand: "Stages",
            modelName: "Dash M200/L200",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 69,
            fitProductID: 200,
            nameMatchPatterns: ["dash m200", "dash l200", "stages dash"],
            pairingNotes: "Compatible with FIT ride exchange and bridged BLE sensors."
        ),
        DeviceProfile(
            id: "stages_dash_m50",
            brand: "Stages",
            modelName: "Dash M50",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 69,
            fitProductID: 50,
            nameMatchPatterns: ["dash m50"],
            pairingNotes: "Compact color GPS cycling computer supporting FIT exchange and BLE Bridge."
        ),
        DeviceProfile(
            id: "sigma_rox_12_1_evo",
            brand: "Sigma",
            modelName: "ROX 12.1 EVO",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 70,
            fitProductID: 121,
            nameMatchPatterns: ["rox 12.1", "sigma rox", "rox"],
            pairingNotes: "Supports FIT activity exchange and BLE live telemetry mirroring."
        ),
        DeviceProfile(
            id: "sigma_rox_11_1_evo",
            brand: "Sigma",
            modelName: "ROX 11.1 EVO",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 70,
            fitProductID: 111,
            nameMatchPatterns: ["rox 11.1"],
            pairingNotes: "Compact color GPS bike computer with FIT sync and BLE sensor bridging."
        ),
        DeviceProfile(
            id: "sigma_rox_4_0",
            brand: "Sigma",
            modelName: "ROX 4.0",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 70,
            fitProductID: 40,
            nameMatchPatterns: ["rox 4.0"],
            pairingNotes: "Lightweight GPS bike computer supporting FIT file export and BLE sensors."
        ),
        DeviceProfile(
            id: "lezyne_mega_xl",
            brand: "Lezyne",
            modelName: "Mega XL",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 259,
            fitProductID: 100,
            nameMatchPatterns: ["mega xl", "lezyne"],
            pairingNotes: "Supports standard FIT activity files and BLE sensor bridging."
        ),
        DeviceProfile(
            id: "lezyne_super_pro_gps",
            brand: "Lezyne",
            modelName: "Super Pro GPS",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 259,
            fitProductID: 110,
            nameMatchPatterns: ["super pro gps", "lezyne super pro"],
            pairingNotes: "Supports FIT activity exchange and BLE bridged sensor telemetry."
        ),
        // -- Polar & Suunto Watches --
        DeviceProfile(
            id: "polar_vantage_v3",
            brand: "Polar",
            modelName: "Vantage V3",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 123,
            fitProductID: 300,
            nameMatchPatterns: ["vantage v3", "polar vantage"],
            pairingNotes: "Enable Heart Rate Sensor mode to broadcast live BPM over BLE."
        ),
        DeviceProfile(
            id: "polar_grit_x2_pro",
            brand: "Polar",
            modelName: "Grit X2 Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 123,
            fitProductID: 310,
            nameMatchPatterns: ["grit x2 pro", "grit x2", "polar grit"],
            pairingNotes: "Supports live BLE heart rate broadcasting during indoor cycling sessions."
        ),
        DeviceProfile(
            id: "polar_pacer_pro",
            brand: "Polar",
            modelName: "Pacer Pro",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 123,
            fitProductID: 290,
            nameMatchPatterns: ["pacer pro", "polar pacer"],
            pairingNotes: "Broadcasts optical wrist heart rate over standard BLE HRM service."
        ),
        DeviceProfile(
            id: "suunto_race",
            brand: "Suunto",
            modelName: "Race",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 23,
            fitProductID: 200,
            nameMatchPatterns: ["suunto race"],
            pairingNotes: "AMOLED sports watch supporting FIT export and optical wrist HR."
        ),
        DeviceProfile(
            id: "suunto_vertical",
            brand: "Suunto",
            modelName: "Vertical",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 23,
            fitProductID: 210,
            nameMatchPatterns: ["suunto vertical"],
            pairingNotes: "Solar endurance GPS watch compatible with FIT activity files."
        ),
        // -- Magene, Coospo, XOSS, Cycplus, Beeline, Cateye --
        DeviceProfile(
            id: "magene_c606",
            brand: "Magene",
            modelName: "C606",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 257,
            fitProductID: 606,
            nameMatchPatterns: ["magene c606", "c606"],
            pairingNotes: "Smart color GPS bike computer with Wi-Fi sync, FIT export, and BLE Bridge compatibility."
        ),
        DeviceProfile(
            id: "magene_c506",
            brand: "Magene",
            modelName: "C506",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 257,
            fitProductID: 506,
            nameMatchPatterns: ["magene c506", "c506"],
            pairingNotes: "Compact touchscreen GPS bike computer supporting FIT exchange and BLE sensors."
        ),
        DeviceProfile(
            id: "coospo_cs500",
            brand: "Coospo",
            modelName: "CS500",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["coospo cs500", "cs500"],
            pairingNotes: "GPS bike computer with FIT activity sync and BLE Bridge sensor support."
        ),
        DeviceProfile(
            id: "coospo_bc200",
            brand: "Coospo",
            modelName: "BC200",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["coospo bc200", "bc200"],
            pairingNotes: "Monochrome GPS bike computer supporting FIT upload and BLE sensor streams."
        ),
        DeviceProfile(
            id: "xoss_g2_plus_nav",
            brand: "XOSS",
            modelName: "G2+ / Nav",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["xoss g2+", "xoss g2", "xoss nav"],
            pairingNotes: "Value GPS cycling computer supporting FIT files and BLE cadence/speed/HR bridging."
        ),
        DeviceProfile(
            id: "cycplus_m1_m2",
            brand: "Cycplus",
            modelName: "M1 / M2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["cycplus m1", "cycplus m2"],
            pairingNotes: "GPS cycling computers supporting FIT sync and BLE sensor feeds."
        ),
        DeviceProfile(
            id: "beeline_velo_2",
            brand: "Beeline",
            modelName: "Velo 2",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral, .fitFileExchange],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["beeline velo 2", "velo 2", "beeline"],
            pairingNotes: "Minimalist handlebar navigation computer supporting ride file exports."
        ),
        DeviceProfile(
            id: "cateye_padrone_smart",
            brand: "Cateye",
            modelName: "Padrone Smart",
            category: .bikeComputer,
            supportedProtocols: [.bleBridgePeripheral],
            capabilities: bikeComputerCaps,
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["padrone smart", "cateye padrone"],
            pairingNotes: "Bluetooth Smart bike computer capable of mirroring phone telemetry and BLE sensors."
        ),
        // -- Smartwatches --
        DeviceProfile(
            id: "apple_watch_ultra_series_10",
            brand: "Apple",
            modelName: "Watch Ultra 2 / Series 10",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["apple watch ultra", "apple watch series 10", "watch ultra 2", "apple watch"],
            pairingNotes: "Syncs indoor rides via HealthKit and supports live BLE HR broadcast using a watch bridge app."
        ),
        DeviceProfile(
            id: "amazfit_trex_3_cheetah",
            brand: "Amazfit",
            modelName: "T-Rex 3 / Cheetah",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["amazfit t-rex 3", "t-rex 3", "amazfit cheetah", "amazfit"],
            pairingNotes: "Enable Heart Rate Push in Zepp watch settings to stream live BPM over BLE."
        ),
        DeviceProfile(
            id: "galaxy_watch_ultra_pixel_watch_3",
            brand: "Samsung / Google",
            modelName: "Galaxy Watch Ultra / Pixel Watch 3",
            category: .bikeComputer,
            supportedProtocols: [.hrm, .fitFileExchange],
            capabilities: watchComputerCaps(supportsHRBroadcast: false),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["galaxy watch ultra", "pixel watch 3", "galaxy watch", "pixel watch"],
            pairingNotes: "Use Wear OS HR broadcast apps to advertise standard BLE Heart Rate Service."
        ),

        // ---------------------------------------------------------------------
        // MARK: Accessories (27)
        // ---------------------------------------------------------------------
        DeviceProfile(
            id: "wahoo_kickr_headwind",
            brand: "Wahoo",
            modelName: "KICKR HEADWIND",
            category: .accessory,
            supportedProtocols: [.headwind],
            capabilities: DeviceCapabilities(supportsFanControl: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 32,
            fitProductID: 650,
            nameMatchPatterns: ["kickr headwind", "headwind"],
            pairingNotes: "Smart BLE fan controllable in Off, Manual, Heart Rate, or Speed modes."
        ),
        DeviceProfile(
            id: "elite_aria_smart_fan",
            brand: "Elite",
            modelName: "Aria Smart Fan",
            category: .accessory,
            supportedProtocols: [.ftms, .headwind],
            capabilities: DeviceCapabilities(supportsFanControl: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 86,
            fitProductID: 160,
            nameMatchPatterns: ["elite aria", "aria smart fan", "aria fan"],
            pairingNotes: "Smart fan adjusting airflow dynamically from heart rate, power, or speed over BLE."
        ),
        DeviceProfile(
            id: "wahoo_kickr_climb",
            brand: "Wahoo",
            modelName: "KICKR CLIMB",
            category: .accessory,
            supportedProtocols: [.wahooLegacy, .ftms],
            capabilities: DeviceCapabilities(supportsTilt: true, minGradePercent: -10, maxGradePercent: 20, maxPowerWatts: 0),
            fitManufacturerID: 32,
            fitProductID: 660,
            nameMatchPatterns: ["kickr climb"],
            pairingNotes: "Pairs directly with compatible Wahoo KICKR trainers to follow simulated route grades."
        ),
        DeviceProfile(
            id: "wahoo_kickr_steer",
            brand: "Wahoo",
            modelName: "KICKR STEER",
            category: .accessory,
            supportedProtocols: [.zwiftController],
            capabilities: DeviceCapabilities(supportsSteering: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 32,
            fitProductID: 670,
            nameMatchPatterns: ["kickr steer"],
            pairingNotes: "Handlebar paddle steering accessory for indoor virtual riding."
        ),
        DeviceProfile(
            id: "tacx_neo_motion_plates",
            brand: "Garmin Tacx",
            modelName: "NEO Motion Plates",
            category: .accessory,
            supportedProtocols: [.ftms],
            capabilities: DeviceCapabilities(
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 0,
                supportsRoadFeel: true
            ),
            fitManufacturerID: 89,
            fitProductID: 2876,
            nameMatchPatterns: ["neo motion plates", "tacx motion plates", "motion plates"],
            pairingNotes: "Magnetic fore-aft motion plates that snap underneath NEO, NEO 2, and NEO 2T Smart trainers for realistic indoor movement."
        ),
        DeviceProfile(
            id: "elite_rizer",
            brand: "Elite",
            modelName: "Rizer",
            category: .accessory,
            supportedProtocols: [.ftms, .sterzoSteering],
            capabilities: DeviceCapabilities(supportsTilt: true, supportsSteering: true, minGradePercent: -10, maxGradePercent: 20, maxPowerWatts: 0),
            fitManufacturerID: 86,
            fitProductID: 150,
            nameMatchPatterns: ["elite rizer", "rizer"],
            pairingNotes: "Gradient simulator and steering riser; pairs with Elite trainers and BLE steering channel."
        ),
        DeviceProfile(
            id: "elite_sterzo_smart",
            brand: "Elite",
            modelName: "Sterzo Smart",
            category: .accessory,
            supportedProtocols: [.sterzoSteering],
            capabilities: DeviceCapabilities(supportsSteering: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 86,
            fitProductID: 140,
            nameMatchPatterns: ["sterzo smart", "elite sterzo", "sterzo"],
            pairingNotes: "Wireless front-wheel steering plate; move handlebars left/right to wake before pairing."
        ),
        DeviceProfile(
            id: "zwift_play",
            brand: "Zwift",
            modelName: "Play",
            category: .accessory,
            supportedProtocols: [.zwiftController],
            capabilities: DeviceCapabilities(supportsSteering: true, supportsVirtualShifting: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 260,
            fitProductID: 10,
            nameMatchPatterns: ["zwift play"],
            pairingNotes: "Handlebar controllers providing steering, braking, and virtual shifting over BLE."
        ),
        DeviceProfile(
            id: "zwift_click",
            brand: "Zwift",
            modelName: "Click",
            category: .accessory,
            supportedProtocols: [.zwiftController],
            capabilities: DeviceCapabilities(supportsVirtualShifting: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 260,
            fitProductID: 11,
            nameMatchPatterns: ["zwift click"],
            pairingNotes: "Wireless virtual shifting button mounted on handlebars; press to wake."
        ),
        DeviceProfile(
            id: "zwift_ride",
            brand: "Zwift",
            modelName: "Ride",
            category: .accessory,
            supportedProtocols: [.zwiftController],
            capabilities: DeviceCapabilities(supportsSteering: true, supportsVirtualShifting: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 260,
            fitProductID: 12,
            nameMatchPatterns: ["zwift ride"],
            pairingNotes: "Smart frame integrated controllers; pair separately from the rear smart trainer."
        ),
        DeviceProfile(
            id: "core_body_temp",
            brand: "CORE",
            modelName: "Body Temperature Sensor",
            category: .accessory,
            supportedProtocols: [.coreTemp],
            capabilities: DeviceCapabilities(supportsTemperature: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["core body temperature", "core sensor", "core"],
            pairingNotes: "Streams live core and skin temperature (°C) over the CORE BLE service."
        ),
        DeviceProfile(
            id: "moxy_smo2",
            brand: "Moxy",
            modelName: "Muscle Oxygen (SmO2)",
            category: .accessory,
            supportedProtocols: [.muscleOxygen],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsMuscleOxygen: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["moxy smo2", "moxy", "smo2"],
            pairingNotes: "Measures real-time muscle oxygen saturation (SmO2) and total hemoglobin over BLE."
        ),
        DeviceProfile(
            id: "train_red_fyer",
            brand: "Train.Red",
            modelName: "FYER / PLUS",
            category: .accessory,
            supportedProtocols: [.muscleOxygen],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsMuscleOxygen: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["train.red fyer", "train.red plus", "train.red", "fyer"],
            pairingNotes: "Wearable NIRS muscle oxygen sensor streaming SmO2 telemetry over Bluetooth LE."
        ),
        DeviceProfile(
            id: "shimano_di2_dfly",
            brand: "Shimano",
            modelName: "Di2 (D-Fly)",
            category: .accessory,
            supportedProtocols: [.electronicShifting],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsElectronicShifting: true),
            fitManufacturerID: 41,
            fitProductID: 500,
            nameMatchPatterns: ["shimano di2", "di2", "d-fly", "ew-wu111"],
            pairingNotes: "Electronic drivetrain transmitter reporting battery, gear index, and hood button presses."
        ),
        DeviceProfile(
            id: "sram_etap_axs",
            brand: "SRAM",
            modelName: "eTap AXS",
            category: .accessory,
            supportedProtocols: [.electronicShifting],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsElectronicShifting: true),
            fitManufacturerID: 268,
            fitProductID: 100,
            nameMatchPatterns: ["etap axs", "sram axs", "etap"],
            pairingNotes: "Reports shifting telemetry and front/rear derailleur battery levels."
        ),
        DeviceProfile(
            id: "campagnolo_eps",
            brand: "Campagnolo",
            modelName: "EPS (Super Record / WRL)",
            category: .accessory,
            supportedProtocols: [.electronicShifting],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsElectronicShifting: true),
            fitManufacturerID: 100,
            fitProductID: 10,
            nameMatchPatterns: ["campagnolo eps", "super record wrl", "eps"],
            pairingNotes: "Wireless electronic shifting groupset transmitting gear position and battery status over BLE."
        ),
        DeviceProfile(
            id: "garmin_varia_radar",
            brand: "Garmin",
            modelName: "Varia RTL515 / RCT715",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 1,
            fitProductID: 3570,
            nameMatchPatterns: ["garmin varia", "varia rtl515", "varia rct715", "varia", "rtl515", "rct715"],
            pairingNotes: "Rearview radar tail light with live BLE vehicle approach threat alerts."
        ),
        DeviceProfile(
            id: "wahoo_trackr_radar",
            brand: "Wahoo",
            modelName: "TRACKR RADAR",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 32,
            fitProductID: 950,
            nameMatchPatterns: ["trackr radar"],
            pairingNotes: "Rearview radar and brake light with BLE alerts."
        ),
        DeviceProfile(
            id: "bryton_gardia_r300l",
            brand: "Bryton",
            modelName: "Gardia R300L",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 267,
            fitProductID: 300,
            nameMatchPatterns: ["gardia r300l", "bryton gardia", "gardia", "r300l"],
            pairingNotes: "Rearview radar tail light detecting approaching vehicles up to 190m behind over BLE."
        ),
        DeviceProfile(
            id: "magene_l508",
            brand: "Magene",
            modelName: "L508",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 257,
            fitProductID: 508,
            nameMatchPatterns: ["magene l508", "l508"],
            pairingNotes: "Wide-angle rearview radar tail light with BLE alerts and smart brake light."
        ),
        DeviceProfile(
            id: "trek_carback",
            brand: "Trek",
            modelName: "CarBack Radar",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["trek carback", "carback"],
            pairingNotes: "Rearview radar light broadcasting vehicle distance alerts over Bluetooth LE."
        ),
        DeviceProfile(
            id: "igpsport_sr30",
            brand: "iGPSPORT",
            modelName: "SR30",
            category: .accessory,
            supportedProtocols: [.cyclingRadar],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsRadar: true),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["igpsport sr30", "sr30"],
            pairingNotes: "Smart radar tail light compatible with BLE cycling radar alerts."
        ),
        DeviceProfile(
            id: "quarq_tyrewiz",
            brand: "Quarq",
            modelName: "TyreWiz 2.0",
            category: .accessory,
            supportedProtocols: [.tirePressure],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsTirePressure: true),
            fitManufacturerID: 7,
            fitProductID: 200,
            nameMatchPatterns: ["quarq tyrewiz", "sram tyrewiz", "tyrewiz 2.0", "tyrewiz"],
            pairingNotes: "Valve-mounted tire pressure sensor transmitting live PSI/BAR readings over BLE."
        ),
        DeviceProfile(
            id: "zipp_axs_wheel_sensor",
            brand: "Zipp",
            modelName: "AXS Wheel Sensor",
            category: .accessory,
            supportedProtocols: [.tirePressure],
            capabilities: DeviceCapabilities(supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 0, supportsTirePressure: true),
            fitManufacturerID: 268,
            fitProductID: 210,
            nameMatchPatterns: ["zipp axs wheel sensor", "zipp axs", "axs wheel sensor"],
            pairingNotes: "Integrated rim tire pressure monitoring sensor (TPMS) broadcasting live PSI/BAR over BLE."
        ),
        DeviceProfile(
            id: "velocomp_aeropod",
            brand: "Velocomp",
            modelName: "AeroPod",
            category: .accessory,
            supportedProtocols: [.cps],
            capabilities: DeviceCapabilities(supportsPower: true, supportsBattery: true, minGradePercent: 0, maxGradePercent: 0, maxPowerWatts: 2500),
            fitManufacturerID: 255,
            fitProductID: nil,
            nameMatchPatterns: ["velocomp aeropod", "aeropod"],
            pairingNotes: "Real-time CdA aerodynamic drag sensor broadcasting over BLE/ANT+."
        ),
        DeviceProfile(
            id: "npe_cable",
            brand: "NPE",
            modelName: "CABLE (ANT+ to BLE Bridge)",
            category: .accessory,
            supportedProtocols: [.bleBridgePeripheral, .cps, .csc, .hrm],
            capabilities: DeviceCapabilities(
                supportsPower: true,
                supportsCadence: true,
                supportsSpeed: true,
                supportsHeartRate: true,
                supportsBattery: true,
                supportsBridgeBroadcast: true,
                minGradePercent: 0,
                maxGradePercent: 0,
                maxPowerWatts: 2500
            ),
            fitManufacturerID: 101,
            fitProductID: 1,
            nameMatchPatterns: ["npe cable", "cable"],
            pairingNotes: "Bridges multiple ANT+ cycling sensors (power, HRM, speed/cadence) into Bluetooth LE services for iOS."
        ),
    ]

    // MARK: - Lookup APIs

    static func profiles(in category: DeviceCategory) -> [DeviceProfile] {
        allProfiles.filter { $0.category == category }
    }

    static func profile(id: String) -> DeviceProfile? {
        allProfiles.first { $0.id == id }
    }

    static func match(
        name: String?,
        advertisedServiceUUIDs: [CBUUID] = [],
        manufacturerCompanyID: UInt16? = nil,
        disManufacturer: String? = nil,
        disModel: String? = nil
    ) -> DeviceProfile? {
        // Explicit Keiser M3i manufacturer broadcast ID check
        if manufacturerCompanyID == keiserCompanyID {
            return profile(id: "keiser_m3i")
        }

        let normalizedName = normalize(name)
        let normalizedBrand = normalize(disManufacturer)
        let normalizedModel = normalize(disModel)
        let combinedDIS = [normalizedBrand, normalizedModel].filter { !$0.isEmpty }.joined(separator: " ")

        var bestProfile: DeviceProfile?
        var bestScore = 0

        for candidate in allProfiles {
            var score = 0

            let candidateBrand = normalize(candidate.brand)
            let candidateModel = normalize(candidate.modelName)

            if !normalizedModel.isEmpty && normalizedModel == candidateModel {
                score = max(score, 200)
            } else if !combinedDIS.isEmpty && (
                (candidateModel.count >= 3 && containsTokenOrPhrase(combinedDIS, phrase: candidateModel)) ||
                (candidateBrand.count >= 3 && normalizedBrand.contains(candidateBrand) && containsTokenOrPhrase(combinedDIS, phrase: candidateModel))
            ) {
                score = max(score, 150 + candidateModel.count)
            }

            for pattern in candidate.nameMatchPatterns {
                let p = normalize(pattern)
                guard !p.isEmpty else { continue }

                if !normalizedName.isEmpty {
                    if normalizedName == p {
                        score = max(score, 180 + p.count)
                    } else if containsTokenOrPhrase(normalizedName, phrase: p) {
                        score = max(score, 100 + p.count)
                    } else if p.count >= 5 && normalizedName.contains(p) {
                        score = max(score, 90 + p.count)
                    }
                }

                if !normalizedModel.isEmpty && normalizedModel == p {
                    score = max(score, 195 + p.count)
                } else if !combinedDIS.isEmpty {
                    if combinedDIS == p {
                        score = max(score, 175 + p.count)
                    } else if containsTokenOrPhrase(combinedDIS, phrase: p) {
                        score = max(score, 95 + p.count)
                    }
                }
            }

            // Protocol UUID affinity tie-breaker
            if score > 0 && !advertisedServiceUUIDs.isEmpty {
                let uuidSet = Set(advertisedServiceUUIDs)
                if candidate.supportedProtocols.contains(.ftms) && uuidSet.contains(ftmsUUID) { score += 5 }
                if candidate.supportedProtocols.contains(.antFEC) && uuidSet.contains(antFECUUID) { score += 8 }
                if candidate.supportedProtocols.contains(.cps) && uuidSet.contains(cpsUUID) { score += 4 }
                if candidate.supportedProtocols.contains(.csc) && uuidSet.contains(cscUUID) { score += 4 }
                if candidate.supportedProtocols.contains(.hrm) && uuidSet.contains(hrmUUID) { score += 4 }
                if candidate.supportedProtocols.contains(.concept2PM5) && uuidSet.contains(concept2PM5UUID) { score += 10 }
                if candidate.supportedProtocols.contains(.headwind) && uuidSet.contains(wahooHeadwindUUID) { score += 10 }
                if candidate.supportedProtocols.contains(.sterzoSteering) && uuidSet.contains(eliteSterzoUUID) { score += 10 }
                if candidate.supportedProtocols.contains(.zwiftController) && (uuidSet.contains(zwiftServiceUUID) || uuidSet.contains(zwiftControllerServiceUUID)) { score += 10 }
                if candidate.supportedProtocols.contains(.coreTemp) && (uuidSet.contains(coreTempUUID) || uuidSet.contains(healthThermometerUUID)) { score += 10 }
                if candidate.supportedProtocols.contains(.echelonBLE) && uuidSet.contains(echelonUUID) { score += 10 }
                if candidate.supportedProtocols.contains(.electronicShifting) && uuidSet.contains(shimanoDi2UUID) { score += 10 }
                if candidate.supportedProtocols.contains(.cyclingRadar) && uuidSet.contains(cyclingRadarUUID) { score += 10 }
                if candidate.supportedProtocols.contains(.muscleOxygen) && uuidSet.contains(moxyUUID) { score += 10 }
            }

            if score > bestScore {
                bestScore = score
                bestProfile = candidate
            }
        }

        if bestProfile != nil {
            return bestProfile
        }

        // UUID-only fallback for distinctive vendor devices & accessories
        let uuidSet = Set(advertisedServiceUUIDs)
        if uuidSet.contains(wahooHeadwindUUID) { return profile(id: "wahoo_kickr_headwind") }
        if uuidSet.contains(eliteSterzoUUID) { return profile(id: "elite_sterzo_smart") }
        if uuidSet.contains(coreTempUUID) || uuidSet.contains(healthThermometerUUID) { return profile(id: "core_body_temp") }
        if uuidSet.contains(concept2PM5UUID) { return profile(id: "concept2_bikeerg") }
        if uuidSet.contains(moxyUUID) { return profile(id: "moxy_smo2") }
        if uuidSet.contains(echelonUUID) { return profile(id: "echelon_connect_ex5") }
        if uuidSet.contains(shimanoDi2UUID) { return profile(id: "shimano_di2_dfly") }
        if uuidSet.contains(cyclingRadarUUID) { return profile(id: "garmin_varia_radar") }

        return nil
    }

    static func inferCategory(
        name: String?,
        advertisedServiceUUIDs: [CBUUID] = [],
        manufacturerCompanyID: UInt16? = nil
    ) -> DeviceCategory {
        if manufacturerCompanyID == keiserCompanyID {
            return .smartBike
        }

        if let matched = match(
            name: name,
            advertisedServiceUUIDs: advertisedServiceUUIDs,
            manufacturerCompanyID: manufacturerCompanyID
        ) {
            return matched.category
        }

        let uuidSet = Set(advertisedServiceUUIDs)

        if uuidSet.contains(wahooHeadwindUUID) ||
            uuidSet.contains(eliteSterzoUUID) ||
            uuidSet.contains(zwiftServiceUUID) ||
            uuidSet.contains(zwiftControllerServiceUUID) ||
            uuidSet.contains(coreTempUUID) ||
            uuidSet.contains(healthThermometerUUID) ||
            uuidSet.contains(moxyUUID) ||
            uuidSet.contains(shimanoDi2UUID) ||
            uuidSet.contains(cyclingRadarUUID) {
            return .accessory
        }

        if uuidSet.contains(concept2PM5UUID) || uuidSet.contains(echelonUUID) {
            return .smartBike
        }

        if uuidSet.contains(antFECUUID) {
            return .smartTrainer
        }

        if uuidSet.contains(ftmsUUID) {
            let n = normalize(name)
            let bikeHints = ["bike", "wattbike", "keiser", "sb20", "ic4", "ic8", "c6", "c7", "echelon", "renpho", "technogym", "peloton", "bikeerg", "pm5"]
            if bikeHints.contains(where: { n.contains($0) }) {
                return .smartBike
            }
            return .smartTrainer
        }

        if uuidSet.contains(hrmUUID) {
            return .heartRateMonitor
        }

        if uuidSet.contains(cpsUUID) {
            return .powerMeter
        }

        if uuidSet.contains(cscUUID) {
            return .speedCadence
        }

        return .smartBike
    }

    static func search(_ query: String, category: DeviceCategory? = nil) -> [DeviceProfile] {
        let pool = category.map { profiles(in: $0) } ?? allProfiles
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !trimmed.isEmpty else { return pool }

        let tokens = trimmed.split(whereSeparator: { $0.isWhitespace }).map(String.init)

        return pool.filter { profile in
            let haystack = [
                profile.id,
                profile.brand,
                profile.modelName,
                profile.displayName,
                profile.category.displayName,
                profile.category.shortName,
                profile.nameMatchPatterns.joined(separator: " "),
                profile.supportedProtocols.map(\.badgeLabel).joined(separator: " "),
            ]
            .joined(separator: " ")
            .lowercased()

            return tokens.allSatisfy { haystack.contains($0) }
        }
    }

    // MARK: - Helpers

    private static func normalize(_ text: String?) -> String {
        guard let text else { return "" }
        return text
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
    }

    private static func containsTokenOrPhrase(_ haystack: String, phrase: String) -> Bool {
        let escaped = NSRegularExpression.escapedPattern(for: phrase)
        let pattern = "(^|[^a-z0-9])\(escaped)([^a-z0-9]|$)"
        return haystack.range(of: pattern, options: .regularExpression) != nil
    }
}
