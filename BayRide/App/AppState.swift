import Foundation
import Combine
import SwiftUI

@MainActor
final class CockpitUIState: ObservableObject {
    @Published var viewMode: CockpitViewMode = .world3D
    @Published var mapCameraPreset: ChaseCameraPreset = .street3D
    @Published var mapStyle: CockpitMapStyle = .hybrid3D
    @Published var showSimulatorDrawer: Bool = false
    @Published var showPiP: Bool = true
    @Published var showEndConfirmation: Bool = false

    func toggleViewMode() {
        viewMode = viewMode.toggled
    }

    func cycleMapCamera() {
        mapCameraPreset = mapCameraPreset.next
    }

    func cycleMapStyle() {
        mapStyle = mapStyle.next
    }
}

@MainActor
final class AppState: ObservableObject {
    @Published var profile: RiderProfile {
        didSet {
            saveProfile()
            syncProfileToSubsystems()
        }
    }
    @Published private(set) var bundledRoutes: [TrailRoute] = []
    @Published var selectedTab: Int = 0
    @Published var routeToLaunch: TrailRoute?
    @Published var preselectedWorkoutForLaunch: StructuredWorkout?
    @Published var showDeviceCatalogDemo: Bool = false
    @Published var requestRouteImport: Bool = false
    @Published var importAlertMessage: String?
    @Published var pendingImportedGhost: GhostTrack?

    let cockpitUI = CockpitUIState()
    let bluetooth: BluetoothManager
    let simulator: BikeSimulator
    let bikeComputerBridge: BikeComputerBridge
    let rideController: RideSessionController
    let worldController: World3DController
    let healthKit: HealthKitService
    let strava: StravaService
    let historyStore: RideHistoryStore

    private let profileKey = "bayride.riderProfile"
    private var cancellables = Set<AnyCancellable>()
    private var routeMatchedSegments: [String: [RouteSegment]] = [:]
    let bundledSegments: [RouteSegment]

    init() {
        if let data = UserDefaults.standard.data(forKey: profileKey),
           let decoded = try? JSONDecoder().decode(RiderProfile.self, from: data) {
            self.profile = decoded
        } else {
            self.profile = RiderProfile()
        }

        let bt = BluetoothManager()
        let sim = BikeSimulator()
        let bridge = BikeComputerBridge()
        self.bluetooth = bt
        self.simulator = sim
        self.bikeComputerBridge = bridge
        let rideCtrl = RideSessionController(
            bluetooth: bt,
            simulator: sim,
            bikeComputerBridge: bridge
        )
        let worldCtrl = World3DController()
        self.rideController = rideCtrl
        self.worldController = worldCtrl
        self.healthKit = HealthKitService()
        self.strava = StravaService()
        self.historyStore = RideHistoryStore()
        self.bundledRoutes = RouteEngine.loadBundledRoutes()
        self.bundledSegments = SegmentEngine.loadBundledSegments()

        syncProfileToSubsystems()

        // Forward nested ObservableObject changes only where needed
        bt.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        sim.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        bridge.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        rideCtrl.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        historyStore.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        strava.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)

        // Drive World3DController telemetry directly from RideSessionController updates
        rideCtrl.$currentPosition
            .compactMap { $0 }
            .sink { [weak self] pos in
                guard let self else { return }
                self.worldController.updateTelemetry(
                    position: pos,
                    speedMPS: self.rideController.speedMPS,
                    cadenceRPM: self.rideController.cadenceRPM,
                    powerWatts: self.rideController.displayedPowerWatts,
                    ftpWatts: self.profile.ftpWatts,
                    isPaused: self.rideController.isPaused
                )
            }
            .store(in: &cancellables)

        rideCtrl.$lifecycle
            .sink { [weak self] state in
                guard let self else { return }
                switch state {
                case .idle:
                    self.worldController.stopSession()
                case .paused:
                    if let pos = self.rideController.currentPosition {
                        self.worldController.updateTelemetry(
                            position: pos,
                            speedMPS: 0,
                            cadenceRPM: 0,
                            powerWatts: 0,
                            ftpWatts: self.profile.ftpWatts,
                            isPaused: true
                        )
                    }
                default:
                    break
                }
            }
            .store(in: &cancellables)

