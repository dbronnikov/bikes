import Foundation
import Combine

enum RideControlMode: String, CaseIterable, Identifiable, Sendable {
    case sim = "SIM"
    case erg = "ERG"

    var id: String { rawValue }
}

enum RideLifecycleState: Equatable {
    case idle
    case riding
    case paused
    case finished(RideRecord)
}

@MainActor
final class RideSessionController: ObservableObject {
    @Published private(set) var lifecycle: RideLifecycleState = .idle
    @Published private(set) var activeRoute: TrailRoute?
    @Published private(set) var activeWorkout: StructuredWorkout?
    @Published private(set) var currentPosition: RoutePosition?
    @Published private(set) var completedCoordinates: [RoutePoint] = []
    @Published private(set) var elevationProfile: [ElevationBin] = []

    // Live riding mode
    @Published var controlMode: RideControlMode = .sim
    @Published var manualERGTargetWatts: Int = 200
    @Published private(set) var activeERGTargetWatts: Int?
    @Published private(set) var workoutProgress: WorkoutProgress?
    @Published private(set) var workoutBiasPercent: Double = 1.0

    // Live telemetry
    @Published private(set) var displayedPowerWatts: Int = 0
    @Published private(set) var rawPowerWatts: Int = 0
    @Published private(set) var cadenceRPM: Double = 0
    @Published private(set) var heartRateBPM: Int?
    @Published private(set) var speedMPS: Double = 0
    @Published private(set) var distanceMeters: Double = 0
    @Published private(set) var elevationGainMeters: Double = 0
    @Published private(set) var elevationLossMeters: Double = 0
    @Published private(set) var currentGradePercent: Double = 0
    @Published private(set) var commandedTiltPercent: Double = 0
    @Published private(set) var elapsedSeconds: Double = 0
    @Published private(set) var movingSeconds: Double = 0
    @Published private(set) var totalCalories: Double = 0
    @Published private(set) var routeCompletedBannerShown: Bool = false
    @Published private(set) var usedSimulator: Bool = false
    @Published private(set) var leftRightBalancePercent: Double?
    @Published private(set) var coreTempCelsius: Double?
    @Published private(set) var virtualGear: Int?
    @Published private(set) var activePowerSourceLabel: String = "None"
    @Published private(set) var activeProtocolBadge: String = "SIM"
    @Published private(set) var activeSupportsTilt: Bool = true
    @Published private(set) var activeSupportsRoadFeel: Bool = false
    @Published private(set) var activeRoadSurfacePattern: TacxRoadSurfacePattern = .off
    @Published private(set) var smo2Percent: Double?
    @Published private(set) var drivetrainGearLabel: String?

    // Ghost & live segment state
    @Published private(set) var activeGhost: GhostTrack?
    @Published private(set) var activeGhostState: GhostLiveState?
    @Published private(set) var routeSegments: [RouteSegment] = []
    @Published private(set) var segmentLivePhase: SegmentLivePhase = .idle
    @Published private(set) var completedSegments: [CompletedSegmentEffort] = []

    private let bluetooth: BluetoothManager
    private let simulator: BikeSimulator
    private let bikeComputerBridge: BikeComputerBridge?
    private let segmentTracker = SegmentTracker()
    private var profile: RiderProfile = RiderProfile()
    private var workoutEngine: WorkoutEngine?

    private var physicsTimer: Timer?
    private var startDate: Date = Date()
    private var lastTickDate: Date = Date()
    private var lastSampleElapsed: Double = -1.0
    private var lastFTMSSendDate: Date = .distantPast
    private var lastSentGrade: Double = 999
    private var lastSentCrr: Double = -1
    private var lastSentERG: Int = -1
    private var lastSentRoadSurface: TacxRoadSurfacePattern?
    private var lastElevationMeters: Double = 0
    private var recentPower3s: [(Double, Int)] = []
    private var recordedSamples: [TelemetrySample] = []
    private var power1HzSeries: [Int] = []
    private var isLooping: Bool = false
    private var lastCompletedPointIndex: Int = -1
    private var lastCompletedDistanceMeters: Double = -1.0

    init(
        bluetooth: BluetoothManager,
        simulator: BikeSimulator,
        bikeComputerBridge: BikeComputerBridge? = nil
    ) {
        self.bluetooth = bluetooth
        self.simulator = simulator
        self.bikeComputerBridge = bikeComputerBridge
    }

    var isActiveRidePresented: Bool {
        if case .idle = lifecycle { return false }
        return true
    }

    var isPaused: Bool {
        lifecycle == .paused
    }

    func updateProfile(_ newProfile: RiderProfile) {
        profile = newProfile
        bluetooth.wheelCircumferenceMM = newProfile.wheelCircumferenceMM
        bluetooth.classicTrainerCurveId = newProfile.classicTrainerCurveId
        bluetooth.preferPowerMeterSource = newProfile.preferPowerMeterSource
        simulator.activePresetId = newProfile.simulatorPresetId
    }

