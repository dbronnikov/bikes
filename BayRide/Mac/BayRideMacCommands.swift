#if os(macOS)
import SwiftUI

@MainActor
enum BayRideMacCommandActions {
    static func toggleControlMode(rideController: RideSessionController) {
        rideController.toggleControlMode()
    }

    static func requestFinishRide(cockpitUI: CockpitUIState) {
        cockpitUI.showEndConfirmation = true
    }

    static func cycleCamera(
        cockpitUI: CockpitUIState,
        worldController: World3DController
    ) {
        if cockpitUI.viewMode == .world3D {
            worldController.cameraMode = worldController.cameraMode.next
        } else {
            cockpitUI.cycleMapCamera()
        }
    }

    static func cycleAtmosphereOrMapStyle(
        cockpitUI: CockpitUIState,
        worldController: World3DController
    ) {
        if cockpitUI.viewMode == .world3D {
            worldController.setAtmosphereOverride(worldController.activeAtmosphere.next)
        } else {
            cockpitUI.cycleMapStyle()
        }
    }
}

struct BayRideMacCommands: Commands {
    @ObservedObject var appState: AppState
    @ObservedObject private var rideController: RideSessionController
    @ObservedObject private var worldController: World3DController
    @ObservedObject private var cockpitUI: CockpitUIState

    init(appState: AppState) {
        self._appState = ObservedObject(wrappedValue: appState)
        self._rideController = ObservedObject(wrappedValue: appState.rideController)
        self._worldController = ObservedObject(wrappedValue: appState.worldController)
        self._cockpitUI = ObservedObject(wrappedValue: appState.cockpitUI)
    }

    var body: some Commands {
        // MARK: File
        CommandGroup(after: .newItem) {
            Divider()
            Button("Import GPX / FIT Route…") {
                appState.selectedTab = 0
                appState.requestRouteImport = true
            }
            .keyboardShortcut("i", modifiers: .command)
        }

        // MARK: Navigate
        CommandMenu("Navigate") {
            Button("Routes") {
                appState.selectedTab = 0
            }
            .keyboardShortcut("1", modifiers: .command)

            Button("Workouts") {
                appState.selectedTab = 1
            }
            .keyboardShortcut("2", modifiers: .command)

            Button("History") {
                appState.selectedTab = 2
            }
            .keyboardShortcut("3", modifiers: .command)

            Button("Sensors & Settings") {
                appState.selectedTab = 3
            }
            .keyboardShortcut("4", modifiers: .command)

            Button("Supported Devices") {
                appState.selectedTab = 4
            }
            .keyboardShortcut("5", modifiers: .command)
        }

        // MARK: Ride
        CommandMenu("Ride") {
            let isRiding = rideController.isActiveRidePresented

            Button(rideController.isPaused ? "Resume Ride" : "Pause Ride") {
                rideController.togglePause()
            }
            .keyboardShortcut("p", modifiers: .command)
            .disabled(!isRiding)

            Button(rideController.controlMode == .sim ? "Switch to ERG Mode" : "Switch to SIM Mode") {
                BayRideMacCommandActions.toggleControlMode(rideController: rideController)
            }
            .keyboardShortcut("e", modifiers: .command)
            .disabled(!isRiding)

            Button("ERG Target +5 W") {
                rideController.adjustERG(deltaWatts: 5)
            }
            .keyboardShortcut("]", modifiers: .command)
            .disabled(!isRiding)

            Button("ERG Target −5 W") {
                rideController.adjustERG(deltaWatts: -5)
            }
            .keyboardShortcut("[", modifiers: .command)
            .disabled(!isRiding)

            Button("Skip Interval") {
                rideController.skipWorkoutStep()
            }
            .keyboardShortcut(.rightArrow, modifiers: [.option, .command])
            .disabled(!isRiding || rideController.activeWorkout == nil)

            if isRiding && rideController.usedSimulator {
                Divider()
                Section("Simulator Effort") {
                    Button("Coast (0 W)") {
                        appState.simulator.applyPreset(watts: 0, cadence: 0)
                    }
                    Button("Z2 Endurance (180 W)") {
                        appState.simulator.applyPreset(watts: 180, cadence: 85)
                    }
                    Button("Tempo (240 W)") {
                        appState.simulator.applyPreset(watts: 240, cadence: 88)
                    }
                    Button("Threshold (290 W)") {
                        appState.simulator.applyPreset(watts: 290, cadence: 90)
                    }
                    Button("Sprint (450 W)") {
                        appState.simulator.applyPreset(watts: 450, cadence: 105)
                    }
                }
            }

            Divider()

            Button("Finish Ride…") {
                BayRideMacCommandActions.requestFinishRide(cockpitUI: cockpitUI)
            }
            .keyboardShortcut("e", modifiers: [.shift, .command])
            .disabled(!isRiding)
        }

        // MARK: View
        CommandGroup(after: .toolbar) {
            let isRiding = rideController.isActiveRidePresented

            Divider()

            Button("Toggle 3D World / 3D Map") {
                cockpitUI.toggleViewMode()
            }
            .keyboardShortcut("m", modifiers: .command)
            .disabled(!isRiding)

            Button("Cycle Camera") {
                BayRideMacCommandActions.cycleCamera(cockpitUI: cockpitUI, worldController: worldController)
            }
            .keyboardShortcut("k", modifiers: .command)
            .disabled(!isRiding)

            Button(cockpitUI.viewMode == .world3D ? "Cycle Atmosphere" : "Cycle Map Style") {
                BayRideMacCommandActions.cycleAtmosphereOrMapStyle(cockpitUI: cockpitUI, worldController: worldController)
            }
            .keyboardShortcut("l", modifiers: .command)
            .disabled(!isRiding)

            Button(cockpitUI.showPiP ? "Hide PiP" : "Show PiP") {
                cockpitUI.showPiP.toggle()
            }
            .keyboardShortcut("p", modifiers: [.option, .command])
            .disabled(!isRiding)

            Button(worldController.showPacer ? "Hide Virtual Pacer" : "Show Virtual Pacer") {
                worldController.showPacer.toggle()
            }
            .keyboardShortcut("g", modifiers: [.option, .command])
            .disabled(!isRiding)

            Button(cockpitUI.showSimulatorDrawer ? "Hide Simulator Controls" : "Show Simulator Controls") {
                cockpitUI.showSimulatorDrawer.toggle()
            }
            .keyboardShortcut("s", modifiers: [.option, .command])
            .disabled(!isRiding)
        }
    }
}
#endif
