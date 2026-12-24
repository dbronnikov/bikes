import Foundation
#if canImport(HealthKit) && !os(macOS)
import HealthKit
import CoreLocation
#endif

enum HealthKitError: LocalizedError {
    case unavailable
    case saveFailed(String)

    var errorDescription: String? {
        switch self {
        case .unavailable:
            return "Apple Health is not available on this device."
        case .saveFailed(let msg):
            return msg
        }
    }
}

#if canImport(HealthKit) && !os(macOS)
@MainActor
final class HealthKitService: ObservableObject {
    @Published private(set) var isAvailable: Bool = false
    @Published private(set) var isAuthorized: Bool = false
    @Published private(set) var statusMessage: String = "Not connected"

    private let store = HKHealthStore()

    init() {
        isAvailable = HKHealthStore.isHealthDataAvailable()
        if !isAvailable {
            statusMessage = "Unavailable on this device"
        } else {
            refreshAuthorizationStatus()
        }
    }

    private var writeTypes: Set<HKSampleType> {
        var types: Set<HKSampleType> = [
            HKObjectType.workoutType(),
            HKSeriesType.workoutRoute()
        ]
        let ids: [HKQuantityTypeIdentifier] = [
            .cyclingPower,
            .cyclingCadence,
            .cyclingSpeed,
            .distanceCycling,
            .activeEnergyBurned,
            .heartRate,
            .cyclingFunctionalThresholdPower
        ]
        for id in ids {
            if let t = HKObjectType.quantityType(forIdentifier: id) {
                types.insert(t)
            }
        }
        return types
    }

    private var readTypes: Set<HKObjectType> {
        var types: Set<HKObjectType> = [
            HKObjectType.workoutType(),
            HKSeriesType.workoutRoute()
        ]
        let ids: [HKQuantityTypeIdentifier] = [
            .cyclingPower,
            .cyclingCadence,
            .cyclingSpeed,
            .distanceCycling,
            .activeEnergyBurned,
            .heartRate,
            .cyclingFunctionalThresholdPower
        ]
        for id in ids {
            if let t = HKObjectType.quantityType(forIdentifier: id) {
                types.insert(t)
            }
        }
        return types
    }

    func refreshAuthorizationStatus() {
        guard isAvailable else { return }
        let workoutStatus = store.authorizationStatus(for: HKObjectType.workoutType())
        isAuthorized = (workoutStatus == .sharingAuthorized)
        switch workoutStatus {
        case .sharingAuthorized:
            statusMessage = "Ready to save workouts"
        case .sharingDenied:
            statusMessage = "Permission denied in Health Settings"
        case .notDetermined:
            statusMessage = "Tap to enable Apple Health"
        @unknown default:
            statusMessage = "Unknown status"
        }
    }

    func requestAuthorization() async throws {
        guard isAvailable else { throw HealthKitError.unavailable }
        try await store.requestAuthorization(toShare: writeTypes, read: readTypes)
        refreshAuthorizationStatus()
    }

    func fetchLatestFTP() async -> Int? {
        guard isAvailable,
              let ftpType = HKQuantityType.quantityType(forIdentifier: .cyclingFunctionalThresholdPower) else {
            return nil
        }
        return await withCheckedContinuation { continuation in
            let sort = NSSortDescriptor(key: HKSampleSortIdentifierEndDate, ascending: false)
            let query = HKSampleQuery(
                sampleType: ftpType,
                predicate: nil,
                limit: 1,
                sortDescriptors: [sort]
            ) { _, samples, _ in
                guard let sample = samples?.first as? HKQuantitySample else {
                    continuation.resume(returning: nil)
                    return
                }
                let watts = Int(sample.quantity.doubleValue(for: .watt()).rounded())
                continuation.resume(returning: watts > 0 ? watts : nil)
            }
            self.store.execute(query)
        }
    }

