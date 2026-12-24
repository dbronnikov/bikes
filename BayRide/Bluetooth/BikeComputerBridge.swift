import Foundation
import CoreBluetooth
import Combine

enum BikeComputerBridgeState: Equatable, Sendable {
    case idle
    case poweredOff
    case unauthorized
    case unsupported
    case advertising
    case streaming
    case error(String)

    var label: String {
        switch self {
        case .idle: return "Off"
        case .poweredOff: return "Bluetooth Off"
        case .unauthorized: return "Unauthorized"
        case .unsupported: return "Unsupported"
        case .advertising: return "Advertising"
        case .streaming: return "Streaming"
        case .error(let msg): return "Error: \(msg)"
        }
    }

    var isActive: Bool {
        switch self {
        case .advertising, .streaming:
            return true
        default:
            return false
        }
    }
}

/// Exposes standard BLE GATT peripheral services (Cycling Power 0x1818,
/// Cycling Speed & Cadence 0x1816, and optional Heart Rate 0x180D) so bike
/// computers such as Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura,
/// and Bryton Rider can pair directly with BayRide as a sensor source.
@MainActor
final class BikeComputerBridge: NSObject, ObservableObject {
    // Standard Bluetooth SIG GATT UUIDs
    private enum GATTUUIDs {
        static let cpsService = CBUUID(string: "1818")
        static let cyclingPowerMeasurement = CBUUID(string: "2A63")
        static let cpsFeature = CBUUID(string: "2A65")
        static let sensorLocation = CBUUID(string: "2A5D")

        static let cscService = CBUUID(string: "1816")
        static let cscMeasurement = CBUUID(string: "2A5B")
        static let cscFeature = CBUUID(string: "2A5C")

        static let hrService = CBUUID(string: "180D")
        static let hrMeasurement = CBUUID(string: "2A37")
        static let bodySensorLocation = CBUUID(string: "2A38")
    }

    @Published var isEnabled: Bool = false
    @Published var broadcastName: String = "BayRide Sensor Bridge"
    @Published var broadcastHeartRate: Bool = true

    @Published private(set) var state: BikeComputerBridgeState = .idle
    @Published private(set) var subscriberCount: Int = 0
    @Published private(set) var packetsSent: Int = 0
    @Published private(set) var statusMessage: String = "Bridge off"

    private var peripheralManager: CBPeripheralManager?
    private var cpsMeasurementChar: CBMutableCharacteristic?
    private var cscMeasurementChar: CBMutableCharacteristic?
    private var hrMeasurementChar: CBMutableCharacteristic?

    private var wantsBroadcast: Bool = false
    private var servicesConfigured: Bool = false
    private var configuredWithHR: Bool = false
    private var pendingServiceAdds: Int = 0
    private var serviceAddFailed: Bool = false
    private var subscribedCentralIDsByChar: [CBUUID: Set<UUID>] = [:]

    // Cumulative kinematic state for CSC and CPS revolution fields
    private var lastUpdateDate: Date?
    private var wheelRevAccumulator: Double = 0
    private var wheelTimeSinceEvent: Double = 0
    private var wheelRevsTotal: UInt32 = 0
    private var wheelEventTime1024: UInt16 = 0
    private var crankRevAccumulator: Double = 0
    private var crankTimeSinceEvent: Double = 0
    private var crankRevsTotal: UInt16 = 0
    private var crankEventTime1024: UInt16 = 0

    override init() {
        super.init()
    }

    // MARK: - Lifecycle

    func startBroadcasting() {
        wantsBroadcast = true
        isEnabled = true

        if peripheralManager == nil {
            peripheralManager = CBPeripheralManager(delegate: self, queue: .main)
            statusMessage = "Initializing Bluetooth peripheral…"
            return
        }

        guard let pm = peripheralManager else { return }
        handlePeripheralState(pm.state)
    }

