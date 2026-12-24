#if os(macOS)
import SwiftUI

struct MacMainView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var bluetooth: BluetoothManager
    @EnvironmentObject private var simulator: BikeSimulator
    @EnvironmentObject private var bridge: BikeComputerBridge
    @EnvironmentObject private var historyStore: RideHistoryStore
    @EnvironmentObject private var rideController: RideSessionController

    @State private var hasAcquiredIdleSleep = false

    var body: some View {
        ZStack {
            NavigationSplitView {
                sidebar
                    .navigationSplitViewColumnWidth(min: 220, ideal: 245, max: 290)
            } detail: {
                detailPane
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(backgroundGradient.ignoresSafeArea())
            }
            .sheet(item: $appState.routeToLaunch) { route in
                RouteLaunchSheet(
                    route: route,
                    initialWorkout: appState.preselectedWorkoutForLaunch
                )
            }

            if rideController.isActiveRidePresented {
                RideCockpitView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.black)
                    .transition(.opacity.combined(with: .scale(scale: 1.015)))
                    .zIndex(10)
            }
        }
        .frame(minWidth: 960, minHeight: 640)
        .background(backgroundGradient.ignoresSafeArea())
        .animation(.easeInOut(duration: 0.22), value: rideController.isActiveRidePresented)
        .onAppear {
            syncIdleSleepGuard(isRiding: rideController.isActiveRidePresented)
        }
        .onChange(of: rideController.isActiveRidePresented) { _, isPresented in
            syncIdleSleepGuard(isRiding: isPresented)
        }
        .onDisappear {
            syncIdleSleepGuard(isRiding: false)
        }
    }

    // MARK: - Background

    private var backgroundGradient: LinearGradient {
        LinearGradient(
            colors: [Color(red: 0.04, green: 0.06, blue: 0.11), Color.black],
            startPoint: .top,
            endPoint: .bottom
        )
    }

    // MARK: - Sidebar

    private var sidebar: some View {
        VStack(alignment: .leading, spacing: 16) {
            brandHeader
                .padding(.horizontal, 14)
                .padding(.top, 16)

            VStack(spacing: 4) {
                sidebarRow(
                    tag: 0,
                    title: "Routes",
                    systemImage: "map.fill",
                    badgeCount: appState.allRoutes.count
                )
                sidebarRow(
                    tag: 1,
                    title: "Workouts",
                    systemImage: "bolt.heart.fill",
                    badgeCount: WorkoutLibrary.builtInWorkouts.count
                )
                sidebarRow(
                    tag: 2,
                    title: "History",
                    systemImage: "clock.arrow.circlepath",
                    badgeCount: historyStore.rides.count > 0 ? historyStore.rides.count : nil
                )
                sidebarRow(
                    tag: 3,
                    title: "Sensors & Settings",
                    systemImage: "sensor.tag.radiowaves.forward.fill",
                    badgeCount: nil
                )
                sidebarRow(
                    tag: 4,
                    title: "Supported Devices",
                    systemImage: "list.bullet.rectangle.portrait.fill",
                    badgeCount: DeviceCatalog.allProfiles.count
                )
            }
            .padding(.horizontal, 10)

            Spacer()

            liveSensorStatusCard
                .padding(.horizontal, 10)
                .padding(.bottom, 12)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(
            LinearGradient(
                colors: [
                    Color(red: 0.04, green: 0.06, blue: 0.11),
                    Color(red: 0.02, green: 0.03, blue: 0.06)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()
        )
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(Color.white.opacity(0.07))
                .frame(width: 1)
                .ignoresSafeArea()
        }
    }

    private var brandHeader: some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [
                                Color(red: 0.0, green: 0.83, blue: 1.0),
                                Color(red: 0.0, green: 0.45, blue: 0.96)
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                    .frame(width: 40, height: 40)
                    .shadow(color: Color.cyan.opacity(0.35), radius: 8, y: 3)

                VStack(spacing: -2) {
                    Image(systemName: "bicycle")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(.black)
                    Image(systemName: "water.waves")
                        .font(.system(size: 9, weight: .heavy))
                        .foregroundStyle(.black.opacity(0.75))
                }
            }

            VStack(alignment: .leading, spacing: 1) {
                Text("BayRide")
                    .font(.title3.weight(.heavy))
                    .foregroundStyle(.white)
                Text("macOS Edition")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.cyan.opacity(0.88))
                    .tracking(0.4)
            }
            Spacer(minLength: 0)
        }
    }

    private func sidebarRow(
        tag: Int,
        title: String,
        systemImage: String,
        badgeCount: Int?
    ) -> some View {
        let isSelected = appState.selectedTab == tag

        return Button {
            appState.selectedTab = tag
        } label: {
            HStack(spacing: 10) {
                Image(systemName: systemImage)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(isSelected ? Color.cyan : Color.white.opacity(0.68))
                    .frame(width: 22)

                Text(title)
                    .font(.system(size: 13, weight: isSelected ? .bold : .medium))
                    .foregroundStyle(isSelected ? .white : .white.opacity(0.82))
                    .lineLimit(1)

                Spacer(minLength: 4)

                if let badgeCount {
                    Text("\(badgeCount)")
                        .font(.system(size: 10, weight: .bold).monospacedDigit())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(
                            isSelected ? Color.cyan.opacity(0.24) : Color.white.opacity(0.08),
                            in: Capsule()
                        )
                        .foregroundStyle(isSelected ? .cyan : .secondary)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(isSelected ? Color.cyan.opacity(0.14) : Color.clear)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .stroke(isSelected ? Color.cyan.opacity(0.32) : Color.clear, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
        .help("\(title) (⌘\(tag + 1))")
    }

    private var liveSensorStatusCard: some View {
        Button {
            appState.selectedTab = 3
        } label: {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    if bluetooth.hasAnyPowerSource {
                        Image(systemName: bluetooth.primaryDeviceInfo?.category.iconName ?? "bicycle")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.green)
                        Text(bluetooth.primaryDeviceInfo?.name ?? bluetooth.powerSourceLabel)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                    } else if simulator.isEnabled {
                        Image(systemName: "sparkles")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.cyan)
                        Text("Virtual Simulator Ready")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                    } else {
                        Image(systemName: "antenna.radiowaves.left.and.right.slash")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.orange)
                        Text("No Sensor Connected")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 2)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.secondary)
                }

                HStack(spacing: 6) {
                    if bluetooth.hasAnyPowerSource {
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
                        Text("SIM")
                            .font(.system(size: 9, weight: .black))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.cyan.opacity(0.22), in: Capsule())
                            .foregroundStyle(.cyan)
                    }

                    if let hr = bluetooth.heartRateBPM {
                        Label("\(hr) bpm", systemImage: "heart.fill")
                            .font(.system(size: 10, weight: .semibold).monospacedDigit())
                            .foregroundStyle(.pink)
                    } else if bluetooth.hrmState.isConnected {
                        Label("HRM", systemImage: "heart.fill")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(.pink)
                    }

                    Spacer(minLength: 0)

                    if bridge.isEnabled && bridge.state.isActive {
                        Label("BRIDGE", systemImage: "antenna.radiowaves.left.and.right")
                            .font(.system(size: 9, weight: .black))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.cyan.opacity(0.22), in: Capsule())
                            .foregroundStyle(.cyan)
                    }
                }
            }
            .padding(12)
            .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(Color.white.opacity(0.09), lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .help("Open Sensors & Settings (⌘4)")
    }

    // MARK: - Detail Pane

    @ViewBuilder
    private var detailPane: some View {
        switch appState.selectedTab {
        case 0:
            RouteBrowserView()
        case 1:
            WorkoutLibraryView()
        case 2:
            RideHistoryView()
        case 3:
            SensorsAndSettingsView()
        case 4:
            NavigationStack {
                DeviceCatalogView()
            }
        default:
            RouteBrowserView()
        }
    }

    // MARK: - Idle Sleep Guard

    private func syncIdleSleepGuard(isRiding: Bool) {
        if isRiding && !hasAcquiredIdleSleep {
            IdleSleepGuard.shared.acquire()
            hasAcquiredIdleSleep = true
        } else if !isRiding && hasAcquiredIdleSleep {
            IdleSleepGuard.shared.release()
            hasAcquiredIdleSleep = false
        }
    }
}
#endif
