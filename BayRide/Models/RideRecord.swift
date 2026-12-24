import Foundation

struct RideRecord: Identifiable, Codable, Sendable, Equatable {
    let id: UUID
    let routeId: String
    let routeName: String
    let workoutName: String?
    let startDate: Date
    let endDate: Date
    let elapsedSeconds: Double
    let movingSeconds: Double
    let totalDistanceMeters: Double
    let totalElevationGainMeters: Double
    let totalElevationLossMeters: Double
    let averagePowerWatts: Int
    let maxPowerWatts: Int
    let normalizedPowerWatts: Int
    let averageCadenceRPM: Double
    let maxCadenceRPM: Double
    let averageHeartRateBPM: Int?
    let maxHeartRateBPM: Int?
    let averageSpeedMPS: Double
    let maxSpeedMPS: Double
    let totalCalories: Double
    let intensityFactor: Double
    let tss: Double
    let samples: [TelemetrySample]
    var savedToHealthKit: Bool
    var healthKitWorkoutUUID: UUID?
    var stravaActivityId: Int64?
    var fitFileName: String?
    let usedSimulator: Bool
    var primaryDeviceName: String?
    var primaryDeviceManufacturer: String?
    var primaryDeviceModel: String?
    var connectedDevices: [RecordedDeviceMetadata]?
    var completedSegments: [CompletedSegmentEffort]?
    var ghostSummary: GhostRaceSummary?

