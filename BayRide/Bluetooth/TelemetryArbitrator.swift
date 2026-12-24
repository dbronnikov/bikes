import Foundation

struct TelemetrySourceInput: Sendable, Equatable {
    var trainerPowerWatts: Int?
    var trainerCadenceRPM: Double?
    var trainerSpeedKMH: Double?
    var trainerHeartRateBPM: Int?
    var trainerLeftRightBalance: Double?
    var trainerProtocol: DeviceProtocolKind?
    var trainerName: String?

    var powerMeterWatts: Int?
    var powerMeterCadenceRPM: Double?
    var powerMeterLeftRightBalance: Double?
    var powerMeterName: String?

    var cscSpeedKMH: Double?
    var cscCadenceRPM: Double?
    var cscSensorName: String?

    var hrmBPM: Int?
    var hrmRMSSDms: Double?
    var hrmContactDetected: Bool?
    var hrmName: String?

    var coreTempCelsius: Double?
    var steeringAngleDegrees: Double?
    var virtualGear: Int?
    var smo2Percent: Double?
    var radarThreatCount: Int
    var radarNearestMeters: Int?
    var drivetrainGearLabel: String?
    var tirePressurePSI: Double?

    var preferPowerMeterSource: Bool
    var classicTrainerCurveId: String

    init(
        trainerPowerWatts: Int? = nil,
        trainerCadenceRPM: Double? = nil,
        trainerSpeedKMH: Double? = nil,
        trainerHeartRateBPM: Int? = nil,
        trainerLeftRightBalance: Double? = nil,
        trainerProtocol: DeviceProtocolKind? = nil,
        trainerName: String? = nil,
        powerMeterWatts: Int? = nil,
        powerMeterCadenceRPM: Double? = nil,
        powerMeterLeftRightBalance: Double? = nil,
        powerMeterName: String? = nil,
        cscSpeedKMH: Double? = nil,
        cscCadenceRPM: Double? = nil,
        cscSensorName: String? = nil,
        hrmBPM: Int? = nil,
        hrmRMSSDms: Double? = nil,
        hrmContactDetected: Bool? = nil,
        hrmName: String? = nil,
        coreTempCelsius: Double? = nil,
        steeringAngleDegrees: Double? = nil,
        virtualGear: Int? = nil,
        smo2Percent: Double? = nil,
        radarThreatCount: Int = 0,
        radarNearestMeters: Int? = nil,
        drivetrainGearLabel: String? = nil,
        tirePressurePSI: Double? = nil,
        preferPowerMeterSource: Bool = true,
        classicTrainerCurveId: String = "generic_fluid"
    ) {
        self.trainerPowerWatts = trainerPowerWatts
        self.trainerCadenceRPM = trainerCadenceRPM
        self.trainerSpeedKMH = trainerSpeedKMH
        self.trainerHeartRateBPM = trainerHeartRateBPM
        self.trainerLeftRightBalance = trainerLeftRightBalance
        self.trainerProtocol = trainerProtocol
        self.trainerName = trainerName
        self.powerMeterWatts = powerMeterWatts
        self.powerMeterCadenceRPM = powerMeterCadenceRPM
        self.powerMeterLeftRightBalance = powerMeterLeftRightBalance
        self.powerMeterName = powerMeterName
        self.cscSpeedKMH = cscSpeedKMH
        self.cscCadenceRPM = cscCadenceRPM
        self.cscSensorName = cscSensorName
        self.hrmBPM = hrmBPM
        self.hrmRMSSDms = hrmRMSSDms
        self.hrmContactDetected = hrmContactDetected
        self.hrmName = hrmName
        self.coreTempCelsius = coreTempCelsius
        self.steeringAngleDegrees = steeringAngleDegrees
        self.virtualGear = virtualGear
        self.smo2Percent = smo2Percent
        self.radarThreatCount = radarThreatCount
        self.radarNearestMeters = radarNearestMeters
        self.drivetrainGearLabel = drivetrainGearLabel
        self.tirePressurePSI = tirePressurePSI
        self.preferPowerMeterSource = preferPowerMeterSource
        self.classicTrainerCurveId = classicTrainerCurveId
    }
}

struct ArbitratedTelemetry: Sendable, Equatable {
    var powerWatts: Int
    var cadenceRPM: Double
    var speedKMH: Double
    var heartRateBPM: Int?
    var leftRightBalancePercent: Double?
    var hrvRMSSDms: Double?
    var hrmContactDetected: Bool?
    var coreTempCelsius: Double?
    var steeringAngleDegrees: Double?
    var virtualGear: Int?
    var smo2Percent: Double?
    var radarThreatCount: Int
    var radarNearestMeters: Int?
    var drivetrainGearLabel: String?
    var tirePressurePSI: Double?
    var powerSourceLabel: String
    var activeProtocolKind: DeviceProtocolKind?
    var isUsingVirtualPower: Bool
}

enum TelemetryArbitrator {
    static let metadataOrder: [SensorSlot] = [
        .controllableTrainer,
        .powerMeter,
        .speedSensor,
        .cadenceSensor,
        .heartRateMonitor,
        .bikeComputer,
        .accessory
    ]

