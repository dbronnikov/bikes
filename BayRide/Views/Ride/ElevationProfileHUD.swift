import SwiftUI

struct ElevationProfileHUD: View {
    let bins: [ElevationBin]
    let progressFraction: Double
    let remainingText: String
    let workout: StructuredWorkout?
    let workoutProgress: WorkoutProgress?
    var ghostProgressFraction: Double? = nil
    var segments: [RouteSegment] = []
    var totalDistanceMeters: Double = 0
    var activeSegmentId: String? = nil

    var body: some View {
        VStack(spacing: 6) {
            if let workout, let wp = workoutProgress {
                WorkoutProgressBarCanvas(workout: workout, elapsedSeconds: wp.totalElapsedSeconds)
                    .frame(height: 22)
                    .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
            }

            ZStack(alignment: .topTrailing) {
                Canvas { context, size in
                    context.fill(
                        Path(CGRect(origin: .zero, size: size)),
                        with: .color(Color.black.opacity(0.42))
                    )
                    guard bins.count >= 2 else { return }

                    let minE = bins.map(\.elevationMeters).min() ?? 0
                    let maxE = bins.map(\.elevationMeters).max() ?? 1
                    let spanE = max(15.0, maxE - minE)
                    let topPad: CGFloat = 10
                    let bottomPad: CGFloat = 4
                    let usableH = size.height - topPad - bottomPad

                    func pt(_ i: Int) -> CGPoint {
                        let x = CGFloat(bins[i].fraction) * size.width
                        let norm = (bins[i].elevationMeters - minE) / spanE
                        let y = size.height - bottomPad - CGFloat(norm) * usableH
                        return CGPoint(x: x, y: y)
                    }

                    // Completed vs remaining fill
                    let progX = max(0, min(1, progressFraction)) * size.width
                    var fullPath = Path()
                    fullPath.move(to: CGPoint(x: 0, y: size.height))
                    for i in 0..<bins.count { fullPath.addLine(to: pt(i)) }
                    fullPath.addLine(to: CGPoint(x: size.width, y: size.height))
                    fullPath.closeSubpath()

                    context.fill(fullPath, with: .color(.white.opacity(0.14)))

                    // Clipped cyan completed portion
                    context.drawLayer { layer in
                        layer.clip(to: Path(CGRect(x: 0, y: 0, width: progX, height: size.height)))
                        layer.fill(
                            fullPath,
                            with: .linearGradient(
                                Gradient(colors: [Color.cyan.opacity(0.45), Color.cyan.opacity(0.12)]),
                                startPoint: CGPoint(x: 0, y: 0),
                                endPoint: CGPoint(x: 0, y: size.height)
                            )
                        )
                    }

                    // Subtle segment span highlights on the elevation profile
                    if totalDistanceMeters > 0 && !segments.isEmpty {
                        for seg in segments {
                            let f0 = max(0.0, min(1.0, seg.startDistanceMeters / totalDistanceMeters))
                            let f1 = max(f0, min(1.0, seg.endDistanceMeters / totalDistanceMeters))
                            let x0 = CGFloat(f0) * size.width
                            let x1 = CGFloat(f1) * size.width
                            let isActive = (seg.id == activeSegmentId)
                            let spanColor = isActive
                                ? Color.orange.opacity(0.28)
                                : Color.orange.opacity(0.11)
                            context.fill(
                                Path(CGRect(x: x0, y: 0, width: max(2, x1 - x0), height: size.height)),
                                with: .color(spanColor)
                            )
                            if isActive {
                                let topBar = Path(CGRect(x: x0, y: 0, width: max(2, x1 - x0), height: 2.5))
                                context.fill(topBar, with: .color(.orange))
                            }
                        }
                    }

                    // Grade-colored crest stroke
                    for i in 0..<(bins.count - 1) {
                        var seg = Path()
                        seg.move(to: pt(i))
                        seg.addLine(to: pt(i + 1))
                        let col = TrailRoute.gradeColor(for: bins[i].gradePercent)
                        context.stroke(seg, with: .color(col), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                    }

                    // Ghost vertical guide + purple/amber marker dot
                    if let gFrac = ghostProgressFraction {
                        let clampedG = max(0.0, min(1.0, gFrac))
                        let gIdx = min(bins.count - 1, max(0, Int((clampedG * Double(bins.count - 1)).rounded())))
                        let gPt = pt(gIdx)
                        var gGuide = Path()
                        gGuide.move(to: CGPoint(x: gPt.x, y: 0))
                        gGuide.addLine(to: CGPoint(x: gPt.x, y: size.height))
                        context.stroke(
                            gGuide,
                            with: .color(Color(red: 0.80, green: 0.44, blue: 1.0).opacity(0.65)),
                            style: StrokeStyle(lineWidth: 1.2, dash: [2, 2])
                        )

                        let gOuter = CGRect(x: gPt.x - 5.0, y: gPt.y - 5.0, width: 10, height: 10)
                        context.fill(Path(ellipseIn: gOuter), with: .color(Color(red: 1.0, green: 0.65, blue: 0.18)))
                        let gInner = CGRect(x: gPt.x - 3.0, y: gPt.y - 3.0, width: 6, height: 6)
                        context.fill(Path(ellipseIn: gInner), with: .color(Color(red: 0.78, green: 0.36, blue: 1.0)))
                    }

                    // Rider marker dot
                    let idx = min(bins.count - 1, max(0, Int((progressFraction * Double(bins.count - 1)).rounded())))
                    let riderPt = pt(idx)
                    var guide = Path()
                    guide.move(to: CGPoint(x: riderPt.x, y: 0))
                    guide.addLine(to: CGPoint(x: riderPt.x, y: size.height))
                    context.stroke(guide, with: .color(.white.opacity(0.35)), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))

                    let dotRect = CGRect(x: riderPt.x - 5.5, y: riderPt.y - 5.5, width: 11, height: 11)
                    context.fill(Path(ellipseIn: dotRect), with: .color(.white))
                    let innerRect = CGRect(x: riderPt.x - 3.5, y: riderPt.y - 3.5, width: 7, height: 7)
                    context.fill(Path(ellipseIn: innerRect), with: .color(.cyan))
                }
                .frame(height: 52)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(.white.opacity(0.12), lineWidth: 1)
                )

                Text(remainingText)
                    .font(.caption2.weight(.bold).monospacedDigit())
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Color.black.opacity(0.65), in: Capsule())
                    .foregroundStyle(.white.opacity(0.9))
                    .padding(6)
            }
        }
    }
}

