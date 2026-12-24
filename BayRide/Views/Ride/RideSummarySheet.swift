import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

struct RideSummarySheet: View {
    let record: RideRecord
    let onDone: () -> Void

    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var healthKit: HealthKitService
    @EnvironmentObject private var strava: StravaService
    @EnvironmentObject private var historyStore: RideHistoryStore

    @State private var storedRecord: RideRecord?
    @State private var fitData: Data?
    @State private var fitURL: URL?
    @State private var isSavingHK = false
    @State private var hkMessage: String?
    @State private var isUploadingStrava = false
    @State private var stravaMessage: String?
    @State private var exportMessage: String?
    @State private var ghostExportError: String?
    #if os(iOS)
    @State private var shareURL: URL?
    @State private var showShareSheet = false
    #endif

    private var activeRecord: RideRecord {
        storedRecord ?? record
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                // Header
                VStack(spacing: 6) {
                    Image(systemName: "trophy.fill")
                        .font(.system(size: 40))
                        .foregroundStyle(.yellow)
                    Text("Ride Complete")
                        .font(.title.weight(.bold))
                    Text(activeRecord.routeName)
                        .font(.headline)
                        .foregroundStyle(.cyan)
                    if let workout = activeRecord.workoutName {
                        Text(workout)
                            .font(.subheadline)
                            .foregroundStyle(.orange)
                    }
                    if activeRecord.usedSimulator {
                        Text("Recorded with Virtual Simulator")
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 3)
                            .background(Color.cyan.opacity(0.2), in: Capsule())
                            .foregroundStyle(.cyan)
                    }
                }
                .padding(.top, 8)

