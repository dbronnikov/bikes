import SwiftUI
import MapKit

struct RideDetailView: View {
    let rideId: UUID

    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var healthKit: HealthKitService
    @EnvironmentObject private var strava: StravaService
    @EnvironmentObject private var historyStore: RideHistoryStore

    @State private var isSavingHK = false
    @State private var isUploadingStrava = false
    @State private var statusBanner: String?
    #if os(iOS)
    @State private var showShareSheet = false
    @State private var shareURL: URL?
    #endif

    private var ride: RideRecord? {
        historyStore.rides.first { $0.id == rideId }
    }

    var body: some View {
        Group {
            if let ride {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        // Mini Route Map
                        if ride.samples.count >= 2 {
                            Map {
                                MapPolyline(coordinates: ride.samples.map {
                                    CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude)
                                })
                                .stroke(.cyan, lineWidth: 4)
                            }
                            .mapStyle(.hybrid(elevation: .realistic))
                            .frame(height: 200)
                            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                        }

                        // Stats grid
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                            detailCard("Duration", ride.formattedDuration)
                            detailCard("Distance", appState.profile.formatDistance(ride.totalDistanceMeters))
                            detailCard("Elevation Gain", appState.profile.formatElevation(ride.totalElevationGainMeters))
                            detailCard("Avg Speed", appState.profile.formatSpeed(ride.averageSpeedMPS, includeUnit: true))
                            detailCard("Avg Power", "\(ride.averagePowerWatts) W")
                            detailCard("Normalized Power", "\(ride.normalizedPowerWatts) W")
                            detailCard("Max Power", "\(ride.maxPowerWatts) W")
                            detailCard("IF / TSS", String(format: "%.2f / %.0f", ride.intensityFactor, ride.tss))
                            detailCard("Avg Cadence", String(format: "%.0f rpm", ride.averageCadenceRPM))
                            detailCard("Avg / Max HR", ride.averageHeartRateBPM.map { "\($0) / \(ride.maxHeartRateBPM ?? 0) bpm" } ?? "--")
                            detailCard("Calories", String(format: "%.0f kcal", ride.totalCalories))
                            detailCard("Source", ride.deviceDisplayLabel)
                        }

                        if let devices = ride.connectedDevices, !devices.isEmpty {
                            devicesUsedCard(devices)
                        }

                        if let ghostSummary = ride.ghostSummary {
                            ghostSummaryCard(ghostSummary)
                        }

                        if let segments = ride.completedSegments, !segments.isEmpty {
                            completedSegmentsCard(segments)
                        }

                        if let statusBanner {
                            Text(statusBanner)
                                .font(.caption.weight(.semibold))
                                .padding(12)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(Color.cyan.opacity(0.14), in: RoundedRectangle(cornerRadius: 12))
                                .foregroundStyle(.cyan)
                        }

                        // Sync & Export actions
                        VStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 4) {
                                Button {
                                    Task { await saveToHealthKit(ride) }
                                } label: {
                                    HStack {
                                        Image(systemName: ride.savedToHealthKit ? "checkmark.heart.fill" : "heart.fill")
                                        Text(ride.savedToHealthKit ? "Saved to Apple Health" : "Save to Apple Health")
                                        Spacer()
                                        if isSavingHK { ProgressView() }
                                    }
                                    .padding()
                                    .background(Color.pink.opacity(healthKit.isAvailable ? 0.20 : 0.10), in: RoundedRectangle(cornerRadius: 14))
                                    .foregroundStyle(ride.savedToHealthKit ? .green : (healthKit.isAvailable ? .pink : .secondary))
                                }
                                .buttonStyle(.plain)
                                .disabled(ride.savedToHealthKit || isSavingHK || !healthKit.isAvailable)
                                .help(healthKit.isAvailable ? "Save workout to Apple Health" : healthKit.statusMessage)

                                if !healthKit.isAvailable {
                                    Text(healthKit.statusMessage)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                        .padding(.horizontal, 4)
                                }
                            }