    func stopBroadcasting() {
        wantsBroadcast = false
        isEnabled = false
        lastUpdateDate = nil
        wheelTimeSinceEvent = 0
        crankTimeSinceEvent = 0

        if let pm = peripheralManager {
            pm.stopAdvertising()
            pm.removeAllServices()
        }
        servicesConfigured = false
        pendingServiceAdds = 0
        serviceAddFailed = false
        cpsMeasurementChar = nil
        cscMeasurementChar = nil
        hrMeasurementChar = nil
        subscribedCentralIDsByChar.removeAll()
        subscriberCount = 0
        state = .idle
        statusMessage = "Bridge off"
    }

    // MARK: - Telemetry Streaming

    func updateTelemetry(
        powerWatts: Int,
        cadenceRPM: Double,
        speedMPS: Double,
        heartRateBPM: Int?,
        leftRightBalancePercent: Double? = nil,
        wheelCircumferenceMM: Int = 2105
    ) {
        guard wantsBroadcast, state.isActive, let pm = peripheralManager else { return }

        let now = Date()
        let dt: Double
        if let last = lastUpdateDate {
            dt = max(0, min(5.0, now.timeIntervalSince(last)))
        } else {
            dt = 0
        }
        lastUpdateDate = now

        let wheelCircumferenceMeters = max(0.5, Double(wheelCircumferenceMM) / 1000.0)
        if dt > 0 {
            if speedMPS > 0.05 {
                let revsDelta = (speedMPS * dt) / wheelCircumferenceMeters
                wheelRevAccumulator += revsDelta
                wheelTimeSinceEvent += dt
                let wholeWheel = UInt32(wheelRevAccumulator)
                if wholeWheel > 0 {
                    wheelRevAccumulator -= Double(wholeWheel)
                    wheelRevsTotal = wheelRevsTotal &+ wholeWheel
                    let eventDeltaTicks = UInt16(truncatingIfNeeded: Int((wheelTimeSinceEvent * 1024.0).rounded()))
                    wheelEventTime1024 = wheelEventTime1024 &+ eventDeltaTicks
                    wheelTimeSinceEvent = 0
                }
            } else {
                wheelTimeSinceEvent = 0
            }
            if cadenceRPM > 0.5 {
                let revsDelta = (cadenceRPM / 60.0) * dt
                crankRevAccumulator += revsDelta
                crankTimeSinceEvent += dt
                let wholeCrank = UInt16(min(Double(UInt16.max), crankRevAccumulator))
                if wholeCrank > 0 {
                    crankRevAccumulator -= Double(wholeCrank)
                    crankRevsTotal = crankRevsTotal &+ wholeCrank
                    let eventDeltaTicks = UInt16(truncatingIfNeeded: Int((crankTimeSinceEvent * 1024.0).rounded()))
                    crankEventTime1024 = crankEventTime1024 &+ eventDeltaTicks
                    crankTimeSinceEvent = 0
                }
            } else {
                crankTimeSinceEvent = 0
            }
        }

        var sentThisTick = 0

        if let cpsChar = cpsMeasurementChar, hasSubscribers(for: GATTUUIDs.cyclingPowerMeasurement) {
            let packet = Self.encodeCyclingPowerPacket(
                watts: powerWatts,
                leftRightBalancePercent: leftRightBalancePercent,
                crankRevolutions: crankRevsTotal,
                crankEventTime1024: crankEventTime1024
            )
            if pm.updateValue(packet, for: cpsChar, onSubscribedCentrals: nil) {
                sentThisTick += 1
            }
        }

        if let cscChar = cscMeasurementChar, hasSubscribers(for: GATTUUIDs.cscMeasurement) {
            let packet = Self.encodeCSCPacket(
                wheelRevolutions: wheelRevsTotal,
                wheelEventTime1024: wheelEventTime1024,
                crankRevolutions: crankRevsTotal,
                crankEventTime1024: crankEventTime1024
            )
            if pm.updateValue(packet, for: cscChar, onSubscribedCentrals: nil) {
                sentThisTick += 1
            }
        }

        if broadcastHeartRate,
           let hrChar = hrMeasurementChar,
           let bpm = heartRateBPM, bpm > 0,
           hasSubscribers(for: GATTUUIDs.hrMeasurement) {
            let packet = Self.encodeHeartRatePacket(bpm: bpm)
            if pm.updateValue(packet, for: hrChar, onSubscribedCentrals: nil) {
                sentThisTick += 1
            }
        }

        if sentThisTick > 0 {
            packetsSent += sentThisTick
        }
    }

