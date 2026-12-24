import Foundation
import CoreBluetooth
import Combine

@MainActor
final class BluetoothManager: NSObject, ObservableObject {
    // MARK: - Published Bluetooth & Discovery State

    @Published var bluetoothState: CBManagerState = .unknown
    @Published var isScanning: Bool = false
    @Published var discoveredSensors: [DiscoveredSensor] = []
    @Published var discoveredBikes: [DiscoveredSensor] = []
    @Published var discoveredHRMs: [DiscoveredSensor] = []
    @Published var scanAllBLEDevices: Bool = false

    // MARK: - Published Multi-Slot Connection State

    @Published var connectedDevices: [SensorSlot: ConnectedDeviceInfo] = [:]
    @Published var slotStates: [SensorSlot: SensorConnectionState] = [:]
    @Published var activeControlProtocol: DeviceProtocolKind?

    // Legacy single-device connection properties (kept in sync with slots)
    @Published var bikeState: SensorConnectionState = .disconnected
    @Published var connectedBikeName: String?
    @Published var hasFTMSControl: Bool = false
    @Published var hrmState: SensorConnectionState = .disconnected
    @Published var connectedHRMName: String?

    // MARK: - Published Configuration

    @Published var wheelCircumferenceMM: Int = 2105 {
        didSet {
            let clamped = max(500, min(3500, wheelCircumferenceMM))
            if wheelCircumferenceMM != clamped {
                wheelCircumferenceMM = clamped
                return
            }
            cscTracker.wheelCircumferenceMM = clamped
        }
    }
    @Published var classicTrainerCurveId: String = "generic_fluid" {
        didSet { recomputeArbitratedTelemetry() }
    }
    @Published var preferPowerMeterSource: Bool = true {
        didSet { recomputeArbitratedTelemetry() }
    }

    // MARK: - Published Live Telemetry (Arbitrated)

    @Published var powerWatts: Int = 0
    @Published var cadenceRPM: Double = 0
    @Published var speedKMH: Double = 0
    @Published var heartRateBPM: Int?
    @Published var leftRightBalancePercent: Double?
    @Published var hrvRMSSDms: Double?
    @Published var coreTempCelsius: Double?
    @Published var steeringAngleDegrees: Double?
    @Published var virtualGear: Int?
    @Published var fanSpeedPercent: Int = 0
    @Published var hrmContactDetected: Bool?
    @Published var powerSourceLabel: String = "None"
    @Published var activeProtocolBadge: String = "OFF"

    @Published var lastGradeCommandPercent: Double = 0
    @Published var lastTargetPowerWatts: Int?
    @Published var lastControlMessage: String = "Idle"
    @Published var activeRoadSurfacePattern: TacxRoadSurfacePattern = .off
    @Published var smo2Percent: Double?
    @Published var radarThreatCount: Int = 0
    @Published var radarNearestMeters: Int?
    @Published var drivetrainGearLabel: String?
    @Published var tirePressurePSI: Double?

    // MARK: - Computed Properties

    var supportsRoadFeel: Bool {
        connectedDevices[.controllableTrainer]?.capabilities.supportsRoadFeel == true && antFECTXChar != nil
    }

    var supportsDownhillDrive: Bool {
        connectedDevices[.controllableTrainer]?.capabilities.supportsDownhillDrive == true
    }

    var hasAnyPowerSource: Bool {
        if slotStates[.controllableTrainer]?.isConnected == true { return true }
        if slotStates[.powerMeter]?.isConnected == true { return true }
        if slotStates[.speedSensor]?.isConnected == true { return true }
        if selectedKeiserID != nil { return true }
        return false
    }

    var supportsPhysicalTilt: Bool {
        guard let info = connectedDevices[.controllableTrainer] else { return false }
        if info.capabilities.supportsTilt { return true }
        if let range = ftmsInclinationRange,
           range.minPercent < 0,
           range.maxPercent > 0,
           info.category == .smartBike {
            return true
        }
        return false
    }

    var activeMinGradePercent: Double {
        ftmsInclinationRange?.minPercent
            ?? connectedDevices[.controllableTrainer]?.capabilities.minGradePercent
            ?? FTMSProtocol.minGradePercent
    }

    var activeMaxGradePercent: Double {
        ftmsInclinationRange?.maxPercent
            ?? connectedDevices[.controllableTrainer]?.capabilities.maxGradePercent
            ?? FTMSProtocol.maxGradePercent
    }

    var primaryDeviceInfo: ConnectedDeviceInfo? {
        TelemetryArbitrator.selectPrimaryDevice(
            from: connectedDevices,
            preferPowerMeter: preferPowerMeterSource
        )
    }

    var recordedDevicesMetadata: [RecordedDeviceMetadata] {
        TelemetryArbitrator.buildRecordedMetadata(from: connectedDevices)
    }

    // MARK: - Private CoreBluetooth State

    private var centralManager: CBCentralManager!
    private var peripheralsById: [UUID: CBPeripheral] = [:]
    private var peripheralsBySlot: [SensorSlot: CBPeripheral] = [:]
    private var advertisedUUIDsById: [UUID: [CBUUID]] = [:]
    private var manufacturerCompanyIDById: [UUID: UInt16] = [:]
    private var passiveKeiserIDs: Set<UUID> = []
    private var selectedKeiserID: UUID?

    // Discovered characteristics per peripheral
    private var ftmsControlPointChar: CBCharacteristic?
    private var antFECTXChar: CBCharacteristic?
    private var wahooLegacyControlChar: CBCharacteristic?
    private var cpsControlPointChar: CBCharacteristic?
    private var headwindChar: CBCharacteristic?
    private var sterzoChallengeChar: CBCharacteristic?
    private var zwiftSyncTXChar: CBCharacteristic?
    private var echelonWriteChar: CBCharacteristic?

    // FTMS capabilities read from hardware
    private var ftmsFeatures: FTMSFeatureSet?
    private var ftmsInclinationRange: FTMSInclinationRange?
    private var ftmsResistanceRange: FTMSResistanceRange?
    private var ftmsPowerRange: FTMSPowerRange?
    private var hasReceivedIndoorBikeData: Bool = false
    private var hasReceivedAntFECData: Bool = false

    // Serialized FTMS Control Point command queue
    private var commandQueue: [Data] = []
    private var isAwaitingControlResponse: Bool = false
    private var controlTimeoutTask: Task<Void, Never>?
    private var handshakeStarted: Bool = false
    private var wahooUnlocked: Bool = false

    // Sensor trackers
    private let cscTracker = CSCKinematicsTracker(wheelCircumferenceMM: 2105)
    private var lastTrainerCrankRevs: UInt16?
    private var lastTrainerCrankTime: UInt16?
    private var lastPMCrankRevs: UInt16?
    private var lastPMCrankTime: UInt16?
    private var rrIntervalBuffer: [Double] = []
    private var lastHeadwindSendDate: Date = .distantPast
    private var lastHeadwindModeSent: HeadwindControlMode?
    private var lastHeadwindPercentSent: Int = -1

    // Raw per-source telemetry fed into TelemetryArbitrator
    private var trainerPowerWatts: Int?
    private var trainerCadenceRPM: Double?
    private var trainerSpeedKMH: Double?
    private var trainerHeartRateBPM: Int?
    private var trainerLeftRightBalance: Double?
    private var trainerProtocol: DeviceProtocolKind?

    private var pmPowerWatts: Int?
    private var pmCadenceRPM: Double?
    private var pmLeftRightBalance: Double?

    private var cscSpeedKMH: Double?
    private var cscCadenceRPM: Double?

    private var rawHrmBPM: Int?
    private var rawHrmRMSSDms: Double?
    private var rawHrmContactDetected: Bool?

    private var rawCoreTempCelsius: Double?
    private var rawSteeringAngleDegrees: Double?
    private var rawVirtualGear: Int?
    private var rawSmo2Percent: Double?
    private var rawRadarThreatCount: Int = 0
    private var rawRadarNearestMeters: Int?
    private var rawDrivetrainGearLabel: String?
    private var rawTirePressurePSI: Double?

    // Persistence keys
    private let lastBikeUUIDKey = "bayride.lastBikeUUID"
    private let lastHRMUUIDKey = "bayride.lastHRMUUID"
    private func slotStorageKey(_ slot: SensorSlot) -> String {
        "bayride.lastSlotUUID.\(slot.rawValue)"
    }

    // All cycling BLE service UUIDs scanned by default
    private static let defaultScanServices: [CBUUID] = [
        FTMSUUIDs.ftmsService,
        FTMSUUIDs.cpsService,
        CSCUUIDs.service,
        HRMUUIDs.heartRateService,
        ANTFECUUIDs.service,
        Concept2PM5UUIDs.service,
        WahooLegacyUUIDs.headwindService,
        SterzoUUIDs.service,
        ZwiftControllerUUIDs.service,
        CoreTempUUIDs.healthThermometerService,
        EchelonUUIDs.service,
        ElectronicShiftingUUIDs.shimanoDi2Service,
        ElectronicShiftingUUIDs.sramAXSService,
        CyclingRadarUUIDs.service,
        MuscleOxygenUUIDs.moxyService
    ]

    // Services requested after connecting to any peripheral
    private static let discoveryServices: [CBUUID] = [
        FTMSUUIDs.ftmsService,
        FTMSUUIDs.cpsService,
        CSCUUIDs.service,
        HRMUUIDs.heartRateService,
        ANTFECUUIDs.service,
        Concept2PM5UUIDs.service,
        WahooLegacyUUIDs.headwindService,
        SterzoUUIDs.service,
        ZwiftControllerUUIDs.service,
        CoreTempUUIDs.healthThermometerService,
        EchelonUUIDs.service,
        ElectronicShiftingUUIDs.shimanoDi2Service,
        ElectronicShiftingUUIDs.sramAXSService,
        CyclingRadarUUIDs.service,
        MuscleOxygenUUIDs.moxyService,
        FTMSUUIDs.deviceInfoService,
        FTMSUUIDs.batteryService
    ]

    // MARK: - Init

    override init() {
        super.init()
        for slot in SensorSlot.allCases {
            slotStates[slot] = .disconnected
        }
        cscTracker.wheelCircumferenceMM = wheelCircumferenceMM
        centralManager = CBCentralManager(delegate: self, queue: .main)
    }

    // MARK: - Scanning

