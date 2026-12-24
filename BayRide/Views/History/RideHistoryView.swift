import SwiftUI

struct RideHistoryView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var historyStore: RideHistoryStore

    var body: some View {
        NavigationStack {
            Group {
                if historyStore.rides.isEmpty {
                    ContentUnavailableView(
                        "No Rides Yet",
                        systemImage: "bicycle",
                        description: Text("Complete a Bay Area route or simulator demo ride to view stats, save to Apple Health, and upload to Strava.")
                    )
                } else {
                    List {
                        ForEach(historyStore.rides) { ride in
                            NavigationLink {
                                RideDetailView(rideId: ride.id)
                            } label: {
                                rideRow(ride)
                            }
                            .contextMenu {
                                Button(role: .destructive) {
                                    historyStore.deleteRide(id: ride.id)
                                } label: {
                                    Label("Delete Ride", systemImage: "trash")
                                }
                            }
                        }
                        .onDelete { offsets in
                            for idx in offsets {
                                historyStore.deleteRide(id: historyStore.rides[idx].id)
                            }
                        }
                    }
                    .platformInsetGroupedListStyle()
                }
            }
            .navigationTitle("Ride History")
            .background(Color.black.ignoresSafeArea())
        }
    }

    private func rideRow(_ ride: RideRecord) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(ride.routeName)
                        .font(.headline)
                    if let workout = ride.workoutName {
                        Text(workout)
                            .font(.caption)
                            .foregroundStyle(.orange)
                    }
                }
                Spacer()
                Text(ride.startDate.formatted(date: .abbreviated, time: .shortened))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            HStack(spacing: 16) {
                Label(appState.profile.formatDistance(ride.totalDistanceMeters, decimals: 1), systemImage: "point.topleft.down.curvedto.point.bottomright.up")
                Label(ride.formattedDuration, systemImage: "timer")
                Label("\(ride.averagePowerWatts)W avg", systemImage: "bolt.fill")
                    .foregroundStyle(.cyan)
                Spacer()
            }
            .font(.caption.monospacedDigit())
            .foregroundStyle(.white.opacity(0.85))

            HStack(spacing: 8) {
                syncPill(
                    label: ride.savedToHealthKit ? "Apple Health ✓" : "Health Pending",
                    color: ride.savedToHealthKit ? .green : .gray
                )
                syncPill(
                    label: ride.stravaActivityId != nil ? "Strava ✓" : "Strava Pending",
                    color: ride.stravaActivityId != nil ? .orange : .gray
                )
                if ride.usedSimulator {
                    syncPill(label: "SIM", color: .cyan)
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func syncPill(label: String, color: Color) -> some View {
        Text(label)
            .font(.system(size: 10, weight: .bold))
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(color.opacity(0.18), in: Capsule())
            .foregroundStyle(color)
    }
}
