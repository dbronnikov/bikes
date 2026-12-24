import SwiftUI
#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

enum StravaDeepLinkHelper {
    @MainActor
    static func openLeaderboard(segmentId: Int64) {
        let appURL = SegmentEngine.stravaLeaderboardAppURL(segmentId: segmentId)
        let webURL = SegmentEngine.stravaLeaderboardWebURL(segmentId: segmentId)

        #if canImport(UIKit)
        guard let appURL else {
            if let webURL { UIApplication.shared.open(webURL) }
            return
        }
        UIApplication.shared.open(appURL, options: [:]) { success in
            if !success, let webURL {
                DispatchQueue.main.async {
                    UIApplication.shared.open(webURL, options: [:], completionHandler: nil)
                }
            }
        }
        #elseif canImport(AppKit)
        if let appURL, NSWorkspace.shared.open(appURL) {
            return
        }
        if let webURL {
            NSWorkspace.shared.open(webURL)
        }
        #endif
    }
}

struct SegmentClimbBadge: View {
    let category: Int
    let label: String

    private var color: Color {
        switch category {
        case 5: return .red
        case 4: return .orange
        case 3: return Color(red: 1.0, green: 0.62, blue: 0.15)
        case 2: return .yellow
        case 1: return .green
        default: return .cyan
        }
    }

    var body: some View {
        Text(label.uppercased())
            .font(.system(size: 9, weight: .black))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(color.opacity(0.22), in: Capsule())
            .overlay(Capsule().stroke(color.opacity(0.55), lineWidth: 0.8))
            .foregroundStyle(color)
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
    }
}

struct SegmentHUDView: View {
    let phase: SegmentLivePhase
    let profile: RiderProfile

    var body: some View {
        switch phase {
        case .idle:
            EmptyView()
        case .approaching(let segment, let distanceToStartMeters):
            approachingCard(segment: segment, distanceToStartMeters: distanceToStartMeters)
        case .active(
            let segment,
            let elapsedSeconds,
            let remainingMeters,
            let progressFraction,
            let ghostState,
            let estimatedFinishSeconds,
            let requiredWattsToBeatGhost
        ):
            activeCard(
                segment: segment,
                elapsedSeconds: elapsedSeconds,
                remainingMeters: remainingMeters,
                progressFraction: progressFraction,
                ghostState: ghostState,
                estimatedFinishSeconds: estimatedFinishSeconds,
                requiredWattsToBeatGhost: requiredWattsToBeatGhost
            )
        case .completed(let effort):
            completedCard(effort: effort)
        }
    }