    func startScanning() {
        guard bluetoothState == .poweredOn else {
            lastControlMessage = "Bluetooth is not powered on."
            return
        }
        isScanning = true
        discoveredSensors.removeAll(keepingCapacity: true)
        discoveredBikes.removeAll(keepingCapacity: true)
        discoveredHRMs.removeAll(keepingCapacity: true)

        let services: [CBUUID]? = scanAllBLEDevices ? nil : Self.defaultScanServices
        centralManager.scanForPeripherals(
            withServices: services,
            options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]
        )
        attemptAutoReconnectIfAvailable()
    }

    func stopScanning() {
        guard isScanning else { return }
        isScanning = false
        centralManager.stopScan()
    }

    // MARK: - Multi-Slot Connect / Disconnect

    func connect(sensorID: UUID, to slot: SensorSlot) {
        // Handle passive Keiser M3i manufacturer broadcast (no GATT connection)
        if passiveKeiserIDs.contains(sensorID), slot == .controllableTrainer {
            disconnect(slot: .controllableTrainer)
            selectedKeiserID = sensorID
            let sensor = discoveredSensors.first(where: { $0.id == sensorID })
            let name = sensor?.name ?? "Keiser M3i"
            let profile = DeviceCatalog.profile(id: "keiser_m3i")
            let info = ConnectedDeviceInfo(
                id: sensorID,
                name: name,
                category: .smartBike,
                slot: .controllableTrainer,
                protocolUsed: .keiserBroadcast,
                brand: profile?.brand ?? "Keiser",
                model: profile?.modelName ?? "M3i",
                firmwareVersion: nil,
                hardwareVersion: nil,
                serialNumber: nil,
                batteryPercent: nil,
                rssi: sensor?.rssi ?? -65,
                capabilities: profile?.capabilities ?? DeviceCapabilities(supportsPower: true, supportsCadence: true, supportsSpeed: true, supportsHeartRate: true),
                fitManufacturerID: profile?.fitManufacturerID ?? 255,
                lastUpdated: Date()
            )
            connectedDevices[.controllableTrainer] = info
            setSlotState(.ready, for: .controllableTrainer)
            trainerProtocol = .keiserBroadcast
            activeControlProtocol = .keiserBroadcast
            connectedBikeName = name
            lastControlMessage = "Listening to \(name) broadcast"
            persistSlotUUID(sensorID, for: .controllableTrainer)
            recomputeArbitratedTelemetry()
            return
        }

        guard let peripheral = peripheralsById[sensorID] else { return }
        disconnect(slot: slot)

        peripheralsBySlot[slot] = peripheral
        persistSlotUUID(sensorID, for: slot)

        let existingSensor = discoveredSensors.first(where: { $0.id == sensorID })
        let advUUIDs = advertisedUUIDsById[sensorID] ?? []
        let companyID = manufacturerCompanyIDById[sensorID]
        let name = existingSensor?.name ?? peripheral.name ?? slot.displayName
        let matched = DeviceCatalog.match(
            name: name,
            advertisedServiceUUIDs: advUUIDs,
            manufacturerCompanyID: companyID
        )
        let category = matched?.category ?? existingSensor?.category ?? defaultCategory(for: slot)
        let proto = preferredProtocol(
            for: slot,
            matched: matched,
            advertisedUUIDs: advUUIDs,
            companyID: companyID
        )
        let info = ConnectedDeviceInfo(
            id: sensorID,
            name: name,
            category: category,
            slot: slot,
            protocolUsed: proto,
            brand: matched?.brand,
            model: matched?.modelName,
            firmwareVersion: nil,
            hardwareVersion: nil,
            serialNumber: nil,
            batteryPercent: nil,
            rssi: existingSensor?.rssi ?? -65,
            capabilities: matched?.capabilities ?? defaultCapabilities(for: slot),
            fitManufacturerID: matched?.fitManufacturerID,
            lastUpdated: Date()
        )
        connectedDevices[slot] = info
        setSlotState(.connecting, for: slot)

        if slot == .controllableTrainer {
            connectedBikeName = name
            hasFTMSControl = false
            handshakeStarted = false
            wahooUnlocked = false
            hasReceivedIndoorBikeData = false
            hasReceivedAntFECData = false
            ftmsFeatures = nil
            ftmsInclinationRange = nil
            ftmsResistanceRange = nil
            ftmsPowerRange = nil
            activeControlProtocol = nil
        } else if slot == .heartRateMonitor {
            connectedHRMName = name
        }

        peripheral.delegate = self
        if peripheral.state == .connected {
            setSlotState(.discoveringServices, for: slot)
            peripheral.discoverServices(Self.discoveryServices)
        } else {
            centralManager.connect(peripheral, options: nil)
        }
    }

    func disconnect(slot: SensorSlot) {
        if slot == .controllableTrainer, selectedKeiserID != nil {
            selectedKeiserID = nil
            trainerPowerWatts = nil
            trainerCadenceRPM = nil
            trainerSpeedKMH = nil
            trainerHeartRateBPM = nil
            trainerLeftRightBalance = nil
            trainerProtocol = nil
            activeControlProtocol = nil
            activeRoadSurfacePattern = .off
            connectedBikeName = nil
            connectedDevices.removeValue(forKey: .controllableTrainer)
            setSlotState(.disconnected, for: .controllableTrainer)
            recomputeArbitratedTelemetry()
            return
        }

        let peripheral = peripheralsBySlot.removeValue(forKey: slot)
        connectedDevices.removeValue(forKey: slot)
        setSlotState(.disconnected, for: slot)

        switch slot {
        case .controllableTrainer:
            controlTimeoutTask?.cancel()
            controlTimeoutTask = nil
            commandQueue.removeAll()
            isAwaitingControlResponse = false
            ftmsControlPointChar = nil
            antFECTXChar = nil
            wahooLegacyControlChar = nil
            echelonWriteChar = nil
            hasFTMSControl = false
            handshakeStarted = false
            wahooUnlocked = false
            hasReceivedIndoorBikeData = false
            hasReceivedAntFECData = false
            ftmsFeatures = nil
            ftmsInclinationRange = nil
            ftmsResistanceRange = nil
            ftmsPowerRange = nil
            activeControlProtocol = nil
            activeRoadSurfacePattern = .off
            trainerPowerWatts = nil
            trainerCadenceRPM = nil
            trainerSpeedKMH = nil
            trainerHeartRateBPM = nil
            trainerLeftRightBalance = nil
            trainerProtocol = nil
            lastTrainerCrankRevs = nil
            lastTrainerCrankTime = nil
            connectedBikeName = nil
        case .powerMeter:
            cpsControlPointChar = nil
            pmPowerWatts = nil
            pmCadenceRPM = nil
            pmLeftRightBalance = nil
            lastPMCrankRevs = nil
            lastPMCrankTime = nil
        case .speedSensor:
            cscSpeedKMH = nil
            if peripheralsBySlot[.cadenceSensor] == nil {
                cscTracker.reset()
            }
        case .cadenceSensor:
            cscCadenceRPM = nil
            if peripheralsBySlot[.speedSensor] == nil {
                cscTracker.reset()
            }
        case .heartRateMonitor:
            rawHrmBPM = nil
            rawHrmRMSSDms = nil
            rawHrmContactDetected = nil
            rrIntervalBuffer.removeAll()
            connectedHRMName = nil
        case .accessory:
            headwindChar = nil
            sterzoChallengeChar = nil
            zwiftSyncTXChar = nil
            rawCoreTempCelsius = nil
            rawSteeringAngleDegrees = nil
            rawVirtualGear = nil
            rawSmo2Percent = nil
            rawRadarThreatCount = 0
            rawRadarNearestMeters = nil
            rawDrivetrainGearLabel = nil
            rawTirePressurePSI = nil
            fanSpeedPercent = 0
        case .bikeComputer:
            break
        }

        if let p = peripheral, slots(for: p.identifier).isEmpty {
            centralManager.cancelPeripheralConnection(p)
        }
        recomputeArbitratedTelemetry()
    }

    func disconnectAll() {
        for slot in SensorSlot.allCases {
            if peripheralsBySlot[slot] != nil || connectedDevices[slot] != nil || (slot == .controllableTrainer && selectedKeiserID != nil) {
                disconnect(slot: slot)
            }
        }
    }

    // MARK: - Legacy Single-Device Wrappers

    func connectBike(id: UUID) {
        connect(sensorID: id, to: .controllableTrainer)
    }

    func disconnectBike() {
        disconnect(slot: .controllableTrainer)
    }

    func connectHRM(id: UUID) {
        connect(sensorID: id, to: .heartRateMonitor)
    }

    func disconnectHRM() {
        disconnect(slot: .heartRateMonitor)
    }

    // MARK: - Trainer Control Commands (FTMS > ANT+ FE-C > Wahoo Legacy)

    func setSimulationParameters(
        gradePercent: Double,
        crr: Double,
        windSpeedMPS: Double = 0.0,
        cw: Double = 0.51
    ) {
        let minG = activeMinGradePercent
        let maxG = activeMaxGradePercent
        let clamped = max(minG, min(maxG, gradePercent))
        lastGradeCommandPercent = clamped
        lastTargetPowerWatts = nil

        switch activeControlProtocol {
        case .ftms:
            let payload = FTMSProtocol.setIndoorBikeSimulation(
                windSpeedMPS: windSpeedMPS,
                gradePercent: clamped,
                crr: crr,
                cw: cw,
                minGrade: minG,
                maxGrade: maxG
            )
            enqueueControlCommand(payload, coalesceOpCode: 0x11)
        case .antFEC:
            if let tx = antFECTXChar, let p = peripheralsBySlot[.controllableTrainer] {
                let frame = ANTFECProtocol.encodeTrackResistance(gradePercent: clamped, crr: crr)
                writeCharacteristic(frame, to: tx, on: p)
            }
        case .wahooLegacy:
            if let ch = wahooLegacyControlChar, let p = peripheralsBySlot[.controllableTrainer] {
                if !wahooUnlocked {
                    writeCharacteristic(WahooLegacyProtocol.unlock(), to: ch, on: p)
                    wahooUnlocked = true
                }
                writeCharacteristic(WahooLegacyProtocol.setGrade(gradePercent: clamped), to: ch, on: p)
            }
        default:
            break
        }
    }

    func setTargetPower(watts: Int) {
        let clamped = max(0, min(2500, watts))
        lastTargetPowerWatts = clamped
        lastGradeCommandPercent = 0

        switch activeControlProtocol {
        case .ftms:
            enqueueControlCommand(FTMSProtocol.setTargetPower(watts: clamped), coalesceOpCode: 0x05)
        case .antFEC:
            if let tx = antFECTXChar, let p = peripheralsBySlot[.controllableTrainer] {
                writeCharacteristic(ANTFECProtocol.encodeTargetPower(watts: clamped), to: tx, on: p)
            }
        case .wahooLegacy:
            if let ch = wahooLegacyControlChar, let p = peripheralsBySlot[.controllableTrainer] {
                if !wahooUnlocked {
                    writeCharacteristic(WahooLegacyProtocol.unlock(), to: ch, on: p)
                    wahooUnlocked = true
                }
                writeCharacteristic(WahooLegacyProtocol.setERGMode(watts: clamped), to: ch, on: p)
            }
        default:
            break
        }
    }

    func setResistanceLevel(level: Double) {
        let clamped = max(0.0, min(100.0, level))
        lastTargetPowerWatts = nil

        switch activeControlProtocol {
        case .ftms:
            enqueueControlCommand(FTMSProtocol.setTargetResistanceLevel(level: clamped), coalesceOpCode: 0x04)
        case .antFEC:
            if let tx = antFECTXChar, let p = peripheralsBySlot[.controllableTrainer] {
                writeCharacteristic(ANTFECProtocol.encodeBasicResistance(percent: clamped), to: tx, on: p)
            }
        case .wahooLegacy:
            if let ch = wahooLegacyControlChar, let p = peripheralsBySlot[.controllableTrainer] {
                if !wahooUnlocked {
                    writeCharacteristic(WahooLegacyProtocol.unlock(), to: ch, on: p)
                    wahooUnlocked = true
                }
                writeCharacteristic(WahooLegacyProtocol.setResistance(percent: clamped), to: ch, on: p)
            }
        default:
            break
        }
    }

    func sendStartOrResume() {
        if activeControlProtocol == .ftms || ftmsControlPointChar != nil {
            enqueueControlCommand(FTMSProtocol.startOrResume())
        }
    }

    func sendPause() {
        if activeControlProtocol == .ftms || ftmsControlPointChar != nil {
            enqueueControlCommand(FTMSProtocol.stopOrPause(pause: true))
        }
    }

    func setRoadSurface(pattern: TacxRoadSurfacePattern, intensityPercent: Int) {
        guard supportsRoadFeel,
              let tx = antFECTXChar,
              let p = peripheralsBySlot[.controllableTrainer] else {
            return
        }
        let clamped = max(0, min(100, intensityPercent))
        let frame = ANTFECProtocol.encodeTacxRoadSurface(
            patternCode: pattern.rawValue,
            intensityPercent: clamped
        )
        writeCharacteristic(frame, to: tx, on: p)
        activeRoadSurfacePattern = pattern
        lastControlMessage = pattern == .off
            ? "Road Feel off"
            : "Road Feel: \(pattern.displayName) (\(clamped)%)"
    }

    func syncUserConfiguration(riderWeightKg: Double, bikeWeightKg: Double, wheelCircumferenceMM: Int) {
        if let tx = antFECTXChar, let p = peripheralsBySlot[.controllableTrainer] {
            let diameterMeters = Double(max(500, min(3500, wheelCircumferenceMM))) / 1000.0 / Double.pi
            let userFrame = ANTFECProtocol.encodeUserConfiguration(
                riderWeightKg: riderWeightKg,
                bikeWeightKg: bikeWeightKg,
                wheelDiameterMeters: diameterMeters
            )
            let windFrame = ANTFECProtocol.encodeWindResistance()
            writeCharacteristic(userFrame, to: tx, on: p)
            writeCharacteristic(windFrame, to: tx, on: p)
        }
        if ftmsControlPointChar != nil && ftmsFeatures?.supportsWheelCircumference == true {
            enqueueControlCommand(
                FTMSProtocol.setWheelCircumference(mm: wheelCircumferenceMM),
                coalesceOpCode: 0x12
            )
        }
    }

    func calibratePowerMeter() {
        if let cpsCtrl = cpsControlPointChar,
           let p = peripheralsBySlot[.powerMeter] ?? peripheralsBySlot[.controllableTrainer] {
            writeCharacteristic(FTMSProtocol.requestCPSZeroOffsetCalibration(), to: cpsCtrl, on: p)
            lastControlMessage = "Requested power meter zero-offset calibration…"
            return
        }
        if ftmsControlPointChar != nil {
            enqueueControlCommand(FTMSProtocol.startSpinDown())
            lastControlMessage = "Requested FTMS spin-down calibration…"
            return
        }
        lastControlMessage = "No connected device supports calibration"
    }

    // MARK: - Wahoo Headwind Control

    func setHeadwindSpeed(percent: Int) {
        let clamped = max(0, min(100, percent))
        fanSpeedPercent = clamped
        guard let ch = headwindChar, let p = peripheralOwning(characteristic: ch) else {
            return
        }
        let payload = clamped == 0
            ? WahooHeadwindProtocol.setOff()
            : WahooHeadwindProtocol.setManualSpeed(percent: clamped)
        writeCharacteristic(payload, to: ch, on: p)
        lastHeadwindSendDate = Date()
        lastHeadwindPercentSent = clamped
    }

    func updateHeadwindFromTelemetry(
        hr: Int?,
        maxHR: Int,
        speedKMH: Double,
        mode: HeadwindControlMode
    ) {
        guard let ch = headwindChar, let p = peripheralOwning(characteristic: ch) else { return }
        let now = Date()
        guard now.timeIntervalSince(lastHeadwindSendDate) >= 1.0 else { return }

        let targetPercent: Int
        switch mode {
        case .off:
            targetPercent = 0
        case .manual:
            targetPercent = fanSpeedPercent
        case .heartRate:
            targetPercent = WahooHeadwindProtocol.recommendedFanPercent(
                heartRateBPM: hr,
                maxHR: maxHR,
                speedKMH: speedKMH,
                mode: "heartRate"
            )
        case .speed:
            targetPercent = WahooHeadwindProtocol.recommendedFanPercent(
                heartRateBPM: hr,
                maxHR: maxHR,
                speedKMH: speedKMH,
                mode: "speed"
            )
        }

        guard mode != lastHeadwindModeSent || targetPercent != lastHeadwindPercentSent else { return }
        lastHeadwindSendDate = now
        lastHeadwindModeSent = mode
        lastHeadwindPercentSent = targetPercent
        fanSpeedPercent = targetPercent

        let payload = targetPercent == 0
            ? WahooHeadwindProtocol.setOff()
            : WahooHeadwindProtocol.setManualSpeed(percent: targetPercent)
        writeCharacteristic(payload, to: ch, on: p)
    }

    // MARK: - Persistence & Auto-Reconnect

    private func persistSlotUUID(_ uuid: UUID, for slot: SensorSlot) {
        UserDefaults.standard.set(uuid.uuidString, forKey: slotStorageKey(slot))
        if slot == .controllableTrainer {
            UserDefaults.standard.set(uuid.uuidString, forKey: lastBikeUUIDKey)
        } else if slot == .heartRateMonitor {
            UserDefaults.standard.set(uuid.uuidString, forKey: lastHRMUUIDKey)
        }
    }

    private func storedUUID(for slot: SensorSlot) -> UUID? {
        if let raw = UserDefaults.standard.string(forKey: slotStorageKey(slot)),
           let uuid = UUID(uuidString: raw) {
            return uuid
        }
        // Migrate legacy keys
        if slot == .controllableTrainer,
           let raw = UserDefaults.standard.string(forKey: lastBikeUUIDKey),
           let uuid = UUID(uuidString: raw) {
            return uuid
        }
        if slot == .heartRateMonitor,
           let raw = UserDefaults.standard.string(forKey: lastHRMUUIDKey),
           let uuid = UUID(uuidString: raw) {
            return uuid
        }
        return nil
    }

    private func attemptAutoReconnectIfAvailable() {
        for slot in SensorSlot.allCases {
            guard peripheralsBySlot[slot] == nil,
                  !(slot == .controllableTrainer && selectedKeiserID != nil),
                  let uuid = storedUUID(for: slot) else {
                continue
            }
            let known = centralManager.retrievePeripherals(withIdentifiers: [uuid])
            if let p = known.first {
                peripheralsById[p.identifier] = p
                registerDiscovered(
                    peripheral: p,
                    name: p.name ?? slot.displayName,
                    advUUIDs: advertisedUUIDsById[p.identifier] ?? [],
                    manufacturerCompanyID: manufacturerCompanyIDById[p.identifier],
                    rssi: -60,
                    isPassive: false
                )
            }
        }
    }

    // MARK: - Discovery Helpers

    private func registerDiscovered(
        peripheral: CBPeripheral,
        name: String,
        advUUIDs: [CBUUID],
        manufacturerCompanyID: UInt16?,
        rssi: Int,
        isPassive: Bool
    ) {
        let id = peripheral.identifier
        if !advUUIDs.isEmpty {
            let merged = Array(Set((advertisedUUIDsById[id] ?? []) + advUUIDs))
            advertisedUUIDsById[id] = merged
        }
        if let manufacturerCompanyID {
            manufacturerCompanyIDById[id] = manufacturerCompanyID
        }
        if isPassive {
            passiveKeiserIDs.insert(id)
        }

        let effectiveUUIDs = advertisedUUIDsById[id] ?? advUUIDs
        let effectiveCompanyID = manufacturerCompanyIDById[id] ?? manufacturerCompanyID
        let matched = DeviceCatalog.match(
            name: name,
            advertisedServiceUUIDs: effectiveUUIDs,
            manufacturerCompanyID: effectiveCompanyID
        )
        let category = matched?.category ?? DeviceCatalog.inferCategory(
            name: name,
            advertisedServiceUUIDs: effectiveUUIDs,
            manufacturerCompanyID: effectiveCompanyID
        )
        let protocols = inferAdvertisedProtocols(
            matched: matched,
            advUUIDs: effectiveUUIDs,
            manufacturerCompanyID: effectiveCompanyID
        )
        let slots = inferSuggestedSlots(category: category, protocols: protocols)
        let kind = sensorKind(for: category)

        let sensor = DiscoveredSensor(
            id: id,
            name: name,
            kind: kind,
            rssi: rssi,
            category: category,
            matchedProfileId: matched?.id,
            brand: matched?.brand,
            advertisedProtocols: protocols,
            isPassiveBroadcast: isPassive,
            suggestedSlots: slots
        )

        if let idx = discoveredSensors.firstIndex(where: { $0.id == id }) {
            let existing = discoveredSensors[idx]
            discoveredSensors[idx] = DiscoveredSensor(
                id: id,
                name: (name == "Unknown Device" && existing.name != "Unknown Device") ? existing.name : name,
                kind: kind,
                rssi: rssi,
                category: category,
                matchedProfileId: matched?.id ?? existing.matchedProfileId,
                brand: matched?.brand ?? existing.brand,
                advertisedProtocols: protocols.isEmpty ? existing.advertisedProtocols : protocols,
                isPassiveBroadcast: isPassive || existing.isPassiveBroadcast,
                suggestedSlots: slots
            )
        } else {
            discoveredSensors.append(sensor)
        }

        discoveredSensors.sort { a, b in
            let aMatched = a.matchedProfileId != nil
            let bMatched = b.matchedProfileId != nil
            if aMatched != bMatched { return aMatched }
            return a.rssi > b.rssi
        }

        // Keep legacy arrays synchronized
        if category == .smartBike || category == .smartTrainer || slots.contains(.controllableTrainer) {
            if let idx = discoveredBikes.firstIndex(where: { $0.id == id }) {
                discoveredBikes[idx] = sensor
            } else {
                discoveredBikes.append(sensor)
            }
            discoveredBikes.sort { a, b in
                let aMatched = a.matchedProfileId != nil
                let bMatched = b.matchedProfileId != nil
                if aMatched != bMatched { return aMatched }
                return a.rssi > b.rssi
            }
        }
        if category == .heartRateMonitor || protocols.contains(.hrm) {
            if let idx = discoveredHRMs.firstIndex(where: { $0.id == id }) {
                discoveredHRMs[idx] = sensor
            } else {
                discoveredHRMs.append(sensor)
            }
            discoveredHRMs.sort { $0.rssi > $1.rssi }
        }
    }

    private func inferAdvertisedProtocols(
        matched: DeviceProfile?,
        advUUIDs: [CBUUID],
        manufacturerCompanyID: UInt16?
    ) -> [DeviceProtocolKind] {
        var set = Set<DeviceProtocolKind>()
        let uuidSet = Set(advUUIDs)
        if uuidSet.contains(FTMSUUIDs.ftmsService) { set.insert(.ftms) }
        if uuidSet.contains(FTMSUUIDs.cpsService) { set.insert(.cps) }
        if uuidSet.contains(CSCUUIDs.service) { set.insert(.csc) }
        if uuidSet.contains(HRMUUIDs.heartRateService) { set.insert(.hrm) }
        if uuidSet.contains(ANTFECUUIDs.service) { set.insert(.antFEC) }
        if uuidSet.contains(Concept2PM5UUIDs.service) { set.insert(.concept2PM5) }
        if uuidSet.contains(WahooLegacyUUIDs.headwindService) { set.insert(.headwind) }
        if uuidSet.contains(SterzoUUIDs.service) { set.insert(.sterzoSteering) }
        if uuidSet.contains(ZwiftControllerUUIDs.service) { set.insert(.zwiftController) }
        if uuidSet.contains(CoreTempUUIDs.healthThermometerService) { set.insert(.coreTemp) }
        if uuidSet.contains(EchelonUUIDs.service) { set.insert(.echelonBLE) }
        if uuidSet.contains(ElectronicShiftingUUIDs.shimanoDi2Service) { set.insert(.electronicShifting) }
        if uuidSet.contains(ElectronicShiftingUUIDs.sramAXSService) {
            if matched?.supportedProtocols.contains(.tirePressure) == true {
                set.insert(.tirePressure)
            } else {
                set.insert(.electronicShifting)
            }
        }
        if uuidSet.contains(CyclingRadarUUIDs.service) { set.insert(.cyclingRadar) }
        if uuidSet.contains(MuscleOxygenUUIDs.moxyService) { set.insert(.muscleOxygen) }
        if manufacturerCompanyID == KeiserM3iProtocol.manufacturerCompanyID {
            set.insert(.keiserBroadcast)
        }
        if set.isEmpty, let matched {
            return matched.supportedProtocols
        }
        let order: [DeviceProtocolKind] = [
            .ftms, .antFEC, .wahooLegacy, .echelonBLE, .concept2PM5, .keiserBroadcast,
            .cps, .csc, .hrm, .headwind, .sterzoSteering, .zwiftController, .coreTemp,
            .electronicShifting, .cyclingRadar, .muscleOxygen, .tirePressure
        ]
        return order.filter { set.contains($0) }
    }

    private func inferSuggestedSlots(
        category: DeviceCategory,
        protocols: [DeviceProtocolKind]
    ) -> [SensorSlot] {
        switch category {
        case .smartBike, .smartTrainer:
            var out: [SensorSlot] = [.controllableTrainer]
            if protocols.contains(.cps) { out.append(.powerMeter) }
            return out
        case .classicTrainer:
            return [.speedSensor]
        case .powerMeter:
            return [.powerMeter]
        case .speedCadence:
            return [.speedSensor, .cadenceSensor]
        case .heartRateMonitor:
            return [.heartRateMonitor]
        case .bikeComputer:
            return [.bikeComputer]
        case .accessory:
            return [.accessory]
        }
    }

    private func sensorKind(for category: DeviceCategory) -> SensorKind {
        switch category {
        case .smartBike: return .smartBike
        case .smartTrainer, .classicTrainer: return .smartTrainer
        case .powerMeter: return .powerMeter
        case .speedCadence: return .speedCadence
        case .heartRateMonitor: return .heartRateMonitor
        case .bikeComputer: return .bikeComputer
        case .accessory: return .accessory
        }
    }

    private func defaultCategory(for slot: SensorSlot) -> DeviceCategory {
        switch slot {
        case .controllableTrainer: return .smartTrainer
        case .powerMeter: return .powerMeter
        case .speedSensor, .cadenceSensor: return .speedCadence
        case .heartRateMonitor: return .heartRateMonitor
        case .bikeComputer: return .bikeComputer
        case .accessory: return .accessory
        }
    }

    private func defaultCapabilities(for slot: SensorSlot) -> DeviceCapabilities {
        switch slot {
        case .controllableTrainer:
            return DeviceCapabilities(supportsPower: true, supportsCadence: true, supportsSpeed: true, supportsERG: true, supportsSIM: true)
        case .powerMeter:
            return DeviceCapabilities(supportsPower: true, supportsCadence: true, supportsCalibration: true, supportsBattery: true)
        case .speedSensor:
            return DeviceCapabilities(supportsSpeed: true, supportsBattery: true)
        case .cadenceSensor:
            return DeviceCapabilities(supportsCadence: true, supportsBattery: true)
        case .heartRateMonitor:
            return DeviceCapabilities(supportsHeartRate: true, supportsHRV: true, supportsBattery: true)
        case .bikeComputer:
            return DeviceCapabilities(supportsBattery: true, supportsBridgeBroadcast: true)
        case .accessory:
            return DeviceCapabilities(supportsBattery: true)
        }
    }

    private func preferredProtocol(
        for slot: SensorSlot,
        matched: DeviceProfile?,
        advertisedUUIDs: [CBUUID],
        companyID: UInt16?
    ) -> DeviceProtocolKind {
        let protos = inferAdvertisedProtocols(matched: matched, advUUIDs: advertisedUUIDs, manufacturerCompanyID: companyID)
        switch slot {
        case .controllableTrainer:
            if protos.contains(.ftms) { return .ftms }
            if protos.contains(.antFEC) { return .antFEC }
            if protos.contains(.wahooLegacy) { return .wahooLegacy }
            if protos.contains(.echelonBLE) { return .echelonBLE }
            if protos.contains(.concept2PM5) { return .concept2PM5 }
            if protos.contains(.keiserBroadcast) { return .keiserBroadcast }
            return .ftms
        case .powerMeter:
            return .cps
        case .speedSensor, .cadenceSensor:
            return .csc
        case .heartRateMonitor:
            return .hrm
        case .bikeComputer:
            return .bleBridgePeripheral
        case .accessory:
            return protos.first ?? .bleBridgePeripheral
        }
    }

    // MARK: - Internal Helpers

    private func slots(for peripheralID: UUID) -> [SensorSlot] {
        peripheralsBySlot.compactMap { slot, peripheral in
            peripheral.identifier == peripheralID ? slot : nil
        }
    }

    private func peripheralOwning(characteristic: CBCharacteristic) -> CBPeripheral? {
        guard let service = characteristic.service else { return nil }
        return service.peripheral
    }

    private func setSlotState(_ newState: SensorConnectionState, for slot: SensorSlot) {
        slotStates[slot] = newState
        if slot == .controllableTrainer {
            bikeState = newState
        } else if slot == .heartRateMonitor {
            hrmState = newState
        }
    }

    private func writeCharacteristic(_ data: Data, to characteristic: CBCharacteristic, on peripheral: CBPeripheral) {
        let writeType: CBCharacteristicWriteType = characteristic.properties.contains(.write) ? .withResponse : .withoutResponse
        peripheral.writeValue(data, for: characteristic, type: writeType)
    }

    private func enqueueControlCommand(_ data: Data, coalesceOpCode: UInt8? = nil) {
        guard peripheralsBySlot[.controllableTrainer] != nil, ftmsControlPointChar != nil else { return }
        if let op = coalesceOpCode {
            commandQueue.removeAll { $0.first == op }
        }
        commandQueue.append(data)
        processNextControlCommand()
    }

    private func processNextControlCommand() {
        guard !isAwaitingControlResponse,
              let next = commandQueue.first,
              let peripheral = peripheralsBySlot[.controllableTrainer],
              let controlChar = ftmsControlPointChar else {
            return
        }
        commandQueue.removeFirst()
        isAwaitingControlResponse = true
        writeCharacteristic(next, to: controlChar, on: peripheral)

        controlTimeoutTask?.cancel()
        controlTimeoutTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard let self, self.isAwaitingControlResponse else { return }
            self.isAwaitingControlResponse = false
            self.processNextControlCommand()
        }
    }

    private func runFTMSHandshake() {
        guard !handshakeStarted else { return }
        handshakeStarted = true
        lastControlMessage = "Requesting FTMS control…"
        enqueueControlCommand(FTMSProtocol.requestControl())
        enqueueControlCommand(FTMSProtocol.startOrResume())
    }

    private func negotiateTrainerProtocol(for peripheral: CBPeripheral) {
        guard slots(for: peripheral.identifier).contains(.controllableTrainer) else { return }
        if ftmsControlPointChar != nil {
            activeControlProtocol = .ftms
            trainerProtocol = .ftms
        } else if antFECTXChar != nil {
            activeControlProtocol = .antFEC
            trainerProtocol = .antFEC
            setSlotState(.ready, for: .controllableTrainer)
            lastControlMessage = "ANT+ FE-C control active"
        } else if wahooLegacyControlChar != nil {
            activeControlProtocol = .wahooLegacy
            trainerProtocol = .wahooLegacy
            if !wahooUnlocked, let ch = wahooLegacyControlChar {
                writeCharacteristic(WahooLegacyProtocol.unlock(), to: ch, on: peripheral)
                wahooUnlocked = true
            }
            setSlotState(.ready, for: .controllableTrainer)
            lastControlMessage = "Wahoo Legacy control active"
        } else if echelonWriteChar != nil {
            activeControlProtocol = .echelonBLE
            trainerProtocol = .echelonBLE
            setSlotState(.ready, for: .controllableTrainer)
            lastControlMessage = "Echelon BLE active"
        }

        if let proto = activeControlProtocol, var info = connectedDevices[.controllableTrainer] {
            info.protocolUsed = proto
            info.lastUpdated = Date()
            connectedDevices[.controllableTrainer] = info
            recomputeArbitratedTelemetry()
        }
    }

    private func updateDeviceInfo(for peripheralID: UUID, mutate: (inout ConnectedDeviceInfo) -> Void) {
        let matchingSlots = slots(for: peripheralID)
        for slot in matchingSlots {
            guard var info = connectedDevices[slot] else { continue }
            mutate(&info)
            info.lastUpdated = Date()
            // Re-match catalog whenever DIS brand/model are available
            if info.brand != nil || info.model != nil {
                if let matched = DeviceCatalog.match(
                    name: info.name,
                    advertisedServiceUUIDs: advertisedUUIDsById[peripheralID] ?? [],
                    manufacturerCompanyID: manufacturerCompanyIDById[peripheralID],
                    disManufacturer: info.brand,
                    disModel: info.model
                ) {
                    info.category = matched.category
                    info.fitManufacturerID = matched.fitManufacturerID
                    // Preserve any hardware-verified FTMS inclination bounds
                    var caps = matched.capabilities
                    if slot == .controllableTrainer, let inc = ftmsInclinationRange {
                        caps.minGradePercent = inc.minPercent
                        caps.maxGradePercent = inc.maxPercent
                    }
                    info.capabilities = caps
                }
            }
            connectedDevices[slot] = info
        }
        recomputeArbitratedTelemetry()
    }

    private func computeCrankCadence(
        revs: UInt16,
        eventTime: UInt16,
        lastRevs: inout UInt16?,
        lastTime: inout UInt16?
    ) -> Double? {
        defer {
            lastRevs = revs
            lastTime = eventTime
        }
        guard let prevRevs = lastRevs, let prevTime = lastTime else { return nil }
        let dRevs = revs &- prevRevs
        let dTicks = eventTime &- prevTime
        guard dTicks > 0 else { return nil }
        let dtSeconds = Double(dTicks) / 1024.0
        guard dtSeconds > 0.1, dtSeconds < 5.0 else { return nil }
        let rpm = (Double(dRevs) / dtSeconds) * 60.0
        return rpm <= 220 ? rpm : nil
    }

    private func recomputeArbitratedTelemetry() {
        let input = TelemetrySourceInput(
            trainerPowerWatts: trainerPowerWatts,
            trainerCadenceRPM: trainerCadenceRPM,
            trainerSpeedKMH: trainerSpeedKMH,
            trainerHeartRateBPM: trainerHeartRateBPM,
            trainerLeftRightBalance: trainerLeftRightBalance,
            trainerProtocol: trainerProtocol ?? activeControlProtocol,
            trainerName: connectedDevices[.controllableTrainer]?.name,
            powerMeterWatts: pmPowerWatts,
            powerMeterCadenceRPM: pmCadenceRPM,
            powerMeterLeftRightBalance: pmLeftRightBalance,
            powerMeterName: connectedDevices[.powerMeter]?.name,
            cscSpeedKMH: cscSpeedKMH,
            cscCadenceRPM: cscCadenceRPM,
            cscSensorName: connectedDevices[.speedSensor]?.name ?? connectedDevices[.cadenceSensor]?.name,
            hrmBPM: rawHrmBPM,
            hrmRMSSDms: rawHrmRMSSDms,
            hrmContactDetected: rawHrmContactDetected,
            hrmName: connectedDevices[.heartRateMonitor]?.name,
            coreTempCelsius: rawCoreTempCelsius,
            steeringAngleDegrees: rawSteeringAngleDegrees,
            virtualGear: rawVirtualGear,
            smo2Percent: rawSmo2Percent,
            radarThreatCount: rawRadarThreatCount,
            radarNearestMeters: rawRadarNearestMeters,
            drivetrainGearLabel: rawDrivetrainGearLabel,
            tirePressurePSI: rawTirePressurePSI,
            preferPowerMeterSource: preferPowerMeterSource,
            classicTrainerCurveId: classicTrainerCurveId
        )
        let out = TelemetryArbitrator.arbitrate(input)

        if powerWatts != out.powerWatts { powerWatts = out.powerWatts }
        if cadenceRPM != out.cadenceRPM { cadenceRPM = out.cadenceRPM }
        if speedKMH != out.speedKMH { speedKMH = out.speedKMH }
        if heartRateBPM != out.heartRateBPM { heartRateBPM = out.heartRateBPM }
        if leftRightBalancePercent != out.leftRightBalancePercent { leftRightBalancePercent = out.leftRightBalancePercent }
        if hrvRMSSDms != out.hrvRMSSDms { hrvRMSSDms = out.hrvRMSSDms }
        if hrmContactDetected != out.hrmContactDetected { hrmContactDetected = out.hrmContactDetected }
        if coreTempCelsius != out.coreTempCelsius { coreTempCelsius = out.coreTempCelsius }
        if steeringAngleDegrees != out.steeringAngleDegrees { steeringAngleDegrees = out.steeringAngleDegrees }
        if virtualGear != out.virtualGear { virtualGear = out.virtualGear }
        if smo2Percent != out.smo2Percent { smo2Percent = out.smo2Percent }
        if radarThreatCount != out.radarThreatCount { radarThreatCount = out.radarThreatCount }
        if radarNearestMeters != out.radarNearestMeters { radarNearestMeters = out.radarNearestMeters }
        if drivetrainGearLabel != out.drivetrainGearLabel { drivetrainGearLabel = out.drivetrainGearLabel }
        if tirePressurePSI != out.tirePressurePSI { tirePressurePSI = out.tirePressurePSI }
        if powerSourceLabel != out.powerSourceLabel { powerSourceLabel = out.powerSourceLabel }

        let badge = out.activeProtocolKind?.badgeLabel ?? activeControlProtocol?.badgeLabel ?? "OFF"
        if activeProtocolBadge != badge { activeProtocolBadge = badge }
    }
}