        applyLaunchArgumentsIfPresent()
    }

    private func applyLaunchArgumentsIfPresent() {
        let args = ProcessInfo.processInfo.arguments
        func value(after flag: String) -> String? {
            guard let idx = args.firstIndex(of: flag), idx + 1 < args.count else { return nil }
            return args[idx + 1]
        }
        guard let screen = value(after: "-demoScreen") else { return }

        if let presetId = value(after: "-demoPreset"),
           BikeSimulator.presets.contains(where: { $0.id == presetId }) {
            profile.simulatorPresetId = presetId
            simulator.activePresetId = presetId
        }

        switch screen {
        case "routes":
            selectedTab = 0
        case "workouts":
            selectedTab = 1
        case "history":
            selectedTab = 2
        case "settings", "sensors":
            selectedTab = 3
        case "catalog":
            #if os(macOS)
            selectedTab = 4
            #else
            selectedTab = 3
            showDeviceCatalogDemo = true
            #endif
        case "cockpit":
            let routeId = value(after: "-demoRoute") ?? "hawk_hill"
            let route = allRoutes.first { $0.id == routeId } ?? allRoutes.first
            let workoutId = value(after: "-demoWorkout")
            let workout = workoutId.flatMap { id in WorkoutLibrary.builtInWorkouts.first { $0.id == id } }
            let progress = value(after: "-demoProgress").flatMap(Double.init) ?? 0.45
            let power = value(after: "-demoPower").flatMap(Int.init) ?? 268
            let demoGhost = value(after: "-demoGhost")
            let demoSegment = value(after: "-demoSegment")
            if let route {
                let segs = segments(for: route)
                rideController.startRide(
                    route: route,
                    workout: workout,
                    profile: profile,
                    useSimulator: true,
                    segments: segs
                )
                simulator.applyPreset(watts: Double(power), cadence: 87)
                rideController.seedDemoProgress(
                    fraction: progress,
                    powerWatts: power,
                    cadenceRPM: 87,
                    heartRateBPM: 162
                )
                if let demoGhost {
                    rideController.seedDemoGhost(demoGhost)
                }
                if let demoSegment {
                    rideController.seedDemoSegment(demoSegment)
                }
                worldController.startSession(
                    for: route,
                    initialPosition: rideController.currentPosition,
                    profile: profile
                )
                if let pos = rideController.currentPosition {
                    worldController.updateTelemetry(
                        position: pos,
                        speedMPS: rideController.speedMPS,
                        cadenceRPM: rideController.cadenceRPM,
                        powerWatts: rideController.displayedPowerWatts,
                        ftpWatts: profile.ftpWatts,
                        isPaused: false
                    )
                }
            }
        case "summary":
            let routeId = value(after: "-demoRoute") ?? "old_la_honda"
            if let route = allRoutes.first(where: { $0.id == routeId }) ?? allRoutes.first {
                rideController.seedDemoSummary(route: route)
            }
        default:
            break
        }
    }

    var allRoutes: [TrailRoute] {
        historyStore.customRoutes + bundledRoutes
    }

    var isReadyToRideWithHardware: Bool {
        bluetooth.hasAnyPowerSource
    }

    func segments(for route: TrailRoute) -> [RouteSegment] {
        let bundled = bundledSegments.filter { $0.routeId == route.id }
        let stravaStarredMatched = strava.starredSegments.isEmpty
            ? []
            : SegmentEngine.matchStravaSegments(strava.starredSegments, onto: route)
        let extra = routeMatchedSegments[route.id] ?? []
        return SegmentEngine.mergeSegments(bundled: bundled, matched: stravaStarredMatched + extra)
    }

    @discardableResult
    func importRouteFile(url: URL) throws -> TrailRoute {
        let accessed = url.startAccessingSecurityScopedResource()
        defer {
            if accessed { url.stopAccessingSecurityScopedResource() }
        }
        let ext = url.pathExtension.lowercased()
        let route: TrailRoute
        if ext == "fit" {
            route = try FITFileDecoder.parseRoute(url: url)
        } else {
            route = try GPXParser.parse(url: url)
        }
        historyStore.addCustomRoute(route)
        selectedTab = 0
        routeToLaunch = route
        return route
    }

    func handleIncomingFileURL(_ url: URL) {
        guard url.isFileURL else { return }
        let ext = url.pathExtension.lowercased()
        do {
            switch ext {
            case "gpx", "fit":
                try importRouteFile(url: url)
            case "bayride-ghost":
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                let ghost = try GhostFileCodec.importGhost(url: url)
                pendingImportedGhost = ghost
                if let match = allRoutes.first(where: { $0.id == ghost.routeId }) ?? allRoutes.first {
                    selectedTab = 0
                    routeToLaunch = match
                }
            default:
                break
            }
        } catch {
            importAlertMessage = "Could not open \(url.lastPathComponent): \(error.localizedDescription)"
        }
    }

    func importStravaRoute(id: Int64) async throws -> TrailRoute {
        let result = try await strava.importStravaRoute(id: id)
        historyStore.addCustomRoute(result.route)
        if !result.matchedSegments.isEmpty {
            routeMatchedSegments[result.route.id] = result.matchedSegments
        }
        return result.route
    }

    func launchRide(
        route: TrailRoute,
        workout: StructuredWorkout?,
        ghost: GhostTrack? = nil,
        segments: [RouteSegment]? = nil
    ) {
        let useSim = simulator.isEnabled || !bluetooth.hasAnyPowerSource
        let resolvedSegments = segments ?? self.segments(for: route)
        routeToLaunch = nil
        preselectedWorkoutForLaunch = nil
        rideController.startRide(
            route: route,
            workout: workout,
            profile: profile,
            useSimulator: useSim,
            ghost: ghost,
            segments: resolvedSegments
        )
        worldController.startSession(
            for: route,
            initialPosition: rideController.currentPosition,
            profile: profile
        )
    }

    private func syncProfileToSubsystems() {
        rideController.updateProfile(profile)
        bluetooth.wheelCircumferenceMM = profile.wheelCircumferenceMM
        bluetooth.classicTrainerCurveId = profile.classicTrainerCurveId
        bluetooth.preferPowerMeterSource = profile.preferPowerMeterSource
        simulator.activePresetId = profile.simulatorPresetId
        if profile.enableBikeComputerBridge && !bikeComputerBridge.isEnabled {
            bikeComputerBridge.startBroadcasting()
        } else if !profile.enableBikeComputerBridge && bikeComputerBridge.isEnabled {
            bikeComputerBridge.stopBroadcasting()
        }
    }

    private func saveProfile() {
        if let data = try? JSONEncoder().encode(profile) {
            UserDefaults.standard.set(data, forKey: profileKey)
        }
    }
}
