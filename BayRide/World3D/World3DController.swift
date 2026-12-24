import Foundation
import Combine
import QuartzCore
import simd

struct World3DMotionSnapshot: Sendable {
    let displayDistanceMeters: Double
    let speedMPS: Double
    let cadenceRPM: Double
    let powerWatts: Int
    let ftpWatts: Int
    let gradePercent: Double
    let isPaused: Bool
    let wheelAngleRad: Float
    let crankAngleRad: Float
    let pacerDistanceMeters: Double
    let pacerWheelAngleRad: Float
    let pacerCrankAngleRad: Float
    let elapsedRenderTime: Float
}

/// Coordinates World3D pack loading, asynchronous GPU geometry preparation,
/// 60/120fps dead-reckoned motion & cyclist/pacer kinematics, and scenic HUD badges.
@MainActor
final class World3DController: ObservableObject {
    @Published private(set) var activeRouteId: String?
    @Published private(set) var isBuildingWorld: Bool = false
    @Published private(set) var sceneRevision: Int = 0
    @Published private(set) var activeBiome: WorldBiome = .coastalHeadlands
    @Published var activeAtmosphere: WorldAtmosphere = .goldenCoast
    @Published var cameraMode: WorldCameraMode = .roadPOV
    @Published var showPacer: Bool = true
    @Published private(set) var pacerGapMeters: Double = 0
    @Published private(set) var nearbyLandmarkName: String?

    /// User drag-to-look offsets (radians) applied smoothly in `World3DMetalView`.
    var interactiveYawRad: Float = 0
    var interactivePitchRad: Float = 0

    private(set) var spline: World3DSpline?
    private(set) var sceneGeometry: WorldSceneGeometry?

    private var buildTask: Task<Void, Never>?
    private var hasExplicitAtmosphereOverride: Bool = false

    private struct TelemetryAnchor {
        var distanceMeters: Double = 0
        var speedMPS: Double = 0
        var cadenceRPM: Double = 85
        var powerWatts: Int = 200
        var ftpWatts: Int = 250
        var gradePercent: Double = 0
        var isPaused: Bool = false
        var timestamp: CFTimeInterval = CACurrentMediaTime()
    }

    private var anchor = TelemetryAnchor()
    private var wheelAngleRad: Float = 0
    private var crankAngleRad: Float = 0
    private var pacerDistanceMeters: Double = 22.0
    private var pacerWheelAngleRad: Float = 0
    private var pacerCrankAngleRad: Float = 0
    private var pacerSpeedMPS: Double = 4.5
    private var lastFrameTime: CFTimeInterval = CACurrentMediaTime()
    private var renderStartTime: CFTimeInterval = CACurrentMediaTime()
    private var lastHUDPublishTime: CFTimeInterval = 0

    func startSession(
        for route: TrailRoute,
        initialPosition: RoutePosition?,
        profile: RiderProfile
    ) {
        stopSession()
        activeRouteId = route.id
        isBuildingWorld = true
        hasExplicitAtmosphereOverride = false
        cameraMode = profile.preferredWorldCamera
        showPacer = profile.showVirtualPacer
        renderStartTime = CACurrentMediaTime()
        lastFrameTime = renderStartTime

        let startDist = initialPosition?.distanceMeters ?? 0
        anchor = TelemetryAnchor(
            distanceMeters: startDist,
            speedMPS: 0,
            cadenceRPM: 85,
            powerWatts: 0,
            ftpWatts: profile.ftpWatts,
            gradePercent: initialPosition?.gradePercent ?? 0,
            isPaused: false,
            timestamp: renderStartTime
        )
        pacerDistanceMeters = min(route.totalDistanceMeters, startDist + 18.0)

        let routeSnapshot = route
        let preferredAtmosphere = profile.preferredWorldAtmosphere
        buildTask = Task { [weak self] in
            let built = await Task.detached(priority: .userInitiated) {
                let pack = WorldPackLoader.loadOrSynthesizePack(for: routeSnapshot)
                let builtSpline = World3DSpline(pack: pack, resampleStepMeters: 2.5)
                let builtGeom = World3DGeometryBuilder.buildScene(spline: builtSpline, surfaceType: routeSnapshot.surfaceType)
                return (pack, builtSpline, builtGeom)
            }.value
            guard !Task.isCancelled, let self, self.activeRouteId == routeSnapshot.id else { return }
            self.spline = built.1
            self.sceneGeometry = built.2
            self.activeBiome = built.0.biome
            if !self.hasExplicitAtmosphereOverride {
                self.activeAtmosphere = preferredAtmosphere ?? built.0.atmosphere
            }
            self.isBuildingWorld = false
            self.sceneRevision += 1
            self.refreshScenicHUD(atDistance: self.anchor.distanceMeters)
        }
    }

    /// Sets an explicit session atmosphere override (from `-demoAtmosphere` or the cockpit Sky toggle)
    /// that will not be overwritten when the async WorldPack build finishes.
    func setAtmosphereOverride(_ atmosphere: WorldAtmosphere) {
        hasExplicitAtmosphereOverride = true
        activeAtmosphere = atmosphere
    }

    func applyLookDelta(yawDelta: Float, pitchDelta: Float) {
        interactiveYawRad = WorldMath.clamp(interactiveYawRad + yawDelta, min: -1.4, max: 1.4)
        interactivePitchRad = WorldMath.clamp(interactivePitchRad + pitchDelta, min: -0.45, max: 0.45)
    }

    func resetInteractiveLook() {
        interactiveYawRad = 0
        interactivePitchRad = 0
    }

