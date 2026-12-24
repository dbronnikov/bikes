import SwiftUI
import MapKit
import UniformTypeIdentifiers

struct RouteBrowserView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var bluetooth: BluetoothManager
    @EnvironmentObject private var simulator: BikeSimulator
    @EnvironmentObject private var bridge: BikeComputerBridge
    @EnvironmentObject private var historyStore: RideHistoryStore

    @State private var cameraPosition: MapCameraPosition = .region(
        MKCoordinateRegion(
            center: CLLocationCoordinate2D(latitude: 37.64, longitude: -122.24),
            span: MKCoordinateSpan(latitudeDelta: 0.85, longitudeDelta: 1.05)
        )
    )
    @State private var selectedRegion: RouteRegionGroup = .all
    @State private var selectedDifficulty: RouteDifficulty?
    @State private var searchText: String = ""
    @State private var isImportingRoute = false
    @State private var showStravaRoutesSheet = false
    @State private var importError: String?

    private var availableRegions: [RouteRegionGroup] {
        var list: [RouteRegionGroup] = [.all, .sfMarin, .peninsula, .southBay, .eastBay]
        if !historyStore.customRoutes.isEmpty {
            list.append(.custom)
        }
        return list
    }

    private var filteredRoutes: [TrailRoute] {
        appState.allRoutes.filter { route in
            if selectedRegion != .all && route.regionGroup != selectedRegion {
                return false
            }
            if let diff = selectedDifficulty, route.difficulty != diff {
                return false
            }
            if !searchText.isEmpty {
                let q = searchText.lowercased()
                return route.name.lowercased().contains(q)
                    || route.region.lowercased().contains(q)
                    || route.subtitle.lowercased().contains(q)
            }
            return true
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // Sensor readiness + route count bar
                    sensorStatusBar
                        .padding(.horizontal)

                    // Interactive Bay Area 3D Map Header
                    Map(position: $cameraPosition) {
                        ForEach(filteredRoutes) { route in
                            MapPolyline(coordinates: route.coordinates)
                                .stroke(route.difficulty.color.opacity(0.9), lineWidth: 3.5)

                            Annotation(route.name, coordinate: route.startCoordinate) {
                                Button {
                                    appState.routeToLaunch = route
                                    appState.preselectedWorkoutForLaunch = nil
                                } label: {
                                    ZStack {
                                        Circle()
                                            .fill(route.difficulty.color)
                                            .frame(width: 22, height: 22)
                                            .shadow(color: route.difficulty.color.opacity(0.65), radius: 6)
                                        Image(systemName: "bicycle")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundStyle(.black)
                                    }
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .mapStyle(.hybrid(elevation: .realistic))
                    .frame(height: 250)
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .stroke(.white.opacity(0.12), lineWidth: 1)
                    )
                    .overlay(alignment: .topLeading) {
                        HStack(spacing: 6) {
                            Image(systemName: "mountain.2.fill")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(.green)
                            Text("\(filteredRoutes.count) of \(appState.allRoutes.count) Routes • USGS 3DEP 1m LiDAR")
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(.white)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(Color.black.opacity(0.75), in: Capsule())
                        .padding(12)
                    }
                    .padding(.horizontal)

                    // Region filter chips
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 9) {
                            ForEach(availableRegions) { region in
                                let isSel = selectedRegion == region
                                Button {
                                    selectedRegion = region
                                    focusMapOnFiltered()
                                } label: {
                                    Text(region.rawValue)
                                        .font(.caption.weight(.bold))
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 7)
                                        .background(isSel ? Color.cyan : Color.white.opacity(0.08), in: Capsule())
                                        .foregroundStyle(isSel ? .black : .white.opacity(0.88))
                                }
                                .buttonStyle(.plain)
                            }

                            Divider().frame(height: 18).background(Color.white.opacity(0.2))

                            ForEach(RouteDifficulty.allCases, id: \.self) { diff in
                                filterChip(
                                    title: diff.displayName,
                                    isSelected: selectedDifficulty == diff,
                                    color: diff.color
                                ) {
                                    selectedDifficulty = (selectedDifficulty == diff) ? nil : diff
                                }
                            }
                        }
                        .padding(.horizontal)
                    }

                    // Route cards grid (2 roomy columns on iPad portrait, 3 on landscape, 1 on iPhone)
                    LazyVGrid(
                        columns: [GridItem(.adaptive(minimum: 380, maximum: 560), spacing: 16)],
                        spacing: 16
                    ) {
                        ForEach(filteredRoutes) { route in
                            RouteCardView(
                                route: route,
                                profile: appState.profile,
                                onDelete: route.isCustom ? {
                                    historyStore.deleteCustomRoute(id: route.id)
                                } : nil
                            ) {
                                appState.routeToLaunch = route
                                appState.preselectedWorkoutForLaunch = nil
                            }
                            .contextMenu {
                                if route.isCustom {
                                    Button(role: .destructive) {
                                        historyStore.deleteCustomRoute(id: route.id)
                                    } label: {
                                        Label("Delete Custom Route", systemImage: "trash")
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal)
                    .padding(.bottom, 24)
                }
                .padding(.top, 8)
            }
            .background(
                LinearGradient(
                    colors: [Color(red: 0.04, green: 0.06, blue: 0.11), Color.black],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            )
            .navigationTitle("Bay Area Routes")
            .searchable(text: $searchText, prompt: "Search \(appState.allRoutes.count) Bay Area routes…")
            .toolbar {
                ToolbarItemGroup(placement: .platformTrailing) {
                    Button {
                        showStravaRoutesSheet = true
                    } label: {
                        Label("Strava Routes", systemImage: "flame.fill")
                    }
                    .tint(.orange)
                    .help("Import Route from Strava")

                    Button {
                        isImportingRoute = true
                    } label: {
                        Label("Import GPX / FIT", systemImage: "square.and.arrow.down")
                    }
                    .help("Import GPX / FIT Route (⌘I)")
                }
            }
            .sheet(isPresented: $showStravaRoutesSheet) {
                StravaRoutesImportSheet { importedRoute in
                    cameraPosition = .region(importedRoute.boundingRegion)
                    appState.routeToLaunch = importedRoute
                }
            }
            .fileImporter(
                isPresented: $isImportingRoute,
                allowedContentTypes: [
                    UTType(filenameExtension: "gpx") ?? .xml,
                    UTType(filenameExtension: "fit") ?? .data,
                    .xml
                ],
                allowsMultipleSelection: false
            ) { result in
                handleFileImport(result)
            }
            .onAppear {
                if appState.requestRouteImport {
                    appState.requestRouteImport = false
                    isImportingRoute = true
                }
            }
            .onChange(of: appState.requestRouteImport) { _, shouldImport in
                if shouldImport {
                    appState.requestRouteImport = false
                    isImportingRoute = true
                }
            }
            .alert("Route Import Failed", isPresented: Binding(
                get: { importError != nil },
                set: { if !$0 { importError = nil } }
            )) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(importError ?? "")
            }
            #if !os(macOS)
            .sheet(item: $appState.routeToLaunch) { route in
                RouteLaunchSheet(
                    route: route,
                    initialWorkout: appState.preselectedWorkoutForLaunch
                )
            }
            #endif
        }
    }

    private func focusMapOnFiltered() {
        let routes = filteredRoutes
        guard !routes.isEmpty else { return }
        if selectedRegion == .all {
            cameraPosition = .region(
                MKCoordinateRegion(
                    center: CLLocationCoordinate2D(latitude: 37.64, longitude: -122.24),
                    span: MKCoordinateSpan(latitudeDelta: 0.85, longitudeDelta: 1.05)
                )
            )
            return
        }
        var minLat = 90.0, maxLat = -90.0, minLon = 180.0, maxLon = -180.0
        for r in routes {
            for p in r.points {
                minLat = min(minLat, p.latitude)
                maxLat = max(maxLat, p.latitude)
                minLon = min(minLon, p.longitude)
                maxLon = max(maxLon, p.longitude)
            }
        }
        cameraPosition = .region(
            MKCoordinateRegion(
                center: CLLocationCoordinate2D(latitude: (minLat + maxLat) / 2, longitude: (minLon + maxLon) / 2),
                span: MKCoordinateSpan(
                    latitudeDelta: max((maxLat - minLat) * 1.4, 0.08),
                    longitudeDelta: max((maxLon - minLon) * 1.4, 0.08)
                )
            )
        )
    }

    private var sensorStatusBar: some View {
        Button {
            appState.selectedTab = 3
        } label: {
            HStack(spacing: 10) {
                if bluetooth.hasAnyPowerSource {
                    Label(
                        bluetooth.primaryDeviceInfo?.name ?? bluetooth.powerSourceLabel,
                        systemImage: bluetooth.primaryDeviceInfo?.category.iconName ?? "bicycle"
                    )
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.green)
                    .lineLimit(1)

                    let proto = bluetooth.activeProtocolBadge
                    if !proto.isEmpty {
                        let protoColor = ProtocolBadgeView.badgeColor(forLabel: proto)
                        Text(proto)
                            .font(.system(size: 9, weight: .black))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(protoColor.opacity(0.22), in: Capsule())
                            .foregroundStyle(protoColor)
                    }
                } else if simulator.isEnabled {
                    Label("Virtual Simulator Ready", systemImage: "sparkles")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.cyan)
                } else {
                    Label("No Sensor Connected", systemImage: "antenna.radiowaves.left.and.right.slash")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.orange)
                }

                Spacer()

                if bridge.isEnabled && bridge.state.isActive {
                    Label("BRIDGE", systemImage: "antenna.radiowaves.left.and.right")
                        .font(.system(size: 9, weight: .black))
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.cyan.opacity(0.22), in: Capsule())
                        .foregroundStyle(.cyan)
                }

                if let hr = bluetooth.heartRateBPM {
                    Label("\(hr) bpm", systemImage: "heart.fill")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.pink)
                } else if bluetooth.hrmState.isConnected {
                    Label("HRM", systemImage: "heart.fill")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.pink)
                }

                Text("Sensors")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                Image(systemName: "chevron.right")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(.white.opacity(0.08), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }

    private func filterChip(title: String, isSelected: Bool, color: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(isSelected ? color.opacity(0.24) : Color.white.opacity(0.07), in: Capsule())
                .overlay(Capsule().stroke(isSelected ? color : Color.white.opacity(0.12), lineWidth: 1))
                .foregroundStyle(isSelected ? color : .white.opacity(0.8))
        }
        .buttonStyle(.plain)
    }

    private func handleFileImport(_ result: Result<[URL], Error>) {
        do {
            guard let url = try result.get().first else { return }
            let route = try appState.importRouteFile(url: url)
            cameraPosition = .region(route.boundingRegion)
        } catch {
            importError = error.localizedDescription
        }
    }
}