    func startRide(
        route: TrailRoute,
        workout: StructuredWorkout?,
        profile: RiderProfile,
        useSimulator: Bool,
        ghost: GhostTrack? = nil,
        segments: [RouteSegment] = []
    ) {
        stopTimer()
        self.profile = profile
        self.activeRoute = route
        self.activeWorkout = workout
        self.usedSimulator = useSimulator
        self.isLooping = false
        self.routeCompletedBannerShown = false
        self.activeGhost = ghost
        self.routeSegments = segments.sorted { $0.startDistanceMeters < $1.startDistanceMeters }
        self.completedSegments = []
        self.segmentLivePhase = .idle
        self.segmentTracker.configure(
            segments: self.routeSegments,
            activeGhost: ghost,
            profile: profile,
            route: route
        )
        if let ghost {
            self.activeGhostState = GhostEngine.evaluate(
                ghost: ghost,
                on: route,
                riderDistanceMeters: 0,
                riderElapsedSeconds: 0
            )
        } else {
            self.activeGhostState = nil
        }

        if let workout {
            let engine = WorkoutEngine(workout: workout)
            self.workoutEngine = engine
            self.controlMode = .erg
            self.workoutBiasPercent = engine.biasPercent
            self.workoutProgress = engine.progress(ftp: profile.ftpWatts)
            self.manualERGTargetWatts = workoutProgress?.targetWatts ?? Int(Double(profile.ftpWatts) * 0.65)
        } else {
            self.workoutEngine = nil
            self.controlMode = .sim
            self.workoutProgress = nil
            self.manualERGTargetWatts = Int((Double(profile.ftpWatts) * 0.75).rounded())
        }

        elevationProfile = RouteEngine.resampleElevationProfile(for: route, bins: 100)
        distanceMeters = 0
        elevationGainMeters = 0
        elevationLossMeters = 0
        speedMPS = 0
        elapsedSeconds = 0
        movingSeconds = 0
        totalCalories = 0
        rawPowerWatts = 0
        displayedPowerWatts = 0
        cadenceRPM = 0
        heartRateBPM = nil
        recentPower3s.removeAll()
        recordedSamples.removeAll()
        power1HzSeries.removeAll()
        completedCoordinates = route.points.first.map { [$0] } ?? []
        lastCompletedPointIndex = route.points.isEmpty ? -1 : 0
        lastCompletedDistanceMeters = 0.0

        let startPos = RouteEngine.position(on: route, atDistance: 0)
        currentPosition = startPos
        currentGradePercent = startPos.gradePercent
        lastElevationMeters = startPos.elevationMeters
        lastSentGrade = 999
        lastSentCrr = -1
        lastSentERG = -1
        lastFTMSSendDate = .distantPast
        lastSampleElapsed = -1.0

        if useSimulator {
            simulator.activePresetId = profile.simulatorPresetId
            simulator.resetForRide()
            activeSupportsTilt = simulator.activePreset.supportsTilt
            activeSupportsRoadFeel = simulator.activePreset.supportsRoadFeel
            activePowerSourceLabel = simulator.activePreset.name
            activeProtocolBadge = "SIM"
        } else {
            bluetooth.wheelCircumferenceMM = profile.wheelCircumferenceMM
            bluetooth.classicTrainerCurveId = profile.classicTrainerCurveId
            bluetooth.preferPowerMeterSource = profile.preferPowerMeterSource
            bluetooth.syncUserConfiguration(
                riderWeightKg: profile.riderWeightKg,
                bikeWeightKg: profile.bikeWeightKg,
                wheelCircumferenceMM: profile.wheelCircumferenceMM
            )
            bluetooth.sendStartOrResume()
            activeSupportsTilt = bluetooth.supportsPhysicalTilt
            activeSupportsRoadFeel = bluetooth.supportsRoadFeel
            activePowerSourceLabel = bluetooth.powerSourceLabel
            activeProtocolBadge = bluetooth.activeProtocolBadge
        }
        activeRoadSurfacePattern = .off
        lastSentRoadSurface = nil
        leftRightBalancePercent = nil
        coreTempCelsius = nil
        virtualGear = nil
        smo2Percent = nil
        drivetrainGearLabel = nil

        startDate = Date()
        lastTickDate = startDate
        lifecycle = .riding

        applyTrainerCommand(force: true)
        startTimer()
    }

    func togglePause() {
        switch lifecycle {
        case .riding:
            lifecycle = .paused
            stopTimer()
            if !usedSimulator {
                bluetooth.sendPause()
            }
        case .paused:
            lifecycle = .riding
            lastTickDate = Date()
            if !usedSimulator {
                bluetooth.sendStartOrResume()
            }
            startTimer()
        default:
            break
        }
    }

    func toggleControlMode() {
        if controlMode == .sim {
            controlMode = .erg
            if let wp = workoutProgress {
                manualERGTargetWatts = wp.targetWatts
            } else if rawPowerWatts >= 60 {
                manualERGTargetWatts = rawPowerWatts
            }
        } else {
            controlMode = .sim
        }
        applyTrainerCommand(force: true)
    }