    private func approachingCard(segment: RouteSegment, distanceToStartMeters: Double) -> some View {
        let distRounded = max(5, Int((distanceToStartMeters / 5.0).rounded()) * 5)
        return VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Label("SEGMENT AHEAD", systemImage: "flag.fill")
                    .font(.system(size: 10, weight: .black))
                    .foregroundStyle(.orange)
                    .tracking(0.6)
                SegmentClimbBadge(category: segment.climbCategory, label: segment.climbCategoryBadge)
                Spacer()
                Text("IN \(distRounded)m")
                    .font(.system(size: 12, weight: .black, design: .rounded).monospacedDigit())
                    .padding(.horizontal, 8)
                    .padding(.vertical, 2)
                    .background(Color.orange.opacity(0.24), in: Capsule())
                    .foregroundStyle(.orange)
            }

            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(segment.name)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Spacer()
                Text("\(profile.formatDistance(segment.distanceMeters, decimals: 1)) • \(String(format: "%.1f%%", segment.averageGradePercent))")
                    .font(.caption2.weight(.semibold).monospacedDigit())
                    .foregroundStyle(.white.opacity(0.78))
                    .lineLimit(1)
            }

            if segment.prElapsedSeconds != nil || segment.komElapsedSeconds != nil || segment.komDisplayText != nil {
                HStack(spacing: 12) {
                    if let pr = segment.prElapsedSeconds {
                        benchmarkTag(label: "PR", value: RideRecord.formatDuration(pr), color: .cyan)
                    }
                    if let kom = segment.komDisplayText ?? segment.komElapsedSeconds.map(RideRecord.formatDuration) {
                        benchmarkTag(label: "KOM", value: kom, color: .yellow)
                    }
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: 520)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .background(Color.black.opacity(0.45), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color.orange.opacity(0.55), lineWidth: 1.2)
        )
        .shadow(color: .black.opacity(0.45), radius: 10, y: 4)
    }

    private func activeCard(
        segment: RouteSegment,
        elapsedSeconds: Double,
        remainingMeters: Double,
        progressFraction: Double,
        ghostState: GhostLiveState?,
        estimatedFinishSeconds: Double,
        requiredWattsToBeatGhost: Int?
    ) -> some View {
        let clamped = max(0.0, min(1.0, progressFraction))
        let remainingLabel = remainingMeters >= 1000
            ? "\(profile.formatDistance(remainingMeters, decimals: 2)) left"
            : "\(Int(max(0, remainingMeters).rounded()))m left"
        let accent: Color = {
            if let g = ghostState {
                return g.isAhead ? Color(red: 0.22, green: 0.92, blue: 0.52) : Color(red: 0.78, green: 0.45, blue: 1.0)
            }
            return .cyan
        }()

        return VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 8) {
                HStack(spacing: 5) {
                    Circle()
                        .fill(accent)
                        .frame(width: 7, height: 7)
                    Text(segment.name)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                }
                SegmentClimbBadge(category: segment.climbCategory, label: segment.climbCategoryBadge)
                Spacer()
                Text(RideRecord.formatDuration(elapsedSeconds))
                    .font(.system(size: 16, weight: .black, design: .rounded).monospacedDigit())
                    .foregroundStyle(.white)
            }

            // Progress bar
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.white.opacity(0.14))
                    Capsule()
                        .fill(
                            LinearGradient(
                                colors: [.cyan, accent],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                        )
                        .frame(width: max(6, geo.size.width * clamped))
                }
            }
            .frame(height: 6)

            // Bottom telemetry row
            HStack(spacing: 10) {
                Label(remainingLabel, systemImage: "flag.checkered")
                    .font(.caption2.weight(.bold).monospacedDigit())
                    .foregroundStyle(.white.opacity(0.9))
                    .lineLimit(1)

                Text("Est. \(RideRecord.formatDuration(estimatedFinishSeconds))")
                    .font(.caption2.weight(.semibold).monospacedDigit())
                    .foregroundStyle(.white.opacity(0.72))
                    .lineLimit(1)

                Spacer()

                if let reqW = requiredWattsToBeatGhost, reqW > 0 {
                    HStack(spacing: 3) {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: 9))
                        Text("Need \(reqW)W")
                            .font(.system(size: 10, weight: .heavy).monospacedDigit())
                    }
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(Color.orange.opacity(0.24), in: Capsule())
                    .foregroundStyle(.orange)
                    .lineLimit(1)
                }

                if let ghostState {
                    HStack(spacing: 4) {
                        Text(ghostState.formattedDeltaSeconds)
                            .font(.caption2.weight(.black).monospacedDigit())
                        Text(ghostState.formattedDeltaMeters)
                            .font(.system(size: 9, weight: .bold).monospacedDigit())
                            .opacity(0.88)
                    }
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(accent.opacity(0.22), in: Capsule())
                    .foregroundStyle(accent)
                    .lineLimit(1)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: 560)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .background(Color.black.opacity(0.48), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(accent.opacity(0.55), lineWidth: 1.2)
        )
        .shadow(color: .black.opacity(0.48), radius: 10, y: 4)
    }

    private func completedCard(effort: CompletedSegmentEffort) -> some View {
        let accent: Color = effort.isNewPR ? .yellow : .green
        return VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 8) {
                Label(
                    effort.isNewPR ? "NEW PR!" : "SEGMENT COMPLETE",
                    systemImage: effort.isNewPR ? "trophy.fill" : "checkmark.seal.fill"
                )
                .font(.system(size: 10, weight: .black))
                .foregroundStyle(accent)
                .tracking(0.6)

                Spacer()

                Text(effort.formattedElapsed)
                    .font(.system(size: 17, weight: .black, design: .rounded).monospacedDigit())
                    .foregroundStyle(.white)
            }

            HStack(spacing: 10) {
                Text(effort.segmentName)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Spacer()
                if let stravaId = effort.stravaSegmentId {
                    Button {
                        StravaDeepLinkHelper.openLeaderboard(segmentId: stravaId)
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "flame.fill")
                                .font(.system(size: 9))
                            Text("Leaderboard")
                                .font(.system(size: 10, weight: .bold))
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 5)
                        .background(Color.orange.opacity(0.24), in: Capsule())
                        .overlay(Capsule().stroke(Color.orange.opacity(0.55), lineWidth: 0.9))
                        .foregroundStyle(.orange)
                    }
                    .buttonStyle(.plain)
                }
            }

            HStack(spacing: 12) {
                if let dPR = effort.deltaVsPRSeconds {
                    deltaChip(label: "vs PR", deltaSeconds: dPR)
                }
                if let dKOM = effort.deltaVsKOMSeconds {
                    deltaChip(label: "vs KOM", deltaSeconds: dKOM)
                }
                if let dGhost = effort.ghostDeltaSeconds {
                    deltaChip(label: "vs Ghost", deltaSeconds: dGhost)
                }
                if let avgW = effort.averagePowerWatts {
                    benchmarkTag(label: "AVG", value: "\(avgW)W", color: .cyan)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: 540)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .background(Color.black.opacity(0.52), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(accent.opacity(0.6), lineWidth: 1.3)
        )
        .shadow(color: .black.opacity(0.5), radius: 12, y: 4)
    }

    private func benchmarkTag(label: String, value: String, color: Color) -> some View {
        HStack(spacing: 3) {
            Text(label)
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.system(size: 10, weight: .heavy).monospacedDigit())
                .foregroundStyle(color)
        }
    }

    private func deltaChip(label: String, deltaSeconds: Double) -> some View {
        let faster = deltaSeconds >= 0
        let col: Color = faster ? Color(red: 0.22, green: 0.92, blue: 0.52) : Color(red: 0.78, green: 0.45, blue: 1.0)
        return HStack(spacing: 3) {
            Text(label)
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(.secondary)
            Text(GhostLiveState.formatSignedDuration(deltaSeconds))
                .font(.system(size: 10, weight: .black).monospacedDigit())
                .foregroundStyle(col)
        }
    }
}
