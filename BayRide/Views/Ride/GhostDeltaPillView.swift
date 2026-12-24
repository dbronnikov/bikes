import SwiftUI

struct GhostDeltaPillView: View {
    let ghost: GhostTrack
    let state: GhostLiveState

    private var accentColor: Color {
        state.isAhead
            ? Color(red: 0.22, green: 0.92, blue: 0.52)
            : Color(red: 0.78, green: 0.45, blue: 1.0)
    }

    private var secondaryTint: Color {
        state.isAhead ? .green : .orange
    }

    var body: some View {
        HStack(spacing: 8) {
            ZStack {
                Circle()
                    .fill(Color(red: 0.72, green: 0.36, blue: 1.0).opacity(0.26))
                    .frame(width: 22, height: 22)
                Image(systemName: ghost.source.iconName)
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(Color(red: 0.85, green: 0.58, blue: 1.0))
            }

            VStack(alignment: .leading, spacing: 0) {
                Text(ghost.name)
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.white.opacity(0.92))
                    .lineLimit(1)
                Text("Est. \(RideRecord.formatDuration(state.estimatedFinishSeconds))")
                    .font(.system(size: 9, weight: .medium).monospacedDigit())
                    .foregroundStyle(.white.opacity(0.65))
                    .lineLimit(1)
            }

            Divider()
                .frame(height: 20)
                .background(Color.white.opacity(0.2))

            VStack(alignment: .trailing, spacing: 0) {
                Text(state.formattedDeltaSeconds)
                    .font(.system(size: 12, weight: .black, design: .rounded).monospacedDigit())
                    .foregroundStyle(accentColor)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                Text(state.formattedDeltaMeters)
                    .font(.system(size: 9, weight: .bold).monospacedDigit())
                    .foregroundStyle(secondaryTint.opacity(0.92))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .background(Color.black.opacity(0.45), in: Capsule())
        .overlay(
            Capsule()
                .stroke(accentColor.opacity(0.62), lineWidth: 1.2)
        )
        .shadow(color: accentColor.opacity(0.22), radius: 8, y: 2)
    }
}