    func adjustERG(deltaWatts: Int) {
        if let engine = workoutEngine, controlMode == .erg {
            engine.adjustBias(deltaPercent: deltaWatts > 0 ? 0.05 : -0.05)
            workoutBiasPercent = engine.biasPercent
            workoutProgress = engine.progress(ftp: profile.ftpWatts)
        } else {
            manualERGTargetWatts = max(40, min(1500, manualERGTargetWatts + deltaWatts))
        }
        applyTrainerCommand(force: true)
    }

    func skipWorkoutStep() {
        guard let engine = workoutEngine else { return }
        workoutProgress = engine.skipToNextStep(ftp: profile.ftpWatts)
        applyTrainerCommand(force: true)
    }

    func continueLooping() {
        isLooping = true
        routeCompletedBannerShown = false
    }

    func finishRide() {
        stopTimer()
        guard let route = activeRoute else {
            lifecycle = .idle
            return
        }
        let endDate = Date()
        let metrics = WorkoutEngine.metrics(
            powerSeries1Hz: power1HzSeries,
            durationSeconds: max(1, movingSeconds),
            ftp: profile.ftpWatts
        )
        let avgPower = power1HzSeries.isEmpty ? 0 : Int((Double(power1HzSeries.reduce(0, +)) / Double(power1HzSeries.count)).rounded())
        let maxPower = recordedSamples.map(\.powerWatts).max() ?? 0
        let avgCadence = recordedSamples.isEmpty ? 0 : recordedSamples.map(\.cadenceRPM).reduce(0, +) / Double(recordedSamples.count)
        let maxCadence = recordedSamples.map(\.cadenceRPM).max() ?? 0
        let hrValues = recordedSamples.compactMap(\.heartRateBPM)
        let avgHR = hrValues.isEmpty ? nil : Int((Double(hrValues.reduce(0, +)) / Double(hrValues.count)).rounded())
        let maxHR = hrValues.max()
        let avgSpeed = elapsedSeconds > 0 ? distanceMeters / elapsedSeconds : 0
        let maxSpeed = recordedSamples.map(\.speedMetersPerSecond).max() ?? 0

        let primaryName: String?
        let primaryManufacturer: String?
        let primaryModel: String?
        let metadata: [RecordedDeviceMetadata]?

        if usedSimulator {
            let preset = simulator.activePreset
            primaryName = preset.name
            primaryManufacturer = preset.manufacturer
            primaryModel = preset.model
            metadata = [
                RecordedDeviceMetadata(
                    id: "sim_\(preset.id)",
                    name: preset.name,
                    category: preset.category,
                    protocolUsed: preset.protocolKind,
                    manufacturer: preset.manufacturer,
                    model: preset.model,
                    firmwareVersion: "SIM",
                    batteryPercent: simulator.batteryPercent,
                    fitManufacturerID: DeviceCatalog.fitManufacturerID(forBrand: preset.manufacturer)
                )
            ]
        } else {
            let primary = bluetooth.primaryDeviceInfo
            primaryName = primary?.name
            primaryManufacturer = primary?.brand
            primaryModel = primary?.model
            let list = bluetooth.recordedDevicesMetadata
            metadata = list.isEmpty ? nil : list
        }

        let ghostSummary = activeGhost.map {
            GhostEngine.buildSummary(ghost: $0, riderElapsedSeconds: max(1, elapsedSeconds))
        }
        let recordedSegments = completedSegments.isEmpty ? nil : completedSegments

        let record = RideRecord(
            id: UUID(),
            routeId: route.id,
            routeName: route.name,
            workoutName: activeWorkout?.name,
            startDate: startDate,
            endDate: endDate,
            elapsedSeconds: max(1, elapsedSeconds),
            movingSeconds: max(1, movingSeconds),
            totalDistanceMeters: distanceMeters,
            totalElevationGainMeters: elevationGainMeters,
            totalElevationLossMeters: elevationLossMeters,
            averagePowerWatts: avgPower,
            maxPowerWatts: maxPower,
            normalizedPowerWatts: metrics.normalizedPowerWatts,
            averageCadenceRPM: avgCadence,
            maxCadenceRPM: maxCadence,
            averageHeartRateBPM: avgHR,
            maxHeartRateBPM: maxHR,
            averageSpeedMPS: avgSpeed,
            maxSpeedMPS: maxSpeed,
            totalCalories: totalCalories,
            intensityFactor: metrics.intensityFactor,
            tss: metrics.tss,
            samples: recordedSamples,
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: usedSimulator,
            primaryDeviceName: primaryName,
            primaryDeviceManufacturer: primaryManufacturer,
            primaryDeviceModel: primaryModel,
            connectedDevices: metadata,
            completedSegments: recordedSegments,
            ghostSummary: ghostSummary
        )

        if !usedSimulator {
            bluetooth.sendPause()
        }
        lifecycle = .finished(record)
    }