    static func arbitrate(_ input: TelemetrySourceInput) -> ArbitratedTelemetry {
        let powerWatts: Int
        let powerSourceLabel: String
        let activeProtocolKind: DeviceProtocolKind?
        let isUsingVirtualPower: Bool

        let pmCandidate: (Int, String, DeviceProtocolKind)? = input.powerMeterWatts.map {
            (max(0, $0), nonEmptyLabel(input.powerMeterName, fallback: "Power Meter"), .cps)
        }
        let trainerCandidate: (Int, String, DeviceProtocolKind?)? = input.trainerPowerWatts.map {
            (max(0, $0), nonEmptyLabel(input.trainerName, fallback: "Trainer"), input.trainerProtocol)
        }

        if input.preferPowerMeterSource {
            if let pm = pmCandidate {
                powerWatts = pm.0
                powerSourceLabel = pm.1
                activeProtocolKind = pm.2
                isUsingVirtualPower = false
            } else if let tr = trainerCandidate {
                powerWatts = tr.0
                powerSourceLabel = tr.1
                activeProtocolKind = tr.2
                isUsingVirtualPower = false
            } else if let speed = input.cscSpeedKMH {
                powerWatts = VirtualPowerLibrary.watts(forSpeedKMH: speed, curveId: input.classicTrainerCurveId)
                powerSourceLabel = "Virtual Power"
                activeProtocolKind = .csc
                isUsingVirtualPower = true
            } else {
                powerWatts = 0
                powerSourceLabel = "None"
                activeProtocolKind = input.trainerProtocol
                isUsingVirtualPower = false
            }
        } else {
            if let tr = trainerCandidate {
                powerWatts = tr.0
                powerSourceLabel = tr.1
                activeProtocolKind = tr.2
                isUsingVirtualPower = false
            } else if let pm = pmCandidate {
                powerWatts = pm.0
                powerSourceLabel = pm.1
                activeProtocolKind = pm.2
                isUsingVirtualPower = false
            } else if let speed = input.cscSpeedKMH {
                powerWatts = VirtualPowerLibrary.watts(forSpeedKMH: speed, curveId: input.classicTrainerCurveId)
                powerSourceLabel = "Virtual Power"
                activeProtocolKind = .csc
                isUsingVirtualPower = true
            } else {
                powerWatts = 0
                powerSourceLabel = "None"
                activeProtocolKind = input.trainerProtocol
                isUsingVirtualPower = false
            }
        }

        // Cadence priority: CSC > Power Meter > Trainer
        let cadenceRPM = max(
            0.0,
            input.cscCadenceRPM ?? input.powerMeterCadenceRPM ?? input.trainerCadenceRPM ?? 0.0
        )

        // Speed priority: CSC > Trainer
        let speedKMH = max(
            0.0,
            input.cscSpeedKMH ?? input.trainerSpeedKMH ?? 0.0
        )

        // Heart rate priority: dedicated HRM > Trainer embedded HR
        let heartRateBPM = input.hrmBPM ?? input.trainerHeartRateBPM

        return ArbitratedTelemetry(
            powerWatts: powerWatts,
            cadenceRPM: cadenceRPM,
            speedKMH: speedKMH,
            heartRateBPM: heartRateBPM,
            leftRightBalancePercent: input.powerMeterLeftRightBalance ?? input.trainerLeftRightBalance,
            hrvRMSSDms: input.hrmRMSSDms,
            hrmContactDetected: input.hrmContactDetected,
            coreTempCelsius: input.coreTempCelsius,
            steeringAngleDegrees: input.steeringAngleDegrees,
            virtualGear: input.virtualGear,
            smo2Percent: input.smo2Percent,
            radarThreatCount: input.radarThreatCount,
            radarNearestMeters: input.radarNearestMeters,
            drivetrainGearLabel: input.drivetrainGearLabel,
            tirePressurePSI: input.tirePressurePSI,
            powerSourceLabel: powerSourceLabel,
            activeProtocolKind: activeProtocolKind,
            isUsingVirtualPower: isUsingVirtualPower
        )
    }

    static func buildRecordedMetadata(
        from connected: [SensorSlot: ConnectedDeviceInfo]
    ) -> [RecordedDeviceMetadata] {
        var result: [RecordedDeviceMetadata] = []
        var seenIDs = Set<UUID>()

        for slot in metadataOrder {
            guard let info = connected[slot], !seenIDs.contains(info.id) else { continue }
            seenIDs.insert(info.id)
            result.append(
                RecordedDeviceMetadata(
                    id: info.id.uuidString,
                    name: info.name,
                    category: info.category,
                    protocolUsed: info.protocolUsed,
                    manufacturer: info.brand,
                    model: info.model,
                    firmwareVersion: info.firmwareVersion,
                    batteryPercent: info.batteryPercent,
                    fitManufacturerID: info.fitManufacturerID
                )
            )
        }
        return result
    }

    static func selectPrimaryDevice(
        from connected: [SensorSlot: ConnectedDeviceInfo],
        preferPowerMeter: Bool
    ) -> ConnectedDeviceInfo? {
        let priority: [SensorSlot] = preferPowerMeter
            ? [.powerMeter, .controllableTrainer, .speedSensor, .cadenceSensor, .heartRateMonitor, .bikeComputer, .accessory]
            : [.controllableTrainer, .powerMeter, .speedSensor, .cadenceSensor, .heartRateMonitor, .bikeComputer, .accessory]

        for slot in priority {
            if let info = connected[slot] {
                return info
            }
        }
        return nil
    }

    private static func nonEmptyLabel(_ raw: String?, fallback: String) -> String {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return fallback
        }
        return trimmed
    }
}
