import SwiftUI

struct RideCockpitView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var ride: RideSessionController
    @EnvironmentObject private var simulator: BikeSimulator
    @EnvironmentObject private var world: World3DController
    @EnvironmentObject private var cockpitUI: CockpitUIState

    var body: some View {
        ZStack {
            // Primary full-screen canvas: 60fps Metal 3D First-Person World (default) or MapKit 3D Chase Map
            if let route = ride.activeRoute {
                if cockpitUI.viewMode == .world3D {
                    World3DMetalView(
                        controller: world,
                        isActiveRendering: !ride.isPaused,
                        interactiveLook: true
                    )
                    .ignoresSafeArea()
                } else {
                    Trail3DMapView(
                        route: route,
                        position: ride.currentPosition,
                        speedMPS: ride.speedMPS,
                        isPaused: ride.isPaused,
                        isActiveDisplay: true,
                        isMiniMap: false,
                        completedPoints: ride.completedCoordinates,
                        cameraPreset: cockpitUI.mapCameraPreset,
                        mapStyle: cockpitUI.mapStyle,
                        ghostState: ride.activeGhostState
                    )
                    .ignoresSafeArea()
                }
            } else {
                Color.black.ignoresSafeArea()
            }

            // Subtle top & bottom gradient scrims for crisp telemetry contrast
            VStack(spacing: 0) {
                LinearGradient(
                    colors: [Color.black.opacity(0.58), Color.clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 118)
                Spacer()
                LinearGradient(
                    colors: [Color.clear, Color.black.opacity(0.72)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 164)
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)

            // Main HUD overlays
            VStack(spacing: 9) {
                TelemetryHUDView()
                    .padding(.horizontal, 16)
                    .padding(.top, 8)

                // Contextual navigation & scenic callout pills cleanly below TelemetryHUD (zero wrapping)
                VStack(spacing: 6) {
                    if let ghost = ride.activeGhost,
                       let gState = ride.activeGhostState {
                        GhostDeltaPillView(ghost: ghost, state: gState)
                    }

                    if let route = ride.activeRoute,
                       let pos = ride.currentPosition {
                        let turn = RouteEngine.upcomingTurn(on: route, at: pos.distanceMeters, lookaheadMeters: 190)
                        let steepDist = pos.upcomingSteepDistanceMeters.flatMap { ($0 > 25 && $0 <= 600 && pos.upcomingMaxGradePercent >= 5.0) ? $0 : nil }
                        if turn != nil || steepDist != nil {
                            HStack(spacing: 8) {
                                if let turn {
                                    turnCalloutPill(turn: turn)
                                }
                                if let dist = steepDist {
                                    worldSteepPill(gradePercent: pos.upcomingMaxGradePercent, distanceMeters: dist)
                                }
                            }
                        }
                    }

                    if cockpitUI.viewMode == .world3D && (world.nearbyLandmarkName != nil || world.showPacer) {
                        HStack(spacing: 8) {
                            if let landmark = world.nearbyLandmarkName {
                                landmarkBadgePill(name: landmark)
                            }
                            if world.showPacer {
                                pacerGapPill(gapMeters: world.pacerGapMeters)
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .allowsHitTesting(false)

                if ride.segmentLivePhase != .idle {
                    SegmentHUDView(phase: ride.segmentLivePhase, profile: appState.profile)
                        .padding(.horizontal, 16)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }

                if ride.routeCompletedBannerShown {
                    routeCompleteBanner
                        .padding(.horizontal, 16)
                }

                Spacer()

                // Floating swappable PiP + full-width non-truncated biome/camera strip
                if let route = ride.activeRoute, let pos = ride.currentPosition {
                    VStack(alignment: .leading, spacing: 8) {
                        if cockpitUI.showPiP {
                            HStack {
                                Spacer(minLength: 8)
                                if cockpitUI.viewMode == .world3D {
                                    TrailMiniMapPiPView(
                                        route: route,
                                        position: pos,
                                        speedMPS: ride.speedMPS,
                                        isPaused: ride.isPaused,
                                        completedPoints: ride.completedCoordinates,
                                        ghostState: ride.activeGhostState,
                                        onSwapToMap: {
                                            withAnimation(.spring(duration: 0.3)) {
                                                cockpitUI.viewMode = .map3D
                                            }
                                        },
                                        onClose: {
                                            withAnimation(.spring(duration: 0.25)) {
                                                cockpitUI.showPiP = false
                                            }
                                        }
                                    )
                                    .transition(.scale(scale: 0.9, anchor: .bottomTrailing).combined(with: .opacity))
                                } else {
                                    World3DPiPView(
                                        controller: world,
                                        position: pos,
                                        isActiveRendering: !ride.isPaused,
                                        onSwapToWorld: {
                                            withAnimation(.spring(duration: 0.3)) {
                                                cockpitUI.viewMode = .world3D
                                            }
                                        },
                                        onClose: {
                                            withAnimation(.spring(duration: 0.25)) {
                                                cockpitUI.showPiP = false
                                            }
                                        }
                                    )
                                    .transition(.scale(scale: 0.9, anchor: .bottomTrailing).combined(with: .opacity))
                                }
                            }
                        }

                        if cockpitUI.viewMode == .world3D {
                            worldBiomePill
                        }
                    }
                    .padding(.horizontal, 16)
                }

                if cockpitUI.showSimulatorDrawer && ride.usedSimulator {
                    SimulatorControlsOverlay {
                        withAnimation(.spring(duration: 0.25)) {
                            cockpitUI.showSimulatorDrawer = false
                        }
                    }
                    .padding(.horizontal, 16)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                if let pos = ride.currentPosition {
                    let remText = "\(appState.profile.formatDistance(pos.remainingDistanceMeters, decimals: 1)) left"
                    let activeSegId: String? = {
                        if case .active(let seg, _, _, _, _, _, _) = ride.segmentLivePhase { return seg.id }
                        if case .approaching(let seg, _) = ride.segmentLivePhase { return seg.id }
                        return nil
                    }()
                    ElevationProfileHUD(
                        bins: ride.elevationProfile,
                        progressFraction: pos.progressFraction,
                        remainingText: remText,
                        workout: ride.activeWorkout,
                        workoutProgress: ride.workoutProgress,
                        ghostProgressFraction: ride.activeGhostState?.ghostProgressFraction,
                        segments: ride.routeSegments,
                        totalDistanceMeters: ride.activeRoute?.totalDistanceMeters ?? 0,
                        activeSegmentId: activeSegId
                    )
                    .padding(.horizontal, 16)
                }

                controlDock
                    .padding(.horizontal, 16)
                    .padding(.bottom, 10)
            }

            // Paused dim badge
            if ride.isPaused {
                Color.black.opacity(0.35).ignoresSafeArea()
                VStack(spacing: 14) {
                    Image(systemName: "pause.circle.fill")
                        .font(.system(size: 56))
                        .foregroundStyle(.cyan)
                    Text("Ride Paused")
                        .font(.title2.weight(.bold))
                    HStack(spacing: 14) {
                        Button("Resume") {
                            ride.togglePause()
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.cyan)
                        .foregroundStyle(.black)

                        Button("Finish Ride", role: .destructive) {
                            ride.finishRide()
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(24)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            }

            // Post-ride summary sheet
            if case .finished(let record) = ride.lifecycle {
                Color.black.opacity(0.6).ignoresSafeArea()
                RideSummarySheet(record: record) {
                    ride.dismissRide()
                }
            }
        }
        .confirmationDialog("Finish this ride?", isPresented: $cockpitUI.showEndConfirmation, titleVisibility: .visible) {
            Button("Save & Finish Ride") {
                ride.finishRide()
            }
            Button("Keep Riding", role: .cancel) {}
        } message: {
            Text("Your activity will be saved to history with Apple Health & Strava upload options.")
        }
        .onAppear {
            configureInitialCockpitState()
        }
    }

    private func configureInitialCockpitState() {
        let args = ProcessInfo.processInfo.arguments
        func value(after flag: String) -> String? {
            guard let idx = args.firstIndex(of: flag), idx + 1 < args.count else { return nil }
            return args[idx + 1]
        }

        cockpitUI.viewMode = appState.profile.preferredCockpitMode
        cockpitUI.showPiP = appState.profile.showCockpitPiP
        world.cameraMode = appState.profile.preferredWorldCamera
        world.showPacer = appState.profile.showVirtualPacer
        if let atm = appState.profile.preferredWorldAtmosphere {
            world.activeAtmosphere = atm
        }

        let hideDrawer = args.contains("-demoHideSimDrawer")
        cockpitUI.showSimulatorDrawer = ride.usedSimulator && !hideDrawer

        if let modeArg = value(after: "-demoCockpitMode")?.lowercased() {
            switch modeArg {
            case "world", "3d", "world3d":
                cockpitUI.viewMode = .world3D
            case "map", "map3d", "3dmap":
                cockpitUI.viewMode = .map3D
            default:
                break
            }
        }

        if let camArg = value(after: "-demoWorldCamera")?.lowercased() {
            switch camArg {
            case "roadpov", "pov", "road", "fpv":
                world.cameraMode = .roadPOV
            case "riderchase", "chase", "rider":
                world.cameraMode = .riderChase
            case "drone", "scenicdrone", "scenic":
                world.cameraMode = .scenicDrone
            default:
                break
            }
        }

        if let atmArg = value(after: "-demoAtmosphere")?.lowercased() {
            switch atmArg {
            case "goldencoast", "golden": world.setAtmosphereOverride(.goldenCoast)
            case "crispmorning", "morning": world.setAtmosphereOverride(.crispMorning)
            case "redwoodmist", "mist": world.setAtmosphereOverride(.redwoodMist)
            case "sunsetridge", "sunset": world.setAtmosphereOverride(.sunsetRidge)
            default: break
            }
        }

        if let pipArg = value(after: "-demoShowPiP")?.lowercased() {
            cockpitUI.showPiP = (pipArg == "true" || pipArg == "1")
        }

        if let pacerArg = value(after: "-demoPacer")?.lowercased() {
            world.showPacer = (pacerArg == "true" || pacerArg == "1")
        }

        if let presetArg = value(after: "-demoCameraPreset")?.lowercased() {
            switch presetArg {
            case "street3d": cockpitUI.mapCameraPreset = .street3D
            case "lowaero": cockpitUI.mapCameraPreset = .lowAero
            case "chase3d": cockpitUI.mapCameraPreset = .chase3D
            case "overview": cockpitUI.mapCameraPreset = .overview
            default: break
            }
        }
    }

    // MARK: - HUD Pills

    private func turnCalloutPill(turn: UpcomingTurnSummary) -> some View {
        let roundedMeters = max(10, Int((turn.distanceMeters / 5.0).rounded()) * 5)
        let accent: Color = abs(turn.deltaHeadingDegrees) >= 95 ? .orange : .cyan
        return HStack(spacing: 6) {
            Image(systemName: turn.direction.iconName)
                .font(.caption.weight(.black))
                .foregroundStyle(accent)
            Text(turn.direction.displayLabel)
                .font(.caption2.weight(.heavy))
                .foregroundStyle(.white)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
            Text("in \(roundedMeters)m")
                .font(.caption2.weight(.bold).monospacedDigit())
                .foregroundStyle(accent)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().stroke(accent.opacity(0.55), lineWidth: 1.1))
        .shadow(color: .black.opacity(0.4), radius: 6, y: 2)
    }

    private func worldSteepPill(gradePercent: Double, distanceMeters: Double) -> some View {
        let roundedMeters = max(10, Int((distanceMeters / 5.0).rounded()) * 5)
        let accent = TrailRoute.gradeColor(for: gradePercent)
        return HStack(spacing: 5) {
            Image(systemName: "arrow.up.right")
                .font(.caption.weight(.black))
                .foregroundStyle(accent)
            Text(String(format: "%.1f%%", gradePercent))
                .font(.caption2.weight(.heavy).monospacedDigit())
                .foregroundStyle(.white)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
            Text("in \(roundedMeters)m")
                .font(.caption2.weight(.bold).monospacedDigit())
                .foregroundStyle(accent)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().stroke(accent.opacity(0.55), lineWidth: 1.1))
        .shadow(color: .black.opacity(0.4), radius: 6, y: 2)
    }

    private func landmarkBadgePill(name: String) -> some View {
        HStack(spacing: 5) {
            Image(systemName: "binoculars.fill")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(.yellow)
            Text(name)
                .font(.caption2.weight(.bold))
                .foregroundStyle(.white)
                .lineLimit(1)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().stroke(Color.yellow.opacity(0.45), lineWidth: 1))
    }

    private func pacerGapPill(gapMeters: Double) -> some View {
        let rounded = Int(gapMeters.rounded())
        let text = rounded >= 0 ? "PACER +\(rounded)m" : "PACER \(rounded)m"
        return HStack(spacing: 4) {
            Image(systemName: "figure.outdoor.cycle")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(.cyan)
            Text(text)
                .font(.system(size: 10, weight: .heavy).monospacedDigit())
                .foregroundStyle(.cyan)
                .lineLimit(1)
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 6)
        .background(Color.black.opacity(0.62), in: Capsule())
        .overlay(Capsule().stroke(Color.cyan.opacity(0.45), lineWidth: 1))
    }

    private var worldBiomePill: some View {
        HStack(spacing: 6) {
            Image(systemName: world.activeAtmosphere.iconName)
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(.yellow)
            Text(world.activeBiome.displayName.uppercased())
                .font(.system(size: 9, weight: .black))
                .foregroundStyle(.white.opacity(0.95))
                .tracking(0.5)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
            Text("•")
                .font(.system(size: 9))
                .foregroundStyle(.white.opacity(0.45))
            Text(world.cameraMode.displayName.uppercased())
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(.cyan)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
            Text("•")
                .font(.system(size: 9))
                .foregroundStyle(.white.opacity(0.45))
            Text(world.activeAtmosphere.displayName.uppercased())
                .font(.system(size: 9, weight: .semibold))
                .foregroundStyle(.white.opacity(0.82))
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(Color.black.opacity(0.66), in: Capsule())
        .overlay(Capsule().stroke(.white.opacity(0.16), lineWidth: 0.8))
    }

    private var routeCompleteBanner: some View {
        HStack(spacing: 14) {
            Image(systemName: "flag.checkered.circle.fill")
                .font(.title2)
                .foregroundStyle(.green)
            VStack(alignment: .leading, spacing: 2) {
                Text("Route Complete!")
                    .font(.headline.weight(.bold))
                Text("You reached the end of \(ride.activeRoute?.name ?? "this route").")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Button("Loop") {
                ride.continueLooping()
            }
            .buttonStyle(.bordered)
            Button("Finish") {
                ride.finishRide()
            }
            .buttonStyle(.borderedProminent)
            .tint(.green)
            .foregroundStyle(.black)
        }
        .padding(14)
        .background(Color.black.opacity(0.84), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.green.opacity(0.5), lineWidth: 1))
    }

    // MARK: - Control Dock

    private var controlDock: some View {
        HStack(spacing: 6) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    dockButton(
                        icon: ride.isPaused ? "play.fill" : "pause.fill",
                        label: ride.isPaused ? "Resume" : "Pause",
                        tint: .white,
                        help: "Pause / Resume (⌘P)"
                    ) {
                        ride.togglePause()
                    }

                    dockButton(
                        icon: ride.controlMode == .erg ? "bolt.fill" : "mountain.2.fill",
                        label: ride.controlMode.rawValue,
                        tint: ride.controlMode == .erg ? .orange : .cyan,
                        help: "Toggle SIM / ERG Mode (⌘E)"
                    ) {
                        ride.toggleControlMode()
                    }

                    if ride.controlMode == .erg {
                        HStack(spacing: 4) {
                            dockIconOnly("minus", help: "Decrease ERG target by 5W (⌘[)") { ride.adjustERG(deltaWatts: -5) }
                            Text(ride.workoutProgress.map { "\($0.targetWatts)W" } ?? "\(ride.manualERGTargetWatts)W")
                                .font(.caption.weight(.bold).monospacedDigit())
                                .foregroundStyle(.orange)
                                .frame(minWidth: 42)
                            dockIconOnly("plus", help: "Increase ERG target by 5W (⌘])") { ride.adjustERG(deltaWatts: 5) }
                            if ride.activeWorkout != nil {
                                dockIconOnly("forward.end.fill", help: "Skip workout step (⌥⌘→)") { ride.skipWorkoutStep() }
                            }
                        }
                        .padding(.horizontal, 6)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.10), in: Capsule())
                    }

                    // 1-tap primary mode toggle: 3D World <-> 3D Map
                    dockButton(
                        icon: cockpitUI.viewMode.iconName,
                        label: cockpitUI.viewMode.shortLabel,
                        tint: cockpitUI.viewMode == .world3D ? .cyan : .white,
                        help: "Toggle 3D World / 3D Map (⌘M)"
                    ) {
                        withAnimation(.spring(duration: 0.3)) {
                            cockpitUI.toggleViewMode()
                        }
                    }

                    // Camera preset cycle
                    if cockpitUI.viewMode == .world3D {
                        dockButton(
                            icon: world.cameraMode.iconName,
                            label: world.cameraMode.shortLabel,
                            tint: .white,
                            help: "Cycle 3D World camera (⌘K)"
                        ) {
                            world.cameraMode = world.cameraMode.next
                        }

                        dockButton(
                            icon: world.activeAtmosphere.iconName,
                            label: world.activeAtmosphere.shortLabel,
                            tint: .yellow,
                            help: "Cycle lighting & atmosphere (⌘L)"
                        ) {
                            world.setAtmosphereOverride(world.activeAtmosphere.next)
                        }

                        dockButton(
                            icon: "figure.outdoor.cycle",
                            label: "Pacer",
                            tint: world.showPacer ? .cyan : .white,
                            help: "Toggle Virtual Pacer (⌥⌘G)"
                        ) {
                            world.showPacer.toggle()
                        }
                    } else {
                        dockButton(
                            icon: cockpitUI.mapCameraPreset.iconName,
                            label: cockpitUI.mapCameraPreset.rawValue,
                            tint: .white,
                            help: "Cycle 3D Map camera (⌘K)"
                        ) {
                            cockpitUI.cycleMapCamera()
                        }

                        dockButton(
                            icon: "globe.americas.fill",
                            label: cockpitUI.mapStyle.rawValue,
                            tint: .white,
                            help: "Cycle Map style (⌘L)"
                        ) {
                            cockpitUI.cycleMapStyle()
                        }
                    }

                    dockButton(
                        icon: "pip.fill",
                        label: "PiP",
                        tint: cockpitUI.showPiP ? .cyan : .white,
                        help: "Toggle Picture-in-Picture (⌥⌘P)"
                    ) {
                        withAnimation(.spring(duration: 0.25)) {
                            cockpitUI.showPiP.toggle()
                        }
                    }

                    if ride.usedSimulator {
                        dockButton(
                            icon: "slider.horizontal.3",
                            label: "Sim",
                            tint: cockpitUI.showSimulatorDrawer ? .cyan : .white,
                            help: "Toggle Virtual Bike Simulator (⌥⌘S)"
                        ) {
                            withAnimation(.spring(duration: 0.25)) {
                                cockpitUI.showSimulatorDrawer.toggle()
                            }
                        }
                    }
                }
            }

            Button {
                cockpitUI.showEndConfirmation = true
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "stop.fill")
                        .font(.caption2.weight(.bold))
                    Text("End")
                        .font(.caption.weight(.bold))
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Color.red.opacity(0.88), in: Capsule())
                .foregroundStyle(.white)
            }
            .buttonStyle(.plain)
            .help("Finish & Save Ride (⇧⌘E)")
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 7)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().stroke(.white.opacity(0.14), lineWidth: 1))
    }

    private func dockButton(
        icon: String,
        label: String,
        tint: Color,
        help: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption2.weight(.bold))
                Text(label)
                    .font(.caption2.weight(.semibold))
                    .lineLimit(1)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 7)
            .background(Color.white.opacity(0.10), in: Capsule())
            .foregroundStyle(tint)
        }
        .buttonStyle(.plain)
        .help(help)
    }

    private func dockIconOnly(_ icon: String, help: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.caption.weight(.bold))
                .frame(width: 28, height: 28)
                .background(Color.white.opacity(0.14), in: Circle())
                .foregroundStyle(.white)
        }
        .buttonStyle(.plain)
        .help(help)
    }
}