// MARK: - CBCentralManagerDelegate

extension BluetoothManager: CBCentralManagerDelegate {
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        let cbState = central.state
        Task { @MainActor in
            self.bluetoothState = cbState
            if cbState == .poweredOn {
                self.attemptAutoReconnectIfAvailable()
            } else {
                self.isScanning = false
            }
        }
    }

    nonisolated func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        let advServices = (advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID]) ?? []
        let advName = (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? peripheral.name ?? "Unknown Device"
        let mfgData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data
        let rssiVal = RSSI.intValue

        var companyID: UInt16?
        var keiserBroadcast: KeiserM3iBroadcast?
        if let mfgData, mfgData.count >= 2 {
            let bytes = [UInt8](mfgData)
            let cid = FTMSProtocol.readUInt16LE(bytes, offset: 0)
            companyID = cid
            if cid == KeiserM3iProtocol.manufacturerCompanyID {
                keiserBroadcast = KeiserM3iProtocol.parseManufacturerData(mfgData)
            }
        }

        let isPassiveKeiser = (companyID == KeiserM3iProtocol.manufacturerCompanyID)

        Task { @MainActor in
            self.peripheralsById[peripheral.identifier] = peripheral
            let displayName = isPassiveKeiser && advName == "Unknown Device" ? "Keiser M3i" : advName
            self.registerDiscovered(
                peripheral: peripheral,
                name: displayName,
                advUUIDs: advServices,
                manufacturerCompanyID: companyID,
                rssi: rssiVal,
                isPassive: isPassiveKeiser
            )

            // If user selected this passive Keiser broadcast, stream live telemetry from advertisements
            if let keiser = keiserBroadcast, self.selectedKeiserID == peripheral.identifier {
                self.trainerPowerWatts = keiser.powerWatts
                self.trainerCadenceRPM = keiser.cadenceRPM
                if let hr = keiser.heartRateBPM {
                    self.trainerHeartRateBPM = hr
                }
                if let gear = keiser.gear {
                    self.rawVirtualGear = gear
                }
                self.trainerProtocol = .keiserBroadcast
                self.recomputeArbitratedTelemetry()
            }
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        Task { @MainActor in
            peripheral.delegate = self
            let owningSlots = self.slots(for: peripheral.identifier)
            for slot in owningSlots {
                self.setSlotState(.discoveringServices, for: slot)
            }
            peripheral.discoverServices(Self.discoveryServices)
        }
    }

    nonisolated func centralManager(
        _ central: CBCentralManager,
        didFailToConnect peripheral: CBPeripheral,
        error: Error?
    ) {
        let msg = error?.localizedDescription ?? "Connection failed"
        Task { @MainActor in
            for slot in self.slots(for: peripheral.identifier) {
                self.setSlotState(.failed(msg), for: slot)
            }
        }
    }

    nonisolated func centralManager(
        _ central: CBCentralManager,
        didDisconnectPeripheral peripheral: CBPeripheral,
        error: Error?
    ) {
        let id = peripheral.identifier
        Task { @MainActor in
            for slot in self.slots(for: id) {
                self.setSlotState(.disconnected, for: slot)
                if slot == .controllableTrainer {
                    self.hasFTMSControl = false
                    self.ftmsControlPointChar = nil
                    self.antFECTXChar = nil
                    self.wahooLegacyControlChar = nil
                    self.echelonWriteChar = nil
                    self.handshakeStarted = false
                    self.wahooUnlocked = false
                    self.activeControlProtocol = nil
                    self.activeRoadSurfacePattern = .off
                    self.controlTimeoutTask?.cancel()
                    self.isAwaitingControlResponse = false
                    self.commandQueue.removeAll()
                    self.trainerPowerWatts = nil
                    self.trainerCadenceRPM = nil
                    self.trainerSpeedKMH = nil
                    self.trainerHeartRateBPM = nil
                    self.trainerLeftRightBalance = nil
                    self.lastControlMessage = "Smart bike / trainer disconnected"
                } else if slot == .powerMeter {
                    self.cpsControlPointChar = nil
                    self.pmPowerWatts = nil
                    self.pmCadenceRPM = nil
                    self.pmLeftRightBalance = nil
                } else if slot == .speedSensor {
                    self.cscSpeedKMH = nil
                } else if slot == .cadenceSensor {
                    self.cscCadenceRPM = nil
                } else if slot == .heartRateMonitor {
                    self.rawHrmBPM = nil
                    self.rawHrmRMSSDms = nil
                    self.rawHrmContactDetected = nil
                } else if slot == .accessory {
                    self.headwindChar = nil
                    self.sterzoChallengeChar = nil
                    self.zwiftSyncTXChar = nil
                    self.rawCoreTempCelsius = nil
                    self.rawSteeringAngleDegrees = nil
                    self.rawSmo2Percent = nil
                    self.rawRadarThreatCount = 0
                    self.rawRadarNearestMeters = nil
                    self.rawDrivetrainGearLabel = nil
                    self.rawTirePressurePSI = nil
                }
            }
            self.recomputeArbitratedTelemetry()
        }
    }
}

