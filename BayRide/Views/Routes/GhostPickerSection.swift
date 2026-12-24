import SwiftUI
import UniformTypeIdentifiers

private enum GhostSelectionOption: String, CaseIterable, Identifiable {
    case off = "Off"
    case stravaPR = "My Strava PR"
    case stravaLast = "Last Strava Effort"
    case localBest = "Local Best"
    case komPacer = "KOM Pacer"
    case qomPacer = "QOM Pacer"
    case customGoal = "Custom Goal"
    case importedFile = "Import Ghost"

    var id: String { rawValue }

    var iconName: String {
        switch self {
        case .off: return "slash.circle"
        case .stravaPR: return "trophy.fill"
        case .stravaLast: return "clock.arrow.circlepath"
        case .localBest: return "bicycle"
        case .komPacer: return "crown.fill"
        case .qomPacer: return "crown"
        case .customGoal: return "slider.horizontal.3"
        case .importedFile: return "square.and.arrow.down.fill"
        }
    }
}

private enum CustomGoalMode: String, CaseIterable, Identifiable {
    case targetTime = "Target Time"
    case targetWkg = "Target W/kg"
    var id: String { rawValue }
}

struct GhostPickerSection: View {
    let route: TrailRoute
    let segments: [RouteSegment]
    @Binding var selectedGhost: GhostTrack?

    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var historyStore: RideHistoryStore
    @EnvironmentObject private var strava: StravaService

    @State private var selectedOption: GhostSelectionOption = .off
    @State private var customGoalMode: CustomGoalMode = .targetWkg
    @State private var customWkg: Double = 3.2
    @State private var customTargetMinutes: Int = 25
    @State private var customTargetSeconds: Int = 0
    @State private var importedGhost: GhostTrack?
    @State private var isImportingFile = false
    @State private var isLoadingStravaGhost = false
    @State private var statusMessage: String?
    @State private var stravaError: String?

    private var localBestGhost: GhostTrack? {
        GhostEngine.bestLocalGhost(for: route, from: historyStore.rides)
    }

    private var primarySegment: RouteSegment? {
        segments.first(where: { $0.stravaSegmentId != nil }) ?? segments.first
    }

    private var hasStravaPR: Bool {
        segments.contains { $0.prElapsedSeconds != nil && $0.stravaSegmentId != nil }
    }

    private var hasStravaSegment: Bool {
        segments.contains { $0.stravaSegmentId != nil }
    }

    private var komTargetSegment: RouteSegment? {
        segments.first(where: { $0.komElapsedSeconds != nil }) ?? primarySegment
    }