/// Compact floating 3D World PiP shown when riding in 3D Map-First mode; tap to swap back to fullscreen 3D World.
private struct World3DPiPView: View {
    @ObservedObject var controller: World3DController
    let position: RoutePosition?
    let isActiveRendering: Bool
    let onSwapToWorld: () -> Void
    let onClose: () -> Void

    @State private var isExpanded: Bool = false

    private var cardWidth: CGFloat { isExpanded ? 310 : 210 }
    private var cardHeight: CGFloat { isExpanded ? 190 : 132 }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Image(systemName: "cube.transparent.fill")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.cyan)
                Text("3D WORLD")
                    .font(.system(size: 9, weight: .heavy))
                    .foregroundStyle(.white.opacity(0.92))
                    .tracking(0.5)
                Spacer()
                Button(action: onSwapToWorld) {
                    Text("Swap")
                        .font(.system(size: 8, weight: .black))
                        .foregroundStyle(.black)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.cyan, in: Capsule())
                }
                .buttonStyle(.plain)
                .help("Swap to fullscreen 3D World (⌘M)")
                Button {
                    withAnimation(.spring(duration: 0.25)) {
                        isExpanded.toggle()
                    }
                } label: {
                    Image(systemName: isExpanded ? "arrow.down.right.and.arrow.up.left" : "plus.magnifyingglass")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.white.opacity(0.8))
                }
                .buttonStyle(.plain)
                .help(isExpanded ? "Shrink 3D World PiP" : "Expand 3D World PiP")
                Button(action: onClose) {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(.white.opacity(0.7))
                }
                .buttonStyle(.plain)
                .help("Hide 3D World PiP (⌥⌘P)")
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 6)
            .background(Color.black.opacity(0.84))

            World3DMetalView(
                controller: controller,
                isActiveRendering: isActiveRendering
            )
            .frame(width: cardWidth, height: cardHeight)
            .allowsHitTesting(false)
            .overlay(alignment: .bottomLeading) {
                if let position {
                    CompassGradeChip(
                        headingDegrees: position.headingDegrees,
                        gradePercent: position.gradePercent
                    )
                    .padding(6)
                }
            }
            .contentShape(Rectangle())
            .onTapGesture(perform: onSwapToWorld)
        }
        .frame(width: cardWidth)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color.cyan.opacity(0.45), lineWidth: 1.2)
        )
        .shadow(color: .black.opacity(0.55), radius: 14, y: 6)
    }
}