                            if let actId = ride.stravaActivityId,
                               let url = URL(string: "https://www.strava.com/activities/\(actId)") {
                                Link(destination: url) {
                                    HStack {
                                        Image(systemName: "checkmark.circle.fill")
                                        Text("View on Strava (#\(actId))")
                                        Spacer()
                                        Image(systemName: "arrow.up.right")
                                    }
                                    .padding()
                                    .background(Color.orange.opacity(0.22), in: RoundedRectangle(cornerRadius: 14))
                                    .foregroundStyle(.orange)
                                }
                            } else {
                                Button {
                                    Task { await uploadToStrava(ride) }
                                } label: {
                                    HStack {
                                        Image(systemName: "arrow.up.circle.fill")
                                        Text("Upload .FIT to Strava")
                                        Spacer()
                                        if isUploadingStrava { ProgressView() }
                                    }
                                    .padding()
                                    .background(Color.orange.opacity(0.20), in: RoundedRectangle(cornerRadius: 14))
                                    .foregroundStyle(.orange)
                                }
                                .buttonStyle(.plain)
                                .disabled(isUploadingStrava || !strava.isConnected)
                            }

                            Button {
                                guard let url = historyStore.fitFileURL(for: ride) else { return }
                                #if os(macOS)
                                do {
                                    if let saved = try PlatformFileExport.saveFile(from: url, suggestedFileName: url.lastPathComponent) {
                                        statusBanner = "Exported .FIT file to \(saved.lastPathComponent)."
                                    }
                                } catch {
                                    statusBanner = "FIT export error: \(error.localizedDescription)"
                                }
                                #else
                                shareURL = url
                                showShareSheet = true
                                #endif
                            } label: {
                                HStack {
                                    Image(systemName: "square.and.arrow.up")
                                    Text("Export .FIT File")
                                    Spacer()
                                }
                                .padding()
                                .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
                                .foregroundStyle(.white)
                            }
                            .buttonStyle(.plain)