// MARK: - CBPeripheralDelegate

extension BluetoothManager: CBPeripheralDelegate {
    nonisolated func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard let services = peripheral.services else { return }
        for service in services {
            switch service.uuid {
            case FTMSUUIDs.ftmsService:
                peripheral.discoverCharacteristics(
                    [
                        FTMSUUIDs.fitnessMachineFeature,
                        FTMSUUIDs.indoorBikeData,
                        FTMSUUIDs.trainingStatus,
                        FTMSUUIDs.supportedInclinationRange,
                        FTMSUUIDs.supportedResistanceRange,
                        FTMSUUIDs.supportedPowerRange,
                        FTMSUUIDs.controlPoint,
                        FTMSUUIDs.machineStatus,
                        WahooLegacyUUIDs.trainerControl
                    ],
                    for: service
                )
            case FTMSUUIDs.cpsService:
                peripheral.discoverCharacteristics(
                    [
                        FTMSUUIDs.cyclingPowerMeasurement,
                        FTMSUUIDs.cpsFeature,
                        FTMSUUIDs.sensorLocation,
                        FTMSUUIDs.cpsControlPoint,
                        WahooLegacyUUIDs.trainerControl
                    ],
                    for: service
                )
            case CSCUUIDs.service:
                peripheral.discoverCharacteristics(
                    [CSCUUIDs.measurement, CSCUUIDs.feature],
                    for: service
                )
            case HRMUUIDs.heartRateService:
                peripheral.discoverCharacteristics(
                    [HRMUUIDs.heartRateMeasurement, HRMUUIDs.bodySensorLocation],
                    for: service
                )
            case ANTFECUUIDs.service:
                peripheral.discoverCharacteristics(
                    [ANTFECUUIDs.fe2cRX, ANTFECUUIDs.fe2cTX],
                    for: service
                )
            case Concept2PM5UUIDs.service:
                peripheral.discoverCharacteristics(
                    [Concept2PM5UUIDs.generalStatus, Concept2PM5UUIDs.additionalStatus],
                    for: service
                )
            case WahooLegacyUUIDs.headwindService:
                peripheral.discoverCharacteristics(
                    [WahooLegacyUUIDs.headwindCharacteristic],
                    for: service
                )
            case SterzoUUIDs.service:
                peripheral.discoverCharacteristics(
                    [SterzoUUIDs.steeringAngle, SterzoUUIDs.controlPoint, SterzoUUIDs.challenge],
                    for: service
                )
            case ZwiftControllerUUIDs.service:
                peripheral.discoverCharacteristics(
                    [ZwiftControllerUUIDs.asyncChar, ZwiftControllerUUIDs.syncRX, ZwiftControllerUUIDs.syncTX],
                    for: service
                )
            case CoreTempUUIDs.healthThermometerService:
                peripheral.discoverCharacteristics(
                    [CoreTempUUIDs.temperatureMeasurement],
                    for: service
                )
            case EchelonUUIDs.service:
                peripheral.discoverCharacteristics(
                    [EchelonUUIDs.writeChar, EchelonUUIDs.notifyChar],
                    for: service
                )
            case ElectronicShiftingUUIDs.shimanoDi2Service:
                peripheral.discoverCharacteristics(
                    [ElectronicShiftingUUIDs.shimanoGearChar],
                    for: service
                )
            case ElectronicShiftingUUIDs.sramAXSService:
                peripheral.discoverCharacteristics(
                    [ElectronicShiftingUUIDs.sramAXSDataChar],
                    for: service
                )
            case CyclingRadarUUIDs.service:
                peripheral.discoverCharacteristics(
                    [CyclingRadarUUIDs.measurement],
                    for: service
                )
            case MuscleOxygenUUIDs.moxyService:
                peripheral.discoverCharacteristics(
                    [MuscleOxygenUUIDs.moxyDataChar],
                    for: service
                )
            case FTMSUUIDs.deviceInfoService:
                peripheral.discoverCharacteristics(
                    [
                        FTMSUUIDs.manufacturerName,
                        FTMSUUIDs.modelNumber,
                        FTMSUUIDs.serialNumber,
                        FTMSUUIDs.hardwareRevision,
                        FTMSUUIDs.firmwareRevision
                    ],
                    for: service
                )
            case FTMSUUIDs.batteryService:
                peripheral.discoverCharacteristics(
                    [FTMSUUIDs.batteryLevel],
                    for: service
                )
            default:
                break
            }
        }
    }

    nonisolated func peripheral(
        _ peripheral: CBPeripheral,
        didDiscoverCharacteristicsFor service: CBService,
        error: Error?
    ) {
        guard let chars = service.characteristics else { return }
        let peripheralID = peripheral.identifier
        Task { @MainActor in
            let owningSlots = self.slots(for: peripheralID)
            var foundTrainerControl = false

            for ch in chars {
                switch ch.uuid {
                // FTMS
                case FTMSUUIDs.indoorBikeData, FTMSUUIDs.machineStatus, FTMSUUIDs.trainingStatus:
                    peripheral.setNotifyValue(true, for: ch)
                case FTMSUUIDs.fitnessMachineFeature,
                     FTMSUUIDs.supportedInclinationRange,
                     FTMSUUIDs.supportedResistanceRange,
                     FTMSUUIDs.supportedPowerRange:
                    peripheral.readValue(for: ch)
                case FTMSUUIDs.controlPoint:
                    if owningSlots.contains(.controllableTrainer) {
                        self.ftmsControlPointChar = ch
                        foundTrainerControl = true
                    }
                    // Indications MUST be enabled before writing Request Control (0x00)
                    peripheral.setNotifyValue(true, for: ch)

                // CPS
                case FTMSUUIDs.cyclingPowerMeasurement:
                    peripheral.setNotifyValue(true, for: ch)
                case FTMSUUIDs.cpsControlPoint:
                    self.cpsControlPointChar = ch
                    if ch.properties.contains(.indicate) || ch.properties.contains(.notify) {
                        peripheral.setNotifyValue(true, for: ch)
                    }

                // CSC
                case CSCUUIDs.measurement:
                    peripheral.setNotifyValue(true, for: ch)

                // HRM
                case HRMUUIDs.heartRateMeasurement:
                    peripheral.setNotifyValue(true, for: ch)
                case HRMUUIDs.bodySensorLocation:
                    peripheral.readValue(for: ch)

                // ANT+ FE-C
                case ANTFECUUIDs.fe2cRX:
                    peripheral.setNotifyValue(true, for: ch)
                case ANTFECUUIDs.fe2cTX:
                    if owningSlots.contains(.controllableTrainer) {
                        self.antFECTXChar = ch
                        foundTrainerControl = true
                    }

                // Wahoo Legacy Trainer Control
                case WahooLegacyUUIDs.trainerControl:
                    if owningSlots.contains(.controllableTrainer) {
                        self.wahooLegacyControlChar = ch
                        foundTrainerControl = true
                    }
                    if ch.properties.contains(.notify) || ch.properties.contains(.indicate) {
                        peripheral.setNotifyValue(true, for: ch)
                    }

                // Concept2 PM5
                case Concept2PM5UUIDs.generalStatus, Concept2PM5UUIDs.additionalStatus:
                    peripheral.setNotifyValue(true, for: ch)

                // Wahoo Headwind
                case WahooLegacyUUIDs.headwindCharacteristic:
                    self.headwindChar = ch
                    if ch.properties.contains(.notify) {
                        peripheral.setNotifyValue(true, for: ch)
                    }
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }

                // Elite Sterzo Steering
                case SterzoUUIDs.steeringAngle:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }
                case SterzoUUIDs.challenge:
                    self.sterzoChallengeChar = ch
                    peripheral.setNotifyValue(true, for: ch)
                case SterzoUUIDs.controlPoint:
                    self.writeCharacteristic(SterzoProtocol.activationChallengeResponse(), to: ch, on: peripheral)

                // Zwift Controller (Play / Click / Ride)
                case ZwiftControllerUUIDs.asyncChar, ZwiftControllerUUIDs.syncRX:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }
                case ZwiftControllerUUIDs.syncTX:
                    self.zwiftSyncTXChar = ch
                    self.writeCharacteristic(ZwiftControllerProtocol.handshake(), to: ch, on: peripheral)

                // CORE Body Temp
                case CoreTempUUIDs.temperatureMeasurement:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }

                // Echelon Proprietary BLE
                case EchelonUUIDs.notifyChar:
                    peripheral.setNotifyValue(true, for: ch)
                case EchelonUUIDs.writeChar:
                    if owningSlots.contains(.controllableTrainer) {
                        self.echelonWriteChar = ch
                        foundTrainerControl = true
                        for pkt in EchelonProtocol.handshakePackets() {
                            self.writeCharacteristic(pkt, to: ch, on: peripheral)
                        }
                    }

                // Electronic Shifting (Shimano Di2 / SRAM eTap AXS) & TPMS (shared UUID)
                case ElectronicShiftingUUIDs.shimanoGearChar, ElectronicShiftingUUIDs.sramAXSDataChar:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }

                // Cycling Rearview Radar
                case CyclingRadarUUIDs.measurement:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }

                // Muscle Oxygen (Moxy SmO2)
                case MuscleOxygenUUIDs.moxyDataChar:
                    peripheral.setNotifyValue(true, for: ch)
                    if owningSlots.contains(.accessory) {
                        self.setSlotState(.ready, for: .accessory)
                    }

                // Device Information Service (0x180A)
                case FTMSUUIDs.manufacturerName,
                     FTMSUUIDs.modelNumber,
                     FTMSUUIDs.serialNumber,
                     FTMSUUIDs.hardwareRevision,
                     FTMSUUIDs.firmwareRevision:
                    peripheral.readValue(for: ch)

                // Battery Service (0x180F)
                case FTMSUUIDs.batteryLevel:
                    peripheral.readValue(for: ch)
                    if ch.properties.contains(.notify) {
                        peripheral.setNotifyValue(true, for: ch)
                    }

                default:
                    break
                }
            }

            if foundTrainerControl {
                self.negotiateTrainerProtocol(for: peripheral)
            }

            // Mark non-control slots ready once characteristics are discovered
            for slot in owningSlots {
                switch slot {
                case .powerMeter, .speedSensor, .cadenceSensor, .heartRateMonitor:
                    if self.slotStates[slot] != .ready {
                        self.setSlotState(.ready, for: slot)
                    }
                case .bikeComputer:
                    self.setSlotState(.ready, for: slot)
                case .controllableTrainer:
                    if service.uuid == Concept2PM5UUIDs.service && self.ftmsControlPointChar == nil {
                        self.trainerProtocol = .concept2PM5
                        self.activeControlProtocol = .concept2PM5
                        self.setSlotState(.ready, for: .controllableTrainer)
                    }
                case .accessory:
                    break
                }
            }
        }
    }

    nonisolated func peripheral(
        _ peripheral: CBPeripheral,
        didUpdateNotificationStateFor characteristic: CBCharacteristic,
        error: Error?
    ) {
        let uuid = characteristic.uuid
        let isNotifying = characteristic.isNotifying
        let errorMsg = error?.localizedDescription
        let peripheralID = peripheral.identifier

        Task { @MainActor in
            let owningSlots = self.slots(for: peripheralID)
            if uuid == FTMSUUIDs.controlPoint && owningSlots.contains(.controllableTrainer) {
                if let errorMsg {
                    self.setSlotState(.failed(errorMsg), for: .controllableTrainer)
                    return
                }
                if isNotifying {
                    self.setSlotState(.ready, for: .controllableTrainer)
                    self.negotiateTrainerProtocol(for: peripheral)
                    self.runFTMSHandshake()
                }
            } else if uuid == FTMSUUIDs.indoorBikeData && errorMsg == nil && owningSlots.contains(.controllableTrainer) && self.ftmsControlPointChar == nil {
                self.setSlotState(.ready, for: .controllableTrainer)
            }
        }
    }

    nonisolated func peripheral(
        _ peripheral: CBPeripheral,
        didUpdateValueFor characteristic: CBCharacteristic,
        error: Error?
    ) {
        guard error == nil, let data = characteristic.value else { return }
        let uuid = characteristic.uuid
        let peripheralID = peripheral.identifier

        Task { @MainActor in
            let owningSlots = self.slots(for: peripheralID)
            switch uuid {
            // MARK: Device Information Service & Battery
            case FTMSUUIDs.manufacturerName:
                if let str = BLEStandardHelpers.parseUTF8String(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.brand = str }
                }
            case FTMSUUIDs.modelNumber:
                if let str = BLEStandardHelpers.parseUTF8String(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.model = str }
                }
            case FTMSUUIDs.serialNumber:
                if let str = BLEStandardHelpers.parseUTF8String(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.serialNumber = str }
                }
            case FTMSUUIDs.hardwareRevision:
                if let str = BLEStandardHelpers.parseUTF8String(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.hardwareVersion = str }
                }
            case FTMSUUIDs.firmwareRevision:
                if let str = BLEStandardHelpers.parseUTF8String(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.firmwareVersion = str }
                }
            case FTMSUUIDs.batteryLevel:
                if let pct = BLEStandardHelpers.parseBatteryLevel(data) {
                    self.updateDeviceInfo(for: peripheralID) { $0.batteryPercent = pct }
                }

            // MARK: FTMS Capabilities & Telemetry
            case FTMSUUIDs.fitnessMachineFeature:
                if let features = FTMSProtocol.parseFitnessMachineFeature(data) {
                    self.ftmsFeatures = features
                    self.updateDeviceInfo(for: peripheralID) { info in
                        info.capabilities.supportsCadence = info.capabilities.supportsCadence || features.supportsCadence
                        info.capabilities.supportsPower = info.capabilities.supportsPower || features.supportsPowerMeasurement
                        info.capabilities.supportsERG = info.capabilities.supportsERG || features.supportsPowerTarget
                        info.capabilities.supportsSIM = info.capabilities.supportsSIM || features.supportsIndoorBikeSimulation
                        info.capabilities.supportsResistanceLevel = info.capabilities.supportsResistanceLevel || features.supportsResistanceTarget
                        info.capabilities.supportsCalibration = info.capabilities.supportsCalibration || features.supportsSpinDown
                    }
                }
            case FTMSUUIDs.supportedInclinationRange:
                if let inc = FTMSProtocol.parseSupportedInclinationRange(data),
                   inc.maxPercent > inc.minPercent {
                    self.ftmsInclinationRange = inc
                    self.updateDeviceInfo(for: peripheralID) { info in
                        info.capabilities.minGradePercent = inc.minPercent
                        info.capabilities.maxGradePercent = inc.maxPercent
                    }
                }
            case FTMSUUIDs.supportedResistanceRange:
                self.ftmsResistanceRange = FTMSProtocol.parseSupportedResistanceRange(data)
            case FTMSUUIDs.supportedPowerRange:
                if let pr = FTMSProtocol.parseSupportedPowerRange(data) {
                    self.ftmsPowerRange = pr
                    self.updateDeviceInfo(for: peripheralID) { info in
                        info.capabilities.maxPowerWatts = max(info.capabilities.maxPowerWatts, pr.maxWatts)
                    }
                }
            case FTMSUUIDs.indoorBikeData:
                if owningSlots.contains(.controllableTrainer),
                   let parsed = FTMSProtocol.parseIndoorBikeData(data) {
                    self.hasReceivedIndoorBikeData = true
                    self.trainerProtocol = .ftms
                    if let p = parsed.instantaneousPowerWatts { self.trainerPowerWatts = p }
                    if let c = parsed.instantaneousCadenceRPM { self.trainerCadenceRPM = c }
                    if let s = parsed.instantaneousSpeedKMH { self.trainerSpeedKMH = s }
                    if let hr = parsed.heartRateBPM { self.trainerHeartRateBPM = hr }
                    self.recomputeArbitratedTelemetry()
                }
            case FTMSUUIDs.controlPoint:
                if let resp = FTMSProtocol.parseControlResponse(data) {
                    if resp.requestOpCode == 0x00 && resp.isSuccess {
                        self.hasFTMSControl = true
                        self.lastControlMessage = "FTMS control active"
                    } else if resp.requestOpCode == 0x07 && resp.isSuccess {
                        self.lastControlMessage = "Session running"
                    } else if resp.requestOpCode == 0x11 && !resp.isSuccess {
                        self.lastControlMessage = "SIM error: \(resp.resultDescription)"
                    } else if resp.requestOpCode == 0x05 && !resp.isSuccess {
                        self.lastControlMessage = "ERG error: \(resp.resultDescription)"
                    } else if resp.requestOpCode == 0x13 {
                        self.lastControlMessage = resp.isSuccess ? "Spin-down ready" : "Spin-down: \(resp.resultDescription)"
                    }
                }
                self.controlTimeoutTask?.cancel()
                self.isAwaitingControlResponse = false
                self.processNextControlCommand()
            case FTMSUUIDs.machineStatus:
                if let evt = FTMSProtocol.parseMachineStatus(data) {
                    switch evt {
                    case .spinDownStatus(let code):
                        self.lastControlMessage = "Spin-down status: 0x\(String(format: "%02X", code))"
                    case .stoppedOrPausedByUser:
                        self.lastControlMessage = "Paused by device"
                    case .startedOrResumedByUser:
                        self.lastControlMessage = "Started by device"
                    default:
                        break
                    }
                }

            // MARK: Cycling Power Service (CPS)
            case FTMSUUIDs.cyclingPowerMeasurement:
                if let cps = FTMSProtocol.parseCyclingPowerMeasurement(data) {
                    if owningSlots.contains(.powerMeter) {
                        self.pmPowerWatts = cps.instantaneousPowerWatts
                        if let bal = cps.pedalPowerBalancePercent {
                            // Standardize to left % if sensor reports right reference
                            self.pmLeftRightBalance = (cps.pedalPowerBalanceIsRightReference == true)
                                ? max(0.0, min(100.0, 100.0 - bal))
                                : max(0.0, min(100.0, bal))
                        }
                        if let revs = cps.cumulativeCrankRevolutions, let time = cps.lastCrankEventTime,
                           let rpm = self.computeCrankCadence(revs: revs, eventTime: time, lastRevs: &self.lastPMCrankRevs, lastTime: &self.lastPMCrankTime) {
                            self.pmCadenceRPM = rpm
                        }
                        self.recomputeArbitratedTelemetry()
                    } else if owningSlots.contains(.controllableTrainer) {
                        var didUpdate = false
                        // Always capture trainer L/R balance (e.g. Garmin Tacx NEO 2T capacitive balance)
                        // even when FTMS Indoor Bike Data or ANT+ FE-C is already streaming power.
                        if let bal = cps.pedalPowerBalancePercent {
                            self.trainerLeftRightBalance = (cps.pedalPowerBalanceIsRightReference == true)
                                ? max(0.0, min(100.0, 100.0 - bal))
                                : max(0.0, min(100.0, bal))
                            didUpdate = true
                        }
                        if let revs = cps.cumulativeCrankRevolutions, let time = cps.lastCrankEventTime,
                           let rpm = self.computeCrankCadence(revs: revs, eventTime: time, lastRevs: &self.lastTrainerCrankRevs, lastTime: &self.lastTrainerCrankTime),
                           self.trainerCadenceRPM == nil {
                            self.trainerCadenceRPM = rpm
                            didUpdate = true
                        }
                        if !self.hasReceivedIndoorBikeData && !self.hasReceivedAntFECData {
                            self.trainerPowerWatts = cps.instantaneousPowerWatts
                            self.trainerProtocol = self.trainerProtocol ?? .cps
                            didUpdate = true
                        }
                        if didUpdate {
                            self.recomputeArbitratedTelemetry()
                        }
                    }
                }
            case FTMSUUIDs.cpsControlPoint:
                if let resp = FTMSProtocol.parseCPSControlResponse(data) {
                    self.lastControlMessage = resp.isSuccess
                        ? "Power meter calibration succeeded"
                        : "Calibration failed: \(resp.resultDescription)"
                }

            // MARK: Speed & Cadence (CSC)
            case CSCUUIDs.measurement:
                if let meas = CSCProtocol.parseMeasurement(data) {
                    let result = self.cscTracker.update(measurement: meas)
                    if owningSlots.contains(.speedSensor) || !owningSlots.contains(.cadenceSensor) {
                        if let s = result.speedKMH { self.cscSpeedKMH = s }
                    }
                    if owningSlots.contains(.cadenceSensor) || !owningSlots.contains(.speedSensor) {
                        if let c = result.cadenceRPM { self.cscCadenceRPM = c }
                    }
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Heart Rate Monitor (HRM)
            case HRMUUIDs.heartRateMeasurement:
                if let detailed = HRMProtocol.parseDetailedMeasurement(data) {
                    if owningSlots.contains(.heartRateMonitor) {
                        self.rawHrmBPM = detailed.bpm
                        if detailed.sensorContactSupported {
                            self.rawHrmContactDetected = detailed.sensorContactDetected
                        }
                        if !detailed.rrIntervalsMS.isEmpty {
                            self.rrIntervalBuffer.append(contentsOf: detailed.rrIntervalsMS)
                            if self.rrIntervalBuffer.count > 30 {
                                self.rrIntervalBuffer.removeFirst(self.rrIntervalBuffer.count - 30)
                            }
                            if let rmssd = HRMProtocol.computeRMSSD(rrIntervalsMS: self.rrIntervalBuffer) {
                                self.rawHrmRMSSDms = rmssd
                            }
                        }
                    } else if owningSlots.contains(.controllableTrainer) {
                        self.trainerHeartRateBPM = detailed.bpm
                    }
                    self.recomputeArbitratedTelemetry()
                }
            case HRMUUIDs.bodySensorLocation:
                if let loc = HRMProtocol.parseBodySensorLocation(data) {
                    self.lastControlMessage = "HRM location: \(loc.displayName)"
                }

            // MARK: ANT+ FE-C
            case ANTFECUUIDs.fe2cRX:
                if owningSlots.contains(.controllableTrainer),
                   let frame = ANTFECProtocol.parseFrame(data) {
                    switch frame {
                    case .generalData(let gen):
                        self.hasReceivedAntFECData = true
                        if let spd = gen.speedKMH { self.trainerSpeedKMH = spd }
                        if let hr = gen.heartRateBPM { self.trainerHeartRateBPM = hr }
                        self.recomputeArbitratedTelemetry()
                    case .generalSettings:
                        // Safe no-op when FTMS is already handling grade/settings.
                        break
                    case .stationaryBikeData(let bike):
                        self.hasReceivedAntFECData = true
                        if let p = bike.instantaneousPowerWatts { self.trainerPowerWatts = p }
                        if let c = bike.instantaneousCadenceRPM { self.trainerCadenceRPM = c }
                        self.recomputeArbitratedTelemetry()
                    case .manufacturerInfo(let mfg):
                        let advUUIDs = self.advertisedUUIDsById[peripheralID] ?? []
                        let companyID = self.manufacturerCompanyIDById[peripheralID]
                        let tModel = "T\(mfg.modelNumber)"
                        let rawModel = "\(mfg.modelNumber)"
                        let matched = DeviceCatalog.match(
                            name: self.connectedDevices[.controllableTrainer]?.name,
                            advertisedServiceUUIDs: advUUIDs,
                            manufacturerCompanyID: companyID,
                            disManufacturer: nil,
                            disModel: tModel
                        ) ?? DeviceCatalog.match(
                            name: self.connectedDevices[.controllableTrainer]?.name,
                            advertisedServiceUUIDs: advUUIDs,
                            manufacturerCompanyID: companyID,
                            disManufacturer: nil,
                            disModel: rawModel
                        )
                        if var info = self.connectedDevices[.controllableTrainer] {
                            info.fitManufacturerID = mfg.manufacturerID
                            if let matched, matched.fitManufacturerID == mfg.manufacturerID {
                                info.brand = matched.brand
                                info.model = matched.modelName
                                info.category = matched.category
                                var caps = matched.capabilities
                                if let inc = self.ftmsInclinationRange, inc.maxPercent > inc.minPercent {
                                    caps.minGradePercent = inc.minPercent
                                    caps.maxGradePercent = inc.maxPercent
                                }
                                info.capabilities = caps
                            }
                            info.lastUpdated = Date()
                            self.connectedDevices[.controllableTrainer] = info
                            self.recomputeArbitratedTelemetry()
                        }
                    case .productInfo(let prod):
                        self.updateDeviceInfo(for: peripheralID) { info in
                            info.firmwareVersion = prod.swRevision
                            if let serial = prod.serialNumber {
                                info.serialNumber = String(serial)
                            }
                        }
                    case .commandStatus(let st):
                        if !st.isSuccess {
                            self.lastControlMessage = "ANT+ FE-C status: 0x\(String(format: "%02X", st.statusByte))"
                        }
                    default:
                        break
                    }
                }

            // MARK: Wahoo Legacy Response
            case WahooLegacyUUIDs.trainerControl:
                if let resp = WahooLegacyProtocol.parseResponse(data), !resp.isSuccess {
                    self.lastControlMessage = "Wahoo Legacy error on 0x\(String(format: "%02X", resp.opCode))"
                }

            // MARK: Concept2 PM5
            case Concept2PM5UUIDs.additionalStatus:
                if let status = Concept2PM5Protocol.parseAdditionalStatus(data),
                   owningSlots.contains(.controllableTrainer) {
                    self.trainerPowerWatts = status.powerWatts
                    self.trainerCadenceRPM = status.cadenceRPM
                    if status.paceSecondsPer500m > 0 {
                        self.trainerSpeedKMH = (500.0 / status.paceSecondsPer500m) * 3.6
                    }
                    if let hr = status.heartRateBPM {
                        self.trainerHeartRateBPM = hr
                    }
                    self.trainerProtocol = .concept2PM5
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Wahoo Headwind
            case WahooLegacyUUIDs.headwindCharacteristic:
                if let hw = WahooHeadwindProtocol.parseState(data) {
                    self.fanSpeedPercent = hw.speedPercent
                }

            // MARK: Elite Sterzo Steering
            case SterzoUUIDs.steeringAngle:
                if let angle = SterzoProtocol.parseSteeringAngle(data) {
                    self.rawSteeringAngleDegrees = angle
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Zwift Controller
            case ZwiftControllerUUIDs.asyncChar, ZwiftControllerUUIDs.syncRX:
                let event = ZwiftControllerProtocol.parseEvent(data)
                switch event {
                case .shiftUp:
                    self.rawVirtualGear = min(24, (self.rawVirtualGear ?? 12) + 1)
                    self.recomputeArbitratedTelemetry()
                case .shiftDown:
                    self.rawVirtualGear = max(1, (self.rawVirtualGear ?? 12) - 1)
                    self.recomputeArbitratedTelemetry()
                case .steerLeft:
                    self.rawSteeringAngleDegrees = -15.0
                    self.recomputeArbitratedTelemetry()
                case .steerRight:
                    self.rawSteeringAngleDegrees = 15.0
                    self.recomputeArbitratedTelemetry()
                case .buttonPress, .unknown:
                    break
                }

            // MARK: CORE Body Temperature
            case CoreTempUUIDs.temperatureMeasurement:
                if let temp = CoreTempProtocol.parseTemperatureCelsius(data) {
                    self.rawCoreTempCelsius = temp
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Echelon Proprietary BLE
            case EchelonUUIDs.notifyChar:
                if owningSlots.contains(.controllableTrainer),
                   let tel = EchelonProtocol.parseSensorPacket(data) {
                    let bytes = [UInt8](data)
                    if bytes.count >= 2 && bytes[1] == 0xD1 {
                        self.trainerPowerWatts = tel.estimatedPowerWatts
                        self.trainerCadenceRPM = tel.cadenceRPM
                        self.trainerProtocol = .echelonBLE
                        self.recomputeArbitratedTelemetry()
                    }
                }

            // MARK: Electronic Shifting (Shimano Di2 / SRAM eTap AXS) & TPMS
            case ElectronicShiftingUUIDs.shimanoGearChar:
                if let gear = ElectronicShiftingProtocol.parseShimanoDi2(data) {
                    self.rawDrivetrainGearLabel = gear.gearLabel
                    if let batt = gear.batteryPercent {
                        self.updateDeviceInfo(for: peripheralID) { $0.batteryPercent = batt }
                    }
                    self.recomputeArbitratedTelemetry()
                }
            case ElectronicShiftingUUIDs.sramAXSDataChar:
                let prefersTPMS = self.connectedDevices[.accessory]?.capabilities.supportsTirePressure == true
                    && self.connectedDevices[.accessory]?.capabilities.supportsElectronicShifting != true
                if prefersTPMS, let tp = TirePressureProtocol.parsePacket(data) {
                    self.rawTirePressurePSI = tp.psi
                    self.recomputeArbitratedTelemetry()
                } else if let gear = ElectronicShiftingProtocol.parseSRAMAXS(data) {
                    self.rawDrivetrainGearLabel = gear.gearLabel
                    if let batt = gear.batteryPercent {
                        self.updateDeviceInfo(for: peripheralID) { $0.batteryPercent = batt }
                    }
                    self.recomputeArbitratedTelemetry()
                } else if let tp = TirePressureProtocol.parsePacket(data) {
                    self.rawTirePressurePSI = tp.psi
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Cycling Rearview Radar
            case CyclingRadarUUIDs.measurement:
                if let frame = CyclingRadarProtocol.parsePacket(data) {
                    self.rawRadarThreatCount = frame.targets.count
                    self.rawRadarNearestMeters = frame.nearestMeters
                    self.recomputeArbitratedTelemetry()
                }

            // MARK: Muscle Oxygen (Moxy SmO2)
            case MuscleOxygenUUIDs.moxyDataChar:
                if let meas = MuscleOxygenProtocol.parseMoxyPacket(data) {
                    self.rawSmo2Percent = meas.smo2Percent
                    self.recomputeArbitratedTelemetry()
                }

            default:
                break
            }
        }
    }
}