                // Key Metrics Grid
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    statTile("DURATION", activeRecord.formattedDuration)
                    statTile("DISTANCE", appState.profile.formatDistance(activeRecord.totalDistanceMeters))
                    statTile("ELEV GAIN", appState.profile.formatElevation(activeRecord.totalElevationGainMeters))
                    statTile("AVG POWER", "\(activeRecord.averagePowerWatts) W")
                    statTile("NORM POWER", "\(activeRecord.normalizedPowerWatts) W")
                    statTile("MAX POWER", "\(activeRecord.maxPowerWatts) W")
                    statTile("IF / TSS", String(format: "%.2f / %.0f", activeRecord.intensityFactor, activeRecord.tss))
                    statTile("AVG CAD", String(format: "%.0f rpm", activeRecord.averageCadenceRPM))
                    statTile("AVG HR", activeRecord.averageHeartRateBPM.map { "\($0) bpm" } ?? "--")
                    statTile("AVG SPEED", appState.profile.formatSpeed(activeRecord.averageSpeedMPS, includeUnit: true))
                    statTile("CALORIES", String(format: "%.0f kcal", activeRecord.totalCalories))
                    statTile("SAMPLES", "\(activeRecord.samples.count) s")
                }

                // Ghost Race Result card
                if let ghostSummary = activeRecord.ghostSummary {
                    ghostRaceResultCard(ghostSummary)
                }

                // Completed Segments list
                if let segments = activeRecord.completedSegments, !segments.isEmpty {
                    completedSegmentsCard(segments)
                }

                // Apple Health & Strava Upload Actions
                VStack(spacing: 12) {
                    // Apple Health Card
                    HStack {
                        Image(systemName: activeRecord.savedToHealthKit ? "checkmark.heart.fill" : "heart.fill")
                            .font(.title2)
                            .foregroundStyle(activeRecord.savedToHealthKit ? .green : .pink)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Apple Health")
                                .font(.subheadline.weight(.bold))
                            Text(hkMessage ?? (activeRecord.savedToHealthKit ? "Saved with cycling telemetry" : healthKit.statusMessage))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if isSavingHK {
                            ProgressView()
                        } else if !activeRecord.savedToHealthKit {
                            #if os(macOS)
                            if healthKit.isAvailable {
                                Button("Save") {
                                    Task { await saveToHealthKit() }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(.pink)
                            } else {
                                Text("iOS only")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(Color.white.opacity(0.06), in: Capsule())
                            }
                            #else
                            Button("Save") {
                                Task { await saveToHealthKit() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(.pink)
                            .disabled(!healthKit.isAvailable)
                            #endif
                        }
                    }
                    .padding(14)
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    // Strava Card
                    HStack {
                        Image(systemName: activeRecord.stravaActivityId != nil ? "checkmark.circle.fill" : "arrow.up.circle.fill")
                            .font(.title2)
                            .foregroundStyle(activeRecord.stravaActivityId != nil ? .green : .orange)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Strava (.FIT Upload)")
                                .font(.subheadline.weight(.bold))
                            Text(stravaMessage ?? (activeRecord.stravaActivityId != nil ? "Uploaded successfully" : strava.statusMessage))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if isUploadingStrava {
                            ProgressView()
                        } else if let actId = activeRecord.stravaActivityId,
                                  let url = URL(string: "https://www.strava.com/activities/\(actId)") {
                            Link("Open", destination: url)
                                .buttonStyle(.bordered)
                                .tint(.orange)
                        } else {
                            Button("Upload") {
                                Task { await uploadToStrava() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(.orange)
                            .disabled(!strava.isConnected)
                        }
                    }
                    .padding(14)
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    // Export .FIT Share button
                    if let url = fitURL {
                        Button {
                            #if os(macOS)
                            do {
                                if let saved = try PlatformFileExport.saveFile(from: url, suggestedFileName: url.lastPathComponent) {
                                    exportMessage = "Saved .FIT to \(saved.lastPathComponent)."
                                }
                            } catch {
                                exportMessage = "FIT export failed: \(error.localizedDescription)"
                            }
                            #else
                            shareURL = url
                            showShareSheet = true
                            #endif
                        } label: {
                            Label("Export .FIT File (\(fitData?.count ?? 0) bytes)", systemImage: "square.and.arrow.up")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
                                .foregroundStyle(.white)
                        }
                        .buttonStyle(.plain)
                    }

                    // Share Ghost (.bayride-ghost) — strictly only for local BayRide rides
                    if activeRecord.samples.count >= 2 {
                        Button {
                            exportLocalGhost()
                        } label: {
                            Label("Share Ghost (.bayride-ghost)", systemImage: "figure.outdoor.cycle")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.20), in: RoundedRectangle(cornerRadius: 14))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 14)
                                        .stroke(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.45), lineWidth: 1)
                                )
                                .foregroundStyle(Color(red: 0.88, green: 0.64, blue: 1.0))
                        }
                        .buttonStyle(.plain)
                    }

                    if let exportMessage {
                        Text(exportMessage)
                            .font(.caption2)
                            .foregroundStyle(exportMessage.contains("failed") ? .orange : .cyan)
                    }

                    if let ghostExportError {
                        Text(ghostExportError)
                            .font(.caption2)
                            .foregroundStyle(.orange)
                    }
                }
                #if os(iOS)
                .sheet(isPresented: $showShareSheet) {
                    if let shareURL {
                        ShareSheet(items: [shareURL])
                    }
                }
                #endif

                // Done button
                Button(action: onDone) {
                    Text("Done")
                        .font(.headline.weight(.bold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 15)
                        .background(Color.cyan, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                        .foregroundStyle(.black)
                }
                .buttonStyle(.plain)
            }
            .padding(24)
        }
        .frame(maxWidth: 620, maxHeight: 760)
        .background(Color(red: 0.07, green: 0.09, blue: 0.14), in: RoundedRectangle(cornerRadius: 28, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 28, style: .continuous)
                .stroke(.white.opacity(0.14), lineWidth: 1)
        )
        .padding(20)
        .onAppear {
            guard storedRecord == nil else { return }
            let saved = historyStore.saveRide(record)
            storedRecord = saved.record
            fitData = saved.fitData
            fitURL = historyStore.fitFileURL(for: saved.record)

            if appState.profile.autoSaveHealthKit && healthKit.isAvailable {
                Task { await saveToHealthKit() }
            }
            if appState.profile.autoUploadStrava && strava.isConnected {
                Task { await uploadToStrava() }
            }
        }
    }

    private func ghostRaceResultCard(_ summary: GhostRaceSummary) -> some View {
        let won = summary.didWin
        let accent: Color = won ? Color(red: 0.22, green: 0.92, blue: 0.52) : Color(red: 0.78, green: 0.45, blue: 1.0)
        return HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(accent.opacity(0.22))
                    .frame(width: 40, height: 40)
                Image(systemName: won ? "trophy.fill" : "figure.outdoor.cycle")
                    .font(.headline)
                    .foregroundStyle(accent)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(won ? "BEAT GHOST!" : "GHOST RESULT")
                    .font(.system(size: 10, weight: .black))
                    .foregroundStyle(accent)
                    .tracking(0.6)
                Text(summary.ghostName)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Text("\(summary.ghostSource.displayName) • \(RideRecord.formatDuration(summary.ghostTotalSeconds))")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                Text(summary.formattedDelta)
                    .font(.title3.weight(.black).monospacedDigit())
                    .foregroundStyle(accent)
                Text(won ? "AHEAD" : "BEHIND")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(accent.opacity(0.85))
            }
        }
        .padding(14)
        .background(accent.opacity(0.10), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(accent.opacity(0.45), lineWidth: 1)
        )
    }

    private func completedSegmentsCard(_ segments: [CompletedSegmentEffort]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("COMPLETED SEGMENTS", systemImage: "flag.checkered")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(.orange)
                    .tracking(0.8)
                Spacer()
                Text("\(segments.count)")
                    .font(.caption2.weight(.black).monospacedDigit())
                    .foregroundStyle(.orange)
            }

            ForEach(segments) { effort in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(effort.segmentName)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            if effort.isNewPR {
                                Text("PR")
                                    .font(.system(size: 9, weight: .black))
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 1)
                                    .background(Color.yellow.opacity(0.24), in: Capsule())
                                    .foregroundStyle(.yellow)
                            }
                        }
                        HStack(spacing: 10) {
                            Text(effort.formattedElapsed)
                                .font(.caption.weight(.bold).monospacedDigit())
                                .foregroundStyle(.cyan)
                            if let dPR = effort.deltaVsPRSeconds {
                                Text("PR \(GhostLiveState.formatSignedDuration(dPR))")
                                    .font(.caption2.weight(.bold).monospacedDigit())
                                    .foregroundStyle(dPR >= 0 ? .green : .purple)
                            }
                            if let dKOM = effort.deltaVsKOMSeconds {
                                Text("KOM \(GhostLiveState.formatSignedDuration(dKOM))")
                                    .font(.caption2.weight(.bold).monospacedDigit())
                                    .foregroundStyle(dKOM >= 0 ? .green : .orange)
                            }
                        }
                    }
                    Spacer()
                    if let stravaId = effort.stravaSegmentId {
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
                            .padding(.vertical, 5)
                            .background(Color.orange.opacity(0.20), in: Capsule())
                            .foregroundStyle(.orange)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(10)
                .background(Color.black.opacity(0.28), in: RoundedRectangle(cornerRadius: 11, style: .continuous))
            }
        }
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func exportLocalGhost() {
        ghostExportError = nil
        guard let ghost = GhostEngine.fromRideRecord(activeRecord), ghost.isExportable else {
            ghostExportError = "Not enough local telemetry samples to export a ghost."
            return
        }
        do {
            let url = try GhostFileCodec.writeTemporaryExport(ghost)
            #if os(macOS)
            if let saved = try PlatformFileExport.saveFile(from: url, suggestedFileName: url.lastPathComponent) {
                exportMessage = "Saved ghost to \(saved.lastPathComponent)."
            }
            #else
            shareURL = url
            showShareSheet = true
            #endif
        } catch {
            ghostExportError = error.localizedDescription
        }
    }

    private func statTile(_ label: String, _ value: String) -> some View {
        VStack(spacing: 4) {
            Text(label)
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.subheadline.weight(.bold).monospacedDigit())
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func saveToHealthKit() async {
        isSavingHK = true
        defer { isSavingHK = false }
        do {
            let uuid = try await healthKit.saveRide(
                activeRecord,
                includeRoute: appState.profile.attachVirtualRouteToHealthKit
            )
            var updated = activeRecord
            updated.savedToHealthKit = true
            updated.healthKitWorkoutUUID = uuid
            storedRecord = updated
            historyStore.updateRide(updated)
            hkMessage = "Saved to Apple Health!"
        } catch {
            hkMessage = error.localizedDescription
        }
    }

    private func uploadToStrava() async {
        isUploadingStrava = true
        defer { isUploadingStrava = false }
        do {
            let data = fitData ?? historyStore.fitData(for: activeRecord)
            let actId = try await strava.uploadRide(
                activeRecord,
                fitData: data,
                sportType: appState.profile.stravaSportType
            )
            var updated = activeRecord
            updated.stravaActivityId = actId
            storedRecord = updated
            historyStore.updateRide(updated)
            stravaMessage = "Uploaded! Activity #\(actId)"
        } catch {
            stravaMessage = error.localizedDescription
        }
    }
}

#if os(iOS)
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
#endif