    func dismissRide() {
        stopTimer()
        lifecycle = .idle
        activeRoute = nil
        activeWorkout = nil
        workoutEngine = nil
        workoutProgress = nil
        activeERGTargetWatts = nil
        commandedTiltPercent = 0
        activeSupportsRoadFeel = false
        activeRoadSurfacePattern = .off
        lastSentRoadSurface = nil
        smo2Percent = nil
        drivetrainGearLabel = nil
        activeGhost = nil
        activeGhostState = nil
        routeSegments = []
        segmentLivePhase = .idle
        completedSegments = []
        segmentTracker.reset()
    }

    // MARK: - Demo / Screenshot Seeding Helpers

    func seedDemoProgress(
        fraction: Double,
        powerWatts: Int,
        cadenceRPM: Double,
        heartRateBPM: Int
    ) {
        guard let route = activeRoute else { return }
        let clampedFrac = max(0.05, min(0.95, fraction))
        let targetDist = route.totalDistanceMeters * clampedFrac
        distanceMeters = targetDist

        // Reconstruct road-locked completed path & elevation gain up to targetDist
        var gain = 0.0
        var loss = 0.0
        var prevE: Double?
        for pt in route.points where pt.distanceMeters <= targetDist {
            if let pe = prevE {
                let de = pt.elevationMeters - pe
                if de > 0 { gain += de } else { loss += abs(de) }
            }
            prevE = pt.elevationMeters
        }
        let pos = RouteEngine.position(on: route, atDistance: targetDist)
        completedCoordinates = buildCompletedTrack(on: route, upTo: pos)
        lastCompletedPointIndex = pos.pointIndex
        lastCompletedDistanceMeters = pos.distanceMeters
        currentPosition = pos
        currentGradePercent = pos.gradePercent
        elevationGainMeters = gain
        elevationLossMeters = loss

        // Physics-derived realistic speed & elapsed time
        let physSpeed = PhysicsEngine.steadyStateSpeed(
            powerWatts: Double(powerWatts),
            gradePercent: pos.gradePercent,
            elevationMeters: pos.elevationMeters,
            crr: route.surfaceType.crr,
            totalMassKg: profile.totalMassKg,
            cda: profile.cda
        )
        speedMPS = max(2.2, physSpeed)
        let avgApproxSpeed = max(3.5, speedMPS * 1.15)
        elapsedSeconds = targetDist / avgApproxSpeed
        movingSeconds = elapsedSeconds
        rawPowerWatts = powerWatts
        displayedPowerWatts = powerWatts
        self.cadenceRPM = cadenceRPM
        self.heartRateBPM = heartRateBPM
        totalCalories = (Double(powerWatts) * elapsedSeconds) / 1000.0

        let supportsTilt = usedSimulator ? simulator.activePreset.supportsTilt : bluetooth.supportsPhysicalTilt
        let minGrade = usedSimulator ? simulator.activePreset.minGradePercent : bluetooth.activeMinGradePercent
        let maxGrade = usedSimulator ? simulator.activePreset.maxGradePercent : bluetooth.activeMaxGradePercent
        let supportsRoadFeel = usedSimulator ? simulator.activePreset.supportsRoadFeel : bluetooth.supportsRoadFeel
        activeSupportsTilt = supportsTilt
        activeSupportsRoadFeel = supportsRoadFeel
        activeRoadSurfacePattern = (supportsRoadFeel && profile.roadFeelEnabled)
            ? TacxRoadSurfacePattern.from(surfaceType: route.surfaceType)
            : .off
        leftRightBalancePercent = simulator.activePreset.supportsLeftRightBalance ? 49.4 : nil
        activePowerSourceLabel = usedSimulator ? simulator.activePreset.name : bluetooth.powerSourceLabel
        activeProtocolBadge = usedSimulator ? simulator.activePreset.protocolKind.badgeLabel : bluetooth.activeProtocolBadge

        if let engine = workoutEngine {
            engine.advance(by: min(Double(engine.workout.totalDurationSeconds) * 0.45, elapsedSeconds))
            workoutProgress = engine.progress(ftp: profile.ftpWatts)
            activeERGTargetWatts = workoutProgress?.targetWatts
            commandedTiltPercent = 0.0
        } else {
            let scale = pos.gradePercent >= 0 ? profile.trainerDifficulty : profile.trainerDifficulty * profile.downhillGradeScale
            let clampedGrade = max(minGrade, min(maxGrade, pos.gradePercent * scale))
            commandedTiltPercent = supportsTilt ? clampedGrade : 0.0
        }

        if let ghost = activeGhost {
            activeGhostState = GhostEngine.evaluate(
                ghost: ghost,
                on: route,
                riderDistanceMeters: targetDist,
                riderElapsedSeconds: elapsedSeconds
            )
        }
    }

