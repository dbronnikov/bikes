import Foundation

struct TelemetrySample: Codable, Sendable, Identifiable, Equatable {
    let id: UUID
    let timestamp: Date
    let elapsedSeconds: Double
    let latitude: Double
    let longitude: Double
    let elevationMeters: Double
    let distanceMeters: Double
    let speedMetersPerSecond: Double
    let powerWatts: Int
    let cadenceRPM: Double
    let heartRateBPM: Int?
    let gradePercent: Double
    let commandedTiltPercent: Double
    let caloriesAccumulated: Double
    let ergTargetWatts: Int?
    let leftRightBalancePercent: Double?
    let coreTempCelsius: Double?
    let virtualGear: Int?

    init(
        id: UUID = UUID(),
        timestamp: Date,
        elapsedSeconds: Double,
        latitude: Double,
        longitude: Double,
        elevationMeters: Double,
        distanceMeters: Double,
        speedMetersPerSecond: Double,
        powerWatts: Int,
        cadenceRPM: Double,
        heartRateBPM: Int?,
        gradePercent: Double,
        commandedTiltPercent: Double,
        caloriesAccumulated: Double,
        ergTargetWatts: Int? = nil,
        leftRightBalancePercent: Double? = nil,
        coreTempCelsius: Double? = nil,
        virtualGear: Int? = nil
    ) {
        self.id = id
        self.timestamp = timestamp
        self.elapsedSeconds = elapsedSeconds
        self.latitude = latitude
        self.longitude = longitude
        self.elevationMeters = elevationMeters
        self.distanceMeters = distanceMeters
        self.speedMetersPerSecond = speedMetersPerSecond
        self.powerWatts = powerWatts
        self.cadenceRPM = cadenceRPM
        self.heartRateBPM = heartRateBPM
        self.gradePercent = gradePercent
        self.commandedTiltPercent = commandedTiltPercent
        self.caloriesAccumulated = caloriesAccumulated
        self.ergTargetWatts = ergTargetWatts
        self.leftRightBalancePercent = leftRightBalancePercent
        self.coreTempCelsius = coreTempCelsius
        self.virtualGear = virtualGear
    }
}