    // MARK: - Pure-Swift GATT Packet Encoders

    /// Encodes a Bluetooth SIG Cycling Power Measurement (0x2A63) packet.
    /// - Bit 0 (0x0001): Pedal Power Balance present (uint8, 0.5% resolution)
    /// - Bit 5 (0x0020): Crank Revolution Data present (uint16 LE revs + uint16 LE 1/1024s time)
    nonisolated static func encodeCyclingPowerPacket(
        watts: Int,
        leftRightBalancePercent: Double? = nil,
        crankRevolutions: UInt16? = nil,
        crankEventTime1024: UInt16? = nil
    ) -> Data {
        var flags: UInt16 = 0
        if leftRightBalancePercent != nil {
            flags |= 0x0001
        }
        let includeCrank = (crankRevolutions != nil && crankEventTime1024 != nil)
        if includeCrank {
            flags |= 0x0020
        }

        var bytes: [UInt8] = []
        bytes.reserveCapacity(11)
        appendUInt16LE(flags, to: &bytes)

        let clampedPower = Int16(max(0, min(Int(Int16.max), watts)))
        appendUInt16LE(UInt16(bitPattern: clampedPower), to: &bytes)

        if let balance = leftRightBalancePercent {
            let raw = UInt8(max(0, min(200, Int((balance * 2.0).rounded()))))
            bytes.append(raw)
        }

        if let revs = crankRevolutions, let eventTime = crankEventTime1024 {
            appendUInt16LE(revs, to: &bytes)
            appendUInt16LE(eventTime, to: &bytes)
        }

        return Data(bytes)
    }

    /// Encodes a Bluetooth SIG Cycling Speed and Cadence Measurement (0x2A5B) packet.
    /// - Bit 0 (0x01): Wheel Revolution Data present (uint32 LE revs + uint16 LE 1/1024s time)
    /// - Bit 1 (0x02): Crank Revolution Data present (uint16 LE revs + uint16 LE 1/1024s time)
    nonisolated static func encodeCSCPacket(
        wheelRevolutions: UInt32?,
        wheelEventTime1024: UInt16?,
        crankRevolutions: UInt16?,
        crankEventTime1024: UInt16?
    ) -> Data {
        var flags: UInt8 = 0
        let includeWheel = (wheelRevolutions != nil && wheelEventTime1024 != nil)
        let includeCrank = (crankRevolutions != nil && crankEventTime1024 != nil)
        if includeWheel { flags |= 0x01 }
        if includeCrank { flags |= 0x02 }

        var bytes: [UInt8] = [flags]
        bytes.reserveCapacity(11)

        if let wRevs = wheelRevolutions, let wTime = wheelEventTime1024 {
            appendUInt32LE(wRevs, to: &bytes)
            appendUInt16LE(wTime, to: &bytes)
        }

        if let cRevs = crankRevolutions, let cTime = crankEventTime1024 {
            appendUInt16LE(cRevs, to: &bytes)
            appendUInt16LE(cTime, to: &bytes)
        }

        return Data(bytes)
    }

    /// Encodes a Bluetooth SIG Heart Rate Measurement (0x2A37) packet.
    /// Uses uint8 format for BPM <= 255, uint16 LE format otherwise.
    nonisolated static func encodeHeartRatePacket(bpm: Int) -> Data {
        let clamped = max(0, min(Int(UInt16.max), bpm))
        if clamped <= 255 {
            return Data([0x00, UInt8(clamped)])
        } else {
            var bytes: [UInt8] = [0x01]
            appendUInt16LE(UInt16(clamped), to: &bytes)
            return Data(bytes)
        }
    }

    // MARK: - GATT Service Setup

