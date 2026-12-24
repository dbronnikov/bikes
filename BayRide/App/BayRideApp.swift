import SwiftUI

@main
struct BayRideApp: App {
    @StateObject private var appState = AppState()

    var body: some Scene {
        WindowGroup {
            rootView
                .environmentObject(appState)
                .environmentObject(appState.bluetooth)
                .environmentObject(appState.simulator)
                .environmentObject(appState.bikeComputerBridge)
                .environmentObject(appState.rideController)
                .environmentObject(appState.worldController)
                .environmentObject(appState.healthKit)
                .environmentObject(appState.strava)
                .environmentObject(appState.historyStore)
                .environmentObject(appState.cockpitUI)
                .preferredColorScheme(.dark)
                .onOpenURL { url in
                    appState.handleIncomingFileURL(url)
                }
                .alert("Import Failed", isPresented: Binding(
                    get: { appState.importAlertMessage != nil },
                    set: { if !$0 { appState.importAlertMessage = nil } }
                )) {
                    Button("OK", role: .cancel) {}
                } message: {
                    Text(appState.importAlertMessage ?? "")
                }
        }
        #if os(macOS)
        .defaultSize(width: 1280, height: 820)
        .windowStyle(.titleBar)
        .commands {
            BayRideMacCommands(appState: appState)
        }
        #endif
    }

    @ViewBuilder
    private var rootView: some View {
        #if os(macOS)
        MacMainView()
        #else
        MainTabView()
        #endif
    }
}
