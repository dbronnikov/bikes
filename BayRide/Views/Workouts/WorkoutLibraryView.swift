import SwiftUI

struct WorkoutLibraryView: View {
    @EnvironmentObject private var appState: AppState
    @State private var selectedWorkout: StructuredWorkout?

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: 320, maximum: 560), spacing: 16)],
                    spacing: 16
                ) {
                    ForEach(WorkoutLibrary.builtInWorkouts) { workout in
                        Button {
                            selectedWorkout = workout
                        } label: {
                            VStack(alignment: .leading, spacing: 12) {
                                HStack(alignment: .top) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(workout.category.uppercased())
                                            .font(.caption2.weight(.bold))
                                            .foregroundStyle(.orange)
                                            .tracking(0.8)
                                        Text(workout.name)
                                            .font(.title3.weight(.bold))
                                            .foregroundStyle(.white)
                                        Text(workout.subtitle)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    VStack(alignment: .trailing, spacing: 2) {
                                        Text(workout.formattedDuration)
                                            .font(.subheadline.weight(.bold))
                                            .foregroundStyle(.white)
                                        Text("~\(workout.estimatedTSS(ftp: appState.profile.ftpWatts)) TSS")
                                            .font(.caption2.weight(.bold))
                                            .foregroundStyle(.cyan)
                                    }
                                }

                                WorkoutProgressBarCanvas(workout: workout, elapsedSeconds: 0)
                                    .frame(height: 62)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                                HStack {
                                    Label("\(workout.steps.count) intervals", systemImage: "list.bullet")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    Label("Ride in ERG", systemImage: "play.fill")
                                        .font(.caption.weight(.bold))
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 6)
                                        .background(Color.orange.opacity(0.24), in: Capsule())
                                        .foregroundStyle(.orange)
                                }
                            }
                            .padding(16)
                            .background(Color(red: 0.09, green: 0.12, blue: 0.18), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 20, style: .continuous)
                                    .stroke(.white.opacity(0.10), lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding()
            }
            .background(
                LinearGradient(
                    colors: [Color(red: 0.04, green: 0.06, blue: 0.11), Color.black],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            )
            .navigationTitle("Structured Workouts")
            .sheet(item: $selectedWorkout) { workout in
                WorkoutRoutePickerSheet(workout: workout)
            }
        }
    }
}

private struct WorkoutRoutePickerSheet: View {
    let workout: StructuredWorkout
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var appState: AppState

    var body: some View {
        NavigationStack {
            List {
                Section {
                    WorkoutProgressBarCanvas(workout: workout, elapsedSeconds: 0)
                        .frame(height: 80)
                        .listRowInsets(EdgeInsets(top: 10, leading: 12, bottom: 10, trailing: 12))
                } header: {
                    Text("\(workout.formattedDuration) • ~\(workout.estimatedTSS(ftp: appState.profile.ftpWatts)) TSS at \(appState.profile.ftpWatts)W FTP")
                }

                Section("Choose a Bay Area Scenery Route") {
                    ForEach(appState.allRoutes) { route in
                        Button {
                            dismiss()
                            DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
                                appState.launchRide(route: route, workout: workout)
                            }
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(route.name)
                                        .font(.headline)
                                        .foregroundStyle(.white)
                                    Text("\(route.region) • \(appState.profile.formatDistance(route.totalDistanceMeters, decimals: 1))")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                Image(systemName: "play.circle.fill")
                                    .font(.title2)
                                    .foregroundStyle(.orange)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .navigationTitle(workout.name)
            .inlineNavigationBarTitleDisplayMode()
            .toolbar {
                ToolbarItem(placement: .platformLeading) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        #if os(macOS)
        .frame(minWidth: 560, minHeight: 620)
        #endif
    }
}
