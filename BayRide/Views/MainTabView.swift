#if !os(macOS)
import SwiftUI

struct MainTabView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var rideController: RideSessionController

    var body: some View {
        TabView(selection: $appState.selectedTab) {
            RouteBrowserView()
                .tabItem {
                    Label("Routes", systemImage: "map.fill")
                }
                .tag(0)

            WorkoutLibraryView()
                .tabItem {
                    Label("Workouts", systemImage: "bolt.heart.fill")
                }
                .tag(1)

            RideHistoryView()
                .tabItem {
                    Label("History", systemImage: "clock.arrow.circlepath")
                }
                .tag(2)

            SensorsAndSettingsView()
                .tabItem {
                    Label("Sensors", systemImage: "sensor.tag.radiowaves.forward.fill")
                }
                .tag(3)
        }
        .tint(Color(red: 0.0, green: 0.83, blue: 1.0))
        .fullScreenCover(isPresented: Binding(
            get: { rideController.isActiveRidePresented },
            set: { if !$0 { rideController.dismissRide() } }
        )) {
            RideCockpitView()
                .onAppear {
                    IdleSleepGuard.shared.acquire()
                }
                .onDisappear {
                    IdleSleepGuard.shared.release()
                }
        }
    }
}
#endif
