import SwiftUI

struct RouteLaunchSheet: View {
    let route: TrailRoute
    let initialWorkout: StructuredWorkout?

    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var bluetooth: BluetoothManager
    @EnvironmentObject private var simulator: BikeSimulator
    @EnvironmentObject private var bridge: BikeComputerBridge
    @EnvironmentObject private var strava: StravaService

    @State private var selectedWorkout: StructuredWorkout?
    @State private var selectedGhost: GhostTrack?
    @State private var routeSegments: [RouteSegment] = []
    @State private var isLoadingSegmentDetails = false
    @State private var togglingStarId: Int64?
    #if os(iOS)
    @State private var exportedCourseURL: URL?
    @State private var showCourseShareSheet = false
    #endif
    @State private var exportError: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    // Header summary
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 8) {
                            Text(route.region.uppercased())
                                .font(.caption.weight(.bold))
                                .foregroundStyle(.cyan)
                            Text(route.elevationSource ?? route.elevationBadge)
                                .font(.caption2.weight(.bold))
                                .padding(.horizontal, 7)
                                .padding(.vertical, 2)
                                .background(Color.green.opacity(0.22), in: Capsule())
                                .foregroundStyle(.green)
                        }
                        Text(route.name)
                            .font(.title2.weight(.bold))
                        Text(route.description)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }

                    // Key route metrics
                    HStack(spacing: 12) {
                        metricBox(title: "Distance", value: appState.profile.formatDistance(route.totalDistanceMeters, decimals: 1))
                        metricBox(title: "Gain", value: appState.profile.formatElevation(route.totalElevationGainMeters))
                        metricBox(title: "Max Grade", value: String(format: "%.1f%%", route.maxGradePercent))
                    }

                    // Elevation preview
                    ElevationSparklineCanvas(bins: RouteEngine.resampleElevationProfile(for: route, bins: 80))
                        .frame(height: 92)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                    // Hardware readiness card
                    hardwareReadinessCard

                    // Segments on This Route card
                    segmentsOnRouteCard

                    // Ghost Racer Picker
                    GhostPickerSection(
                        route: route,
                        segments: routeSegments,
                        selectedGhost: $selectedGhost
                    )

                    // Export FIT Course for Bike Computer
                    Button {
                        exportFITCourse()
                    } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "arrow.up.doc.fill")
                                .foregroundStyle(.orange)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Export .FIT Course (Bike Computer)")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.white)
                                Text("Send to Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo & more")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "square.and.arrow.up")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(.orange)
                        }
                        .padding(14)
                        .background(Color.orange.opacity(0.10), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(Color.orange.opacity(0.28), lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)

                    // Ride mode picker: Free Ride (SIM) vs Structured Workout (ERG)
                    VStack(alignment: .leading, spacing: 10) {
                        Text("RIDE TYPE")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(.secondary)
                            .tracking(0.8)

                        modeOptionRow(
                            title: "Free Ride (SIM Mode)",
                            subtitle: activeSupportsTilt
                                ? "Trainer tilt & resistance follow real road gradient & \(route.surfaceType.displayName) rolling resistance"
                                : "Resistance & speed physics follow real road gradient & \(route.surfaceType.displayName) surface",
                            icon: "mountain.2.fill",
                            color: .cyan,
                            isSelected: selectedWorkout == nil
                        ) {
                            selectedWorkout = nil
                        }

                        ForEach(WorkoutLibrary.builtInWorkouts) { workout in
                            modeOptionRow(
                                title: workout.name,
                                subtitle: "\(workout.formattedDuration) • ~\(workout.estimatedTSS(ftp: appState.profile.ftpWatts)) TSS • ERG Mode",
                                icon: "bolt.fill",
                                color: .orange,
                                isSelected: selectedWorkout?.id == workout.id
                            ) {
                                selectedWorkout = workout
                            }
                        }
                    }

                    // Start CTA
                    Button {
                        let w = selectedWorkout
                        let ghost = selectedGhost
                        let segs = routeSegments
                        dismiss()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
                            appState.launchRide(route: route, workout: w, ghost: ghost, segments: segs)
                        }
                    } label: {
                        HStack {
                            Image(systemName: "play.fill")
                            Text(startButtonLabel)
                                .fontWeight(.bold)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 16)
                        .background(
                            LinearGradient(
                                colors: [Color(red: 0.0, green: 0.83, blue: 1.0), Color(red: 0.0, green: 0.56, blue: 1.0)],
                                startPoint: .leading,
                                endPoint: .trailing
                            ),
                            in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                        )
                        .foregroundStyle(.black)
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 4)
                }
                .padding()
            }
            .background(Color(red: 0.06, green: 0.08, blue: 0.13).ignoresSafeArea())
            .navigationTitle("Ride Setup")
            .inlineNavigationBarTitleDisplayMode()
            .toolbar {
                ToolbarItem(placement: .platformLeading) {
                    Button("Cancel") { dismiss() }
                }
            }
            .onAppear {
                selectedWorkout = initialWorkout
                routeSegments = appState.segments(for: route)
                if bluetooth.hasAnyPowerSource && !bluetooth.isScanning {
                    simulator.isEnabled = false
                }
            }
            .task {
                await enrichSegmentsFromStrava()
            }
            #if os(iOS)
            .sheet(isPresented: $showCourseShareSheet) {
                if let exportedCourseURL {
                    ShareSheet(items: [exportedCourseURL])
                }
            }
            #endif
            .alert("Course Export Failed", isPresented: Binding(
                get: { exportError != nil },
                set: { if !$0 { exportError = nil } }
            )) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(exportError ?? "")
            }
        }
        #if os(macOS)
        .frame(minWidth: 560, minHeight: 620)
        #endif
    }

    private var startButtonLabel: String {
        if selectedWorkout != nil {
            return selectedGhost != nil ? "Start ERG Workout vs Ghost" : "Start ERG Workout"
        }
        return selectedGhost != nil ? "Start Ride vs Ghost" : "Start Free Ride"
    }

    private var segmentsOnRouteCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("SEGMENTS ON THIS ROUTE", systemImage: "flag.fill")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(.orange)
                    .tracking(0.8)
                Spacer()
                if isLoadingSegmentDetails {
                    ProgressView()
                        .controlSize(.small)
                } else if !routeSegments.isEmpty {
                    Text("\(routeSegments.count)")
                        .font(.caption2.weight(.black).monospacedDigit())
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(Color.orange.opacity(0.22), in: Capsule())
                        .foregroundStyle(.orange)
                }
            }

            if !strava.isConnected {
                HStack(spacing: 8) {
                    Image(systemName: "flame")
                        .font(.caption)
                        .foregroundStyle(.orange)
                    Text("Connect Strava in Settings to sync starred segments, PRs, KOM/QOM benchmarks, and live effort ghosts.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                .padding(9)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.orange.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else if strava.needsScopeUpgrade {
                HStack(spacing: 8) {
                    Image(systemName: "lock.shield")
                        .font(.caption)
                        .foregroundStyle(.orange)
                    Text("Upgrade Strava permissions in Settings to load starred segments & route benchmarks.")
                        .font(.caption2)
                        .foregroundStyle(.orange)
                }
                .padding(9)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.orange.opacity(0.10), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else if !strava.isSubscriber {
                HStack(spacing: 8) {
                    Image(systemName: "info.circle")
                        .font(.caption)
                        .foregroundStyle(.cyan)
                    Text("Strava Subscriber-only effort streams unavailable — PR/KOM physics pacers still work.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                .padding(9)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.cyan.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            if routeSegments.isEmpty {
                Text("No bundled or starred segments matched on this route yet.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(routeSegments) { segment in
                    segmentRow(segment)
                }
            }
        }
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(Color.white.opacity(0.08), lineWidth: 1)
        )
    }

    private func segmentRow(_ segment: RouteSegment) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .center, spacing: 8) {
                Text(segment.name)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                SegmentClimbBadge(category: segment.climbCategory, label: segment.climbCategoryBadge)
                Spacer()

                if strava.isConnected, let stravaId = segment.stravaSegmentId {
                    Button {
                        Task { await toggleStar(segment: segment, stravaId: stravaId) }
                    } label: {
                        if togglingStarId == stravaId {
                            ProgressView().controlSize(.mini)
                        } else {
                            Image(systemName: segment.isStarred ? "star.fill" : "star")
                                .font(.caption)
                                .foregroundStyle(segment.isStarred ? .yellow : .secondary)
                        }
                    }
                    .buttonStyle(.plain)
                    .disabled(togglingStarId != nil)
                }
            }

            HStack(spacing: 10) {
                Text(appState.profile.formatDistance(segment.distanceMeters, decimals: 1))
                Text(String(format: "%.1f%% avg", segment.averageGradePercent))
                Text("+\(appState.profile.formatElevation(segment.elevationGainMeters))")
                if let count = segment.effortCount {
                    Text("\(count) effort\(count == 1 ? "" : "s")")
                }
            }
            .font(.caption2.monospacedDigit())
            .foregroundStyle(.secondary)

            HStack(spacing: 10) {
                if let pr = segment.prElapsedSeconds {
                    segmentBenchmarkPill("PR", RideRecord.formatDuration(pr), .cyan)
                }
                if let kom = segment.komDisplayText ?? segment.komElapsedSeconds.map(RideRecord.formatDuration) {
                    segmentBenchmarkPill("KOM", kom, .yellow)
                }
                if let qom = segment.qomDisplayText ?? segment.qomElapsedSeconds.map(RideRecord.formatDuration) {
                    segmentBenchmarkPill("QOM", qom, .pink)
                }
                Spacer()
                if let stravaId = segment.stravaSegmentId {
                    Button {
                        StravaDeepLinkHelper.openLeaderboard(segmentId: stravaId)
                    } label: {
                        HStack(spacing: 3) {
                            Image(systemName: "flame.fill")
                                .font(.system(size: 9))
                            Text("Leaderboard")
                                .font(.system(size: 10, weight: .bold))
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.orange.opacity(0.20), in: Capsule())
                        .foregroundStyle(.orange)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(10)
        .background(Color.black.opacity(0.26), in: RoundedRectangle(cornerRadius: 11, style: .continuous))
    }

    private func segmentBenchmarkPill(_ label: String, _ value: String, _ color: Color) -> some View {
        HStack(spacing: 3) {
            Text(label)
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.system(size: 10, weight: .bold).monospacedDigit())
                .foregroundStyle(color)
        }
    }

    private func enrichSegmentsFromStrava() async {
        guard strava.isConnected, !strava.needsScopeUpgrade else { return }
        let linked = routeSegments.filter { $0.stravaSegmentId != nil }
        guard !linked.isEmpty else { return }
        isLoadingSegmentDetails = true
        defer { isLoadingSegmentDetails = false }

        var updated = routeSegments
        for i in updated.indices {
            guard let stravaId = updated[i].stravaSegmentId else { continue }
            if let detail = try? await strava.fetchSegmentDetail(id: stravaId) {
                updated[i] = SegmentEngine.enrich(updated[i], with: detail)
            }
        }
        routeSegments = updated
    }

    private func toggleStar(segment: RouteSegment, stravaId: Int64) async {
        togglingStarId = stravaId
        defer { togglingStarId = nil }
        do {
            let detail = try await strava.setSegmentStarred(id: stravaId, starred: !segment.isStarred)
            if let idx = routeSegments.firstIndex(where: { $0.id == segment.id }) {
                routeSegments[idx] = SegmentEngine.enrich(routeSegments[idx], with: detail)
            }
        } catch {
            exportError = error.localizedDescription
        }
    }

    private var activeSupportsTilt: Bool {
        simulator.isEnabled || !bluetooth.hasAnyPowerSource
            ? simulator.activePreset.supportsTilt
            : bluetooth.supportsPhysicalTilt
    }

    private var hardwareReadinessCard: some View {
        let hasPower = bluetooth.hasAnyPowerSource
        let usingSim = simulator.isEnabled || !hasPower
        let titleText = usingSim
            ? "Simulator: \(simulator.activePreset.name)"
            : (bluetooth.primaryDeviceInfo?.name ?? bluetooth.powerSourceLabel)
        let protocolLabel = usingSim ? "SIM" : bluetooth.activeProtocolBadge
        let protocolColor = ProtocolBadgeView.badgeColor(forLabel: protocolLabel)

        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("HARDWARE & MODE")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(.secondary)
                    .tracking(0.8)
                Spacer()
                Text(protocolLabel)
                    .font(.system(size: 10, weight: .black))
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(protocolColor.opacity(0.24), in: Capsule())
                    .foregroundStyle(protocolColor)
            }

            HStack {
                Image(systemName: hasPower && !simulator.isEnabled ? "checkmark.circle.fill" : "sparkles")
                    .foregroundStyle(hasPower && !simulator.isEnabled ? .green : .cyan)
                VStack(alignment: .leading, spacing: 2) {
                    Text(titleText)
                        .font(.subheadline.weight(.semibold))
                    Text(hardwareSubtitle(usingSim: usingSim))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Toggle("Sim", isOn: $simulator.isEnabled)
                    .labelsHidden()
            }

            // Connected sensor chips (power source, HRM, CSC, Bridge)
            HStack(spacing: 8) {
                if hasPower {
                    Label(bluetooth.powerSourceLabel, systemImage: "bolt.fill")
                        .font(.system(size: 10, weight: .semibold))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Color.green.opacity(0.16), in: Capsule())
                        .foregroundStyle(.green)
                }
                if let hr = bluetooth.heartRateBPM {
                    Label("\(hr) bpm", systemImage: "heart.fill")
                        .font(.system(size: 10, weight: .semibold).monospacedDigit())
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Color.pink.opacity(0.18), in: Capsule())
                        .foregroundStyle(.pink)
                } else if bluetooth.connectedDevices[.heartRateMonitor] != nil {
                    Label("HRM Ready", systemImage: "heart.fill")
                        .font(.system(size: 10, weight: .semibold))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Color.pink.opacity(0.18), in: Capsule())
                        .foregroundStyle(.pink)
                }
                if bridge.isEnabled && bridge.state.isActive {
                    Label("BRIDGE", systemImage: "antenna.radiowaves.left.and.right")
                        .font(.system(size: 10, weight: .bold))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Color.cyan.opacity(0.18), in: Capsule())
                        .foregroundStyle(.cyan)
                }
            }

            if hasPower && simulator.isEnabled {
                Text("Tip: Turn Sim off to ride directly with your connected sensors.")
                    .font(.caption2)
                    .foregroundStyle(.orange)
            }
        }
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func hardwareSubtitle(usingSim: Bool) -> String {
        if usingSim {
            let preset = simulator.activePreset
            if preset.supportsTilt {
                return "Simulating power, cadence, HR & tilt (\(Int(preset.minGradePercent))% to +\(Int(preset.maxGradePercent))%)"
            }
            return "Simulating \(preset.manufacturer) \(preset.model) telemetry"
        }
        if bluetooth.supportsPhysicalTilt {
            return "Live tilt (\(Int(bluetooth.activeMinGradePercent))% to +\(Int(bluetooth.activeMaxGradePercent))%) & road resistance active"
        }
        if bluetooth.powerSourceLabel.localizedCaseInsensitiveContains("virtual") {
            return "Classic trainer Virtual Power from wheel speed sensor"
        }
        if bluetooth.connectedDevices[.controllableTrainer] != nil {
            return "Live controllable trainer resistance & telemetry active"
        }
        return "Live power sensor telemetry active"
    }

    private func exportFITCourse() {
        do {
            let data = FITFileEncoder.encodeCourse(route: route)
            let safeName = route.name
                .replacingOccurrences(of: " ", with: "_")
                .components(separatedBy: CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "_-")).inverted)
                .joined()
            let fileName = (safeName.isEmpty ? "BayRide_Course" : safeName) + ".fit"
            let url = FileManager.default.temporaryDirectory.appendingPathComponent(fileName)
            try data.write(to: url, options: .atomic)
            #if os(macOS)
            _ = try PlatformFileExport.saveFile(from: url, suggestedFileName: url.lastPathComponent)
            #else
            exportedCourseURL = url
            showCourseShareSheet = true
            #endif
        } catch {
            exportError = error.localizedDescription
        }
    }

    private func metricBox(title: String, value: String) -> some View {
        VStack(spacing: 4) {
            Text(title.uppercased())
                .font(.caption2.weight(.bold))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.headline.monospacedDigit())
                .foregroundStyle(.white)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func modeOptionRow(
        title: String,
        subtitle: String,
        icon: String,
        color: Color,
        isSelected: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.headline)
                    .foregroundStyle(color)
                    .frame(width: 34, height: 34)
                    .background(color.opacity(0.16), in: RoundedRectangle(cornerRadius: 10))
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
                Spacer()
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(isSelected ? .cyan : .secondary)
                    .font(.title3)
            }
            .padding(12)
            .background(isSelected ? Color.cyan.opacity(0.12) : Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(isSelected ? Color.cyan : Color.white.opacity(0.08), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}