    func stopSession() {
        buildTask?.cancel()
        buildTask = nil
        activeRouteId = nil
        isBuildingWorld = false
        hasExplicitAtmosphereOverride = false
        spline = nil
        sceneGeometry = nil
        nearbyLandmarkName = nil
        pacerGapMeters = 0
        resetInteractiveLook()
    }

    func updateTelemetry(
        position: RoutePosition,
        speedMPS: Double,
        cadenceRPM: Double,
        powerWatts: Int,
        ftpWatts: Int,
        isPaused: Bool
    ) {
        let now = CACurrentMediaTime()
        let prevDist = anchor.distanceMeters
        anchor = TelemetryAnchor(
            distanceMeters: position.distanceMeters,
            speedMPS: isPaused ? 0 : speedMPS,
            cadenceRPM: isPaused ? 0 : cadenceRPM,
            powerWatts: powerWatts,
            ftpWatts: max(100, ftpWatts),
            gradePercent: position.gradePercent,
            isPaused: isPaused,
            timestamp: now
        )

        // If demo seeding jumped distance significantly, reposition pacer naturally ~16m ahead
        if abs(position.distanceMeters - prevDist) > 80.0 {
            let maxD = spline?.totalDistanceMeters ?? (position.distanceMeters + position.remainingDistanceMeters)
            pacerDistanceMeters = min(maxD, position.distanceMeters + 16.0)
        }

        // Compute realistic steady pacer speed (~82% FTP on current pacer grade)
        if let spline {
            let pacerPose = spline.pose(atDistance: pacerDistanceMeters)
            let pacerPower = max(140.0, Double(ftpWatts) * 0.82)
            pacerSpeedMPS = max(
                2.0,
                PhysicsEngine.steadyStateSpeed(
                    powerWatts: pacerPower,
                    gradePercent: Double(pacerPose.gradePercent),
                    elevationMeters: Double(pacerPose.position.y),
                    crr: sceneGeometry?.surfaceType.crr ?? 0.004,
                    totalMassKg: 82.0,
                    cda: 0.32
                )
            )
        }

        if now - lastHUDPublishTime >= 0.45 {
            lastHUDPublishTime = now
            refreshScenicHUD(atDistance: position.distanceMeters)
        }
    }

    /// Called at 60/120fps directly from `World3DMetalView` draw loop (zero SwiftUI view churn).
    func stepMotionSnapshot() -> World3DMotionSnapshot {
        let now = CACurrentMediaTime()
        let frameDt = max(0.001, min(0.1, now - lastFrameTime))
        lastFrameTime = now

        let sinceAnchor = max(0.0, min(0.25, now - anchor.timestamp))
        let maxD = spline?.totalDistanceMeters ?? 100_000.0
        let rawDist = anchor.distanceMeters + (anchor.isPaused ? 0 : anchor.speedMPS * sinceAnchor)
        let displayDist = WorldMath.clamp(rawDist, min: 0.0, max: maxD)

        if !anchor.isPaused {
            wheelAngleRad += Float(anchor.speedMPS * frameDt / 0.34)
            let effectiveCadence = anchor.cadenceRPM > 10 ? anchor.cadenceRPM : (anchor.speedMPS > 1.0 ? 60.0 : 0.0)
            crankAngleRad += Float(effectiveCadence * 2.0 * .pi / 60.0 * frameDt)

            if showPacer {
                // Keep pacer rubber-banded softly within [-45m, +65m] if huge gap develops so it remains fun
                let gap = pacerDistanceMeters - displayDist
                let rubberBand = gap > 60 ? 0.88 : (gap < -45 ? 1.14 : 1.0)
                pacerDistanceMeters = WorldMath.clamp(pacerDistanceMeters + pacerSpeedMPS * rubberBand * frameDt, min: 0.0, max: maxD)
                pacerWheelAngleRad += Float(pacerSpeedMPS * frameDt / 0.34)
                pacerCrankAngleRad += Float(86.0 * 2.0 * .pi / 60.0 * frameDt)
            }
        }

        return World3DMotionSnapshot(
            displayDistanceMeters: displayDist,
            speedMPS: anchor.speedMPS,
            cadenceRPM: anchor.cadenceRPM,
            powerWatts: anchor.powerWatts,
            ftpWatts: anchor.ftpWatts,
            gradePercent: anchor.gradePercent,
            isPaused: anchor.isPaused,
            wheelAngleRad: wheelAngleRad,
            crankAngleRad: crankAngleRad,
            pacerDistanceMeters: pacerDistanceMeters,
            pacerWheelAngleRad: pacerWheelAngleRad,
            pacerCrankAngleRad: pacerCrankAngleRad,
            elapsedRenderTime: Float(now - renderStartTime)
        )
    }

    private func refreshScenicHUD(atDistance dist: Double) {
        pacerGapMeters = pacerDistanceMeters - dist
        guard let spline else {
            nearbyLandmarkName = nil
            return
        }
        let pose = spline.pose(atDistance: dist)
        var bestName: String?
        var bestScore = Float.greatestFiniteMagnitude
        for lm in spline.pack.landmarks {
            let lmPos = SIMD3<Float>(Float(lm.x), Float(lm.y), Float(lm.z))
            let delta = lmPos - pose.position
            let d = simd_length(delta)
            guard d < 9_500 else { continue }
            let dir = delta / max(1.0, d)
            let aheadDot = simd_dot(dir, pose.horizontalForward)
            if aheadDot > 0.15 && d < bestScore {
                bestScore = d
                bestName = lm.name
            }
        }
        nearbyLandmarkName = bestName
    }
}