    func seedDemoGhost(_ mode: String) {
        guard let route = activeRoute else { return }
        let normalized = mode.lowercased()
        let baseElapsed = max(120, elapsedSeconds > 0 ? elapsedSeconds : 600)
        let frac = max(0.08, min(0.95, distanceMeters / max(1, route.totalDistanceMeters)))
        let ghost: GhostTrack
        switch normalized {
        case "kom":
            // Slightly faster than rider so demo shows a vivid behind delta (or close race)
            let estFull = (baseElapsed / frac) * 0.96
            ghost = GhostEngine.fromTargetTime(
                route: route,
                targetSeconds: estFull,
                profile: profile,
                name: "KOM Pacer"
            )
        case "wkg":
            ghost = GhostEngine.fromTargetWkg(
                route: route,
                wkg: 3.5,
                profile: profile,
                name: "3.5 W/kg Pacer"
            )
        default: // "pr"
            // Slightly slower than rider so demo shows rider ahead (+delta)
            let estFull = (baseElapsed / frac) * 1.05
            ghost = GhostEngine.fromTargetTime(
                route: route,
                targetSeconds: estFull,
                profile: profile,
                name: "My Strava PR"
            )
        }
        activeGhost = ghost
        activeGhostState = GhostEngine.evaluate(
            ghost: ghost,
            on: route,
            riderDistanceMeters: distanceMeters,
            riderElapsedSeconds: elapsedSeconds
        )
    }

    func seedDemoSegment(_ mode: String) {
        guard let route = activeRoute else { return }
        let seg: RouteSegment
        if let first = routeSegments.first {
            seg = first
        } else {
            let startD = route.totalDistanceMeters * 0.25
            let endD = route.totalDistanceMeters * 0.78
            let startPos = RouteEngine.position(on: route, atDistance: startD)
            let endPos = RouteEngine.position(on: route, atDistance: endD)
            seg = RouteSegment(
                id: "demo_\(route.id)_climb",
                routeId: route.id,
                stravaSegmentId: 8109834,
                name: "\(route.name) Climb",
                startDistanceMeters: startD,
                endDistanceMeters: endD,
                distanceMeters: endD - startD,
                averageGradePercent: max(4.2, route.averageGradePercent),
                elevationGainMeters: max(120, route.totalElevationGainMeters * 0.65),
                climbCategory: 3,
                startLatitude: startPos.coordinate.latitude,
                startLongitude: startPos.coordinate.longitude,
                endLatitude: endPos.coordinate.latitude,
                endLongitude: endPos.coordinate.longitude,
                verifiedStravaId: false,
                source: .bundled,
                prElapsedSeconds: 1098,
                effortCount: 14,
                komElapsedSeconds: 872,
                komDisplayText: "14:32"
            )
            routeSegments = [seg]
        }

        let phase: SegmentLivePhase
        switch mode.lowercased() {
        case "approaching":
            phase = .approaching(segment: seg, distanceToStartMeters: 140)
        case "completed":
            let pr = seg.prElapsedSeconds ?? 1098
            let kom = seg.komElapsedSeconds ?? 872
            let elapsed = pr - 14
            let effort = CompletedSegmentEffort(
                segmentId: seg.id,
                stravaSegmentId: seg.stravaSegmentId,
                segmentName: seg.name,
                elapsedSeconds: elapsed,
                distanceMeters: seg.distanceMeters,
                averagePowerWatts: max(220, displayedPowerWatts),
                maxPowerWatts: max(320, displayedPowerWatts + 90),
                averageHeartRateBPM: heartRateBPM ?? 168,
                averageSpeedMPS: seg.distanceMeters / max(1, elapsed),
                prElapsedSeconds: pr,
                komElapsedSeconds: kom,
                deltaVsPRSeconds: pr - elapsed,
                deltaVsKOMSeconds: kom - elapsed,
                ghostDeltaSeconds: activeGhostState?.deltaSeconds ?? 14
            )
            completedSegments = [effort]
            phase = .completed(effort: effort)
        default: // "active"
            let segLen = max(1, seg.endDistanceMeters - seg.startDistanceMeters)
            let progress = max(0.15, min(0.85, (distanceMeters - seg.startDistanceMeters) / segLen))
            let remaining = max(100, segLen * (1.0 - progress))
            let estFull = seg.prElapsedSeconds ?? 1080
            let segElapsed = estFull * progress * 0.97
            let gs = activeGhostState
            let reqWatts: Int? = gs.flatMap { state in
                guard let ghost = activeGhost else { return nil }
                let targetRem = max(5, ghost.totalElapsedSeconds - elapsedSeconds)
                return GhostEngine.requiredWattsToBeatGhost(
                    route: route,
                    fromDistance: distanceMeters,
                    toDistance: seg.endDistanceMeters,
                    targetRemainingSeconds: targetRem,
                    profile: profile
                )
            } ?? (displayedPowerWatts + 18)
            phase = .active(
                segment: seg,
                elapsedSeconds: segElapsed,
                remainingMeters: remaining,
                progressFraction: progress,
                ghostState: gs,
                estimatedFinishSeconds: estFull * 0.97,
                requiredWattsToBeatGhost: reqWatts
            )
        }
        segmentLivePhase = phase
        segmentTracker.seedDemoPhase(phase, completed: completedSegments)
    }

