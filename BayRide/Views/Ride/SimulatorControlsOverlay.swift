import SwiftUI

struct SimulatorControlsOverlay: View {
    @EnvironmentObject private var simulator: BikeSimulator
    let onClose: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("VIRTUAL BIKE SIMULATOR", systemImage: "sparkles")
                    .font(.caption2.weight(.heavy))
                    .foregroundStyle(.cyan)
                    .tracking(0.6)
                Spacer()
                Button(action: onClose) {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
                .help("Hide Simulator Controls (⌥⌘S)")
            }

            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Power: \(Int(simulator.targetSimulatedPowerWatts)) W")
                        .font(.caption.weight(.bold).monospacedDigit())
                    Slider(value: $simulator.targetSimulatedPowerWatts, in: 0...600, step: 5)
                        .tint(.cyan)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text("Cadence: \(Int(simulator.targetSimulatedCadenceRPM)) rpm")
                        .font(.caption.weight(.bold).monospacedDigit())
                    Slider(value: $simulator.targetSimulatedCadenceRPM, in: 45...120, step: 1)
                        .tint(.green)
                }
            }

            HStack(spacing: 8) {
                presetButton("Coast 0W", watts: 0, cadence: 0, color: .gray)
                presetButton("Z2 180W", watts: 180, cadence: 85, color: .blue)
                presetButton("Tempo 240W", watts: 240, cadence: 88, color: .green)
                presetButton("Thresh 290W", watts: 290, cadence: 90, color: .yellow)
                presetButton("Sprint 450W", watts: 450, cadence: 102, color: .red)
            }
        }
        .padding(14)
        .background(Color.black.opacity(0.84), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color.cyan.opacity(0.45), lineWidth: 1)
        )
    }

    private func presetButton(_ title: String, watts: Double, cadence: Double, color: Color) -> some View {
        Button {
            simulator.applyPreset(watts: watts, cadence: cadence)
        } label: {
            Text(title)
                .font(.caption2.weight(.bold))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 6)
                .background(color.opacity(0.22), in: RoundedRectangle(cornerRadius: 8))
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(color.opacity(0.5), lineWidth: 1))
                .foregroundStyle(.white)
        }
        .buttonStyle(.plain)
    }
}