    private var qomTargetSegment: RouteSegment? {
        segments.first(where: { $0.qomElapsedSeconds != nil }) ?? primarySegment
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("GHOST RACER", systemImage: "figure.outdoor.cycle")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(Color(red: 0.80, green: 0.50, blue: 1.0))
                    .tracking(0.8)
                Spacer()
                if isLoadingStravaGhost {
                    ProgressView()
                        .controlSize(.small)
                } else if let selectedGhost {
                    Text(selectedGhost.formattedTime)
                        .font(.caption2.weight(.black).monospacedDigit())
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.24), in: Capsule())
                        .foregroundStyle(Color(red: 0.85, green: 0.58, blue: 1.0))
                }
            }

            // Selectable pills grid
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    optionPill(.off, available: true)
                    if hasStravaPR || strava.isConnected {
                        optionPill(.stravaPR, available: strava.isConnected && hasStravaSegment)
                    }
                    if strava.isConnected && hasStravaSegment {
                        optionPill(.stravaLast, available: true)
                    }
                    optionPill(.localBest, available: localBestGhost != nil)
                    optionPill(.komPacer, available: true)
                    optionPill(.qomPacer, available: true)
                    optionPill(.customGoal, available: true)
                    optionPill(.importedFile, available: true)
                }
                .padding(.vertical, 2)
            }

            // Custom Goal controls
            if selectedOption == .customGoal {
                customGoalControls
            }

            // Active ghost summary card
            if let ghost = selectedGhost {
                selectedGhostSummary(ghost)
            } else if selectedOption == .localBest && localBestGhost == nil {
                infoBanner("Complete this route once in BayRide to unlock Local Best ghost.", color: .secondary)
            }

            if let stravaError {
                infoBanner(stravaError, color: .orange)
            } else if let statusMessage {
                infoBanner(statusMessage, color: .cyan)
            }
        }
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(
                    selectedGhost != nil
                        ? Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.45)
                        : Color.white.opacity(0.08),
                    lineWidth: 1
                )
        )
        .onAppear {
            if customTargetMinutes == 25 && customTargetSeconds == 0 {
                let defaultSec = max(120, Int((route.totalDistanceMeters / 6.2).rounded()))
                customTargetMinutes = defaultSec / 60
                customTargetSeconds = defaultSec % 60
            }
            if let pending = appState.pendingImportedGhost {
                importedGhost = pending
                selectedGhost = pending
                selectedOption = .importedFile
                statusMessage = "Imported \"\(pending.name)\" (\(pending.formattedTime))."
                appState.pendingImportedGhost = nil
            }
        }
        .fileImporter(
            isPresented: $isImportingFile,
            allowedContentTypes: [
                UTType(filenameExtension: "bayride-ghost") ?? .json,
                .json,
                UTType(filenameExtension: "gpx") ?? .xml,
                UTType(filenameExtension: "fit") ?? .data
            ],
            allowsMultipleSelection: false
        ) { result in
            handleGhostImport(result)
        }
    }

    private func optionPill(_ option: GhostSelectionOption, available: Bool) -> some View {
        let isSelected = selectedOption == option
        let purple = Color(red: 0.76, green: 0.44, blue: 1.0)
        return Button {
            selectOption(option)
        } label: {
            HStack(spacing: 5) {
                Image(systemName: option.iconName)
                    .font(.system(size: 10, weight: .bold))
                Text(option.rawValue)
                    .font(.caption2.weight(.bold))
                    .lineLimit(1)
            }
            .padding(.horizontal, 11)
            .padding(.vertical, 8)
            .background(
                isSelected ? purple.opacity(0.28) : Color.white.opacity(available ? 0.08 : 0.04),
                in: Capsule()
            )
            .overlay(
                Capsule()
                    .stroke(isSelected ? purple : Color.white.opacity(available ? 0.12 : 0.05), lineWidth: 1)
            )
            .foregroundStyle(isSelected ? .white : (available ? .white.opacity(0.85) : .secondary.opacity(0.6)))
        }
        .buttonStyle(.plain)
        .disabled(!available && option != .off && option != .importedFile && option != .customGoal)
    }

    private var customGoalControls: some View {
        VStack(alignment: .leading, spacing: 8) {
            Picker("Goal Type", selection: $customGoalMode) {
                ForEach(CustomGoalMode.allCases) { mode in
                    Text(mode.rawValue).tag(mode)
                }
            }
            .pickerStyle(.segmented)
            .onChange(of: customGoalMode) { _, _ in
                rebuildCustomGhost()
            }

            if customGoalMode == .targetWkg {
                VStack(alignment: .leading, spacing: 4) {
                    let estWatts = Int((customWkg * appState.profile.riderWeightKg).rounded())
                    HStack {
                        Text(String(format: "Target Power: %.2f W/kg", customWkg))
                            .font(.caption.weight(.bold).monospacedDigit())
                        Spacer()
                        Text("~\(estWatts) W")
                            .font(.caption2.weight(.bold).monospacedDigit())
                            .foregroundStyle(.cyan)
                    }
                    Slider(value: $customWkg, in: 1.5...6.5, step: 0.1)
                        .tint(Color(red: 0.78, green: 0.45, blue: 1.0))
                        .onChange(of: customWkg) { _, _ in
                            rebuildCustomGhost()
                        }
                }
            } else {
                HStack(spacing: 12) {
                    Stepper("\(customTargetMinutes) min", value: $customTargetMinutes, in: 1...300)
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .onChange(of: customTargetMinutes) { _, _ in rebuildCustomGhost() }
                    Stepper("\(customTargetSeconds) sec", value: $customTargetSeconds, in: 0...55, step: 5)
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .onChange(of: customTargetSeconds) { _, _ in rebuildCustomGhost() }
                }
            }
        }
        .padding(10)
        .background(Color.black.opacity(0.28), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func selectedGhostSummary(_ ghost: GhostTrack) -> some View {
        HStack(spacing: 10) {
            Image(systemName: ghost.source.iconName)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(Color(red: 0.85, green: 0.58, blue: 1.0))
                .frame(width: 30, height: 30)
                .background(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.22), in: RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 2) {
                Text(ghost.name)
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                HStack(spacing: 8) {
                    Text(ghost.source.displayName)
                    Text("• \(ghost.formattedTime)")
                    if let avgW = ghost.averagePowerWatts {
                        Text("• ~\(avgW) W")
                    }
                    if ghost.startOffsetMeters > 0 {
                        Text("• Segment")
                    }
                }
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)
            }
            Spacer()
            Button {
                selectedOption = .off
                selectedGhost = nil
                statusMessage = nil
                stravaError = nil
            } label: {
                Image(systemName: "xmark.circle.fill")
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(10)
        .background(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func infoBanner(_ text: String, color: Color) -> some View {
        HStack(spacing: 6) {
            Image(systemName: "info.circle.fill")
                .font(.caption2)
            Text(text)
                .font(.caption2)
        }
        .foregroundStyle(color)
    }

    private func selectOption(_ option: GhostSelectionOption) {
        selectedOption = option
        stravaError = nil
        statusMessage = nil

        switch option {
        case .off:
            selectedGhost = nil

        case .localBest:
            if let best = localBestGhost {
                selectedGhost = best
            } else {
                selectedGhost = nil
                statusMessage = "No completed local rides for this route yet."
            }

        case .komPacer:
            selectedGhost = buildBenchmarkPacer(isQOM: false)

        case .qomPacer:
            selectedGhost = buildBenchmarkPacer(isQOM: true)

        case .customGoal:
            rebuildCustomGhost()

        case .importedFile:
            if let importedGhost {
                selectedGhost = importedGhost
            }
            isImportingFile = true

        case .stravaPR:
            Task { await loadStravaGhost(usePR: true) }

        case .stravaLast:
            Task { await loadStravaGhost(usePR: false) }
        }
    }

    private func buildBenchmarkPacer(isQOM: Bool) -> GhostTrack {
        let seg = isQOM ? qomTargetSegment : komTargetSegment
        let label = isQOM ? "QOM Pacer" : "KOM Pacer"

        if let seg, let target = (isQOM ? seg.qomElapsedSeconds : seg.komElapsedSeconds), target > 10 {
            return GhostEngine.fromTargetTime(
                route: route,
                targetSeconds: target,
                profile: appState.profile,
                startDistanceMeters: seg.startDistanceMeters,
                endDistanceMeters: seg.endDistanceMeters,
                name: "\(label) (\(RideRecord.formatDuration(target)))",
                segmentId: seg.id,
                segmentName: seg.name
            )
        }

        // Fallback to realistic physics W/kg pacer on the route when KOM/QOM time isn't loaded from Strava yet
        let fallbackWkg = isQOM ? 4.3 : 5.2
        return GhostEngine.fromTargetWkg(
            route: route,
            wkg: fallbackWkg,
            profile: appState.profile,
            name: "\(label) (Est. \(String(format: "%.1f", fallbackWkg)) W/kg)"
        )
    }

    private func rebuildCustomGhost() {
        switch customGoalMode {
        case .targetWkg:
            selectedGhost = GhostEngine.fromTargetWkg(
                route: route,
                wkg: customWkg,
                profile: appState.profile,
                name: String(format: "Goal %.1f W/kg", customWkg)
            )
        case .targetTime:
            let totalSec = Double(max(60, customTargetMinutes * 60 + customTargetSeconds))
            selectedGhost = GhostEngine.fromTargetTime(
                route: route,
                targetSeconds: totalSec,
                profile: appState.profile,
                name: "Goal \(RideRecord.formatDuration(totalSec))"
            )
        }
    }

    private func loadStravaGhost(usePR: Bool) async {
        guard strava.isConnected else {
            stravaError = "Connect Strava in Settings to load effort ghosts."
            return
        }
        guard let seg = segments.first(where: { $0.stravaSegmentId != nil }),
              let stravaSegId = seg.stravaSegmentId else {
            stravaError = "No Strava-linked segment matched on this route."
            return
        }

        isLoadingStravaGhost = true
        defer { isLoadingStravaGhost = false }

        do {
            let efforts = try await strava.fetchSegmentEfforts(segmentId: stravaSegId)
            guard !efforts.isEmpty else {
                stravaError = "No Strava efforts recorded on \(seg.name) yet."
                selectedGhost = nil
                return
            }

            let chosen: StravaSegmentEffort? = usePR
                ? efforts.min(by: { $0.elapsed_time < $1.elapsed_time })
                : efforts.sorted(by: { ($0.start_date ?? "") > ($1.start_date ?? "") }).first

            guard let effort = chosen else { return }

            let track = try await strava.fetchEffortStreams(
                effortId: effort.id,
                segmentId: seg.id,
                segmentName: seg.name,
                startOffsetMeters: seg.startDistanceMeters
            )
            let labeled = GhostTrack(
                id: track.id,
                name: usePR
                    ? "My PR (\(RideRecord.formatDuration(track.totalElapsedSeconds)))"
                    : "Last Effort (\(RideRecord.formatDuration(track.totalElapsedSeconds)))",
                source: .stravaEffort,
                routeId: route.id,
                routeName: route.name,
                segmentId: seg.id,
                segmentName: seg.name,
                createdAt: track.createdAt,
                totalDistanceMeters: track.totalDistanceMeters,
                totalElapsedSeconds: track.totalElapsedSeconds,
                averagePowerWatts: track.averagePowerWatts,
                samples: track.samples,
                startOffsetMeters: seg.startDistanceMeters
            )
            selectedGhost = labeled
            statusMessage = "Loaded \(usePR ? "PR" : "last effort") stream for \(seg.name)."
        } catch StravaError.subscriptionRequired {
            if usePR, let prSec = seg.prElapsedSeconds {
                selectedGhost = GhostEngine.fromTargetTime(
                    route: route,
                    targetSeconds: prSec,
                    profile: appState.profile,
                    startDistanceMeters: seg.startDistanceMeters,
                    endDistanceMeters: seg.endDistanceMeters,
                    name: "My PR Pacer (\(RideRecord.formatDuration(prSec)))",
                    segmentId: seg.id,
                    segmentName: seg.name
                )
                stravaError = "Effort streams require Strava Subscriber — using physics pacer at your PR time."
            } else {
                stravaError = "Strava Subscriber is required for detailed effort streams."
            }
        } catch {
            stravaError = error.localizedDescription
        }
    }

    private func handleGhostImport(_ result: Result<[URL], Error>) {
        do {
            guard let url = try result.get().first else { return }
            let accessed = url.startAccessingSecurityScopedResource()
            defer { if accessed { url.stopAccessingSecurityScopedResource() } }
            let ghost = try GhostFileCodec.importGhost(url: url)
            importedGhost = ghost
            selectedGhost = ghost
            selectedOption = .importedFile
            statusMessage = "Imported \"\(ghost.name)\" (\(ghost.formattedTime))."
        } catch {
            stravaError = error.localizedDescription
        }
    }
}