    func saveRide(_ ride: RideRecord, includeRoute: Bool) async throws -> UUID {
        guard isAvailable else { throw HealthKitError.unavailable }
        if !isAuthorized {
            try await requestAuthorization()
        }

        let config = HKWorkoutConfiguration()
        config.activityType = .cycling
        config.locationType = .indoor

        let device = HKDevice(
            name: ride.primaryDeviceName ?? (ride.usedSimulator ? "BayRide Simulator" : "Smart Bike / Trainer"),
            manufacturer: ride.primaryDeviceManufacturer ?? (ride.usedSimulator ? "BayRide" : "Unknown"),
            model: ride.primaryDeviceModel ?? (ride.usedSimulator ? "Virtual Smart Bike" : "Indoor Cycling Sensor"),
            hardwareVersion: nil,
            firmwareVersion: nil,
            softwareVersion: "1.0",
            localIdentifier: nil,
            udiDeviceIdentifier: nil
        )

        let builder = HKWorkoutBuilder(healthStore: store, configuration: config, device: device)
        try await builder.beginCollection(at: ride.startDate)

        // Build 1 Hz HealthKit samples
        let samples = buildQuantitySamples(for: ride, device: device)
        let batchSize = 500
        for start in stride(from: 0, to: samples.count, by: batchSize) {
            let end = min(samples.count, start + batchSize)
            let chunk = Array(samples[start..<end])
            if !chunk.isEmpty {
                try await builder.addSamples(chunk)
            }
        }

        let metadata: [String: Any] = [
            HKMetadataKeyIndoorWorkout: true,
            HKMetadataKeyElevationAscended: HKQuantity(unit: .meter(), doubleValue: ride.totalElevationGainMeters),
            HKMetadataKeyElevationDescended: HKQuantity(unit: .meter(), doubleValue: ride.totalElevationLossMeters),
            HKMetadataKeyAverageSpeed: HKQuantity(unit: HKUnit.meter().unitDivided(by: .second()), doubleValue: ride.averageSpeedMPS),
            "BayRideRouteName": ride.routeName
        ]
        try await builder.addMetadata(metadata)

        let endDate = ride.endDate > ride.startDate ? ride.endDate : ride.startDate.addingTimeInterval(max(1, ride.elapsedSeconds))
        try await builder.endCollection(at: endDate)

        guard let workout = try await builder.finishWorkout() else {
            throw HealthKitError.saveFailed("HealthKit finished without returning a workout.")
        }

        // Attach virtual Bay Area GPS route if requested and samples exist
        if includeRoute && ride.samples.count >= 2 {
            let routeBuilder = HKWorkoutRouteBuilder(healthStore: store, device: device)
            let locations = ride.samples.map { s in
                CLLocation(
                    coordinate: CLLocationCoordinate2D(latitude: s.latitude, longitude: s.longitude),
                    altitude: s.elevationMeters,
                    horizontalAccuracy: 5.0,
                    verticalAccuracy: 5.0,
                    course: 0,
                    speed: s.speedMetersPerSecond,
                    timestamp: s.timestamp
                )
            }
            for start in stride(from: 0, to: locations.count, by: batchSize) {
                let end = min(locations.count, start + batchSize)
                try await routeBuilder.insertRouteData(Array(locations[start..<end]))
            }
            _ = try await withCheckedThrowingContinuation { (cont: CheckedContinuation<HKWorkoutRoute?, Error>) in
                routeBuilder.finishRoute(with: workout, metadata: ["BayRideRouteName": ride.routeName]) { route, error in
                    if let error {
                        cont.resume(throwing: error)
                    } else {
                        cont.resume(returning: route)
                    }
                }
            }
        }

        statusMessage = "Saved \"\(ride.routeName)\""
        return workout.uuid
    }

    private func buildQuantitySamples(for ride: RideRecord, device: HKDevice) -> [HKSample] {
        var samples: [HKSample] = []
        guard !ride.samples.isEmpty else { return samples }

        let powerType = HKQuantityType.quantityType(forIdentifier: .cyclingPower)
        let cadenceType = HKQuantityType.quantityType(forIdentifier: .cyclingCadence)
        let speedType = HKQuantityType.quantityType(forIdentifier: .cyclingSpeed)
        let distType = HKQuantityType.quantityType(forIdentifier: .distanceCycling)
        let energyType = HKQuantityType.quantityType(forIdentifier: .activeEnergyBurned)
        let hrType = HKQuantityType.quantityType(forIdentifier: .heartRate)

        let cadenceUnit = HKUnit.count().unitDivided(by: .minute())
        let speedUnit = HKUnit.meter().unitDivided(by: .second())
        let hrUnit = HKUnit.count().unitDivided(by: .minute())

        var prevDate = ride.startDate
        var prevDist = 0.0
        var prevCal = 0.0

        for s in ride.samples {
            let sampleEnd = s.timestamp > prevDate ? s.timestamp : prevDate.addingTimeInterval(0.1)
            let sampleStart = prevDate

            if let powerType {
                samples.append(HKQuantitySample(
                    type: powerType,
                    quantity: HKQuantity(unit: .watt(), doubleValue: Double(max(0, s.powerWatts))),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
            }
            if let cadenceType {
                samples.append(HKQuantitySample(
                    type: cadenceType,
                    quantity: HKQuantity(unit: cadenceUnit, doubleValue: max(0, s.cadenceRPM)),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
            }
            if let speedType {
                samples.append(HKQuantitySample(
                    type: speedType,
                    quantity: HKQuantity(unit: speedUnit, doubleValue: max(0, s.speedMetersPerSecond)),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
            }
            if let hrType, let hr = s.heartRateBPM, hr > 0 {
                samples.append(HKQuantitySample(
                    type: hrType,
                    quantity: HKQuantity(unit: hrUnit, doubleValue: Double(hr)),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
            }
            let dDist = s.distanceMeters - prevDist
            if let distType, dDist > 0.05 {
                samples.append(HKQuantitySample(
                    type: distType,
                    quantity: HKQuantity(unit: .meter(), doubleValue: dDist),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
                prevDist = s.distanceMeters
            }
            let dCal = s.caloriesAccumulated - prevCal
            if let energyType, dCal > 0.001 {
                samples.append(HKQuantitySample(
                    type: energyType,
                    quantity: HKQuantity(unit: .kilocalorie(), doubleValue: dCal),
                    start: sampleStart,
                    end: sampleEnd,
                    device: device,
                    metadata: nil
                ))
                prevCal = s.caloriesAccumulated
            }
            prevDate = sampleEnd
        }

        return samples
    }
}
#else
@MainActor
final class HealthKitService: ObservableObject {
    @Published private(set) var isAvailable: Bool = false
    @Published private(set) var isAuthorized: Bool = false
    @Published private(set) var statusMessage: String = "Not available on macOS — use Strava or .FIT export"

    init() {}

    func refreshAuthorizationStatus() {}

    func requestAuthorization() async throws {
        throw HealthKitError.unavailable
    }

    func fetchLatestFTP() async -> Int? {
        nil
    }

    func saveRide(_ ride: RideRecord, includeRoute: Bool) async throws -> UUID {
        throw HealthKitError.unavailable
    }
}
#endif
