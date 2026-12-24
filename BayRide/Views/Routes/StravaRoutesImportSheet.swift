import SwiftUI

struct StravaRoutesImportSheet: View {
    let onImported: (TrailRoute) -> Void

    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var strava: StravaService

    @State private var routes: [StravaRouteSummary] = []
    @State private var isLoading = false
    @State private var importingRouteId: Int64?
    @State private var isUpgradingScope = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            Group {
                if !strava.isConnected {
                    notConnectedState
                } else if strava.needsScopeUpgrade {
                    upgradeScopeState
                } else if isLoading && routes.isEmpty {
                    VStack(spacing: 12) {
                        ProgressView()
                        Text("Loading your Strava routes…")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if routes.isEmpty {
                    ContentUnavailableView(
                        "No Strava Routes Found",
                        systemImage: "map",
                        description: Text(emptyRoutesHint)
                    )
                } else {
                    List {
                        if let errorMessage {
                            Section {
                                Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                                    .font(.caption)
                                    .foregroundStyle(.orange)
                            }
                        }
                        ForEach(routes) { route in
                            stravaRouteRow(route)
                        }
                    }
                    .platformInsetGroupedListStyle()
                    .scrollContentBackground(.hidden)
                    .refreshable {
                        await loadRoutes(forceRefresh: true)
                    }
                }
            }
            .background(
                LinearGradient(
                    colors: [Color(red: 0.04, green: 0.06, blue: 0.11), Color.black],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            )
            .navigationTitle("Strava Routes")
            .inlineNavigationBarTitleDisplayMode()
            .toolbar {
                ToolbarItem(placement: .platformLeading) {
                    Button("Close") { dismiss() }
                }
                if strava.isConnected && !strava.needsScopeUpgrade {
                    ToolbarItem(placement: .platformTrailing) {
                        Button {
                            Task { await loadRoutes(forceRefresh: true) }
                        } label: {
                            Image(systemName: "arrow.clockwise")
                        }
                        .disabled(isLoading)
                    }
                }
            }
            .task {
                if strava.isConnected && !strava.needsScopeUpgrade {
                    routes = strava.stravaRoutes
                    await loadRoutes(forceRefresh: false)
                }
            }
        }
        #if os(macOS)
        .frame(minWidth: 560, minHeight: 620)
        #endif
    }

    private var emptyRoutesHint: String {
        #if os(macOS)
        "Create or star a route on Strava, then click Refresh."
        #else
        "Create or star a route on Strava, then pull to refresh."
        #endif
    }

    private var notConnectedState: some View {
        VStack(spacing: 16) {
            Image(systemName: "flame.fill")
                .font(.system(size: 44))
                .foregroundStyle(.orange)
            Text("Connect Strava")
                .font(.title3.weight(.bold))
            Text("Sign in to Strava in Sensors & Settings to browse and import your saved routes with matched segments.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)
            Button {
                dismiss()
                appState.selectedTab = 3
            } label: {
                Text("Open Settings")
                    .fontWeight(.bold)
                    .padding(.horizontal, 24)
                    .padding(.vertical, 12)
                    .background(Color.orange, in: Capsule())
                    .foregroundStyle(.black)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var upgradeScopeState: some View {
        VStack(spacing: 16) {
            Image(systemName: "lock.shield.fill")
                .font(.system(size: 44))
                .foregroundStyle(.orange)
            Text("Upgrade Permissions")
                .font(.title3.weight(.bold))
            Text("Your current Strava connection needs updated scopes to read your routes and starred segments.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)
            if let errorMessage {
                Text(errorMessage)
                    .font(.caption)
                    .foregroundStyle(.orange)
                    .padding(.horizontal, 24)
            }
            Button {
                Task { await performScopeUpgrade() }
            } label: {
                HStack(spacing: 8) {
                    if isUpgradingScope { ProgressView().tint(.black) }
                    Text("Upgrade Permissions for Segments & Routes")
                        .fontWeight(.bold)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 12)
                .background(Color.orange, in: Capsule())
                .foregroundStyle(.black)
            }
            .disabled(isUpgradingScope)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func stravaRouteRow(_ route: StravaRouteSummary) -> some View {
        let isImporting = importingRouteId == route.id
        let segCount = route.segments?.count ?? 0

        return HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(Color.orange.opacity(0.18))
                    .frame(width: 40, height: 40)
                Image(systemName: "flame.fill")
                    .foregroundStyle(.orange)
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(route.name)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .lineLimit(1)

                HStack(spacing: 10) {
                    if let dist = route.distance {
                        Label(appState.profile.formatDistance(dist, decimals: 1), systemImage: "point.topleft.down.curvedto.point.bottomright.up")
                    }
                    if let elev = route.elevation_gain {
                        Label(appState.profile.formatElevation(elev), systemImage: "mountain.2.fill")
                    }
                }
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)

                if segCount > 0 {
                    Label("\(segCount) matched segment\(segCount == 1 ? "" : "s")", systemImage: "flag.fill")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.cyan)
                }
            }

            Spacer()

            Button {
                Task { await importRoute(route.id) }
            } label: {
                if isImporting {
                    ProgressView()
                        .controlSize(.small)
                } else {
                    Text("Import")
                        .font(.caption.weight(.bold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(Color.cyan, in: Capsule())
                        .foregroundStyle(.black)
                }
            }
            .buttonStyle(.plain)
            .disabled(importingRouteId != nil)
        }
        .padding(.vertical, 4)
    }

    private func loadRoutes(forceRefresh: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            routes = try await strava.fetchAthleteRoutes(forceRefresh: forceRefresh)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func performScopeUpgrade() async {
        isUpgradingScope = true
        errorMessage = nil
        defer { isUpgradingScope = false }
        do {
            try await strava.upgradeScope()
            await loadRoutes(forceRefresh: true)
        } catch StravaError.cancelled {
            return
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func importRoute(_ id: Int64) async {
        importingRouteId = id
        errorMessage = nil
        defer { importingRouteId = nil }
        do {
            let imported = try await appState.importStravaRoute(id: id)
            dismiss()
            onImported(imported)
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