    func seedDemoSummary(route: TrailRoute) {
        stopTimer()
        activeRoute = route
        let start = Date().addingTimeInterval(-1420)
        var samples: [TelemetrySample] = []
        let count = min(120, route.points.count)
        for i in 0..<count {
            let pt = route.points[Int(Double(i) / Double(max(1, count - 1)) * Double(route.points.count - 1))]
            let t = start.addingTimeInterval(Double(i) * 11.8)
            samples.append(TelemetrySample(
                timestamp: t,
                elapsedSeconds: Double(i) * 11.8,
                latitude: pt.latitude,
                longitude: pt.longitude,
                elevationMeters: pt.elevationMeters,
                distanceMeters: pt.distanceMeters,
                speedMetersPerSecond: 3.9,
                powerWatts: 255 + (i % 7) * 8,
                cadenceRPM: 82 + Double(i % 5),
                heartRateBPM: 158 + (i % 10),
                gradePercent: pt.gradePercent,
                commandedTiltPercent: pt.gradePercent,
                caloriesAccumulated: Double(i) * 3.1
            ))
        }
        let record = RideRecord(
            id: UUID(),
            routeId: route.id,
            routeName: route.name,
            workoutName: nil,
            startDate: start,
            endDate: Date(),
            elapsedSeconds: 1420,
            movingSeconds: 1408,
            totalDistanceMeters: route.totalDistanceMeters,
            totalElevationGainMeters: route.totalElevationGainMeters,
            totalElevationLossMeters: route.totalElevationLossMeters,
            averagePowerWatts: 274,
            maxPowerWatts: 418,
            normalizedPowerWatts: 286,
            averageCadenceRPM: 84,
            maxCadenceRPM: 98,
            averageHeartRateBPM: 164,
            maxHeartRateBPM: 179,
            averageSpeedMPS: route.totalDistanceMeters / 1420.0,
            maxSpeedMPS: 9.8,
            totalCalories: 389,
            intensityFactor: 1.14,
            tss: 51.8,
            samples: samples,
            savedToHealthKit: false,
            healthKitWorkoutUUID: nil,
            stravaActivityId: nil,
            fitFileName: nil,
            usedSimulator: false
        )
        lifecycle = .finished(record)
    }

    // MARK: - 10 Hz Physics Loop