                            if ride.samples.count >= 2 {
                                Button {
                                    exportLocalGhost(ride)
                                } label: {
                                    HStack {
                                        Image(systemName: "figure.outdoor.cycle")
                                        Text("Share Ghost (.bayride-ghost)")
                                        Spacer()
                                    }
                                    .padding()
                                    .background(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.20), in: RoundedRectangle(cornerRadius: 14))
                                    .foregroundStyle(Color(red: 0.88, green: 0.64, blue: 1.0))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        #if os(iOS)
                        .sheet(isPresented: $showShareSheet) {
                            if let shareURL { ShareSheet(items: [shareURL]) }
                        }
                        #endif
                    }
                    .padding()
                }
                .navigationTitle(ride.routeName)
                .inlineNavigationBarTitleDisplayMode()
            } else {
                Text("Ride not found.")
            }
        }
        .background(Color.black.ignoresSafeArea())
    }

    private func ghostSummaryCard(_ summary: GhostRaceSummary) -> some View {
        let won = summary.didWin
        let accent: Color = won ? Color(red: 0.22, green: 0.92, blue: 0.52) : Color(red: 0.78, green: 0.45, blue: 1.0)
        return HStack(spacing: 12) {
            Image(systemName: won ? "trophy.fill" : "figure.outdoor.cycle")
                .font(.title3)
                .foregroundStyle(accent)
            VStack(alignment: .leading, spacing: 2) {
                Text(won ? "BEAT GHOST" : "GHOST RESULT")
                    .font(.caption2.weight(.black))
                    .foregroundStyle(accent)
                    .tracking(0.6)
                Text(summary.ghostName)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                Text("\(summary.ghostSource.displayName) • \(RideRecord.formatDuration(summary.ghostTotalSeconds))")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Text(summary.formattedDelta)
                .font(.title3.weight(.black).monospacedDigit())
                .foregroundStyle(accent)
        }
        .padding(14)
        .background(accent.opacity(0.10), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(accent.opacity(0.42), lineWidth: 1)
        )
    }

    private func completedSegmentsCard(_ segments: [CompletedSegmentEffort]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("COMPLETED SEGMENTS")
                .font(.caption2.weight(.bold))
                .foregroundStyle(.orange)
                .tracking(0.8)

            ForEach(segments) { effort in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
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
                .padding(.vertical, 3)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func exportLocalGhost(_ ride: RideRecord) {
        guard let ghost = GhostEngine.fromRideRecord(ride), ghost.isExportable else {
            statusBanner = "Not enough local telemetry samples to export a ghost."
            return
        }
        do {
            let url = try GhostFileCodec.writeTemporaryExport(ghost)
            #if os(macOS)
            if let saved = try PlatformFileExport.saveFile(from: url, suggestedFileName: url.lastPathComponent) {
                statusBanner = "Exported ghost to \(saved.lastPathComponent)."
            }
            #else
            shareURL = url
            showShareSheet = true
            #endif
        } catch {
            statusBanner = "Ghost export error: \(error.localizedDescription)"
        }
    }

    private func devicesUsedCard(_ devices: [RecordedDeviceMetadata]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("DEVICES USED")
                .font(.caption2.weight(.bold))
                .foregroundStyle(.secondary)
                .tracking(0.8)

            ForEach(devices) { device in
                HStack(spacing: 10) {
                    Image(systemName: device.category.iconName)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.cyan)
                        .frame(width: 30, height: 30)
                        .background(Color.cyan.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))

                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(device.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            ProtocolBadgeView(protocolKind: device.protocolUsed, compact: true)
                        }
                        let details = [device.manufacturer, device.model].compactMap { $0 }.filter { !$0.isEmpty }
                        if !details.isEmpty {
                            Text(details.joined(separator: " • "))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                    }

                    Spacer()

                    if let battery = device.batteryPercent {
                        Label("\(battery)%", systemImage: Self.batterySymbol(for: battery))
                            .font(.caption2.weight(.semibold).monospacedDigit())
                            .foregroundStyle(battery <= 15 ? .red : .secondary)
                    }
                }
                .padding(.vertical, 2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private static func batterySymbol(for percent: Int) -> String {
        switch percent {
        case 0...10: return "battery.0"
        case 11...35: return "battery.25"
        case 36...60: return "battery.50"
        case 61...85: return "battery.75"
        default: return "battery.100"
        }
    }

    private func detailCard(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title.uppercased())
                .font(.caption2.weight(.bold))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.headline.monospacedDigit())
                .foregroundStyle(.white)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func saveToHealthKit(_ ride: RideRecord) async {
        isSavingHK = true
        defer { isSavingHK = false }
        do {
            let uuid = try await healthKit.saveRide(
                ride,
                includeRoute: appState.profile.attachVirtualRouteToHealthKit
            )
            var updated = ride
            updated.savedToHealthKit = true
            updated.healthKitWorkoutUUID = uuid
            historyStore.updateRide(updated)
            statusBanner = "Saved to Apple Health successfully."
        } catch {
            statusBanner = "Apple Health error: \(error.localizedDescription)"
        }
    }

    private func uploadToStrava(_ ride: RideRecord) async {
        isUploadingStrava = true
        defer { isUploadingStrava = false }
        do {
            let data = historyStore.fitData(for: ride)
            let actId = try await strava.uploadRide(
                ride,
                fitData: data,
                sportType: appState.profile.stravaSportType
            )
            var updated = ride
            updated.stravaActivityId = actId
            historyStore.updateRide(updated)
            statusBanner = "Uploaded to Strava (Activity #\(actId))."
        } catch {
            statusBanner = "Strava error: \(error.localizedDescription)"
        }
    }
}