    init(
        id: UUID,
        routeId: String,
        routeName: String,
        workoutName: String?,
        startDate: Date,
        endDate: Date,
        elapsedSeconds: Double,
        movingSeconds: Double,
        totalDistanceMeters: Double,
        totalElevationGainMeters: Double,
        totalElevationLossMeters: Double,
        averagePowerWatts: Int,
        maxPowerWatts: Int,
        normalizedPowerWatts: Int,
        averageCadenceRPM: Double,
        maxCadenceRPM: Double,
        averageHeartRateBPM: Int?,
        maxHeartRateBPM: Int?,
        averageSpeedMPS: Double,
        maxSpeedMPS: Double,
        totalCalories: Double,
        intensityFactor: Double,
        tss: Double,
        samples: [TelemetrySample],
        savedToHealthKit: Bool,
        healthKitWorkoutUUID: UUID?,
        stravaActivityId: Int64?,
        fitFileName: String?,
        usedSimulator: Bool,
        primaryDeviceName: String? = nil,
        primaryDeviceManufacturer: String? = nil,
        primaryDeviceModel: String? = nil,
        connectedDevices: [RecordedDeviceMetadata]? = nil,
        completedSegments: [CompletedSegmentEffort]? = nil,
        ghostSummary: GhostRaceSummary? = nil
    ) {
        self.id = id
        self.routeId = routeId
        self.routeName = routeName
        self.workoutName = workoutName
        self.startDate = startDate
        self.endDate = endDate
        self.elapsedSeconds = elapsedSeconds
        self.movingSeconds = movingSeconds
        self.totalDistanceMeters = totalDistanceMeters
        self.totalElevationGainMeters = totalElevationGainMeters
        self.totalElevationLossMeters = totalElevationLossMeters
        self.averagePowerWatts = averagePowerWatts
        self.maxPowerWatts = maxPowerWatts
        self.normalizedPowerWatts = normalizedPowerWatts
        self.averageCadenceRPM = averageCadenceRPM
        self.maxCadenceRPM = maxCadenceRPM
        self.averageHeartRateBPM = averageHeartRateBPM
        self.maxHeartRateBPM = maxHeartRateBPM
        self.averageSpeedMPS = averageSpeedMPS
        self.maxSpeedMPS = maxSpeedMPS
        self.totalCalories = totalCalories
        self.intensityFactor = intensityFactor
        self.tss = tss
        self.samples = samples
        self.savedToHealthKit = savedToHealthKit
        self.healthKitWorkoutUUID = healthKitWorkoutUUID
        self.stravaActivityId = stravaActivityId
        self.fitFileName = fitFileName
        self.usedSimulator = usedSimulator
        self.primaryDeviceName = primaryDeviceName
        self.primaryDeviceManufacturer = primaryDeviceManufacturer
        self.primaryDeviceModel = primaryDeviceModel
        self.connectedDevices = connectedDevices
        self.completedSegments = completedSegments
        self.ghostSummary = ghostSummary
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        routeId = try container.decode(String.self, forKey: .routeId)
        routeName = try container.decode(String.self, forKey: .routeName)
        workoutName = try container.decodeIfPresent(String.self, forKey: .workoutName)
        startDate = try container.decode(Date.self, forKey: .startDate)
        endDate = try container.decode(Date.self, forKey: .endDate)
        elapsedSeconds = try container.decode(Double.self, forKey: .elapsedSeconds)
        movingSeconds = try container.decode(Double.self, forKey: .movingSeconds)
        totalDistanceMeters = try container.decode(Double.self, forKey: .totalDistanceMeters)
        totalElevationGainMeters = try container.decode(Double.self, forKey: .totalElevationGainMeters)
        totalElevationLossMeters = try container.decode(Double.self, forKey: .totalElevationLossMeters)
        averagePowerWatts = try container.decode(Int.self, forKey: .averagePowerWatts)
        maxPowerWatts = try container.decode(Int.self, forKey: .maxPowerWatts)
        normalizedPowerWatts = try container.decode(Int.self, forKey: .normalizedPowerWatts)
        averageCadenceRPM = try container.decode(Double.self, forKey: .averageCadenceRPM)
        maxCadenceRPM = try container.decode(Double.self, forKey: .maxCadenceRPM)
        averageHeartRateBPM = try container.decodeIfPresent(Int.self, forKey: .averageHeartRateBPM)
        maxHeartRateBPM = try container.decodeIfPresent(Int.self, forKey: .maxHeartRateBPM)
        averageSpeedMPS = try container.decode(Double.self, forKey: .averageSpeedMPS)
        maxSpeedMPS = try container.decode(Double.self, forKey: .maxSpeedMPS)
        totalCalories = try container.decode(Double.self, forKey: .totalCalories)
        intensityFactor = try container.decode(Double.self, forKey: .intensityFactor)
        tss = try container.decode(Double.self, forKey: .tss)
        samples = try container.decode([TelemetrySample].self, forKey: .samples)
        savedToHealthKit = try container.decode(Bool.self, forKey: .savedToHealthKit)
        healthKitWorkoutUUID = try container.decodeIfPresent(UUID.self, forKey: .healthKitWorkoutUUID)
        stravaActivityId = try container.decodeIfPresent(Int64.self, forKey: .stravaActivityId)
        fitFileName = try container.decodeIfPresent(String.self, forKey: .fitFileName)
        usedSimulator = try container.decode(Bool.self, forKey: .usedSimulator)
        primaryDeviceName = try container.decodeIfPresent(String.self, forKey: .primaryDeviceName)
        primaryDeviceManufacturer = try container.decodeIfPresent(String.self, forKey: .primaryDeviceManufacturer)
        primaryDeviceModel = try container.decodeIfPresent(String.self, forKey: .primaryDeviceModel)
        connectedDevices = try container.decodeIfPresent([RecordedDeviceMetadata].self, forKey: .connectedDevices)
        completedSegments = try container.decodeIfPresent([CompletedSegmentEffort].self, forKey: .completedSegments)
        ghostSummary = try container.decodeIfPresent(GhostRaceSummary.self, forKey: .ghostSummary)
    }

    var deviceDisplayLabel: String {
        if let name = primaryDeviceName, !name.isEmpty { return name }
        return usedSimulator ? "Virtual Simulator" : "Smart Bike / Trainer"
    }

    var formattedDuration: String {
        let total = Int(max(0, elapsedSeconds))
        let h = total / 3600
        let m = (total % 3600) / 60
        let s = total % 60
        if h > 0 {
            return String(format: "%d:%02d:%02d", h, m, s)
        }
        return String(format: "%02d:%02d", m, s)
    }

    static func formatDuration(_ seconds: Double) -> String {
        let total = Int(max(0, seconds))
        let h = total / 3600
        let m = (total % 3600) / 60
        let s = total % 60
        if h > 0 {
            return String(format: "%d:%02d:%02d", h, m, s)
        }
        return String(format: "%02d:%02d", m, s)
    }
}
