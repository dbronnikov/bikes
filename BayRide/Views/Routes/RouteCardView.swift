import SwiftUI

struct RouteCardView: View {
    let route: TrailRoute
    let profile: RiderProfile
    var onDelete: (() -> Void)? = nil
    let onRide: () -> Void

    private var profileBins: [ElevationBin] {
        RouteEngine.resampleElevationProfile(for: route, bins: 50)
    }

    var body: some View {
        Button(action: onRide) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(route.region.uppercased())
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(.cyan)
                                .tracking(0.8)
                                .lineLimit(1)
                            Text(route.elevationBadge)
                                .font(.system(size: 9, weight: .heavy))
                                .padding(.horizontal, 5)
                                .padding(.vertical, 1.5)
                                .background(Color.green.opacity(0.22), in: Capsule())
                                .foregroundStyle(.green)
                            if route.isCustom {
                                Text("GPX")
                                    .font(.caption2.weight(.bold))
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 1)
                                    .background(Color.purple.opacity(0.3), in: Capsule())
                                    .foregroundStyle(.purple)
                            }
                        }
                        Text(route.name)
                            .font(.title3.weight(.bold))
                            .foregroundStyle(.white)
                            .multilineTextAlignment(.leading)
                        Text(route.subtitle)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    HStack(spacing: 6) {
                        Text(route.difficulty.displayName)
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(route.difficulty.color.opacity(0.20), in: Capsule())
                            .overlay(Capsule().stroke(route.difficulty.color.opacity(0.6), lineWidth: 1))
                            .foregroundStyle(route.difficulty.color)

                        if route.isCustom, let onDelete {
                            Menu {
                                Button(role: .destructive, action: onDelete) {
                                    Label("Delete Custom Route", systemImage: "trash")
                                }
                            } label: {
                                Image(systemName: "ellipsis.circle.fill")
                                    .font(.subheadline)
                                    .foregroundStyle(.white.opacity(0.72))
                            }
                            .menuStyle(.borderlessButton)
                            .fixedSize()
                        }
                    }
                }

                // Grade-colored elevation sparkline
                ElevationSparklineCanvas(bins: profileBins)
                    .frame(height: 58)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                // Key stats row
                HStack(spacing: 8) {
                    statItem(label: "DISTANCE", value: profile.formatDistance(route.totalDistanceMeters, decimals: 1))
                    Spacer(minLength: 4)
                    statItem(label: "ELEV GAIN", value: profile.formatElevation(route.totalElevationGainMeters))
                    Spacer(minLength: 4)
                    statItem(label: "MAX GRADE", value: String(format: "%.1f%%", route.maxGradePercent))
                    Spacer(minLength: 4)
                    Label(route.surfaceType.shortName, systemImage: route.surfaceType.iconName)
                        .font(.caption2.weight(.semibold))
                        .lineLimit(1)
                        .fixedSize()
                        .padding(.horizontal, 8)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 8))
                        .foregroundStyle(.white.opacity(0.85))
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

    private func statItem(label: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(.secondary)
                .tracking(0.6)
            Text(value)
                .font(.subheadline.weight(.bold).monospacedDigit())
                .foregroundStyle(.white)
        }
    }
}

struct ElevationSparklineCanvas: View {
    let bins: [ElevationBin]

    var body: some View {
        Canvas { context, size in
            context.fill(
                Path(CGRect(origin: .zero, size: size)),
                with: .color(Color.black.opacity(0.35))
            )
            guard bins.count >= 2 else { return }

            let minE = bins.map(\.elevationMeters).min() ?? 0
            let maxE = bins.map(\.elevationMeters).max() ?? 1
            let spanE = max(15.0, maxE - minE)
            let topPad: CGFloat = 8
            let bottomPad: CGFloat = 4
            let usableH = size.height - topPad - bottomPad

            func point(at i: Int) -> CGPoint {
                let x = CGFloat(bins[i].fraction) * size.width
                let norm = (bins[i].elevationMeters - minE) / spanE
                let y = size.height - bottomPad - CGFloat(norm) * usableH
                return CGPoint(x: x, y: y)
            }

            // Filled translucent silhouette
            var fillPath = Path()
            fillPath.move(to: CGPoint(x: 0, y: size.height))
            for i in 0..<bins.count {
                fillPath.addLine(to: point(at: i))
            }
            fillPath.addLine(to: CGPoint(x: size.width, y: size.height))
            fillPath.closeSubpath()
            context.fill(
                fillPath,
                with: .linearGradient(
                    Gradient(colors: [Color.cyan.opacity(0.32), Color.cyan.opacity(0.04)]),
                    startPoint: CGPoint(x: 0, y: 0),
                    endPoint: CGPoint(x: 0, y: size.height)
                )
            )

            // Grade-colored crest line
            for i in 0..<(bins.count - 1) {
                var seg = Path()
                seg.move(to: point(at: i))
                seg.addLine(to: point(at: i + 1))
                let c = TrailRoute.gradeColor(for: bins[i].gradePercent)
                context.stroke(seg, with: .color(c), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
            }
        }
    }
}