    private func handlePeripheralState(_ cbState: CBManagerState) {
        switch cbState {
        case .poweredOn:
            guard wantsBroadcast else {
                state = .idle
                statusMessage = "Bridge off"
                return
            }
            if !servicesConfigured || configuredWithHR != broadcastHeartRate {
                if pendingServiceAdds == 0 {
                    configureAndPublishServices()
                }
            } else if !serviceAddFailed && pendingServiceAdds == 0 {
                beginAdvertising()
            }
        case .poweredOff:
            state = .poweredOff
            statusMessage = "Turn on Bluetooth to broadcast sensors"
        case .unauthorized:
            state = .unauthorized
            statusMessage = "Bluetooth permission required for broadcasting"
        case .unsupported:
            state = .unsupported
            statusMessage = "BLE peripheral mode unsupported on this device"
        case .resetting:
            state = .idle
            statusMessage = "Bluetooth resetting…"
        case .unknown:
            state = .idle
            statusMessage = "Checking Bluetooth state…"
        @unknown default:
            state = .error("Unknown Bluetooth state")
            statusMessage = "Unknown Bluetooth state"
        }
    }

    private func configureAndPublishServices() {
        guard let pm = peripheralManager else { return }
        pm.stopAdvertising()
        pm.removeAllServices()
        subscribedCentralIDsByChar.removeAll()
        subscriberCount = 0

        // 1. Cycling Power Service (0x1818)
        let cpsMeas = CBMutableCharacteristic(
            type: GATTUUIDs.cyclingPowerMeasurement,
            properties: [.notify],
            value: nil,
            permissions: []
        )
        // Bit 0 = Pedal Power Balance Supported, Bit 3 = Crank Revolution Data Supported
        let cpsFeatureData = Data([0x09, 0x00, 0x00, 0x00])
        let cpsFeat = CBMutableCharacteristic(
            type: GATTUUIDs.cpsFeature,
            properties: [.read],
            value: cpsFeatureData,
            permissions: [.readable]
        )
        // Sensor Location = 13 (Rear Hub)
        let cpsLoc = CBMutableCharacteristic(
            type: GATTUUIDs.sensorLocation,
            properties: [.read],
            value: Data([0x0D]),
            permissions: [.readable]
        )
        let cpsService = CBMutableService(type: GATTUUIDs.cpsService, primary: true)
        cpsService.characteristics = [cpsMeas, cpsFeat, cpsLoc]
        cpsMeasurementChar = cpsMeas

        // 2. Cycling Speed & Cadence Service (0x1816)
        let cscMeas = CBMutableCharacteristic(
            type: GATTUUIDs.cscMeasurement,
            properties: [.notify],
            value: nil,
            permissions: []
        )
        // Bit 0 = Wheel Revolution Data, Bit 1 = Crank Revolution Data
        let cscFeat = CBMutableCharacteristic(
            type: GATTUUIDs.cscFeature,
            properties: [.read],
            value: Data([0x03, 0x00]),
            permissions: [.readable]
        )
        let cscService = CBMutableService(type: GATTUUIDs.cscService, primary: true)
        cscService.characteristics = [cscMeas, cscFeat]
        cscMeasurementChar = cscMeas

        servicesConfigured = false
        serviceAddFailed = false
        pendingServiceAdds = broadcastHeartRate ? 3 : 2

        pm.add(cpsService)
        pm.add(cscService)

        // 3. Optional Heart Rate Service (0x180D)
        if broadcastHeartRate {
            let hrMeas = CBMutableCharacteristic(
                type: GATTUUIDs.hrMeasurement,
                properties: [.notify],
                value: nil,
                permissions: []
            )
            // Body Sensor Location = 1 (Chest)
            let hrLoc = CBMutableCharacteristic(
                type: GATTUUIDs.bodySensorLocation,
                properties: [.read],
                value: Data([0x01]),
                permissions: [.readable]
            )
            let hrService = CBMutableService(type: GATTUUIDs.hrService, primary: true)
            hrService.characteristics = [hrMeas, hrLoc]
            hrMeasurementChar = hrMeas
            pm.add(hrService)
        } else {
            hrMeasurementChar = nil
        }

        configuredWithHR = broadcastHeartRate
        statusMessage = "Publishing BLE services…"
    }