    private func startTimer() {
        stopTimer()
        physicsTimer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            Task { @MainActor in
                self?.tick()
            }
        }
    }

    private func stopTimer() {
        physicsTimer?.invalidate()
        physicsTimer = nil
    }

    private func tick() {
        guard lifecycle == .riding, let route = activeRoute else { return }
        let now = Date()
        let dt = min(0.5, max(0.01, now.timeIntervalSince(lastTickDate)))
        lastTickDate = now
        elapsedSeconds += dt

        // Step virtual bike simulator if enabled
        if usedSimulator {
            simulator.step(dt: dt, ftp: profile.ftpWatts)
            rawPowerWatts = simulator.powerWatts
            cadenceRPM = simulator.cadenceRPM
            heartRateBPM = simulator.heartRateBPM
            leftRightBalancePercent = simulator.leftRightBalancePercent
            coreTempCelsius = simulator.coreTempCelsius
            virtualGear = simulator.virtualGear
            smo2Percent = nil
            drivetrainGearLabel = nil
            activePowerSourceLabel = simulator.activePreset.name
            activeProtocolBadge = "SIM"
            activeSupportsTilt = simulator.activePreset.supportsTilt
        } else {
            rawPowerWatts = bluetooth.powerWatts
            cadenceRPM = bluetooth.cadenceRPM
            heartRateBPM = bluetooth.heartRateBPM
            leftRightBalancePercent = bluetooth.leftRightBalancePercent
            coreTempCelsius = bluetooth.coreTempCelsius
            virtualGear = bluetooth.virtualGear
            smo2Percent = bluetooth.smo2Percent
            drivetrainGearLabel = bluetooth.drivetrainGearLabel
            activePowerSourceLabel = bluetooth.powerSourceLabel
            activeProtocolBadge = bluetooth.activeProtocolBadge
            activeSupportsTilt = bluetooth.supportsPhysicalTilt
        }

        // Update 3-second rolling power display
        recentPower3s.append((elapsedSeconds, rawPowerWatts))
        recentPower3s.removeAll { elapsedSeconds - $0.0 > 3.0 }
        if profile.powerSmoothing3s && !recentPower3s.isEmpty {
            displayedPowerWatts = Int((Double(recentPower3s.map(\.1).reduce(0, +)) / Double(recentPower3s.count)).rounded())
        } else {
            displayedPowerWatts = rawPowerWatts
        }

        // Advance structured workout if active
        if let engine = workoutEngine {
            engine.advance(by: dt)
            workoutProgress = engine.progress(ftp: profile.ftpWatts)
        }

        // Determine current route elevation & grade
        let routeDist = route.totalDistanceMeters
        let effectiveRouteDist: Double
        if routeDist > 0 {
            effectiveRouteDist = isLooping ? distanceMeters.truncatingRemainder(dividingBy: routeDist) : min(distanceMeters, routeDist)
        } else {
            effectiveRouteDist = 0
        }
        let posBefore = RouteEngine.position(on: route, atDistance: effectiveRouteDist)
        currentGradePercent = posBefore.gradePercent

        // Integrate speed via physics engine
        let nextSpeed = PhysicsEngine.integrateSpeed(
            currentSpeedMPS: speedMPS,
            powerWatts: Double(rawPowerWatts),
            gradePercent: posBefore.gradePercent,
            elevationMeters: posBefore.elevationMeters,
            crr: route.surfaceType.crr,
            totalMassKg: profile.totalMassKg,
            cda: profile.cda,
            dt: dt
        )
        speedMPS = nextSpeed

        if nextSpeed > 0.3 || rawPowerWatts > 5 {
            movingSeconds += dt
        }

        let deltaDist = nextSpeed * dt
        distanceMeters += deltaDist
        totalCalories += PhysicsEngine.calorieIncrement(
            powerWatts: Double(rawPowerWatts),
            heartRateBPM: heartRateBPM,
            dt: dt
        )

        // Check route completion
        if !isLooping && routeDist > 0 && distanceMeters >= routeDist && !routeCompletedBannerShown {
            routeCompletedBannerShown = true
        }

        // Recompute position on route
        let nextEffectiveDist: Double
        if routeDist > 0 {
            nextEffectiveDist = isLooping ? distanceMeters.truncatingRemainder(dividingBy: routeDist) : min(distanceMeters, routeDist)
        } else {
            nextEffectiveDist = 0
        }
        let posAfter = RouteEngine.position(on: route, atDistance: nextEffectiveDist)
        currentPosition = posAfter

        // Track elevation gain/loss
        let dElev = posAfter.elevationMeters - lastElevationMeters
        if abs(dElev) < 25.0 { // Ignore wrap jump when looping
            if dElev > 0 { elevationGainMeters += dElev } else { elevationLossMeters += abs(dElev) }
        }
        lastElevationMeters = posAfter.elevationMeters

        // Update live ghost & segment engines
        if !routeSegments.isEmpty {
            let segUpdate = segmentTracker.update(
                distanceMeters: distanceMeters,
                elapsedSeconds: elapsedSeconds,
                powerWatts: rawPowerWatts,
                heartRateBPM: heartRateBPM,
                speedMPS: nextSpeed
            )
            segmentLivePhase = segUpdate.phase
            if let newlyCompleted = segUpdate.newlyCompleted {
                completedSegments.append(newlyCompleted)
            }
        }
        if let ghost = activeGhost {
            if ghost.segmentId != nil {
                if case .active(_, _, _, _, let segGhostState, _, _) = segmentLivePhase {
                    activeGhostState = segGhostState
                } else {
                    activeGhostState = nil
                }
            } else {
                activeGhostState = GhostEngine.evaluate(
                    ghost: ghost,
                    on: route,
                    riderDistanceMeters: distanceMeters,
                    riderElapsedSeconds: elapsedSeconds
                )
            }
        }

        // Rate-limited FTMS control commands (max 2 Hz)
        applyTrainerCommand(force: false)

        // Record 1 Hz telemetry sample
        if elapsedSeconds - lastSampleElapsed >= 1.0 {
            lastSampleElapsed = elapsedSeconds
            power1HzSeries.append(rawPowerWatts)
            let sample = TelemetrySample(
                timestamp: now,
                elapsedSeconds: elapsedSeconds,
                latitude: posAfter.coordinate.latitude,
                longitude: posAfter.coordinate.longitude,
                elevationMeters: posAfter.elevationMeters,
                distanceMeters: distanceMeters,
                speedMetersPerSecond: nextSpeed,
                powerWatts: rawPowerWatts,
                cadenceRPM: cadenceRPM,
                heartRateBPM: heartRateBPM,
                gradePercent: posAfter.gradePercent,
                commandedTiltPercent: commandedTiltPercent,
                caloriesAccumulated: totalCalories,
                ergTargetWatts: activeERGTargetWatts,
                leftRightBalancePercent: leftRightBalancePercent,
                coreTempCelsius: coreTempCelsius,
                virtualGear: virtualGear
            )
            recordedSamples.append(sample)

            if let bridge = bikeComputerBridge, bridge.isEnabled {
                bridge.updateTelemetry(
                    powerWatts: rawPowerWatts,
                    cadenceRPM: cadenceRPM,
                    speedMPS: nextSpeed,
                    heartRateBPM: heartRateBPM,
                    leftRightBalancePercent: leftRightBalancePercent,
                    wheelCircumferenceMM: profile.wheelCircumferenceMM
                )
            }

            if !usedSimulator {
                bluetooth.updateHeadwindFromTelemetry(
                    hr: heartRateBPM,
                    maxHR: profile.maxHeartRate,
                    speedKMH: nextSpeed * 3.6,
                    mode: profile.headwindMode
                )
            }

            // Keep road-locked completed-track polyline points for MapKit (never cuts corners or freezes)
            if posAfter.pointIndex != lastCompletedPointIndex ||
               posAfter.distanceMeters < lastCompletedDistanceMeters ||
               (posAfter.distanceMeters - lastCompletedDistanceMeters) >= 4.0 {
                completedCoordinates = buildCompletedTrack(on: route, upTo: posAfter)
                lastCompletedPointIndex = posAfter.pointIndex
                lastCompletedDistanceMeters = posAfter.distanceMeters
            }
        }
    }

    private func buildCompletedTrack(on route: TrailRoute, upTo pos: RoutePosition) -> [RoutePoint] {
        guard !route.points.isEmpty else { return [] }
        let clampedIdx = max(0, min(pos.pointIndex, route.points.count - 1))
        var track = Array(route.points[0...clampedIdx])
        if pos.distanceMeters > route.points[clampedIdx].distanceMeters + 0.5 {
            track.append(RoutePoint(
                latitude: pos.coordinate.latitude,
                longitude: pos.coordinate.longitude,
                elevationMeters: pos.elevationMeters,
                distanceMeters: pos.distanceMeters,
                gradePercent: pos.gradePercent,
                headingDegrees: pos.headingDegrees
            ))
        }
        return track
    }

    private func applyTrainerCommand(force: Bool) {
        guard let route = activeRoute else { return }
        let now = Date()
        let timeSince = now.timeIntervalSince(lastFTMSSendDate)

        let supportsTilt = usedSimulator ? simulator.activePreset.supportsTilt : bluetooth.supportsPhysicalTilt
        let minGrade = usedSimulator ? simulator.activePreset.minGradePercent : bluetooth.activeMinGradePercent
        let maxGrade = usedSimulator ? simulator.activePreset.maxGradePercent : bluetooth.activeMaxGradePercent
        let supportsRoadFeel = usedSimulator ? simulator.activePreset.supportsRoadFeel : bluetooth.supportsRoadFeel
        activeSupportsTilt = supportsTilt
        activeSupportsRoadFeel = supportsRoadFeel

        if supportsRoadFeel {
            let targetPattern: TacxRoadSurfacePattern = (controlMode == .sim && profile.roadFeelEnabled)
                ? TacxRoadSurfacePattern.from(surfaceType: route.surfaceType)
                : .off
            if force || targetPattern != lastSentRoadSurface {
                let intensity = Int((profile.roadFeelIntensity * 100.0).rounded())
                if usedSimulator {
                    simulator.applyRoadSurface(pattern: targetPattern, intensityPercent: intensity)
                } else {
                    bluetooth.setRoadSurface(pattern: targetPattern, intensityPercent: intensity)
                }
                activeRoadSurfacePattern = targetPattern
                lastSentRoadSurface = targetPattern
            }
        } else {
            activeRoadSurfacePattern = .off
        }

        if controlMode == .erg {
            let target = workoutProgress?.targetWatts ?? manualERGTargetWatts
            activeERGTargetWatts = target
            commandedTiltPercent = 0.0 // Smart bike levels to 0% in ERG mode
            if force || target != lastSentERG || timeSince >= 3.0 {
                lastSentERG = target
                lastFTMSSendDate = now
                if usedSimulator {
                    simulator.applyERGTarget(watts: target)
                } else {
                    bluetooth.setTargetPower(watts: target)
                }
            }
        } else {
            activeERGTargetWatts = nil
            let scale = currentGradePercent >= 0
                ? profile.trainerDifficulty
                : profile.trainerDifficulty * profile.downhillGradeScale
            let clampedGrade = max(minGrade, min(maxGrade, currentGradePercent * scale))
            commandedTiltPercent = supportsTilt ? clampedGrade : 0.0
            let crr = route.surfaceType.crr
            let gradeChanged = abs(clampedGrade - lastSentGrade) >= 0.1
            let crrChanged = abs(crr - lastSentCrr) >= 0.0001
            if force || ((gradeChanged || crrChanged) && timeSince >= 0.5) || timeSince >= 2.0 {
                lastSentGrade = clampedGrade
                lastSentCrr = crr
                lastFTMSSendDate = now
                if usedSimulator {
                    simulator.applySimulationParameters(gradePercent: clampedGrade, crr: crr)
                } else {
                    bluetooth.setSimulationParameters(gradePercent: clampedGrade, crr: crr)
                }
            }
        }
    }
}