struct WorkoutProgressBarCanvas: View {
    let workout: StructuredWorkout
    let elapsedSeconds: Double

    var body: some View {
        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.black.opacity(0.45)))
            let total = Double(max(1, workout.totalDurationSeconds))
            let maxPct = max(1.15, workout.maxFTPPercent)

            var cursor = 0.0
            for step in workout.steps {
                let dur = Double(step.durationSeconds)
                let x0 = CGFloat(cursor / total) * size.width
                let x1 = CGFloat((cursor + dur) / total) * size.width
                let h0 = CGFloat(step.startFTPPercent / maxPct) * (size.height - 2)
                let h1 = CGFloat(step.endFTPPercent / maxPct) * (size.height - 2)

                var block = Path()
                block.move(to: CGPoint(x: x0, y: size.height))
                block.addLine(to: CGPoint(x: x0, y: size.height - h0))
                block.addLine(to: CGPoint(x: x1, y: size.height - h1))
                block.addLine(to: CGPoint(x: x1, y: size.height))
                block.closeSubpath()

                let isPast = (cursor + dur) <= elapsedSeconds
                let col = step.zone.color.opacity(isPast ? 0.35 : 0.85)
                context.fill(block, with: .color(col))
                cursor += dur
            }

            let px = CGFloat(max(0, min(1, elapsedSeconds / total))) * size.width
            var line = Path()
            line.move(to: CGPoint(x: px, y: 0))
            line.addLine(to: CGPoint(x: px, y: size.height))
            context.stroke(line, with: .color(.white), lineWidth: 2)
        }
    }
}