    private func beginAdvertising() {
        guard wantsBroadcast, let pm = peripheralManager, pm.state == .poweredOn else { return }
        var serviceUUIDs: [CBUUID] = [GATTUUIDs.cpsService, GATTUUIDs.cscService]
        if broadcastHeartRate {
            serviceUUIDs.append(GATTUUIDs.hrService)
        }
        let cleanName = broadcastName.trimmingCharacters(in: .whitespacesAndNewlines)
        let advName = cleanName.isEmpty ? "BayRide Sensor Bridge" : cleanName
        pm.startAdvertising([
            CBAdvertisementDataLocalNameKey: advName,
            CBAdvertisementDataServiceUUIDsKey: serviceUUIDs
        ])
    }

    private func hasSubscribers(for uuid: CBUUID) -> Bool {
        !(subscribedCentralIDsByChar[uuid]?.isEmpty ?? true)
    }

    private func refreshSubscriberState() {
        var uniqueCentrals = Set<UUID>()
        for set in subscribedCentralIDsByChar.values {
            uniqueCentrals.formUnion(set)
        }
        subscriberCount = uniqueCentrals.count
        if wantsBroadcast {
            if subscriberCount > 0 {
                state = .streaming
                let noun = subscriberCount == 1 ? "computer" : "computers"
                statusMessage = "Streaming to \(subscriberCount) bike \(noun)"
            } else {
                state = .advertising
                statusMessage = "Advertising as \"\(broadcastName)\""
            }
        }
    }

    // MARK: - Little-Endian Helpers

    nonisolated private static func appendUInt16LE(_ value: UInt16, to bytes: inout [UInt8]) {
        bytes.append(UInt8(value & 0xFF))
        bytes.append(UInt8((value >> 8) & 0xFF))
    }

    nonisolated private static func appendUInt32LE(_ value: UInt32, to bytes: inout [UInt8]) {
        bytes.append(UInt8(value & 0xFF))
        bytes.append(UInt8((value >> 8) & 0xFF))
        bytes.append(UInt8((value >> 16) & 0xFF))
        bytes.append(UInt8((value >> 24) & 0xFF))
    }
}

// MARK: - CBPeripheralManagerDelegate

extension BikeComputerBridge: CBPeripheralManagerDelegate {
    nonisolated func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        let cbState = peripheral.state
        Task { @MainActor in
            self.handlePeripheralState(cbState)
        }
    }

    nonisolated func peripheralManager(
        _ peripheral: CBPeripheralManager,
        didAdd service: CBService,
        error: Error?
    ) {
        let errorMessage = error?.localizedDescription
        Task { @MainActor in
            if let errorMessage {
                self.serviceAddFailed = true
                self.servicesConfigured = false
                self.pendingServiceAdds = 0
                self.state = .error(errorMessage)
                self.statusMessage = "Failed to add BLE service: \(errorMessage)"
                return
            }
            if self.pendingServiceAdds > 0 {
                self.pendingServiceAdds -= 1
            }
            if !self.serviceAddFailed && self.pendingServiceAdds == 0 {
                self.servicesConfigured = true
                if self.wantsBroadcast {
                    self.beginAdvertising()
                }
            }
        }
    }

    nonisolated func peripheralManagerDidStartAdvertising(
        _ peripheral: CBPeripheralManager,
        error: Error?
    ) {
        let errorMessage = error?.localizedDescription
        Task { @MainActor in
            if let errorMessage {
                self.state = .error(errorMessage)
                self.statusMessage = "Advertising failed: \(errorMessage)"
            } else if self.wantsBroadcast {
                self.refreshSubscriberState()
            }
        }
    }

    nonisolated func peripheralManager(
        _ peripheral: CBPeripheralManager,
        central: CBCentral,
        didSubscribeTo characteristic: CBCharacteristic
    ) {
        let centralID = central.identifier
        let charUUID = characteristic.uuid
        Task { @MainActor in
            self.subscribedCentralIDsByChar[charUUID, default: []].insert(centralID)
            self.refreshSubscriberState()
        }
    }

    nonisolated func peripheralManager(
        _ peripheral: CBPeripheralManager,
        central: CBCentral,
        didUnsubscribeFrom characteristic: CBCharacteristic
    ) {
        let centralID = central.identifier
        let charUUID = characteristic.uuid
        Task { @MainActor in
            self.subscribedCentralIDsByChar[charUUID]?.remove(centralID)
            self.refreshSubscriberState()
        }
    }
}
